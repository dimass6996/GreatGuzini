package village.building.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static village.building.core.BuildingStandard.mm;
import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;
import village.building.core.Construction.Void;

/** Turns editor gestures into the same renderer-independent commands used by replay and validation. */
final class CoreEditor {
    enum Tool { SELECT, WALL, FLOOR, OPENING, STAIR, ROOF, ANNEX, VOID, GUARD, ACCESS, RESIZE }
    record Candidate(Command command,List<Box> bounds,String description) {}
    private final BuildingStandard s;
    private long serial;

    CoreEditor(BuildingStandard s) { this.s=s; }
    private String id(Blueprint p) {
        String id;
        do { id="edit-"+(++serial); } while(p.elements().containsKey(id));
        return id;
    }

    Candidate gesture(CoreSession state,Tool tool,int variant,int level,Dir dir,Grid a,Grid b) {
        Blueprint p=state.plan();
        String id=id(p);
        var world=state.state().world();
        var geom=new CoreGeometry(s,world.ground());
        double y=s.y(p.elevationMm(),level);
        Area patch=area(a,b);
        Edge edge=edge(a,b);
        if(tool==Tool.FLOOR || tool==Tool.ANNEX || tool==Tool.RESIZE) {
            List<Element> items=new ArrayList<>();
            Set<String> remove=Set.of();
            var use=tool==Tool.ANNEX && variant==1?DeckUse.VERANDA
                :tool==Tool.FLOOR && variant==1?DeckUse.BALCONY:tool==Tool.FLOOR && variant==2?DeckUse.TERRACE:DeckUse.ROOM;
            if(tool==Tool.RESIZE) {
                Deck existing=deckAt(state,level,a);
                if(existing==null) return new Candidate(null,List.of(),"Start resize on an existing slab");
                Area old=existing.area();
                int left=Math.min(old.x(),b.x()), back=Math.min(old.z(),b.z());
                patch=new Area(left,back,Math.max(old.east(),b.x())-left,Math.max(old.south(),b.z())-back);
                id=existing.id();
                use=existing.use();
                if(level==0) {
                    var existingFoot=findFoot(p,old);
                    if(existingFoot!=null) items.add(new Foundation(existingFoot.id(),patch));
                }
                moveBorders(p,existing,patch,items);
            }
            items.add(new Deck(id,level,patch,use));
            if(level==0 && tool!=Tool.RESIZE) items.add(new Foundation(id+"-footing",patch));
            if(tool==Tool.ANNEX) {
                Annex kind=Annex.values()[variant%Annex.values().length];
                items.add(new Addition(id+"-annex",kind,List.of(id)));
            }
            return new Candidate(new Command(p.revision(),items,remove,List.of(),null),List.of(geom.box(patch,y-.15,y+.03)),
                tool==Tool.ANNEX?Annex.values()[variant%3]+" floor":tool==Tool.RESIZE?"Expand slab and attached perimeter":"Floor / "+use);
        }
        if(tool==Tool.WALL || tool==Tool.GUARD) {
            if(!edge.orthogonal()) return new Candidate(null,List.of(),"Drag along a grid axis");
            double r=s.halfWall(variant==0);
            Box box=edge.alongX()?new Box(s.m(edge.a().x()),y,s.m(edge.a().z())-r,s.m(edge.b().x()),y+s.clear(),s.m(edge.b().z())+r)
                :new Box(s.m(edge.a().x())-r,y,s.m(edge.a().z()),s.m(edge.b().x())+r,y+s.clear(),s.m(edge.b().z()));
            if(tool==Tool.WALL) return build(p,new Wall(id,level,edge,variant==0),box,"Wall "+(variant==0?"exterior":"partition"));
            Deck host=nearestDeck(p,level,a);
            if(host==null) return new Candidate(null,List.of(box),"Guard needs a deck boundary");
            return build(p,new Rail(id,level,edge,host.id()),box,"Guard");
        }
        if(tool==Tool.ROOF) {
            RoofForm type=RoofForm.values()[variant%3];
            var r=new Roof(id,level,patch,type,dir,type==RoofForm.FLAT?0:1600,0,180);
            return build(p,r,geom.box(patch,y+s.clear(),y+s.clear()+.25),"Roof / "+type);
        }
        if(tool==Tool.STAIR) {
            var step=new Stair(id,level,a,dir,3,17,250,variant==0?Flight.STRAIGHT:Flight.TURN_RIGHT,8,true);
            var form=geom.stair(p,step);
            return new Candidate(Command.place(p,step),form.steps().stream().map(Step::solid).toList(),"Stair / "+step.layout());
        }
        if(tool==Tool.OPENING) {
            Wall w=nearestWall(p,level,a,s.m(a.x()),s.m(a.z()),.55);
            if(w==null) return new Candidate(null,List.of(),"Point to a wall on the active level");
            Hole kind=Hole.values()[variant%4];
            boolean door=kind==Hole.DOOR || kind==Hole.GARAGE;
            int width=switch(kind) {case WINDOW,DOOR->s.doorWidthTicks();case PANORAMA->4;case GARAGE->s.garageWidthTicks();};
            int sill=switch(kind) {case WINDOW->780;case PANORAMA->180;default->0;};
            int height=switch(kind) {case WINDOW->1790;case PANORAMA->2120;case DOOR->s.doorHeightMm();case GARAGE->s.garageHeightMm();};
            int side=w.edge().alongX()?dir.z:dir.x;
            if(side==0) side=1;
            var o=new Opening(id,w.id(),w.edge().station(a)-width/2,width,sill,height,0,kind,
                kind==Hole.DOOR?Motion.HINGE_LEFT:door?Motion.LIFT:Motion.NONE,side);
            double begin=s.m((w.edge().alongX()?w.edge().a().x():w.edge().a().z())+o.along());
            double plane=s.m(w.edge().alongX()?w.edge().a().z():w.edge().a().x());
            var portal=new Portal(o,w,begin,begin+s.m(width),plane,y+mm(sill),y+mm(sill+height),s.halfWall(w.exterior()));
            return build(p,o,portal.hall(0,portal.half()+.035),"Opening / "+kind);
        }
        if(tool==Tool.VOID) {
            Deck host=deckAt(state,level,a);
            if(host==null) return new Candidate(null,List.of(),"Start opening inside the upper slab");
            return build(p,new Void(id,host.id(),patch),geom.box(patch,y-mm(s.slabMm()),y+.025),"Slab void");
        }
        if(tool==Tool.ACCESS) {
            Deck host=nearestDeck(p,level,b);
            if(host==null) return new Candidate(null,List.of(),"Drag from ground toward a deck");
            int width=4,length=Math.max(2,Math.abs((b.x()-a.x())*dir.x+(b.z()-a.z())*dir.z));
            var part=new Access(id,host.id(),a,dir,width,length,variant==0);
            double low=world.ground().height(s.m(a.x()),s.m(a.z()));
            return build(p,part,geom.localBox(a,dir,0,Math.min(low,y),0,s.m(width),Math.max(low+.1,y),s.m(length)),"Outdoor access");
        }
        return new Candidate(null,List.of(),"Select a component");
    }

    static Candidate build(Blueprint p,Element e,Box area,String description) {
        return new Candidate(Command.place(p,e),List.of(area),description);
    }
    Command level(Blueprint p,int level) { return Command.place(p,new Level(id(p),level)); }
    Wall nearestWall(Blueprint p,int level,Grid g,double x,double z,double max) {
        Wall best=null;
        double distance=max;
        for(Wall w:p.all(Wall.class)) {
            if(w.level()!=level) continue;
            int along=w.edge().station(g);
            if(along<0 || along>w.edge().length()) continue;
            double normal=w.edge().alongX()?Math.abs(z-s.m(w.edge().a().z())):
                Math.abs(x-s.m(w.edge().a().x()));
            if(normal<distance) {distance=normal;best=w;}
        }
        return best;
    }
    private Deck deckAt(CoreSession state,int level,Grid g) {
        return state.state().world().floors().getOrDefault(level,Map.of()).get(g);
    }

    private static Deck nearestDeck(Blueprint p,int level,Grid near) {
        return p.all(Deck.class).stream().filter(d->d.level()==level && d.area().encloses(near)).findFirst().orElse(null);
    }

    private static Foundation findFoot(Blueprint p,Area a) {
        return p.all(Foundation.class).stream().filter(f->f.area().equals(a)).findFirst().orElse(null);
    }

    private static void moveBorders(Blueprint p,Deck deck,Area grown,List<Element> updates) {
        Area old=deck.area();
        for(Wall w:p.all(Wall.class)) {
            if(w.level()!=deck.level() || !w.exterior() || !old.encloses(w.edge().a()) || !old.encloses(w.edge().b())) continue;
            Grid a=resize(w.edge().a(),old,grown),b=resize(w.edge().b(),old,grown);
            if(a.equals(w.edge().a()) && b.equals(w.edge().b())) continue;
            Edge newEdge=new Edge(a,b);
            updates.add(new Wall(w.id(),w.level(),newEdge,true,w.heightMm(),w.baseMm()));
            for(Opening o:p.all(Opening.class)) if(o.wall().equals(w.id())) {
                int shift=w.edge().alongX()?w.edge().a().x()-newEdge.a().x():w.edge().a().z()-newEdge.a().z();
                updates.add(new Opening(o.id(),o.wall(),o.along()+shift,o.width(),o.sillMm(),o.heightMm(),o.mountMm(),o.kind(),o.motion(),o.inward(),o.leaf(),o.open()));
            }
        }
        for(Roof r:p.all(Roof.class)) if(r.level()==deck.level() && r.area().equals(old))
            updates.add(new Roof(r.id(),r.level(),grown,r.form(),r.uphill(),r.riseMm(),r.overhangMm(),r.thicknessMm(),r.liftMm()));
    }

    private static Grid resize(Grid p,Area a,Area b) {
        int x=p.x()==a.x()?b.x():p.x()==a.east()?b.east():p.x();
        int z=p.z()==a.z()?b.z():p.z()==a.south()?b.south():p.z();
        return new Grid(x,z);
    }

    static Area area(Grid a,Grid b) {
        return new Area(Math.min(a.x(),b.x()),Math.min(a.z(),b.z()),Math.max(1,Math.abs(b.x()-a.x())),Math.max(1,Math.abs(b.z()-a.z())));
    }
    static Edge edge(Grid a,Grid b) {
        return new Edge(a,Math.abs(a.x()-b.x())>=Math.abs(a.z()-b.z())?new Grid(b.x(),a.z()):new Grid(a.x(),b.z()));
    }
}
