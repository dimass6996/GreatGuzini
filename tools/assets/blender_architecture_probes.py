"""Measure clear wall openings and render disassembly probes on in-memory copies."""
import argparse
from collections import deque
import json
from pathlib import Path
import sys

import bmesh
import bpy
from mathutils import Vector
from mathutils.bvhtree import BVHTree

sys.path.insert(0, str(Path(__file__).resolve().parent))
from blender_architecture_audit import bounds, inspect, open_model, preview


def mesh_data(objects):
    vertices, faces = [], []
    for obj in objects:
        evaluated = obj.evaluated_get(bpy.context.evaluated_depsgraph_get())
        mesh = evaluated.to_mesh()
        first = len(vertices)
        vertices.extend(evaluated.matrix_world @ vertex.co for vertex in mesh.vertices)
        faces.extend(tuple(first + index for index in face.vertices) for face in mesh.polygons)
        evaluated.to_mesh_clear()
    return vertices, faces


def openings(objects, overall, resolution=145):
    vertices, faces = mesh_data(objects)
    tree = BVHTree.FromPolygons(vertices, faces)
    lo, hi = overall["min"], overall["max"]
    dx, dz = [(hi[axis] - lo[axis]) / resolution for axis in (0, 2)]
    start = lo[1] - .01
    length = hi[1] - start + .01
    direction = Vector((0, 1, 0))
    free = {(x, z) for x in range(resolution) for z in range(resolution)
            if tree.ray_cast(Vector((lo[0] + (x + .5) * dx, start, lo[2] + (z + .5) * dz)),
                             direction, length)[0] is None}
    regions = []
    while free:
        seed = free.pop()
        region = [seed]
        queue = deque([seed])
        while queue:
            x, z = queue.popleft()
            for neighbor in [(x - 1, z), (x + 1, z), (x, z - 1), (x, z + 1)]:
                if neighbor in free:
                    free.remove(neighbor)
                    region.append(neighbor)
                    queue.append(neighbor)
        left, right = min(x for x, _ in region), max(x for x, _ in region)
        bottom, top = min(z for _, z in region), max(z for _, z in region)
        if left <= 1 or right >= resolution - 2 or top >= resolution - 2 or len(region) < 20:
            continue
        widths = []
        for z in range(bottom, top + 1):
            widths.append(sum(row == z for _, row in region) * dx)
        regions.append({
            "samples": len(region), "width": round((right - left + 1) * dx, 4),
            "height": round((top - bottom + 1) * dz, 4),
            "width_at_mid_height": round(widths[len(widths) // 2], 4),
            "sill_height": round(bottom * dz, 4),
        })
    return sorted(regions, key=lambda item: -item["samples"])


def render_exploded(job, root, out, moves, weld=False):
    objects = open_model(root / job["path"])
    if weld:
        original = objects[0]
        bpy.ops.object.select_all(action="DESELECT")
        original.select_set(True)
        bpy.context.view_layer.objects.active = original
        mesh = bmesh.new()
        mesh.from_mesh(original.data)
        bmesh.ops.remove_doubles(mesh, verts=list(mesh.verts), dist=0.00001)
        mesh.to_mesh(original.data)
        mesh.free()
        bpy.ops.mesh.separate(type="LOOSE")
        objects = [obj for obj in bpy.context.scene.objects if obj.type == "MESH"]
        # Spread already detachable pieces just outside the original envelope.
        objects.sort(key=lambda obj: -len(obj.data.polygons))
        center = Vector(bounds(mesh_data(objects)[0])["min"]).lerp(
            Vector(bounds(mesh_data(objects)[0])["max"]), .5)
        for obj in objects[1:]:
            coords, _ = mesh_data([obj])
            part = bounds(coords)
            offset = Vector(part["min"]).lerp(Vector(part["max"]), .5) - center
            obj.location += Vector((offset.x * .75, offset.y * .75, max(.02, offset.z) * .75))
    else:
        for obj in objects:
            if obj.name in moves:
                matrix = obj.matrix_world.copy()
                matrix.translation += Vector(moves[obj.name])
                obj.matrix_world = matrix
    bpy.context.view_layer.update()
    record = inspect(job, objects)
    preview(objects, record, out, (2.9, -6.5, 2.45))
    return [{"name": obj["name"], "triangles": obj["triangles"],
             "bounds": obj["bounds"], "materials": obj["materials"]} for obj in record["objects"]]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--manifest", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args(sys.argv[sys.argv.index("--") + 1:])
    manifest = json.loads(args.manifest.read_text())
    root = Path(manifest["root"])
    jobs = {job["id"]: job for job in manifest["jobs"]}
    args.output.mkdir(parents=True, exist_ok=True)
    apertures = {}
    for id_, skip in {
        "a1018": (), "a1019": (), "a0927": (),
        "a1021": ("window",), "a1022": ("windowBottom", "windowTop"),
        "a0453": (), "a0455": (), "a0457": (), "a0458": (),
    }.items():
        objects = open_model(root / jobs[id_]["path"])
        box = bounds(mesh_data(objects)[0])
        entry = {"name": jobs[id_]["name"], "original": openings(objects, box)}
        if skip:
            removed = [obj.name for obj in objects if obj.name in skip]
            entry.update(removed=removed, without_sashes=openings([obj for obj in objects if obj.name not in skip], box))
        apertures[id_] = entry
    separation = {}
    for id_, filename, moves, weld in [
        ("a0001", "barn-separation.png", {"Barn_Door": (-4, -2, 0), "Barn_Door2": (4, -2, 0),
                                         "Barn_Window": (0, -4, 2), "Barn_Window2": (-3, 0, 3)}, False),
        ("a0645", "suburban-separation.png", {}, True),
    ]:
        separation[id_] = {"image": filename,
                           "parts": render_exploded(jobs[id_], root, args.output / filename, moves, weld)}
    (args.output / "probes.json").write_text(json.dumps({"apertures": apertures, "separation": separation},
                                                       ensure_ascii=False, indent=2) + "\n")


if __name__ == "__main__":
    main()
