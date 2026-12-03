"""Generate presentation-only Building Kit GLBs from the existing parametric modules."""
import json
from pathlib import Path
import sys

import bpy

sys.path.insert(0,str(Path(__file__).resolve().parent))
import building_kit as b

ROOT=b.OUTPUT
ART=ROOT/"art"
BASE={p["id"]:p for p in json.loads((ROOT/"kit.json").read_text())["parts"]}
FINISH=b.Part.finish
CONFIG=json.loads((ART/"presets.json").read_text())
STYLE={}


def clean():
    for obj in list(bpy.context.scene.objects):
        bpy.data.objects.remove(obj,do_unlink=True)


def solid(p,low,high,slot,roundness=1):
    p.solid(low,high,slot,STYLE["bevel"]*roundness,False)


def extrusion(name,shape,lo,hi,axis,slot,rim=None):
    return b.prism(name,shape,lo,hi,axis,slot,rim)


def full_length(p,w,y0,y1,z0,z1,slot):
    # A chamfered section extruded along the mating axis. Square ends meet without a bevel gap.
    r=min(STYLE["bevel"]*.80,(y1-y0)*.20,(z1-z0)*.20)
    profile=[(y0,z0+r),(y0+r,z0),(y1-r,z0),(y1,z0+r),
             (y1,z1-r),(y1-r,z1),(y0+r,z1),(y0,z1-r)]
    extrusion(p.id,profile,0,w,"x",slot)


def timber(p, start, end, width, lo, hi, slot):
    # Section in the gable plane, depth normal to its weather face.
    from math import hypot
    dx,dy=end[0]-start[0],end[1]-start[1]
    length=hypot(dx,dy)
    nx,ny=-dy*width/(2*length),dx*width/(2*length)
    outline=[(start[0]+nx,start[1]+ny),(end[0]+nx,end[1]+ny),
             (end[0]-nx,end[1]-ny),(start[0]-nx,start[1]-ny)]
    extrusion(p.id,outline,lo,hi,"z",slot)


def gable_detail(p):
    if not p.id.startswith("gable-end-"): return False
    run=int(p.id[-1])
    rise=2.22 if run==4 else 3.18
    amount=STYLE["projection"]
    beam=.110*amount
    reach=.104*amount
    solid(p,(.22,.084,-reach*1.14),(2*run-.22,.084+beam,.016),"trim",1.17)
    if STYLE["id"]=="soft": return True
    # Raised rake timbers and a crown above the existing loft window.
    for a,z in (((.21,.094),(run,rise-.105)),((run,rise-.105),(2*run-.21,.094))):
        timber(p,a,z,beam,-reach,-.006,"trim")
    center=run
    solid(p,(center-beam*.62,1.35,-reach*1.11),(center+beam*.62,rise-.17,.014),"trim",1.22)
    if STYLE["id"]=="cartoon":
        for variant in (-1,1):
            timber(p,(center+.21*variant,1.39),(center+1.05*variant,1.99),beam*.82,
                   -reach*.96,-.009,"trim")
    return True



def cover(p):
    w,_,depth=p.dimensions
    k=STYLE["roof"]
    reach=STYLE["projection"]
    if p.placement=="flat":
        clean()
        p.solid((0,0,0),(w,.20*k,depth),["roof","roof","ceiling","roof","roof","roof"],collides=False)
        return
    clean()
    run=int(p.placement.split("-")[1])
    thickness=.17*k
    if p.placement.startswith("gable"):
        rise={4:2.22,5:3.18}[run]
        span=2*run
        eave=.41*reach
        tip=-rise*eave/run
        # The underside still lands on the original eave and ridge anchors.
        outline=[(tip,-eave),(rise,run),(tip,span+eave),
                 (tip+thickness,span+eave),(rise+thickness,run),(tip+thickness,-eave)]
        extrusion("continuous gable shell",outline,0,w,"x","roof",["ceiling","ceiling","trim","roof","roof","trim"])
        for z in (-eave,span+eave):
            full_length(p,w,tip-.043,tip+thickness*.80,z-.046*reach,z+.046*reach,"trim")
            full_length(p,w,tip+thickness*.67,tip+thickness*.86,z-.061*reach,z+.061*reach,"metal")
            if STYLE["id"]!="soft":
                full_length(p,w,tip-.090,tip+.005,z-.065*reach,z+.065*reach,"trim")
        ridge=.14*reach
        ridge_top=rise+thickness+.074*k
        extrusion("raised ridge cap",[(rise+thickness-.11,run-ridge),
            (ridge_top-.064,run),(rise+thickness-.11,run+ridge),(rise+thickness-.041,run+ridge),
            (ridge_top,run),(rise+thickness-.041,run-ridge)],0,w,"x","metal")
    else:
        rise=.75 if run==5 else 1.0
        eave=.25*reach
        y0=-.04-(eave-.25)*(rise+.08)/(run+.5)
        y1=rise+.04+(eave-.25)*(rise+.08)/(run+.5)
        # At the wall high end the panel retains the original thickness below upper windows.
        extrusion("continuous shed shell",[(y0,-eave),(y1,run+eave),(y1+.17,run+eave),
                  (y0+thickness,-eave)],0,w,"x","roof",["ceiling","trim","roof","trim"])
        full_length(p,w,y0-.035,y0+thickness*.82,-eave-.055*reach,-eave+.035,"trim")
        full_length(p,w,y0+thickness*.7,y0+thickness*.90,-eave-.071*reach,-eave+.043,"metal")
        width=.044*STYLE["post"]
        tail=.10*reach
        number=max(1,int(w))
        for i in range(number):
            x=.25+i
            z0=-eave+(.13 if STYLE["id"]=="soft" else .040)
            z1=z0+.49*reach
            top=y0+.045
            section=[(top-tail*.55,z0),(top-tail,z0+.105),(top-tail*.84,z1),
                     (top+.11,z1),(top+.055,z0)]
            extrusion("exposed rafter tail",section,x-width,x+width,"x","roof")


def casing(p):
    if p.placement!="ext": return False
    w,h,depth=p.dimensions
    size=STYLE["frame"]
    reach=STYLE["projection"]
    is_door=p.id.endswith(("door","garage"))
    reinforcement=(.088 if not is_door else .103)*size
    head=(.080 if not is_door else .10)*size
    projection=.087*reach
    slot="trim" if is_door else "windowFrame"
    solid(p,(-reinforcement,.013,-projection),(.040,h+.024,.022),slot)
    solid(p,(w-.040,.013,-projection),(w+reinforcement,h+.024,.022),slot)
    solid(p,(-reinforcement-.035,h-.039,-projection-.022),(w+reinforcement+.035,h+head,.037),slot)
    solid(p,(-reinforcement-.055,h+head-.048,-projection-.055),(w+reinforcement+.055,h+head,.027),
          "trim",.9)
    if not is_door:
        # Keep the original clear section between jambs and cap. The sill thickens down and out.
        solid(p,(-reinforcement-.054,-.082*reach,-.148*reach),(w+reinforcement+.054,.047,.021),
              "windowFrame",1.14)
        solid(p,(-reinforcement-.024,-.105*reach,-.105*reach),(w+reinforcement+.024,-.042,.016),
              "trim",.82)
        solid(p,(-.072,-.033,depth-.008),(.044,h+.027,depth+.045*reach),"trim",.70)
        solid(p,(w-.044,-.033,depth-.008),(w+.072,h+.027,depth+.045*reach),"trim",.70)
        solid(p,(-.072,h-.038,depth-.008),(w+.072,h+.058,depth+.045*reach),"trim",.70)
    return True


def door(p):
    clean()
    w,h,_=p.dimensions
    size=STYLE["frame"]
    back=.036*size
    front=-.050*size
    solid(p,(0,0,front),(w,h,back),"door",1.42)
    if p.id.endswith("garage"):
        for i in range(5):
            y=(i+.11)*h/5
            solid(p,(.026,y,front-.025*size),(w-.026,y+.81*h/5,front+.009),"door",.93)
        solid(p,(w/2-.185,.64,front-.065),(w/2+.185,.70,front-.019),"metal",.92)
    else:
        for lo,hi in ((.22,.81),(1.04,1.87)):
            solid(p,(.095,lo,front-.020*size),(w-.095,hi,front+.009),"trim",.76)
            solid(p,(.132,lo+.050,front-.030*size),(w-.132,hi-.050,front-.014*size),"door",.72)
        solid(p,(w-.197,.89,front-.026),(w-.062,1.065,front+.008),"metal",1.02)
        solid(p,(w-.231,.968,front-.079),(w-.071,1.028,front-.023),"metal",.72)
        solid(p,(w-.23,.963,back-.006),(w-.072,1.026,back+.063),"metal",.69)


def pier(p):
    w,h,d=p.dimensions
    size=STYLE["projection"]
    run=p.id.startswith("foundation-pier")
    corner=p.id.startswith("foundation-corner")
    foot=.09*size
    lip=.085*size
    if corner:
        section=[(-foot,-foot),(.5,-foot),(.5,.46),(.46,.46),(.46,.5),(-foot,.5)]
        extrusion("continuous rounded return",section,-min(h,.47),-.10,"y","foundation")
        poly=[(-lip-.03,-lip-.03),(.5,-lip-.03),(.5,.46),(.46,.46),(.46,.5),(-lip-.03,.5)]
        extrusion("plinth return",poly,-.15,-.035,"y","trim")
    elif run:
        r=.25+.024*size
        solid(p,(-r,-.37,-r),(r,-.072,r),"foundation",1.5)
        solid(p,(-r-.018,-.115,-r-.018),(r+.018,-.012,r+.018),"trim",1.12)
    else:
        full_length(p,w,-min(h,.50),-.12,-foot,.03,"foundation")
        full_length(p,w,-.21,-.064,-lip-.029,.022,"foundation")
        full_length(p,w,-.103,-.022,-lip-.048,.033,"trim")


def column(p):
    clean()
    _,h,_=p.dimensions
    r=.101*STYLE["post"]
    seat=r+.044*STYLE["projection"]
    solid(p,(-r,.11,-r),(r,h,r),"trim",1.28)
    solid(p,(-seat,0,-seat),(seat,.151,seat),"foundation",1.45)
    cap=r+.044*STYLE["projection"]
    solid(p,(-cap,h-.230,-cap),(cap,h-.068,cap),"trim",1.16)
    solid(p,(-cap-.020,h-.086,-cap-.020),(cap+.020,h,cap+.020),"trim",.90)
    if h>2:
        arm=.20*STYLE["projection"]
        polygon=[(h-.14,-r*.55),(h-.12,-arm),(h-.21,-arm-.025),
                 (h-.24,-arm*.86),(h-.54,-r*.67)]
        extrusion("carved brace",polygon,-r*.66,r*.66,"x","trim")


def railing(p):
    clean()
    l=p.dimensions[0]
    k=STYLE["rail"]
    solid(p,(0,.926-.059*k,-.057*k),(l,.926+.038*k,.057*k),"trim",1.02)
    solid(p,(0,.221-.039*k,-.041*k),(l,.221+.019*k,.041*k),"trim",.90)
    for i in range(1,round(l*5.5)):
        x=l*i/round(l*5.5)
        solid(p,(x-.023*k,.24,-.027*k),(x+.023*k,.90,.027*k),"trim",.63)


def trim(p):
    ident=p.id
    push=STYLE["projection"]
    factor=STYLE["roof"]
    if ident.startswith("gable-rake-"):
        clean()
        run=int(ident[-1])
        rise={4:2.22,5:3.18}[run]
        eave=.41*push
        low=-rise*eave/run
        thick=.17*factor
        shape=[(low-.048,-eave-.025),(rise-.048,run),(low-.048,run*2+eave+.025),
            (low+thick*.95,run*2+eave+.021),(rise+thick*.95,run),(low+thick*.95,-eave-.021)]
        extrusion("wide rake board",shape,-.061*push,.044,"x","trim")
        if STYLE["id"]=="cartoon":
            for edge,direction in ((-eave,1),(run*2+eave,-1)):
                outline=[(low-.105,edge-.16*direction),(low-.160,edge+.04*direction),
                         (low-.108,edge+.28*direction),(low+.245,edge+.46*direction),
                         (low+.302,edge-.11*direction)]
                extrusion("rounded rake foot",outline,-.061*push-.035,.039,"x","trim")
        return True
    if ident.startswith("fascia-"):
        clean()
        w=p.dimensions[0]
        roof_top=.20*factor
        full_length(p,w,.028,roof_top+.084,-.085*push,.087,"trim")
        full_length(p,w,roof_top+.048,roof_top+.118,-.106*push,.113,"metal")
        full_length(p,w,.034,.084,-.100*push,.041,"metal")
        return True
    if ident.startswith("ridge-cap-"):
        clean()
        half=.14*push
        high=.16*factor
        extrusion("detached ridge cap",[(0,-half),(high-.07,0),(0,half),(.05,half),(high,0),(.05,-half)],
            0,p.dimensions[0],"x","metal")
        return True
    if ident=="cornice-2":
        clean()
        full_length(p,2,0,.108,-.13*push,.018,"trim")
        full_length(p,2,.106,.236,-.177*push,.025,"trim")
        return True
    if ident=="gable-loft-window":
        solid(p,(-.07,-.074,-.175*push),(.97,.032,-.064),"windowFrame")
        solid(p,(-.062,.852,-.156*push),(.962,.947,-.045),"windowFrame")
        return True
    return False


def corner_boards(p):
    width=.109*STYLE["frame"]
    nose=.049*STYLE["projection"]
    solid(p,(-nose,.037,-nose),(width,2.724,.018),"trim",.84)
    solid(p,(-nose,.037,.018),(.017,2.724,width),"trim",.84)


def styled_finish(p):
    if p.type=="ROOF": cover(p)
    elif p.type=="FRAME":
        if not casing(p): clean();return
    elif p.type=="LEAF": door(p)
    elif p.type=="GABLE":
        if not gable_detail(p): clean();return
    elif p.type=="FOUNDATION": pier(p)
    elif p.type=="COLUMN": column(p)
    elif p.type=="RAIL": railing(p)
    elif p.id=="corner-ext": corner_boards(p)
    elif p.type=="TRIM":
        if not trim(p): clean();return
    else: clean();return
    FINISH(p)


def material_init():
    b.MATERIALS.clear()
    bpy.context.scene.unit_settings.system="METRIC"
    for slot,hex_color in b.SLOTS.items():
        rgb=[int(hex_color[i:i+2],16)/255 for i in (0,2,4)]
        material=bpy.data.materials.new(slot)
        material.diffuse_color=(*rgb,.4 if slot=="glass" else 1)
        material.use_nodes=True
        shader=material.node_tree.nodes.get("Principled BSDF")
        shader.inputs["Base Color"].default_value=(*rgb,1)
        shader.inputs["Roughness"].default_value=.22 if slot=="glass" else .70
        shader.inputs["Alpha"].default_value=.4 if slot=="glass" else 1
        b.MATERIALS[slot]=material


def export(style):
    global STYLE
    STYLE=style
    bpy.ops.wm.read_factory_settings(use_empty=True)
    b.OUTPUT=ART/style["id"]
    (b.OUTPUT/"modules").mkdir(parents=True,exist_ok=True)
    b.PARTS.clear()
    material_init()
    b.walls();b.floors();b.roofs();b.additions()
    variants=[]
    for p in b.PARTS:
        baseline=BASE[p["id"]]
        for field in ("version","dimensions","pivot","sockets","collision","movement","orientations"):
            if p[field]!=baseline[field]:
                raise ValueError(f"{style['id']} changes the {field} of {p['id']}")
        variants.append({key:p[key] for key in ("id","min","max","triangles","slots")}|{
            "model":"art/"+style["id"]+"/"+p["model"]})
    (b.OUTPUT/"variants.json").write_text(json.dumps({"schema":1,"id":style["id"],"variants":variants},separators=(",",":"))+"\n")
    print(f"BUILDING ART {style['id']}: {len(variants)} modules",flush=True)


if __name__=="__main__":
    b.Part.finish=styled_finish
    requested=sys.argv[sys.argv.index("--")+1:] if "--" in sys.argv else []
    for style in CONFIG["styles"]:
        if not requested or style["id"] in requested: export(style)
