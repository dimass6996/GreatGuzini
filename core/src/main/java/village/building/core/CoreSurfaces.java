package village.building.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;

/** Boundary of the constructive solids. Internal faces and coincident coplanar faces are clipped before upload. */
public final class CoreSurfaces {
    public static final int CHUNK=6;
    public record Tile(int x,int y,int z) {}
    public record Face(String owner,Slot slot,V normal,List<V> vertices) {
        public Face { vertices=List.copyOf(vertices); }
    }

    private record Rect(double u,double v,double U,double W) {
        void subtract(Rect cut,List<Rect> output) {
            double a=Math.max(u,cut.u), b=Math.max(v,cut.v), A=Math.min(U,cut.U), B=Math.min(W,cut.W);
            if(A-a<=EPS || B-b<=EPS) { output.add(this);return; }
            add(output,u,v,a,W); add(output,A,v,U,W);add(output,a,v,A,b);add(output,a,B,A,W);
        }
        private static void add(List<Rect> to,double u,double v,double U,double V) {
            if(U-u>EPS && V-v>EPS) to.add(new Rect(u,v,U,V));
        }
    }

    private CoreSurfaces() {}

    public static Map<Tile,List<Face>> build(BuildingStandard s,Blueprint plan,World world) {
        var index=new LinkedHashMap<Tile,List<Integer>>();
        var bodies=world.bodies();
        for(int i=0;i<bodies.size();i++) for(Tile t:tiles(bodies.get(i).box(),EPS))
            index.computeIfAbsent(t,unused->new ArrayList<>()).add(i);
        var result=new LinkedHashMap<Tile,List<Face>>();
        var nativeOpenings=plan.all(Insert.class).stream().map(Insert::opening).collect(java.util.stream.Collectors.toSet());
        for(int i=0;i<bodies.size();i++) {
            Body body=bodies.get(i);
            if(body.function()==Function.GLASS && nativeOpenings.contains(body.id())) continue;
            for(int axis=0;axis<3;axis++) for(int sign:new int[]{-1,1}) {
                int u=(axis+1)%3,v=(axis+2)%3;
                Box box=body.box();
                double plane=side(box,axis,sign);
                var rect=new Rect(min(box,u),min(box,v),max(box,u),max(box,v));
                var candidates=new java.util.LinkedHashSet<Integer>();
                for(Tile tile:tiles(faceBox(axis,plane,rect),EPS)) candidates.addAll(index.getOrDefault(tile,List.of()));
                List<Rect> pieces=new ArrayList<>(List.of(rect));
                for(int j:candidates) {
                    if(j==i) continue;
                    Body other=bodies.get(j);
                    if(body.function()==Function.GLASS ^ other.function()==Function.GLASS) continue;
                    Box b=other.box();
                    boolean beyond=sign>0 ? max(b,axis)>plane+EPS && min(b,axis)<=plane+EPS
                        : min(b,axis)<plane-EPS && max(b,axis)>=plane-EPS;
                    boolean sameFace=j<i && Math.abs(side(b,axis,sign)-plane)<=EPS;
                    if(!beyond && !sameFace) continue;
                    List<Rect> rest=new ArrayList<>();
                    for(Rect part:pieces) part.subtract(new Rect(min(b,u),min(b,v),max(b,u),max(b,v)),rest);
                    pieces=rest;
                    if(pieces.isEmpty()) break;
                }
                V normal=vector(axis,sign,0,0);
                for(Rect part:pieces) {
                    Slot slot=slot(s,plan,world,body,axis,sign,plane,part);
                    for(Tile t:tiles(faceBox(axis,plane,part),0)) {
                        if(tile(plane)!=coord(axis,t)) continue;
                        double a=Math.max(part.u,coord(u,t)*CHUNK),b=Math.max(part.v,coord(v,t)*CHUNK);
                        double A=Math.min(part.U,(coord(u,t)+1)*CHUNK),B=Math.min(part.W,(coord(v,t)+1)*CHUNK);
                        if(A-a<=EPS || B-b<=EPS) continue;
                        var p=vector(axis,plane,a,b);var q=vector(axis,plane,A,b);
                        var r=vector(axis,plane,A,B);var w=vector(axis,plane,a,B);
                        result.computeIfAbsent(t,unused->new ArrayList<>()).add(new Face(body.id(),slot,normal,
                            sign>0?List.of(p,q,r,w):List.of(p,w,r,q)));
                    }
                }
            }
        }
        for(Plane sheet:world.planes()) planes(world,sheet,result);
        for(Closure panel:world.closures()) closure(panel,plan,world,s,result);
        result.replaceAll((key,faces)->List.copyOf(faces));
        return result;
    }

    private static Slot slot(BuildingStandard s,Blueprint plan,World world,Body body,int axis,int sign,double p,Rect bounds) {
        return switch(body.function()) {
            case WALL -> {
                Wall wall=plan.get(body.id(),Wall.class);
                int normal=wall.edge().alongX()?2:0;
                double center=s.m(wall.edge().alongX()?wall.edge().a().z():wall.edge().a().x());
                if(axis==normal && Math.abs(Math.abs(p-center)-s.halfWall(wall.exterior()))<EPS) {
                    Grid cell=wall.edge().at(Math.min(wall.edge().length()-1,
                        Math.max(0,s.cell(wall.edge().alongX()?bounds.u:bounds.v)-(wall.edge().alongX()?wall.edge().a().x():wall.edge().a().z()))));
                    Grid adjacent=sign<0?(wall.edge().alongX()?cell.add(0,-1):cell.add(-1,0)):cell;
                    yield wall.exterior() && isOutside(world,wall.level(),adjacent)
                        ? Slot.EXTERIOR:Slot.INTERIOR;
                }
                boolean reveal=false;
                for(Portal o:world.portals()) {
                    if(!o.wall().id().equals(body.id())) continue;
                    if(axis==1 && (Math.abs(p-o.bottom())<EPS || Math.abs(p-o.top())<EPS)
                        || axis!=1 && axis!=normal && (Math.abs(p-o.start())<EPS || Math.abs(p-o.end())<EPS)) {
                        reveal=true;break;
                    }
                }
                yield reveal?Slot.REVEAL:Slot.END;
            }
            case SLAB -> axis==1?(sign>0?Slot.FLOOR:Slot.CEILING):Slot.END;
            case FOOTING -> Slot.FOUNDATION;
            case STAIR,ACCESS -> axis==1 && sign>0?Slot.FLOOR:Slot.STRUCTURE;
            case GLASS -> Slot.GLASS;
            default -> Slot.STRUCTURE;
        };
    }

    private static boolean isOutside(World world,int level,Grid cell) {
        Deck d=world.floors().getOrDefault(level,Map.of()).get(cell);
        return d==null || d.use()!=DeckUse.ROOM;
    }

    private static void planes(World world,Plane p,Map<Tile,List<Face>> output) {
        boolean onX=p.axis().x!=0;
        var xs=new TreeSet<Double>(List.of(p.x0(),p.x1()));
        var zs=new TreeSet<Double>(List.of(p.z0(),p.z1()));
        var longitudinal=onX?xs:zs;
        if(!p.ramp()) for(double cut:new double[]{p.runStart(),p.runEnd(),(p.runStart()+p.runEnd())*.5}) {
            if(cut>longitudinal.first() && cut<longitudinal.last()) longitudinal.add(cut);
        }
        var x=new ArrayList<>(xs);var z=new ArrayList<>(zs);
        for(int a=0;a<x.size()-1;a++) for(int b=0;b<z.size()-1;b++) {
            double x0=x.get(a),x1=x.get(a+1),z0=z.get(b),z1=z.get(b+1);
            V q=planePoint(p,x0,z0),r=planePoint(p,x0,z1),w=planePoint(p,x1,z1),e=planePoint(p,x1,z0);
            face(output,p.id(),p.ramp()?Slot.FLOOR:Slot.ROOF,List.of(up(q,p.thickness()),up(r,p.thickness()),up(w,p.thickness()),up(e,p.thickness())));
            if(!p.ramp()) face(output,p.id(),Slot.CEILING,List.of(e,w,r,q));
        }
        for(boolean alongX:new boolean[]{false,true}) for(boolean far:new boolean[]{false,true}) {
            double at=alongX?(far?p.z1():p.z0()):(far?p.x1():p.x0());
            var cuts=new TreeSet<>(alongX?xs:zs);
            for(Plane other:world.planes()) {
                if(other==p || other.ramp()!=p.ramp() || Math.abs(other.thickness()-p.thickness())>EPS) continue;
                double across=alongX?(far?other.z0():other.z1()):(far?other.x0():other.x1());
                if(Math.abs(across-at)>EPS) continue;
                for(double u:new double[]{alongX?other.x0():other.z0(),alongX?other.x1():other.z1()})
                    if(u>cuts.first() && u<cuts.last()) cuts.add(u);
            }
            var edges=new ArrayList<>(cuts);
            for(int i=0;i<edges.size()-1;i++) {
                double a=edges.get(i),b=edges.get(i+1),mid=(a+b)/2;
                double side=far?EPS*10:-EPS*10;
                boolean joined=world.planes().stream().anyMatch(other->other!=p && other.ramp()==p.ramp()
                    && Math.abs(other.thickness()-p.thickness())<EPS
                    && Math.abs((alongX?other.bottom(mid,at):other.bottom(at,mid))
                        -(alongX?p.bottom(mid,at):p.bottom(at,mid)))<.001
                    && (alongX?other.covers(mid,at+side):other.covers(at+side,mid)));
                if(joined) continue;
                V q=alongX?planePoint(p,a,at):planePoint(p,at,a),r=alongX?planePoint(p,b,at):planePoint(p,at,b);
                V topQ=up(q,p.thickness()),topR=up(r,p.thickness());
                face(output,p.id(),Slot.END,alongX==far?List.of(q,r,topR,topQ):List.of(r,q,topQ,topR));
            }
        }
    }

    private static void closure(Closure p,Blueprint plan,World w,BuildingStandard s,Map<Tile,List<Face>> output) {
        var stations=p.stations();
        var wall=plan.get(p.wall(),Wall.class);
        double y=p.base();
        for(int i=1;i<stations.size();i++) {
            double a=stations.get(i-1),b=stations.get(i);
            for(int side:new int[]{-1,1}) {
                double d=p.half()*side,ya=p.top(a,d),yb=p.top(b,d);
                if(Math.max(ya,yb)<=y+EPS) continue;
                V q=p.point((a+b)/2,y,d);
                var cell=new Grid(s.cell(q.x()),s.cell(q.z()));
                Slot slot=wall.exterior() && isOutside(w,wall.level(),cell)?Slot.EXTERIOR:Slot.INTERIOR;
                List<V> face=new ArrayList<>(List.of(p.point(a,y,d),p.point(b,y,d)));
                if(yb>y+EPS) face.add(p.point(b,yb,d));
                if(ya>y+EPS) face.add(p.point(a,ya,d));
                face(output,p.id(),slot,p.alongX()==(side>0)?face:face.reversed());
            }
        }
        for(boolean end:new boolean[]{false,true}) {
            double at=end?p.end():p.start(),left=p.top(at,-p.half()),right=p.top(at,p.half());
            if(Math.max(left,right)<=y+EPS || neighboringPanel(w,p,end)) continue;
            List<V> face=new ArrayList<>(List.of(p.point(at,y,-p.half()),p.point(at,y,p.half())));
            if(right>y+EPS) face.add(p.point(at,right,p.half()));
            if(left>y+EPS) face.add(p.point(at,left,-p.half()));
            face(output,p.id(),Slot.END,p.alongX()==end?face.reversed():face);
        }
    }

    private static boolean neighboringPanel(World w,Closure p,boolean end) {
        double join=end?p.end():p.start();
        return w.closures().stream().anyMatch(q->q!=p && p.alongX()==q.alongX() && Math.abs(p.axis()-q.axis())<=EPS
            && Math.abs(p.half()-q.half())<=EPS && Math.abs(p.base()-q.base())<=EPS
            && Math.abs(join-(end?q.start():q.end()))<=EPS && Math.abs(p.top(join)-q.top(join))<.001);
    }

    private static V planePoint(Plane p,double x,double z) { return new V(x,p.bottom(x,z),z); }
    private static V up(V p,double offset) { return new V(p.x(),p.y()+offset,p.z()); }
    private static void face(Map<Tile,List<Face>> map,String owner,Slot slot,List<V> points) {
        V a=points.get(0),b=points.get(1),c=points.get(2);
        double x=b.x()-a.x(),y=b.y()-a.y(),z=b.z()-a.z(),X=c.x()-a.x(),Y=c.y()-a.y(),Z=c.z()-a.z();
        V n=new V(y*Z-z*Y,z*X-x*Z,x*Y-y*X);
        double length=Math.sqrt(n.x()*n.x()+n.y()*n.y()+n.z()*n.z());
        if(length<=EPS) return;
        var key=new Tile(tile(a.x()),tile(a.y()),tile(a.z()));
        map.computeIfAbsent(key,unused->new ArrayList<>()).add(new Face(owner,slot,new V(n.x()/length,n.y()/length,n.z()/length),points));
    }
    private static int coord(int axis,Tile key) { return axis==0?key.x:axis==1?key.y:key.z; }
    private static V vector(int axis,double p,double u,double v) {
        return switch(axis) { case 0->new V(p,u,v);case 1->new V(v,p,u);default->new V(u,v,p); };
    }
    private static Box faceBox(int axis,double p,Rect r) {
        V a=vector(axis,p,r.u,r.v),b=vector(axis,p,r.U,r.W);
        return new Box(a.x(),a.y(),a.z(),b.x(),b.y(),b.z());
    }
    private static double min(Box b,int axis) {return axis==0?b.x0():axis==1?b.y0():b.z0();}
    private static double max(Box b,int axis) {return axis==0?b.x1():axis==1?b.y1():b.z1();}
    private static double side(Box b,int axis,int sign) {return sign>0?max(b,axis):min(b,axis);}
    private static int tile(double m) {return (int)Math.floor(m/CHUNK);}
    private static List<Tile> tiles(Box b,double padding) {
        var map=new ArrayList<Tile>();
        for(int x=tile(b.x0()-padding);x<=tile(b.x1()+padding);x++)
            for(int y=tile(b.y0()-padding);y<=tile(b.y1()+padding);y++)
                for(int z=tile(b.z0()-padding);z<=tile(b.z1()+padding);z++) map.add(new Tile(x,y,z));
        return map;
    }
}
