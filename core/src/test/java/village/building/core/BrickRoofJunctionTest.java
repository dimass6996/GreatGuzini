package village.building.core;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static village.building.core.BrickRoofJunction.Bounds;
import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.Plane;

class BrickRoofJunctionTest {
    private final BuildingStandard standard=BuildingStandard.load();
    private final Area bay=new Area(0,0,6,6);
    private final Roof porch=new Roof("roof",0,bay,RoofForm.GABLE,Dir.EAST,1100,0,180);
    private final Plane surface=new Plane("roof",-.15,-.15,3.15,3.15,2.75,.18,
        Dir.EAST,1.1,RoofForm.GABLE,false,0,3);

    @Test void porchAbutsOutsideOfTallerFacadeWhileFreeEdgesKeepTheirOverhangs() {
        var gableSide=new Wall("facade",1,edge(0,6,6,6),true);
        assertEquals(List.of(new Bounds(-.15,-.15,3.15,2.85)),visible(gableSide));
    }

    @Test void aPartialAnnexWallTrimsOnlyTheSharedSpan() {
        var side=new Wall("facade",1,edge(0,0,0,3),true);
        var slope=new Roof("roof",0,bay,RoofForm.SHED,Dir.WEST,1100,0,180);
        var plane=new Plane("roof",-.15,-.15,3.15,3.15,2.75,.18,Dir.WEST,1.1,
            RoofForm.SHED,false,0,3);
        var plan=new Blueprint("Annex",0,0,Map.of(side.id(),side),Map.of(),List.of());
        assertEquals(List.of(new Bounds(.15,-.15,3.15,3.15),new Bounds(-.15,1.65,.15,3.15)),
            BrickRoofJunction.visible(standard,plan,slope,plane));
    }

    @Test void aBearingWallBelowTheRoofKeepsItsExposedEave() {
        var support=new Wall("bearing",0,edge(0,0,6,0),true);
        assertEquals(List.of(new Bounds(-.15,-.15,3.15,3.15)),visible(support));
    }

    private List<Bounds> visible(Wall wall) {
        var plan=new Blueprint("Porch",0,0,Map.of(wall.id(),wall),Map.of(),List.of());
        return BrickRoofJunction.visible(standard,plan,porch,surface);
    }
    private static Edge edge(int x,int z,int X,int Z) {return new Edge(new Grid(x,z),new Grid(X,Z));}
}
