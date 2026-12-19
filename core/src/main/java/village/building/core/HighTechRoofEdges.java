package village.building.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;

/** The outline of flat roof art at a shared deck elevation, independent of the selected finish. */
final class HighTechRoofEdges {
    private static final double EPS=.00001;
    private static final double RETURN=.130;
    private static final double LIP=.028;
    private static final double PARAPET=.181;
    record EdgeRun(Dir normal,double axis,double start,double end,double top) {}
    private record Patch(Roof roof,BrickRoofJunction.Bounds visible,Plane plane) {
        double top() {return plane.base()+plane.thickness();}
    }

    private HighTechRoofEdges() {}

    static Map<String,List<EdgeRun>> from(BuildingStandard standard,Blueprint plan,World world) {
        var patches=new ArrayList<Patch>();
        for(Plane plane:world.planes()) {
            Roof roof=plan.get(plane.id(),Roof.class);
            if(roof==null || roof.form()!=RoofForm.FLAT) continue;
            var silhouette=new Plane(plane.id(),plane.x0(),plane.z0(),plane.x1(),plane.z1(),
                plane.base(),plane.thickness()+PARAPET,plane.axis(),plane.rise(),plane.form(),false,
                plane.runStart(),plane.runEnd());
            for(var b:BrickRoofJunction.visible(standard,plan,roof,silhouette)) patches.add(new Patch(roof,b,plane));
        }

        Map<String,List<EdgeRun>> edges=new LinkedHashMap<>();
        for(Patch patch:patches) {
            var b=patch.visible();
            for(Dir outward:Dir.values()) {
                boolean horizontal=outward.x==0;
                double axis=switch(outward) {
                    case NORTH -> b.z0();
                    case SOUTH -> b.z1();
                    case WEST -> b.x0();
                    case EAST -> b.x1();
                };
                double rawAxis=switch(outward) {
                    case NORTH -> patch.plane().z0();
                    case SOUTH -> patch.plane().z1();
                    case WEST -> patch.plane().x0();
                    case EAST -> patch.plane().x1();
                };
                // A boundary introduced by the taller-wall clip is a flashing joint, not an eave.
                if(Math.abs(axis-rawAxis)>EPS) continue;
                double start=horizontal?b.x0():b.z0(),end=horizontal?b.x1():b.z1();
                var cuts=new TreeSet<Double>();
                cuts.add(start); cuts.add(end);
                for(Patch other:patches) {
                    if(patch==other || Math.abs(patch.top()-other.top())>EPS) continue;
                    var q=other.visible();
                    double low=horizontal?q.z0():q.x0(),high=horizontal?q.z1():q.x1();
                    if(axis<low-EPS || axis>high+EPS) continue;
                    cuts.add(Math.clamp(horizontal?q.x0():q.z0(),start,end));
                    cuts.add(Math.clamp(horizontal?q.x1():q.z1(),start,end));
                }
                List<Double> points=new ArrayList<>(cuts);
                var runs=edges.computeIfAbsent(patch.roof().id(),unused->new ArrayList<>());
                double sign=outward.x+outward.z;
                for(int i=1;i<points.size();i++) {
                    double a=points.get(i-1),c=points.get(i),u=(a+c)*.5;
                    if(c-a<EPS || covered(patches,patch,horizontal,axis+sign*EPS*4,u)) continue;
                    // Horizontal perimeter pieces own the two convex returns.
                    double rawStart=horizontal?patch.plane().x0():patch.plane().z0();
                    double rawEnd=horizontal?patch.plane().x1():patch.plane().z1();
                    double corner=horizontal?-LIP:RETURN,inside=axis-sign*EPS*4;
                    if(Math.abs(a-rawStart)<EPS && !covered(patches,patch,horizontal,inside,a-EPS*4)) a+=corner;
                    if(Math.abs(c-rawEnd)<EPS && !covered(patches,patch,horizontal,inside,c+EPS*4)) c-=corner;
                    if(c-a>EPS) runs.add(new EdgeRun(outward,axis,a,c,patch.top()));
                }
            }
        }
        return edges;
    }

    private static boolean covered(List<Patch> patches,Patch patch,boolean horizontal,double axis,double u) {
        double x=horizontal?u:axis,z=horizontal?axis:u;
        for(Patch p:patches) {
            if(p==patch || Math.abs(p.top()-patch.top())>EPS) continue;
            var b=p.visible();
            if(x>b.x0()-EPS && x<b.x1()+EPS && z>b.z0()-EPS && z<b.z1()+EPS) return true;
        }
        return false;
    }
}
