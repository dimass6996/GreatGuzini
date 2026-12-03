"""Run inside Blender with --disable-autoexec. Inspects and renders copies in memory."""
import argparse
from collections import Counter, defaultdict
import json
from pathlib import Path
import statistics
import sys
import traceback

import bpy
from mathutils import Vector

MESH_TYPES = {"MESH", "CURVE", "SURFACE", "FONT"}
BASIS = ("X", "Y", "Z")


def clear():
    for obj in list(bpy.data.objects):
        bpy.data.objects.remove(obj, do_unlink=True)
    bpy.data.orphans_purge(do_local_ids=True, do_linked_ids=False, do_recursive=True)


def open_model(path):
    if path.suffix.lower() == ".blend":
        bpy.ops.wm.open_mainfile(filepath=str(path), load_ui=False, use_scripts=False)
    else:
        clear()
        bpy.context.scene.unit_settings.system = "NONE"
        if path.suffix.lower() in {".glb", ".gltf"}:
            bpy.ops.import_scene.gltf(filepath=str(path), import_pack_images=True)
        elif path.suffix.lower() == ".fbx":
            bpy.ops.import_scene.fbx(filepath=str(path))
        elif path.suffix.lower() == ".obj":
            bpy.ops.wm.obj_import(filepath=str(path), forward_axis="NEGATIVE_Z", up_axis="Y")
        else:
            raise ValueError(f"No primary importer for {path.suffix}")
    bpy.context.view_layer.update()
    return [obj for obj in bpy.context.scene.objects if obj.type in MESH_TYPES]


def vector(values, digits=5):
    return [round(float(v), digits) for v in values]


def bounds(points):
    low = [min(v[i] for v in points) for i in range(3)]
    high = [max(v[i] for v in points) for i in range(3)]
    return {"min": vector(low), "max": vector(high), "size": vector(b - a for a, b in zip(low, high))}


def image_fields(image):
    file = image.filepath_raw
    resolved = bpy.path.abspath(file, library=image.library) if file else ""
    return {"name": image.name, "size": list(image.size),
            "path": file, "packed": bool(image.packed_file), "color_space": image.colorspace_settings.name,
            "external_found": Path(resolved).is_file() if resolved and not image.packed_file else None}


def parent_nodes(socket):
    visited = set()
    queue = [link.from_node for link in socket.links]
    while queue:
        node = queue.pop()
        if node in visited:
            continue
        visited.add(node)
        yield node
        queue.extend(link.from_node for input_ in node.inputs for link in input_.links)


def material_fields(mat):
    if not mat:
        return None
    tree = mat.node_tree if mat.use_nodes else None
    bases = [node for node in tree.nodes if node.type == "BSDF_PRINCIPLED"] if tree else []
    channels = {}
    if bases:
        for name in ("Base Color", "Alpha", "Roughness", "Metallic", "Normal", "Transmission Weight", "Emission Color"):
            socket = bases[0].inputs.get(name)
            if socket is None:
                continue
            upstream = list(parent_nodes(socket))
            default = socket.default_value
            channels[name] = {
                "value": round(default, 5) if isinstance(default, (int, float)) else vector(default),
                "nodes": sorted(set(node.type for node in upstream)),
                "images": sorted({node.image.name for node in upstream if node.type == "TEX_IMAGE" and node.image}),
            }
    images = [image_fields(node.image) for node in tree.nodes if node.type == "TEX_IMAGE" and node.image] if tree else []
    return {"name": mat.name, "viewport_color": vector(mat.diffuse_color),
            "render_method": getattr(mat, "surface_render_method", None),
            "channels": channels, "images": images,
            "nodes": sorted(set(node.type for node in tree.nodes)) if tree else []}


def islands(mesh, points, slot_names):
    # Reconnect seams with equal coordinates first so a different UV island alone cannot split a part.
    root, ranks, remap, keys = [], [], [], {}
    for vertex in points:
        key = tuple(round(axis, 5) for axis in vertex)
        if key not in keys:
            keys[key] = len(root)
            ranks.append(0)
            root.append(len(root))
        remap.append(keys[key])

    def find(i):
        while i != root[i]:
            root[i] = root[root[i]]
            i = root[i]
        return i

    def union(a, b):
        a, b = find(a), find(b)
        if a == b:
            return
        if ranks[a] < ranks[b]:
            a, b = b, a
        root[b] = a
        if ranks[a] == ranks[b]:
            ranks[a] += 1

    incidence = Counter()
    for face in mesh.polygons:
        vertices = [remap[j] for j in face.vertices]
        for a, b in zip(vertices, vertices[1:] + vertices[:1]):
            if a != b:
                union(a, b)
                incidence[min(a, b), max(a, b)] += 1
    faces, triangles, material_faces = Counter(), Counter(), defaultdict(Counter)
    component_vertices = defaultdict(set)
    border, non_manifold = Counter(), Counter()
    for (a, _), n in incidence.items():
        key = find(a)
        if n == 1:
            border[key] += 1
        elif n > 2:
            non_manifold[key] += 1
    for polygon in mesh.polygons:
        ids = list(polygon.vertices)
        key = find(remap[ids[0]])
        faces[key] += 1
        triangles[key] += len(ids) - 2
        component_vertices[key].update(ids)
        material_faces[key][slot_names.get(polygon.material_index, "(default)")] += 1
    pieces = [{"faces": faces[key], "triangles": amount, "bounds": bounds([points[i] for i in component_vertices[key]]),
               "open_edges": border[key], "overconnected_edges": non_manifold[key], "materials": dict(material_faces[key])}
              for key, amount in triangles.most_common(45)]
    return {"count": len(triangles), "open_edges": sum(border.values()),
            "overconnected_edges": sum(non_manifold.values()), "largest_pieces": pieces}


def uv_stats(mesh):
    layer = mesh.uv_layers.active
    if not layer:
        return None
    uv = layer.uv
    areas = []
    step = max(1, len(mesh.loop_triangles) // 5000)
    for i in range(0, len(mesh.loop_triangles), step):
        tri = mesh.loop_triangles[i]
        a, b, c = [uv[k].vector for k in tri.loops]
        ab, ac = b - a, c - a
        areas.append(abs(ab.x * ac.y - ab.y * ac.x) * .5)
    return {"layers": [item.name for item in mesh.uv_layers], "triangles_sampled": len(areas),
            "zero_area_fraction": round(sum(area < 1e-10 for area in areas) / max(1, len(areas)), 5),
            "median_area": round(statistics.median(areas), 9) if areas else 0}


def inspect(job, objects):
    if not objects:
        raise ValueError("The active scene has no renderable mesh objects")
    dg = bpy.context.evaluated_depsgraph_get()
    scale = bpy.context.scene.unit_settings.scale_length
    all_bounds, all_materials, object_records = [], {}, []
    for obj in objects:
        evaluated = obj.evaluated_get(dg)
        mesh = evaluated.to_mesh()
        if mesh is None:
            continue
        try:
            if not len(mesh.polygons):
                continue
            mesh.calc_loop_triangles()
            points = [evaluated.matrix_world @ vertex.co for vertex in mesh.vertices]
            cube = bounds(points)
            slots = {i: mat.name if mat else "(default)" for i, mat in enumerate(mesh.materials)}
            used = Counter(p.material_index for p in mesh.polygons)
            for i in used:
                if i < len(mesh.materials) and mesh.materials[i] is not None:
                    mat = mesh.materials[i]
                    if mat.name not in all_materials:
                        all_materials[mat.name] = material_fields(mat)
            all_bounds.extend([cube["min"], cube["max"]])
            triangles = len(mesh.loop_triangles)
            object_records.append({
                "name": obj.name, "parent": obj.parent.name if obj.parent else None,
                "kind": obj.type, "hidden_for_render": obj.hide_render, "hidden_in_viewport": obj.hide_viewport, "triangles": triangles, "vertex_count": len(mesh.vertices),
                "bounds": cube, "origin": vector(evaluated.matrix_world.translation),
                "scale": vector(evaluated.matrix_world.to_scale()),
                "modifiers": [modifier.type for modifier in obj.modifiers],
                "materials": {slots.get(i, "(default)"): n for i, n in used.items()},
                "uv": uv_stats(mesh) if job["candidate"] else [layer.name for layer in mesh.uv_layers],
                "vertex_colors": [attribute.name for attribute in mesh.color_attributes],
                "islands": islands(mesh, points, slots) if job["candidate"] else None,
            })
        finally:
            evaluated.to_mesh_clear()
    if not object_records:
        raise ValueError("Meshes without faces")
    return dict(job, triangles=sum(o["triangles"] for o in object_records), bounds=bounds(all_bounds),
                unit_system=bpy.context.scene.unit_settings.system, metres_per_unit=scale,
                scenes=[scene.name for scene in bpy.data.scenes], materials=list(all_materials.values()),
                objects=object_records)


def preview(objects, record, outfile, direction):
    scene = bpy.context.scene
    scene.render.engine = "BLENDER_WORKBENCH"
    scene.render.resolution_x = 420
    scene.render.resolution_y = 292
    scene.render.resolution_percentage = 100
    scene.render.image_settings.file_format = "PNG"
    scene.render.image_settings.color_mode = "RGB"
    scene.render.film_transparent = False
    scene.view_settings.view_transform = "Standard"
    scene.view_settings.look = "None"
    scene.view_settings.exposure = 0
    scene.display.render_aa = "8"
    shading = scene.display.shading
    shading.light = "STUDIO"
    shading.studio_light = "paint.sl"
    shading.color_type = "TEXTURE"
    shading.background_type = "WORLD"
    shading.show_shadows = True
    shading.show_cavity = True
    shading.cavity_type = "BOTH"
    shading.curvature_ridge_factor = .72
    shading.curvature_valley_factor = .87
    shading.show_specular_highlight = True
    if scene.world is None:
        scene.world = bpy.data.worlds.new("Audit background")
    scene.world.color = (.18, .18, .18)
    for obj in objects:
        obj.hide_render = False
        obj.hide_viewport = False
        for slot in obj.material_slots:
            mat = slot.material
            if mat and mat.use_nodes and mat.node_tree:
                nodes = [node for node in mat.node_tree.nodes if node.type == "TEX_IMAGE" and node.image]
                if nodes:
                    mat.node_tree.nodes.active = nodes[0]

    box = record["bounds"]
    lo, hi = Vector(box["min"]), Vector(box["max"])
    target = (lo + hi) / 2
    distance = max((hi - lo).length, .001)
    view = Vector(direction).normalized()
    data = bpy.data.cameras.new("Audit camera")
    cam = bpy.data.objects.new("Audit camera", data)
    scene.collection.objects.link(cam)
    cam.location = target + view * distance * 3
    cam.rotation_euler = (-view).to_track_quat("-Z", "Y").to_euler()
    data.type = "ORTHO"
    right = cam.rotation_euler.to_matrix().col[0]
    up = cam.rotation_euler.to_matrix().col[1]
    samples = [Vector((x, y, z)) - target for x in (lo.x, hi.x) for y in (lo.y, hi.y) for z in (lo.z, hi.z)]
    width = max(v.dot(right) for v in samples) * 2
    height = max(v.dot(up) for v in samples) * 2
    data.ortho_scale = max(width, height * 420 / 292) * 1.13
    data.clip_end = distance * 12 + 10
    data.clip_start = max(.0001, distance / 1000)
    scene.camera = cam
    scene.render.filepath = str(outfile)
    bpy.ops.render.render(write_still=True)
    bpy.data.objects.remove(cam, do_unlink=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--manifest", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--mode", choices=("inspect", "render", "export"), default="inspect")
    parser.add_argument("--records", type=Path)
    parser.add_argument("--repack", action="store_true", help="Re-export existing glTF/GLB with embedded images")
    parser.add_argument("--ids", nargs="*")
    parser.add_argument("--offset", type=int, default=0)
    parser.add_argument("--step", type=int, default=1)
    args = parser.parse_args(sys.argv[sys.argv.index("--") + 1:])
    manifest = json.loads(args.manifest.read_text())
    root = Path(manifest["root"])
    args.output.mkdir(parents=True, exist_ok=True)
    records = {r["id"]: r for line in args.records.read_text().splitlines() if (r := json.loads(line))} if args.records else {}
    jobs = [job for job in manifest["jobs"] if not args.ids or job["id"] in args.ids]
    if args.mode != "inspect" and not args.ids:
        jobs = [job for job in jobs if job["candidate"]]
    report = args.output / f"{args.mode}-{args.offset}.jsonl"
    with report.open("w", encoding="utf-8") as file:
        for job in jobs[args.offset::args.step]:
            try:
                path = root / job["path"]
                if args.mode == "export" and not args.repack and path.suffix.lower() in {".glb", ".gltf"}:
                    item = {"id": job["id"], "runtime_path": str(path), "converted": False}
                else:
                    objects = open_model(path)
                    if args.mode == "inspect":
                        item = inspect(job, objects)
                    elif args.mode == "render":
                        item = {"id": job["id"]}
                        if job["id"] in records and "error" in records[job["id"]]:
                            raise ValueError("Cannot render failed import")
                        geometry = records.get(job["id"]) or inspect(job, objects)
                        preview(objects, geometry, args.output / f"{job['id']}.png", (4, -6.5, 3.2))
                    else:
                        bpy.ops.object.select_all(action="DESELECT")
                        for obj in objects:
                            obj.select_set(True)
                        destination = args.output / f"{job['id']}.glb"
                        bpy.ops.export_scene.gltf(filepath=str(destination), export_format="GLB",
                            use_selection=True, export_animations=False, export_apply=True, export_yup=True)
                        item = {"id": job["id"], "runtime_path": str(destination), "converted": True}
            except Exception as error:
                traceback.print_exc()
                item = dict(job, error=str(error))
            file.write(json.dumps(item, ensure_ascii=False) + "\n")
            file.flush()
            print(f"ARCHITECTURE_AUDIT {args.mode} {job['id']} {job['name']} {'ERROR' if 'error' in item else 'OK'}", flush=True)


if __name__ == "__main__":
    main()
