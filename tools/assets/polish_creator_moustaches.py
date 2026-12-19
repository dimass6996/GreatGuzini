"""Rebuild the twelve existing creator moustache styles in Blender, in body rest space."""

import json
import math
from pathlib import Path
import struct

import bpy
import bmesh
from mathutils import Vector
from mathutils.bvhtree import BVHTree
import numpy as np

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "core/src/main/resources/character-creator"
STYLES = OUT / "moustaches"
BODY = ROOT / "core/src/main/resources/character-lab/display-body.glb"
SOURCE = ROOT / "game/Person model/Clothing/creator-moustaches.blend"
# Each half is authored from bridge to tip. Y is the height, R the vertical radius (metres).
DESIGNS = (
    ("Handlebar", [(0,1.268,.007),(.034,1.267,.014),(.074,1.258,.017),(.11,1.251,.015),(.143,1.259,.012),(.160,1.287,.008),(.149,1.304,0)]),
    ("Dapper", [(0,1.267,.007),(.035,1.263,.014),(.068,1.254,.017),(.106,1.251,.016),(.132,1.259,.011),(.146,1.275,0)]),
    ("Curled", [(0,1.269,.007),(.039,1.263,.015),(.087,1.249,.017),(.129,1.250,.014),(.160,1.267,.012),(.164,1.294,.010),(.149,1.307,.008),(.134,1.298,0)]),
    ("Chevron", [(0,1.267,.009),(.043,1.266,.019),(.086,1.255,.021),(.126,1.240,.018),(.153,1.226,0)]),
    ("Horseshoe", [(0,1.268,.008),(.043,1.265,.013),(.084,1.259,.018),(.112,1.241,.017),(.133,1.207,.014),(.136,1.188,.010),(.134,1.179,0)]),
    ("Painter", [(0,1.267,.008),(.042,1.260,.018),(.084,1.254,.022),(.116,1.250,.021),(.141,1.248,.017),(.153,1.247,0)]),
    ("Wing", [(0,1.266,.008),(.039,1.262,.015),(.079,1.253,.017),(.117,1.258,.015),(.149,1.274,.011),(.169,1.287,0)]),
    ("Country", [(0,1.269,.009),(.039,1.263,.020),(.081,1.253,.024),(.119,1.241,.022),(.148,1.228,.015),(.168,1.233,0)]),
    ("Hanging", [(0,1.269,.007),(.043,1.266,.016),(.088,1.253,.022),(.121,1.234,.019),(.141,1.207,.014),(.145,1.191,0)]),
    ("Full", [(0,1.269,.008),(.044,1.262,.022),(.083,1.253,.026),(.129,1.246,.023),(.161,1.239,.017),(.178,1.238,0)]),
    ("Pencil", [(0,1.268,.006),(.045,1.265,.009),(.079,1.258,.010),(.118,1.251,.008),(.152,1.255,0)]),
    ("Broad", [(0,1.269,.009),(.041,1.264,.021),(.088,1.251,.022),(.130,1.248,.021),(.159,1.252,.015),(.176,1.253,0)]),
)
WIDTH, HEIGHT = 81, 57
X_MIN, X_MAX = -.34, .34
Y_MIN, Y_MAX = 1.10, 1.35


def face_grid():
    raw = BODY.read_bytes()
    size = struct.unpack_from("<I", raw, 12)[0]
    doc = json.loads(raw[20:20+size])
    binary = raw[28+size:]

    def array(index, components):
        accessor = doc["accessors"][index]
        view = doc["bufferViews"][accessor["bufferView"]]
        dtype = np.dtype({5126:"<f4",5123:"<u2",5125:"<u4"}[accessor["componentType"]])
        stride = dtype.itemsize
        return np.ndarray((accessor["count"], components), dtype, binary,
                          view.get("byteOffset", 0)+accessor.get("byteOffset", 0),
                          (view.get("byteStride", components*stride), stride))

    triangles, vertices = [], []
    for mesh in doc["meshes"]:
        for primitive in mesh["primitives"]:
            positions = array(primitive["attributes"]["POSITION"], 3)
            indices = array(primitive["indices"], 1).reshape((-1,3))
            coords = positions[indices]
            chosen = (coords[:,:,1].max(axis=1)>1.07) & (coords[:,:,1].min(axis=1)<1.37) & (coords[:,:,2].max(axis=1)>.05)
            for triangle in coords[chosen]:
                triangles.append(tuple(range(len(vertices),len(vertices)+3)))
                vertices.extend(map(tuple,triangle))
    tree = BVHTree.FromPolygons(vertices, triangles, all_triangles=True)
    grid = []
    for y in np.linspace(Y_MIN,Y_MAX,HEIGHT):
        for x in np.linspace(X_MIN,X_MAX,WIDTH):
            point, _, _, _ = tree.ray_cast((x,y,.75),(0,0,-1),.7)
            grid.append(point.z if point else .12)
    (OUT/"face-depth.bin").write_bytes(struct.pack(f">{len(grid)}f",*grid))
    return grid


def depth(grid, x, y):
    u = min(WIDTH-1.00001,max(0,(x-X_MIN)/(X_MAX-X_MIN)*(WIDTH-1)))
    v = min(HEIGHT-1.00001,max(0,(y-Y_MIN)/(Y_MAX-Y_MIN)*(HEIGHT-1)))
    i,j = int(u),int(v)
    a = grid[j*WIDTH+i]*(1-u+i)+grid[j*WIDTH+i+1]*(u-i)
    b = grid[(j+1)*WIDTH+i]*(1-u+i)+grid[(j+1)*WIDTH+i+1]*(u-i)
    return a*(1-v+j)+b*(v-j)


def smooth_path(half):
    path = [(-x,y,r) for x,y,r in half[:0:-1]]+half
    rings = []
    for i in range(len(path)-1):
        a,b,c,d = [Vector(path[min(len(path)-1,max(0,j))]) for j in (i-1,i,i+1,i+2)]
        for tick in range(6):
            t = tick/6
            rings.append(.5*((2*b)+(-a+c)*t+(2*a-5*b+4*c-d)*t*t+(-a+3*b-3*c+d)*t*t*t))
    return rings+[Vector(path[-1])]


def create_shell(key, half, grid, collection, material):
    rings = smooth_path(half)
    vertices, faces = [], []
    sides = 14
    for i, center in enumerate(rings):
        x,y,r = center
        tangent = rings[min(i+1,len(rings)-1)]-rings[max(i-1,0)]
        length = math.hypot(tangent.x,tangent.y)
        normal_x,normal_y = -tangent.y/length,tangent.x/length
        fullness = max(0,r)
        thickness = fullness*.67
        if i in (0,len(rings)-1):
            vertices.append((x,-(depth(grid,x,y)+.006),y))
            continue
        for j in range(sides):
            angle = 2*math.pi*j/sides
            sx = x+normal_x*fullness*math.sin(angle)
            sy = y+normal_y*fullness*math.sin(angle)
            sz = depth(grid,sx,sy)+.004+thickness*(1+math.cos(angle))
            vertices.append((sx,-sz,sy))
    for j in range(sides):
        faces.append((0,1+j,1+(j+1)%sides))
    for i in range(len(rings)-3):
        a,b=1+i*sides,1+(i+1)*sides
        for j in range(sides):
            k=(j+1)%sides
            faces.append((a+j,b+j,b+k,a+k))
    tail=len(vertices)-1
    for j in range(sides):
        faces.append((tail-sides+j,tail,tail-sides+(j+1)%sides))
    mesh=bpy.data.meshes.new(key)
    mesh.from_pydata(vertices,[],faces)
    mesh.update()
    bm=bmesh.new()
    bm.from_mesh(mesh)
    bmesh.ops.recalc_face_normals(bm,faces=list(bm.faces))
    assert all(edge.is_manifold for edge in bm.edges)
    bm.to_mesh(mesh)
    bm.free()
    for face in mesh.polygons:
        face.use_smooth=True
    mesh.materials.append(material)
    obj=bpy.data.objects.new(key,mesh)
    collection.objects.link(obj)
    mesh.calc_loop_triangles()
    return obj, len(mesh.loop_triangles)


def main():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    STYLES.mkdir(parents=True,exist_ok=True)
    grid=face_grid()
    scene=bpy.context.scene
    scene.unit_settings.system="METRIC"
    collection=bpy.data.collections.new("Character Creator — twelve shaped moustaches")
    scene.collection.children.link(collection)
    material=bpy.data.materials.new("Clay hair")
    material.diffuse_color=(.11,.043,.018,1)
    material.use_nodes=True
    shader=material.node_tree.nodes.get("Principled BSDF")
    shader.inputs["Base Color"].default_value=material.diffuse_color
    shader.inputs["Roughness"].default_value=.69
    inventory={}
    for i,(name,profile) in enumerate(DESIGNS,1):
        key=f"mustache-{i:02d}"
        obj,tris=create_shell(key,profile,grid,collection,material)
        bpy.ops.object.select_all(action="DESELECT")
        obj.select_set(True)
        bpy.context.view_layer.objects.active=obj
        bpy.ops.export_scene.gltf(filepath=str(STYLES/(key+".glb")),export_format="GLB",
                                  use_selection=True,use_active_scene=True,export_yup=True)
        inventory[key]={"style":name,"triangles":tris}
    (STYLES/"inventory.json").write_text(json.dumps(inventory,indent=2)+"\n")
    bpy.ops.wm.save_as_mainfile(filepath=str(SOURCE))
    print("Validated closed geometry for",len(inventory),"styles")


if __name__ == "__main__":
    main()
