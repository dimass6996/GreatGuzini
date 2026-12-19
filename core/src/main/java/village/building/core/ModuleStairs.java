package village.building.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static village.building.core.BuildingStandard.mm;
import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;
import static village.building.core.PlayCatalog.HALF_MM;
import static village.building.core.PlayCatalog.half;

final class ModuleStairs {
    private ModuleStairs() {}

    static Stair definition(BuildingStandard s,String id,int level,Grid origin,Dir direction,StairBay bay) {
        return definition(s,id,level,origin,direction,bay,0);
    }

    static Stair definition(BuildingStandard s,String id,int level,Grid origin,Dir direction,StairBay bay,int offset) {
        if(bay==StairBay.MINI)
            return new Stair(id,level,origin,direction,half(s),8,(int)Math.round(HALF_MM/7.0),Flight.STRAIGHT,4,false,bay,offset);
        int risers=switch(bay) {case STRAIGHT->17;case COMPACT->16;case CORNER,SWITCHBACK->18;default->throw new IllegalArgumentException("Expected modular bay");};
        int treads=bay==StairBay.STRAIGHT?risers-1:risers/2-1;
        double run=s.m(half(s))*(bay==StairBay.STRAIGHT?3:bay==StairBay.COMPACT?1:2);
        return new Stair(id,level,origin,direction,half(s),risers,(int)Math.round(run*1000/treads),
            bay==StairBay.CORNER?Flight.TURN_RIGHT:Flight.STRAIGHT,risers/2,true,bay);
    }

    static int riseMm(BuildingStandard s,StairBay bay) {
        return bay==StairBay.MINI?HALF_MM:s.storeyMm();
    }

    static Area footprint(BuildingStandard s,Grid origin,Dir direction,StairBay section) {
        int h=half(s);
        int side=(section==StairBay.MINI?1:section==StairBay.COMPACT?2:4)*h;
        return new Area(origin.x(),origin.z(),side,side);
    }

    private record Frame(BuildingStandard s,Stair flight,Grid corner,double floor) {
        static Frame of(BuildingStandard s,Stair flight,double floor) {
            Area a=footprint(s,flight.start(),flight.dir(),flight.bay());
            Dir d=flight.dir(),r=d.right();
            var corner=new Grid(d.x<0 || r.x<0?a.east():a.x(),d.z<0 || r.z<0?a.south():a.z());
            return new Frame(s,flight,corner,floor);
        }
        V point(double across,double up,double along) {
            Dir d=flight.dir(),r=d.right();
            return new V(s.m(corner.x())+r.x*across+d.x*along,floor+up,s.m(corner.z())+r.z*across+d.z*along);
        }
        Box box(double ax,double y,double az,double bx,double Y,double bz) {
            V a=point(ax,y,az), b=point(bx,Y,bz);
            return new Box(Math.min(a.x(),b.x()),a.y(),Math.min(a.z(),b.z()),Math.max(a.x(),b.x()),b.y(),Math.max(a.z(),b.z()));
        }
    }

    static StairLayout layout(BuildingStandard s,Blueprint b,Stair flight) {
        Frame f=Frame.of(s,flight,s.y(b.elevationMm(),flight.from())+mm(flight.offsetMm()));
        double lane=s.m(half(s)),height=mm(riseMm(s,flight.bay())),margin=s.radius()+.11;
        List<Step> steps=new ArrayList<>();
        List<Claim> clearance=new ArrayList<>();
        Set<Grid> contacts=new HashSet<>();
        List<V> path=new ArrayList<>();
        Box entrance,exit;
        V a,z;
        if(flight.bay()==StairBay.STRAIGHT || flight.bay()==StairBay.MINI) {
            boolean mini=flight.bay()==StairBay.MINI;
            double start=mini?0:lane,run=mini?lane:3*lane,tread=run/(flight.risers()-1);
            double across=mini?0:lane,width=mini?lane:2*lane,end=start+run;
            a=f.point(across+width/2,0,start-margin);
            entrance=f.box(across,-.015,start-margin-.24,across+width,.01,start);
            path.add(a);
            for(int i=1;i<flight.risers();i++) step(f,steps,clearance,contacts,path,across,start+(i-1)*tread,
                across+width,start+i*tread,
                height*i/flight.risers(),false,flight.dir());
            z=f.point(across+width/2,height,end+margin);
            exit=f.box(across,height-.015,end,across+width,height+.01,end+margin+.24);
        } else {
            boolean corner=flight.bay()==StairBay.CORNER;
            double run=(flight.bay()==StairBay.COMPACT?1:2)*lane;
            int risers=flight.risers(),half=flight.firstRisers();
            double tread=run/(half-1);
            a=f.point(lane/2,0,-margin);path.add(a);
            entrance=f.box(0,-.015,-margin-.24,lane,.01,0);
            for(int i=1;i<half;i++) step(f,steps,clearance,contacts,path,0,(i-1)*tread,lane,i*tread,
                height*i/risers,false,flight.dir());
            landing(f,steps,clearance,contacts,0,run,corner?lane:2*lane,run+lane,height/2);
            if(corner) {
                path.add(f.point(lane/2,height/2,run+lane/2));
                for(int i=1;i<half;i++) step(f,steps,clearance,contacts,path,lane+(i-1)*tread,run,lane+i*tread,run+lane,
                    height*(half+i)/risers,false,flight.dir().right());
                z=f.point(3*lane+margin,height,run+lane/2);
                exit=f.box(3*lane,height-.015,run,3*lane+margin+.24,height+.01,run+lane);
            } else {
                path.add(f.point(lane/2,height/2,run+lane/2));
                path.add(f.point(1.5*lane,height/2,run+lane/2));
                for(int i=1;i<half;i++) step(f,steps,clearance,contacts,path,lane,run-i*tread,2*lane,run-(i-1)*tread,
                    height*(half+i)/risers,false,flight.dir().right().right());
                z=f.point(1.5*lane,height,-margin);
                exit=f.box(lane,height-.015,-margin-.24,2*lane,height+.01,0);
            }
        }
        path.add(z);
        addApproach(f,entrance,clearance);addApproach(f,exit,clearance);
        return new StairLayout(flight,List.copyOf(steps),a,z,entrance,exit,Set.copyOf(contacts),List.copyOf(path),List.copyOf(clearance));
    }

    private static void addApproach(Frame f,Box pad,List<Claim> claims) {
        double floor=pad.y1()-.01;
        double inset=f.s.halfWall(true)+.02;
        double dx=pad.x1()-pad.x0()>.9?inset:0,dz=pad.z1()-pad.z0()>.9?inset:0;
        claims.add(new Claim(f.flight.id(),new Box(pad.x0()+dx,floor+.014,pad.z0()+dz,pad.x1()-dx,
            floor+mm(f.s.bodyHeightMm())+.055,pad.z1()-dz),"landing clearance"));
    }

    private static void landing(Frame f,List<Step> steps,List<Claim> claims,Set<Grid> cells,
                                double x,double z,double X,double Z,double height) {
        step(f,steps,claims,cells,new ArrayList<>(),x,z,X,Z,height,true,f.flight.dir());
    }

    private static void step(Frame f,List<Step> steps,List<Claim> claims,Set<Grid> cells,List<V> path,
                             double x,double z,double X,double Z,double height,boolean landing,Dir tangent) {
        Box solid=f.box(x,0,z,X,height,Z);
        V p=f.point((X+x)/2,height,(Z+z)/2);
        steps.add(new Step(solid,p,landing,tangent));path.add(p);
        double inset=f.s.halfWall(true)+.02;
        claims.add(new Claim(f.flight.id(),f.box(x+(X-x>.9?inset:0),height,z+(Z-z>.9?inset:0),
            X-(X-x>.9?inset:0),height+mm(f.s.bodyHeightMm())+.055,Z-(Z-z>.9?inset:0)),"headroom"));
        int a=f.s.cell(solid.x0()+EPS),b=f.s.cell(solid.x1()-EPS),c=f.s.cell(solid.z0()+EPS),d=f.s.cell(solid.z1()-EPS);
        for(int i=a;i<=b;i++) for(int j=c;j<=d;j++) cells.add(new Grid(i,j));
    }

    static void landingRails(BuildingStandard s,List<Body> bodies,Stair flight,Step step) {
        Frame f=Frame.of(s,flight,step.solid().y0());
        double lane=s.m(half(s)),run=(flight.bay()==StairBay.COMPACT?1:2)*lane;
        double height=step.solid().y1()-step.solid().y0(),width=flight.bay()==StairBay.CORNER?lane:2*lane;
        // Front edges remain open for the two flights (or the right-hand turn).
        bodies.add(new Body(flight.id(),Function.RAIL,f.box(0,height+.86,run+lane-.055,width,height+.925,run+lane),false));
        for(double x:new double[]{.08,width/2,width-.08})
            bodies.add(new Body(flight.id(),Function.RAIL,f.box(x-.028,height,run+lane-.055,x+.028,height+.86,run+lane),false));
    }
}
