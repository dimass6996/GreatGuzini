package village.building.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static village.building.core.BuildingStandard.mm;
import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;
import static village.building.core.PlayCatalog.*;

final class PlaySnaps {
    record Ray(V from,V at) {
        V point(double t) {return new V(from.x()+t*at.x(),from.y()+t*at.y(),from.z()+t*at.z());}
    }
    record Hit(String id,V at,double distance) {}
    record Snap(Grid anchor,int level,Dir dir,Edge edge,String host,V at,int offsetMm) {
        Snap(Grid anchor,int level,Dir dir,Edge edge,String host,V at) {this(anchor,level,dir,edge,host,at,0);}
        String key() {
            return anchor+":"+level+":"+(edge==null?dir:edge)+":"+offsetMm+":"
                +(host.startsWith("opening:") || host.startsWith("gable:")?host:edge!=null && host.endsWith("-wall")?host+":"+dir:"");
        }
    }

    private final BuildingStandard s;
    private final int h;
    private final boolean freeBuilding;
    private String held;
    private Blueprint seatPlan;
    private List<RoofProfiles.Seat> gableSeats=List.of();
    private World indexedWorld;
    private final Map<Integer,Set<Grid>> floorCells=new HashMap<>();

    PlaySnaps(BuildingStandard s) {this(s,false);}
    PlaySnaps(BuildingStandard s,boolean freeBuilding) {this.s=s;h=half(s);this.freeBuilding=freeBuilding;}
    void clear() {held=null;}

    List<Snap> find(Blueprint p,World world,Part part,Ray ray,Dir rotation) {
        Hit surface=aim(world,ray,part.socket==Socket.OPENING);
        if(surface==null && part.socket!=Socket.WALL_TOP && part.socket!=Socket.GABLE && part!=Part.MINI_STAIR) return List.of();
        Hit hit=surface==null?new Hit("",ray.point(4),4):surface;
        V focus=hit.at;
        Grid seed=new Grid(aligned(s.cell(focus.x())),aligned(s.cell(focus.z())));
        var choices=new LinkedHashMap<String,Snap>();
        boolean joinFloors=freeBuilding && part.group==Group.FLOORS;
        if(part.group==Group.FOUNDATIONS) {
            for(int i=-2;i<=1;i++) for(int j=-2;j<=1;j++)
                square(choices,part,seed.add(i*h,j*h),0,rotation,"",s.y(p.elevationMm(),0),0);
        } else if(part.socket==Socket.OPENING) {
            for(Portal portal:world.portals()) {
                Portal mount=portal;
                if(portal.opening().kind()!=part.aperture()) {
                    WindowRun run=world.windowRun(portal.opening().id());
                    if(run==null || !portal.opening().id().equals(hit.id())) continue;
                    mount=run.sections().stream().filter(q->q.opening().kind()==part.aperture()).findFirst().orElse(null);
                    if(mount==null) continue;
                }
                V q=portal.point((portal.start()+portal.end())/2,(portal.bottom()+portal.top())/2,0);
                var snap=new Snap(mount.wall().edge().a(),mount.wall().level(),rotation,mount.wall().edge(),
                    "opening:"+mount.opening().id(),q);
                if(mount!=portal) choices.put(snap.key(),snap);
                else add(choices,snap);
            }
        } else if(part.socket==Socket.GABLE) {
            if(seatPlan!=p) {gableSeats=RoofProfiles.panelSeats(s,p);seatPlan=p;}
            for(RoofProfiles.Seat seat:gableSeats) {
                Wall wall=seat.wall();
                Edge edge=seat.edge();
                double y=s.y(p.elevationMm(),wall.level())+s.clear()+mm(seat.highMm())*.45;
                add(choices,new Snap(edge.a(),wall.level(),rotation,edge,seat.key(),edgePoint(edge,y)));
            }
        } else {
            for(Deck deck:p.all(Deck.class)) {
                Area a=deck.area();
                int n=deck.level();
                double y=s.y(p.elevationMm(),n)+mm(deck.offsetMm());
                V atDeck=joinFloors || part==Part.MINI_STAIR?aimAtHeight(y,focus,ray):focus;
                Grid nearby=new Grid(s.cell(atDeck.x()),s.cell(atDeck.z()));
                if(atDeck.y()<y-3.1 || atDeck.y()>y+5.9 || !near(a,nearby,5*h)) continue;
                Area patch=part.area(s,new Grid(0,0),rotation);
                if(joinFloors) for(Dir side:Dir.values()) {
                    for(Grid g:adjacentAnchors(a,patch,side))
                        square(choices,part,g,n,rotation,deck.id(),y,deck.offsetMm());
                }
                if(part==Part.MINI_STAIR) {
                    if(freeBuilding) for(Grid g:adjacentAnchors(a,patch,rotation))
                        square(choices,part,g,n,rotation,deck.id(),y+mm(HALF_MM)/2,deck.offsetMm());
                    int base=n*s.storeyMm()+deck.offsetMm()-HALF_MM;
                    if(base>=0) {
                        int floor=Math.ceilDiv(base,s.storeyMm());
                        for(Grid g:adjacentAnchors(a,patch,opposite(rotation)))
                            square(choices,part,g,floor,rotation,deck.id(),y-mm(HALF_MM)/2,base-floor*s.storeyMm());
                    }
                }
                for(int x=a.x();x<=a.east();x+=h) for(int z=a.z();z<=a.south();z+=h) {
                    var g=new Grid(x,z);
                    if(part.group==Group.ROOFS || part.group==Group.FLOORS || part.group==Group.STAIRS) {
                        if(x==a.east() || z==a.south()) continue;
                        if(part.group==Group.FLOORS) {
                            square(choices,part,g,n+1,rotation,deck.id(),joinFloors?y+s.storey():s.y(p.elevationMm(),n+1),
                                joinFloors?deck.offsetMm():0);
                            if(!joinFloors && n>0) for(Dir d:Dir.values()) {
                                Grid next=g.add(d.x*h,d.z*h);
                                Area target=part.area(s,next,rotation);
                                add(choices,new Snap(next,n,rotation,null,deck.id(),
                                    new V((s.m(target.x())+s.m(target.east()))/2,y,(s.m(target.z())+s.m(target.south()))/2),deck.offsetMm()));
                            }
                        } else if(part==Part.MINI_STAIR) {
                            square(choices,part,g,n,rotation,deck.id(),y+mm(HALF_MM)/2,deck.offsetMm());
                        } else {
                            square(choices,part,g,n,rotation,deck.id(),part.group==Group.ROOFS?y+s.clear():y+.2,0);
                            if(part.group==Group.ROOFS) for(Dir d:Dir.values())
                                square(choices,part,g.add(d.x*h,d.z*h),n,rotation,deck.id(),y+s.clear(),0);
                        }
                    } else if(part.socket==Socket.DECK_NODE) {
                        add(choices,new Snap(g,n,rotation,null,deck.id(),new V(s.m(x),y+.22,s.m(z))));
                    } else {
                        int span=part.halves*h;
                        if(x<a.east() && (z==a.z() || z==a.south() || part.group==Group.WALLS))
                            addEdge(choices,part,n,y,new Edge(g,g.add(span,0)),z==a.south()?Dir.NORTH:Dir.SOUTH,deck.id());
                        if(z<a.south() && (x==a.x() || x==a.east() || part.group==Group.WALLS))
                            addEdge(choices,part,n,y,new Edge(g,g.add(0,span)),x==a.east()?Dir.WEST:Dir.EAST,deck.id());
                    }
                }
            }
        }
        if(part.group==Group.FLOORS) for(Wall wall:p.all(Wall.class)) {
            Edge edge=wall.edge();
            double top=wall.top(s);
            int offset=top<s.clear()-.01?(int)Math.round((top-s.storey())*1000):0;
            double height=s.y(p.elevationMm(),wall.level()+1)+mm(offset);
            Area size=part.area(s,new Grid(0,0),rotation);
            int along=edge.alongX()?size.w():size.d();
            for(int i=-along+h;i<edge.length();i+=h) {
                Grid anchor=edge.at(i);
                for(int side=0;side<2;side++) {
                    Grid g=edge.alongX()?anchor.add(0,side==0?-size.d():0):anchor.add(side==0?-size.w():0,0);
                    Area target=part.area(s,g,rotation);
                    V center=new V((s.m(target.x())+s.m(target.east()))/2,height,(s.m(target.z())+s.m(target.south()))/2);
                    add(choices,new Snap(g,wall.level()+1,rotation,null,wall.id(),center,offset));
                }
            }
        }
        if(part==Part.RAMP || part==Part.STEPS) for(Wall wall:p.all(Wall.class)) {
            Edge edge=wall.edge();
            int span=module(s);
            for(int i=0;i+span<=edge.length();i+=h) {
                Edge seat=new Edge(edge.at(i),edge.at(i+span));
                double height=s.y(p.elevationMm(),wall.level())+wall.top(s);
                for(Dir d:edge.alongX()?new Dir[]{Dir.NORTH,Dir.SOUTH}:new Dir[]{Dir.EAST,Dir.WEST})
                    add(choices,new Snap(seat.a(),wall.level(),d,seat,wall.id(),edgePoint(seat,height)));
            }
        }
        if(part.group==Group.ROOFS && part.socket==Socket.WALL_TOP)
            roofNeighbors(p,part,rotation,seed,choices);
        var sorted=new ArrayList<Snap>();
        Map<Snap,FloorFit> fits=new HashMap<>();
        if(joinFloors) indexFloorCells(world);
        for(Snap option:choices.values()) {
            double near=distance(option.at,part==Part.MINI_STAIR?aimAtHeight(option.at.y(),focus,ray):focus);
            if(option.edge!=null && part.socket!=Socket.OPENING && part.socket!=Socket.GABLE) near=edgeDistance(option,focus);
            boolean directDeck=part.group==Group.ROOFS && option.host.equals(hit.id)
                && Math.hypot(option.at.x()-focus.x(),option.at.z()-focus.z())<=1.65;
            double tolerance=surface==null?1.55:2.65;
            if(option.level>s.maxLevel() || distance(option.at,ray.from)>REACH) continue;
            if(joinFloors) {
                var area=part.area(s,option.anchor(),rotation);
                V target=aimAtHeight(option.at.y(),focus,ray);
                double gap=Math.hypot(target.x()-Math.clamp(target.x(),s.m(area.x()),s.m(area.east())),
                    target.z()-Math.clamp(target.z(),s.m(area.z()),s.m(area.south())));
                if(near>tolerance && gap>.75) continue;
                fits.put(option,floorFit(option,area,gap,target,hit));
                sorted.add(option);
            } else if(near<=tolerance || directDeck) sorted.add(option);
        }
        Comparator<Snap> ranking=joinFloors?Comparator.comparingInt((Snap q)->fits.get(q).overlap())
            .thenComparingDouble(q->fits.get(q).score()):Comparator.comparingDouble(q->rank(q,focus,hit,part,ray));
        sorted.sort(ranking);
        if(!sorted.isEmpty() && held!=null) {
            var first=sorted.getFirst();
            for(Snap q:List.copyOf(sorted)) if(q.key().equals(held)) {
                boolean close=joinFloors?fits.get(q).overlap()==fits.get(first).overlap()
                    && fits.get(q).score()<=fits.get(first).score()+.12
                    :rank(q,focus,hit,part,ray)<=rank(first,focus,hit,part,ray)+.26;
                if(close) {sorted.remove(q);sorted.addFirst(q);}
                break;
            }
        }
        return sorted;
    }

    private void roofNeighbors(Blueprint plan,Part part,Dir rotation,Grid focus,Map<String,Snap> out) {
        Area patch=part.area(s,new Grid(0,0),rotation);
        for(Roof roof:plan.all(Roof.class)) {
            Area existing=roof.area();
            if(!near(existing,focus,5*h)) continue;
            for(Dir side:Dir.values()) {
                for(Grid g:adjacentAnchors(existing,patch,side)) {
                    double wall=s.y(plan.elevationMm(),roof.level())+s.clear();
                    square(out,part,g,roof.level(),rotation,roof.id(),wall,0);
                }
            }
        }
    }

    private List<Grid> adjacentAnchors(Area existing,Area patch,Dir side) {
        var result=new ArrayList<Grid>();
        boolean alongX=side.z!=0;
        int low=alongX?existing.x():existing.z(),high=alongX?existing.east():existing.south();
        int span=alongX?patch.w():patch.d();
        for(int at=aligned(low-span)+h;at<high;at+=h) {
            Grid g=switch(side) {
                case NORTH->new Grid(at,existing.z()-patch.d());
                case SOUTH->new Grid(at,existing.south());
                case EAST->new Grid(existing.east(),at);
                case WEST->new Grid(existing.x()-patch.w(),at);
            };
            if(onGrid(s,g)) result.add(g);
        }
        return result;
    }

    private void indexFloorCells(World world) {
        if(indexedWorld==world) return;
        floorCells.clear();
        for(Body body:world.bodies()) if(body.function()==Function.SLAB) {
            Box b=body.box();
            int height=(int)Math.round(b.y1()*1000);
            Area area=new Area(s.tick(b.x0()),s.tick(b.z0()),s.tick(b.x1()-b.x0()),s.tick(b.z1()-b.z0()));
            floorCells.computeIfAbsent(height,k->new HashSet<>()).addAll(area.cells());
        }
        indexedWorld=world;
    }

    private record FloorFit(int overlap,double score) {}

    private FloorFit floorFit(Snap snap,Area area,double gap,V aim,Hit hit) {
        var cells=floorCells.getOrDefault((int)Math.round(snap.at.y()*1000),Set.of());
        int overlap=0,joined=0,fullEdges=0;
        for(Grid cell:area.cells()) if(cells.contains(cell)) overlap++;
        for(Dir side:Dir.values()) {
            Edge edge=boundary(area,side);
            int contact=0;
            for(int i=0;i<edge.length();i++)
                if(cells.contains(edge.at(i).add(Math.min(0,side.x),Math.min(0,side.z)))) contact++;
            joined+=contact;
            if(contact==edge.length()) fullEdges++;
        }
        double heightError=Math.abs(snap.at.y()-hit.at.y());
        double centerError=Math.hypot(snap.at.x()-aim.x(),snap.at.z()-aim.z());
        // Prefer a tight seam when several nearby empty positions are under the crosshair.
        double score=gap+centerError*.30+heightError*.45-s.m(joined)*.17-fullEdges*.11;
        return new FloorFit(overlap,score);
    }

    private int aligned(int t) {return Math.floorDiv(t,h)*h;}

    private static boolean near(Area a,Grid g,int reach) {
        return g.x()>=a.x()-reach && g.x()<=a.east()+reach && g.z()>=a.z()-reach && g.z()<=a.south()+reach;
    }

    private void addEdge(Map<String,Snap> out,Part part,int floor,double y,Edge e,Dir inside,String owner) {
        double base=part.group==Group.WALLS?(part.lowWall()?.48:.8):.1;
        add(out,new Snap(e.a(),floor,inside,e,owner,edgePoint(e,y+base)));
        if(part.lowWall())
            add(out,new Snap(e.a(),floor,inside,e,owner,edgePoint(e,y+1.5+base),HALF_MM));
    }

    private void square(Map<String,Snap> out,Part part,Grid g,int level,Dir facing,String host,double y,int offset) {
        Area a=part.area(s,g,facing);
        V q=new V((s.m(a.x())+s.m(a.east()))/2,y,(s.m(a.z())+s.m(a.south()))/2);
        add(out,new Snap(g,level,facing,null,host,q,offset));
    }

    Snap choose(List<Snap> choices,int offset) {
        if(choices.isEmpty()) {held=null;return null;}
        Snap first=choices.getFirst();
        held=first.key();
        return choices.get(Math.floorMod(offset,choices.size()));
    }

    private double rank(Snap a,V focus,Hit hit,Part part,Ray ray) {
        V target=part.group==Group.FLOORS || part==Part.MINI_STAIR?aimAtHeight(a.at.y(),focus,ray):focus;
        double d=part.socket==Socket.OPENING || part.socket==Socket.GABLE || a.edge==null?distance(a.at,target):edgeDistance(a,target);
        if(!hit.id.isBlank() && a.host.endsWith(hit.id)) d-=.20;
        return d;
    }

    private static V aimAtHeight(double y,V fallback,Ray ray) {
        if(Math.abs(ray.at.y())>.001) {
            double t=(y-ray.from.y())/ray.at.y();
            if(t>=0 && t<=REACH) return ray.point(t);
        }
        return fallback;
    }

    private static void add(Map<String,Snap> slots,Snap option) {slots.putIfAbsent(option.key(),option);}
    private V edgePoint(Edge edge,double y) {
        return new V((s.m(edge.a().x())+s.m(edge.b().x()))*.5,y,(s.m(edge.a().z())+s.m(edge.b().z()))*.5);
    }
    private double edgeDistance(Snap snap,V focus) {
        Edge edge=snap.edge;
        double x=Math.clamp(focus.x(),s.m(edge.a().x()),s.m(edge.b().x()));
        double z=Math.clamp(focus.z(),s.m(edge.a().z()),s.m(edge.b().z()));
        // Wall targets at the top and the base share the same socket.
        return Math.hypot(Math.hypot(focus.x()-x,focus.z()-z),.52*(focus.y()-snap.at.y()));
    }

    static Edge boundary(Area a,Dir side) {
        return switch(side) {
            case NORTH->new Edge(new Grid(a.x(),a.z()),new Grid(a.east(),a.z()));
            case SOUTH->new Edge(new Grid(a.x(),a.south()),new Grid(a.east(),a.south()));
            case WEST->new Edge(new Grid(a.x(),a.z()),new Grid(a.x(),a.south()));
            case EAST->new Edge(new Grid(a.east(),a.z()),new Grid(a.east(),a.south()));
        };
    }

    Hit aim(World world,Ray ray,boolean targetPortal) {
        double t=REACH;
        String id="";
        for(Body b:world.bodies()) {
            double at=distance(ray,b.box());
            if(at<t) {t=at;id=b.id();}
        }
        for(Plane sheet:world.planes()) {
            double min=distance(ray,new Box(sheet.x0(),sheet.base(),sheet.z0(),sheet.x1(),
                sheet.base()+sheet.rise()+sheet.thickness(),sheet.z1()));
            if(min>=t) continue;
            for(double d=min;d<t;d+=.04) {
                V q=ray.point(d);
                if(sheet.covers(q.x(),q.z())) {
                    double low=sheet.bottom(q.x(),q.z());
                    if(q.y()>=low-.025 && q.y()<=low+sheet.thickness()+.025) {t=d;id=sheet.id();break;}
                }
            }
        }
        for(Closure panel:world.closures()) {
            double at=distance(ray,panel.bounds());
            for(double d=at;d<t;d+=.018) {
                if(panel.contains(ray.point(d))) {t=d;id=panel.id();break;}
            }
        }
        if(targetPortal) for(Portal p:world.portals()) {
            double at=distance(ray,p.hall(.014,p.half()+.04));
            if(at<t) {t=at;id=p.opening().id();}
        }
        for(double at=.04;at<t;at+=.05) {
            V q=ray.point(at);
            if(q.y()<=world.ground().height(q.x(),q.z())) {t=at;id="";break;}
        }
        return t>=REACH?null:new Hit(id,ray.point(t),t);
    }

    private static double distance(Ray ray,Box box) {
        double[] a={ray.from.x(),ray.from.y(),ray.from.z()}, v={ray.at.x(),ray.at.y(),ray.at.z()};
        double[] lower={box.x0(),box.y0(),box.z0()}, upper={box.x1(),box.y1(),box.z1()};
        double first=0,last=REACH;
        for(int i=0;i<3;i++) {
            if(Math.abs(v[i])<1e-8) {
                if(a[i]<lower[i] || a[i]>upper[i]) return REACH;
                continue;
            }
            double x=(lower[i]-a[i])/v[i], z=(upper[i]-a[i])/v[i];
            first=Math.max(first,Math.min(x,z));last=Math.min(last,Math.max(x,z));
            if(first>last) return REACH;
        }
        return first;
    }

    static double distance(V a,V b) {
        return Math.sqrt(Math.pow(a.x()-b.x(),2)+Math.pow(a.y()-b.y(),2)+Math.pow(a.z()-b.z(),2));
    }
    static Dir opposite(Dir d) {return d.right().right();}
}
