package village.building.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static village.building.core.BuildingStandard.mm;
import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;
import village.building.core.Construction.Void;

public final class CoreValidator {
    public record Issue(String code,String element,String other,String message) {}
    public record Result(List<Issue> issues,World world) {
        public boolean valid() { return issues.isEmpty(); }
        public void requireValid() { if(!valid()) throw new IllegalArgumentException(issues.getFirst().toString()); }
    }
    private final BuildingStandard s;
    private final CoreGeometry geometry;
    private final boolean freeBuilding;
    private final int coordinateLimit;

    public CoreValidator(BuildingStandard standard,Ground ground) {
        this(standard,ground,false);
    }
    CoreValidator(BuildingStandard standard,Ground ground,boolean freeBuilding) {
        this.s=standard;this.freeBuilding=freeBuilding;geometry=new CoreGeometry(standard,ground);
        coordinateLimit=freeBuilding?standard.tick(1000):standard.limitTicks();
    }

    public Result inspect(Blueprint p,boolean ready) {
        List<Issue> result=new ArrayList<>();
        basic(p,result);
        if(!result.isEmpty()) return new Result(List.copyOf(result),null);
        World world=geometry.derive(p,freeBuilding);
        if(freeBuilding) return new Result(List.of(),world);
        support(p,world,result);
        openings(p,world,result);
        stairways(p,world,result);
        roofing(p,result);
        panels(p,result);
        PlaySupport.verify(s,p,result);
        if(ready) reachability(p,world,result);
        return new Result(List.copyOf(result),world);
    }

    private static void issue(List<Issue> out,String code,String id,String other,String text) {
        out.add(new Issue(code,id,other,text));
    }

    private void basic(Blueprint plan,List<Issue> out) {
        if(plan.elements().size()>2048 || Math.abs((long)plan.elevationMm())>30000 || plan.graphics().size()>8) {
            issue(out,"SIZE",plan.id(),"","Blueprint exceeds the lab limits");return;
        }
        Map<Integer,Level> levels=new HashMap<>();
        Map<Grid,String> foot=new HashMap<>();
        Map<Integer,Map<Grid,String>> decks=new HashMap<>();
        Map<Integer,Map<Edge,List<Wall>>> borders=new HashMap<>();
        for(var e:plan.elements().entrySet()) {
            String id=e.getKey();
            Element element=e.getValue();
            if(element==null || !id.equals(element.id()) || !id.matches("[A-Za-z0-9._:-]{1,72}")) {
                issue(out,"ID",id,"","Invalid component identifier");continue;
            }
            for(String dependency:element.depends())
                if(dependency.equals(id) || !plan.elements().containsKey(dependency))
                    issue(out,"DEPENDENCY",id,dependency,"Component requires its attachment");
            switch(element) {
                case Level l -> {
                    if(!level(l.number()) || levels.putIfAbsent(l.number(),l)!=null)
                        issue(out,"LEVEL",id,"","Repeated or invalid level");
                }
                case Wall w -> {
                    if(!level(w.level()) || !edge(w.edge()) || w.heightMm()<0 || w.baseMm()<0 || w.top(s)>s.clear()+EPS || w.height(s)<=EPS) { issue(out,"EDGE",id,"","Wall needs a nonempty grid edge");break; }
                    if(freeBuilding) break;
                    var used=borders.computeIfAbsent(w.level(),ignored->new HashMap<>());
                    for(int i=0;i<w.edge().length();i++) {
                        Edge tick=new Edge(w.edge().at(i),w.edge().at(i+1));
                        var spans=used.computeIfAbsent(tick,ignored->new ArrayList<>());
                        Wall other=spans.stream().filter(q->Math.min(q.top(s),w.top(s))>Math.max(q.base(),w.base())+EPS)
                            .findFirst().orElse(null);
                        if(other!=null) { issue(out,"EDGE_OCCUPIED",id,other.id(),"Wall overlaps an occupied edge");break; }
                        spans.add(w);
                    }
                }
                case Opening o -> {
                    Wall w=plan.get(o.wall(),Wall.class);
                    boolean doorway=o.passage();
                    int minW=o.kind()==Hole.GARAGE?s.garageWidthTicks():doorway?s.doorWidthTicks():1;
                    int minY=o.kind()==Hole.GARAGE?s.garageHeightMm():doorway?s.doorHeightMm():200;
                    if(w==null || o.along()<0 || (o.along()<1 && w.edge().length()!=3) || o.width()<minW || (long)o.along()+o.width()>w.edge().length()-(w.edge().length()==3?0:1)
                        || o.sillMm()<0 || (long)o.sillMm()+o.heightMm()>Math.round(w.height(s)*1000)-120 || o.heightMm()<minY
                        || Math.abs((long)o.mountMm())>=s.halfWall(w.exterior())*1000
                        || Math.abs(o.inward())!=1 || o.kind()==null || o.motion()==null || doorway && o.sillMm()!=0
                        || doorway && w.baseMm()>0
                        || o.kind()==Hole.DOOR && o.motion()!=Motion.HINGE_LEFT && o.motion()!=Motion.HINGE_RIGHT
                        || o.kind()==Hole.GARAGE && o.motion()!=Motion.LIFT || !doorway && o.motion()!=Motion.NONE)
                        issue(out,"APERTURE_SIZE",id,o.wall(),"Opening or mount does not fit its wall");
                }
                case Insert i -> {
                    Opening o=plan.get(i.opening(),Opening.class);
                    if(o==null || !ArtContract.compatible(s,o,plan.get(o.wall(),Wall.class),i.asset()))
                        issue(out,"ASSET_FIT",id,i.opening(),"Insert width, height, depth or motion is incompatible");
                }
                case Deck d -> {
                    if(!level(d.level()) || d.use()==null || !area(d.area()) || d.offsetMm()>0 || d.offsetMm()<=-s.storey()*1000) {
                        issue(out,"DECK",id,"","Invalid floor coverage");break;
                    }
                    if(freeBuilding) break;
                    if(d.offsetMm()!=0) {
                        for(Deck other:plan.all(Deck.class)) if(!other.id().equals(id) && other.level()==d.level()
                            && other.offsetMm()==d.offsetMm() && d.area().cells().stream().anyMatch(other.area()::contains)) {
                            issue(out,"CELL_OCCUPIED",id,other.id(),"Two slabs occupy the same cell");break;
                        }
                        break;
                    }
                    var used=decks.computeIfAbsent(d.level(),ignored->new HashMap<>());
                    for(Grid cell:d.area().cells()) {
                        String other=used.putIfAbsent(cell,id);
                        if(other!=null) { issue(out,"CELL_OCCUPIED",id,other,"Two slabs occupy the same cell");break; }
                    }
                }
                case Void v -> {
                    Deck d=plan.get(v.deck(),Deck.class);
                    if(!area(v.area()) || d==null || d.level()==0 || !d.area().encloses(new Grid(v.area().x(),v.area().z()))
                        || !d.area().encloses(new Grid(v.area().east(),v.area().south())))
                        issue(out,"VOID_HOST",id,v.deck(),"A void must stay inside its upper slab");
                }
                case Foundation f -> {
                    if(!area(f.area())) { issue(out,"FOUNDATION",id,"","Invalid foundation cells");break; }
                    if(freeBuilding) break;
                    for(Grid cell:f.area().cells()) {
                        String other=foot.putIfAbsent(cell,id);
                        if(other!=null) { issue(out,"FOUNDATION_OVERLAP",id,other,"Two foundations occupy one cell");break; }
                        double floor=s.y(plan.elevationMm(),0), low=geometry.foundationBottom(cell);
                        if(!Double.isFinite(low) || floor-low>mm(s.maxFoundationMm())+EPS) {
                            issue(out,"FOUNDATION_DEPTH",id,"","Ground exceeds the support depth");break;
                        }
                        if(geometry.foundationTop(cell)>floor+.01) {
                            issue(out,"GROUND_INTRUSION",id,"","Raise the floor; existing ground enters the room");break;
                        }
                    }
                }
                case Stair st -> {
                    boolean mini=st.bay()==StairBay.MINI;
                    double rise=mm(ModuleStairs.riseMm(s,st.bay()))/st.risers();
                    int height=st.from()*s.storeyMm()+st.offsetMm();
                    if(!level(st.from()) || height<0 || height+ModuleStairs.riseMm(s,st.bay())>s.maxLevel()*s.storeyMm()
                        || st.offsetMm()>0 || st.offsetMm()<=-s.storeyMm() || !mini && st.offsetMm()!=0
                        || !node(st.start()) || st.dir()==null || st.layout()==null
                        || st.widthTicks()<3 || st.widthTicks()>8 || st.risers()<(mini?8:12) || st.risers()>24
                        || st.treadMm()<210 || st.treadMm()>400 || rise>mm(s.stepMm()) || st.bay()==null
                        || st.bay()!=StairBay.TECHNICAL && (!PlayCatalog.onGrid(s,st.start())
                            || !area(ModuleStairs.footprint(s,st.start(),st.dir(),st.bay()))
                            || !st.equals(ModuleStairs.definition(s,st.id(),st.from(),st.start(),st.dir(),st.bay(),st.offsetMm())))
                        || st.layout()==Flight.TURN_RIGHT && (st.firstRisers()<4 || st.firstRisers()>st.risers()-4))
                        issue(out,"STAIR_SIZE",id,"","Stair width, rise or flight length is outside the standard");
                }
                case Column c -> {
                    if(!node(c.at()) || !level(c.level()) || c.heightMm()<0 || c.height(s)>s.clear()+EPS
                        || plan.get(c.support(),Deck.class)==null)
                        issue(out,"COLUMN_HOST",id,c.support(),"Column needs a supporting deck");
                }
                case Rail r -> {
                    if(!level(r.level()) || !edge(r.edge()) || plan.get(r.support(),Deck.class)==null)
                        issue(out,"RAIL_HOST",id,r.support(),"Guard needs a deck edge");
                }
                case Roof r -> {
                    if(!level(r.level()) || !area(r.area()) || r.form()==null || r.uphill()==null
                        || r.riseMm()<0 || r.riseMm()>4500 || r.liftMm()<0 || r.liftMm()>4500
                        || r.liftMm()!=0 && r.form()!=RoofForm.GABLE || r.overhangMm()<0 || r.overhangMm()>500
                        || r.thicknessMm()<100 || r.thicknessMm()>450
                        || r.form()==RoofForm.FLAT && r.riseMm()!=0
                        || r.form()!=RoofForm.FLAT && r.riseMm()<180)
                        issue(out,"ROOF_SIZE",id,"","Invalid roof section profile");
                }
                case GablePanel panel -> {
                    Roof roof=plan.get(panel.roof(),Roof.class);
                    Wall wall=plan.get(panel.wall(),Wall.class);
                    Edge seat=RoofProfiles.panelEdge(s,wall,roof);
                    if(seat==null || !seat.equals(panel.edge()) || RoofProfiles.panelHeight(roof,seat)<1)
                        issue(out,"GABLE_SEAT",id,panel.wall(),"Panel needs a matching roof end above a full wall");
                }
                case Access a -> {
                    if(!node(a.start()) || a.up()==null || a.widthTicks()<2 || a.widthTicks()>12 || a.lengthTicks()<2
                        || a.lengthTicks()>16 || plan.get(a.deck(),Deck.class)==null && plan.get(a.deck(),Wall.class)==null)
                        issue(out,"ACCESS_HOST",id,a.deck(),"Outdoor access requires a deck and sufficient width");
                }
                case Piece q -> {
                    if(!level(q.level()) || !node(q.anchor()) || q.direction()==null || q.definition()==null || q.mount()==null
                        || q.owned().stream().anyMatch(k->plan.elements().get(k) instanceof Piece)
                        || q.owned().isEmpty() && q.mount().isEmpty())
                        issue(out,"PIECE_DATA",id,"","Invalid installed module metadata");
                }
                case Addition a -> {
                    if(a.structure().isEmpty() || a.type()==null || a.structure().stream().anyMatch(x->plan.elements().get(x) instanceof Addition))
                        issue(out,"ADDITION_HOST",id,"","An annex must name its construction elements");
                }
            }
        }
        for(var e:plan.elements().values()) {
            int level=whichLevel(e);
            if(level>=0 && !levels.containsKey(level)) issue(out,"LEVEL_MISSING",e.id(),"","Create its level first");
        }
        for(Paint paint:plan.paint().values()) {
            Element part=plan.elements().get(paint.element());
            if(part==null || !ArtContract.slots(part).contains(paint.slot()))
                issue(out,"PAINT_SLOT",paint.element(),"","Surface slot does not exist on this component");
        }
        for(var group:plan.all(Opening.class).stream().collect(java.util.stream.Collectors.groupingBy(Opening::wall)).values()) {
            var ordered=group.stream().sorted(java.util.Comparator.comparingInt(Opening::along)).toList();
            for(int i=1;i<ordered.size();i++) {
                Opening a=ordered.get(i-1),b=ordered.get(i);
                if((long)a.along()+a.width()>=b.along()) issue(out,"OPENING_OVERLAP",b.id(),a.id(),"Openings need a solid pier between them");
            }
        }
        var inserts=new HashSet<String>();
        for(Insert insert:plan.all(Insert.class)) if(!inserts.add(insert.opening()))
            issue(out,"INSERT_OCCUPIED",insert.id(),insert.opening(),"Opening already has an insert");
    }

    private int whichLevel(Element e) {
        return switch(e) {
            case Wall w -> w.level(); case Deck d -> d.level(); case Stair t -> t.from(); case Roof r -> r.level();
            case Rail r -> r.level(); case Column c -> c.level(); default -> -1;
        };
    }

    private boolean level(int floor) { return floor>=0 && floor<=s.maxLevel(); }
    private boolean node(Grid p) { return p!=null && Math.abs((long)p.x())<=coordinateLimit && Math.abs((long)p.z())<=coordinateLimit; }
    private boolean edge(Edge e) { return e!=null && node(e.a()) && node(e.b()) && e.orthogonal(); }
    private boolean area(Area a) {
        return a!=null && a.w()>0 && a.d()>0 && (long)a.w()*a.d()<=4800 && node(new Grid(a.x(),a.z()))
            && Math.abs((long)a.x()+a.w())<=coordinateLimit && Math.abs((long)a.z()+a.d())<=coordinateLimit;
    }

    private void support(Blueprint p,World world,List<Issue> out) {
        Set<Grid> foundations=new HashSet<>();
        for(Foundation root:p.all(Foundation.class)) foundations.addAll(root.area().cells());
        Map<Integer,Map<Grid,Deck>> nominal=geometry.collectFloors(p);
        for(var level:world.floors().entrySet()) {
            int floor=level.getKey();
            Map<Grid,Deck> below=world.floors().getOrDefault(floor-1,Map.of());
            Set<String> seen=new HashSet<>();
            level.getValue().forEach((cell,deck)->{
                if(seen.contains(deck.id())) return;
                boolean supported=floor==0?foundations.contains(cell):below.containsKey(cell);
                if(!supported && floor>0 && deck.use()==DeckUse.BALCONY) {
                    for(int i=1;i<=s.cantileverTicks();i++)
                        for(var d:Dir.values()) if(below.containsKey(cell.add(i*d.x,i*d.z))) supported=true;
                }
                if(!supported) {
                    issue(out,"DECK_SUPPORT",deck.id(),"","Slab cell "+cell+" has no support below");seen.add(deck.id());
                }
            });
        }
        for(Wall wall:p.all(Wall.class)) {
            var cells=nominal.getOrDefault(wall.level(),Map.of());
            for(int i=0;i<wall.edge().length();i++) {
                if(wall.baseMm()>0) {
                    Grid a=wall.edge().at(i),b=wall.edge().at(i+1);
                    boolean bearing=p.all(Wall.class).stream().anyMatch(w->w.level()==wall.level() && w!=wall
                        && w.edge().alongX()==wall.edge().alongX() && w.edge().has(a) && w.edge().has(b)
                        && Math.abs(w.top(s)-wall.base())<=EPS);
                    if(!bearing) {issue(out,"WALL_STACK",wall.id(),"","Upper wall needs a wall under its full edge");break;}
                    continue;
                }
                Grid t=wall.edge().at(i), other=wall.edge().alongX()?t.add(0,-1):t.add(-1,0);
                boolean a=cells.containsKey(t), b=cells.containsKey(other);
                if(wall.exterior()? !a && !b : !a || !b) {
                    issue(out,"WALL_SUPPORT",wall.id(),"","Wall requires floor along its grid edge");break;
                }
            }
        }
        for(Column c:p.all(Column.class)) {
            Deck deck=p.get(c.support(),Deck.class);
            if(deck.level()!=c.level() || !deck.area().encloses(c.at()))
                issue(out,"COLUMN_HOST",c.id(),deck.id(),"Column must stand on its deck");
        }
        for(Rail rail:p.all(Rail.class)) {
            Deck deck=p.get(rail.support(),Deck.class);
            Edge e=rail.edge();Area a=deck.area();
            boolean boundary=e.alongX()?(e.a().z()==a.z() || e.a().z()==a.south()):(e.a().x()==a.x() || e.a().x()==a.east());
            if(deck.level()!=rail.level() || !boundary || !a.encloses(e.a()) || !a.encloses(e.b()))
                issue(out,"RAIL_HOST",rail.id(),deck.id(),"Guard must follow its supporting deck edge");
        }
        for(Access a:p.all(Access.class)) {
            Deck host=p.get(a.deck(),Deck.class);
            if(host==null) continue;
            var to=a.start().add(a.up().x*a.lengthTicks(),a.up().z*a.lengthTicks());
            Dir right=a.up().right();
            var other=to.add(right.x*a.widthTicks(),right.z*a.widthTicks());
            if(!host.area().encloses(to) || !host.area().encloses(other)) {
                issue(out,"ACCESS_END",a.id(),host.id(),"Access does not terminate at the deck");continue;
            }
            double d=s.y(p.elevationMm(),host.level())-world.ground().height(s.m(a.start().x()),s.m(a.start().z()));
            if(d<0 || d>s.m(a.lengthTicks())*(a.ramp()?.33:.70))
                issue(out,"ACCESS_SLOPE",a.id(),host.id(),"Outdoor slope exceeds the walking limit");
        }
    }

    private void openings(Blueprint p,World world,List<Issue> out) {
        for(Portal portal:world.portals()) {
            Opening opening=portal.opening();
            for(Wall joining:p.all(Wall.class)) {
                Wall host=portal.wall();
                if(joining.level()!=host.level() || joining.edge().alongX()==host.edge().alongX()) continue;
                double y=s.y(p.elevationMm(),joining.level());
                if(y+joining.top(s)<=portal.bottom() || y+joining.base()>=portal.top()) continue;
                Grid cross=host.edge().alongX()?new Grid(joining.edge().a().x(),host.edge().a().z())
                    :new Grid(host.edge().a().x(),joining.edge().a().z());
                if(!host.edge().has(cross) || !joining.edge().has(cross)) continue;
                double u=s.m(host.edge().alongX()?cross.x():cross.z()), r=s.halfWall(joining.exterior());
                if(u+r>portal.start()+EPS && u-r<portal.end()-EPS)
                    issue(out,"OPENING_JUNCTION",opening.id(),joining.id(),"Wall junction occupies an opening");
            }
            if(!opening.passage()) continue;
            Box approach=portal.hall(.045,portal.half()+.66);
            for(Body b:world.bodies()) {
                if(b.id().equals(portal.wall().id()) || b.function()==Function.SLAB || b.function()==Function.FOOTING
                    || b.function()==Function.ACCESS) continue;
                if(approach.overlaps(b.box())) {
                    issue(out,"DOOR_APPROACH",opening.id(),b.id(),"Door approach collides with construction");break;
                }
            }
            boolean inside=false,outside=false;
            double u=(portal.start()+portal.end())/2;
            for(int dir:new int[]{-1,1}) {
                V q=portal.point(u,portal.bottom(),dir*(portal.half()+.41));
                Deck deck=world.floors().getOrDefault(portal.wall().level(),Map.of()).get(new Grid(s.cell(q.x()),s.cell(q.z())));
                if(deck!=null) inside=true;
                else if(portal.wall().exterior() && portal.wall().level()==0) outside=true;
                else issue(out,"DOOR_FLOOR",opening.id(),portal.wall().id(),"Door needs a floor on both interior sides");
            }
            if(!inside) issue(out,"DOOR_FLOOR",opening.id(),portal.wall().id(),"Door has no reachable inside approach");
            if(outside && portal.wall().level()==0) {
                for(int dir:new int[]{-1,1}) {
                    V q=portal.point(u,portal.bottom(),dir*(portal.half()+.41));
                    if(world.floors().getOrDefault(0,Map.of()).containsKey(new Grid(s.cell(q.x()),s.cell(q.z())))) continue;
                    double ground=world.ground().height(q.x(),q.z());
                    if(portal.bottom()-ground>mm(s.stepMm())+.01) {
                        var outsideWorld=new CorePhysics(s,world);
                        double t=outsideWorld.floor(q.x(),q.z(),portal.bottom());
                        if(portal.bottom()-t>mm(s.stepMm())+.01)
                            issue(out,"DOOR_DROP",opening.id(),portal.wall().id(),"Raised exterior entrance needs steps or a ramp");
                    }
                }
            }
            if(opening.leaf()) sweep(portal,world,out);
        }
    }

    private void sweep(Portal portal,World world,List<Issue> out) {
        Motion motion=portal.opening().motion();
        double width=portal.end()-portal.start()-.036;
        double anchor=motion==Motion.HINGE_RIGHT?portal.end()-.018:portal.start()+.018;
        double startSide=portal.opening().inward();
        double railHeight=portal.top()-.035;
        for(Body body:world.bodies()) {
            var box=body.box();
            if(body.id().equals(portal.wall().id()) || body.function()==Function.SLAB || body.function()==Function.FOOTING
                || body.function()==Function.ACCESS || box.y1()<=portal.bottom()+.025 || box.y0()>=railHeight) continue;
            // A quarter-circle swept by leaf samples. Both angular and radial spacing are below 8 cm.
            boolean collision=false;
            double u0=portal.alongX()?box.x0():box.z0(),u1=portal.alongX()?box.x1():box.z1();
            double norm0=(portal.alongX()?box.z0():box.x0())-portal.plane();
            double norm1=(portal.alongX()?box.z1():box.x1())-portal.plane();
            if(motion==Motion.LIFT) {
                collision=u1>portal.start() && u0<portal.end()
                    && (startSide>0?norm0<portal.top()-portal.bottom() && norm1>0:norm1>portal.bottom()-portal.top() && norm0<0)
                    && box.y1()>portal.top()-.18;
            } else {
                int sign=motion==Motion.HINGE_RIGHT?-1:1;
                // Compute the minimum distance to the intersection of the body and the swept quadrant.
                double a=sign>0?u0-anchor:anchor-u1, b=sign>0?u1-anchor:anchor-u0;
                double c=startSide>0?norm0-portal.half():-norm1-portal.half();
                double d=startSide>0?norm1-portal.half():-norm0-portal.half();
                collision=b>.018 && d>.018 && Math.hypot(Math.max(0,a),Math.max(0,c))<width+.015;
            }
            if(collision) { issue(out,"DOOR_SWING",portal.opening().id(),body.id(),"Moving leaf would hit a reserved volume");return; }
        }
    }

    private void stairways(Blueprint p,World world,List<Issue> out) {
        var physics=new CorePhysics(s,world);
        Map<Integer,Map<Grid,String>> occupied=new HashMap<>();
        for(var layout:world.stairs().values()) {
            Stair stair=layout.stair(); String id=stair.id();
            if(stair.bay()!=StairBay.TECHNICAL) {
                Area bay=ModuleStairs.footprint(s,stair.start(),stair.dir(),stair.bay());
                var area=occupied.computeIfAbsent(stair.from()*s.storeyMm()+stair.offsetMm(),unused->new HashMap<>());
                for(Grid cell:bay.cells()) {
                    String other=area.putIfAbsent(cell,id);
                    if(other!=null) {issue(out,"STAIR_BAY",id,other,"Stair module footprint is occupied");break;}
                }
            }
            var lower=world.floors().getOrDefault(stair.from(),Map.of());
            boolean supported=stair.offsetMm()==0 && layout.supportCells().stream().anyMatch(lower::containsKey);
            if(!supported && stair.bay()==StairBay.MINI) {
                supported=world.bodies().stream().anyMatch(b->b.function()==Function.SLAB && Math.abs(b.box().y1()-layout.bottom().y())<EPS
                    && (b.box().overlaps(layout.lowerPad()) || layout.supportCells().stream()
                        .anyMatch(c->b.box().covers(s.m(c.x())+s.m(1)*.5,s.m(c.z())+s.m(1)*.5))));
            }
            if(!supported) { issue(out,"STAIR_SUPPORT",id,"","Place the stair on a floor");continue; }
            for(Claim volume:layout.clear()) {
                for(Body b:world.bodies()) {
                    if(b.id().equals(id)) continue;
                    if(b.box().overlaps(volume.box()) && b.box().y1()>volume.box().y0()+.014) {
                        issue(out,"STAIR_HEADROOM",id,b.id(),b.function()==Function.SLAB
                            ? "Stair clearance blocked by a slab; leave a separate opening"
                            : "Construction crosses the stairway clearance");
                        break;
                    }
                }
            }
            for(V node:layout.samples()) if (!physics.fits(node,id,false)) {
                issue(out,"STAIR_ROUTE",id,"","Character does not fit along the stair path");break;
            }
        }
    }

    private void panels(Blueprint p,List<Issue> out) {
        var list=p.all(GablePanel.class);
        for(int i=0;i<list.size();i++) for(int j=i+1;j<list.size();j++) {
            GablePanel a=list.get(i),b=list.get(j);
            Wall wall=p.get(a.wall(),Wall.class),other=p.get(b.wall(),Wall.class);
            if(wall.level()!=other.level() || a.edge().alongX()!=b.edge().alongX()) continue;
            var edge=a.edge();var next=b.edge();
            if((edge.alongX()?edge.a().z()==next.a().z():edge.a().x()==next.a().x())
                && Math.min(RoofProfiles.end(edge),RoofProfiles.end(next))>Math.max(RoofProfiles.start(edge),RoofProfiles.start(next)))
                issue(out,"GABLE_OCCUPIED",b.id(),a.id(),"Roof-end panel already occupies this edge");
        }
    }

    private void roofing(Blueprint plan,List<Issue> out) {
        var list=plan.all(Roof.class);
        var decks=geometry.collectFloors(plan);
        Map<Integer,Set<Grid>> footprint=new HashMap<>();
        for(Deck deck:plan.all(Deck.class)) footprint.computeIfAbsent(deck.level(),ignored->new HashSet<>()).addAll(deck.area().cells());
        for(Roof roof:list) {
            var patch=roof.area();
            if(roof.liftMm()>0 && !RoofProfiles.shoulders(roof,list)) {
                issue(out,"RIDGE_BEARING",roof.id(),"","Raised ridge needs matching high edges of supported slopes on both sides");
                continue;
            }
            boolean modular=PlaySupport.isModularRoof(plan,roof.id());
            Set<Grid> floor=footprint.getOrDefault(roof.level(),Set.of());
            // A modular roof can span an explicitly open double-height bay. PlaySupport
            // still requires bearing at the roof level from walls, columns or a supported neighbour.
            Set<Grid> lower=modular && roof.level()>0?footprint.getOrDefault(roof.level()-1,Set.of()):Set.of();
            if(Math.min(patch.w(),patch.d())>s.maxRoofSpanTicks()
                || roof.liftMm()==0 && patch.cells().stream().anyMatch(c->!floor.contains(c) && !lower.contains(c))) {
                issue(out,"ROOF_SUPPORT",roof.id(),"","Roof needs a supported floor contour below");continue;
            }
            if(patch.cells().stream().anyMatch(c->decks.getOrDefault(roof.level()+1,Map.of()).containsKey(c))) {
                issue(out,"ROOF_UPPER_FLOOR",roof.id(),"","Roof intersects the floor above");continue;
            }
            if(roof.liftMm()>0 || modular) continue;
            boolean xSlope=roof.uphill().x!=0;
            for(boolean far:new boolean[]{false,true}) {
                int coordinate=xSlope?(far?patch.east():patch.x()):(far?patch.south():patch.z());
                int lo=xSlope?patch.z():patch.x(), hi=xSlope?patch.south():patch.east();
                int bearing=0;
                for(int i=lo;i<hi;i++) {
                    Grid g=xSlope?new Grid(coordinate,i):new Grid(i,coordinate);
                    boolean wall=plan.all(Wall.class).stream().anyMatch(w->w.level()==roof.level() && w.top(s)>=s.clear()-EPS && w.edge().alongX()!=xSlope
                        && w.edge().has(g) && w.edge().has(xSlope?g.add(0,1):g.add(1,0)));
                    boolean join=list.stream().anyMatch(r->r!=roof && r.level()==roof.level()
                        && (xSlope?(far?r.area().x():r.area().east()):(far?r.area().z():r.area().south()))==coordinate
                        && r.area().encloses(g) && r.area().encloses(xSlope?g.add(0,1):g.add(1,0)));
                    if(wall || join) bearing++;
                }
                long pillars=plan.all(Column.class).stream().filter(c->c.level()==roof.level()
                    && (xSlope?c.at().x():c.at().z())==coordinate && patch.encloses(c.at())).count();
                if(bearing<(hi-lo)*.65 && pillars<2)
                    issue(out,"ROOF_BEARING",roof.id(),"","Roof edge has insufficient bearing");
            }
        }
        for(int i=0;i<list.size();i++) for(int j=i+1;j<list.size();j++) {
            var a=list.get(i);var b=list.get(j);
            if(a.level()!=b.level()) continue;
            var x=a.area();var y=b.area();
            int left=Math.max(x.x(),y.x()), right=Math.min(x.east(),y.east());
            int back=Math.max(x.z(),y.z()), front=Math.min(x.south(),y.south());
            if(right>left && front>back) issue(out,"ROOF_OVERLAP",a.id(),b.id(),"Two roof sections occupy the same plan area");
            Edge seam=RoofProfiles.sharedEdge(x,y);
            if(seam!=null && !RoofProfiles.match(a,b,seam))
                issue(out,"ROOF_SEAM",a.id(),b.id(),"Roof edges meet at different elevations");
        }
    }

    private record Cell(int floor,Grid at) {}
    private void reachability(Blueprint p,World w,List<Issue> out) {
        Set<Cell> visited=new HashSet<>();
        var visits=new ArrayDeque<Cell>();
        Map<Integer,Set<Edge>> walls=new HashMap<>();
        for(Wall wall:p.all(Wall.class)) {
            var map=walls.computeIfAbsent(wall.level(),ignored->new HashSet<>());
            for(int i=0;i<wall.edge().length();i++) map.add(new Edge(wall.edge().at(i),wall.edge().at(i+1)));
        }
        for(Portal portal:w.portals()) {
            var o=portal.opening();var wall=portal.wall();
            if(!o.passage()) continue;
            Set<Edge> edges=walls.get(wall.level());
            for(int i=o.along();i<o.along()+o.width();i++) {
                Grid a=wall.edge().at(i),b=wall.edge().at(i+1);
                edges.remove(new Edge(a,b));
                if(!wall.exterior() || wall.level()!=0) continue;
                Grid other=wall.edge().alongX()?a.add(0,-1):a.add(-1,0);
                var deck=w.floors().getOrDefault(0,Map.of());
                if(deck.containsKey(a)!=deck.containsKey(other)) visits.add(new Cell(0,deck.containsKey(a)?a:other));
            }
        }
        Map<Cell,Cell> flights=new HashMap<>();
        for(var r:w.stairs().values()) {
            if(r.stair().bay()==StairBay.MINI) continue;
            var a=new Cell(r.stair().from(),new Grid(s.cell(r.bottom().x()),s.cell(r.bottom().z())));
            var b=new Cell(r.stair().from()+1,new Grid(s.cell(r.top().x()),s.cell(r.top().z())));
            flights.put(a,b);flights.put(b,a);
        }
        while(!visits.isEmpty()) {
            Cell cell=visits.removeFirst();
            if(!w.floors().getOrDefault(cell.floor,Map.of()).containsKey(cell.at) || !visited.add(cell)) continue;
            Grid g=cell.at;
            List<Edge> boundaries=List.of(new Edge(g,g.add(1,0)),new Edge(g.add(1,0),g.add(1,1)),
                new Edge(g.add(0,1),g.add(1,1)),new Edge(g,g.add(0,1)));
            for(Dir dir:Dir.values()) if(!walls.getOrDefault(cell.floor,Set.of()).contains(boundaries.get(dir.ordinal())))
                visits.add(new Cell(cell.floor,g.add(dir.x,dir.z)));
            Cell landing=flights.get(cell);
            if(landing!=null) visits.add(landing);
        }
        Set<String> reported=new HashSet<>();
        w.floors().forEach((floor,at)->at.forEach((g,deck)->{
            if(deck.use()==DeckUse.ROOM && !visited.contains(new Cell(floor,g)) && reported.add(deck.id()))
                issue(out,"ROOM_ROUTE",deck.id(),"","Room cell "+g+" cannot be reached from an exterior door");
        }));
    }
}
