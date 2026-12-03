"""Author the three fixed review plans from the public Building Kit catalog."""
import json
from pathlib import Path

OUT = Path(__file__).resolve().parents[2] / "core/src/main/resources/building"
CAT = {p["id"]:p for p in json.loads((OUT/"kit.json").read_text())["parts"]}


def tag(n):
    return "half" if n==.5 else str(int(n))


def lengths(total, maximum=4, minimum=.5):
    while total > 0:
        n = next(value for value in (4,3,2,1,.5) if value <= maximum and value <= total and value >= minimum)
        yield n
        total -= n


def rotate(x,z,turn):
    return ((x,z),(-z,x),(-x,-z),(z,-x))[turn]


def style(pattern, color):
    return dict(pattern=pattern,color=color)


def appearance(exterior,wall,roof,roof_color,trim,window,door,foundation="82786c"):
    slots = dict(wallExterior=style(exterior,wall), wallInterior=style("MATTE","e9d9b8"),
        foundation=style("STONE",foundation), roof=style(roof,roof_color),
        windowFrame=style("MATTE",window), glass=style("MATTE","83b2be"),
        door=style("BOARDS",door), trim=style("MATTE",trim), metal=style("MATTE","495252"),
        floor=style("BOARDS","a67750"), ceiling=style("MATTE","eee6cf"))
    return dict(slots=slots,finishes={
        "study":{"slots":{"wallInterior":style("MATTE","a0a98b"),"floor":style("BOARDS","845f46")}},
        "living":{"slots":{"wallInterior":style("MATTE","dbbe94"),"floor":style("BOARDS","a6866c")}},
        "garage":{"slots":{"floor":style("PAVING","a8a398"),"door":style("STANDING_SEAM","625c53")}},
        "porch":{"slots":{"floor":style("BOARDS","ad7d51"),"roof":style("STANDING_SEAM",roof_color)}},
        "entry":{"slots":{"floor":style("PAVING","aa9a7f")}},
    },graphics=[])


class Plan:
    def __init__(self,id_,name,finish):
        self.parts=[]
        self.data=dict(schema=1,id=id_,name=name,parts=self.parts,decks=[],fixtures=[],appearance=finish)

    def put(self,part,x,y,z,turn=0,finish="",id_=None,open_=0):
        model=CAT[part]
        self.parts.append(dict(id=id_ or f"p{len(self.parts):03}",part=part,version=model["version"],
            x=round(x,4),y=round(y,4),z=round(z,4),turn=turn,finish=finish,open=open_))
        return self.parts[-1]

    def wall(self,part,x,y,z,q,finish="",id_=None,open_=0):
        item=self.put(part,x,y,z,q,finish,id_)
        definition=CAT[part]
        for s in definition["sockets"]:
            if not s["kind"].startswith("opening-"):
                continue
            family=definition["placement"]
            highlight=definition["opening"]
            frame=f"frame-{family}-{highlight}"
            ox,oy,oz=s["point"]
            dx,dz=rotate(ox,oz,q)
            self.put(frame,x+dx,y+oy,z+dz,q,finish,item["id"]+"-frame")
            for mount in CAT[frame]["sockets"]:
                if mount["kind"].startswith("leaf-"):
                    lx,ly,lz=mount["point"]
                    offx,offz=rotate(ox+lx,oz+lz,q)
                    self.put(mount["kind"],x+offx,y+oy+ly,z+offz,q,finish,item["id"]+"-leaf",open_)
        return item

    def outline(self,w,d,y,facades):
        for q,(x,z) in enumerate(((0,0),(w,0),(w,d),(0,d))):
            self.put("corner-ext",x,y,z,q)
            t=.5
            for desc in facades[q]:
                if isinstance(desc,tuple):
                    section,id_,finish,open_=desc
                else:
                    section,id_,finish,open_=desc,None,"",0
                offset_x,offset_z=rotate(t,0,q)
                part=f"wall-ext-{tag(section) if isinstance(section,(int,float)) else section}"
                self.wall(part,x+offset_x,y,z+offset_z,q,finish,id_,open_)
                t+=CAT[part]["dimensions"][0]
            assert t==([w,d,w,d][q]-.5),(self.data["id"],q,y,t)

    def foundation(self,w,d):
        for q,(x,z) in enumerate(((0,0),(w,0),(w,d),(0,d))):
            self.put("foundation-corner-1",x,0,z,q)
            t=.5
            remaining=[w,d,w,d][q]-1
            for length in (4,2,1,.5):
                while remaining>=length:
                    dx,dz=rotate(t,0,q)
                    self.put(f"foundation-{tag(length)}-1",x+dx,0,z+dz,q)
                    t+=length
                    remaining-=length
            assert remaining==0

    def tiles(self,x0,z0,w,d,y,finish="",roof=False):
        x=x0
        for a in lengths(w):
            z=z0
            for b in lengths(d,minimum=1 if roof else .5):
                id_=f"roof-flat-{tag(a)}-{tag(b)}" if roof else f"slab-{tag(a)}-{tag(b)}"
                self.put(id_,x,y,z,finish=finish)
                z+=b
            x+=a

    def dress(self, *furniture):
        for prop,x,y,z,yaw in furniture:
            self.data["fixtures"].append(dict(id=f"f{len(self.data['fixtures']):02}",prop=prop,x=x,y=y,z=z,yaw=yaw))

    def deck(self,x,z,w,d,y,holes=()):
        self.data["decks"].append(dict(x=x,z=z,width=w,depth=d,y=y,
            holes=[dict(x=h[0],z=h[1],width=h[2],depth=h[3]) for h in holes]))

    def upper(self,w,d,opening,finish=""):
        self.deck(0,0,w,d,3,[opening])
        x,z,width,depth=opening
        for a,b,w2,d2 in ((0,0,x,d),(x+width,0,w-x-width,d),(x,0,width,z),(x,z+depth,width,d-z-depth)):
            self.tiles(a,b,w2,d2,3,finish)

    def gable(self,w,d):
        run=int(d/2)
        x=-.5
        for a in lengths(w+1):
            self.put(f"roof-gable-{tag(a)}-{run}",x,6,0)
            x+=a
        self.put(f"gable-end-{run}",w,6,0,1)
        self.put(f"gable-end-{run}",0,6,d,3)
        self.put(f"gable-rake-{run}",-.5,6,0)
        self.put(f"gable-rake-{run}",w+.5,6,d,2)
        self.put("gable-loft-window",w,6.34,(d-.9)/2,1)
        self.put("gable-loft-window",0,6.34,(d+.9)/2,3)

    def flat(self,w,d,y):
        self.tiles(0,0,w,d,y,roof=True)
        for q,(x,z,l) in enumerate(((0,0,w),(w,0,d),(w,d,w),(0,d,d))):
            t=0
            for a in lengths(l):
                dx,dz=rotate(t,0,q)
                self.put(f"fascia-{tag(a)}",x+dx,y,z+dz,q)
                t+=a

    def shed_porch(self):
        for x in (.5,3.5,9.5,12.5):
            self.put("column-porch",x,0,-3.85)
        for x,q,l in ((.5,0,3),(9.5,0,3)):
            self.put(f"rail-{l}",x,0,-3.85,q)
        self.tiles(0,-4,13,4,0,"porch")
        self.put("porch-steps",5.5,0,-4.93)
        x=-.5
        for a in lengths(14):
            self.put(f"roof-shed-{tag(a)}-5",x,3.02,-4.5,finish="porch")
            x+=a
        for x in (.5,3.5,9.5,12.5):
            self.put("foundation-pier-1",x,0,-3.85,finish="porch")

    def commit(self):
        path=OUT/"plans"/(self.data["id"]+".json")
        path.parent.mkdir(exist_ok=True)
        path.write_text(json.dumps(self.data,ensure_ascii=False,separators=(",",":"))+"\n")


def house_a():
    p=Plan("estate","A · Timber estate",appearance("SIDING","b5895a","STANDING_SEAM","6c5a51",
        "f0d7ac","e7d6b3","697b70","9b8974"))
    sides=[2,"window",1,"window",2]
    p.foundation(13,10)
    p.tiles(0,0,5.5,10,0,"living")
    p.tiles(5.5,0,7.5,10,0)
    p.deck(0,0,13,10,0)
    p.deck(0,-4,13,4,0)
    p.outline(13,10,0,[[2,"window",1,("door","estate-entry","",1),1,"window",2],sides,
        [2,"window",2,"wide",3],sides])
    p.outline(13,10,3,[[1,"window",2,"window",2,"window",1],sides,[2,"window",4,"window",2],sides])
    p.upper(13,10,(8.5,3,1.5,4),"study")
    p.tiles(0,0,13,10,6)
    p.deck(0,0,13,10,6)
    p.put("stairs-straight",8.5,0,3)
    p.put("partition-reveal-20",5.5,0,.3,1,"study")
    p.put("partition-reveal-20",5.5,0,9.5,1,"study")
    p.put("ceiling-lamp",9.1,2.75,5.1)
    p.put("ceiling-lamp",3.9,2.75,4.0)
    p.put("ceiling-lamp",7.3,5.75,5.0)
    p.wall("wall-int-2",5.5,0,.5,1,"study")
    p.wall("wall-int-door",5.5,0,2.5,1,"study","estate-study",1)
    p.wall("wall-int-3",5.5,0,4.5,1,"study")
    p.wall("wall-int-2",5.5,0,7.5,1,"study")
    for item in p.parts:
        if item["part"] in {"wall-int-2","wall-int-3","wall-int-door","frame-int-door"} and item["turn"] == 1:
            item["reverseFinish"]="living"
    p.put("rail-3",8.5,3,3,1)
    p.put("rail-1",8.5,3,6,1)
    p.gable(13,10)
    p.shed_porch()
    p.dress(("dining-table",9.2,0,7.55,5),("chair",8.85,0,6.64,180),("chair",9.76,0,6.67,180),
        ("chair",10.24,0,8.13,270),("armchair",11.34,0,7.8,28),
        *(( "kitchen-counter",11.98,0,8.61-.95*i,270) for i in range(3)),
        ("floor-lamp",11.57,0,8.77,0),("armchair",7.3,3,5.9,95),("floor-lamp",7.15,3,5,0),
        ("rug",7.3,2.955,7.12,90),("cabinet",3.72,3,9.02,180),("potted-plant",6.26,3,8.53,15),
        ("rug",8.44,-.045,7.31,84),("cabinet",10.26,0,.9,0),("table-lamp",10.68,.98,.95,0),
        ("potted-plant",11.83,0,9,95),("yard-bench",2.2,0,-2.95,8),
        ("rug",3.1,-.045,6.45,0),("armchair",2.45,0,7.3,17),("floor-lamp",1.33,0,7.1,0),
        ("cabinet",4.4,0,8.94,180),("potted-plant",4.29,0,6.59,15))
    p.commit()


def house_b():
    p=Plan("cottage","B · Brick cottage",appearance("BRICK","a55c4a","SHINGLE","4d555b",
        "ccbda3","ddd6c2","595b54","77716a"))
    side=[1,"wide","window",1]
    p.foundation(15,8)
    p.tiles(0,0,9,8,0)
    p.tiles(9,0,6,8,0,"garage")
    p.deck(0,0,15,8,0)
    p.outline(15,8,0,[[1,"wide",("door","cottage-entry","",1),2,("garage","cottage-garage","garage",0),2],side,
        [3,"window",4,"wide",2],side])
    p.outline(15,8,3,[[1,"window",2,"wide",2,"window",2],side,[2,"window",3,"wide","window",2],side])
    p.upper(15,8,(7.5,2,1.5,4))
    p.tiles(0,0,15,8,6)
    p.deck(0,0,15,8,6)
    p.put("stairs-straight",7.5,0,2)
    p.put("rail-3",7.5,3,2,1)
    p.put("rail-1",7.5,3,5,1)
    p.put("partition-reveal-20",9,0,.3,1)
    p.put("partition-reveal-20",9,0,7.5,1)
    p.put("ceiling-lamp",5.1,2.75,4.1)
    p.put("ceiling-lamp",12.3,2.75,4.8)
    p.wall("wall-int-3",9,0,.5,1)
    p.wall("wall-int-door",9,0,3.5,1,"","garage-interior",0)
    p.wall("wall-int-2",9,0,5.5,1)
    p.gable(15,8)
    p.put("porch-steps",4.5,0,-.93)
    p.put("garage-ramp-4",8.5,0,0)
    for x in (1,3,5):
        p.put("cornice-2",x,2.66,0)
    p.dress(*(("kitchen-counter",2.4+.95*i,0,7.12,180) for i in range(3)),
        ("dining-table",4.22,0,5.54,0),("chair",4.25,0,4.61,180),("armchair",6.1,0,4.85,30),
        ("floor-lamp",6.93,0,5.31,0),("scale-car",10.5,0,3.8,180),
        ("rug",4.48,-.045,5.35,90),("cabinet",3.04,0,.79,0),("potted-plant",.88,0,6.84,95),
        ("picture",.45,1.05,5.95,90))
    p.commit()


def house_c(w, id_, expanded):
    p=Plan(id_,"C · Black ribbon house",appearance("MATTE","262d31","STANDING_SEAM","555e61",
        "3a4143","adbab5","50483c","817d73"))
    p.foundation(w,10)
    p.tiles(0,0,w,10,0)
    p.deck(0,0,w,10,0)
    front=[("window" if expanded else 2,"ribbon-edit","",0),"panorama",
            ("door","ribbon-entry","",1),"wide",2]
    if expanded:
        front.extend([2])
    side=[1,"panorama","wide",1]
    back=[2,"panorama","panorama",3] + ([2] if expanded else [])
    p.outline(w,10,0,[front,side,back,side])
    p.outline(w,10,3,[[1,"panorama",1,"panorama",3]+([2] if expanded else []),side,back,side])
    p.upper(w,10,(8.5,3,1.5,4),"study")
    p.tiles(0,0,w,10,6)
    p.deck(0,0,w,10,6)
    p.flat(w,10,6)
    p.tiles(5.5,-1,4,1,2.67,roof=True)
    p.put("ceiling-lamp",10.9,2.75,6.35)
    p.put("ceiling-lamp",3.8,2.75,5.0)
    p.put("stairs-straight",8.5,0,3)
    p.put("rail-3",8.5,3,3,1)
    p.put("rail-1",8.5,3,6,1)
    p.wall("wall-int-door",6,0,3,1,"study","ribbon-study",1)
    p.wall("wall-int-3",6,0,5,1,"study")
    p.put("porch-steps",6.5,0,-.93)
    p.dress(*(("kitchen-counter",11.8+.95*i,0,9.23,180) for i in range(3)),
        ("dining-table",11,0,6.4,90),("chair",10.43,0,6.02,75),("chair",11.80,0,6.54,270),
        ("armchair",9.8,0,7.94,31),("floor-lamp",8.93,0,8.72,0),("rug",11.07,-.045,6.45,90),
        ("potted-plant",12.63,0,8.86,5),("cabinet",12.94,0,4.67,270))
    p.data["appearance"]["graphics"]=[
        dict(shape="BANDS",side=0,plane=0,u=w/2,v=3.64,width=w,height=2.62,
             rotation=-.105,repeat=3,color="ffffff",textureHash="")
    ]
    p.commit()


if __name__=="__main__":
    house_a()
    house_b()
    house_c(14,"ribbon",False)
    house_c(16,"ribbon-expanded",True)
