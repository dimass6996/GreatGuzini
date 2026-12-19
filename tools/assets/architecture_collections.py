"""Exports meter-fit Classic, Modern and Industrial joinery from audited donors."""
import json
from pathlib import Path
import struct
import sys

import bpy
from mathutils import Matrix

sys.path.insert(0,str(Path(__file__).resolve().parent))
import countryside_phase_a as base

DEST=base.DEST/"architecture"
ENTRIES=[]
PALETTES={
    "classic": dict(frame="34454C", trim="B6AF97", bead="D9C6A7", leaf="644331", sill="BCBAA3", metal="91846E"),
    "modern": dict(frame="2D3339", trim="363C41", bead="73838A", leaf="3D4347", sill="B3B7AE", metal="82949C"),
    "industrial": dict(frame="47565A", trim="B0B9B7", bead="D3D7CC", leaf="42616B", sill="9BABA9", metal="ABBCBF"),
}

def mat(pack, role, rough=.71, metal=0):
    return base.material(role,PALETTES[pack][role],rough,metal)

def save(pack,name,target,source,fit,right=False):
    key=f"{pack}.{name}"
    path=DEST/(key+".glb")
    bpy.ops.export_scene.gltf(filepath=str(path),export_format="GLB",export_yup=True,use_active_scene=True)
    data=path.read_bytes()
    length=struct.unpack_from("<I",data,12)[0]
    content=json.loads(data[20:20+length])
    counts=content["accessors"]
    total=sum(counts[p["indices"]]["count"]//3 for m in content["meshes"] for p in m["primitives"])
    row=dict(id=key,target=target,model=path.name,fit=fit,triangles=total,collection=pack,
             slots=[m["name"] for m in content["materials"]],source=source,
             license="CC0 1.0 derivative" if source.startswith("game/assets/unpacked") else "VILLAGE original / approved project asset")
    if target=="door":
        row["hinge"]="right" if right else "left"
    ENTRIES.append(row)

def prism(name,x,y,z,width,depth,height,material,parent=None,bevel=.004):
    x0,x1=x-width/2,x+width/2
    y0,y1=y-depth/2,y+depth/2
    z0,z1=z-height/2,z+height/2
    vertices=[(X,Y,Z) for X,Y,Z in [(x0,y0,z0),(x1,y0,z0),(x1,y1,z0),(x0,y1,z0),
                  (x0,y0,z1),(x1,y0,z1),(x1,y1,z1),(x0,y1,z1)]]
    obj=base.authored(name,vertices,[(0,3,2,1),(4,5,6,7),(0,1,5,4),(1,2,6,5),(2,3,7,6),(3,0,4,7)],material,bevel)
    obj.parent=parent
    return obj

def jamb(pack,w,h,depth,sill=False):
    # The profiles have different returns, depths, crowns and glaze seats even at identical mounting dimensions.
    spans={
        "classic":[(0,0),(.011,.026),(.034,.079),(.071,.077),(.088,.064),(.097,.025),(.097,0)],
        "modern":[(0,0),(.009,.049),(.029,.049),(.044,.033),(.064,.033),(.074,0)],
        "industrial":[(0,0),(.010,.037),(.035,.037),(.047,.059),(.066,.059),(.076,.045),(.082,0)]
    }
    for side in (-1,1):
        radius=depth*.5
        rings=[]
        for spread,relief in spans[pack]:
            y=side*(radius-.003+relief*(1 if side<0 else .60))
            rings.append([(-w/2-spread,y,0),(w/2+spread,y,0),(w/2+spread,y,h+spread),(-w/2-spread,y,h+spread)])
        vertices=[v for ring in rings for v in ring]
        surfaces=[]
        for a in range(len(rings)):
            b=(a+1)%len(rings)
            for k in range(1,4):
                t=(k+1)%4
                surfaces.append((a*4+k,a*4+t,b*4+t,b*4+k))
        surfaces.extend([tuple(range(0,len(vertices),4)),tuple(range(1,len(vertices),4))[::-1]])
        profile=base.authored(f"{pack} {'inside' if side>0 else 'street'} casing",vertices,surfaces,
                              mat(pack,"trim",.84),.003)
        profile.data.materials.append(mat(pack,"bead",.78))
        for polygon in profile.data.polygons:
            if len(polygon.vertices)==4 and min(v//4 for v in polygon.vertices)==2:
                polygon.material_index=1
    if sill:
        size=.094 if pack=="classic" else .042 if pack=="modern" else .057
        profile=[(-depth/2-size,-.032),(-depth/2-size+.007,-.009),(-depth/2-size+.022,.014),
                 (-depth/2+.033,.018),(-depth/2+.033,-.035)]
        vertices=[(x,y,z) for x in (-w/2-.078,w/2+.078) for y,z in profile]
        n=len(profile)
        surfaces=[(i,(i+1)%n,(i+1)%n+n,i+n) for i in range(n)]
        surfaces.extend([tuple(reversed(range(n))),tuple(range(n,2*n))])
        base.authored(f"{pack} rolled sill",vertices,surfaces,mat(pack,"sill",.83),.006)
    if pack=="classic":
        # Stone lintel extends into the trim allowance. Retains the standard rectangular opening.
        prism("Limestone lintel",0,-depth/2-.052,h+.063,w+.16,.073,.060,mat(pack,"sill",.88),bevel=.009)

def window(pack,name,width,height,depth):
    single=pack=="modern"
    file="wallWindow.glb" if single else "wallWindowSlide.glb"
    donor=base.SOURCES["kenney"]+file
    leaf_names=["window"] if single else ["windowBottom","windowTop"]
    parts=base.import_parts(donor,leaf_names)
    bpy.data.materials["glass"].name="original glass"
    frame=mat(pack,"frame",.57,.14)
    glass=base.material("glass","AECBD4" if single else "BDD0C9",.15,opacity=.39)
    panes=2 if width>1.5 else 1
    for i in range(panes):
        for name0 in leaf_names:
            obj=parts[name0]
            if i==0:
                transform=obj.data.copy()
                obj["donor_geometry"]=transform.name
            else:
                duplicate=obj.copy()
                duplicate.data=bpy.data.meshes[obj["donor_geometry"]].copy()
                bpy.context.collection.objects.link(duplicate)
                obj=duplicate
            w=width/panes
            x0=(i+.5)*w-width/2
            base.remap(obj,lambda x,y,z: (x0+(x-.5)*(w-.014)/.37458,(y-.025)*1.6,
                                           .008+(z-.392708)*(height-.016)/.66411),
                       {"wood":frame,"original glass":glass,"*":glass})
            if i>0:
                # The copied donor mesh retains its original material indices.
                pass
    if pack=="classic":
        for x in (-width*.165,width*.165):
            prism("Traditional glazing bar",x,-.027,height*.50,.026,.034,height-.12,frame)
    if pack=="industrial":
        for y in (.026,-.026):
            for x in (-width*.247,width*.247):
                prism("Metal glazing mullion",x,y,height*.5,.029,.035,height-.10,frame)
    jamb(pack,width-.004,height,depth,True)
    save(pack,name,"window" if width<1.5 else "panorama",donor,[width,height,depth])

def door(pack,name,depth,right):
    donor=base.SOURCES["kenney"]+("doorway.glb" if pack=="classic" else "doorwayFront.glb")
    holder="doorway(Clone)" if pack=="classic" else "doorwayFront(Clone)"
    parts=base.import_parts(donor,[holder,"door"])
    casing=mat(pack,"frame",.71,.16)
    leaf=mat(pack,"leaf",.61,.12 if pack=="classic" else .31)
    handle=mat(pack,"metal",.39,.65)
    glazing=base.material("door-glass","AEC4C8",.25,opacity=.46)
    base.remap(parts[holder],lambda x,y,z: ((x-.243)*.975/.4293,(y-.04455)*depth*6.66,z*2.05/.98118),
               {"*":casing})
    model=parts["door"]
    base.remap(model,lambda x,y,z: ((x-.243)*.961/.4293,(y-.04455)*1.48,z*2.069/.98118+.012),
               {"wood":leaf,"metal":handle if pack=="classic" else leaf,"metalDark":handle,"glass":glazing})
    if pack=="industrial":
        for z in (.22,1.82):
            prism("Door reinforcement",0,-.045,z,.884,.043,.105,handle,model,.008)
    for child in list(model.children):
        child.location.x+=.47
    model.data.transform(Matrix.Translation((.47,0,0)))
    model.location.x=-.47
    jamb(pack,.993,2.1,depth)
    if right:
        for obj in bpy.context.scene.objects:
            if obj.type!="MESH":
                continue
            obj.data.transform(Matrix.Scale(-1,4,(1,0,0)))
            obj.data.flip_normals()
            obj.location.x*=-1
    save(pack,name,"door",donor,[1,2.1,depth],right)

def column(pack,height,name):
    donor=base.SOURCES["kaykit"]+"pillar_A.gltf"
    parts=base.import_parts(donor,["pillar_A"])
    obj=parts["pillar_A"]
    if pack=="industrial":
        bpy.data.objects.remove(obj,do_unlink=True)
        steel=mat(pack,"frame",.54,.56)
        # Rolled I-section is authored because the audited library lacks a fitting structural steel section.
        section=[(-.112,-.107),(.112,-.107),(.112,-.065),(.021,-.065),(.021,.065),(.112,.065),
                 (.112,.107),(-.112,.107),(-.112,.065),(-.021,.065),(-.021,-.065),(-.112,-.065)]
        n=len(section)
        points=[(x,y,z) for z in (0,height) for x,y in section]
        faces=[(i,(i+1)%n,(i+1)%n+n,i+n) for i in range(n)]
        faces.extend([tuple(range(n))[::-1],tuple(range(n,n*2))])
        base.authored("Rolled I column",points,faces,steel,.006)
        for z in (.032,height-.032):
            prism("Bolted shoe",0,0,z,.274,.272,.064,mat(pack,"metal",.66,.47),bevel=.008)
        source="tools/assets/architecture_collections.py"
    else:
        source=donor
        base.remap(obj,lambda x,y,z:(x*.43,y*.43,z*height/4.1),{"*":mat(pack,"sill",.87)})
        for z in (.055,height-.055):
            prism("Column plinth",0,0,z,.282,.282,.11,mat(pack,"trim",.87),bevel=.013)
    save(pack,name,"column",source,[.24,height,.24])

def gate(pack):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    group=bpy.data.objects.new("Lift leaf",None)
    bpy.context.collection.objects.link(group)
    leaf=mat(pack,"leaf",.65,.11 if pack=="classic" else .46)
    hardware=mat(pack,"metal",.57,.57)
    matte=mat(pack,"frame",.83,.26)
    prism("Continuous lift backing",0,.028,1.24,2.972,.052,2.48,matte,group)
    count=4 if pack=="modern" else 5
    for i in range(count):
        step=2.48/count
        h=step*(i+.5)
        prism("Lift segment",0,-.024,h,2.95,.069,step-.013,leaf,group,bevel=.007)
        if pack=="industrial":
            prism("Steel folded seam",0,-.058,h+step*.205,2.94,.035,.057,hardware,group,.005)
    for x in (-1.42,1.42):
        prism("Lift guide",x,-.058,1.245,.071,.044,2.45,hardware,group)
    if pack=="classic":
        for x in (-1.0,-.49,0,.49,1.0):
            prism("Carriage door stile",x,-.059,1.241,.046,.039,2.425,matte,group)
    for x in (-.42,.42):
        prism("Pull handle",x,-.085,.84,.16,.069,.043,hardware,group,.007)
    jamb(pack,2.99,2.5,.30)
    save(pack,"gate","garage","tools/assets/architecture_collections.py",[3,2.5,.30])

if __name__=="__main__":
    DEST.mkdir(parents=True,exist_ok=True)
    for pack in PALETTES:
        for depth,suffix in ((.30,""),(.10,"-partition")):
            window(pack,"window"+suffix,1,1.79,depth)
            window(pack,"panorama"+suffix,2,2.20,depth)
            door(pack,"door"+suffix,depth,False)
            door(pack,"door"+suffix+"-right",depth,True)
        gate(pack)
        column(pack,2.75,"column")
        column(pack,1.5,"low-column")
    (DEST/"models.json").write_text(json.dumps(ENTRIES,indent=2)+"\n")
