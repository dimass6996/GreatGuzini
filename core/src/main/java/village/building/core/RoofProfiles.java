package village.building.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static village.building.core.Construction.*;

/** Heights in millimetres and edge coordinates in integer construction ticks. */
final class RoofProfiles {
    private static final double FIT_MM=1;
    private RoofProfiles() {}

    static double elevation(Roof roof,double x,double z) {
        Area a=roof.area();
        double t=roof.uphill().x!=0?(x-a.x())/a.w():(z-a.z())/a.d();
        if(roof.uphill().x<0 || roof.uphill().z<0) t=1-t;
        return roof.liftMm()+roof.riseMm()*switch(roof.form()) {
            case FLAT->0;case SHED->t;case GABLE->1-Math.abs(2*t-1);
        };
    }

    static Edge sharedEdge(Area a,Area b) {
        int x=Math.max(a.x(),b.x()),X=Math.min(a.east(),b.east());
        int z=Math.max(a.z(),b.z()),Z=Math.min(a.south(),b.south());
        if(x==X && z<Z || z==Z && x<X) return new Edge(new Grid(x,z),new Grid(X,Z));
        return null;
    }

    private static double kink(Roof roof,Edge seam) {
        Area a=roof.area();
        return roof.form()==RoofForm.GABLE && seam.alongX()==(roof.uphill().x!=0)
            ?(seam.alongX()?(a.x()+a.east())*.5:(a.z()+a.south())*.5):Double.NaN;
    }

    static double along(Roof roof,Edge edge,double station) {
        return edge.alongX()?elevation(roof,station,edge.a().z()):elevation(roof,edge.a().x(),station);
    }

    static double start(Edge edge) {return edge.alongX()?edge.a().x():edge.a().z();}
    static double end(Edge edge) {return edge.alongX()?edge.b().x():edge.b().z();}

    static boolean match(Roof a,Roof b,Edge edge) {
        if(a.thicknessMm()!=b.thicknessMm()) return false;
        double from=start(edge),to=end(edge);
        for(double at:new double[]{from,to,kink(a,edge),kink(b,edge)}) {
            if(at>=from && at<=to && Math.abs(along(a,edge,at)-along(b,edge,at))>=FIT_MM) return false;
        }
        return true;
    }

    static Roof ridge(Roof standard,List<Roof> installed) {
        // An existing ridge along the row can carry its already chosen profile into the next tile.
        for(Roof neighbor:installed) {
            if(neighbor.level()!=standard.level() || neighbor.form()!=RoofForm.GABLE
                || (neighbor.uphill().x!=0)!=(standard.uphill().x!=0)) continue;
            Edge edge=sharedEdge(standard.area(),neighbor.area());
            if(edge==null || !across(standard,edge)) continue;
            Roof continuation=profile(standard,neighbor.riseMm(),neighbor.liftMm());
            if(match(continuation,neighbor,edge)) return continuation;
        }
        for(Roof neighbor:installed) {
            if(neighbor.level()!=standard.level() || neighbor.form()!=RoofForm.SHED) continue;
            Edge edge=sharedEdge(standard.area(),neighbor.area());
            if(edge==null || across(standard,edge)) continue;
            int lift=(int)Math.round(along(neighbor,edge,start(edge)));
            if(lift<=0 || Math.abs(lift-along(neighbor,edge,end(edge)))>=FIT_MM) continue;
            int neighborRun=neighbor.uphill().x!=0?neighbor.area().w():neighbor.area().d();
            int ownRun=standard.uphill().x!=0?standard.area().w():standard.area().d();
            return profile(standard,Math.round((float)neighbor.riseMm()*ownRun/(2*neighborRun)),lift);
        }
        return standard;
    }

    private static Roof profile(Roof r,int rise,int lift) {
        return new Roof(r.id(),r.level(),r.area(),r.form(),r.uphill(),rise,r.overhangMm(),r.thicknessMm(),lift);
    }

    private static boolean across(Roof r,Edge e){return e.alongX()==(r.uphill().x!=0);}

    /** Both lateral edges are covered by compatible lower slopes, including edges split across half panels. */
    static boolean shoulders(Roof ridge,List<Roof> installed) {
        Area area=ridge.area();
        boolean x= ridge.uphill().x!=0;
        int from=x?area.z():area.x(),to=x?area.south():area.east();
        boolean[] low=new boolean[to-from],high=new boolean[to-from];
        for(Roof other:installed) {
            if(other.level()!=ridge.level() || other.form()!=RoofForm.SHED || other.liftMm()>=ridge.liftMm()) continue;
            Edge edge=sharedEdge(area,other.area());
            if(edge==null || across(ridge,edge) || !match(ridge,other,edge)) continue;
            boolean first=x?edge.a().x()==area.x():edge.a().z()==area.z();
            Arrays.fill(first?low:high,(int)start(edge)-from,(int)end(edge)-from,true);
        }
        for(int i=0;i<low.length;i++) if(!low[i] || !high[i]) return false;
        return low.length>0;
    }

    record Seat(Wall wall,Roof roof,Edge edge,double highMm) {
        String key() {return "gable:"+wall.id()+"|"+roof.id();}
    }

    static List<Seat> panelSeats(BuildingStandard s,Blueprint plan) {
        List<Seat> options=new ArrayList<>();
        List<Roof> roofs=plan.all(Roof.class);
        for(Wall wall:plan.all(Wall.class)) for(Roof roof:roofs) {
            Edge edge=panelEdge(s,wall,roof);
            if(edge==null) continue;
            boolean exterior=roofs.stream().filter(r->r!=roof && r.level()==roof.level()).noneMatch(r->{
                Edge shared=sharedEdge(roof.area(),r.area());
                return shared!=null && shared.alongX()==edge.alongX() && Math.min(end(shared),end(edge))>Math.max(start(shared),start(edge))
                    && (edge.alongX()?shared.a().z()==edge.a().z():shared.a().x()==edge.a().x());
            });
            double high=panelHeight(roof,edge);
            if(exterior && high>FIT_MM) options.add(new Seat(wall,roof,edge,high));
        }
        return options;
    }

    static Edge panelEdge(BuildingStandard s,Wall wall,Roof roof) {
        if(wall==null || roof==null || wall.level()!=roof.level() || wall.top(s)<s.clear()-.00001) return null;
        var line=wall.edge();Area a=roof.area();
        boolean x=line.alongX();
        int at=x?line.a().z():line.a().x();
        if(x?at!=a.z() && at!=a.south():at!=a.x() && at!=a.east()) return null;
        int from=Math.max((int)start(line),x?a.x():a.z());
        int to=Math.min((int)end(line),x?a.east():a.south());
        if(to<=from) return null;
        return x?new Edge(new Grid(from,at),new Grid(to,at)):new Edge(new Grid(at,from),new Grid(at,to));
    }

    static double panelHeight(Roof roof,Edge edge) {
        double from=start(edge),to=end(edge),high=Math.max(along(roof,edge,from),along(roof,edge,to));
        double ridge=kink(roof,edge);
        return ridge>from && ridge<to?Math.max(high,along(roof,edge,ridge)):high;
    }
}
