"""Generate the editable VILLAGE architectural part library with Blender Python.

Run with Blender 5.2 in background mode. This script owns building/modules and kit.json.
Coordinates in this source are the game axes (X width, Y up, Z depth).
"""
from dataclasses import dataclass, field
import json
from pathlib import Path
import sys

import bmesh
import bpy

ROOT = Path(__file__).resolve().parents[2]
OUTPUT = ROOT / "core/src/main/resources/building"
VARIANTS = (.5, 1, 2, 3, 4)
SLOTS = {
    "wallExterior": "cfb99a", "wallInterior": "e1d6b7", "foundation": "847a6e",
    "roof": "485c5d", "windowFrame": "dacfad", "glass": "91b5bd", "door": "966447",
    "trim": "c1aa89", "metal": "414846", "floor": "bb916b", "ceiling": "e6dcc0",
}
PARTS = []
MATERIALS = {}


def tag(size):
    return str(size).replace(".5", "h") if size != .5 else "half"


def vec(data):
    return [round(float(value), 5) for value in data]


def socket(kind, x, y, z, direction, required=False):
    return dict(kind=kind, point=vec((x,y,z)), direction=direction, required=required)


def surface_mesh(name, vertices, faces, shades, bevel=0):
    mesh = bpy.data.meshes.new(name)
    mesh.from_pydata([(x, -z, y) for x,y,z in vertices], [], faces)
    obj = bpy.data.objects.new(name, mesh)
    bpy.context.collection.objects.link(obj)
    for shade in dict.fromkeys(shades):
        mesh.materials.append(MATERIALS[shade])
    for poly, shade in zip(mesh.polygons, shades):
        poly.material_index = mesh.materials.find(shade)
    bm = bmesh.new()
    bm.from_mesh(mesh)
    bmesh.ops.recalc_face_normals(bm, faces=list(bm.faces))
    bm.to_mesh(mesh)
    bm.free()
    if bevel:
        modifier = obj.modifiers.new("Soft edge", "BEVEL")
        modifier.width = bevel
        modifier.segments = 2
        modifier.affect = "EDGES"
        modifier.harden_normals = True
        normal = obj.modifiers.new("Weighted planes", "WEIGHTED_NORMAL")
        normal.keep_sharp = True
    return obj


def box(name, lo, hi, shade, bevel=0):
    x,y,z = lo
    X,Y,Z = hi
    faces = [(0,3,2,1), (4,5,6,7), (0,1,5,4), (3,7,6,2), (0,4,7,3), (1,2,6,5)]
    shades = [shade]*6 if isinstance(shade,str) else shade
    return surface_mesh(name, [(x,y,z),(X,y,z),(X,Y,z),(x,Y,z),(x,y,Z),(X,y,Z),(X,Y,Z),(x,Y,Z)],
                        faces, shades, bevel)


def prism(name, polygon, start, end, axis, shade, edges=None):
    """Extrude a 2D silhouette and label each rim face independently."""
    n = len(polygon)
    coord = {"x": lambda u,v,t:(t,u,v), "y":lambda u,v,t:(u,t,v), "z":lambda u,v,t:(u,v,t)}[axis]
    vertices = [coord(u,v,t) for t in (start,end) for u,v in polygon]
    faces = [list(range(n-1,-1,-1)),list(range(n,2*n))]
    faces += [(i,(i+1)%n,(i+1)%n+n,i+n) for i in range(n)]
    return surface_mesh(name,vertices,faces,[shade,shade]+(edges or [shade]*n))


@dataclass
class Part:
    id: str
    type: str
    dimensions: tuple
    collision: list = field(default_factory=list)
    sockets: list = field(default_factory=list)
    movement: str = "STATIC"
    opening: str = ""
    support: str = ""
    placement: str = ""

    def solid(self, lo, hi, slot, bevel=0, collides=True):
        box(self.id, lo, hi, slot, bevel)
        if collides:
            self.collision.append({"min":vec(lo),"max":vec(hi)})

    def finish(self):
        if not self.sockets:
            attachment = {"TRIM":"finish-mount","GABLE":"roof-closure","STAIR":"landing-mount","RAIL":"deck-edge"}
            self.sockets = [socket(attachment[self.type], 0, 0, 0, 1)]
        bpy.context.view_layer.update()
        dg = bpy.context.evaluated_depsgraph_get()
        vertices = []
        triangles = 0
        mats = set()
        objects = list(bpy.context.scene.objects)
        for obj in objects:
            obj.select_set(True)
            evaluate = obj.evaluated_get(dg)
            mesh = evaluate.to_mesh()
            vertices.extend((vert.co.x,vert.co.z,-vert.co.y) for vert in mesh.vertices)
            mats.update(mat.name for mat in mesh.materials)
            mesh.calc_loop_triangles()
            triangles += len(mesh.loop_triangles)
            evaluate.to_mesh_clear()
        lo = vec(min(p[i] for p in vertices) for i in range(3))
        hi = vec(max(p[i] for p in vertices) for i in range(3))
        target = OUTPUT / "modules" / (self.id+".glb")
        result = bpy.ops.export_scene.gltf(filepath=str(target), export_format="GLB",
            use_selection=True, export_animations=False, export_apply=True, export_yup=True)
        if result != {"FINISHED"}:
            raise RuntimeError(f"Export failed: {self.id}")
        PARTS.append(dict(id=self.id, type=self.type, version=1, model=f"modules/{target.name}",
            dimensions=vec(self.dimensions), pivot=[0,0,0], axes="X width, Y up, Z depth",
            orientations=[0,1,2,3], min=lo, max=hi, sockets=self.sockets, collision=self.collision,
            slots=sorted(mats), movement=self.movement, triangles=triangles, opening=self.opening,
            support=self.support, placement=self.placement,
            compatible=sorted(set(s["kind"] for s in self.sockets))))
        for obj in objects:
            bpy.data.objects.remove(obj,do_unlink=True)


def interior_trim(part, start, end, depth, is_exterior, skirting=True, crown=True):
    # The wall boxes keep square mating faces. These thin relief profiles carry the soft edges.
    for z, direction in [(depth,1)] if is_exterior else [(depth,1),(0,-1)]:
        for y, h, reach in ((.022,.096,.038), (2.687,.062,.060)):
            if (y < 1 and not skirting) or (y > 1 and not crown):
                continue
            lo,hi = sorted((z,z+direction*reach))
            part.solid((start,y,lo),(end,y+h,hi),"trim",.008,False)



def walls():
    exterior = ["wallExterior","wallInterior","wallInterior","wallExterior","wallExterior","wallExterior"]
    openings = {
        "door":(2,1.12,0,2.16), "window":(2,1.54,.86,2.20), "wide":(3,2.74,.32,2.32),
        "panorama":(4,3.54,.22,2.49), "garage":(4,3.12,0,2.56),
    }
    for family,depth in (("ext",.30),("int",.10)):
        for w in VARIANTS:
            p = Part(f"wall-{family}-{tag(w)}","WALL",(w,2.75,depth),placement=family)
            p.sockets = [socket(f"{family}-wall",x,0,0,d,family=="ext") for x,d in ((0,2),(w,0))]
            p.solid((0,0,0),(w,2.75,depth),exterior if family=="ext" else "wallInterior")
            interior_trim(p,0,w,depth,family=="ext")
            p.finish()
        for style,(w,clear,base,top) in openings.items():
            if family=="int" and style!="door":
                continue
            left, right = (w-clear)/2,(w+clear)/2
            p = Part(f"wall-{family}-{style}","WALL",(w,2.75,depth),opening=style,placement=family)
            p.sockets = [socket(f"{family}-wall",x,0,0,d,family=="ext") for x,d in ((0,2),(w,0))]
            p.sockets.append(socket("opening-"+family+"-"+style,left,base,0,3,True))
            for x0,y0,x1,y1 in [(0,0,left,2.75),(right,0,w,2.75),(left,top,right,2.75),(left,0,right,base)]:
                if y1>y0:
                    p.solid((x0,y0,0),(x1,y1,depth),exterior if family=="ext" else "wallInterior")
            interior_trim(p,0,w,depth,family=="ext",base>0)
            if base==0:
                interior_trim(p,0,left,depth,family=="ext",True,False)
                interior_trim(p,right,w,depth,family=="ext",True,False)
            p.finish()
        p = Part(f"corner-{family}","CORNER",(.5,2.75,.5),placement=family)
        p.sockets = [socket(f"{family}-wall",.5,0,0,0,family=="ext"),
                     socket(f"{family}-wall",0,0,.5,1,family=="ext")]
        shape = [(0,0),(.5,0),(.5,depth),(depth,depth),(depth,.5),(0,.5)]
        edge = ["wallExterior","wallExterior","wallInterior","wallInterior","wallExterior","wallExterior"] if family=="ext" else None
        prism(p.id,shape,0,2.75,"y","wallInterior",edge)
        p.collision = [{"min":[0,0,0],"max":[.5,2.75,depth]},
                       {"min":[0,0,depth],"max":[depth,2.75,.5]}]
        p.finish()
    for style,(_,w,base,top) in openings.items():
        for family,depth in (("ext",.30),("int",.10)):
            if family=="int" and style!="door":
                continue
            frame(family, style, w, top-base, depth)
    p = Part("partition-reveal-20","TRIM",(.20,2.75,.10))
    p.solid((0,0,0),(.20,2.75,.10),"wallInterior")
    interior_trim(p,0,.20,.10,False)
    p.finish()
    for style,width,height,track in (("entry",.985,2.085,False),("interior",.985,2.085,False),("garage",2.985,2.485,True)):
        p = Part("leaf-"+style,"LEAF",(width,height,.175),movement="SLIDE" if track else "HINGE")
        p.sockets=[socket("leaf-"+style,0,0,0,3,True)]
        p.solid((0,0,-.045),(width,height,.025),"door",.026)
        if track:
            for index in range(5):
                y = index*height/5+.022
                p.solid((.025,y,-.066),(width-.025,y+height/5-.037,-.044),"door",.017,False)
            p.solid((width/2-.16,.64,-.09),(width/2+.16,.69,-.065),"metal",.013,False)
        else:
            for low,high in ((.22,.81),(1.04,1.87)):
                p.solid((.11,low,-.058),(width-.11,high,-.045),"trim",.008,False)
            for z0,z1 in ((-.101,-.045),(.025,.081)):
                p.solid((width-.21,.95,z0),(width-.075,1.007,z1),"metal",.018,False)
        p.finish()


def frame(family, style, w, h, depth):
    leaf = style in {"door","garage"}
    name = f"frame-{family}-{style}"
    p = Part(name,"FRAME",(w,h,depth),placement=family)
    p.sockets=[socket("opening-"+family+"-"+style,0,0,0,1,True)]
    center = depth/2
    slot = "trim" if leaf else "windowFrame"
    for lo,hi in (
        ((0,0,-.017),(.06,h,depth+.025)),((w-.06,0,-.017),(w,h,depth+.025)),
        ((.06,h-.06,-.017),(w-.06,h,depth+.025)),
    ):
        p.solid(lo,hi,slot,.009)
    if leaf:
        leaf_id = ("interior" if family=="int" else "entry") if style=="door" else "garage"
        p.sockets.append(socket("leaf-"+leaf_id,.068,.008,center,1,True))
    else:
        p.solid((0,0,-.079),(w,.066,depth+.032),slot,.012)
        for x in ([w/2] if style!="panorama" else [w/3,2*w/3]):
            p.solid((x-.023,.065,center-.032),(x+.023,h-.06,center+.033),slot,.008)
        if style=="window":
            p.solid((.06,h*.48,center-.03),(w-.06,h*.48+.043,center+.03),slot,.008)
        p.solid((.055,.052,center-.007),(w-.055,h-.052,center+.007),"glass")
        if style in {"wide","panorama"}:
            p.solid((.07,.095,-.024),(w-.07,.122,.01),"metal",.008,False)
    p.finish()


def floors():
    for w in VARIANTS:
        for d in VARIANTS:
            p=Part(f"slab-{tag(w)}-{tag(d)}","SLAB",(w,.25,d),support="FLOOR")
            p.solid((0,-.25,0),(w,0,d),["trim","trim","ceiling","floor","trim","trim"])
            p.sockets=[socket("deck-edge",w/2,0,z,direction) for z,direction in ((0,3),(d,1))]
            p.finish()
    for w in (.5,1,2,4):
        for h in (.5,1,1.5,2,2.5,3):
            p=Part(f"foundation-{tag(w)}-{tag(h)}","FOUNDATION",(w,h,.46),support="GROUND")
            p.sockets=[socket("foundation-course",x,0,0,q,True) for x,q in ((0,2),(w,0))]
            p.solid((0,-h,0),(w,0,.46),"foundation")
            p.solid((0,-.133,-.031),(w,-.055,.015),"trim",.009,False)
            p.finish()
    for h in (.5,1,1.5,2,2.5,3):
        p=Part(f"foundation-corner-{tag(h)}","FOUNDATION",(.5,h,.5),support="GROUND")
        prism(p.id,[(0,0),(.5,0),(.5,.46),(.46,.46),(.46,.5),(0,.5)],-h,0,"y","foundation")
        p.collision=[{"min":[0,-h,0],"max":[.5,0,.46]},{"min":[0,-h,.46],"max":[.46,0,.5]}]
        p.sockets=[socket("foundation-course",.5,0,0,0,True),socket("foundation-course",0,0,.5,1,True)]
        p.finish()

    for h in (.5,1,1.5,2,2.5,3):
        p=Part(f"foundation-pier-{tag(h)}","FOUNDATION",(.5,h,.5),support="GROUND")
        p.solid((-.25,-h,-.25),(.25,0,.25),"foundation",.022)
        p.sockets=[socket("column-base",0,0,0,3)]
        p.finish()

    p=Part("stairs-straight","STAIR",(1.25,3,4),support="STAIRS")
    step=3/17
    for i in range(16):
        z=i*.25
        p.solid((0,0,z),(1.25,step*(i+1),z+.25),
                ["wallInterior","wallInterior","wallInterior","floor","trim","trim"])
        p.solid((0,step*(i+1)-.045,z-.028),(1.25,step*(i+1),z+.25),"floor",.008,False)
        if i%4==0:
            p.solid((.015,step*(i+1),z+.08),(.09,step*(i+1)+.93,z+.153),"trim",.01,False)
    prism("stair rail",[(step+.87,.08),(step+.95,.08),(3+.89,4),(3+.81,4)],.012,.102,"x","trim")
    p.sockets=[socket("stair-entry",.625,0,0,3),socket("stair-landing",.625,3,4,1)]
    p.finish()


def slope_collision(part, width, lo, hi, height, thickness=.17):
    count = round((hi-lo)/.32)
    for i in range(count):
        z0=lo+(hi-lo)*i/count
        z1=lo+(hi-lo)*(i+1)/count
        y=(height(z0)+height(z1))/2
        part.collision.append({"min":vec((0,y,z0)), "max":vec((width,y+thickness,z1))})



def roofs():
    for w in VARIANTS:
        for run in (4,5):
            depth=2*run
            rise={4:2.22,5:3.18}[run]
            p=Part(f"roof-gable-{tag(w)}-{run}","ROOF",(w,rise+.18,depth+.82),placement=f"gable-{run}")
            lo=-.41
            hi=depth+.41
            low=-rise*.41/run
            polygon=[(low,lo),(rise,run),(low,hi),(low+.17,hi),(rise+.17,run),(low+.17,lo)]
            prism("paired roof slopes",polygon,0,w,"x","roof",["ceiling","ceiling","trim","roof","roof","trim"])
            for side,z in ((0,lo),(1,hi)):
                p.solid((0,low-.078,z-.043),(w,low+.09,z+.044),"trim",.01,False)
            prism("ridge cap",[(rise+.1,run-.14),(rise+.238,run),(rise+.1,run+.14),
                (rise+.18,run+.14),(rise+.295,run),(rise+.18,run-.14)],0,w,"x","metal")
            slope_collision(p,w,lo,hi,lambda z: rise*(1-abs(z-run)/run))
            p.sockets=[socket(f"gable-{run}",x,rise,run,d) for x,d in ((0,2),(w,0))]
            p.finish()
        for run in (5,8,10):
            rise=.75 if run==5 else 1.0
            p=Part(f"roof-shed-{tag(w)}-{run}","ROOF",(w,rise+.18,run+.5),placement=f"shed-{run}")
            prism("shed slope",[(-.04,-.25),(rise+.04,run+.25),(rise+.21,run+.25),(.13,-.25)],0,w,"x","roof",
                  ["ceiling","trim","roof","trim"])
            slope_collision(p,w,-.25,run+.25,lambda z: -.04+(z+.25)*(rise+.08)/(run+.5))
            p.sockets=[socket(f"shed-{run}",x,rise,run,d) for x,d in ((0,2),(w,0))]
            p.finish()
        for d in (1,2,3,4):
            p=Part(f"roof-flat-{tag(w)}-{d}","ROOF",(w,.20,d),placement="flat")
            p.solid((0,0,0),(w,.20,d),["roof","roof","ceiling","roof","roof","roof"])
            p.sockets=[socket("flat-roof",w/2,0,z,direction) for z,direction in ((0,3),(d,1))]
            p.finish()
        p=Part(f"fascia-{tag(w)}","TRIM",(w,.35,.17))
        p.solid((0,.06,-.08),(w,.35,.09),"trim")
        p.solid((0,.32,-.112),(w,.38,.115),"metal",.012,False)
        p.solid((0,.08,-.126),(w,.12,-.078),"metal",.009,False)
        p.finish()

    for half in (4,5):
        d=half*2
        rise={4:2.22,5:3.18}[half]
        p=Part(f"gable-end-{half}","GABLE",(d,rise,.3),placement=f"gable-{half}")
        prism("weatherable gable",[(0,0),(d,0),(half,rise)],0,.3,"z","wallInterior",
              ["trim","trim","trim"])
        # A separate thin outer board stops at the rake and provides the exterior finish.
        prism("gable cladding",[(0,0),(d,0),(half,rise)],-.025,0,"z","wallExterior")
        p.sockets=[socket(f"gable-end-{half}",half,0,0,3)]
        p.finish()

    for d in (5,8,10):
        rise=.75 if d==5 else 1.0
        for direction in ("left","right"):
            p=Part(f"shed-end-{direction}-{d}","GABLE",(d,rise,.30))
            silhouette=[(0,0),(d,0),(d,rise)] if direction=="left" else [(0,0),(d,0),(0,rise)]
            prism("shed side closure",silhouette,0,.30,"z","wallInterior")
            prism("shed side cladding",silhouette,-.025,0,"z","wallExterior")
            p.finish()
        for w in VARIANTS:
            p=Part(f"shed-high-{tag(w)}-{d}","GABLE",(w,rise,.30))
            p.solid((0,0,0),(w,rise,.30),["wallExterior","wallInterior","trim","trim","wallExterior","wallExterior"])
            p.finish()


def additions():
    for run,rise in ((4,2.22),(5,3.18)):
        low=-rise*.41/run
        p=Part(f"gable-rake-{run}","TRIM",(.10,rise-low+.15,run*2+.82))
        prism("beveled roof verge",[(low,-.41),(rise,run),(low,run*2+.41),
            (low+.14,run*2+.41),(rise+.14,run),(low+.14,-.41)],-.055,.039,"x","trim")
        p.finish()
    for width in (2,4):
        p=Part(f"ridge-cap-{width}","TRIM",(width,.19,.28))
        prism("standing ridge",[(0,-.14),(.13,0),(0,.14),(.04,.14),(.18,0),(.04,-.14)],0,width,"x","metal")
        p.finish()
    p=Part("ceiling-lamp","TRIM",(.30,.12,.30))
    p.solid((-.16,-.10,-.16),(.16,0,.16),"metal",.040,False)
    p.solid((-.13,-.126,-.13),(.13,-.092,.13),"ceiling",.025,False)
    p.finish()
    p=Part("kitchen-ledge-2","TRIM",(2,.11,.24))
    p.solid((0,0,0),(2,.08,.24),"trim",.019)
    p.finish()

    for name,height in (("column-porch",3),("column-low",1.1)):
        p=Part(name,"COLUMN",(.21,height,.21))
        p.sockets=[socket("column-base",0,0,0,1),socket("column-cap",0,height,0,3)]
        p.solid((-.1,.08,-.1),(.1,height,.1),"trim",.021)
        p.solid((-.133,0,-.133),(.133,.17,.133),"foundation",.018)
        p.solid((-.13,height-.15,-.13),(.13,height,.13),"trim",.015)
        p.finish()
    for l in (1,2,3):
        p=Part(f"rail-{l}","RAIL",(l,1.06,.12))
        for lo,hi in (((0,.86,-.055),(l,.94,.055)),((0,.19,-.039),(l,.26,.039))):
            p.solid(lo,hi,"trim",.017)
        for i in range(1,l*6):
            x=i/6
            p.solid((x-.023,.24,-.026),(x+.023,.86,.026),"trim",.008)
        p.finish()
    p=Part("garage-ramp-4","STAIR",(4,.80,2.5),support="STEPS")
    prism("garage apron",[(0,0),(-.49,-2.5),(-.80,-2.5),(-.80,0)],0,4,"x","foundation")
    for step in range(10):
        z=-2.5+step*.25
        p.collision.append({"min":vec((0,-.8,z)),"max":vec((4,.196*(z+.125),z+.25))})
    p.finish()
    p=Part("porch-steps","STAIR",(2,.45,.95),support="STEPS")
    for i in range(3):
        z=i*.31
        p.solid((0,-.45,z),(2,-.30+i*.15,z+.31),"foundation",.022)
    p.finish()
    p=Part("cornice-2","TRIM",(2,.22,.20))
    p.solid((0,0,-.13),(2,.12,.02),"trim",.014,False)
    p.solid((0,.12,-.19),(2,.22,.02),"trim",.014,False)
    p.finish()
    p=Part("gable-loft-window","TRIM",(.9,.9,.13))
    p.solid((0,0,-.13),(.90,.90,-.05),"windowFrame",.045,False)
    p.solid((.092,.092,-.152),(.808,.808,-.125),"glass",.024,False)
    p.solid((.42,.09,-.167),(.48,.81,-.15),"windowFrame",.012,False)
    p.finish()


def main():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    OUTPUT.joinpath("modules").mkdir(parents=True,exist_ok=True)
    scene = bpy.context.scene
    scene.unit_settings.system="METRIC"
    for slot,hex_color in SLOTS.items():
        color = [int(hex_color[i:i+2],16)/255 for i in (0,2,4)]
        material = bpy.data.materials.new(slot)
        material.diffuse_color = (*color,.4 if slot=="glass" else 1)
        material.use_nodes = True
        node = material.node_tree.nodes.get("Principled BSDF")
        node.inputs["Base Color"].default_value = (*color,1)
        node.inputs["Roughness"].default_value = .22 if slot=="glass" else .70
        node.inputs["Alpha"].default_value = .4 if slot=="glass" else 1
        MATERIALS[slot]=material
    if "--" in sys.argv and "props" in sys.argv[sys.argv.index("--")+1:]:
        prepare_props()
        return
    walls()
    floors()
    roofs()
    additions()
    OUTPUT.joinpath("kit.json").write_text(json.dumps(
        {"schema":1,"grid":.5,"floorHeight":3,"ceilingHeight":2.75,"slots":list(SLOTS),"parts":PARTS},
        ensure_ascii=False,separators=(",",":"))+"\n")
    print(f"BUILDING KIT {len(PARTS)} components")


def prepare_props():
    from convert import convert, bounds
    audit = json.loads((ROOT/"docs/architecture-assets/catalog.json").read_text())
    library = json.loads((ROOT/"docs/architecture-assets/library-files.json").read_text())
    paths = {part["id"]:part for part in library["jobs"]}
    paths.update({part["id"]:part for part in audit["assets"]})
    prepared = json.loads((ROOT/"ASSET_CATALOG.json").read_text())
    original = {asset["id"]:asset for asset in prepared["assets"]}
    output = OUTPUT/"props"
    output.mkdir(exist_ok=True)
    records = []
    for id_, source, height in [
        ("armchair","armchair",.96),("kitchen-counter","kitchen-counter",.90),("floor-lamp","floor-lamp",1.66),
        ("scale-car","scale-car",1.48),("chair","a0272",.97),("dining-table","a0307",.76),
        ("yard-bench","a0103",1.02),("garden-lantern","a0105",2.35),
        ("rug","a0297",.08),("cabinet","a0264",.98),("potted-plant","a0979",.68),
        ("picture","a0285",.54),("table-lamp","a0282",.46),
    ]:
        record = paths.get(source) or original[source]
        input_ = ROOT/(record["path"] if "path" in record else "game/assets/processed/"+record["model"])
        convert({"input":str(input_),"outputDir":str(output),"id":id_,"heightMeters":height,"maxTextureSide":256})
        meshes = [obj.data for obj in bpy.context.scene.objects if obj.type=="MESH" and obj.select_get()]
        low, high = bounds(meshes)
        collision = [] if id_ in {"rug","picture","table-lamp","potted-plant"} else [
            {"min":vec((low.x,low.z,-high.y)), "max":vec((high.x,high.z,-low.y))}
        ]
        records.append(dict(id=id_, pivot=[0,0,0], collision=collision,
                            dimensions=vec((high.x-low.x,high.z-low.z,high.y-low.y)),
                            socket="wall" if id_=="picture" else "shelf" if id_=="table-lamp" else "floor",
                            input=str(input_.relative_to(ROOT)), heightMeters=height,
                            source=record.get("source_name",record["source"]),
                            license=record.get("license") or (record["source"].get("license") if isinstance(record["source"],dict) else None)))
    (output/"sources.json").write_text(json.dumps(records,ensure_ascii=False,indent=2)+"\n")


if __name__=="__main__":
    sys.path.insert(0,str(Path(__file__).resolve().parent))
    main()
