#!/usr/bin/env python3
"""Build a read-only inventory and stage architecture audit jobs for Blender."""
import argparse
from collections import Counter, defaultdict
import hashlib
import json
from pathlib import Path
import re
import stat
from zipfile import ZipFile
from zlib import crc32

from pipeline import ROOT, MODEL_FORMATS, read_json, unpacked_location, write_json

LIBRARY = ROOT / "game/asset Library"
CACHE = ROOT / "game/assets/unpacked"
AUDIT = ROOT / "build/architecture-audit"
TEXTURES = {".png", ".jpg", ".jpeg", ".tif", ".tga", ".dds", ".webp", ".exr", ".hdr", ".bmp", ".ktx2"}
PREFERENCE = {extension: rank for rank, extension in enumerate(
    [".blend", ".glb", ".gltf", ".fbx", ".obj", ".dae", ".stl"]
)}
ARCHITECTURE = re.compile(
    r"wall|door|window|floor|stairs|ceiling|paneling|pillar|fence|gate|path|driveway|planter|bench|"
    r"parasol|awning|overhang|chimney|solar.panel|tower|windmill|kitchen|lamp|bridge|campfire|"
    r"stonering|shrine|lantern|steppingstone|stoneslab|barn|coop|silo|well|rug|towelrail|extractor|"
    r"garden|wood|porch|arch|balcon|verand|terrac|shed|shelter|pergol|gazebo|roof|stone.step",
    re.IGNORECASE,
)
SOURCE_NAMES = {
    "Blend-20261201T090634Z-1-001.zip": "Drive · сельские постройки",
    "Blends-20261201T090732Z-1-001.zip": "Drive · мебель и двери",
    "Blends-20261201T090823Z-1-001.zip": "Drive · животные",
    "glTF-20261201T090304Z-1-001.zip": "Drive · растительность",
    "legacy-models": "Legacy · myModels",
    "legacy-resources": "Legacy · исходные ресурсы мира",
    "runtime": "VILLAGE · подготовленные GLB",
}


def relative(path):
    return path.relative_to(ROOT).as_posix()


def manifest():
    AUDIT.mkdir(parents=True, exist_ok=True)
    metadata = read_json(ROOT / "tools/assets/selection.json")["sources"]
    sources, files, jobs = [], [], []
    architecture_cache = set()
    for path in sorted(LIBRARY.rglob("*")):
        if not path.is_file():
            continue
        with path.open("rb") as stream:
            digest = hashlib.file_digest(stream, "sha256").hexdigest()
        source_id = path.name
        info = metadata.get(source_id, {})
        label = info.get("name", SOURCE_NAMES.get(source_id, source_id))
        license_name = info.get("license")
        records = []
        if path.suffix.lower() == ".zip":
            cache = unpacked_location(path, digest)
            if not cache.is_dir():
                cache = AUDIT / "source-cache" / cache.name
            with ZipFile(path) as archive:
                for member in archive.infolist():
                    name = Path(member.filename)
                    if member.is_dir():
                        continue
                    if name.is_absolute() or ".." in name.parts or "\\" in str(name) or stat.S_ISLNK(member.external_attr >> 16):
                        raise ValueError(f"Unsafe input path {name}")
                    target = cache / name
                    state = "cache-crc32"
                    if not target.is_file() or crc32(target.read_bytes()) != member.CRC:
                        state = "archive-crc32"
                        target = AUDIT / "source-cache" / cache.name / name
                        target.parent.mkdir(parents=True, exist_ok=True)
                        target.write_bytes(archive.read(member))
                    records.append({"member": name.as_posix(), "path": relative(target),
                                    "bytes": member.file_size, "crc32": f"{member.CRC:08x}", "verification": state})
                    architecture_cache.add(relative(cache / name))
        else:
            records.append({"member": source_id, "path": relative(path), "bytes": path.stat().st_size, "verification": "sha256"})
        sources.append({"id": source_id, "path": relative(path), "name": label, "license": license_name,
                        "license_path": info.get("notice"), "url": info.get("url"), "sha256": digest,
                        "formats": dict(Counter(Path(f["member"]).suffix.lower() for f in records)), "entries": len(records)})
        index_models(jobs, source_id, label, license_name, records)
        files.extend(dict(f, source=source_id, kind=kind(f["member"])) for f in records)
    for source_id, paths in [
        ("extra-cache", [path for path in CACHE.rglob("*") if path.is_file() and relative(path) not in architecture_cache]),
        ("legacy-models", list((ROOT / "Legacy/myModels").rglob("*"))),
        ("legacy-resources", list((ROOT / "Legacy/core/src/main/resources").rglob("*"))),
        ("runtime", list((ROOT / "game/assets/processed").rglob("*"))),
    ]:
        records = [{"member": relative(path), "path": relative(path), "bytes": path.stat().st_size, "verification": "local"}
                   for path in sorted(paths) if path.is_file()]
        if not records:
            continue
        label = SOURCE_NAMES.get(source_id, source_id)
        sources.append({"id": source_id, "name": label, "license": None, "license_path": None,
                        "formats": dict(Counter(Path(f["member"]).suffix.lower() for f in records)), "entries": len(records)})
        index_models(jobs, source_id, label, None, records)
        files.extend(dict(f, source=source_id, kind=kind(f["member"])) for f in records)
    write_json(AUDIT / "manifest.json", {"root": str(ROOT), "sources": sources, "files": files, "jobs": jobs})
    print(f"{len(sources)} sources | {len(files)} files | {len(jobs)} Blender jobs | {sum(j['candidate'] for j in jobs)} preview candidates")


def kind(path):
    extension = Path(path).suffix.lower()
    if extension in MODEL_FORMATS:
        return "model"
    if extension in TEXTURES:
        return "image"
    return "sidecar"


def index_models(jobs, source_id, source_name, license_name, records):
    aliases = defaultdict(list)
    for record in records:
        name = Path(record["member"])
        if kind(name) == "model":
            aliases[name.stem.casefold()].append(record)
    for number, (stem, variants) in enumerate(sorted(aliases.items()), len(jobs) + 1):
        ordered = sorted(variants, key=lambda x: (PREFERENCE[Path(x["member"]).suffix.lower()],
                         "unity" in x["member"].lower(), x["member"]))
        primary = ordered[0]
        candidate = ((source_id.startswith("kenney_city") and not stem.startswith("tree"))
                     or source_id in {"legacy-models", "Blend-20261201T090634Z-1-001.zip"}
                     or stem in {"industrial-building", "suburban-house", "ground_03_gravelpatch",
                                 "ground_05_sandyground", "prop_03_signpost", "prop_04_directionsign",
                                 "chair_a", "chair_b", "table_medium_long", "table_small", "hoodlarge",
                                 "hoodmodern", "bathroommirror", "shower", "showerround"}
                     or bool(ARCHITECTURE.search(stem)) and not source_id.startswith("kenney_food"))
        jobs.append({"id": f"a{number:04d}", "name": Path(primary["member"]).stem, "source": source_id,
                     "source_name": source_name, "license": license_name, "candidate": candidate,
                     "path": primary["path"], "member": primary["member"],
                     "formats": [{"format": Path(v["path"]).suffix.lower()[1:], "path": v["path"]} for v in ordered]})


if __name__ == "__main__":
    argparse.ArgumentParser(description=__doc__).parse_args()
    manifest()
