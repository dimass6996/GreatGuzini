package village.building.core;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;
import static village.building.core.PlayCatalog.*;

class ModuleGridTest {
    private final BuildingStandard s=BuildingStandard.load();
    private final Ground ground=(x,z)->-.17;

    @Test void allSixteenStairRotationsStayInsideBayAndCanBeWalkedBothWays() {
        for(Part type:List.of(Part.STRAIGHT,Part.COMPACT,Part.TURN,Part.SWITCHBACK)) for(Dir heading:Dir.values()) {
            var id=type+" "+heading;
            var config=stairs(type,heading);
            Stair stair=config.flight;
            Area bay=type.area(s,stair.start(),heading);
            var validator=new CoreValidator(s,ground);
            var state=validator.inspect(config.plan,false);
            var layout=state.world().stairs().get(stair.id());
            assertTrue(state.valid(),()->id+" "+state.issues());
            assertEquals(config.plan,BlueprintIO.decode(BlueprintIO.encode(config.plan)));
            assertTrue(onGrid(s,new Grid(bay.x(),bay.z())));
            assertTrue(onGrid(s,new Grid(bay.east(),bay.south())));
            assertTrue(layout.supportCells().stream().allMatch(bay::contains),id);
            assertEquals(0,layout.bottom().y(),.00001);
            assertEquals(3,layout.top().y(),.00001);
            assertEquals(layout.upperPad().y1()-.01,layout.top().y(),.00001);
            var player=new PlayPlayer(s,new CorePhysics(s,state.world()),layout.bottom());
            walk(player,layout.samples(),id);
            assertEquals(3,player.feet().y(),.02,id);
            walk(player,layout.samples().reversed(),id);
            assertEquals(0,player.feet().y(),.02,id);
        }
    }

    private static void walk(PlayPlayer player,List<V> points,String label) {
        for(V goal:points) {
            for(int i=0;i<180;i++) {
                V q=player.feet();
                double dx=goal.x()-q.x(),dz=goal.z()-q.z(),d=Math.hypot(dx,dz);
                if(d<.012) break;
                double speed=Math.min(2,d*120);
                player.move(dx*speed/d,dz*speed/d,1.0/120,false);
            }
            assertTrue(Math.hypot(goal.x()-player.feet().x(),goal.z()-player.feet().z())<.05,
                ()->label+" cannot reach "+goal+" from "+player.feet());
        }
    }

    @Test void conflictWithSlabDoesNotChangeSlabOrItsCollision() {
        var config=stairs(Part.STRAIGHT,Dir.SOUTH);
        var bad=new Deck("blocking",1,new Area(3,6,3,3),DeckUse.ROOM);
        var parts=new LinkedHashMap<>(config.plan.elements());
        parts.remove(config.flight.id());
        parts.put(bad.id(),bad);
        var plan=new Blueprint("Blocked",0,0,parts,Map.of(),List.of());
        var session=new CoreSession(new CoreValidator(s,ground),plan);
        var before=session.state().world().bodies().stream().filter(b->b.id().equals(bad.id())).toList();
        var proposal=session.apply(Command.place(plan,config.flight));
        assertFalse(proposal.valid());
        assertTrue(proposal.report().issues().stream().anyMatch(i->i.code().equals("STAIR_HEADROOM")&&i.other().equals(bad.id())));
        assertEquals(plan,session.plan());
        assertEquals(before,session.state().world().bodies().stream().filter(b->b.id().equals(bad.id())).toList());
        assertTrue(session.apply(Command.delete(session.plan(),bad.id())).valid());
        var floors=session.state().world().floors();
        assertTrue(session.apply(Command.place(session.plan(),config.flight)).valid());
        assertEquals(floors,session.state().world().floors());
        assertTrue(session.apply(Command.delete(session.plan(),config.flight.id())).valid());
        assertEquals(floors,session.state().world().floors());
    }

    @Test void halfAndSmallFoundationsAndSlabsTileWithoutGapsOrInternalFaces() {
        for(Part baseType:List.of(Part.HALF_FOUNDATION,Part.SMALL_FOUNDATION)) {
            var play=plot();
            if(baseType==Part.HALF_FOUNDATION) for(int z:new int[]{0,3}) place(play,baseType,0,z,0,Dir.SOUTH,null,0);
            else for(int z:new int[]{0,3}) for(int x:new int[]{0,3}) place(play,baseType,x,z,0,Dir.SOUTH,null,0);
            place(play,Part.WALL,0,0,0,Dir.SOUTH,edge(0,0,6,0),0);
            place(play,Part.WALL,0,6,0,Dir.NORTH,edge(0,6,6,6),0);
            if(baseType==Part.HALF_FOUNDATION) for(int z:new int[]{0,3})
                place(play,Part.HALF_FLOOR,0,z,1,Dir.SOUTH,null,0);
            else for(int z:new int[]{0,3}) for(int x:new int[]{0,3})
                place(play,Part.SMALL_FLOOR,x,z,1,Dir.SOUTH,null,0);
            assertEquals(36,play.world().floors().get(0).size());
            assertEquals(36,play.world().floors().get(1).size());
            var faces=CoreSurfaces.build(s,play.plan(),play.world()).values().stream().flatMap(List::stream).toList();
            assertFalse(faces.stream().filter(f->f.vertices().stream().allMatch(v->Math.abs(v.z()-1.5)<1e-8))
                .filter(f->f.vertices().stream().anyMatch(v->v.y()>2.749)).anyMatch(f->f.normal().z()!=0));
        }
    }

    @Test void halfWallsStackAndFullWallAboveTwoNarrowWalls() {
        var play=plot();
        place(play,Part.FOUNDATION,0,0,0,Dir.SOUTH,null,0);
        place(play,Part.NARROW_WALL,0,0,0,Dir.SOUTH,edge(0,0,3,0),0);
        place(play,Part.NARROW_WALL,3,0,0,Dir.SOUTH,edge(3,0,6,0),0);
        place(play,Part.HALF_WALL,0,6,0,Dir.NORTH,edge(0,6,6,6),0);
        var base=play.plan().all(Piece.class).getLast();
        place(play,Part.HALF_WALL,0,6,0,Dir.NORTH,edge(0,6,6,6),1500);
        place(play,Part.FLOOR,0,0,1,Dir.SOUTH,null,0);
        place(play,Part.WALL,0,0,1,Dir.SOUTH,edge(0,0,6,0),0);
        assertTrue(play.delete(base).contains("Upper wall needs"));
        assertTrue(play.world().bodies().stream().filter(b->b.function()==Function.WALL)
            .anyMatch(b->b.box().y0()==1.5 && b.box().y1()==2.75));
    }

    @Test void fullAndHalfRoofsMeetAndPersistWithMixedModules() {
        var play=plot();
        for(int x:new int[]{0,6}) {
            place(play,Part.FOUNDATION,x,0,0,Dir.SOUTH,null,0);
            place(play,Part.WALL,x,0,0,Dir.SOUTH,edge(x,0,x+6,0),0);
        }
        place(play,Part.FLAT,0,0,0,Dir.SOUTH,null,0);
        place(play,Part.HALF_FLAT,6,0,0,Dir.SOUTH,null,0);
        place(play,Part.HALF_FLAT,6,3,0,Dir.SOUTH,null,0);
        assertEquals(play.plan(),BlueprintIO.decode(BlueprintIO.encode(play.plan())));
    }

    @Test void halfShedAndFullShedShareTheSameSlopedEdge() {
        var play=plot();
        for(int x:new int[]{0,6}) {
            place(play,Part.FOUNDATION,x,0,0,Dir.SOUTH,null,0);
            place(play,Part.WALL,x,0,0,Dir.SOUTH,edge(x,0,x+6,0),0);
        }
        place(play,Part.SHED,0,0,0,Dir.SOUTH,null,0);
        place(play,Part.HALF_SHED,6,0,0,Dir.SOUTH,null,0);
        var roofA=play.world().planes().getFirst();
        var roofB=play.world().planes().stream().filter(p->!p.id().equals(roofA.id())).findFirst().orElseThrow();
        for(double z:new double[]{0,.75,1.5,2.25,3}) assertEquals(roofA.bottom(3,z),roofB.bottom(3,z),1e-8);
        assertEquals(play.plan(),BlueprintIO.decode(BlueprintIO.encode(play.plan())));
    }

    @Test void narrowDoorHasSymmetricPiersAndPanoramaUsesItsOwnAperture() {
        var play=plot();
        place(play,Part.FOUNDATION,0,0,0,Dir.SOUTH,null,0);
        place(play,Part.NARROW_DOOR_WALL,0,0,0,Dir.SOUTH,edge(0,0,3,0),0);
        place(play,Part.PANORAMA_WALL,0,6,0,Dir.NORTH,edge(0,6,6,6),0);
        var door=play.world().portals().getFirst();
        assertEquals(.25,door.start(),.00001);
        assertEquals(1.25,door.end(),.00001);
        var panorama=play.world().portals().getLast();
        var snap=new PlaySnaps.Snap(edge(0,6,6,6).a(),0,Dir.SOUTH,edge(0,6,6,6),
            "opening:"+panorama.opening().id(),new V(1.5,1.5,3));
        var fitted=play.preview(Part.PANORAMA,snap,null);
        assertTrue(fitted.allowed(),fitted.reason());
        assertTrue(play.place(fitted));
        assertEquals(2,panorama.end()-panorama.start(),1e-6);
        assertEquals(play.plan(),BlueprintIO.decode(BlueprintIO.encode(play.plan())));
    }

    @Test void schemaOneConvertsOldCutIntoExplicitVoidOnlyDuringLoad() {
        var old=CoreExamples.all(s).get(1);
        var data=new LinkedHashMap<>(old.plan().elements());
        data.values().removeIf(v->v instanceof Construction.Void);
        var v1=new Blueprint("old-implicit",0,0,data,Map.of(),List.of());
        var imported=BlueprintIO.decode(BlueprintIO.encode(v1).replaceFirst("\"schema\": "+BlueprintIO.SCHEMA,"\"schema\": 1"));
        assertFalse(imported.all(Construction.Void.class).isEmpty());
        var scene=new CoreSession(new CoreValidator(s,old.ground()),imported);
        var floors=scene.state().world().floors();
        assertTrue(scene.apply(Command.delete(scene.plan(),"main-stair")).valid());
        assertEquals(floors,scene.state().world().floors());
    }

    @Test void accessoryModulesUseTheirNamedSupportsAndSurviveReload() {
        for(Part type:List.of(Part.COLUMN,Part.HALF_COLUMN,Part.RAIL,Part.SHORT_RAIL,Part.STEPS,Part.RAMP)) {
            var play=plot();
            place(play,Part.FOUNDATION,0,0,0,Dir.SOUTH,null,0);
            var target=switch(type) {
                case COLUMN,HALF_COLUMN -> (Edge)null;
                case SHORT_RAIL -> edge(0,0,3,0);
                default -> edge(0,0,6,0);
            };
            var snap=new PlaySnaps.Snap(new Grid(0,0),0,Dir.SOUTH,target,"piece-1-deck",new V(0,0,0));
            var proposal=play.preview(type,snap,null);
            assertTrue(proposal.allowed(),()->type+" "+proposal.reason());
            assertTrue(play.place(proposal));
            var piece=play.plan().all(Piece.class).getLast();
            assertTrue(piece.owned().stream().map(play.plan().elements()::get)
                .anyMatch(x->x.depends().contains("piece-1-deck")));
            assertEquals(play.plan(),BlueprintIO.decode(BlueprintIO.encode(play.plan())));
        }
    }

    @Test void smallStackedWallAndGarageGateKeepTheirExplicitGeometry() {
        var play=plot();
        for(int x:new int[]{0,6}) place(play,Part.FOUNDATION,x,0,0,Dir.SOUTH,null,0);
        place(play,Part.SMALL_WALL,0,6,0,Dir.NORTH,edge(0,6,3,6),0);
        place(play,Part.SMALL_WALL,0,6,0,Dir.NORTH,edge(0,6,3,6),1500);
        place(play,Part.GARAGE_WALL,0,0,0,Dir.SOUTH,edge(0,0,12,0),0);
        var garage=play.world().portals().getFirst();
        var snap=new PlaySnaps.Snap(garage.wall().edge().a(),0,Dir.SOUTH,garage.wall().edge(),
            "opening:"+garage.opening().id(),new V(3,1.3,0));
        var fitted=play.preview(Part.GATE,snap,null);
        assertTrue(fitted.allowed(),fitted.reason());
        assertTrue(play.place(fitted));
        var portal=play.world().portals().getFirst();
        assertNotNull(portal.leaf(false));
        assertNull(portal.leaf(true));
        assertEquals(play.plan(),BlueprintIO.decode(BlueprintIO.encode(play.plan())));
    }

    @Test void misalignedAnchorAndRoofOrStairPlacementLeaveOriginalPlanUntouched() {
        var p=plot();
        assertFalse(p.preview(Part.FOUNDATION,snap(1,0,0,Dir.SOUTH,null,0),null).allowed());
        assertFalse(p.preview(Part.STRAIGHT,snap(0,1,0,Dir.EAST,null,0),null).allowed());
        assertEquals(0,p.plan().revision());
    }

    private PlayConstruction plot() {return new PlayConstruction(s,ground,PlayConstruction.empty(),UNLIMITED);}
    private static Edge edge(int x,int z,int X,int Z) {return new Edge(new Grid(x,z),new Grid(X,Z));}
    private void place(PlayConstruction build,Part p,int x,int z,int level,Dir dir,Edge e,int y) {
        var q=build.preview(p,snap(x,z,level,dir,e,y),null);
        assertTrue(q.allowed(),()->p+" "+q.reason());
        assertTrue(build.place(q));
    }
    private static PlaySnaps.Snap snap(int x,int z,int level,Dir dir,Edge e,int y) {
        return new PlaySnaps.Snap(new Grid(x,z),level,dir,e,"",new V(x*.5,level*3,z*.5),y);
    }

    record Fixture(Blueprint plan,Stair flight) {}
    Fixture stairs(Part type,Dir direction) {
        var sample=StairGallery.sample(s,type,direction);
        return new Fixture(sample.plan(),sample.plan().all(Stair.class).getFirst());
    }
}
