"""Rebuild the Phase A native GLBs and meter-scaled surface maps with Blender."""
import json
import math
import struct
from pathlib import Path

import bmesh
import bpy
import numpy as np
from mathutils import Matrix

ROOT = Path(__file__).resolve().parents[2]
DEST = ROOT / "core/src/main/resources/countryside"
SOURCES = {
    "kenney": "game/assets/unpacked/kenney_furniture-kit-e67652d0932cee41/Models/GLTF format/",
    "kaykit": "game/assets/unpacked/KayKit_Restaurant_Bits_1.0_FREE-75f75f0a1ae569f3/"
              "KayKit_Restaurant_Bits_1.0_FREE/Assets/gltf/",
}
catalog = []


def linear(hex_color):
    values = bytes.fromhex(hex_color)
    return tuple((v / 255 / 12.92 if v / 255 <= .04045 else ((v / 255 + .055) / 1.055) ** 2.4) for v in values)


def material(name, color, roughness=.67, metallic=0, opacity=1):
    mat = bpy.data.materials.new(name)
    mat.diffuse_color = (*linear(color), opacity)
    mat.use_nodes = True
    shader = mat.node_tree.nodes.get("Principled BSDF")
    shader.inputs["Base Color"].default_value = mat.diffuse_color
    shader.inputs["Roughness"].default_value = roughness
    shader.inputs["Metallic"].default_value = metallic
    shader.inputs["Alpha"].default_value = opacity
    if opacity < 1:
        mat.surface_render_method = 'BLENDED'
    return mat


def import_parts(source, names):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=str(ROOT / source))
    meshes = [o for o in bpy.context.scene.objects if o.type == 'MESH']
    parts = {o.name: (o, o.matrix_world.copy()) for o in meshes if o.name in names}
    if set(parts) != set(names):
        raise ValueError(f"{source}: expected {names}, got {list(parts)}")
    for obj, transform in parts.values():
        obj.data = obj.data.copy()
        obj.data.transform(transform)
        obj.parent = None
        obj.matrix_world = Matrix.Identity(4)
    for obj in meshes:
        if obj.name not in names:
            bpy.data.objects.remove(obj, do_unlink=True)
    return {name: part[0] for name, part in parts.items()}


def remap(obj, positions, materials):
    for vert in obj.data.vertices:
        vert.co = positions(*vert.co)
    for i, mat in enumerate(obj.data.materials):
        obj.data.materials[i] = materials.get(mat.name, materials.get("*"))
    obj.data.update()


def authored(name, points, faces, mat, bevel=0):
    mesh = bpy.data.meshes.new(name)
    mesh.from_pydata(points, [], faces)
    geometry = bmesh.new()
    geometry.from_mesh(mesh)
    bmesh.ops.recalc_face_normals(geometry, faces=list(geometry.faces))
    geometry.to_mesh(mesh)
    geometry.free()
    mesh.update()
    obj = bpy.data.objects.new(name, mesh)
    bpy.context.collection.objects.link(obj)
    mesh.materials.append(mat)
    if bevel:
        chamfer = obj.modifiers.new("Rounded arrises", "BEVEL")
        chamfer.width = bevel
        chamfer.segments = 3
        chamfer.harden_normals = True
        obj.modifiers.new("Broad-face normals", "WEIGHTED_NORMAL")
    return obj


def casing(name, width, bottom, top, mat):
    # Stepped architrave profile. Adjacent runs share 45 degree miters.
    section = [(0, -.147), (0, -.182), (.015, -.221), (.062, -.221), (.076, -.204),
               (.088, -.187), (.097, -.177), (.097, -.145)]
    w = width / 2
    rings = [[(-w-u, d, bottom), (w+u, d, bottom),
              (w+u, d, top+u), (-w-u, d, top+u)] for u, d in section]
    points = [p for ring in rings for p in ring]
    faces = []
    for i in range(len(rings)):
        j = (i + 1) % len(rings)
        for side in range(1, 4):
            q = (side + 1) % 4
            faces.append((i*4+side, i*4+q, j*4+q, j*4+side))
    faces.append(tuple(range(0, len(points), 4)))
    faces.append(tuple(range(1, len(points), 4))[::-1])
    authored(name, points, faces, mat, .003)


def sill(mat):
    section = [(-.242, -.046), (-.247, -.023), (-.230, -.003), (-.170, .004),
               (-.075, .004), (-.075, -.045), (-.188, -.056)]
    points = [(x, y, z) for x in (-.599, .599) for y, z in section]
    n = len(section)
    faces = [(i, (i+1) % n, (i+1) % n+n, i+n) for i in range(n)]
    faces.extend([tuple(reversed(range(n))), tuple(range(n, 2*n))])
    authored("Bullnose sill with drip edge", points, faces, mat, .007)


def export(name, definition, source, fit):
    path = DEST / f"{name}.glb"
    bpy.ops.export_scene.gltf(filepath=str(path), export_format="GLB", export_yup=True)
    data = path.read_bytes()
    size = struct.unpack_from("<I", data, 12)[0]
    meta = json.loads(data[20:20+size])
    counts = meta["accessors"]
    triangles = sum(counts[p["indices"]]["count"] // 3 for mesh in meta["meshes"] for p in mesh["primitives"])
    catalog.append(dict(id=f"countryside.{name}", collection="countryside", target=definition,
                        model=path.name, original=source, license="CC0", fit=fit, triangles=triangles,
                        slots=[m["name"] for m in meta["materials"]]))


def window():
    source = SOURCES["kenney"] + "wallWindowSlide.glb"
    parts = import_parts(source, ["windowBottom", "windowTop"])
    bpy.data.materials["glass"].name = "donor-glass"
    mats = {"wood": material("frame", "584030"), "donor-glass": material("glass", "A8C4B6", .22, opacity=.30)}
    # Preserve the two sashes, bevel topology and UVs. Center the fit in a 1 m x 1.79 m aperture.
    for obj in parts.values():
        remap(obj, lambda x, y, z: ((x-.5)*.995/.37458, (y-.025)*2.22-.020, (z-.392708)*1.773/.66411+.008),
              mats)
    casing("Mitered window architrave", 1, 0, 1.79, material("casing", "B67B4D"))
    sill(material("sill", "D6A36B", .57))
    export("window", "window", source, [1, 1.79, .30])


def door():
    source = SOURCES["kenney"] + "doorway.glb"
    parts = import_parts(source, ["doorway(Clone)", "door"])
    remap(parts["doorway(Clone)"], lambda x,y,z: ((x-.243)*.976/.4293, (y-.04455)*2, z*2.05/.98118),
          {"wood": material("frame", "613B24")})
    remap(parts["door"], lambda x,y,z: ((x-.243)*.962/.4293, (y-.04455)*1.5, z*2.08/.98118+.012),
          {"wood": material("leaf", "70482E", .51), "metal": material("hardware", "AB7950", .48, .68)})
    leaf = parts["door"]
    leaf.data.transform(Matrix.Translation((.47, 0, 0)))
    leaf.location.x = -.47
    casing("Three-sided mitered door architrave", .994, 0, 2.10, material("casing", "B58052"))
    export("door", "door", source, [1, 2.1, .30])


def column():
    source = SOURCES["kaykit"] + "pillar_A.gltf"
    obj = import_parts(source, ["pillar_A"])["pillar_A"]
    remap(obj, lambda x,y,z: (x*.47, y*.47, z*2.75/4.1), {"*": material("structure", "825534")})
    obj.data.materials.append(material("iron-cap", "554B40", .8))
    # Preserve the modeled caps and chamfers. Separate the feet from the timber in the atlas donor.
    for face in obj.data.polygons:
        if face.center.z < .155 or face.center.z > 2.60:
            face.material_index = 1
    export("post", "column", source, [.24, 2.75, .24])


def image(name, rgb):
    height, width, _ = rgb.shape
    pixels = np.concatenate((np.clip(rgb, 0, 1), np.ones((height, width, 1))), axis=2)
    result = bpy.data.images.new(name, width, height, alpha=False)
    result.pixels.foreach_set(pixels.astype(np.float32).reshape(-1))
    result.filepath_raw = str(DEST / (name + ".png"))
    result.file_format = "PNG"
    result.save()


def maps():
    v, u = np.mgrid[0:256, 0:512] / np.array([256, 512])[:, None, None]
    quiet_grain = (np.sin(2*math.pi*(5*v + .14*np.sin(2*math.pi*u))) +
                   .35*np.cos(2*math.pi*(13*v + .32*np.sin(4*math.pi*u))))*.025
    image("timber", (.81 + quiet_grain)[:, :, None] * np.ones(3))
    row = np.floor(6*v)
    distance = np.minimum((v*6) % 1, 1-(v*6) % 1)
    seam = np.clip(distance*38, 0, 1)
    butt_joint = np.clip(np.abs(np.mod(u+row*.379+.5, 1)-.5)*235, 0, 1)
    wood = .78 + .058*np.sin(row*3.1) + quiet_grain*.7
    image("boards", (wood - (1-seam)*.26 - (1-butt_joint)*.16)[:, :, None] * np.ones(3))
    row = np.floor(4*v)
    local_u = (4*u + .5*(row % 2)) % 1
    local_v = v*4 % 1
    corner = np.hypot(np.maximum(abs(local_u-.5)-.38, 0), np.maximum(abs(local_v-.5)-.32, 0))
    mortar = np.clip((.118-corner)*45, 0, 1)
    cell = np.floor(4*u + .5*(row % 2)) % 4
    tint = .65 + .057*np.sin((cell+row*4)*2.4) + .025*np.sin(2*math.pi*(u+v))
    tint += .065*np.clip((local_v-.75)*5, 0, 1)*mortar
    image("stone", (.39*(1-mortar)+tint*mortar)[:, :, None] * np.array([1, .97, .87]))


if __name__ == "__main__":
    DEST.mkdir(parents=True, exist_ok=True)
    window()
    door()
    column()
    maps()
    (DEST / "models.json").write_text(json.dumps(catalog, indent=2) + "\n")
