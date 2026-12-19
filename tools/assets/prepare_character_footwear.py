"""Model the VILLAGE footwear in the approved foot rest space."""
import json
from math import cos, pi, sin

import bpy
import bmesh
import numpy as np
from mathutils import Vector
from mathutils.bvhtree import BVHTree

from prepare_character_details import OUT, PARTS, visible_material, select, linear

SHOE_COLORS = {
    "sneaker": ("8b8274","e5dbc6","40679a","345678","718dab","f2e7d5","2b374d"),
    "patent": ("1a1b1b","423c39","29272a","363237","4d4850","302d32","181718"),
    "slide": ("9f7753","e7d4a9","cf9a43","bd9864","e7b866","ead4ac","ae7534"),
}
SHOE_TITLES = {"sneaker":"Canvas sneakers","patent":"Patent lace-ups","slide":"Ochre slides"}
TREAD, SOLE, UPPER, PANEL, EDGE, LACE, INSIDE = range(7)
FOOT_X = .248
RING = 44


class ShoeMesh:
    def __init__(self):
        self.vertices=[]
        self.faces=[]
        self.materials=[]

    def add(self,face,material):
        self.faces.append(tuple(face))
        self.materials.append(material)

    def loops(self, rows, materials, close=False):
        offset=len(self.vertices)
        self.vertices.extend(Vector(p) for row in rows for p in row)
        count=len(rows[0])
        for r,material in enumerate(materials):
            a=offset+r*count
            b=a+count
            for i in range(count):
                j=(i+1)%count
                self.add((a+i,a+j,b+j,b+i),material)
        if close:
            self.add(tuple(offset+i for i in range(count-1,-1,-1)),materials[0])
            cap=offset+(len(rows)-1)*count
            self.add(tuple(cap+i for i in range(count)),materials[-1])

    def tube(self, path, radius, material, sides=8):
        if len(path)<2:
            return
        rows=[]
        for i,p in enumerate(path):
            tang=(path[min(i+1,len(path)-1)]-path[max(0,i-1)]).normalized()
            across=tang.cross(Vector((0,0,1))).normalized()
            if across.length_squared<.1:
                across=Vector((1,0,0))
            up=tang.cross(across).normalized()
            rows.append([p+radius*(across*cos(a*2*pi/sides)+up*sin(a*2*pi/sides)) for a in range(sides)])
        self.loops(rows,[material]*(len(rows)-1),close=True)

    def surface(self):
        return BVHTree.FromPolygons(self.vertices,self.faces)

    def follow_top(self, surface, points, lift):
        path=[]
        for x,y in points:
            hit,normal,_,_=surface.ray_cast(Vector((x,y,.45)),Vector((0,0,-1)),.43)
            if hit is not None:
                # The ray normal depends on mesh winding until the final normal repair.
                path.append(hit+Vector((0,0,lift)))
        return path

    def vamp_panel(self, surface, outline, material):
        center=sum((Vector(p) for p in outline),Vector((0,0)))/len(outline)
        rows=[]
        for scale,lift in ((1,-.002),(1,.006),(.88,.012),(.38,.017)):
            points=[center.lerp(Vector(p),scale) for p in outline]
            row=self.follow_top(surface,points,lift)
            if len(row)!=len(outline):
                return
            rows.append(row)
        self.loops(rows,[material]*3,close=True)

    def create(self, style,side,collection):
        label=f"{style}-{side}"
        sign=1 if side=="left" else -1
        mesh=bpy.data.meshes.new(label)
        mesh.from_pydata([(sign*(p.x+FOOT_X),p.y,p.z) for p in self.vertices],[],self.faces)
        obj=bpy.data.objects.new(label,mesh)
        collection.objects.link(obj)
        palette=[]
        for hex_color in SHOE_COLORS[style]:
            rgb=np.array([int(hex_color[k:k+2],16)/255 for k in (0,2,4)])
            palette.append([*linear(rgb),1.0])
        sole={TREAD,SOLE,PANEL} if style=="slide" else {TREAD,SOLE}
        upper_roughness={"sneaker":.83,"slide":.75,"patent":.27}[style]
        finish=(("Sole",.86,0),("Upper",upper_roughness,.025 if style=="patent" else 0),
                ("Facing and laces",.87,0))
        for name,roughness,metal in finish:
            mesh.materials.append(visible_material(f"{style.title()} / {name}",roughness,metal))
        colors=mesh.color_attributes.new(name="Color",type="FLOAT_COLOR",domain="CORNER")
        for face,mid in zip(mesh.polygons,self.materials):
            face.material_index=0 if mid in sole else 2 if mid in {LACE,INSIDE} else 1
            face.use_smooth=True
            for corner in face.loop_indices:
                colors.data[corner].color=palette[mid]
        mesh.color_attributes.active_color=colors
        bm=bmesh.new()
        bm.from_mesh(mesh)
        bmesh.ops.recalc_face_normals(bm,faces=list(bm.faces))
        bm.to_mesh(mesh)
        bm.free()
        mesh.calc_loop_triangles()
        return obj


def contour(width,toe,heel,toe_z,mid_z=None,heel_z=None):
    rows=[]
    for i in range(RING):
        angle=i*2*pi/RING
        length=.5+.5*cos(angle)
        breadth=.81+.22*sin(pi*length)+.15*(1-length)
        x=width*sin(angle)*breadth
        y=toe+(heel-toe)*length
        z=toe_z if mid_z is None else float(np.interp(length,(0,.38,1),(toe_z,mid_z,heel_z)))
        rows.append((x,y,z))
    return rows


def closed_shoe(style):
    shoe=ShoeMesh()
    sneaker=style=="sneaker"
    if sneaker:
        outsole=[(.167,-.289,.274,-.018),(.180,-.305,.286,-.015),
                 (.190,-.315,.294,.009),(.190,-.315,.294,.018),
                 (.185,-.310,.289,.037),(.175,-.297,.279,.055),
                 (.170,-.292,.273,.056)]
        upper=[(.171,-.293,.275,.050,.050,.056),(.174,-.288,.278,.078,.099,.125),
               (.167,-.265,.279,.112,.129,.171),(.150,-.196,.274,.139,.171,.198),
               (.132,-.120,.267,.163,.194,.207),(.129,-.097,.263,.178,.207,.210),
               (.121,-.086,.252,.183,.203,.206),(.112,-.071,.241,.146,.166,.171)]
    else:
        outsole=[(.159,-.283,.266,-.018),(.172,-.302,.278,-.016),
                 (.184,-.313,.287,.007),(.184,-.311,.286,.018),
                 (.179,-.307,.282,.030),(.172,-.297,.278,.048)]
        upper=[(.173,-.296,.274,.041,.046,.048),(.175,-.290,.277,.073,.088,.128),
               (.163,-.271,.279,.104,.119,.164),(.147,-.217,.276,.126,.159,.186),
               (.129,-.128,.268,.150,.181,.199),(.127,-.093,.261,.173,.198,.205),
               (.120,-.086,.252,.179,.196,.200),(.111,-.072,.243,.142,.159,.167)]
    sole_materials=([TREAD,TREAD,SOLE,SOLE,SOLE,SOLE] if sneaker else [TREAD,TREAD,TREAD,SOLE,SOLE])
    shoe.loops([contour(*p) for p in outsole],sole_materials,close=True)
    shoe.loops([contour(*p) for p in upper],[UPPER,UPPER,UPPER,UPPER,PANEL,EDGE,INSIDE])
    # The insole closes the base of the collar below the visible opening.
    shoe.loops([contour(.126,-.122,.245,.052),contour(.114,-.076,.242,.061)],
               [INSIDE],close=True)
    vamp=shoe.surface()
    tongue=[(-.074,-.173),(-.082,-.152),(-.074,-.066),(-.061,-.026),
            (-.033,-.012),(.033,-.012),(.061,-.026),(.074,-.066),(.082,-.152),(.074,-.173)]
    if not sneaker:
        tongue=[(x*.88,y+.013) for x,y in tongue]
    shoe.vamp_panel(vamp,tongue,PANEL)
    for i,y in enumerate((-.151,-.122,-.093,-.064) if sneaker else (-.118,-.090,-.064)):
        for sign in (-1,1):
            xs=np.linspace(-.073,.073,13)*sign
            path=shoe.follow_top(vamp,[(x,y+sign*.011*x/.073+i*.001) for x in xs],.018)
            shoe.tube(path,.0064 if sneaker else .0045,LACE)
    if sneaker:
        toe_seam=[(x,-.229+.079*(abs(x)/.137)**1.8) for x in np.linspace(-.137,.137,25)]
        shoe.tube(shoe.follow_top(vamp,toe_seam,.003),.0032,EDGE)
        heel_loop=[(-.028,.256,.152),(-.033,.268,.179),(-.026,.274,.219),
                   (0,.275,.226),(.026,.274,.219),(.033,.268,.179),(.028,.256,.152)]
        shoe.tube([Vector(p) for p in heel_loop],.009,PANEL)
    else:
        toe_seam=[(x,-.175+.064*(abs(x)/.135)**1.6) for x in np.linspace(-.135,.135,25)]
        shoe.tube(shoe.follow_top(vamp,toe_seam,.002),.0035,PANEL)
        # A low block heel and a softer forefoot sole read independently in side view.
        shoe.loops([contour(.119,.078,.269,-.018),contour(.131,.070,.281,-.013),
                    contour(.138,.067,.285,.017)], [TREAD,TREAD],close=True)
    return shoe


def slide_shoe(foot_surface):
    shoe=ShoeMesh()
    outsole=[(.186,-.307,.298,-.019),(.201,-.324,.312,-.013),
             (.209,-.328,.317,.009),(.208,-.326,.314,.030),
             (.203,-.317,.306,.046),(.193,-.305,.294,.057)]
    shoe.loops([contour(*p) for p in outsole],[TREAD,TREAD,SOLE,SOLE,PANEL],close=True)
    # Rows traverse the full arch. Each brim has an outside, a bevel, an inside wall and a return.
    rows=[]
    profile=((-.221,.000),(-.218,.010),(-.203,.017),(-.181,.022),(-.145,.022),
             (-.123,.017),(-.112,.010),(-.114,.001),(-.168,-.003))
    for y,thickness in profile:
        row=[]
        samples=np.linspace(-1,1,27)
        positions=[]
        clearances=[]
        for t in samples:
            at_y=y+.014*t*t
            length=(at_y+.305)/(.294+.305)
            breadth=.81+.22*sin(pi*length)+.15*(1-length)
            rim=.193*breadth*(4*length*(1-length))**.5
            # The ends enter the footbed wall. The arch can still bow out around the foot.
            x=t*(.96*rim+.038*(1-t*t))
            arch=.043+.138*(max(0,1-t*t)**.69)
            hit,_,_,_=foot_surface.ray_cast(Vector((FOOT_X+x,at_y,.208)),Vector((0,0,-1)),.20)
            if hit is not None and hit.z<.184:
                arch=max(arch,(hit.z+.014)*(1-abs(t)**12))
            positions.append((x,at_y))
            clearances.append(arch)
        for i,t in enumerate(samples):
            height=clearances[i]
            if 0<i<len(samples)-1:
                height=.56*height+.22*(clearances[i-1]+clearances[i+1])
            row.append(Vector((*positions[i],height+thickness*(1-.38*abs(t)))))
        rows.append(row)
    start=len(shoe.vertices)
    shoe.vertices.extend(p for row in rows for p in row)
    n=len(rows[0])
    materials=(EDGE,EDGE,UPPER,UPPER,UPPER,EDGE,EDGE,INSIDE,INSIDE)
    for row,material in enumerate(materials):
        a=start+row*n
        b=start+((row+1)%len(rows))*n
        for i in range(n-1):
            shoe.add((a+i,a+i+1,b+i+1,b+i),material)
    for edge in (0,n-1):
        shoe.add(tuple(start+row*n+edge for row in range(len(rows))),INSIDE)
    return shoe


def export_footwear(collection,foot_surface,tracksuit_only=False):
    catalog_path=OUT/"catalog.json"
    catalog=json.loads(catalog_path.read_text())
    inventory=[]
    for key in ("sneaker",) if tracksuit_only else SHOE_COLORS:
        entry=next((part for part in catalog if part["id"]==key),None)
        if entry is None:
            entry=dict(id=key,title=SHOE_TITLES[key],slot="shoes",files=[f"{key}-{s}.glb" for s in ("left","right")],
                       bones=["foot.L","foot.R"],tint=True,hides=[] if key=="slide" else ["BareFeet"])
            catalog.append(entry)
        shoe=slide_shoe(foot_surface) if key=="slide" else closed_shoe(key)
        total=0
        for side in ("left","right"):
            obj=shoe.create(key,side,collection)
            select(obj)
            name=f"{key}-{side}"
            bpy.ops.export_scene.gltf(filepath=str(PARTS/(name+".glb")),use_selection=True,
                                      export_animations=False,export_skins=False,
                                      export_vertex_color="MATERIAL")
            count=len(obj.data.loop_triangles)
            total+=count
            inventory.append(dict(id=name,source="VILLAGE · modeled footwear in the approved rest pose",
                                  after=count,vertices=len(obj.data.vertices)))
            obj.hide_set(True)
        entry["triangles"]=total
    catalog_path.write_text(json.dumps(catalog,indent=2,ensure_ascii=False)+"\n")
    return inventory
