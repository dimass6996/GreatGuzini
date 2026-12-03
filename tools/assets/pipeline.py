#!/usr/bin/env python3
"""Inventory immutable sources and prepare only the GLBs selected for VILLAGE."""
import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path
import re
import shutil
import stat
import struct
import subprocess
from tempfile import TemporaryDirectory
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[2]
TOOLS = Path(__file__).resolve().parent
CACHE = ROOT / "build/asset-pipeline"
UNPACKED = ROOT / "game/assets/unpacked"
OUTPUT = ROOT / "game/assets/processed"
MODEL_FORMATS = {".glb", ".gltf", ".fbx", ".obj", ".blend", ".dae", ".stl"}


def read_json(path):
    return json.loads(path.read_text(encoding="utf-8"))


def write_json(path, data):
    text = json.dumps(data, ensure_ascii=False, indent=2) + "\n"
    if path.exists() and path.read_text(encoding="utf-8") == text:
        return
    path.parent.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=path.parent) as temp:
        staging = Path(temp) / path.name
        staging.write_text(text, encoding="utf-8")
        staging.replace(path)


def sha(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def inventory(library, sources):
    records = []
    for path in sorted(library.rglob("*")):
        if not path.is_file():
            continue
        if path.suffix.lower() == ".zip":
            with ZipFile(path) as archive:
                members = {item.filename: item.file_size for item in archive.infolist() if not item.is_dir()}
        else:
            members = {path.name: path.stat().st_size}
        source = sources.get(path.name, {})
        record = {
            "file": path.relative_to(library).as_posix(),
            "source": source.get("name"),
            "license": source.get("license"),
            "notices": [name for name in members if "licen" in Path(name).stem.lower()],
            "formats": dict(sorted(Counter(Path(name).suffix.lower() for name in members).items())),
            "unpackedBytes": sum(members.values()),
            "unpackedDirectory": unpacked_location(path, sha(path)).relative_to(ROOT).as_posix()
                                 if path.suffix.lower() == ".zip" else None,
            "modelEntries": sorted(name for name in members if Path(name).suffix.lower() in MODEL_FORMATS),
        }
        records.append(record)
        print(f"{path.name}: {record['formats']} | {record['license'] or 'unconfirmed'}")
    write_json(ROOT / "docs/asset-inventory.json", {"sources": records})


def unpacked_location(path, checksum):
    return UNPACKED / f"{path.stem}-{checksum[:16]}"


def unpack(path, checksum):
    target = unpacked_location(path, checksum)
    if target.is_dir():
        return target
    UNPACKED.mkdir(parents=True, exist_ok=True)
    previous = CACHE / "unpacked" / target.name
    if previous.is_dir():
        previous.rename(target)
        return target
    with TemporaryDirectory(dir=UNPACKED) as temp, ZipFile(path) as archive:
        staging = Path(temp)
        for member in archive.infolist():
            name = Path(member.filename)
            if (name.is_absolute() or ".." in name.parts or "\\" in member.filename
                    or stat.S_ISLNK(member.external_attr >> 16)):
                raise ValueError(f"Unsafe archive member in {path.name}: {member.filename}")
            archive.extract(member, staging)
        staging.rename(target)
    return target


def inspect_glb(path):
    with path.open("rb") as stream:
        magic, version, total, size, kind = struct.unpack("<4s4I", stream.read(20))
        if (magic, version, total, kind) != (b"glTF", 2, path.stat().st_size, 0x4E4F534A):
            raise ValueError(f"Invalid GLB: {path.name}")
        gltf = json.loads(stream.read(size))
    accessors = gltf["accessors"]
    primitives = [p for mesh in gltf["meshes"] for p in mesh["primitives"]]
    if any(p.get("mode", 4) != 4 or "NORMAL" not in p["attributes"] for p in primitives):
        raise ValueError(f"Expected triangles with normals in {path.name}")
    positions = [accessors[p["attributes"]["POSITION"]] for p in primitives]
    low = [round(min(p["min"][axis] for p in positions), 5) for axis in range(3)]
    high = [round(max(p["max"][axis] for p in positions), 5) for axis in range(3)]
    images = gltf.get("images", [])
    if any("bufferView" not in image for image in images):
        raise ValueError(f"Texture is not embedded in {path.name}")
    return {
        "triangles": sum((accessors[p["indices"]] if "indices" in p else
                         accessors[p["attributes"]["POSITION"]])["count"] // 3 for p in primitives),
        "boundsMin": low,
        "boundsMax": high,
        "materials": [{"name": m.get("name", "Unnamed"), "alphaMode": m.get("alphaMode", "OPAQUE")}
                      for m in gltf.get("materials", [])],
        "textures": [{"name": i.get("name", "Unnamed"), "mimeType": i["mimeType"],
                      "bytes": gltf["bufferViews"][i["bufferView"]]["byteLength"]} for i in images],
    }


def prepare(library, config, blender):
    assets = config["assets"]
    ids = [asset["id"] for asset in assets]
    if len(set(ids)) != len(ids) or any(not re.fullmatch(r"[a-z0-9-]+", asset_id) for asset_id in ids):
        raise ValueError("Asset IDs must be unique lowercase slugs")
    OUTPUT.mkdir(parents=True, exist_ok=True)
    previous = read_json(CACHE / "state.json") if (CACHE / "state.json").exists() else {}
    fingerprints = {}
    checksums = {}
    records = []
    worker = TOOLS / "convert.py"
    worker_sha = sha(worker)
    with TemporaryDirectory(dir=OUTPUT) as temp:
        staging = Path(temp)
        jobs = []
        all_paths = {}
        for asset in assets:
            asset_id = asset["id"]
            original = library / asset["sourceFile"]
            source = config["sources"][original.name]
            paths = [original, *(library / asset[key] for key in ("palette",) if key in asset)]
            for path in paths:
                if path not in checksums:
                    checksums[path] = sha(path)
            levels = [f"{asset_id}.glb"] + [f"{asset_id}-lod{i}.glb" for i in range(1, len(asset.get("lodRatios", [])) + 1)]
            signature = [worker_sha, asset, source, [checksums[path] for path in paths]]
            fingerprint = hashlib.sha256(json.dumps(signature, sort_keys=True).encode()).hexdigest()
            fingerprints[asset_id] = fingerprint
            if previous.get(asset_id) == fingerprint and all((OUTPUT / level).is_file() for level in levels):
                all_paths[asset_id] = [OUTPUT / level for level in levels]
                continue
            if original.suffix.lower() == ".zip":
                extracted = unpack(original, checksums[original])
                if source["notice"] and not (extracted / source["notice"]).is_file():
                    raise ValueError(f"Missing source licence for {original.name}")
                model = extracted / asset["member"]
            else:
                model = original
            palette = str(library / asset["palette"]) if "palette" in asset else None
            jobs.append(dict(asset, input=str(model), palettePath=palette, outputDir=str(staging)))
            all_paths[asset_id] = [staging / level for level in levels]

        if jobs:
            manifest = staging / "jobs.json"
            write_json(manifest, jobs)
            subprocess.run([blender, "-b", "--factory-startup", "--disable-autoexec", "-t", "4",
                            "--python-exit-code", "1", "-P", str(worker), "--", str(manifest)], check=True)
        for asset in assets:
            asset_id = asset["id"]
            paths = all_paths[asset_id]
            details = inspect_glb(paths[0])
            low, high = details["boundsMin"], details["boundsMax"]
            if abs(low[1]) > 0.001 or abs(high[1] - asset["heightMeters"]) > 0.001:
                raise ValueError(f"Expected grounded metre-scale mesh for {asset_id}")
            if abs(low[0] + high[0]) > 0.001 or abs(low[2] + high[2]) > 0.001:
                raise ValueError(f"Expected horizontally centered pivot for {asset_id}")
            levels = [
                {"level": n, "model": path.name,
                 "triangles": details["triangles"] if n == 0 else inspect_glb(path)["triangles"],
                 "preview": f"game/captures/models/{asset_id}-lod{n}.png"}
                for n, path in enumerate(paths)
            ]
            if any(lower["triangles"] >= upper["triangles"] for upper, lower in zip(levels, levels[1:])):
                raise ValueError(f"LOD fails to reduce triangle count for {asset_id}")
            records.append({
                "id": asset_id, "name": asset["name"], "category": asset["category"],
                "source": config["sources"][asset["sourceFile"]],
                "original": asset["sourceFile"] + (f"!/{asset['member']}" if asset["member"] else ""),
                "originalSha256": checksums[library / asset["sourceFile"]],
                "sourceObjects": asset.get("objects", []), "model": paths[0].name,
                "dimensionsMeters": [round(maximum - minimum, 4) for minimum, maximum in zip(low, high)],
                "pivot": "bottom-center", "upAxis": "Y", **details, "lods": levels,
                "collision": asset.get("collision"), "preview": levels[0]["preview"],
            })
        for paths in all_paths.values():
            for path in paths:
                if path.parent == staging:
                    path.replace(OUTPUT / path.name)
        write_json(ROOT / "ASSET_CATALOG.json", {"schemaVersion": 1, "assets": records})
        write_json(CACHE / "state.json", fingerprints)
    print(f"Prepared {len(jobs)} models, reused {len(assets) - len(jobs)}; {len(records)} in catalog.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=("inventory", "unpack", "prepare"))
    parser.add_argument("--library", type=Path, default=ROOT / "game/asset Library")
    parser.add_argument("--blender", default="blender")
    args = parser.parse_args()
    library = args.library.resolve()
    config = read_json(TOOLS / "selection.json")
    if args.command == "inventory":
        inventory(library, config["sources"])
    elif args.command == "unpack":
        archives = [path for path in sorted(library.rglob("*")) if path.is_file() and path.suffix.lower() == ".zip"]
        for path in archives:
            print(unpack(path, sha(path)).relative_to(ROOT))
        print(f"{len(archives)} ZIP archives available in {UNPACKED.relative_to(ROOT)}.")
    else:
        prepare(library, config, args.blender)


if __name__ == "__main__":
    main()
