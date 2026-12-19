"""Segment and refinish the supplied Rodin shell. Blender 4.5 / Python bpy."""
from collections import defaultdict
from math import cos, sin, tau, pi
from pathlib import Path
import hashlib
import json

import bpy
import bmesh
from mathutils import Vector
from mathutils.bvhtree import BVHTree

ROOT = Path(__file__).resolve().parents[2]
SOURCE = next((ROOT/"game/Car model").glob("*/base_basic_pbr.glb"))
OUT = ROOT/"core/src/main/resources/vehicle-lab"
EDITABLE = ROOT/"game/Car model/Prepared"
OUT.mkdir(exist_ok=True,parents=True)
EDITABLE.mkdir(exist_ok=True,parents=True)
PIVOTS = {}
MATS = {}

def v(x,y,z):
    return Vector((x,-z,y))

def smooth(x):
    x=max(0,min(1,x))
    return x*x*(3-2*x)

def select(obj):
    bpy.ops.object.select_all(action="DESELECT")
    obj.select_set(True)
    bpy.context.view_layer.objects.active=obj

def export(path,selection=False):
    bpy.ops.export_scene.gltf(filepath=str(path),export_format="GLB",use_selection=selection,
        export_yup=True,export_image_format="AUTO",export_animations=False,export_extras=True)

def material(name,color,roughness,metal=0,emit=None):
    m=bpy.data.materials.new(name)
    m.diffuse_color=color
    m.use_nodes=True
    p=m.node_tree.nodes.get("Principled BSDF")
    p.inputs["Base Color"].default_value=color
    p.inputs["Roughness"].default_value=roughness
    p.inputs["Metallic"].default_value=metal
    if color[3]<1:
        p.inputs["Alpha"].default_value=color[3]
        m.surface_render_method="BLENDED"
    if emit:
        p.inputs["Emission Color"].default_value=(*emit,1)
        p.inputs["Emission Strength"].default_value=.10
    MATS[name]=m
    return m

def fit_mats():
    specs=[
        ("BodyPaint",(.69,.50,.30,1),.31,.13),("PaintInner",(.28,.183,.092,1),.45,.14),
        ("Chrome",(.72,.76,.80,1),.258,.78),("Iron",(.13,.135,.13,1),.48,.65),
        ("Rubber",(.032,.028,.024,1),.88,0),("Dash",(.057,.041,.03,1),.68,0),
        ("Saddle",(.28,.125,.061,1),.68,0),("Tan",(.57,.323,.162,1),.82,0),
        ("Piping",(.72,.49,.263,1),.59,0),("Headliner",(.58,.47,.30,1),.87,0),
        ("Glass",(.43,.64,.76,.32),.17,.23),("Headlamp",(.89,.82,.59,1),.28,.19),
        ("LampGlass",(.66,.80,.87,.24),.135,.19),
        ("LampReflector",(.80,.83,.83,1),.22,.63),("Tread",(.047,.043,.039,1),.92,0),
        ("BrakeLight",(.55,.029,.012,1),.231,.12),("Amber",(.77,.208,.016,1),.37,.1),
        ("Reverse",(.68,.68,.53,1),.31,.17),("GaugeIvory",(.84,.72,.48,1),.44,0),
        ("Needle",(.81,.057,.015,1),.46,0)]
    for name,color,rough,metal in specs:
        material(name,color,rough,metal,(.98,.83,.47) if name=="Headlamp" else ((.72,.035,.01) if name=="BrakeLight" else None))

def shell_mesh(name, polygons, material_name, pivot=(0,0,0)):
    if not polygons: raise ValueError(f"No donor faces in {name}")
    verts=[]
    faces=[]
    ids={}
    center=v(*pivot)
    for poly in polygons:
        face=[]
        for point in poly:
            key=tuple(round(q,6) for q in point)
            if key not in ids:
                ids[key]=len(verts)
                verts.append(v(*point)-center)
            face.append(ids[key])
        face=list(dict.fromkeys(face))
        if len(face)>2: faces.append(face)
    mesh=bpy.data.meshes.new(name)
    mesh.from_pydata(verts,[],faces)
    mesh.validate()
    bm=bmesh.new()
    bm.from_mesh(mesh)
    bmesh.ops.remove_doubles(bm,verts=list(bm.verts),dist=.00025)
    bmesh.ops.dissolve_degenerate(bm,edges=list(bm.edges),dist=.00010)
    bmesh.ops.recalc_face_normals(bm,faces=list(bm.faces))
    bm.to_mesh(mesh)
    bm.free()
    mesh.update()
    o=bpy.data.objects.new(name,mesh)
    bpy.context.collection.objects.link(o)
    o.location=center
    o.data.materials.append(MATS[material_name])
    for p in mesh.polygons: p.use_smooth=True
    return o

def clip(poly,plane):
    inside,outside=[],[]
    def distance(pt): return sum(t*q for t,q in zip(pt,plane))-plane[3]
    prev=poly[-1];pd=distance(prev)
    for pt in poly:
        d=distance(pt)
        if (d>=0)!=(pd>=0):
            k=pd/(pd-d)
            cut=tuple(a+(b-a)*k for a,b in zip(prev,pt))
            inside.append(cut);outside.append(cut)
        (inside if d>=0 else outside).append(pt)
        prev,pd=pt,d
    return inside,outside

def prism(contour, side=None):
    # YZ contour in counter-clockwise order. Positive normal points into the opening.
    points=list(contour)
    if sum(a[0]*b[1]-b[0]*a[1] for a,b in zip(points,points[1:]+points[:1]))<0:
        points.reverse()
    planes=[]
    for (z,y),(zz,yy) in zip(points,points[1:]+points[:1]):
        d_y=zz-z; d_z=y-yy
        planes.append((0,d_y,d_z,y*d_y+z*d_z))
    if side: planes.insert(0,(side,0,0,.49))
    return planes

def box_volume(x0,x1,y0,y1,z0,z1):
    return [(1,0,0,x0),(-1,0,0,-x1),(0,1,0,y0),(0,-1,0,-y1),(0,0,1,z0),(0,0,-1,-z1)]

DOORS={
    "DoorFL":(1,[(.88,.39),(.96,1.24),(.64,1.83),(-.035,1.87),(-.035,.39)]),
    "DoorFR":(-1,[(.88,.39),(.96,1.24),(.64,1.83),(-.035,1.87),(-.035,.39)]),
    "DoorRL":(1,[(-.095,.39),(-.095,1.87),(-.89,1.83),(-1.16,1.25),(-.86,.39)]),
    "DoorRR":(-1,[(-.095,.39),(-.095,1.87),(-.89,1.83),(-1.16,1.25),(-.86,.39)]),
}
WINDOWS={
    "Front":[(.88,1.27),(.63,1.77),(.02,1.79),(.02,1.27)],
    "Rear":[(-.16,1.27),(-.16,1.79),(-.85,1.76),(-1.08,1.27)],
}
WHEEL_Z=(1.58,-1.16)
def wheel_cut(z,side):
    profile=[(z+.418*cos(i*tau/20),.39+.464*sin(i*tau/20)) for i in range(20)]
    return [(side,0,0,.68),(0,-1,0,-.856)]+prism(profile)
def regions():
    for side in (-1,1):
        for z in WHEEL_Z:
            yield None,wheel_cut(z,side)
    yield None,box_volume(-1.45,1.45,.02,1.052,2.035,3)
    yield None,box_volume(-1.45,1.45,.02,1.01,-3,-2.015)
    yield None,prism([(1.89,.12),(2.26,.12),(2.26,.505),(2.045,.507)])
    yield None,prism([(-2.24,.12),(-1.517,.12),(-1.625,.493),(-2.24,.500)])
    for door,(side,shape) in DOORS.items():
        opening=prism(shape,side)
        panel=inset(opening,.009)
        window=prism(WINDOWS["Front" if door[4]=='F' else "Rear"])
        yield door+"Glass",panel+window
        yield door,panel
        yield None,opening

def inset(planes, amount):
    return [(x,y,z,offset+amount*(y*y+z*z)**.5) for x,y,z,offset in planes]

def segment(polygons,cutters):
    groups=defaultdict(list)
    groups["Body"]=polygons
    for name,planes in cutters:
        result=[]
        for poly in groups["Body"]:
            if any(all(sum(t*q for t,q in zip(pt,plane))<plane[3] for pt in poly) for plane in planes):
                result.append(poly)
                continue
            live=poly
            for plane in planes:
                live,apart=clip(live,plane)
                if len(apart)>2: result.append(apart)
                if len(live)<3: break
            if name and len(live)>2: groups[name].append(live)
        groups["Body"]=result
    return groups

def lerp(a,b,t): return a+(b-a)*t

def deck_height(z):
    if z<-.90: return lerp(1.088,1.255,smooth((z+2.17)/.84))
    return lerp(1.317,1.108,smooth((z-1.09)/1.07))

def body_width(y,z):
    shoulder=lerp(.944,.785,smooth((y-1.19)/.77))
    roll=.033*sin(pi*min(1,max(0,(y-.33)/.86)))
    end=.046*smooth((abs(z)-1.78)/.39)
    rocker=.032*(1-smooth((y-.34)/.23))
    return shoulder+roll-end-rocker

def top_surface(kind,z0,z1,half):
    # A stamped panel has one crown and a rolled edge. The loft keeps fine shading
    # discontinuities from the old scan out of the paint and mirrors the two sides.
    rows=[]
    for j in range(21):
        t=j/20
        z=lerp(z0,z1,t)
        section=[]
        for i in range(25):
            u=i/12-1
            crown=1-u*u
            edge=smooth((abs(u)-.87)/.13)
            end=smooth((abs(2*t-1)-.83)/.17)
            if kind=="Roof":
                y=2.020+.057*crown+.008*sin(pi*t)-.014*edge-.012*end
            else:
                y=deck_height(z)+.023*crown+.007*sin(pi*t)-.010*edge-.012*end
            section.append((u*half,y,z))
        rows.append(section)
    return quads(rows)

def quads(rows,reverse=False):
    faces=[]
    for j in range(len(rows)-1):
        for i in range(len(rows[j])-1):
            poly=[rows[j][i],rows[j+1][i],rows[j+1][i+1],rows[j][i+1]]
            faces.append(poly[::-1] if reverse else poly)
    return faces

FRONT_GLASS=((1.250,1.235),(1.981,.704))
REAR_GLASS=((1.209,-1.416),(1.978,-1.008))

def cabin_height(z):
    if z<REAR_GLASS[1][1]:
        return lerp(1.209,2.025,max(0,(z+1.416)/.408))
    if z>FRONT_GLASS[1][1]:
        return lerp(2.025,1.250,min(1,(z-.704)/.531))
    return 2.025

def fit_shell():
    flanks=[]
    for side in (-1,1):
        stations=[]
        critical=[-2.17,-2.085,-1.416,-1.35,-1.008,-.89,-.095,-.035,.64,.704,.89,.96,1.235,2.115,2.17]
        zs=sorted(set([*critical,*[lerp(-2.17,2.17,i/56) for i in range(57)]]))
        for z in zs:
            belt=deck_height(z)
            if -1.416<=z<=1.235:
                belt=max(belt,cabin_height(z))
            section=[]
            for row in range(23):
                y=lerp(.331,belt,row/22)
                section.append((side*body_width(y,z),y,z))
            stations.append(section)
        flanks.extend(quads(stations,side>0))
    panels=segment(flanks,regions())
    panels["Roof"]=top_surface("Roof",-1.02,.715,.800)
    panels["Hood"]=top_surface("Hood",1.149,2.111,.876)
    panels["Trunk"]=top_surface("Trunk",-2.102,-1.401,.868)

    for sign in (-1,1):
        for z0,z1,w in [(-2.17,-1.416,.882),(1.149,2.17,.889)]:
            strips=[]
            for i in range(26):
                z=lerp(z0,z1,i/25)
                y=deck_height(z)
                strips.append([(sign*w,y-.008,z),(sign*body_width(y,z),y,z)])
            panels["Body"]+=quads(strips,sign<0)
    for z,side in [(-2.168,-1),(2.168,1)]:
        rows=[[(lerp(-.919,.919,i/16),y,z) for i in range(17)] for y in (.49,deck_height(z))]
        panels["Body"]+=quads(rows,side<0)
    for label,(bottom,top),direction in [
        ("Windshield",FRONT_GLASS,1),("RearWindow",REAR_GLASS,-1)]:
        rows=[]
        for j in range(15):
            t=j/14
            y,z=lerp(bottom[0],top[0],t),lerp(bottom[1],top[1],t)
            half=body_width(y,z)-.024
            rows.append([(half*u,y,z+direction*.026*(1-u*u)*sin(t*pi)) for u in [i/12-1 for i in range(25)]])
        panels[label]=quads(rows,direction>0)
        panels[label+"Seal"]=[*rows[0],*[row[-1] for row in rows[1:]],*reversed(rows[-1][:-1]),
                             *[row[0] for row in reversed(rows[1:-1])]]
        panels[label+"Pillar"]=[[row[0] for row in rows],[row[-1] for row in rows]]
    return panels

def bevel_trim(obj,amount=.02,segments=3):
    bpy.context.view_layer.objects.active=obj
    mod=obj.modifiers.new("Soft radii","BEVEL")
    mod.width=amount
    mod.segments=segments
    bpy.ops.object.modifier_apply(modifier=mod.name)
    mod=obj.modifiers.new("Weighted hard surfaces","WEIGHTED_NORMAL")
    mod.keep_sharp=True
    bpy.ops.object.modifier_apply(modifier=mod.name)

def rounded(name,center,size,mat,radius=.02):
    bpy.ops.mesh.primitive_cube_add(size=1,location=v(*center))
    o=bpy.context.object
    o.name=name
    o.dimensions=v(size[0],size[1],-size[2])
    bpy.ops.object.transform_apply(location=False,rotation=False,scale=True)
    o.data.materials.append(MATS[mat])
    bevel_trim(o,radius,4 if radius>.039 else 3)
    for face in o.data.polygons:
        face.use_smooth=True
    return o

def cylinder(name,p1,p2,r,mat,count=24,r2=None):
    a,b=v(*p1),v(*p2)
    if r2 is None: r2=r
    bpy.ops.mesh.primitive_cone_add(vertices=count,radius1=r,radius2=r2,depth=(b-a).length,location=(a+b)/2)
    o=bpy.context.object
    o.name=name
    o.rotation_euler=(b-a).to_track_quat('Z','Y').to_euler()
    o.data.materials.append(MATS[mat])
    for f in o.data.polygons: f.use_smooth=len(f.vertices)==4
    return o

def line(name,points,r,mat,res=2):
    c=bpy.data.curves.new(name,"CURVE")
    c.dimensions="3D"
    c.bevel_depth=r;c.bevel_resolution=res;c.use_fill_caps=True
    s=c.splines.new('POLY');s.points.add(len(points)-1)
    for p,q in zip(s.points,points):p.co=(*v(*q),1)
    o=bpy.data.objects.new(name,c)
    bpy.context.collection.objects.link(o)
    c.materials.append(MATS[mat])
    select(o)
    bpy.ops.object.convert(target='MESH')
    return bpy.context.object

def loop(name,points,r,mat,res=2): return line(name,[*points,points[0]],r,mat,res)

def combine(name,objects,pivot=(0,0,0)):
    if not objects: return None
    bpy.ops.object.select_all(action="DESELECT")
    for obj in objects: obj.select_set(True)
    bpy.context.view_layer.objects.active=objects[0]
    bpy.ops.object.join()
    obj=objects[0];obj.name=name
    bpy.context.scene.cursor.location=v(*pivot)
    bpy.ops.object.origin_set(type='ORIGIN_CURSOR')
    return obj

def assembly(name,pivot,objects):
    node=bpy.data.objects.new(name,None)
    bpy.context.collection.objects.link(node)
    node.location=v(*pivot)
    bpy.context.view_layer.update()
    for obj in objects:
        if obj is None: continue
        obj.parent=node
        obj.matrix_parent_inverse=node.matrix_world.inverted()
    PIVOTS[name]=list(pivot)
    return node

def solid(obj,thickness):
    select(obj)
    m=obj.modifiers.new("Real panel thickness","SOLIDIFY");m.thickness=thickness;m.offset=-1
    bpy.ops.object.modifier_apply(modifier=m.name)
    return obj

def source_copy():
    bpy.ops.import_scene.gltf(filepath=str(SOURCE))
    obj=next(o for o in bpy.context.scene.objects if o.type=="MESH")
    select(obj)
    bpy.ops.object.transform_apply(location=True,rotation=True,scale=True)
    m=obj.modifiers.new("Donor preview decimation","DECIMATE")
    m.ratio=.041;m.use_collapse_triangulate=True
    bpy.ops.object.modifier_apply(modifier=m.name)
    for vert in obj.data.vertices:
        x,z,y=vert.co; vert.co=v(x*2.58,y*2.99,-z*2.62)
    for img in bpy.data.images:
        if img.size[0]>1024: img.scale(1024,1024);img.pack()
    export(OUT/"source-preview.glb",True)
    bpy.data.objects.remove(obj,do_unlink=True)

def door_details(groups):
    for name,(side,shape) in DOORS.items():
        front=name[4]=='F'
        z=.89 if front else -.095
        pivot=(side*.912,.78,z)
        panel=solid(shell_mesh(name+"Skin",groups[name],"BodyPaint"),.025)
        window=shell_mesh(name+"GlassMesh",groups[name+"Glass"],"Glass")
        contour=WINDOWS["Front" if front else "Rear"]
        outline=[(side*body_width(y,z),y,z)
                 for a,b in zip(contour,contour[1:]+contour[:1])
                 for j in range(9)
                 for z,y in [(lerp(a[0],b[0],j/9),lerp(a[1],b[1],j/9))]]
        window_frame=loop(name+"WindowSeal",outline,.013,"Rubber",1)
        window_trim=loop(name+"WindowBrightwork",[(x+side*.009,y,z) for x,y,z in outline],.0045,"Chrome",1)
        zmid=.427 if front else -.47
        interior=rounded(name+"MapPanel",(side*.856,.801,zmid),(.085,.65,.803 if front else .73),"Tan",.045)
        kick=rounded(name+"KickPanel",(side*.824,.617,zmid),(.069,.27,.754 if front else .69),"Saddle",.034)
        armrest=rounded(name+"Armrest",(side*.773,.96,zmid),(.13,.075,.36),"Dash",.025)
        exterior_z=zmid-.20
        hardware=[
            line("SideMoulding",[(side*(body_width(1.08,zmid-.30)+.018),1.08,zmid-.30),
                                  (side*(body_width(1.08,zmid+.33)+.018),1.08,zmid+.33)],.009,"Chrome"),
            rounded(name+"LatchBase",(side*.984,1.151,exterior_z),(.027,.064,.150),"Rubber",.015),
            rounded(name+"Latch",(side*1.005,1.165,exterior_z),(.024,.024,.122),"Chrome",.009),
            rounded(name+"InnerLatch",(side*.801,1.066,zmid+.15),(.030,.032,.083),"Chrome",.007)]
        if front:
            hardware += [
                line("MirrorStalk",[(side*.882,1.281,.765),(side*1.018,1.325,.79)],.028,"Chrome"),
                rounded("MirrorShell",(side*1.078,1.372,.791),(.175,.112,.060),"Chrome",.026),
                rounded("MirrorGlass",(side*1.078,1.375,.754),(.141,.084,.013),"Iron",.012)]
        assembly(name,pivot,[panel,window,combine(name+"WindowTrim",[window_frame,window_trim]),combine(name+"Lining",[interior,kick,armrest]+hardware)])

def axial(name,center,profile,mat,axis="z",steps=48):
    """Revolve a section in metres without pinched cap triangles or hard facet normals."""
    x,y,z=center
    polygons=[]
    def point(p,t):
        axial,r=p
        if axis=="x":
            return x+axial,y+r*cos(t),z+r*sin(t)
        return x+r*cos(t),y+r*sin(t),z+axial
    for i in range(steps):
        a,b=i*tau/steps,(i+1)*tau/steps
        for p,q in zip(profile,profile[1:]):
            polygons.append([point(p,a),point(q,a),point(q,b),point(p,b)])
    return shell_mesh(name,polygons,mat)

def exterior(groups):
    solid(shell_mesh("Body",groups["Body"],"BodyPaint"),.019)
    solid(shell_mesh("Roof",groups["Roof"],"BodyPaint"),.031)
    for name in ("Windshield","RearWindow"):
        shell_mesh(name,groups[name],"Glass")
        parts=[loop(name+"Seal",groups[name+"Seal"],.019,"Rubber",1),
               loop(name+"Chrome",[(x,y+.004,z+(.012 if name=="Windshield" else -.012))
                              for x,y,z in groups[name+"Seal"]],.006,"Chrome",1)]
        for side in groups[name+"Pillar"]:
            parts.append(line(name+"Pillar",[(x*1.029,y,z) for x,y,z in side],.027,"BodyPaint",2))
        combine(name+"Surround",parts)
    for name,pivot in [("Hood",(0,1.072,2.058)),("Trunk",(0,1.188,-1.385))]:
        sheet=solid(shell_mesh(name+"Stamped",groups[name],"BodyPaint"),.026)
        rib=rounded(name+"InnerRib",(0,1.067 if name=="Hood" else 1.057,pivot[2]+(-.47 if name=="Hood" else -.32)),
            (1.47,.038,.69 if name=="Hood" else .45),"PaintInner",.025)
        assembly(name,pivot,[sheet,rib])
    for z,label in [(2.146,"Front"),(-2.127,"Rear")]:
        side=1 if z>0 else -1
        combine("Bumper"+label,[rounded("ChromeBlade",(0,.555,z),(2.07,.143,.171),"Chrome",.045),
            *[rounded("Overrider",(x,.567,z+.085*side),(.123,.193,.067),"Rubber",.025) for x in (-.58,.58)],
            rounded("BumperRubber",(0,.557,z+.083*side),(1.89,.034,.018),"Rubber",.007)])
    fascia=[rounded("NosePlinth",(0,.872,2.091),(1.944,.436,.154),"PaintInner",.049),
        rounded("GrilleOuter",(0,.911,2.164),(1.63,.285,.087),"Chrome",.034),
        rounded("GrilleBed",(0,.911,2.214),(1.55,.235,.034),"Dash",.025)]
    for y in (.831,.865,.902,.941,.974):
        fascia.append(rounded("GrilleSlat",(0,y,2.236),(.754,.013,.024),"Chrome",.004))
    fascia.append(rounded("GrilleBadge",(0,.920,2.256),(.071,.064,.012),"BrakeLight",.01))
    combine("Grille",fascia)
    lenses=[]
    rings=[]
    reflectors=[]
    bulbs=[]
    for sign in (-1,1):
        for i,x in enumerate((.555,.78)):
            x*=sign
            r=.092 if i==0 else .103
            center=(x,.918,2.218)
            rings.append(axial("LampBezel",center,[(-.013,r-.007),(-.012,r+.009),
                (.006,r+.016),(.022,r+.016),(.033,r+.008),(.031,r-.002)],"Chrome"))
            reflectors.append(axial("LampReflector",center,[(-.011,0),(-.007,r*.36),
                (.003,r*.69),(.013,r*.92),(.025,r)],"LampReflector"))
            lens=axial("RoundLens",center,[(.029,r),(.042,r*.96),(.052,r*.76),
                (.057,r*.48),(.059,0)],"LampGlass")
            lenses.append(lens)
            bulbs.append(cylinder("Bulb",(x,.918,2.228),(x,.918,2.251),r*.28,"Headlamp",24,r*.23))
            for q in (-.58,-.34,0,.34,.58):
                span=r*(1-q*q)**.5*.77
                reflectors.append(line("LensFlute",[(x+r*q,.918-span,2.255),(x+r*q,.918+span,2.256)],
                    .0017,"LampReflector",1))
        rings.append(rounded("NoseIndicator",(sign*.770,.697,2.229),(.252,.083,.045),"Amber",.017))
        rings.append(rounded("IndicatorRim",(sign*.770,.697,2.214),(.279,.100,.027),"Chrome",.017))
    combine("HeadlampBezels",rings)
    combine("HeadlampOptics",reflectors+lenses)
    combine("Headlamps",bulbs)
    wipers=[]
    for x in (-.43,.30):
        wipers.append(cylinder("WiperPivot",(x,1.255,1.231),(x,1.284,1.224),.023,"Dash",16))
        wipers.append(line("WiperArm",[(x,1.281,1.224),(x+.080,1.305,1.215),
                                      (x+.285,1.359,1.184)],.008,"Iron",1))
        wipers.append(line("WiperBlade",[(x+.031,1.337,1.195),(x+.388,1.390,1.159)],
                           .011,"Rubber",2))
    combine("Wipers",wipers)
    rear=[rounded("TailBodyPanel",(0,.829,-2.063),(1.938,.376,.194),"BodyPaint",.047),
          rounded("PlateInset",(0,.807,-2.167),(.397,.119,.024),"Dash",.012)]
    lenses=[]
    for sign in (-1,1):
        rear.append(rounded("TailBezel",(sign*.686,.859,-2.160),(.491,.213,.057),"Chrome",.034))
        for x,w,mat in [(.845,.132,"Amber"),(.683,.178,"BrakeLight"),(.515,.124,"Reverse")]:
            lenses.append(rounded("TailLens",(sign*x,.861,-2.193),(w,.158,.051),mat,.020))
    combine("RearFascia",rear)
    combine("TailLights",lenses)
    for side in (-1,1):
        for z in WHEEL_Z:
            rail=[]
            for i in range(31):
                t=pi*.14+i*pi*.72/30
                dz=.423*cos(t)
                y=.389+.464*sin(t)
                rail.append((side*(body_width(y,z+dz)+.006),y,z+dz))
            line("WheelArchLip",rail,.012,"BodyPaint",2)
        line("SideBrightwork",[(side*.967,1.089,-2.067),(side*.988,1.089,-1.33)],.009,"Chrome")
        line("FenderBrightwork",[(side*.977,1.086,1.11),(side*.975,1.086,2.038)],.009,"Chrome")

def wheels():
    for name,side,z in [("WheelFL",1,WHEEL_Z[0]),("WheelFR",-1,WHEEL_Z[0]),("WheelRL",1,WHEEL_Z[1]),("WheelRR",-1,WHEEL_Z[1])]:
        x=.907*side;y=.389
        profile=[(-.130,.237),(-.145,.265),(-.153,.304),(-.143,.343),(-.116,.370),
                 (-.081,.383),(0,.387),(.081,.383),(.116,.370),(.143,.343),(.153,.304),
                 (.145,.265),(.130,.237),(-.130,.237)]
        tire=axial(name+"Tire",(x,y,z),profile,"Rubber","x",64)
        tread=[]
        for i in range(32):
            # Two staggered bands of low, broad pads on the round shoulder.
            angle=i*tau/32
            for sign in (-1,1):
                a=angle+sign*.029
                tread.append(line("TreadPad",[
                    (x+sign*.020,y+.386*cos(a),z+.386*sin(a)),
                    (x+sign*.051,y+.385*cos(a+sign*.027),z+.385*sin(a+sign*.027)),
                    (x+sign*.090,y+.378*cos(a+sign*.105),z+.378*sin(a+sign*.105))],
                    .004,"Tread",0))
        rim=[axial("PressedWheel",(x,y,z),[(side*.146,.247),(side*.157,.241),(side*.166,.223),
                (side*.159,.205),(side*.158,.179),(side*.137,.117),(side*.142,0)],"Chrome","x",48),
             axial("Hubcap",(x,y,z),[(side*.146,.122),(side*.163,.109),(side*.173,.086),
                (side*.183,.060),(side*.187,0)],"Chrome","x",36)]
        for i in range(12):
            a=i*tau/12
            yy,zz=y+.174*cos(a),z+.174*sin(a)
            rim.append(cylinder("Vent",(x+side*.158,yy,zz),(x+side*.168,yy,zz),.027,"Dash",12,.023))
        rim.append(cylinder("HubBadge",(x+side*.186,y,z),(x+side*.191,y,z),.034,"Iron",24,.030))
        assembly(name,(x,y,z),[combine(name+"Mesh",[tire,*tread,*rim])])

def cabin():
    trim=[
        rounded("FloorPan",(0,.324,-.25),(1.72,.092,2.52),"Dash",.050),
        rounded("Carpet",(0,.375,-.24),(1.665,.042,2.40),"Saddle",.034),
        rounded("CenterTunnel",(0,.43,.115),(.162,.16,1.56),"Dash",.045),
        rounded("FrontFootwell",(0,.50,1.047),(1.692,.263,.102),"Dash",.026),
        rounded("ParcelShelf",(0,1.145,-1.192),(1.433,.064,.30),"Saddle",.035),
        rounded("RearBulkhead",(0,.681,-1.335),(1.63,.713,.081),"PaintInner",.025)]
    roof=[[(x,y,z) for x,y,z in [(-.72,1.913,-.94),(.72,1.913,-.94),(.75,1.938,-.56),(-.75,1.938,-.56)]],
          [(-.75,1.938,-.56),(.75,1.938,-.56),(.74,1.948,.37),(-.74,1.948,.37)],
          [(-.74,1.948,.37),(.74,1.948,.37),(.68,1.906,.666),(-.68,1.906,.666)]]
    solid(shell_mesh("Headliner",roof,"Headliner"),.025)
    for sign in (-1,1):
        trim+=[
            rounded("DoorSill",(sign*.889,.411,-.098),(.109,.064,1.93),"PaintInner",.020),
            line("BSash",[(sign*.882,.411,-.064),(sign*.856,1.21,-.064),(sign*.765,1.887,-.064)],.030,"Saddle"),
            line("APillarLining",[(sign*.835,1.207,1.035),(sign*.742,1.849,.654)],.030,"Headliner"),
            line("CPillarLining",[(sign*.864,1.207,-1.324),(sign*.745,1.858,-.938)],.035,"Headliner"),
            rounded("SunVisor",(sign*.442,1.834,.688),(.384,.034,.122),"Tan",.015)]
    trim.extend([
        line("MirrorMount",[(0,1.916,.750),(0,1.849,.697),(0,1.802,.686)],.019,"Dash",2),
        rounded("InteriorMirrorHousing",(0,1.773,.678),(.275,.097,.046),"Dash",.024),
        rounded("InteriorMirror",(0,1.773,.650),(.249,.072,.012),"LampReflector",.014),
    ])
    combine("CabinTrim",trim)
    for seat,x in [("SeatDriver",.452),("SeatPassenger",-.452)]:
        cushion=[rounded("SeatRail",(x,.456,.143),(.413,.078,.494),"Iron",.029),
            rounded("SeatCushion",(x,.550,.163),(.607,.213,.594),"Saddle",.094),
            rounded("SeatInsert",(x,.645,.196),(.425,.065,.431),"Tan",.031)]
        back=rounded("SeatBack",(x,.904,-.106),(.580,.649,.199),"Saddle",.088)
        back.rotation_euler.x=-.14
        insert=rounded("BackInsert",(x,.897,-.009),(.422,.489,.071),"Tan",.033)
        insert.rotation_euler.x=-.14
        head=rounded("Headrest",(x,1.268,-.183),(.310,.158,.147),"Saddle",.056)
        cushion+= [back,insert,head]
        for dx in (-.078,.078):
            cushion.append(cylinder("HeadrestPost",(x+dx,1.164,-.175),(x+dx,1.239,-.175),.012,"Chrome",12))
        for dz in (-.13,-.055,.019,.095,.17):
            cushion.append(line("Stitch",[(x-.188,.681,.17+dz),(x+.188,.681,.17+dz)],.003,"Piping",1))
        assembly(seat,(x,.647,.17),[combine(seat+"Upholstery",cushion)])
    rear=[rounded("RearBenchBase",(0,.538,-.828),(1.49,.18,.575),"Saddle",.079),
          rounded("RearBenchInsert",(0,.619,-.804),(1.27,.087,.445),"Tan",.040),
          rounded("RearBenchBack",(0,.878,-1.105),(1.50,.50,.217),"Saddle",.095),
          rounded("RearBackInsert",(0,.879,-.991),(1.237,.345,.056),"Tan",.028)]
    for x in (-.44,-.264,0,.264,.44):
        rear.append(line("BenchTuft",[(x,.722,-.960),(x,1.037,-.960)],.004,"Piping",1))
    combine("RearBench",rear)
    dash=[rounded("DashTop",(0,1.164,.986),(1.704,.164,.331),"Dash",.058),
          rounded("DashLower",(0,1.025,.972),(1.670,.187,.241),"Dash",.056),
          rounded("WalnutStrip",(0,1.087,.823),(1.585,.115,.028),"Saddle",.018),
          rounded("InstrumentBinnacle",(.446,1.181,.816),(.710,.226,.139),"Dash",.044),
          rounded("Glovebox",(-.481,1.077,.811),(.404,.093,.027),"Saddle",.014),
          rounded("GloveLatch",(-.482,1.103,.789),(.077,.024,.016),"Chrome",.007)]
    for cx,cy,r in [( .47,1.203,.082),(.689,1.195,.044),(.264,1.195,.053),(.113,1.184,.030)]:
        dash.append(axial("GaugeBezel",(cx,cy,.735),[(.023,r+.008),(.001,r+.010),
            (-.021,r+.006),(-.026,r-.003)],"Chrome",steps=40))
        dash.append(cylinder("GaugeFace",(cx,cy,.722),(cx,cy,.715),r,"Dash",32))
        for i in range(21):
            a=pi*.16+i*pi*1.68/20
            k=r*(.69 if i%5==0 else .81)
            end=r*.91
            dash.append(line("GaugeTick",[(cx+k*cos(a),cy+k*sin(a),.711),
                (cx+end*cos(a),cy+end*sin(a),.711)],.002 if i%5==0 else .0012,"GaugeIvory",1))
        dash.append(line("Needle",[(cx,cy,.707),(cx-r*.57,cy-r*.32,.707)],.002,"Needle",1))
    for x in (-.082,-.201):
        dash.append(rounded("Vent",(x,1.137,.805),(.087,.054,.03),"Rubber",.009))
        for y in (1.121,1.135,1.151):
            dash.append(rounded("VentVane",(x,y,.786),(.07,.004,.012),"Iron",.001))
    dash.extend([cylinder("RadioKnob",(-.067,1.048,.82),(-.067,1.048,.781),.023,"Chrome",20),
                 rounded("RadioDial",(-.159,1.056,.806),(.1,.045,.02),"GaugeIvory",.007)])
    combine("Dashboard",dash)
    wheel=(.445,1.073,.619)
    steering=[loop("SteeringRim",[(wheel[0]+.231*cos(i*tau/56),wheel[1]+.219*sin(i*tau/56),
                wheel[2]+.057*sin(i*tau/56)) for i in range(56)],.025,"Rubber"),
        rounded("HornPad",wheel,(.209,.123,.082),"Dash",.035),
        rounded("SteeringBadge",(wheel[0],wheel[1],wheel[2]-.043),(.074,.042,.013),"Chrome",.014)]
    for sign in (-1,1):
        steering.append(line("WheelSpoke",[wheel,(wheel[0]+.161*sign,wheel[1]-.073,wheel[2]-.014),
            (wheel[0]+.218*sign,wheel[1]-.065,wheel[2]-.017)],.021,"Dash"))
    assembly("Steering",wheel,[combine("SteeringWheelMesh",steering)])
    cylinder("SteeringColumn",(.445,1.073,.660),(.445,.971,.906),.043,"Dash",24)
    assembly("PedalRack",(.445,.455,.947),[combine("Pedals",[
        piece
        for x,y,w in [(.270,.449,.076),(.425,.455,.083),(.590,.437,.055)]
        for piece in [rounded("PedalPad",(x,y,.947),(w,.120,.029),"Rubber",.012),
                      line("PedalArm",[(x,y,.969),(x,y+.184,1.016)],.011,"Iron",1)]])])
    cylinder("ShifterShaft",(.02,.487,.331),(.044,.751,.299),.016,"Chrome")
    rounded("ShifterBoot",(.02,.511,.331),(.151,.106,.166),"Rubber",.036)
    rounded("Knob",(.044,.765,.298),(.072,.070,.067),"Dash",.025)
    rounded("Handbrake",(0,.551,-.104),(.063,.053,.252),"Dash",.021)

def cargo_and_bay():
    combine("CargoLiner",[
        rounded("BootFloor",(0,.608,-1.739),(1.545,.081,.678),"Saddle",.035),
        rounded("BootBulkhead",(0,.815,-1.390),(1.624,.425,.078),"Dash",.026),
        rounded("BootBack",(0,.822,-2.059),(1.668,.432,.085),"Dash",.026),
        *[rounded("BootSide",(x,.815,-1.744),(.095,.417,.661),"Dash",.026) for x in (-.797,.797)],
        *[rounded("CargoRubberStrip",(0,.652,z),(1.457,.013,.028),"Dash",.004) for z in (-1.977,-1.822,-1.668,-1.514)]])
    combine("EngineBay",[
        rounded("BayPan",(0,.701,1.592),(1.685,.099,.928),"PaintInner",.038),
        rounded("Firewall",(0,.881,1.117),(1.631,.374,.076),"Iron",.03),
        rounded("Block",(0,.899,1.587),(.539,.263,.546),"Iron",.061),
        rounded("ValveCover",(.005,1.044,1.551),(.376,.083,.450),"Chrome",.025),
        rounded("Radiator",(0,.922,1.932),(1.401,.221,.111),"Dash",.029),
        rounded("Battery",(-.694,.901,1.793),(.266,.217,.254),"Rubber",.023),
        rounded("CoolantBottle",(.706,.901,1.585),(.197,.167,.176),"Headliner",.037)])

def tris():
    total=0
    for o in bpy.context.scene.objects:
        if o.type=="MESH":
            o.data.calc_loop_triangles()
            total+=len(o.data.loop_triangles)
    return total

def simplify(ratio):
    for o in list(bpy.context.scene.objects):
        if o.type!="MESH" or len(o.data.polygons)<80: continue
        if o.name.endswith("InnerRib"): continue
        tree=BVHTree.FromPolygons([vertex.co.copy() for vertex in o.data.vertices],
                                  [tuple(face.vertices) for face in o.data.polygons])
        select(o)
        m=o.modifiers.new("Distance simplification","DECIMATE")
        m.ratio=ratio;m.use_collapse_triangulate=True
        m.delimit={'MATERIAL','SHARP'}
        bpy.ops.object.modifier_apply(modifier=m.name)
        for vertex in o.data.vertices:
            position,_,_,error=tree.find_nearest(vertex.co)
            if position is not None and error>.009:
                vertex.co=position+(vertex.co-position)*(.009/error)
        o.data.update()

def main():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    source_copy()
    groups=fit_shell()
    fit_mats()
    bpy.context.scene.unit_settings.system="METRIC"
    exterior(groups)
    door_details(groups)
    wheels()
    cabin()
    cargo_and_bay()
    select(bpy.data.objects["Body"])
    out=EDITABLE/"Vaz2106.blend"
    bpy.context.preferences.filepaths.save_version=0
    bpy.ops.wm.save_as_mainfile(filepath=str(out))
    levels=[]
    for i,ratio in enumerate((.34,.53,.49)):
        simplify(ratio)
        name=f"vaz2106-lod{i}.glb"
        export(OUT/name)
        levels.append(dict(file=name,triangles=tris()))
    inventory=dict(source=str(SOURCE.relative_to(ROOT)),sha256=hashlib.sha256(SOURCE.read_bytes()).hexdigest(),
                   editable=str(out.relative_to(ROOT)),levels=levels,pivots=PIVOTS)
    (OUT/"inventory.json").write_text(json.dumps(inventory,indent=2)+"\n")
    print("VEHICLE INVENTORY",inventory,flush=True)

if __name__=="__main__":
    main()
