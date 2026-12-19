package village.building.core;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;
import static village.building.core.PlayCatalog.*;

class RoofAssemblyTest {
    private final BuildingStandard s=BuildingStandard.load();
    private final Ground ground=(x,z)->-.17;

    @Test void threeBaysHaveOneContinuousPitchAndSaveTheirIndependentSections() {
        for(boolean northSouth:List.of(false,true)) {
            var play=plot(northSouth,2);
            Dir up=northSouth?Dir.SOUTH:Dir.EAST;
            for(int i=0;i<2;i++) shoulders(play,northSouth,i);
            var roofsBefore=play.plan().all(Roof.class);
            place(play,Part.RIDGE,coord(northSouth,6,0),up,null,"");
            place(play,Part.RIDGE,coord(northSouth,6,6),up,null,"");
            List<Roof> roof=play.plan().all(Roof.class);
            assertEquals(6,roof.size());
            assertEquals(roofsBefore,roof.subList(0,4));
            for(Roof r:roof.subList(4,6)) {
                assertEquals(1100,r.liftMm());
                assertEquals(550,r.riseMm());
                assertTrue(RoofProfiles.shoulders(r,roof));
            }
            assertTrue(play.world().closures().isEmpty(),"roof sections must never create gables automatically");
            for(Roof a:roof) for(Roof b:roof) if(a!=b) {
                var seam=RoofProfiles.sharedEdge(a.area(),b.area());
                if(seam!=null) assertTrue(RoofProfiles.match(a,b,seam));
            }
            assertEquals(play.plan(),BlueprintIO.decode(BlueprintIO.encode(play.plan())));
        }
    }

    @Test void aRaisedRidgeCanBridgeTheOpenBayButCannotFloatFromOneShoulder() {
        var play=plot(false,1,false);
        var west=place(play,Part.SHED,new Grid(0,0),Dir.EAST,null,"");
        var snap=snap(new Grid(6,0),Dir.EAST,null,"");
        var refused=play.preview(Part.RIDGE,snap,null);
        assertFalse(refused.allowed());
        assertTrue(refused.reason().contains("both sides"));
        place(play,Part.SHED,new Grid(12,0),Dir.WEST,null,"");
        place(play,Part.RIDGE,new Grid(6,0),Dir.EAST,null,"");
        assertFalse(play.world().floors().get(0).containsKey(new Grid(8,2)));
        long before=play.plan().revision();
        assertTrue(play.delete(west).contains("both sides"));
        assertEquals(before,play.plan().revision());
    }

    @Test void explicitPanelHasItsOwnGeometryFinishAndRemoval() {
        var play=plot(false,1);
        shoulders(play,false,0);
        place(play,Part.RIDGE,new Grid(6,0),Dir.EAST,null,"");
        var seat=RoofProfiles.panelSeats(s,play.plan()).stream()
            .filter(q->q.edge().equals(new Edge(new Grid(6,0),new Grid(12,0)))).findFirst().orElseThrow();
        var before=play.plan().all(Roof.class);
        var panel=place(play,Part.GABLE_PANEL,seat.edge().a(),Dir.SOUTH,seat.edge(),seat.key());
        var id=panel.owned().getFirst();
        assertEquals(before,play.plan().all(Roof.class));
        assertEquals(1,play.world().closures().size());
        var volume=play.world().closures().getFirst();
        assertEquals(id,volume.id());
        assertTrue(volume.contains(new V(4.5,3.8,0)));
        assertFalse(volume.contains(new V(4.5,4.6,0)));
        PlaySnaps.Hit hit=new PlaySnaps(s).aim(play.world(),new PlaySnaps.Ray(new V(4.5,3.7,-2),new V(0,0,1)),false);
        assertEquals(id,hit.id());
        assertFalse(play.preview(Part.GABLE_PANEL,snap(seat.edge().a(),Dir.SOUTH,seat.edge(),seat.key()),null).allowed());
        assertEquals("Gable panel finish changed",play.repaintGable(id));
        assertEquals(before,play.plan().all(Roof.class));
        assertEquals(Set.of(id),play.plan().paint().values().stream().map(Paint::element).collect(java.util.stream.Collectors.toSet()));
        assertEquals(play.plan(),BlueprintIO.decode(BlueprintIO.encode(play.plan())));
        Piece roof=play.owner(seat.roof().id());
        assertTrue(play.delete(roof).contains("attachment"));
        assertTrue(play.delete(panel).startsWith("Removed"));
        assertTrue(play.world().closures().isEmpty());
        assertEquals(before,play.plan().all(Roof.class));
    }

    @Test void oppositeSlopesMustActuallyMeetAtTheSameElevation() {
        var play=plot(false,1);
        place(play,Part.SHED,new Grid(0,0),Dir.EAST,null,"");
        place(play,Part.SHED,new Grid(12,0),Dir.EAST,null,"");
        var candidate=play.preview(Part.RIDGE,snap(new Grid(6,0),Dir.EAST,null,""),null);
        assertFalse(candidate.allowed());
        assertTrue(candidate.proposal().report().issues().stream().anyMatch(i->i.code().equals("ROOF_SEAM")));
    }

    @Test void v2RoofLoadsWithOriginalProfileAndWithoutAnImplicitGable() {
        var old=CoreExamples.all(s).getFirst();
        String json=BlueprintIO.encode(old.plan()).replaceFirst("\"schema\": "+BlueprintIO.SCHEMA,"\"schema\": 2")
            .replaceAll("(\"GABLE\", \"SOUTH\", 2100, 260, 180), 0","$1");
        Blueprint restored=BlueprintIO.decode(json);
        assertEquals(old.plan().all(Roof.class),restored.all(Roof.class));
        assertTrue(new CoreGeometry(s,old.ground()).derive(restored).closures().isEmpty());
    }

    private PlayConstruction plot(boolean transpose,int rows) {return plot(transpose,rows,true);}

    private PlayConstruction plot(boolean transpose,int rows,boolean center) {
        var play=new PlayConstruction(s,ground,PlayConstruction.empty(),UNLIMITED);
        for(int b=0;b<rows*6;b+=6) for(int x:new int[]{0,6,12}) {
            if(x==6 && !center) continue;
            place(play,Part.FOUNDATION,coord(transpose,x,b),Dir.SOUTH,null,"");
            var edge=new Edge(coord(transpose,x,b==0?0:rows*6),coord(transpose,x+6,b==0?0:rows*6));
            place(play,Part.WALL,edge.a(),transpose?Dir.EAST:Dir.SOUTH,edge,"");
        }
        return play;
    }

    private void shoulders(PlayConstruction play,boolean transpose,int row) {
        place(play,Part.SHED,coord(transpose,0,row*6),transpose?Dir.SOUTH:Dir.EAST,null,"");
        place(play,Part.SHED,coord(transpose,12,row*6),transpose?Dir.NORTH:Dir.WEST,null,"");
    }

    private static Grid coord(boolean transpose,int a,int b) {return transpose?new Grid(b,a):new Grid(a,b);}

    private Piece place(PlayConstruction play,Part part,Grid anchor,Dir dir,Edge edge,String host) {
        var proposal=play.preview(part,snap(anchor,dir,edge,host),null);
        assertTrue(proposal.allowed(),()->part+" "+proposal.reason());
        assertTrue(play.place(proposal));
        return play.plan().all(Piece.class).getLast();
    }

    private static PlaySnaps.Snap snap(Grid anchor,Dir dir,Edge edge,String host) {
        return new PlaySnaps.Snap(anchor,0,dir,edge,host,new V(anchor.x()*.5,0,anchor.z()*.5));
    }
}
