package village.building.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static village.building.core.BuildingStandard.mm;
import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;
import static village.building.core.PlayCatalog.*;

final class PlayConstruction {
    record Preview(Part part,PlaySnaps.Snap snap,Command command,CoreSession.Proposal proposal,
                   List<Body> bodies,List<Plane> planes,List<Closure> panels,Portal fixture,String reason) {
        boolean allowed() {return reason.isEmpty() && proposal!=null && proposal.valid();}
    }

    private final BuildingStandard s;
    private final CoreSession session;
    private final Resources resources;
    private final boolean freeBuilding;
    private final int k;
    private long serial=1;

    PlayConstruction(BuildingStandard s,Ground ground,Blueprint initial,Resources resources) {
        this(s,ground,initial,resources,false);
    }
    PlayConstruction(BuildingStandard s,Ground ground,Blueprint initial,Resources resources,boolean freeBuilding) {
        this.s=s;this.resources=resources;this.freeBuilding=freeBuilding;k=module(s);
        session=new CoreSession(new CoreValidator(s,ground,freeBuilding),initial);
        serial=Math.max(1,initial.revision()+1);
    }
    static Blueprint empty() {
        return new Blueprint("Building plot",0,0,Map.of("level-0",new Level("level-0",0)),Map.of(),List.of());
    }
    CoreSession session() {return session;}
    Blueprint plan() {return session.plan();}
    World world() {return session.state().world();}

    Preview preview(Part type,PlaySnaps.Snap snap,V actor) { return preview(type,snap,actor,""); }

    Preview preview(Part type,PlaySnaps.Snap snap,V actor,String variantId) {
        var variant=variantId.isEmpty()?null:BuildingCatalog.installed().variant(variantId);
        if(!variantId.isEmpty() && (variant==null || !variant.type().id().equals(type.name())))
            return unavailable(type,snap,"Variant does not fit this structural type");
        if(snap==null) return new Preview(type,null,null,null,List.of(),List.of(),List.of(),null,"No compatible socket");
        var p=plan();
        while(p.elements().containsKey("piece-"+serial)) serial++;
        String id="piece-"+serial;
        var grid=snap.anchor();
        int level=snap.level();
        Area a=type.area(s,grid,snap.dir());
        List<Element> values=new ArrayList<>();
        List<String> owned=new ArrayList<>();
        Set<String> replaced=new LinkedHashSet<>();
        String mount="";
        String reason="";
        Portal fixture=null;
        if(!resources.permits(type,variant)) reason="Building resources unavailable";
        if(level>0 && p.all(Level.class).stream().noneMatch(l->l.number()==level)) {
            values.add(new Level("level-"+level,level));
        }
        if(!onGrid(s,grid) || snap.edge()!=null && (!onGrid(s,snap.edge().a()) || !onGrid(s,snap.edge().b())))
            return unavailable(type,snap,"Module must align to the 1.5 m grid");
        switch(type) {
            case FOUNDATION,HALF_FOUNDATION,SMALL_FOUNDATION -> {
                values.add(new Foundation(id+"-base",a));
                values.add(new Deck(id+"-deck",0,a,DeckUse.ROOM));
            }
            case FLOOR,HALF_FLOOR,SMALL_FLOOR -> values.add(new Deck(id+"-deck",level,a,DeckUse.ROOM,snap.offsetMm()));
            case WALL,HALF_WALL,NARROW_WALL,SMALL_WALL,WINDOW_WALL,PANORAMA_WALL,DOOR_WALL,NARROW_DOOR_WALL,GARAGE_WALL -> {
                if(snap.edge()==null || snap.edge().length()!=type.halves*half(s))
                    return unavailable(type,snap,"Wall needs a matching deck edge");
                Edge e=snap.edge();
                Grid front=e.at(e.length()/2),back=e.alongX()?front.add(0,-1):front.add(-1,0);
                var deck=world().floors().getOrDefault(level,Map.of());
                boolean exterior=!deck.containsKey(front)||!deck.containsKey(back);
                int lift=snap.offsetMm();
                int height=type.lowWall()?(lift==0?HALF_MM:(int)Math.round(s.clear()*1000)-lift):0;
                values.add(new Wall(id+"-wall",level,e,exterior,height,lift));
                Hole shape=type.aperture();
                if(shape!=null) {
                int width=shape==Hole.GARAGE?s.garageWidthTicks():shape==Hole.PANORAMA?4:s.doorWidthTicks();
                    int openingHeight=shape==Hole.WINDOW?1790:shape==Hole.PANORAMA?2200:shape==Hole.GARAGE?s.garageHeightMm():s.doorHeightMm();
                    Motion swing=shape==Hole.WINDOW || shape==Hole.PANORAMA?Motion.NONE:shape==Hole.GARAGE?Motion.LIFT:Motion.HINGE_LEFT;
                    int sign=e.alongX()?snap.dir().z:snap.dir().x;
                    values.add(new Opening(id+"-opening",id+"-wall",(e.length()-width)/2,width,
                        shape==Hole.WINDOW?780:shape==Hole.PANORAMA?260:0,openingHeight,0,shape,swing,sign==0?1:sign,false,false));
                }
            }
            case WINDOW,PANORAMA,DOOR,GATE -> {
                mount=snap.host().replaceFirst("^opening:","");
                Opening hole=p.get(mount,Opening.class);
                Hole required=type.aperture();
                if(hole==null || hole.kind()!=required) return unavailable(type,snap,"A matching opening is required");
                fixture=world().portals().stream().filter(portal->portal.opening().id().equals(hole.id())).findFirst().orElseThrow();
                var run=world().windowRun(mount);
                if(run!=null) {
                    fixture=run.span();
                    removeFittings(run.sections().stream().map(Portal::opening).toList(),hole.id(),values,replaced);
                } else if(hole.leaf()) {
                    if(!freeBuilding) return new Preview(type,snap,null,null,List.of(),List.of(),List.of(),fixture,"Opening already occupied");
                    // A portal has a single moving leaf. Refit it in the same transaction.
                    removeFittings(List.of(hole),hole.id(),values,replaced);
                }
                values.add(hole.withLeaf(true,hole.open()));
                if(type==Part.WINDOW) values.add(new Insert(id+"-frame",mount,ArtContract.WINDOW_ASSET));
            }
            case STRAIGHT,COMPACT,TURN,SWITCHBACK ->
                values.add(ModuleStairs.definition(s,id+"-stair",level,grid,snap.dir(),type.bay));
            case MINI_STAIR ->
                values.add(ModuleStairs.definition(s,id+"-stair",level,grid,snap.dir(),type.bay,snap.offsetMm()));
            case SHED,HALF_SHED,FLAT,HALF_FLAT,RIDGE -> {
                RoofForm form=type==Part.SHED || type==Part.HALF_SHED?RoofForm.SHED:type==Part.RIDGE?RoofForm.GABLE:RoofForm.FLAT;
                int run=snap.dir().x==0?a.d():a.w();
                Roof roof=new Roof(id+"-roof",level,a,form,snap.dir(),form==RoofForm.FLAT?0:1100*run/k,0,180);
                values.add(type==Part.RIDGE?RoofProfiles.ridge(roof,p.all(Roof.class)):roof);
            }
            case GABLE_PANEL -> {
                var seat=RoofProfiles.panelSeats(s,p).stream().filter(q->q.key().equals(snap.host()) && q.edge().equals(snap.edge()))
                    .findFirst().orElse(null);
                if(seat==null) return unavailable(type,snap,"Aim at the gap between a wall and a roof end");
                values.add(new GablePanel(id+"-panel",seat.wall().id(),seat.roof().id(),seat.edge()));
            }
            case COLUMN,HALF_COLUMN -> {
                if(!freeBuilding && p.all(Column.class).stream().anyMatch(c->c.level()==level && c.at().equals(grid)))
                    reason="Node already occupied";
                values.add(new Column(id+"-column",level,grid,snap.host(),type==Part.HALF_COLUMN?HALF_MM:0));
            }
            case RAIL,SHORT_RAIL -> {
                values.add(new Rail(id+"-rail",level,snap.edge(),snap.host()));
                if(freeBuilding) break;
                if(p.all(Rail.class).stream().anyMatch(r->r.level()==level && r.edge().equals(snap.edge())))
                    reason="Edge already occupied";
                var other=adjacentCell(snap.edge(),PlaySnaps.opposite(snap.dir()));
                if(world().floors().getOrDefault(level,Map.of()).containsKey(other)) reason="Guard needs an open edge";
                if(p.all(Wall.class).stream().anyMatch(w->w.level()==level &&
                    (w.edge().has(snap.edge().at(1)) || w.edge().has(snap.edge().at(snap.edge().length()-1)))))
                    reason="A wall occupies this edge";
            }
            case STEPS,RAMP -> {
                int width=k,length=type==Part.RAMP?k:half(s);
                Dir d=snap.dir(),right=d.right();
                Grid center=snap.edge().at(k/2);
                Grid start=center.add(-right.x*width/2-d.x*length,-right.z*width/2-d.z*length);
                if(!freeBuilding && p.all(Access.class).stream().anyMatch(q->q.start().equals(start))) reason="Access already occupies this edge";
                values.add(new Access(id+"-access",snap.host(),start,d,width,length,type==Part.RAMP));
            }
        }
        for(Element e:values) if(e.id().startsWith(id+"-")) owned.add(e.id());
        if(!freeBuilding && (snap.anchor().x()<-PLOT_TICKS || snap.anchor().z()<-PLOT_TICKS
            || snap.anchor().x()>PLOT_TICKS || snap.anchor().z()>PLOT_TICKS
            || snap.edge()==null && (a.east()>PLOT_TICKS || a.south()>PLOT_TICKS)
            || values.stream().anyMatch(this::outside)))
            reason="Outside the construction plot";
        values.add(new Piece(id,type.name(),level,grid,snap.dir(),owned,mount,variantId));
        var command=new Command(p.revision(),values,replaced,List.of(),null);
        var proposal=session.preview(command);
        World candidates=proposal.report().world();
        if(candidates==null) {
            // Derive an isolated ghost even when duplicate occupancy was rejected before geometry generation.
            Map<String,Element> visible=new LinkedHashMap<>();
            for(Element e:values) {
                visible.put(e.id(),e);
                if(e instanceof GablePanel panel) {
                    visible.put(panel.wall(),p.elements().get(panel.wall()));
                    visible.put(panel.roof(),p.elements().get(panel.roof()));
                }
            }
            if(type==Part.STEPS || type==Part.RAMP) {
                Element host=p.elements().get(snap.host());
                if(host!=null) visible.put(snap.host(),host);
            }
            var source=new Blueprint(p.id(),p.revision(),p.elevationMm(),visible,p.paint(),p.graphics());
            candidates=new CoreGeometry(s,world().ground()).derive(source,freeBuilding);
        }
        List<Body> bodies=candidates.bodies().stream().filter(b->owned.contains(b.id())).toList();
        List<Plane> planes=candidates.planes().stream().filter(q->owned.contains(q.id())).toList();
        if(reason.isBlank() && !proposal.valid()) {
            var issue=proposal.report().issues().stream().filter(i->i.code().equals("STAIR_HEADROOM")).findFirst()
                .orElse(proposal.report().issues().getFirst());
            reason=issue.message()+(issue.other().isBlank()?"":" ["+issue.other()+"]");
        }
        var panels=candidates.closures().stream().filter(x->owned.contains(x.id())).toList();
        return withActor(new Preview(type,snap,command,proposal,bodies,planes,panels,fixture,reason),actor);
    }

    Preview withActor(Preview pending,V actor) {
        if(freeBuilding || pending==null || !pending.allowed() || actor==null) return pending;
        double r=s.radius();
        var body=new Box(actor.x()-r,actor.y()+.015,actor.z()-r,actor.x()+r,
            actor.y()+mm(s.bodyHeightMm()),actor.z()+r);
        if(pending.bodies().stream().anyMatch(b->b.box().overlaps(body))
            || pending.planes().stream().anyMatch(sheet->intersects(sheet,body))
            || pending.panels().stream().anyMatch(panel->panel.bounds().overlaps(body))
            || pending.fixture()!=null && pending.fixture().hall(0,.035).overlaps(body))
            return new Preview(pending.part(),pending.snap(),pending.command(),pending.proposal(),pending.bodies(),
                pending.planes(),pending.panels(),pending.fixture(),"Player occupies this volume");
        return pending;
    }

    private boolean outside(Element e) {
        if(e instanceof Wall w) return w.edge().b().x()>PLOT_TICKS || w.edge().b().z()>PLOT_TICKS;
        if(e instanceof Stair t) {
            var profile=new CoreGeometry(s,world().ground()).stair(plan(),t);
            return profile.supportCells().stream().anyMatch(q->q.x()<-PLOT_TICKS || q.z()<-PLOT_TICKS ||
                q.x()>=PLOT_TICKS || q.z()>=PLOT_TICKS);
        }
        return false;
    }

    private static boolean intersects(Plane plane,Box b) {
        double x=Math.clamp((b.x0()+b.x1())/2,plane.x0(),plane.x1());
        double z=Math.clamp((b.z0()+b.z1())/2,plane.z0(),plane.z1());
        if(b.x1()<=plane.x0()||b.x0()>=plane.x1()||b.z1()<=plane.z0()||b.z0()>=plane.z1()) return false;
        double y=plane.bottom(x,z);
        return y<b.y1() && y+plane.thickness()>b.y0();
    }

    private static Grid adjacentCell(Edge e,Dir dir) {
        Grid a=e.at(1);
        return dir==Dir.NORTH?a.add(0,-1):dir==Dir.WEST?a.add(-1,0):a;
    }

    private static Preview unavailable(Part type,PlaySnaps.Snap snap,String why) {
        return new Preview(type,snap,null,null,List.of(),List.of(),List.of(),null,why);
    }

    boolean place(Preview choice) {
        if(!choice.allowed()) return false;
        Piece piece=choice.command().put().stream().filter(Piece.class::isInstance).map(Piece.class::cast).findFirst().orElseThrow();
        var variant=piece.variant().isEmpty()?null:BuildingCatalog.installed().variant(piece.variant());
        if(!resources.permits(choice.part(),variant)) return false;
        var accepted=session.apply(choice.command()).valid();
        if(accepted) serial++;
        return accepted;
    }

    Piece owner(String element) {
        for(Piece p:plan().all(Piece.class)) if(p.owned().contains(element)) return p;
        return null;
    }

    private void removeFittings(List<Opening> openings,String keepLeaf,List<Element> changes,Set<String> remove) {
        Set<String> ids=new LinkedHashSet<>();
        for(Opening opening:openings) {
            ids.add(opening.id());
            if(opening.leaf() && !opening.id().equals(keepLeaf)) changes.add(opening.withLeaf(false,false));
        }
        for(Piece piece:plan().all(Piece.class)) if(ids.contains(piece.mount())) {
            remove.add(piece.id());
            remove.addAll(piece.owned());
        }
        for(Insert insert:plan().all(Insert.class)) if(ids.contains(insert.opening())) remove.add(insert.id());
    }

    String delete(Piece piece) {
        if(piece==null) return "Aim at an installed module";
        var remove=new LinkedHashSet<>(piece.owned());remove.add(piece.id());
        for(Construction.Void hole:plan().all(Construction.Void.class))
            if(remove.contains(hole.deck())) remove.add(hole.id());
        List<Element> changes=new ArrayList<>();
        if(!piece.mount().isEmpty()) {
            WindowRun run=world().windowRun(piece.mount());
            if(run!=null) removeFittings(run.sections().stream().map(Portal::opening).toList(),"",changes,remove);
            else {
                Opening o=plan().get(piece.mount(),Opening.class);
                if(o!=null) changes.add(o.withLeaf(false,false));
            }
        }
        return apply(new Command(plan().revision(),changes,remove,List.of(),null),"Removed "+piece.definition());
    }

    String toggleBands(String id,V eye) {
        Wall wall=plan().get(id,Wall.class);
        if(wall==null || !wall.exterior()) return "Aim at an exterior wall to place facade bands";
        Edge edge=wall.edge();
        boolean alongX=edge.alongX();
        int plane=alongX?edge.a().z():edge.a().x();
        double observer=alongX?eye.z():eye.x();
        int side=observer<s.m(plane)?-1:1;
        var graphics=new ArrayList<>(plan().graphics());
        if(graphics.removeIf(b->b.xAxis()==alongX && b.planeTick()==plane && b.side()==side))
            return apply(new Command(plan().revision(),List.of(),Set.of(),List.of(),graphics),"Facade bands removed");
        int start=alongX?edge.a().x():edge.a().z();
        double angle=Math.toRadians(29);
        double height=s.y(plan().elevationMm(),wall.level())-mm(plan().elevationMm());
        int phase=(int)Math.round(1000*((s.m(start)+1.4)*Math.cos(angle)-(height+.2)*Math.sin(angle)));
        graphics.add(new Bands(alongX,plane,side,3,29,phase,760,265,"ede9dd"));
        return apply(new Command(plan().revision(),List.of(),Set.of(),List.of(),graphics),"Facade bands installed");
    }

    String repaintGable(String id) {
        if(plan().get(id,GablePanel.class)==null) return "Aim at an installed gable panel";
        var palette=List.of("b97d58","e1d7bc","567580","91999e");
        Paint previous=plan().paint().get(id+":"+Slot.EXTERIOR);
        int next=previous==null?0:(palette.indexOf(previous.rgb())+1)%palette.size();
        String rgb=palette.get(next);
        var finishes=ArtContract.slots(plan().elements().get(id)).stream().map(slot->new Paint(id,slot,rgb)).toList();
        return apply(new Command(plan().revision(),List.of(),Set.of(),finishes,null),"Gable panel finish changed");
    }

    String toggle(Portal door,V actor) {
        var o=door.opening();
        if(!o.leaf() || !o.passage()) return "No door fitted";
        Opening changed=o.withLeaf(true,!o.open());
        double r=s.radius();
        var body=new Box(actor.x()-r,actor.y()+.012,actor.z()-r,actor.x()+r,actor.y()+mm(s.bodyHeightMm()),actor.z()+r);
        if(door.hall(.016,(door.end()-door.start())*(o.open()?.32:.18)).overlaps(body))
            return "Step away from the door swing";
        return apply(Command.place(plan(),changed),changed.open()?"Door open":"Door closed");
    }

    private String apply(Command cmd,String success) {
        var answer=session.apply(cmd);
        if(answer.valid()) return success;
        var issue=answer.report().issues().getFirst();
        return issue.message()+" ["+issue.element()+"]";
    }
}
