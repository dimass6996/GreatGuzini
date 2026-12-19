"""Split, fit and optimize the supplied Character Customization Lab assets in Blender."""
import copy
from io import BytesIO
import json
from pathlib import Path
import struct
import sys
import zipfile

import bpy
import bmesh
import numpy as np
from mathutils import Vector
from mathutils.bvhtree import BVHTree
from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
PERSON = ROOT / "game" / "Person model"
DETAILS = PERSON / "details"
OUT = ROOT / "core/src/main/resources/character-lab"
PARTS = OUT / "parts"
CATALOG = []
INVENTORY = []


def unpack():
    for archive in sorted(DETAILS.glob("*.zip")):
        where = DETAILS / "unpacked" / archive.stem
        with zipfile.ZipFile(archive) as source:
            for entry in source.infolist():
                if not (where / entry.filename).resolve().is_relative_to(where.resolve()):
                    raise ValueError(f"Invalid archive path: {entry.filename}")
            if not all((where / info.filename).exists() for info in source.infolist()):
                source.extractall(where)


def select(*objects):
    bpy.ops.object.select_all(action="DESELECT")
    for item in objects:
        item.select_set(True)
    bpy.context.view_layer.objects.active = objects[0]


def mesh_arrays(mesh):
    p = np.empty(len(mesh.vertices)*3, np.float32)
    mesh.vertices.foreach_get("co", p)
    f = np.empty(len(mesh.polygons)*3, np.int32)
    mesh.polygons.foreach_get("vertices", f)
    return p.reshape((-1, 3)), f.reshape((-1, 3))


def read_pack(prefix):
    file = next((DETAILS / "unpacked").glob(prefix+"*/base_basic_pbr.glb"))
    bpy.ops.import_scene.gltf(filepath=str(file), merge_vertices=True)
    obj = bpy.context.selected_objects[0]
    p, f = mesh_arrays(obj.data)
    tex = next(node.image for node in obj.active_material.node_tree.nodes
               if node.type == "TEX_IMAGE" and "diffuse" in node.image.name)
    image = np.array(Image.open(BytesIO(bytes(tex.packed_file.data))).convert("RGB"))
    h, w, _ = image.shape
    uv = np.empty(len(obj.data.loops)*2, np.float32)
    obj.data.uv_layers.active.data.foreach_get("uv", uv)
    u, v = uv.reshape((-1, 2)).T
    # Native Blender UV is bottom-up; PNG image rows run top-down.
    rgb = image[np.clip(((1-v)*h).astype(int), 0, h-1), np.clip((u*w).astype(int), 0, w-1)]
    rgb = rgb.reshape((-1, 3, 3)).astype(np.float32)/255
    bpy.data.objects.remove(obj, do_unlink=True)
    return p, f, rgb


def linear(rgb):
    return np.where(rgb <= .04045, rgb/12.92, ((rgb+.055)/1.055)**2.4)


def visible_material(name, roughness, metallic=0, use_colors=True):
    mat = bpy.data.materials.get(name) or bpy.data.materials.new(name)
    mat.use_nodes = True
    shader = mat.node_tree.nodes.get("Principled BSDF")
    shader.inputs["Roughness"].default_value = roughness
    shader.inputs["Metallic"].default_value = metallic
    if use_colors and not shader.inputs["Base Color"].is_linked:
        color = mat.node_tree.nodes.new("ShaderNodeVertexColor")
        color.layer_name = "Color"
        mat.node_tree.links.new(color.outputs["Color"], shader.inputs["Base Color"])
    return mat


def new_piece(identifier, pack, face_mask, budget, min_island=14, neutral=False):
    p, f, c = pack
    src = f[face_mask]
    used, simple = np.unique(src.reshape(-1), return_inverse=True)
    mesh = bpy.data.meshes.new(identifier)
    mesh.from_pydata(p[used].tolist(), [], simple.reshape((-1, 3)).tolist())
    obj = bpy.data.objects.new(identifier, mesh)
    bpy.context.collection.objects.link(obj)
    colors = mesh.color_attributes.new(name="Color", type="FLOAT_COLOR", domain="CORNER")
    rgb = c[face_mask].reshape((-1, 3))
    if neutral:
        value = rgb.mean(axis=1)
        low, high = np.quantile(value, [.10, .95])
        tint = .47+.53*np.clip((value-low)/max(.10, high-low), 0, 1)
        rgb = np.repeat(tint[:, None], 3, axis=1)
    rgba = np.c_[linear(rgb), np.ones(len(rgb), dtype=np.float32)].astype(np.float32)
    colors.data.foreach_set("color", rgba.reshape(-1))
    mesh.color_attributes.active_color = colors

    bm = bmesh.new()
    bm.from_mesh(mesh)
    bmesh.ops.remove_doubles(bm, verts=list(bm.verts), dist=.000018)
    # Independent connected parts such as laces and buckles survive; sparse crumbs are removed.
    seen = set()
    for entry in list(bm.verts):
        if entry in seen or not entry.is_valid:
            continue
        seen.add(entry)
        todo = [entry]
        verts = []
        while todo:
            current = todo.pop()
            verts.append(current)
            for edge in current.link_edges:
                nxt = edge.other_vert(current)
                if nxt not in seen:
                    todo.append(nxt)
                    seen.add(nxt)
        if len(verts) < min_island:
            bmesh.ops.delete(bm, geom=verts, context="VERTS")
    bmesh.ops.recalc_face_normals(bm, faces=list(bm.faces))
    bm.to_mesh(mesh)
    bm.free()

    before = len(src)
    if len(mesh.polygons) > budget:
        select(obj)
        mod = obj.modifiers.new("Silhouette-preserving reduction", "DECIMATE")
        mod.ratio = budget/len(mesh.polygons)
        bpy.ops.object.modifier_apply(modifier=mod.name)
    for poly in mesh.polygons:
        poly.use_smooth = True
    mesh.update()
    if len(mesh.polygons)<100:
        raise ValueError(f"Empty or invalid part {identifier}: {len(mesh.polygons)}")
    return obj, before


def coords(obj):
    co = np.empty(len(obj.data.vertices)*3, np.float32)
    obj.data.vertices.foreach_get("co", co)
    return co.reshape((-1, 3))


def write_coords(obj, co):
    obj.data.vertices.foreach_set("co", np.asarray(co, dtype=np.float32).reshape(-1))
    obj.data.update()


def bounds(obj):
    co = coords(obj)
    return co.min(0), co.max(0)


def remap(co, low, high):
    lo, hi = co.min(0), co.max(0)
    return (co-lo)/np.maximum(.00001, hi-lo)*(np.asarray(high)-low)+low


def reregulate(obj):
    bm = bmesh.new()
    bm.from_mesh(obj.data)
    bmesh.ops.recalc_face_normals(bm, faces=list(bm.faces))
    bm.to_mesh(obj.data)
    bm.free()
    obj.data.update()


def save(name, label, slot, obj, before, pack, joint=None, tint=False, mask=None, rig=None):
    if rig:
        select(rig, obj)
    else:
        select(obj)
    output = PARTS / (name+".glb")
    bpy.ops.export_scene.gltf(filepath=str(output), use_selection=True, export_animations=False, export_skins=bool(rig),
                              export_vertex_color="MATERIAL", export_def_bones=False)
    entry = dict(id=name, title=label, slot=slot, files=[name+".glb"], bones=[] if rig else [joint],
                 tint=tint, hides=mask or [], triangles=len(obj.data.polygons))
    INVENTORY.append(dict(id=name, source=pack, before=before, after=len(obj.data.polygons),
                          bounds=[np.round(v, 4).tolist() for v in bounds(obj)]))
    bpy.data.objects.remove(obj, do_unlink=True)
    return entry


def face_centers(pack):
    return pack[0][pack[1]].mean(axis=1)


def mustaches(pack, body_tree):
    p = face_centers(pack)
    rows = np.digitize(p[:, 2], [.266, .550, .895])
    cols = np.digitize(p[:, 0], [-.303, .311])
    labels = ["Handlebar", "Dapper", "Curled", "Chevron", "Horseshoe", "Painter",
              "Wing", "Country", "Hanging", "Full", "Pencil", "Broad"]
    widths = [.31, .283, .304, .325, .316, .307, .31, .333, .323, .36, .302, .344]
    for row in range(4):
        for col in range(3):
            i = row*3+col
            identifier = f"mustache-{i+1:02}"
            obj, before = new_piece(identifier, pack, (rows == 3-row) & (cols == col), 1550, neutral=True)
            co=coords(obj)
            aspect=np.ptp(co[:,2])/np.ptp(co[:,0])
            height=np.clip(widths[i]*aspect, .033, .097)
            co=remap(co, [-widths[i]/2,0,1.306-height], [widths[i]/2,1,1.306])
            for v in co:
                x,y,z=map(float,v)
                location,_,_,_=body_tree.ray_cast(Vector((x,-1.5,z)),Vector((0,1,0)),3)
                # The glued surface follows the cheeks. Pull the centre below the nose instead of
                # making the moustache protrude from its tip.
                front=location.y if location is not None else -.28
                front=np.clip(front,-.396+.11*abs(x),-.239+.05*abs(x))
                v[1]=front+.010-(1-y)*.036
            write_coords(obj,co)
            obj.data.materials.append(visible_material("Facial hair", .90))
            CATALOG.append(save(identifier,labels[i],"facial",obj,before,"66e19a13","head",True))


def hats(pack):
    p = face_centers(pack)
    rows = p[:,2] > .29
    cols = np.digitize(p[:,0], [-.543, -.192, .163, .542])
    names = ["Driver cap", "Sand baseball cap", "Ribbed knit cap", "Olive bucket hat", "Brown flat cap"]
    widths = [.713,.681,.641,.695,.709]
    heights = [.301,.301,.360,.31,.290]
    for row in range(2):
        for col in range(5):
            i = row*5+col
            identifier = f"hat-{i+1:02}"
            obj, before = new_piece(identifier, pack, (rows == (row==0)) & (cols == col), 3300,min_island=28)
            co=coords(obj)
            w=widths[col]
            z=1.473 if col!=2 else 1.495
            # The grid includes two orientations/versions of each design. Preserve and fit both.
            depth=.66 if col==2 else .754
            co=remap(co,[-w/2,-depth/2-.022,z],[w/2,depth/2-.022,z+heights[col]])
            co[:,2] += np.clip(-(co[:,1]+.025)*.18,-.025,.053)
            write_coords(obj,co)
            obj.data.materials.append(visible_material("Hat fabric", .81))
            CATALOG.append(save(identifier,names[col]+(" · B" if row else ""),"hat",obj,before,"f5928dff","head",True))


def donor_hair(pack, base_tree):
    p=face_centers(pack)
    r,g,blue_channel=pack[2].mean(axis=1).T
    x,y,z=p.T
    # The donor head is fused into its cap. Isolate the actual brown side/back coiffure
    # and keep the exposed scalp that belongs to the base character.
    hair=(z>1.17)&(z<1.505)&((y>.105)|((abs(x)>.36)&(y>.038)))&(r<.61)&(r>blue_channel*1.35)&(g>.085)
    obj,before=new_piece("sideburns",pack,hair,3900,min_island=90,neutral=True)
    points=coords(obj)
    for v in points:
        v[2]=min(1.622,v[2]+.102)
        direction=Vector((float(v[0]),float(v[1]-.010),0))
        if direction.length>.03:
            direction.normalize()
            center=Vector((0,.010,float(v[2])))
            hit,_,_,_=base_tree.ray_cast(center+direction*1.1,-direction,1.1)
            if hit is not None:
                v[0]=hit.x+direction.x*.010
                v[1]=hit.y+direction.y*.010
    write_coords(obj,points)
    obj.data.materials.append(visible_material("Hair", .87))
    CATALOG.append(save("sideburns","Sideburns and nape","hair",obj,before,"b27a3b1f","head",True))


def split_body(original, target):
    # Split the approved primitive by material visibility only. Transforms, geometry, UV,
    # weights and animation accessors are kept byte-identical.
    with original.open("rb") as file:
        header=file.read(12)
        length,_=struct.unpack("<I4s",file.read(8))
        doc=json.loads(file.read(length))
        length,_=struct.unpack("<I4s",file.read(8))
        data=bytearray(file.read(length))

    def accessor(i):
        a=doc["accessors"][i]
        view=doc["bufferViews"][a["bufferView"]]
        dim={"SCALAR":1,"VEC2":2,"VEC3":3,"VEC4":4}[a["type"]]
        dtype=np.dtype({5121:"u1",5123:"<u2",5125:"<u4",5126:"<f4"}[a["componentType"]])
        return np.ndarray((a["count"],dim),dtype, data,view.get("byteOffset",0)+a.get("byteOffset",0),
                          (view.get("byteStride",dim*dtype.itemsize),dtype.itemsize)).copy()

    def append(i, values, usage):
        while len(data)%4: data.append(0)
        view=len(doc["bufferViews"])
        doc["bufferViews"].append(dict(buffer=0,byteOffset=len(data),byteLength=values.nbytes,target=usage))
        data.extend(values.tobytes())
        index=len(doc["accessors"])
        a=copy.deepcopy(doc["accessors"][i])
        a.update(bufferView=view,byteOffset=0,count=len(values))
        if "min" in a: a["min"]=values.min(axis=0).tolist()
        if "max" in a: a["max"]=values.max(axis=0).tolist()
        doc["accessors"].append(a)
        return index

    entry=doc["meshes"][0]["primitives"][0]
    attributes={name:accessor(i) for name,i in entry["attributes"].items()}
    coords=attributes["POSITION"]
    i=entry["indices"]
    indices=accessor(i).reshape((-1,3))
    x,z,y=coords[indices].mean(axis=1).T
    front_to_back=-y
    neckline=1.075+.064*np.clip((front_to_back+.235)/.58,0,1)+.053*np.clip((abs(x)-.235)/.180,0,1)
    foot=z<.199
    waist=(z>=.477)&(z<.532)&(abs(x)<.52)
    thighs=(z>=.267)&(z<.477)&(abs(x)<.48)
    shins=(z>=.199)&(z<.267)&(abs(x)<.48)
    shoulder=.022*np.clip((abs(x)-.242)/.115,0,1)
    shoulder+=.023*np.clip((abs(x)-.357)/.070,0,1)
    aperture=np.hypot(x/.391,(front_to_back-.044)/.350)
    closed=np.clip((aperture-.955)/.170,0,1)
    below_collar=1.026+.050*np.clip((front_to_back+.302)/.695,0,1)
    covered_top=(1-closed)*below_collar+closed*(neckline-.004+shoulder)
    upper=(z>=.520)&(z<covered_top)&~waist
    torso=upper&(abs(x)<.537)
    # Keep a generous run of approved skin inside the open cuffs. This keeps the
    # cut at the back of the cuff invisible when viewed from below during a clip.
    short_sleeves=upper&~torso&(abs(x)<.565-.37*(.94-z))
    long_sleeves=upper&~torso&~short_sleeves&(abs(x)<.689-.42*(.849-z))
    doc["meshes"][0]["primitives"]=[]
    keep=~(foot|waist|thighs|shins|torso|short_sleeves|long_sleeves)
    for name, mask in [("Skin",keep),("BareFeet",foot),("Waist",waist),("Thighs",thighs),("Shins",shins),
                       ("Torso",torso),("ShortSleeves",short_sleeves),("LongSleeves",long_sleeves)]:
        primitive=copy.deepcopy(entry)
        material=copy.deepcopy(doc["materials"][0])
        material["name"]=name
        primitive["material"]=len(doc["materials"])
        doc["materials"].append(material)
        # gdx-gltf computes tangents within each primitive's local vertex range.
        used, local=np.unique(indices[mask].reshape(-1),return_inverse=True)
        primitive["indices"]=append(i,local.astype(indices.dtype).reshape((-1,1)),34963)
        primitive["attributes"]={name:append(entry["attributes"][name],values[used],34962)
                                 for name,values in attributes.items()}
        doc["meshes"][0]["primitives"].append(primitive)
    doc["buffers"][0]["byteLength"]=len(data)
    text=json.dumps(doc,separators=(",",":")).encode()
    text+=b" "*((-len(text))%4)
    while len(data)%4: data.append(0)
    target.write_bytes(struct.pack("<4sII",b"glTF",2,28+len(text)+len(data))+
                       struct.pack("<I4s",len(text),b"JSON")+text+
                       struct.pack("<I4s",len(data),b"BIN\x00")+data)


def main():
    unpack()
    PARTS.mkdir(parents=True,exist_ok=True)
    bpy.ops.wm.open_mainfile(filepath=str(PERSON/"Rigged/village-character.blend"))
    rig=next(o for o in bpy.context.scene.objects if o.type=="ARMATURE")
    base=next(o for o in rig.children if o.type=="MESH")
    rig.animation_data_clear()
    rig.data.pose_position="REST"
    points,faces=mesh_arrays(base.data)
    tree=BVHTree.FromPolygons(points.tolist(),faces.tolist(),all_triangles=True)
    mustaches(read_pack("66e19a13"),tree)
    hats(read_pack("f5928dff"))
    donor_hair(read_pack("b27a3b1f"),tree)
    (OUT/"catalog.json").write_text(json.dumps(CATALOG,indent=2,ensure_ascii=False)+"\n")
    (DETAILS/"prepared-inventory.json").write_text(json.dumps(INVENTORY,indent=2,ensure_ascii=False)+"\n")
    print(f"PREPARED {len(CATALOG)} accessories with {len(INVENTORY)} independent files",flush=True)
    sys.path.insert(0,str(Path(__file__).resolve().parent))
    from prepare_character_clothes import export_tailored
    export_tailored()


if __name__=="__main__":
    main()
