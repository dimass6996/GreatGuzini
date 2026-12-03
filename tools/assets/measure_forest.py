#!/usr/bin/env python3
"""Measure lower trunk sections and the projected foliage of the prepared forest GLBs."""
import json
import math
from pathlib import Path
import struct
from io import BytesIO

from PIL import Image, ImageDraw


ROOT = Path(__file__).resolve().parents[2]
REGION = ROOT / "core/src/main/resources/region"
GRID = 48


def mesh_triangles(path):
    data = path.read_bytes()
    size = struct.unpack_from("<I", data, 12)[0]
    gltf = json.loads(data[20:20 + size])
    binary = memoryview(data)[28 + size:]

    def accessor(index):
        source = gltf["accessors"][index]
        view = gltf["bufferViews"][source["bufferView"]]
        fmt = {5123: "H", 5125: "I", 5126: "f"}[source["componentType"]]
        width = {"SCALAR": 1, "VEC2": 2, "VEC3": 3}[source["type"]]
        layout = struct.Struct("<" + width * fmt)
        stride = view.get("byteStride", layout.size)
        start = view.get("byteOffset", 0) + source.get("byteOffset", 0)
        return [layout.unpack_from(binary, start + i * stride) for i in range(source["count"])]

    images = []
    for image in gltf.get("images", []):
        view = gltf["bufferViews"][image["bufferView"]]
        offset = view.get("byteOffset", 0)
        images.append(Image.open(BytesIO(binary[offset:offset + view["byteLength"]])).convert("RGB"))

    for node in gltf["nodes"]:
        if set(node) - {"name", "mesh"}:
            raise ValueError(f"{path.name}: expected baked, transform-free mesh nodes")
        for part in gltf["meshes"][node["mesh"]]["primitives"]:
            material = gltf["materials"][part["material"]]
            atlas = material.get("pbrMetallicRoughness", {}).get("baseColorTexture")
            vertices = accessor(part["attributes"]["POSITION"])
            indices = [i for i, in accessor(part["indices"])]
            leaf_material = "leaf" in material["name"].lower()
            if atlas:
                image = images[gltf["textures"][atlas["index"]]["source"]]
                uv = accessor(part["attributes"]["TEXCOORD_0"])
            for i in range(0, len(indices), 3):
                triangle = indices[i:i + 3]
                leaf = leaf_material
                if atlas:
                    u, v = (sum(uv[j][axis] for j in triangle) / 3 for axis in (0, 1))
                    r, g, b = image.getpixel((int((u % 1) * image.width), int((v % 1) * image.height)))
                    leaf = g > r * 1.08 and g > b * 1.08
                yield [vertices[j] for j in triangle], leaf


def section(triangles, y):
    points = []
    for a, b, c in triangles:
        for first, last in ((a, b), (b, c), (c, a)):
            if (first[1] < y) == (last[1] < y):
                continue
            t = (y - first[1]) / (last[1] - first[1])
            points.append(tuple(first[axis] + (last[axis] - first[axis]) * t for axis in (0, 2)))
    return points


def measure(path):
    parts = list(mesh_triangles(path))
    leaves = [triangle for triangle, leaf in parts if leaf]
    bark = [triangle for triangle, leaf in parts if not leaf]
    points = [p for triangle, _ in parts for p in triangle]
    height = max(y for _, y, _ in points)
    if not leaves or not bark:
        raise ValueError(f"{path.name}: unable to separate foliage from bark")
    trunk_sections = [section(bark, height * k) for k in (0.003, 0.015, 0.03, 0.06, 0.09, 0.12)]
    if not all(trunk_sections):
        raise ValueError(f"{path.name}: incomplete trunk cross sections")
    base = trunk_sections[3]
    ox = (min(p[0] for p in base) + max(p[0] for p in base)) / 2
    oz = (min(p[1] for p in base) + max(p[1] for p in base)) / 2
    trunk_radius = max(math.hypot(x - ox, z - oz) for ring in trunk_sections for x, z in ring)

    foliage = [(x - ox, y, z - oz) for triangle in leaves for x, y, z in triangle]
    x0, x1 = min(p[0] for p in foliage), max(p[0] for p in foliage)
    z0, z1 = min(p[2] for p in foliage), max(p[2] for p in foliage)
    image = Image.new("1", (GRID, GRID))
    draw = ImageDraw.Draw(image)
    for i in range(0, len(foliage), 3):
        draw.polygon([((x - x0) / (x1 - x0) * (GRID - 1), (z - z0) / (z1 - z0) * (GRID - 1))
                      for x, _, z in foliage[i:i + 3]], fill=1)
    rows = [sum((1 << x) for x in range(GRID) if image.getpixel((x, z))) for z in range(GRID)]
    area = sum(row.bit_count() for row in rows) / GRID ** 2 * (x1 - x0) * (z1 - z0)
    return {
        "stemOrigin": [round(ox, 4), round(oz, 4)],
        "trunkRadius": round(trunk_radius, 4),
        "crownRadius": round(math.sqrt(area / math.pi), 4),
        "crownBounds": [round(v, 4) for v in (x0, z0, x1, z1)],
        "crownBase": round(min(y for _, y, _ in foliage), 4),
        "renderRadius": round(max(math.hypot(x - ox, z - oz) for x, _, z in points) + 0.001, 4),
        "silhouette": [f"{row:012x}" for row in rows],
    }


if __name__ == "__main__":
    config = json.loads((REGION / "forest.json").read_text())
    models = sorted(set().union(*config["variants"].values()))
    geometry = {name: measure(ROOT / "game/assets/processed" / f"{name}.glb") for name in models}
    (REGION / "tree-geometry.json").write_text(json.dumps(geometry, indent=2) + "\n")
    for name, info in geometry.items():
        print(f'{name:17s} trunk r={info["trunkRadius"]:.2f} m, crown r={info["crownRadius"]:.2f} m, '
              f'lowest foliage y={info["crownBase"]:.2f} m')
