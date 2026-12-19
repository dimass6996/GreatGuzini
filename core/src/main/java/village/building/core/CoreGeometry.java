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
import village.building.core.Construction.Void;

/** Metre-space derivation. The result has no GPU objects or visual assets. */
public final class CoreGeometry {
    static final double EPS=1e-6;
    @FunctionalInterface public interface Ground { double height(double x,double z); }
    public record V(double x,double y,double z) {}
    public record Box(double x0,double y0,double z0,double x1,double y1,double z1) {
        public boolean overlaps(Box b) {
            return Math.min(x1,b.x1)-Math.max(x0,b.x0)>EPS
                && Math.min(y1,b.y1)-Math.max(y0,b.y0)>EPS && Math.min(z1,b.z1)-Math.max(z0,b.z0)>EPS;
        }
        public boolean covers(double x,double z) { return x>=x0-EPS && x<=x1+EPS && z>=z0-EPS && z<=z1+EPS; }
        public Box extendXZ(double n) { return new Box(x0-n,y0,z0-n,x1+n,y1,z1+n); }
    }
    public enum Function { WALL, SLAB, FOOTING, STAIR, RAIL, SUPPORT, GLASS, ACCESS }
    public record Body(String id,Function function,Box box,boolean walkable) {}
    public record Point(String id,V at) {}
    public record Claim(String id,Box box,String purpose) {}
    public record Portal(Opening opening, Wall wall, double start,double end, double plane,double bottom,double top,double half) {
        public boolean alongX() { return wall.edge().alongX(); }
        public V point(double u,double y,double depth) { return alongX()?new V(u,y,plane+depth):new V(plane+depth,y,u); }
        public Box leaf(boolean open) {
            if(!opening.leaf()) return null;
            if(!open) return hall(.016,.022);
            if(opening.motion()==Motion.LIFT) return null;
            double width=end-start-.036, u=opening.motion()==Motion.HINGE_RIGHT?end-.03:start+.03;
            V a=point(u-.018,bottom,0),b=point(u+.018,top,opening.inward()*width);
            return new Box(Math.min(a.x,b.x),a.y,Math.min(a.z,b.z),Math.max(a.x,b.x),b.y,Math.max(a.z,b.z));
        }
        public Box hall(double margin,double depth) {
            return alongX()?new Box(start+margin,bottom,plane-depth,end-margin,top,plane+depth)
                :new Box(plane-depth,bottom,start+margin,plane+depth,top,end-margin);
        }
    }
    public record Step(Box solid,V middle,boolean landing,Dir tangent) {}
    public record StairLayout(Stair stair,List<Step> steps,V bottom,V top,Box lowerPad,Box upperPad,
                              Set<Grid> supportCells,List<V> samples,List<Claim> clear) {}
    public record Plane(String id,double x0,double z0,double x1,double z1,double base,double thickness,
                        Dir axis,double rise,RoofForm form,boolean ramp,double runStart,double runEnd) {
        public double bottom(double x,double z) {
            double u=((axis.x!=0?x:z)-runStart)/(runEnd-runStart);
            if(axis.x<0 || axis.z<0) u=1-u;
            double n=switch(form) { case FLAT -> 0; case SHED -> Math.max(0,u); case GABLE -> Math.max(0,1-Math.abs(2*u-1)); };
            return base+n*rise;
        }
        boolean covers(double x,double z) { return x>=x0-EPS && x<=x1+EPS && z>=z0-EPS && z<=z1+EPS; }
    }

    /** Independently installed panel between a wall top and an adjacent roof profile. */
    public record Closure(String id,String wall,Plane roof,boolean alongX,double axis,double start,double end,double half,double base) {
        public double top(double along) {return top(along,0);}
        public double top(double along,double depth) {
            double height=alongX?roof.bottom(along,axis+depth):roof.bottom(axis+depth,along);
            return Math.max(height,base);
        }
        public List<Double> stations() {
            double ridge=(roof.runStart()+roof.runEnd())*.5;
            return roof.form()==RoofForm.GABLE && alongX==(roof.axis().x!=0) && ridge>start && ridge<end
                ?List.of(start,ridge,end):List.of(start,end);
        }
        public double maxTop(double from,double to,double low,double high) {
            double max=base;
            for(double d:new double[]{low,high}) {
                max=Math.max(max,Math.max(top(from,d),top(to,d)));
                for(double span:stations()) if(span>from && span<to) max=Math.max(max,top(span,d));
            }
            return max;
        }
        public Box bounds() {
            double high=maxTop(start,end,-half,half);
            V a=point(start,base,-half),b=point(end,high,half);
            return new Box(a.x(),a.y(),a.z(),b.x(),b.y(),b.z());
        }
        public boolean contains(V q) {
            double along=alongX?q.x():q.z(), depth=(alongX?q.z():q.x())-axis;
            return along>=start-EPS && along<=end+EPS && Math.abs(depth)<=half+EPS
                && q.y()>=base-EPS && q.y()<=top(along,depth)+EPS;
        }
        public V point(double u,double y,double n) {return alongX?new V(u,y,axis+n):new V(axis+n,y,u);}
    }

    public record WindowRun(Portal span,List<Portal> sections) {}

    public record World(List<Body> bodies,List<Plane> planes,List<Closure> closures,List<Portal> portals,List<Point> points,List<Claim> claims,
                        Map<Integer,Map<Grid,Deck>> floors,Map<String,StairLayout> stairs,Ground ground,List<WindowRun> windowRuns) {
        public World(List<Body> bodies,List<Plane> planes,List<Closure> closures,List<Portal> portals,List<Point> points,List<Claim> claims,
                     Map<Integer,Map<Grid,Deck>> floors,Map<String,StairLayout> stairs,Ground ground) {
            this(bodies,planes,closures,portals,points,claims,floors,stairs,ground,List.of());
        }

        WindowRun windowRun(String opening) {
            return windowRuns.stream().filter(run->run.sections().stream().anyMatch(p->p.opening().id().equals(opening)))
                .findFirst().orElse(null);
        }
    }

    private final BuildingStandard s;
    private final Ground ground;

    public CoreGeometry(BuildingStandard standard, Ground ground) { this.s=standard;this.ground=ground; }

    public World derive(Blueprint plan) {
        return derive(plan,false);
    }

    World derive(Blueprint plan,boolean joinWindows) {
        List<Body> bodies=new ArrayList<>();
        List<Plane> planes=new ArrayList<>();
        List<Closure> closures=new ArrayList<>();
        List<Point> points=new ArrayList<>();
        List<Claim> claims=new ArrayList<>();
        List<Portal> portals=new ArrayList<>();
        Map<String,StairLayout> stairs=new LinkedHashMap<>();
        var layers=floorLayers(plan);
        var floors=storeyFloors(layers);
        for(Stair staircase:plan.all(Stair.class)) {
            var layout=stair(plan,staircase);
            stairs.put(staircase.id(),layout);
            for(Step step:layout.steps) {
                bodies.add(new Body(staircase.id(),Function.STAIR,step.solid,true));
            }
            if(staircase.rails()) stairRails(bodies,layout);
            points.add(new Point(staircase.id(),layout.bottom));
            points.add(new Point(staircase.id(),layout.top));
            claims.addAll(layout.clear);
        }
        for(var layer:layers.entrySet()) {
            double y=s.y(plan.elevationMm(),layer.getKey().level())+mm(layer.getKey().offsetMm());
            Map<Deck,Set<Grid>> grouped=new LinkedHashMap<>();
            layer.getValue().forEach((grid,deck)->grouped.computeIfAbsent(deck,ignored->new HashSet<>()).add(grid));
            grouped.forEach((deck,cells)->{
                for(Area a:merge(cells)) bodies.add(new Body(deck.id(),Function.SLAB,box(a,y-mm(s.slabMm()),y),true));
            });
        }
        for(Foundation root:plan.all(Foundation.class)) {
            double top=s.y(plan.elevationMm(),0)-mm(s.slabMm());
            for(Grid cell:root.area().cells()) {
                double base=foundationBottom(cell);
                if(top>base+EPS) {
                    var a=new Area(cell.x(),cell.z(),1,1);
                    bodies.add(new Body(root.id(),Function.FOOTING,box(a,base,top),false));
                }
            }
        }
        Map<String,List<Opening>> openings=new HashMap<>();
        for(Opening opening:plan.all(Opening.class)) openings.computeIfAbsent(opening.wall(),ignored->new ArrayList<>()).add(opening);
        List<Wall> walls=plan.all(Wall.class);
        var windowRuns=joinWindows?WindowRuns.find(s,plan,walls,openings):List.<WindowRun>of();
        var joined=new HashMap<String,Portal>();
        for(WindowRun run:windowRuns) {
            Portal span=run.span();
            if(span.opening().leaf()) bodies.add(new Body(span.opening().id(),Function.GLASS,span.hall(0,.008),false));
            for(Portal portal:run.sections()) joined.put(portal.opening().id(),portal);
        }
        for(Wall wall:walls) {
            double y=s.y(plan.elevationMm(),wall.level())+wall.base();
            double start=coordinate(wall,wall.edge().a()), end=coordinate(wall,wall.edge().b());
            double cursor=start;
            double half=s.halfWall(wall.exterior());
            double axis=axis(wall);
            points.add(new Point(wall.id(),point(wall,start,y,axis)));
            points.add(new Point(wall.id(),point(wall,end,y,axis)));
            var hosted=openings.getOrDefault(wall.id(),List.of()).stream().sorted(Comparator.comparingInt(Opening::along)).toList();
            for(Opening opening:hosted) {
                double windowOffset=wall.edge().length()==PlayCatalog.half(s) && opening.kind()==Hole.DOOR
                    ?(end-start-s.m(opening.width()))/2:s.m(opening.along());
                double a=start+windowOffset, b=a+s.m(opening.width());
                double sill=y+mm(opening.sillMm()), head=sill+mm(opening.heightMm());
                Portal section=joined.get(opening.id());
                if(section!=null) {
                    a=section.start();b=section.end();sill=section.bottom();head=section.top();
                }
                wallBox(bodies,wall,axis,half,cursor,y,a,y+wall.height(s));
                wallBox(bodies,wall,axis,half,a,y,b,sill);
                wallBox(bodies,wall,axis,half,a,head,b,y+wall.height(s));
                var portal=new Portal(opening,wall,a,b,axis,sill,head,half);
                portals.add(portal);
                if(opening.passage()) claims.add(new Claim(opening.id(),portal.hall(.02,half+.64),"approach"));
                else if(opening.leaf() && section==null) {
                    double m=mm(opening.mountMm());
                    Box gl=wall.edge().alongX()?new Box(a,sill,axis+m-.008,b,head,axis+m+.008)
                        :new Box(axis+m-.008,sill,a,axis+m+.008,head,b);
                    bodies.add(new Body(opening.id(),Function.GLASS,gl,false));
                }
                points.add(new Point(opening.id(),portal.point(a,sill,0)));
                points.add(new Point(opening.id(),portal.point(b,head,0)));
                cursor=b;
            }
            wallBox(bodies,wall,axis,half,cursor,y,end,y+wall.height(s));
        }
        connections(plan,walls,bodies,points);
        for(Column c:plan.all(Column.class)) {
            double x=s.m(c.at().x()), z=s.m(c.at().z()),y=s.y(plan.elevationMm(),c.level());
            double r=s.halfWall(true)*.8;
            bodies.add(new Body(c.id(),Function.SUPPORT,new Box(x-r,y,z-r,x+r,y+c.height(s),z+r),false));
        }
        for(Rail rail:plan.all(Rail.class)) rails(bodies,rail,s.y(plan.elevationMm(),rail.level()));
        Map<String,Plane> sections=new HashMap<>();
        for(Roof roof:plan.all(Roof.class)) {
            var area=roof.area();
            double e=mm(roof.overhangMm())+s.halfWall(true);
            double x=s.m(area.x()), z=s.m(area.z()), X=s.m(area.east()), Z=s.m(area.south());
            var adjacent=plan.all(Roof.class).stream().filter(r->!r.id().equals(roof.id()) && roof.level()==r.level()).toList();
            boolean west=adjacent.stream().anyMatch(r->r.area().east()==area.x() && overlap(r.area().z(),r.area().south(),area.z(),area.south()));
            boolean east=adjacent.stream().anyMatch(r->r.area().x()==area.east() && overlap(r.area().z(),r.area().south(),area.z(),area.south()));
            boolean north=adjacent.stream().anyMatch(r->r.area().south()==area.z() && overlap(r.area().x(),r.area().east(),area.x(),area.east()));
            boolean south=adjacent.stream().anyMatch(r->r.area().z()==area.south() && overlap(r.area().x(),r.area().east(),area.x(),area.east()));
            double base=s.y(plan.elevationMm(),roof.level())+s.clear()+mm(roof.liftMm());
            Plane section=new Plane(roof.id(),x-(west?0:e),z-(north?0:e),X+(east?0:e),Z+(south?0:e),base,
                mm(roof.thicknessMm()),roof.uphill(),mm(roof.riseMm()),roof.form(),false,roof.uphill().x!=0?x:z,roof.uphill().x!=0?X:Z);
            planes.add(section);
            sections.put(roof.id(),section);
            if(west) lip(planes,roof,adjacent,section,false,false,e);
            if(east) lip(planes,roof,adjacent,section,false,true,e);
            if(north) lip(planes,roof,adjacent,section,true,false,e);
            if(south) lip(planes,roof,adjacent,section,true,true,e);
            points.add(new Point(roof.id(),new V((x+X)/2,base+mm(roof.riseMm()),(z+Z)/2)));
        }
        for(GablePanel part:plan.all(GablePanel.class)) {
            Wall wall=plan.get(part.wall(),Wall.class);
            Plane roof=sections.get(part.roof());
            if(wall==null || roof==null) continue;
            Edge edge=part.edge();
            double base=s.y(plan.elevationMm(),wall.level())+wall.top(s);
            var shape=new Closure(part.id(),wall.id(),roof,edge.alongX(),axis(wall),mm(RoofProfiles.start(edge)*s.tickMm()),
                mm(RoofProfiles.end(edge)*s.tickMm()),s.halfWall(wall.exterior()),base);
            closures.add(shape);
            points.add(new Point(part.id(),shape.point((shape.start()+shape.end())*.5,base,0)));
        }
        for(Access access:plan.all(Access.class)) exterior(plan,access,bodies,planes,claims);
        return new World(List.copyOf(bodies),List.copyOf(planes),List.copyOf(closures),List.copyOf(portals),List.copyOf(points),
            List.copyOf(claims),floors,Map.copyOf(stairs),ground,windowRuns);
    }

    /** Complete the eave on the exposed pieces of a partially shared edge. */
    private void lip(List<Plane> planes,Roof roof,List<Roof> others,Plane p,boolean alongX,boolean far,double lip) {
        Area a=roof.area();
        double axis=alongX?(far?p.z1:p.z0):(far?p.x1:p.x0);
        double lo=alongX?p.x0:p.z0,hi=alongX?p.x1:p.z1;
        var cuts=new ArrayList<double[]>();
        for(Roof q:others) {
            var b=q.area();
            int edge=alongX?(far?a.south():a.z()):(far?a.east():a.x());
            int opposite=alongX?(far?b.z():b.south()):(far?b.x():b.east());
            if(edge!=opposite) continue;
            int start=alongX?b.x():b.z(),end=alongX?b.east():b.south();
            if(s.m(start)>=hi || s.m(end)<=lo) continue;
            double neighborLip=mm(q.overhangMm())+s.halfWall(true);
            cuts.add(new double[]{s.m(start)-neighborLip,s.m(end)+neighborLip});
        }
        cuts.sort(Comparator.comparingDouble(r->r[0]));
        double cursor=lo;
        for(double[] cut:cuts) {
            double end=Math.min(hi,cut[0]);
            if(end>cursor+EPS) lipPart(planes,p,alongX,axis,far,lip,cursor,end);
            cursor=Math.max(cursor,cut[1]);
        }
        if(hi>cursor+EPS) lipPart(planes,p,alongX,axis,far,lip,cursor,hi);
    }

    private static void lipPart(List<Plane> planes,Plane p,boolean alongX,double axis,boolean far,double lip,double a,double b) {
        double lower=far?axis:axis-lip,upper=far?axis+lip:axis;
        planes.add(new Plane(p.id,alongX?a:lower,alongX?lower:a,alongX?b:upper,alongX?upper:b,p.base,p.thickness,
            p.axis,p.rise,p.form,false,p.runStart,p.runEnd));
    }

    public double foundationBottom(Grid p) {
        double base=Double.POSITIVE_INFINITY;
        for(int dx=0;dx<=1;dx++) for(int dz=0;dz<=1;dz++)
            base=Math.min(base,ground.height(s.m(p.x()+dx),s.m(p.z()+dz)));
        return base-mm(s.embedMm());
    }

    double foundationTop(Grid p) {
        double top=Double.NEGATIVE_INFINITY;
        for(int dx=0;dx<=1;dx++) for(int dz=0;dz<=1;dz++)
            top=Math.max(top,ground.height(s.m(p.x()+dx),s.m(p.z()+dz)));
        return top;
    }

    private record FloorLayer(int level,int offsetMm) {}

    private static Map<FloorLayer,Map<Grid,Deck>> floorLayers(Blueprint plan) {
        Map<FloorLayer,Map<Grid,Deck>> layers=new LinkedHashMap<>();
        Map<String,Set<Grid>> holes=new HashMap<>();
        for(Void hole:plan.all(Void.class))
            holes.computeIfAbsent(hole.deck(),ignored->new HashSet<>()).addAll(hole.area().cells());
        // The latest piece supplies the visible surface and collider in a shared cell.
        // Keep both pieces in the blueprint so removal exposes the one beneath.
        for(Deck deck:plan.all(Deck.class)) {
            var at=layers.computeIfAbsent(new FloorLayer(deck.level(),deck.offsetMm()),ignored->new LinkedHashMap<>());
            var cutout=holes.getOrDefault(deck.id(),Set.of());
            for(Grid cell:deck.area().cells()) if(!cutout.contains(cell)) at.put(cell,deck);
        }
        return layers;
    }

    private static Map<Integer,Map<Grid,Deck>> storeyFloors(Map<FloorLayer,Map<Grid,Deck>> layers) {
        Map<Integer,Map<Grid,Deck>> floors=new LinkedHashMap<>();
        layers.forEach((layer,cells)->{if(layer.offsetMm()==0) floors.put(layer.level(),cells);});
        return floors;
    }

    Map<Integer,Map<Grid,Deck>> collectFloors(Blueprint plan) {
        return storeyFloors(floorLayers(plan));
    }

    public StairLayout stair(Blueprint b,Stair flight) {
        if(flight.bay()!=StairBay.TECHNICAL) return ModuleStairs.layout(s,b,flight);
        double width=s.m(flight.widthTicks()), tread=mm(flight.treadMm());
        double y=s.y(b.elevationMm(),flight.from()), rise=s.storey()/flight.risers();
        List<Step> steps=new ArrayList<>();
        List<V> samples=new ArrayList<>();
        Set<Grid> cutout=new HashSet<>();
        List<Claim> clear=new ArrayList<>();
        double before=s.radius()+.11;
        V bottom=local(flight.start(),flight.dir(),width/2,y,-before);
        int first=flight.layout()==Flight.STRAIGHT?flight.risers():flight.firstRisers();
        for(int i=1;i<first;i++) {
            double at=(i-1)*tread;
            takeStep(flight,steps,samples,cutout,clear,0,at,width,at+tread,y,y+rise*i,false,flight.dir());
        }
        double run=(first-1)*tread;
        V top;
        Box end;
        if(flight.layout()==Flight.STRAIGHT) {
            top=local(flight.start(),flight.dir(),width/2,y+s.storey(),run+before);
            end=localBox(flight.start(),flight.dir(),0,y+s.storey()-.015,run,width,y+s.storey()+.01,run+before+.27);
        } else {
            takeStep(flight,steps,samples,cutout,clear,0,run,width,run+width,y,y+rise*first,true,flight.dir());
            for(int i=first+1;i<flight.risers();i++) {
                double next=width+(i-first-1)*tread;
                takeStep(flight,steps,samples,cutout,clear,next,run,next+tread,run+width,y,y+rise*i,false,flight.dir().right());
            }
            double length=width+(flight.risers()-first-1)*tread;
            top=local(flight.start(),flight.dir(),length+before,y+s.storey(),run+width/2);
            end=localBox(flight.start(),flight.dir(),length,y+s.storey()-.015,run,length+before+.27,y+s.storey()+.01,run+width);
        }
        var lower=localBox(flight.start(),flight.dir(),0,y-.015,-before-.27,width,y+.01,0);
        samples.addFirst(bottom);samples.add(top);
        return new StairLayout(flight,List.copyOf(steps),bottom,top,lower,end,Set.copyOf(cutout),List.copyOf(samples),List.copyOf(clear));
    }

    private void takeStep(Stair f,List<Step> steps,List<V> samples,Set<Grid> cells,List<Claim> clear,
                          double x,double z,double X,double Z,double y,double height,boolean landing,Dir tangent) {
        var box=localBox(f.start(),f.dir(),x,y,z,X,height,Z);
        var middle=local(f.start(),f.dir(),(x+X)/2,height,(z+Z)/2);
        steps.add(new Step(box,middle,landing,tangent));
        samples.add(middle);
        Box room=new Box(box.x0,height,box.z0,box.x1,height+mm(s.bodyHeightMm())+.08,box.z1);
        clear.add(new Claim(f.id(),room,"headroom"));
        int a=s.cell(box.x0+EPS), b=s.cell(box.x1-EPS), c=s.cell(box.z0+EPS), d=s.cell(box.z1-EPS);
        for(int xx=a;xx<=b;xx++) for(int zz=c;zz<=d;zz++) cells.add(new Grid(xx,zz));
    }

    private void stairRails(List<Body> bodies,StairLayout layout) {
        for(Step step:layout.steps) {
            if(step.landing) {
                if(layout.stair.bay()==StairBay.TECHNICAL) landingRails(bodies,layout.stair,step.solid.y1());
                else ModuleStairs.landingRails(s,bodies,layout.stair,step);
                continue;
            }
            Box b=step.solid;
            double r=.024, y=b.y1+.86;
            // Put handrails on the outer 5 cm of the march. Their supports land on actual treads.
            if(step.tangent.z!=0) {
                railPair(bodies,layout.stair.id(),b.x0+.025,b.x1-.025,b.z0,b.z1,b.y1,y,r,false);
            } else {
                railPair(bodies,layout.stair.id(),b.z0+.025,b.z1-.025,b.x0,b.x1,b.y1,y,r,true);
            }
        }
    }

    private void landingRails(List<Body> bodies,Stair stair,double feet) {
        double width=s.m(stair.widthTicks()),run=(stair.firstRisers()-1)*mm(stair.treadMm());
        double rail=.072,far=run+width,top=feet+.94;
        // Incoming and outgoing faces stay open. The other two edges have supported posts.
        bodies.add(new Body(stair.id(),Function.RAIL,localBox(stair.start(),stair.dir(),0,top-.065,run,
            rail,top,far),false));
        bodies.add(new Body(stair.id(),Function.RAIL,localBox(stair.start(),stair.dir(),rail,top-.065,far-rail,
            width,top,far),false));
        for(double at:new double[]{.08,width*.5,width-.08}) {
            bodies.add(new Body(stair.id(),Function.RAIL,localBox(stair.start(),stair.dir(),0,feet,run+at-.025,
                rail,top-.065,run+at+.025),false));
            bodies.add(new Body(stair.id(),Function.RAIL,localBox(stair.start(),stair.dir(),at-.025,feet,far-rail,
                at+.025,top-.065,far),false));
        }
    }

    private static void railPair(List<Body> bodies,String id,double a,double b,double start,double end,double foot,double y,
                                 double r,boolean xAxis) {
        for(double side:new double[]{a,b}) {
            Box hand=xAxis?new Box(start,y,side-r,end,y+.065,side+r):new Box(side-r,y,start,side+r,y+.065,end);
            Box post=xAxis?new Box(start+.05,foot,side-r,start+.10,y,side+r):new Box(side-r,foot,start+.05,side+r,y,start+.10);
            bodies.add(new Body(id,Function.RAIL,hand,false));
            bodies.add(new Body(id,Function.RAIL,post,false));
        }
    }

    private void rails(List<Body> bodies,Rail rail,double y) {
        var e=rail.edge(); double x=s.m(e.a().x()), z=s.m(e.a().z()), r=.035;
        var end=e.b();
        bodies.add(new Body(rail.id(),Function.RAIL,new Box(x-r,y+.94,z-r,s.m(end.x())+r,y+1.02,s.m(end.z())+r),false));
        // A continuous collision strip reserves the vertical guard plane.
        for(int i=0;i<=e.length();i++) {
            Grid p=e.at(i);
            x=s.m(p.x());z=s.m(p.z());
            bodies.add(new Body(rail.id(),Function.RAIL,new Box(x-r,y,z-r,x+r,y+.94,z+r),false));
        }
    }

    private void exterior(Blueprint plan,Access access,List<Body> bodies,List<Plane> planes,List<Claim> claims) {
        Deck deck=plan.get(access.deck(),Deck.class);
        Wall wall=plan.get(access.deck(),Wall.class);
        double width=s.m(access.widthTicks()), length=s.m(access.lengthTicks());
        V toe=local(access.start(),access.up(),width/2,0,0);
        double floor=deck!=null?s.y(plan.elevationMm(),deck.level())+mm(deck.offsetMm()):s.y(plan.elevationMm(),wall.level())+wall.top(s);
        double low=ground.height(toe.x,toe.z);
        Box b=localBox(access.start(),access.up(),0,low,0,width,floor,length);
        if(access.ramp()) planes.add(new Plane(access.id(),b.x0,b.z0,b.x1,b.z1,low-.10,.10,access.up(),floor-low,RoofForm.SHED,true,access.up().x!=0?b.x0:b.z0,access.up().x!=0?b.x1:b.z1));
        else {
            int steps=Math.max(1,(int)Math.ceil((floor-low)/.19));
            for(int i=0;i<steps;i++) {
                double h=low+(floor-low)*(i+1)/steps;
                bodies.add(new Body(access.id(),Function.ACCESS,localBox(access.start(),access.up(),0,low-.10,
                    i*length/steps,width,h,(i+1)*length/steps),true));
            }
        }
        claims.add(new Claim(access.id(),b,"outdoor access"));
    }

    private void connections(Blueprint p,List<Wall> walls,List<Body> bodies,List<Point> points) {
        for(int i=0;i<walls.size();i++) {
            Wall a=walls.get(i);
            for(int j=i+1;j<walls.size();j++) {
                Wall b=walls.get(j);
                if(a.level()!=b.level() || a.edge().alongX()==b.edge().alongX()) continue;
                Wall horizontal=a.edge().alongX()?a:b, vertical=a.edge().alongX()?b:a;
                Grid connection=new Grid(vertical.edge().a().x(),horizontal.edge().a().z());
                if(!a.edge().has(connection) || !b.edge().has(connection)) continue;
                double x=s.m(connection.x()),z=s.m(connection.z()),y=s.y(p.elevationMm(),a.level());
                double halfX=s.halfWall(vertical.exterior()),halfZ=s.halfWall(horizontal.exterior());
                String source=horizontal.exterior()?horizontal.id():vertical.id();
                double bottom=y+Math.max(a.base(),b.base()), top=y+Math.min(a.top(s),b.top(s));
                if(top-bottom<=EPS) continue;
                bodies.add(new Body(source,Function.WALL,new Box(x-halfX,bottom,z-halfZ,x+halfX,top,z+halfZ),false));
                points.add(new Point(source,new V(x,y,z)));
            }
        }
    }

    private void wallBox(List<Body> bodies,Wall w,double axis,double half,double a,double y,double b,double Y) {
        if(b-a<=EPS || Y-y<=EPS) return;
        Box volume=w.edge().alongX()?new Box(a,y,axis-half,b,Y,axis+half):new Box(axis-half,y,a,axis+half,Y,b);
        bodies.add(new Body(w.id(),Function.WALL,volume,false));
    }

    private static boolean overlap(int a,int b,int x,int y) { return Math.min(b,y)>Math.max(a,x); }
    private double axis(Wall w) { return s.m(w.edge().alongX()?w.edge().a().z():w.edge().a().x()); }
    private double coordinate(Wall w,Grid p) { return s.m(w.edge().alongX()?p.x():p.z()); }
    private static V point(Wall w,double u,double y,double axis) { return w.edge().alongX()?new V(u,y,axis):new V(axis,y,u); }

    V local(Grid anchor,Dir dir,double across,double y,double forward) {
        Dir right=dir.right();
        return new V(s.m(anchor.x())+right.x*across+dir.x*forward,y,s.m(anchor.z())+right.z*across+dir.z*forward);
    }

    Box localBox(Grid anchor,Dir dir,double x,double y,double z,double X,double Y,double Z) {
        V a=local(anchor,dir,x,y,z), b=local(anchor,dir,X,Y,Z);
        return new Box(Math.min(a.x,b.x),y,Math.min(a.z,b.z),Math.max(a.x,b.x),Y,Math.max(a.z,b.z));
    }

    Box box(Area a,double y,double Y) { return new Box(s.m(a.x()),y,s.m(a.z()),s.m(a.east()),Y,s.m(a.south())); }

    static List<Area> merge(Set<Grid> cells) {
        var remain=new HashSet<>(cells);
        List<Area> result=new ArrayList<>();
        for(Grid g:cells.stream().sorted(Comparator.comparingInt(Grid::z).thenComparingInt(Grid::x)).toList()) {
            if(!remain.contains(g)) continue;
            int width=1, depth=1;
            while(remain.contains(g.add(width,0))) width++;
            while(true) {
                boolean full=true;
                for(int dx=0;dx<width;dx++) if(!remain.contains(g.add(dx,depth))) { full=false;break; }
                if(!full) break;
                depth++;
            }
            Area area=new Area(g.x(),g.z(),width,depth);
            remain.removeAll(area.cells());
            result.add(area);
        }
        return result;
    }
}
