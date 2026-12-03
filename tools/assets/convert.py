"""Static asset conversion worker. Run inside Blender with -- <jobs.json>."""
import json
import math
from pathlib import Path
import sys

import bpy
from mathutils import Matrix, Vector


def load_model(job):
    source = Path(job["input"])
    if source.suffix.lower() == ".blend":
        bpy.ops.wm.open_mainfile(filepath=str(source), use_scripts=False)
    else:
        bpy.ops.wm.read_factory_settings(use_empty=True)
        if source.suffix.lower() == ".fbx":
            bpy.ops.import_scene.fbx(filepath=str(source))
        elif source.suffix.lower() == ".obj":
            bpy.ops.wm.obj_import(filepath=str(source))
        else:
            bpy.ops.import_scene.gltf(filepath=str(source))
    objects = [obj for obj in bpy.context.scene.objects if obj.type == "MESH"]
    if job.get("objects"):
        wanted = set(job["objects"])
        objects = [obj for obj in objects if obj.name in wanted]
        if {obj.name for obj in objects} != wanted:
            raise ValueError(f"{source}: missing specified mesh objects")
    if not objects or any(obj.parent and obj.parent.type == "ARMATURE" for obj in objects):
        raise ValueError(f"{source}: expected static meshes")
    return objects


def palette_material(path):
    material = bpy.data.materials.new("SimplePolygon cliff palette")
    material.use_nodes = True
    nodes = material.node_tree.nodes
    texture = nodes.new("ShaderNodeTexImage")
    texture.interpolation = "Closest"
    texture.image = bpy.data.images.load(path, check_existing=True)
    bsdf = nodes.get("Principled BSDF")
    bsdf.inputs["Roughness"].default_value = 0.9
    material.node_tree.links.new(texture.outputs["Color"], bsdf.inputs["Base Color"])
    return material


def bounds(meshes):
    points = [vertex.co for mesh in meshes for vertex in mesh.vertices]
    low = Vector(tuple(min(point[axis] for point in points) for axis in range(3)))
    high = Vector(tuple(max(point[axis] for point in points) for axis in range(3)))
    return low, high


def export(path):
    result = bpy.ops.export_scene.gltf(
        filepath=str(path), export_format="GLB", use_selection=True,
        export_animations=False, export_yup=True,
    )
    if result != {"FINISHED"}:
        raise RuntimeError(f"GLB export failed for {path}")


def convert(job):
    raw = load_model(job)
    depsgraph = bpy.context.evaluated_depsgraph_get()
    rotation = Matrix.Rotation(math.radians(job.get("rotateYDegrees", 0)), 4, "Z")
    meshes = []
    for obj in raw:
        evaluated = obj.evaluated_get(depsgraph)
        mesh = bpy.data.meshes.new_from_object(evaluated, preserve_all_data_layers=True, depsgraph=depsgraph)
        transform = rotation @ evaluated.matrix_world
        mesh.transform(transform)
        if transform.to_3x3().determinant() < 0:
            mesh.flip_normals()
        meshes.append(mesh)
    low, high = bounds(meshes)
    scale = job["heightMeters"] / (high.z - low.z)
    pivot = Vector(((low.x + high.x) / 2, (low.y + high.y) / 2, low.z))
    normalize = Matrix.Scale(scale, 4) @ Matrix.Translation(-pivot)

    palette = palette_material(job["palettePath"]) if job.get("palettePath") else None
    bpy.ops.object.select_all(action="DESELECT")
    objects = []
    for old, mesh in zip(raw, meshes):
        mesh.transform(normalize)
        if palette:
            mesh.materials.clear()
            mesh.materials.append(palette)
            for polygon in mesh.polygons:
                polygon.material_index = 0
        for material in mesh.materials:
            if material and material.use_nodes:
                for node in material.node_tree.nodes:
                    if node.type == "BSDF_PRINCIPLED":
                        specular = node.inputs["Specular IOR Level"]
                        if not specular.is_linked:
                            specular.default_value = 0.5
        obj = bpy.data.objects.new(job["id"] + "-" + old.name, mesh)
        bpy.context.collection.objects.link(obj)
        obj.select_set(True)
        objects.append(obj)
    bpy.context.view_layer.objects.active = objects[0]

    texture_limit = job.get("maxTextureSide", 0)
    if texture_limit:
        for image in bpy.data.images:
            width, height = image.size
            largest = max(width, height)
            if largest > texture_limit:
                ratio = texture_limit / largest
                image.scale(max(1, round(width * ratio)), max(1, round(height * ratio)))

    output = Path(job["outputDir"])
    export(output / (job["id"] + ".glb"))
    for level, ratio in enumerate(job.get("lodRatios", []), 1):
        for obj in objects:
            modifier = obj.modifiers.new("LOD", "DECIMATE")
            modifier.ratio = ratio
            modifier.use_collapse_triangulate = True
        lod_file = output / f"{job['id']}-lod{level}.glb"
        result = bpy.ops.export_scene.gltf(
            filepath=str(lod_file), export_format="GLB", use_selection=True,
            export_animations=False, export_yup=True, export_apply=True,
        )
        if result != {"FINISHED"}:
            raise RuntimeError(f"LOD export failed for {lod_file}")
        for obj in objects:
            obj.modifiers.remove(obj.modifiers["LOD"])


if __name__ == "__main__":
    for job in json.loads(Path(sys.argv[sys.argv.index("--") + 1]).read_text()):
        convert(job)
