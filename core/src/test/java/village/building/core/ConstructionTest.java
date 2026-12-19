package village.building.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;
import static village.building.core.CoreSurfaces.*;
import village.building.core.Construction.Void;

class ConstructionTest {
    private final BuildingStandard standard=BuildingStandard.load();
    private final List<CoreExamples.Example> demos=CoreExamples.all(standard);
    @TempDir Path temp;

    private CoreSession demo(int i) {
        var d=demos.get(i);
        return new CoreSession(new CoreValidator(standard,d.ground()),d.plan());
    }
    private static void rejected(CoreSession scene,Command action,String code) {
        Blueprint initial=scene.plan();
        var result=scene.apply(action);
        assertFalse(result.valid());
        assertTrue(result.report().issues().stream().anyMatch(i->i.code().equals(code)),()->result.report().issues().toString());
        assertSame(initial,scene.plan());
    }
    private static void place(CoreSession s,Element... items) {
        var proposal=s.apply(Command.place(s.plan(),items));
        assertTrue(proposal.valid(),()->proposal.report().issues().toString());
    }
    private static Wall wall(String id,int level,int x,int z,int X,int Z,boolean exterior) {
        return new Wall(id,level,new Edge(new Grid(x,z),new Grid(X,Z)),exterior);
    }

    @Test void partitionAtWindowRejectedWithBothIds() {
        var scene=demo(0);
        var action=Command.place(scene.plan(),wall("partition",0,11,0,11,6,false));
        var result=scene.preview(action);
        assertTrue(result.report().issues().stream().anyMatch(i->i.code().equals("OPENING_JUNCTION")
            && i.element().equals("fit-window") && i.other().equals("partition")));
        rejected(scene,action,"OPENING_JUNCTION");
    }

    @Test void doorAtStairApproachRejected() {
        var scene=demo(1);
        place(scene,wall("cross-wall",0,9,2,17,2,false));
        rejected(scene,Command.place(scene.plan(),new Opening("danger-door","cross-wall",3,2,0,2100,0,
            Hole.DOOR,Motion.HINGE_LEFT,1)),"DOOR_SWING");
    }

    @Test void stairWithoutFloorSupportIsRejected() {
        var scene=demo(1);
        var plan=scene.plan();
        var bad=new Stair("main-stair",0,new Grid(30,4),Dir.SOUTH,3,17,250,Flight.STRAIGHT,8,true);
        rejected(scene,Command.place(plan,bad),"STAIR_SUPPORT");
    }

    @Test void modularStairFootprintsAreSquareAndHaveEvenHalfModuleDimensions() {
        int half=PlayCatalog.half(standard);
        for(var bay:List.of(StairBay.STRAIGHT,StairBay.COMPACT,StairBay.CORNER,StairBay.SWITCHBACK)) {
            int cells=bay==StairBay.COMPACT?2:4;
            for(Dir direction:Dir.values()) {
                Area footprint=ModuleStairs.footprint(standard,new Grid(12,18),direction,bay);
                assertEquals(cells*half,footprint.w(),bay.name());
                assertEquals(cells*half,footprint.d(),bay.name());
                assertEquals(0,Math.floorMod(footprint.x(),PlayCatalog.module(standard)));
                assertEquals(0,Math.floorMod(footprint.z(),PlayCatalog.module(standard)));
            }
        }
    }

    @Test void railWithoutSupportRejected() {
        var scene=demo(3);
        var b=scene.plan();
        rejected(scene,Command.place(b,new Rail("floating",1,new Edge(new Grid(1,-2),new Grid(4,-2)),"missing")),"DEPENDENCY");
        rejected(scene,Command.place(b,new Rail("misplaced",1,new Edge(new Grid(1,-1),new Grid(4,-1)),"balcony")),"RAIL_HOST");
    }

    @Test void upperWallBlocksHeadroomDespiteAutomaticSlabCut() {
        var scene=demo(1);
        rejected(scene,Command.place(scene.plan(),wall("overflight",1,10,9,19,9,false)),"STAIR_HEADROOM");
    }

    @Test void incompatibleWindowRejectedBeforeVisualLayer() {
        var scene=demo(0);
        var p=scene.plan();
        var o=p.get("fit-window",Opening.class);
        var narrow=new Opening(o.id(),o.wall(),o.along(),1,o.sillMm(),o.heightMm(),0,o.kind(),o.motion(),o.inward());
        rejected(scene,Command.place(p,narrow),"ASSET_FIT");
    }

    @Test void overlappingEdgesAndDeletionOfNecessaryFoundationRejected() {
        var scene=demo(0);
        rejected(scene,Command.place(scene.plan(),wall("double-edge",0,0,0,7,0,true)),"EDGE_OCCUPIED");
        rejected(scene,Command.delete(scene.plan(),"floor-footing"),"DECK_SUPPORT");
        rejected(scene,Command.delete(scene.plan(),"fit-window"),"DEPENDENCY");
    }

    @Test void mixedCornerHasNoSlitNoInternalFaceAndExposedEndsAreCapped() {
        var base=demo(0);
        place(base,wall("return",0,2,8,2,13,false));
        List<Face> faces=build(standard,base.plan(),base.state().world()).values().stream().flatMap(List::stream).toList();
        assertTrue(base.state().world().bodies().stream().filter(s->s.function()==Function.WALL)
            .anyMatch(b->b.box().covers(1.02,4.03) && b.box().y1()>2));
        assertTrue(faces.stream().filter(f->f.owner().equals("return") && f.slot()==Slot.END && f.normal().z()==1)
            .anyMatch(f->f.vertices().stream().allMatch(v->Math.abs(v.z()-6.5)<.00001)));
        assertFalse(faces.stream().filter(f->f.owner().equals("return") && f.normal().z()==-1)
            .anyMatch(f->f.vertices().stream().allMatch(v->Math.abs(v.z()-4)<.00001)));
        var corner=base.state().world().bodies().stream().filter(body->body.function()==Function.WALL)
            .anyMatch(b->b.box().covers(-.12,-.12) && b.box().y1()>2);
        assertTrue(corner);
    }

    @Test void ceilingAndFloorShareOneVolumeAndVoidAlsoRemovesCollision() {
        var scene=demo(1);
        place(scene,new Void("double-height","floor-1",new Area(2,2,3,3)));
        var world=scene.state().world();
        var c=new Grid(3,3);
        assertFalse(world.floors().get(1).containsKey(c));
        assertFalse(world.bodies().stream().anyMatch(b->b.id().equals("floor-1") && b.box().covers(1.75,1.75)));
        assertEquals(0,new CorePhysics(standard,world).floor(1.75,1.75,3),.00001);
    }

    @Test void walksUpStraightAndTurningStairsAndDownAgain() {
        for(int i:new int[]{1,3}) {
            var scene=demo(i);
            var world=scene.state().world();
            var stairs=world.stairs().values().iterator().next();
            var physics=new CorePhysics(standard,world);
            V arrived=BuildingCoreLab.walkStair(physics,stairs);
            assertEquals(stairs.top().y(),arrived.y(),.001,scene.plan().id()+": "+arrived);
            assertEquals(stairs.top().x(),arrived.x(),.04);
            assertEquals(stairs.top().z(),arrived.z(),.04);
            var samples=new ArrayList<>(stairs.samples());
            java.util.Collections.reverse(samples);
            for(V target:samples) arrived=physics.move(arrived,target.x()-arrived.x(),target.z()-arrived.z());
            assertEquals(stairs.bottom().y(),arrived.y(),.001);
        }
    }

    @Test void validDoorHasRealClearPassageOnlyWhenOpened() {
        var scene=demo(0);
        var world=scene.state().world();
        Portal p=world.portals().stream().filter(q->q.opening().passage() && q.wall().exterior()).findFirst().orElseThrow();
        var at=p.point((p.start()+p.end())*.5,-.18,-.9);
        var physics=new CorePhysics(standard,world);
        assertTrue(physics.move(at,0,1.7).z()<0);
        physics.toggle(p.opening().id());
        var passed=physics.move(at,0,1.7);
        assertEquals(.8,passed.z(),.02);
        assertEquals(0,passed.y(),.002);
    }

    @Test void independentFinishAndNativeSwapLeaveConstructionAndCollisionIdentical() {
        var scene=demo(0);
        var original=scene.state().world();
        var p=scene.plan();
        var wall=p.all(Wall.class).getFirst();
        Paint paint=new Paint(wall.id(),Slot.EXTERIOR,"272b31");
        var finish=new Command(p.revision(),List.of(),Set.of(),List.of(paint),null);
        assertTrue(scene.apply(finish).valid());
        assertEquals(Map.of(paint.key(),paint),scene.plan().paint());
        assertEquals(original,scene.state().world());
        assertTrue(scene.apply(Command.delete(scene.plan(),"native-frame")).valid());
        assertEquals(original,scene.state().world());
        assertTrue(scene.undo());
        assertNotNull(scene.plan().get("native-frame",Insert.class));
        assertTrue(scene.redo());
        assertNull(scene.plan().get("native-frame",Insert.class));
        rejected(scene,finish,"REVISION");
    }

    @Test void allPlansSerializeAndReloadAtMatchingSite() throws Exception {
        for(var e:demos) {
            var path=temp.resolve("save.json");
            String site=e.name().startsWith("E")?"slope":"flat";
            BlueprintIO.save(path,e.plan(),site);
            var read=BlueprintIO.loadWithSite(path);
            assertEquals(e.plan(),read.plan());
            assertEquals(site,read.site());
            assertTrue(new CoreValidator(standard,e.ground()).inspect(read.plan(),true).valid());
        }
    }

    @Test void realEditorCanBuildAnUnseededHouseFromAnEmptySite() {
        var e=demos.getFirst();
        var scene=new CoreSession(new CoreValidator(standard,e.ground()),Blueprint.empty("Player house"));
        var editor=new CoreEditor(standard);
        place(scene,new Level("ground",0));
        submit(scene,editor,CoreEditor.Tool.FLOOR,0,new Grid(0,0),new Grid(14,12));
        submit(scene,editor,CoreEditor.Tool.WALL,0,new Grid(0,0),new Grid(14,0));
        submit(scene,editor,CoreEditor.Tool.WALL,0,new Grid(14,0),new Grid(14,12));
        submit(scene,editor,CoreEditor.Tool.WALL,0,new Grid(0,12),new Grid(14,12));
        submit(scene,editor,CoreEditor.Tool.WALL,0,new Grid(0,0),new Grid(0,12));
        submit(scene,editor,CoreEditor.Tool.OPENING,2,new Grid(4,0),new Grid(4,0));
        submit(scene,editor,CoreEditor.Tool.ROOF,1,new Grid(0,0),new Grid(14,12));
        assertTrue(scene.ready().valid(),()->scene.ready().issues().toString());
        submit(scene,editor,CoreEditor.Tool.RESIZE,0,new Grid(3,3),new Grid(17,12));
        assertTrue(scene.ready().valid(),()->scene.ready().issues().toString());
        assertEquals(17,scene.plan().all(Deck.class).getFirst().area().east());
    }

    private static void submit(CoreSession scene,CoreEditor editor,CoreEditor.Tool tool,int variant,Grid a,Grid b) {
        var intent=editor.gesture(scene,tool,variant,0,Dir.SOUTH,a,b);
        assertNotNull(intent.command(),intent.description());
        var result=scene.apply(intent.command());
        assertTrue(result.valid(),()->result.report().issues().toString());
    }

    @Test void seededSequencesExerciseAcceptedEditsAndCheckInvariantsAfterEveryStep() {
        for(long seed:new long[]{1141,8853,20261203}) {
            var example=demos.getFirst();
            var scene=new CoreSession(new CoreValidator(standard,example.ground()),Blueprint.empty("seed-"+seed));
            Random rng=new Random(seed);
            place(scene,new Level("ground",0));
            int x=0;
            for(int i=0;i<16;i++) {
                int w=3+rng.nextInt(4),d=4+rng.nextInt(6);
                int z=-d/2+rng.nextInt(2);
                Area patch=new Area(x,z,w,d);
                var deck=new Deck("patch-"+i,0,patch,DeckUse.TERRACE);
                place(scene,new Foundation("root-"+i,patch),deck,
                    wall("fence-"+i,0,x,z,x+w,z,true));
                if(rng.nextBoolean()) {
                    Paint color=new Paint(deck.id(),Slot.FLOOR,String.format("%06x",rng.nextInt(0xFFFFFF)));
                    assertTrue(scene.apply(new Command(scene.plan().revision(),List.of(),Set.of(),List.of(color),null)).valid());
                }
                if(rng.nextInt(3)==0) { assertTrue(scene.undo());assertTrue(scene.redo()); }
                x+=w;
                assertTrue(scene.state().valid());
                assertEquals(scene.plan(),BlueprintIO.decode(BlueprintIO.encode(scene.plan())));
                assertFalse(build(standard,scene.plan(),scene.state().world()).isEmpty());
            }
        }
    }
}
