package village.building.art;

import org.junit.jupiter.api.Test;
import village.building.core.BuildingStandard;
import village.building.core.CoreGeometry;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static village.building.core.Construction.*;

class CountrysideDetailTest {
    private final BuildingStandard standard = BuildingStandard.load();
    private final Map<String, CountrysideCatalog.Model> catalog = CountrysideCatalog.load(true);

    @Test void allElevenNativeVariantsReferToPreparedFiles() {
        assertEquals(11,catalog.size());
        for (var variant : catalog.values()) {
            assertNotNull(getClass().getResource("/"+CountrysideCatalog.RESOURCES+variant.file()));
            assertTrue(variant.triangles() > 0);
        }
    }

    @Test void threeFinishesHaveStableIdsAndUniqueTints() {
        var variants = CountrysideFinishes.load().woods();
        assertEquals(List.of("countryside.wood.natural","countryside.wood.honey","countryside.wood.dark"),
            variants.stream().map(CountrysideFinishes.Wood::id).toList());
        assertEquals(3, variants.stream().map(CountrysideFinishes.Wood::timber).distinct().count());
    }

    @Test void glazingAndLiftLeafMatchExistingOpeningDimensions() {
        assertEquals("countryside.window", compatible(Hole.WINDOW,2,1790,true,Motion.NONE).getFirst());
        assertEquals("countryside.partition-window", compatible(Hole.WINDOW,2,1790,false,Motion.NONE).getFirst());
        assertEquals("countryside.panorama", compatible(Hole.PANORAMA,4,2200,true,Motion.NONE).getFirst());
        assertEquals("countryside.partition-panorama", compatible(Hole.PANORAMA,4,2200,false,Motion.NONE).getFirst());
        assertEquals("countryside.gate", compatible(Hole.GARAGE,6,2500,true,Motion.LIFT).getFirst());
        assertTrue(compatible(Hole.PANORAMA,4,2100,true,Motion.NONE).isEmpty());
    }

    @Test void mirroredDoorsPreserveTheLogicalSwingAndPartitionDepth() {
        assertEquals(List.of("countryside.door"),compatible(Hole.DOOR,2,2100,true,Motion.HINGE_RIGHT));
        assertEquals(List.of("countryside.door-right"),compatible(Hole.DOOR,2,2100,true,Motion.HINGE_LEFT));
        assertEquals(List.of("countryside.partition-door"),compatible(Hole.DOOR,2,2100,false,Motion.HINGE_RIGHT));
        assertEquals(List.of("countryside.partition-door-right"),compatible(Hole.DOOR,2,2100,false,Motion.HINGE_LEFT));
    }

    private List<String> compatible(Hole kind, int width, int height, boolean exterior, Motion swing) {
        var wall = new Wall("wall",0,new Edge(new Grid(0,0),new Grid(12,0)),exterior);
        var opening = new Opening("opening","wall",2,width,0,height,0,kind,swing,1);
        var plan = new Blueprint("test-fit",0,0,Map.of("wall",wall,"opening",opening),Map.of(),List.of());
        var world = new CoreGeometry(standard,CountrysideStudy.GROUND).derive(plan);
        var result = new ArrayList<String>();
        for (var variant : catalog.values()) {
            try {
                result.add(CountrysideCatalog.mount(variant,opening,world).model().id());
            } catch (IllegalArgumentException ignored) {
                // Incompatible variants are filtered by the same fit check as in the visual lab.
            }
        }
        return result;
    }
}
