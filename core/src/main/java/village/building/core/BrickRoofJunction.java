package village.building.core;

import java.util.ArrayList;
import java.util.List;

import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.Plane;

/** Horizontal seats of visible roof pieces where they meet taller facade walls. */
final class BrickRoofJunction {
    private static final double EPS=1e-5;
    record Bounds(double x0,double z0,double x1,double z1) {
        private void subtract(Bounds mask,List<Bounds> rest) {
            double left=Math.max(x0,mask.x0),right=Math.min(x1,mask.x1);
            double front=Math.max(z0,mask.z0),back=Math.min(z1,mask.z1);
            if(right-left<=EPS || back-front<=EPS) {
                rest.add(this);
                return;
            }
            keep(rest,x0,z0,left,z1);
            keep(rest,right,z0,x1,z1);
            keep(rest,left,z0,right,front);
            keep(rest,left,back,right,z1);
        }

        private static void keep(List<Bounds> result,double x,double z,double X,double Z) {
            if(X-x>EPS && Z-z>EPS) result.add(new Bounds(x,z,X,Z));
        }
    }

    private BrickRoofJunction() {}

    static List<Bounds> visible(BuildingStandard standard,Blueprint plan,Roof roof,Plane surface) {
        List<Bounds> result=List.of(new Bounds(surface.x0(),surface.z0(),surface.x1(),surface.z1()));
        Area a=roof.area();
        for(Wall wall:plan.all(Wall.class)) {
            Edge edge=wall.edge();
            boolean alongX=edge.alongX();
            int axis=alongX?edge.a().z():edge.a().x();
            int min=alongX?a.z():a.x(),max=alongX?a.south():a.east();
            if(axis!=min && axis!=max) continue;
            int first=Math.max(alongX?a.x():a.z(),alongX?edge.a().x():edge.a().z());
            int last=Math.min(alongX?a.east():a.south(),alongX?edge.b().x():edge.b().z());
            if(first>=last) continue;
            double plane=standard.m(axis),from=standard.m(first),to=standard.m(last);
            double y=standard.y(plan.elevationMm(),wall.level());
            double start=alongX?surface.bottom(from,plane):surface.bottom(plane,from);
            double end=alongX?surface.bottom(to,plane):surface.bottom(plane,to);
            double highest=Math.max(start,end);
            if(surface.form()==RoofForm.GABLE && alongX==(surface.axis().x!=0)) {
                double crest=(surface.runStart()+surface.runEnd())*.5;
                if(from<crest && to>crest) highest=surface.base()+surface.rise();
            }
            if(y+wall.top(standard)<=Math.min(start,end)+EPS
                || y+wall.base()>=highest+surface.thickness()+EPS) continue;

            double depth=standard.halfWall(wall.exterior());
            double roofEdge=axis==min?plane+depth:plane-depth;
            // Keep the trim local to the shared span. Its end has the same depth as the wall ends.
            double low=from-depth,high=to+depth;
            Bounds mask=alongX?(axis==min?new Bounds(low,surface.z0(),high,roofEdge)
                                         :new Bounds(low,roofEdge,high,surface.z1()))
                              :(axis==min?new Bounds(surface.x0(),low,roofEdge,high)
                                         :new Bounds(roofEdge,low,surface.x1(),high));
            var rest=new ArrayList<Bounds>();
            for(Bounds part:result) part.subtract(mask,rest);
            result=rest;
        }
        return List.copyOf(result);
    }
}
