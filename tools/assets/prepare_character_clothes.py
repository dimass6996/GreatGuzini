"""Tailor the approved VILLAGE body in Blender and export modular skinned garments.

Run with Blender 4.5 in background mode or its bpy Python package. Use --tracksuit-only
for the initial fitting pass. Runtime pieces contain the same armature and no duplicate clips.
"""
import argparse
from collections import Counter
import json
from pathlib import Path
import sys

import bpy
import bmesh
import numpy as np
from mathutils import Vector
from mathutils.bvhtree import BVHTree
from mathutils.geometry import barycentric_transform

sys.path.insert(0, str(Path(__file__).resolve().parent))
from prepare_character_details import OUT, PARTS, PERSON, DETAILS, mesh_arrays, select, split_body
from prepare_character_footwear import export_footwear

SOURCE = PERSON / "Rigged"
CLOTHES = PERSON / "Clothing"
NAMES = ("Fabric", "Trim", "Binding", "Seam", "Hardware", "Button", "Lining")
BASE_COLORS = ("d0d0d0", "faf2e5", "888888", "525a66", "a9b5b8", "d7c6aa", "606060")
ROUGHNESS = (.84, .80, .89, .86, .38, .51, .93)
MAIN, TRIM, BIND, SEAM, METAL, BUTTON, LINING = range(len(NAMES))


def saturate(value):
    return np.clip(value, 0, 1)


class Surface:
    def __init__(self, base):
        raw, faces = mesh_arrays(base.data)
        self.source = BVHTree.FromPolygons(raw.tolist(), faces.tolist(), all_triangles=True)
        self.source_points = raw
        self.source_faces = faces
        self.groups = [group.name for group in base.vertex_groups]
        self.weights = np.zeros((len(raw), len(self.groups)))
        for vertex in base.data.vertices:
            for group in vertex.groups:
                self.weights[vertex.index, group.group] = group.weight

        # Reconstruct a regular closed surface from the noisy, split scan triangles.
        # Only this disposable fitting form is remeshed. The game continues to use the approved skin.
        mesh = bpy.data.meshes.new("Tailoring form")
        mesh.from_pydata(raw,[],faces)
        form = bpy.data.objects.new("Tailoring form",mesh)
        bpy.context.collection.objects.link(form)
        select(form)
        mesh.remesh_voxel_size = .020
        bpy.ops.object.voxel_remesh()
        smooth = form.modifiers.new("Smooth tailoring form","SMOOTH")
        smooth.factor = .62
        smooth.iterations = 5
        bpy.ops.object.modifier_apply(modifier=smooth.name)
        form.data.calc_loop_triangles()
        self.coordinates = np.array([vertex.co[:] for vertex in form.data.vertices])
        self.faces = [tuple(face.vertices) for face in form.data.polygons]
        bpy.data.objects.remove(form,do_unlink=True)


    def skin_weights(self,point):
        hit, _, face, _ = self.source.find_nearest(point)
        corners = self.source_faces[face]
        coeff = barycentric_transform(hit, *(Vector(self.source_points[i]) for i in corners),
                                      Vector((1,0,0)), Vector((0,1,0)), Vector((0,0,1)))
        return saturate(np.array(coeff)) @ self.weights[corners]

    def transfer(self, obj, rig, fitting=None):
        groups = [obj.vertex_groups.new(name=name) for name in self.groups]
        for vertex in obj.data.vertices:
            if fitting is None:
                blend=self.skin_weights(vertex.co)
            else:
                shell,fitted,weights,triangles = fitting
                on_shell, _, shell_face, _ = shell.find_nearest(vertex.co)
                corners = triangles[shell_face]
                coeff=barycentric_transform(on_shell, *(fitted[i] for i in corners),
                                            Vector((1,0,0)), Vector((0,1,0)), Vector((0,0,1)))
                blend=saturate(np.array(coeff)) @ weights[list(corners)]
            top = np.argsort(blend)[-4:]
            total = blend[top].sum()
            if total <= 1e-7:
                raise RuntimeError(f"No weights for {obj.name} vertex {vertex.index}")
            for group in top:
                if blend[group] > 1e-7:
                    groups[group].add([vertex.index], float(blend[group]/total), "REPLACE")
        obj.parent = rig
        obj.modifiers.new("Approved character weights", "ARMATURE").object = rig


class Garment:
    def __init__(self, skin, rig, kind):
        self.skin, self.rig, self.kind = skin, rig, kind
        self.points, self.faces, self.materials = [], [], []
        self.boundaries = []

    def add(self, face, material):
        if len(set(face)) >= 3:
            self.faces.append(tuple(face))
            self.materials.append(material)

    def fit(self, upper, short):
        from character_clothing_patterns import create_pattern
        create_pattern(self,upper,short)
        self.compact()
        mesh=bpy.data.meshes.new("Sewn garment panels")
        mesh.from_pydata(self.points,[],self.faces)
        bm=bmesh.new()
        bm.from_mesh(mesh)
        for f,material in zip(bm.faces,self.materials):
            f.material_index=material
        bmesh.ops.recalc_face_normals(bm,faces=list(bm.faces))
        bm.to_mesh(mesh)
        bm.free()
        self.points=[v.co.copy() for v in mesh.vertices]
        self.faces=[tuple(f.vertices) for f in mesh.polygons]
        self.materials=[f.material_index for f in mesh.polygons]
        bpy.data.meshes.remove(mesh)
        self.boundaries=self.open_edges()
        expected=4 if upper else 3
        if len(self.boundaries)!=expected:
            raise RuntimeError(f"{self.kind}: expected {expected} openings, got {len(self.boundaries)}")

        neighbors=[set() for _ in self.points]
        for face in self.faces:
            for a,b in zip(face,face[1:]+face[:1]):
                neighbors[a].add(b)
                neighbors[b].add(a)
        around=[list(ids) if ids else [i] for i,ids in enumerate(neighbors)]
        # Small local clearance corrections from the body retain the authored
        # silhouette. Keep collar/fork probes on their own side of the opening.
        cover=BVHTree.FromPolygons(self.skin.coordinates.tolist(),self.skin.faces)
        delta=np.zeros((len(self.points),3))
        for i,p in enumerate(self.points):
            hit,n,_,dist=cover.find_nearest(p)
            signed=(p-hit).dot(n)
            if signed<.016 and dist<.066:
                delta[i]=n*min(.038,.016-signed)
        for _ in range(3):
            delta=.56*delta+.44*np.array([delta[ids].mean(axis=0) for ids in around])
        self.points=[p+Vector(d) for p,d in zip(self.points,delta)]
        if upper:
            sewing=np.array([.63 if .395<abs(p.x)<.572 and .755<p.z<1.018 else 0 for p in self.points])
            points=np.array(self.points)
            for _ in range(5):
                average=np.array([points[ids].mean(axis=0) for ids in around])
                points+=(average-points)*sewing[:,None]
            self.points=[Vector(p) for p in points]
        triangles=[(f[0],f[i],f[i+1]) for f in self.faces for i in range(1,len(f)-1)]
        fitted=self.points.copy()
        weights=np.array([self.skin.skin_weights(p) for p in fitted])
        for _ in range(4):
            weights=.53*weights+.47*np.array([weights[ids].mean(axis=0) for ids in around])
        self.fitting=(BVHTree.FromPolygons(fitted,triangles,all_triangles=True),fitted,weights,triangles)

    def compact(self):
        used = sorted({i for face in self.faces for i in face})
        remap = {i:j for j,i in enumerate(used)}
        self.points = [self.points[i] for i in used]
        self.faces = [tuple(remap[i] for i in face) for face in self.faces]

    def open_edges(self):
        counts = Counter(tuple(sorted((a,b))) for face in self.faces for a,b
                         in zip(face,face[1:]+face[:1]))
        directed = [(a,b) for face in self.faces for a,b in zip(face,face[1:]+face[:1])
                    if counts[tuple(sorted((a,b)))] == 1]
        following = dict(directed)
        loops = []
        while following:
            start = next(iter(following))
            edge = [start]
            while edge[-1] in following:
                nxt = following.pop(edge[-1])
                if nxt == start:
                    if len(edge)>7:
                        loops.append(edge)
                    break
                edge.append(nxt)
        return loops

    def snapshot(self):
        return BVHTree.FromPolygons(self.points,self.faces)

    def line_shell(self):
        """Close the volume by sewing the inner wall to the existing cuffs and hems."""
        count=len(self.points)
        outer=self.faces.copy()
        thickness=.013 if self.kind in {"jacket","trousers"} else .009
        normals=[Vector() for _ in self.points]
        for face in outer:
            origin=self.points[face[0]]
            area=sum(((self.points[a]-origin).cross(self.points[b]-origin)
                      for a,b in zip(face[1:-1],face[2:])),Vector())
            for i in face:
                normals[i]+=area
        self.points.extend(p-n.normalized()*thickness for p,n in zip(self.points.copy(),normals))
        for face in outer:
            self.add(tuple(i+count for i in reversed(face)),LINING)
        for loop in self.boundaries:
            for a,b in zip(loop,loop[1:]+loop[:1]):
                self.add((b,a,a+count,b+count),BIND)

    def patch_on_front(self, surface, outline, material, lift=.008, loft=.019, neck=False):
        cx = sum(x for x,_ in outline)/len(outline)
        cz = sum(z for _,z in outline)/len(outline)
        center = len(self.points)
        # Round the edge of a padded panel and return it into its sewn outline.
        rings=((0,lift+loft),(.64,lift+loft*.86),(.90,lift+loft*.53),(1,lift),(1,-.005))
        for radius,rise in rings:
            for x,z in ([(cx,cz)] if not radius else outline):
                pos = Vector((cx+(x-cx)*radius,-1.2,cz+(z-cz)*radius))
                hit, normal, _, _ = surface.ray_cast(pos,Vector((0,1,0)),1.6)
                if neck:
                    # Near the open neckline, slide the top of the collar down to the
                    # front panel instead of projecting through the neck to the rear.
                    while pos.z>z-.036 and (hit is None or normal.y>-.18):
                        pos.z-=.006
                        hit, normal, _, _ = surface.ray_cast(pos,Vector((0,1,0)),1.6)
                if hit is None:
                    del self.points[center:]
                    return
                self.points.append(hit+normal*rise)
        size=len(outline)
        for i in range(size):
            j=(i+1)%size
            self.add((center,center+1+j,center+1+i), material)
            for row in range(len(rings)-2):
                a=center+1+row*size
                self.add((a+i,a+j,a+size+j,a+size+i), material)
        end=center+1+(len(rings)-2)*size
        self.add(tuple(end+i for i in range(size-1,-1,-1)),material)

    def tube(self, path, width, material, sides=8):
        if len(path)<2:
            return
        start=len(self.points)
        for i,p in enumerate(path):
            tang=(path[min(i+1,len(path)-1)]-path[max(0,i-1)]).normalized()
            right=tang.cross(Vector((0,1,0))).normalized()
            front=right.cross(tang).normalized()
            for a in range(sides):
                angle=2*np.pi*a/sides
                self.points.append(p+width*(right*np.cos(angle)+front*np.sin(angle)))
        for i in range(len(path)-1):
            for j in range(sides):
                k=(j+1)%sides
                a=start+i*sides
                self.add((a+j,a+k,a+sides+k,a+sides+j),material)
        self.add(tuple(start+j for j in range(sides-1,-1,-1)),material)
        start+=(len(path)-1)*sides
        self.add(tuple(start+j for j in range(sides)),material)

    def line(self, surface, xz, radius, material, lift=.004, back=False):
        path=[]
        sign=1 if back else -1
        for x,z in xz:
            hit,n,_,_=surface.ray_cast(Vector((x,sign*1.2,z)),Vector((0,-sign,0)),1.6)
            if hit is not None:
                path.append(hit+n*lift)
        self.tube(path,radius,material)

    def placket(self,surface,bottom,top,width,material):
        half=width/2
        heights=np.linspace(bottom,top,17)
        outline=[(-half,z) for z in heights]+[(half,z) for z in reversed(heights)]
        self.patch_on_front(surface,outline,material,.005,.012)

    def button(self,surface,z):
        p,n,_,_=surface.ray_cast(Vector((0,-1.2,z)),Vector((0,1,0)),1.6)
        if p is None:
            return
        across=Vector((1,0,0))
        up=n.cross(across).normalized()
        start=len(self.points)
        profiles=((.012,.013),(.014,.019),(.013,.026),(.008,.028))
        sides=12
        for radius,depth in profiles:
            for a in range(sides):
                angle=2*np.pi*a/sides
                self.points.append(p+depth*n+radius*(across*np.cos(angle)+up*np.sin(angle)))
        for row in range(len(profiles)-1):
            for i in range(sides):
                j=(i+1)%sides
                a=start+row*sides
                self.add((a+i,a+j,a+sides+j,a+sides+i),BUTTON)
        last=start+(len(profiles)-1)*sides
        self.add(tuple(last+i for i in range(sides)),BUTTON)
        self.add(tuple(start+i for i in range(sides-1,-1,-1)),BUTTON)

    def decorate(self):
        surface=self.snapshot()
        self.line_shell()
        if self.kind=="jacket":
            self.placket(surface,.540,1.055,.046,SEAM)
            for x in (-.006,.006):
                self.line(surface,[(x,z) for z in np.linspace(.551,1.049,27)],.0045,METAL,.016)
            for z in np.linspace(.558,1.038,24):
                self.line(surface,[(-.008,z),(.008,z)],.003,METAL,.019)
            self.patch_on_front(surface,[(-.013,1.055),(.014,1.054),(.016,1.007),
                                (.007,.994),(-.012,.998),(-.018,1.030)],METAL,.024,.016)
            for side in (-1,1):
                pocket=[(side*x,z) for x,z in [(.200,.687),(.224,.712),(.264,.710),
                                               (.387,.595),(.371,.561),(.331,.561)]]
                self.patch_on_front(surface,pocket,BIND,.006,.020)
                self.line(surface,[(side*x,z) for x,z in zip(np.linspace(.240,.349,12),
                    np.linspace(.691,.588,12))],.005,SEAM,.030)
            self.line(surface,[(x,.982-.23*abs(x)) for x in np.linspace(-.421,.421,43)],
                      .005,BIND,.003,back=True)
        elif self.kind=="trousers":
            for side in (-1,1):
                self.line(surface,[(side*x,z) for x,z in zip(np.linspace(.265,.33,9),
                    np.linspace(.507,.433,9))],.007,SEAM,.010)
        elif self.kind=="shirt":
            self.placket(surface,.550,1.052,.051,BIND)
            for z in (.605,.705,.805,.902,.98):
                self.button(surface,z)
            for side in (-1,1):
                collar=[(side*x,z) for x,z in
                        [(.013,1.028),(.054,1.062),(.134,1.084),(.210,1.083),(.253,1.049),
                         (.229,.997),(.165,.949),(.121,.928),(.090,.947),(.057,.974)]]
                self.patch_on_front(surface,collar,TRIM,.014,.023,neck=True)
            self.line(surface,[(x,.960-.19*abs(x)) for x in np.linspace(-.400,.400,41)],
                      .004,BIND,.003,back=True)
        elif self.kind=="slacks":
            self.button(surface,.514)
            for side in (-1,1):
                self.line(surface,[(side*x,z) for x,z in zip(np.linspace(.289,.337,9),
                    np.linspace(.514,.427,9))],.006,SEAM,.008)
                self.line(surface,[(side*.162,z) for z in np.linspace(.495,.548,6)],
                          .010,BIND,.017)
        elif self.kind=="garden-top":
            pocket=[(-.110,.868),(-.229,.881),(-.258,.865),(-.254,.764),
                    (-.231,.746),(-.178,.736),(-.114,.753),(-.098,.770)]
            self.patch_on_front(surface,pocket,TRIM,.005,.025)
            self.line(surface,[(x,.843+.084*(-x-.110)) for x in np.linspace(-.231,-.120,14)],
                      .004,BIND,.029)
        elif self.kind=="garden-shorts":
            for side in (-1,1):
                pocket=[(side*x,z) for x,z in [(.210,.467),(.312,.461),(.367,.426),
                                               (.334,.330),(.298,.315),(.230,.329),(.200,.348)]]
                self.patch_on_front(surface,pocket,BIND,.005,.023)
                self.line(surface,[(side*x,z) for x,z in zip(np.linspace(.218,.341,12),
                    np.linspace(.452,.411,12))],.005,SEAM,.022)

    def object(self, collection, title):
        self.compact()
        mesh=bpy.data.meshes.new(title+" · shell")
        mesh.from_pydata(self.points,[],self.faces)
        obj=bpy.data.objects.new(title,mesh)
        collection.objects.link(obj)
        for material in self.names():
            mesh.materials.append(material)
        for face,index in zip(mesh.polygons,self.materials):
            face.material_index=index
            face.use_smooth=True
        # Normalize the winding of closed fabric layers, hardware and pockets.
        bm=bmesh.new()
        bm.from_mesh(mesh)
        bmesh.ops.remove_doubles(bm,verts=list(bm.verts),dist=.000004)
        bmesh.ops.recalc_face_normals(bm,faces=list(bm.faces))
        bm.to_mesh(mesh)
        bm.free()
        mesh.update()
        mesh.calc_loop_triangles()
        self.skin.transfer(obj,self.rig,self.fitting)
        return obj

    @staticmethod
    def names():
        def linear(v):
            return v/12.92 if v<=.04045 else ((v+.055)/1.055)**2.4
        for name,hex_value,rough in zip(NAMES,BASE_COLORS,ROUGHNESS):
            mat=bpy.data.materials.get(name)
            if mat is None:
                mat=bpy.data.materials.new(name)
                mat.use_nodes=True
                color=tuple(linear(int(hex_value[i:i+2],16)/255) for i in (0,2,4))+(1,)
                mat.diffuse_color=color
                shader=mat.node_tree.nodes.get("Principled BSDF")
                shader.inputs["Base Color"].default_value=color
                shader.inputs["Roughness"].default_value=rough
                shader.inputs["Metallic"].default_value=.48 if name=="Hardware" else 0
            yield mat


GARMENTS = [
    ("jacket","Three-stripe track jacket","upper",False,["Torso","ShortSleeves","LongSleeves"]),
    ("trousers","Three-stripe track pants","lower",False,["Waist","Thighs","Shins"]),
    ("shirt","Collared summer shirt","upper",True,["Torso","ShortSleeves"]),
    ("slacks","Tailored trousers","lower",False,["Waist","Thighs","Shins"]),
    ("garden-top","Pocket T-shirt","upper",True,["Torso","ShortSleeves"]),
    ("garden-shorts","Canvas shorts","lower",True,["Waist","Thighs"]),
]


def shoe_liners(skin,rig,collection):
    """Round sock cuffs cover the opening of rigid shoes during ankle flexion."""
    identifier = "shoe-liners"
    mesh = bpy.data.meshes.new("Closed shoe liners")
    points, faces = [], []
    profiles = [(.127,.096,-.058,.173),(.159,.113,-.084,.210),
                (.196,.128,-.110,.242),(.225,.135,-.113,.250),
                (.232,.135,-.111,.249),(.232,.124,-.101,.238)]
    segments = 36
    for sign in (-1,1):
        begin = len(points)
        for z,radius,front,back in profiles:
            for theta in np.linspace(0,2*np.pi,segments,endpoint=False):
                points.append((sign*.232+radius*np.cos(theta),
                               (back+front)/2+(back-front)*np.sin(theta)/2,z))
        for row in range(len(profiles)-1):
            for i in range(segments):
                a = begin+row*segments
                j = (i+1)%segments
                faces.append((a+i,a+j,a+segments+j,a+segments+i))
    mesh.from_pydata(points,[],faces)
    material = bpy.data.materials.new("Sock knit")
    material.use_nodes = True
    mat_color = (.035,.045,.059,1)
    material.diffuse_color = mat_color
    shader = material.node_tree.nodes.get("Principled BSDF")
    shader.inputs["Base Color"].default_value = mat_color
    shader.inputs["Roughness"].default_value = .88
    mesh.materials.append(material)
    for poly in mesh.polygons:
        poly.use_smooth = True
    obj = bpy.data.objects.new("Closed shoe liners",mesh)
    collection.objects.link(obj)
    skin.transfer(obj,rig)
    select(rig,obj)
    bpy.ops.export_scene.gltf(filepath=str(PARTS/(identifier+".glb")),use_selection=True,
                              export_skins=True,export_animations=False,export_def_bones=False)
    mesh.calc_loop_triangles()
    obj.hide_set(True)
    return dict(id=identifier,source="Approved VILLAGE body · closed shoe liners",
                after=len(mesh.loop_triangles),vertices=len(mesh.vertices))


def replace_json(path, new_entries, old_ids):
    entries=json.loads(path.read_text())
    entries=[entry for entry in entries if entry["id"] not in old_ids]
    entries.extend(new_entries)
    path.write_text(json.dumps(entries,indent=2,ensure_ascii=False)+"\n")


def include_retained_footwear(collection,entries):
    # Keep the worn shoe meshes present in the editable source while leaving their game files intact.
    for pair in entries:
        for file in pair["files"]:
            bpy.ops.import_scene.gltf(filepath=str(PARTS/file))
            for obj in bpy.context.selected_objects:
                previous=list(obj.users_collection)
                collection.objects.link(obj)
                for linked in previous:
                    linked.objects.unlink(obj)
                obj.hide_set(True)


def export_tailored(tracksuit_only=False):
    bpy.ops.wm.open_mainfile(filepath=str(SOURCE/"village-character.blend"))
    rig=next(o for o in bpy.context.scene.objects if o.type=="ARMATURE")
    body=next(o for o in rig.children if o.type=="MESH")
    skin=Surface(body)
    rig.data.pose_position="REST"

    clothes=bpy.data.collections.new("VILLAGE · Tailored wardrobe")
    bpy.context.scene.collection.children.link(clothes)
    collections = {}
    for label in ("Sportswear","Classic","Garden","Footwear"):
        collections[label]=bpy.data.collections.new(label)
        clothes.children.link(collections[label])
    CLOTHES.mkdir(parents=True,exist_ok=True)
    opt,inventory=[],[]
    for i,(key,title,slot,short,hidden) in enumerate(GARMENTS[:2] if tracksuit_only else GARMENTS):
        cloth=Garment(skin,rig,key)
        cloth.fit(slot=="upper",short)
        cloth.decorate()
        obj=cloth.object(collections[("Sportswear","Classic","Garden")[i//2]],title)
        select(rig,obj)
        output=PARTS/(key+".glb")
        bpy.ops.export_scene.gltf(filepath=str(output),use_selection=True,export_skins=True,
                                  export_animations=False,export_def_bones=False)
        triangles=len(obj.data.loop_triangles)
        opt.append(dict(id=key,title=title,slot=slot,files=[output.name],bones=[],tint=True,
                        hides=hidden,triangles=triangles))
        inventory.append(dict(id=key,source="Approved VILLAGE body · tailored geometry",
                              after=triangles, vertices=len(obj.data.vertices)))
        if key not in {"jacket","trousers"}:
            obj.hide_set(True)
        print(f"{key}: {triangles} triangles",flush=True)
    replace_json(OUT/"catalog.json",opt,{entry["id"] for entry in opt})
    shoes=[item for item in json.loads((OUT/"catalog.json").read_text()) if item["slot"]=="shoes"]
    if not shoes:
        inventory.extend(export_footwear(collections["Footwear"],skin.source,tracksuit_only))
    lining=shoe_liners(skin,rig,collections["Sportswear"])
    inventory.append(lining)
    catalog=OUT/"catalog.json"
    items=json.loads(catalog.read_text())
    for item in items:
        if item["id"] in {"sneaker","patent"}:
            item["liner"]="shoe-liners.glb"
            item["linerTriangles"]=lining["after"]
    catalog.write_text(json.dumps(items,indent=2,ensure_ascii=False)+"\n")
    replace_json(DETAILS/"prepared-inventory.json",inventory,{entry["id"] for entry in inventory})
    split_body(SOURCE/"village-character.glb",OUT/"display-body.glb")
    include_retained_footwear(collections["Footwear"],shoes)
    rig.data.pose_position="POSE"
    bpy.context.preferences.filepaths.save_version=0
    bpy.ops.wm.save_as_mainfile(filepath=str(CLOTHES/("sportswear-fitting.blend" if tracksuit_only
                                                   else "village-clothing.blend")))


if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("--tracksuit-only",action="store_true")
    arguments=sys.argv[1:] if Path(sys.argv[0]).resolve()==Path(__file__).resolve() else []
    if "--" in sys.argv:
        arguments=sys.argv[sys.argv.index("--")+1:]
    args=parser.parse_args(arguments)
    export_tailored(args.tracksuit_only)
