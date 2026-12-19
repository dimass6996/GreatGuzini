package village.building.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;
import static village.building.core.PlayCatalog.*;

class GameplayConstructionTest {
    private final BuildingStandard s=BuildingStandard.load();
    @TempDir Path temp;

    private PlayConstruction plot() {return new PlayConstruction(s,(x,z)->-.17,PlayConstruction.empty(),UNLIMITED);}
    private static Grid g(int x,int z) { return new Grid(x,z); }
    private static Edge e(int x,int z,int X,int Z) { return new Edge(g(x,z),g(X,Z)); }
    private PlaySnaps.Snap snap(int x,int z,int level,Edge edge,String host) {
        return new PlaySnaps.Snap(g(x,z),level,Dir.SOUTH,edge,host,new V(s.m(x),s.y(0,level),s.m(z)));
    }
    private Piece add(PlayConstruction c,Part p,PlaySnaps.Snap at) {
        var candidate=c.preview(p,at,null);
        assertTrue(candidate.allowed(),()->p+" "+candidate.reason());
        assertTrue(c.place(candidate));
        return c.plan().all(Piece.class).getLast();
    }
    private Piece base(PlayConstruction c,int x,int z) {return add(c,Part.FOUNDATION,snap(x,z,0,null,""));}

    @Test void floorSnapsToHalfWallAndKeepsItsHeightAfterReload() {
        var c=new PlayConstruction(s,(x,z)->-.17,PlayConstruction.empty(),UNLIMITED,true);
        base(c,0,0);
        Piece half=add(c,Part.HALF_WALL,snap(0,0,0,e(0,0,6,0),""));
        var choices=new PlaySnaps(s).find(c.plan(),c.world(),Part.FLOOR,
            new PlaySnaps.Ray(new V(1.5,1.3,-2),new V(0,0,1)),Dir.SOUTH);
        var target=choices.stream().filter(q->q.host().equals(half.owned().getFirst()) && q.offsetMm()==-1500)
            .findFirst().orElseThrow();
        var preview=c.preview(Part.FLOOR,target,null);
        assertTrue(preview.allowed(),preview.reason());
        assertTrue(c.place(preview));
        var restored=new PlayConstruction(s,(x,z)->-.17,BlueprintIO.decode(BlueprintIO.encode(c.plan())),UNLIMITED,true);
        assertTrue(restored.world().bodies().stream().anyMatch(b->b.function()==Function.SLAB && Math.abs(b.box().y1()-1.5)<.001));
    }

    @Test void aimingIntoBaySelectsFloorAboveBayAtHalfWallHeight() {
        var c=new PlayConstruction(s,(x,z)->-.17,PlayConstruction.empty(),UNLIMITED,true);
        base(c,0,0);
        add(c,Part.HALF_WALL,snap(0,0,0,e(0,0,6,0),""));
        var choices=new PlaySnaps(s).find(c.plan(),c.world(),Part.FLOOR,
            new PlaySnaps.Ray(new V(1.5,2.4,1.5),new V(0,-1,0)),Dir.SOUTH);
        assertFalse(choices.isEmpty());
        var first=choices.getFirst();
        assertEquals(new Grid(0,0),first.anchor());
        assertEquals(-1500,first.offsetMm());
        var preview=c.preview(Part.FLOOR,first,null);
        assertTrue(preview.allowed(),preview.reason());
        assertTrue(preview.bodies().stream().anyMatch(b->b.function()==Function.SLAB && Math.abs(b.box().y1()-1.5)<.001));
    }

    @Test void worldPlaytestAllowsRoofAndDoorBeforeTheirApproachesAndRampOnHalfWall() {
        var c=new PlayConstruction(s,(x,z)->-.17,PlayConstruction.empty(),UNLIMITED,true);
        base(c,0,0);
        Piece half=add(c,Part.HALF_WALL,snap(0,0,0,e(0,0,6,0),""));
        String wallId=half.owned().getFirst();
        var ramp=c.preview(Part.RAMP,snap(0,0,0,e(0,0,6,0),wallId),null);
        assertTrue(ramp.allowed(),ramp.reason());
        assertTrue(c.place(ramp));
        assertNotNull(c.world().planes().stream().filter(Plane::ramp).findFirst().orElse(null));
        var roof=c.preview(Part.FLAT,snap(6,0,0,null,""),null);
        assertTrue(roof.allowed(),roof.reason());
        var restored=new PlayConstruction(s,(x,z)->-.17,BlueprintIO.decode(BlueprintIO.encode(c.plan())),UNLIMITED,true);
        assertEquals(1,restored.plan().all(Access.class).size());
    }

    @Test void worldFloorFillsAnInsideCornerAtTheSameHeightWithoutOverlap() {
        for(int offset:List.of(0,-1500)) {
            double y=3+offset*.001;
            var c=new PlayConstruction(s,(x,z)->-.17,PlayConstruction.empty(),UNLIMITED,true);
            add(c,Part.FLOOR,new PlaySnaps.Snap(g(0,-6),1,Dir.SOUTH,null,"",new V(1.5,y,-1.5),offset));
            add(c,Part.FLOOR,new PlaySnaps.Snap(g(-6,0),1,Dir.SOUTH,null,"",new V(-1.5,y,1.5),offset));
            var resolver=new PlaySnaps(s,true);
            for(double x:List.of(.2,.8,1.5,2.4)) {
                var at=resolver.choose(resolver.find(c.plan(),c.world(),Part.FLOOR,
                    new PlaySnaps.Ray(new V(x,y+1.65,1.3),new V(0,-1,0)),Dir.SOUTH),0);
                assertEquals(g(0,0),at.anchor());
                assertEquals(offset,at.offsetMm());
            }
        }
    }

    @Test void worldCanExtendAChainOfOneHundredFloorsWithoutFoundationsOrSupports() {
        var c=new PlayConstruction(s,(x,z)->0,PlayConstruction.empty(),UNLIMITED,true);
        add(c,Part.FLOOR,snap(0,0,1,null,""));
        var resolver=new PlaySnaps(s,true);
        for(int i=1;i<100;i++) {
            double edge=i*3;
            var aim=new PlaySnaps.Ray(new V(edge-.7,4.65,1.5),new V(.8,-.6,0));
            var at=resolver.choose(resolver.find(c.plan(),c.world(),Part.FLOOR,aim,Dir.SOUTH),0);
            assertNotNull(at);
            assertEquals(g(i*6,0),at.anchor());
            assertEquals(1,at.level());
            assertEquals(0,at.offsetMm());
            add(c,Part.FLOOR,at);
        }
        assertTrue(c.plan().all(Foundation.class).isEmpty());
        assertEquals(100,c.plan().all(Deck.class).size());
        assertEquals(3600,c.world().floors().get(1).size());
        assertEquals(c.plan(),new PlayConstruction(s,c.world().ground(),
            BlueprintIO.decode(BlueprintIO.encode(c.plan())),UNLIMITED,true).plan());
    }

    @Test void miniStairJoinsHalfStoreyDecksAndCanBeWalkedAfterReload() {
        for(Dir heading:Dir.values()) for(int offset:List.of(0,-1500)) {
            var c=new PlayConstruction(s,(x,z)->-.17,PlayConstruction.empty(),UNLIMITED,true);
            int level=offset==0?0:1;
            double y=s.y(0,level)+offset*.001;
            int upperOffset=offset==0?-1500:0;
            Grid lower=g(-3*heading.x,-3*heading.z),upper=g(3*heading.x,3*heading.z);
            add(c,Part.SMALL_FLOOR,new PlaySnaps.Snap(lower,level,heading,null,"",new V(0,y,0),offset));
            add(c,Part.SMALL_FLOOR,new PlaySnaps.Snap(upper,1,heading,null,"",new V(0,y+1.5,0),upperOffset));
            var direction=new V(heading.x*.6,-.8,heading.z*.6);
            var eye=new V(.75-heading.x*.75,y+1.65,.75-heading.z*.75);
            var at=new PlaySnaps(s,true).find(c.plan(),c.world(),Part.MINI_STAIR,
                new PlaySnaps.Ray(eye,direction),heading).getFirst();
            assertEquals(g(0,0),at.anchor(),heading.toString());
            assertEquals(offset,at.offsetMm());
            Piece stair=add(c,Part.MINI_STAIR,at);
            var restored=new PlayConstruction(s,c.world().ground(),BlueprintIO.decode(BlueprintIO.encode(c.plan())),UNLIMITED,true);
            var layout=restored.world().stairs().get(stair.owned().getFirst());
            assertEquals(7,layout.steps().size());
            assertEquals(y,layout.bottom().y(),.001);
            assertEquals(y+1.5,layout.top().y(),.001);
            var actor=new PlayPlayer(s,new CorePhysics(s,restored.world()),layout.bottom());
            for(int i=0;i<80;i++) actor.move(heading.x*2,heading.z*2,1.0/60,false);
            assertEquals(y+1.5,actor.feet().y(),.001,heading+" offset "+offset);
            for(int i=0;i<80;i++) actor.move(-heading.x*2,-heading.z*2,1.0/60,false);
            assertEquals(y,actor.feet().y(),.001,heading+" offset "+offset);
        }
    }

    @Test void modulesAreSingleTransactionsAndCannotDoublePlace() {
        var c=plot();
        var base=base(c,0,0);
        assertEquals(2,base.owned().size());
        assertEquals(1,c.plan().revision());
        var occupied=c.preview(Part.FOUNDATION,snap(0,0,0,null,""),null);
        assertFalse(occupied.allowed());
        assertFalse(c.place(occupied));
        assertEquals(1,c.plan().revision());
        base(c,6,0);
        assertEquals(72,c.world().floors().get(0).size());
    }

    @Test void overlappingFloorsCanBePlacedReloadedAndRemovedAtBothHeights() throws Exception {
        for(int offset:List.of(0,-1500)) {
            var c=new PlayConstruction(s,(x,z)->-.17,PlayConstruction.empty(),UNLIMITED,true);
            var saved=temp.resolve("overlap"+offset+".json");
            var first=new PlaySnaps.Snap(g(0,0),1,Dir.SOUTH,null,"",new V(1.5,3+offset*.001,1.5),offset);
            var second=new PlaySnaps.Snap(g(3,0),1,Dir.SOUTH,null,"",new V(3,first.at().y(),1.5),offset);
            var old=add(c,Part.FLOOR,first);
            var sku=BuildingCatalog.installed().variant("brick-collection.hearth.floor").id();
            var preview=c.preview(Part.FLOOR,second,new V(2,second.at().y()-.1,1.5),sku);
            assertTrue(preview.allowed(),preview.reason());
            assertTrue(c.place(preview));
            assertFalse(c.place(preview),"A stale click must not overwrite the next revision");
            BlueprintIO.save(saved,c.plan(),"R2");
            var restored=new PlayConstruction(s,(x,z)->-.17,BlueprintIO.load(saved),UNLIMITED,true);
            assertEquals(c.plan(),restored.plan());
            var newest=restored.plan().all(Piece.class).getLast();
            assertEquals(sku,newest.variant());
            assertEquals(List.of(newest.owned().getFirst()),slabsAt(restored,2,.75));
            assertEquals(List.of(old.owned().getFirst()),slabsAt(restored,.75,.75));
            assertTrue(restored.delete(newest).startsWith("Removed"));
            assertEquals(List.of(old.owned().getFirst()),slabsAt(restored,2,.75));
            assertTrue(slabsAt(restored,4,.75).isEmpty());
        }
    }

    private List<String> slabsAt(PlayConstruction construction,double x,double z) {
        return construction.world().bodies().stream().filter(b->b.function()==Function.SLAB && b.box().covers(x,z))
            .map(Body::id).toList();
    }

    @Test void worldAllowsIntersectingStairsWallsGuardsAndOccupiedNodes() {
        var c=new PlayConstruction(s,(x,z)->.4,PlayConstruction.empty(),UNLIMITED,true);
        base(c,0,0);
        var foundation=base(c,0,0);
        String deck=foundation.owned().getLast();
        var edge=snap(0,0,0,e(0,0,6,0),deck);
        add(c,Part.WALL,edge);
        add(c,Part.WALL,edge);
        add(c,Part.RAIL,edge);
        add(c,Part.RAIL,edge);
        add(c,Part.COLUMN,snap(0,0,0,null,deck));
        add(c,Part.HALF_COLUMN,snap(0,0,0,null,deck));
        add(c,Part.RAMP,edge);
        add(c,Part.STEPS,edge);
        add(c,Part.FLOOR,snap(0,0,1,null,""));
        add(c,Part.COMPACT,snap(0,0,0,null,""));
        add(c,Part.FLAT,snap(0,0,0,null,""));
        assertTrue(c.session().ready().valid());
        assertFalse(c.session().preview(Command.delete(c.plan(),deck)).valid(),"Dangling file references are invalid");
    }

    @Test void worldCanRefitAnOccupiedWindowWithoutLeavingAnOrphan() {
        var c=new PlayConstruction(s,(x,z)->-.17,PlayConstruction.empty(),UNLIMITED,true);
        add(c,Part.WINDOW_WALL,snap(0,0,0,e(0,0,6,0),""));
        var hole=c.world().portals().getFirst().opening();
        var at=snap(0,0,0,e(0,0,6,0),"opening:"+hole.id());
        var old=add(c,Part.WINDOW,at);
        var replacement=add(c,Part.WINDOW,at);
        assertNull(c.plan().get(old.id(),Piece.class));
        assertEquals(1,c.plan().all(Insert.class).size());
        assertEquals(1,c.plan().all(Piece.class).stream().filter(p->hole.id().equals(p.mount())).count());
        assertTrue(c.delete(replacement).startsWith("Removed"));
        assertFalse(c.world().portals().getFirst().opening().leaf());
    }

    @Test void ordinaryAndPanoramicWallsFormOneOpeningAndOneRemovablePane() {
        var c=new PlayConstruction(s,(x,z)->-.17,PlayConstruction.empty(),UNLIMITED,true);
        base(c,0,0);
        base(c,6,0);
        var left=add(c,Part.WINDOW_WALL,snap(0,0,0,e(0,0,6,0),""));
        var right=add(c,Part.PANORAMA_WALL,snap(6,0,0,e(6,0,12,0),""));
        var span=c.world().windowRuns().getFirst().span();
        assertEquals(1,span.start(),.001);
        assertEquals(5.5,span.end(),.001);
        assertEquals(.26,span.bottom(),.001);
        assertEquals(2.57,span.top(),.001);
        var throughSeam=new V(3,1.3,0);
        assertFalse(c.world().bodies().stream().anyMatch(b->b.function()==Function.WALL && at(b.box(),throughSeam)));

        var aim=new PlaySnaps.Ray(new V(4.5,1.5,-2),new V(0,0,1));
        var at=new PlaySnaps(s,true).find(c.plan(),c.world(),Part.WINDOW,aim,Dir.SOUTH).getFirst();
        var frame=add(c,Part.WINDOW,at);
        assertEquals(left.owned().getLast(),frame.mount());
        var restored=new PlayConstruction(s,c.world().ground(),BlueprintIO.decode(BlueprintIO.encode(c.plan())),UNLIMITED,true);
        var glass=restored.world().bodies().stream().filter(b->b.function()==Function.GLASS).toList();
        assertEquals(1,glass.size());
        assertTrue(at(glass.getFirst().box(),throughSeam));
        assertTrue(restored.delete(frame).startsWith("Removed"));
        assertEquals(1,restored.world().windowRuns().size());
        assertTrue(restored.delete(right).startsWith("Removed"));
        assertTrue(restored.world().windowRuns().isEmpty());
        assertEquals(1,restored.world().portals().getFirst().end()-restored.world().portals().getFirst().start(),.001);
    }

    @Test void glazedWallPairsJoinInEitherAxisAndSplitAtAPartition() {
        for(boolean alongX:List.of(true,false)) {
            var c=new PlayConstruction(s,(x,z)->-.17,PlayConstruction.empty(),UNLIMITED,true);
            Grid start=g(0,0),joint=alongX?g(6,0):g(0,6),end=alongX?g(12,0):g(0,12);
            Edge a=new Edge(start,joint),b=new Edge(joint,end);
            var left=add(c,Part.WINDOW_WALL,snap(0,0,0,a,""));
            var old=add(c,Part.WINDOW,snap(0,0,0,a,"opening:"+left.owned().getLast()));
            var right=add(c,Part.WINDOW_WALL,snap(joint.x(),joint.z(),0,b,""));
            assertEquals(4,c.world().windowRuns().getFirst().span().end()-c.world().windowRuns().getFirst().span().start(),.001);
            var newPane=add(c,Part.WINDOW,snap(joint.x(),joint.z(),0,b,"opening:"+right.owned().getLast()));
            assertNull(c.plan().get(old.id(),Piece.class));
            assertEquals(1,c.plan().all(Insert.class).size());
            assertEquals(newPane.mount(),c.world().windowRuns().getFirst().span().opening().id());
            Edge partition=new Edge(joint,alongX?joint.add(0,6):joint.add(6,0));
            var divider=add(c,Part.WALL,snap(joint.x(),joint.z(),0,partition,""));
            assertTrue(c.world().windowRuns().isEmpty());
            assertTrue(c.delete(divider).startsWith("Removed"));
            assertEquals(1,c.world().windowRuns().size());
        }
    }

    private static boolean at(Box box,V p) {
        return box.covers(p.x(),p.z()) && p.y()>=box.y0() && p.y()<=box.y1();
    }

    @Test void alternateSocketAndResourcesCanRejectBeforeCommit() {
        var c=new PlayConstruction(s,(x,z)->-.17,PlayConstruction.empty(),(part,material)->false);
        var pending=c.preview(Part.FOUNDATION,snap(0,0,0,null,""),null);
        assertFalse(pending.allowed());
        assertEquals("Building resources unavailable",pending.reason());
        assertFalse(c.place(pending));
    }

    @Test void roofAndFloorNeedBearingAndDeletingItsWallIsRejected() {
        var c=plot();base(c,0,0);
        var floating=c.preview(Part.FLAT,snap(0,0,0,null,""),null);
        assertFalse(floating.allowed());
        assertTrue(floating.reason().contains("wall"));
        Piece wall=add(c,Part.WALL,snap(0,0,0,e(0,0,6,0),""));
        add(c,Part.FLAT,snap(0,0,0,null,""));
        long revision=c.plan().revision();
        assertTrue(c.delete(wall).contains("wall"));
        assertEquals(revision,c.plan().revision());
    }

    @Test void longGarageAndHalfWallKeepRealCoreClearances() {
        var c=plot();base(c,0,0);base(c,6,0);
        Piece gate=add(c,Part.GARAGE_WALL,snap(0,0,0,e(0,0,12,0),""));
        Portal opening=c.world().portals().getFirst();
        assertEquals(3,opening.end()-opening.start(),.00001);
        assertEquals(2.5,opening.top()-opening.bottom(),.00001);
        assertFalse(opening.opening().leaf());
        assertEquals(2,gate.owned().size());
        Piece low=add(c,Part.HALF_WALL,snap(0,6,0,e(0,6,6,6),""));
        var walls=c.world().bodies().stream().filter(x->low.owned().contains(x.id())).toList();
        assertFalse(walls.isEmpty());
        assertEquals(1.5,walls.getFirst().box().y1(),.001);
    }

    @Test void fitDoorToggleRoundTripAndRemoveInReverseOrder() throws Exception {
        var c=plot();base(c,0,0);
        Piece wall=add(c,Part.DOOR_WALL,snap(0,0,0,e(0,0,6,0),""));
        var opening=c.world().portals().getFirst();
        assertFalse(opening.opening().leaf());
        var fitting=snap(3,0,0,e(0,0,6,0),"opening:"+opening.opening().id());
        Piece leaf=add(c,Part.DOOR,fitting);
        assertTrue(c.preview(Part.DOOR,fitting,null).reason().contains("occupied"));
        assertTrue(c.delete(wall).contains("requires"));
        assertEquals("Door open",c.toggle(c.world().portals().getFirst(),new V(1.5,-.17,-1.7)));
        Path file=temp.resolve("save.json");
        BlueprintIO.save(file,c.plan(),"meadow");
        var restored=new PlayConstruction(s,(x,z)->-.17,BlueprintIO.load(file),UNLIMITED);
        assertEquals(c.plan(),restored.plan());
        assertTrue(restored.world().portals().getFirst().opening().open());
        assertTrue(restored.delete(leaf).startsWith("Removed"));
        assertFalse(restored.world().portals().getFirst().opening().leaf());
        assertTrue(restored.delete(wall).startsWith("Removed"));
    }

    @Test void windowOnlyAcceptsAnInsertInItsApertureAndRejectsCrossingWalls() {
        var c=plot();base(c,0,0);
        add(c,Part.WINDOW_WALL,snap(0,0,0,e(0,0,6,0),""));
        var p=c.world().portals().getFirst();
        var cross=c.preview(Part.WALL,snap(3,0,0,e(3,0,3,6),""),null);
        assertFalse(cross.allowed());
        assertTrue(cross.reason().contains("junction"));
        add(c,Part.WINDOW,snap(3,0,0,e(0,0,6,0),"opening:"+p.opening().id()));
        assertEquals(1,c.plan().all(Insert.class).size());
        assertTrue(c.world().bodies().stream().anyMatch(x->x.function()==Function.GLASS));
    }

    @Test void previewDoesNotCommitWhilePlayerOccupiesSolidAndRevalidatesOnMovement() {
        var c=plot();base(c,0,0);
        var snapped=snap(0,0,0,e(0,0,6,0),"");
        var aim=c.preview(Part.WALL,snapped,null);
        assertTrue(aim.allowed());
        var red=c.withActor(aim,new V(1.5,0,.03));
        assertEquals("Player occupies this volume",red.reason());
        assertFalse(c.place(red));
        assertTrue(c.place(c.withActor(aim,new V(1.5,0,1.5))));
    }

    @Test void stableNearbyGroundSnapAndReachLimit() {
        var c=plot();
        var resolver=new PlaySnaps(s);
        var from=new V(1.5,1.48,-2.0);
        var ray=new PlaySnaps.Ray(from,new V(0,-.52,.855));
        var first=resolver.choose(resolver.find(c.plan(),c.world(),Part.FOUNDATION,ray,Dir.SOUTH),0);
        assertNotNull(first);
        var jitter=new PlaySnaps.Ray(new V(from.x()+.015,from.y(),from.z()),ray.at());
        var second=resolver.choose(resolver.find(c.plan(),c.world(),Part.FOUNDATION,jitter,Dir.SOUTH),0);
        assertEquals(first.key(),second.key());
        assertTrue(resolver.find(c.plan(),c.world(),Part.FOUNDATION,new PlaySnaps.Ray(from,new V(0,1,0)),Dir.SOUTH).isEmpty());
    }

    @Test void playerJumpsLandsAndStopsAtSolidWall() {
        var c=plot();base(c,0,0);
        add(c,Part.WALL,snap(0,0,0,e(0,0,6,0),""));
        var actor=new PlayPlayer(s,new CorePhysics(s,c.world()),new V(1.5,0,1.5));
        double max=0;
        for(int i=0;i<100;i++) {
            actor.move(0,0,1.0/120,i==0);
            max=Math.max(max,actor.feet().y());
        }
        assertTrue(max>.6 && max<.83,()->"peak "+actor.feet());
        assertTrue(actor.grounded());
        for(int i=0;i<100;i++) actor.move(0,-PlayPlayer.RUN,1.0/120,false);
        assertTrue(actor.feet().z()>.375 && actor.feet().z()<.48,()->actor.feet().toString());
    }

    @Test void oldBlueprintSchemaDefaultsAperturesAndWallHeight() {
        var plan=BlueprintIO.decode("""
            {"schema":1,"id":"old","revision":0,"elevationMm":0,
            "elements":[["wall","wall",0,[[0,0],[12,0]],true],
            ["opening","door","wall",2,2,0,2100,0,"DOOR","HINGE_LEFT",1]],"paint":[],"graphics":[]}
            """);
        assertEquals(0,plan.get("wall",Wall.class).heightMm());
        assertTrue(plan.get("door",Opening.class).leaf());
        assertFalse(plan.get("door",Opening.class).open());
    }
}
