package village.region;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class RegionBlueprintTest {
    private static RegionDesign design;
    private static RegionNetwork network;
    private static RegionGround ground;

    @BeforeAll
    static void loadMasterPlan() {
        design = RegionDesign.load();
        network = new RegionNetwork(design);
        ground = new RegionGround(design, network);
    }

    @Test
    void bothBayParcelsAndBusinessZonesHaveConnectedAccess() {
        assertEquals(2920, design.width());
        assertEquals(2720, design.depth());
        Set<String> lots = design.plots().stream().map(RegionDesign.Plot::id).collect(Collectors.toSet());
        assertEquals(IntStream.rangeClosed(1, 11).mapToObj(i -> "R" + i).collect(Collectors.toSet()), lots);
        assertEquals(design.plots().size(), lots.size());
        for (var lot : design.plots()) {
            assertTrue(lot.area().width() >= 100 && lot.area().depth() >= 100, lot.id());
            assertTrue(lot.houseWidth() >= 20 && lot.houseDepth() >= 15, lot.id());
        }
        assertEquals(network.roads.values().stream().filter(r -> !r.design().type().equals("trail")).count(),
            network.connectedAutomotiveRoads().size());
        RegionAudit.access(design, network).forEach((id, edge) -> assertTrue(edge < 0, id + " approach " + edge));
    }

    @Test
    void roadProfilesClearTerrainAndSpanEveryWaterCrossing() {
        for (var trace : RegionAudit.trace(design, network, ground, false)) {
            var standards = network.roads.get(trace.id()).standards();
            assertTrue(trace.maxGrade() <= standards.maxGrade() + 0.02f, trace.toString());
            assertTrue(trace.radius() >= standards.radius() - 0.03f, trace.toString());
            assertEquals(standards.width(), trace.width());
            assertEquals(0f, trace.wetWithoutStructure(), trace.toString());
            assertTrue(trace.highestObstruction() <= 0.05f, trace.toString());
            assertTrue(trace.minClearance() >= 3, trace.toString());
        }
        assertEquals(2, network.crossings.stream().filter(c -> c.design().kind().equals("road")).count());
        assertEquals(1, network.crossings.stream().filter(c -> c.design().kind().equals("foot")).count());
        network.crossings.forEach(c -> {
            assertTrue(c.start() >= 0);
            assertTrue(c.end() <= network.roads.get(c.design().road()).path().length());
        });
    }

    @Test
    void majorLandmarksHaveActualElevationAndPersistentCameras() {
        assertTrue(ground.height(1522.5f, 62.5f) > 335);
        assertTrue(ground.height(1400, 440) >= 150);
        assertTrue(ground.height(1762.5f, 2370) >= 122);
        assertEquals(3, design.tours().size());
        assertTrue(design.views().stream().map(RegionDesign.View::id).distinct().count() >= 15);
        for (var view : design.views()) {
            if (!view.mode().equals("eye")) continue;
            var at = view.position();
            var water = network.waterAt.nearest(at.x(), at.z());
            if (water != null && water.position().offset() < water.position().width() / 2) {
                assertTrue(ground.walkHeight(at.x(), at.z()) + 1.65f > water.position().y(), view.id());
            }
        }
    }
}
