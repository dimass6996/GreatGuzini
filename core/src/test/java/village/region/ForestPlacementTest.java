package village.region;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import village.assets.AssetCatalog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ForestPlacementTest {
    private static final ForestIndex.Spacing SPACING = new ForestIndex.Spacing(1.5f, 1.5f, 0.7f);
    private static ForestPlan study;

    @BeforeAll
    static void loadStudy() throws IOException {
        var design = RegionDesign.load();
        var network = new RegionNetwork(design);
        try (var source = ForestPlacementTest.class.getResourceAsStream("/ASSET_CATALOG.json")) {
            var catalog = new AssetCatalog(new String(source.readAllBytes(), StandardCharsets.UTF_8));
            study = new ForestPlan(design, new RegionGround(design, network), network, catalog, true);
        }
    }

    @Test
    void spacingUsesMeanDensityAndTheLargerOfBothLimits() {
        var a = tree(0, 0, 1, .30f, .8f);
        var b = tree(0, 0, 2, .40f, 1f);
        assertEquals(4.5f, SPACING.distance(a, b), .00001f);
        var c = tree(0, 0, .6f, 4, .2f);
        var d = tree(0, 0, .7f, 7, .8f);
        assertEquals(11 * (1.5f - .7f * .5f), SPACING.distance(c, d), .00001f);
        assertEquals(SPACING.distance(c, d), SPACING.distance(d, c));
    }

    @Test
    void aLargeLowDensityNeighbourCanConflictAcrossSeveralCells() {
        var index = new ForestIndex(8, SPACING);
        index.add(tree(36, 0, 2, 29, .12f));
        assertTrue(index.conflicts(tree(0, 0, .4f, 3, .81f)));
        assertFalse(index.conflicts(tree(-3, 0, .4f, 3, .81f)));
    }

    @Test
    void everyStudyPairSatisfiesTheFormulaAndEveryTreeClearsTheMasks() {
        for (int i = 0; i < study.trees.size(); i++) {
            var a = study.trees.get(i);
            assertFalse(study.excluded(a));
            assertTrue(a.density() > 0 && a.density() <= 1);
            for (int j = i + 1; j < study.trees.size(); j++) {
                var b = study.trees.get(j);
                double dx = a.x() - b.x(), dz = a.z() - b.z();
                assertTrue(Math.hypot(dx, dz) + .00001 >= SPACING.distance(a, b));
            }
        }
        assertEquals(0, study.density(1068, 716), .00001);
    }

    @Test
    void aHumanSizeColliderCanWalkAcrossTheStudyAndCannotEnterAnAdultStem() {
        var tree = study.trees.stream().filter(t -> t.species().equals("spruce")).findFirst().orElseThrow();
        assertFalse(study.canStand(tree.x(), tree.z(), .36f));
        var path = ForestWalk.path(study);
        assertTrue(path.size() > 100);
        for (int i = 1; i < path.size(); i++) assertTrue(ForestWalk.segmentClear(study, path.get(i - 1), path.get(i)));
        assertTrue(path.stream().anyMatch(p -> study.density(p.x(), p.z()) >= .8f));
    }

    private static ForestPlan.Plant tree(float x, float z, float trunk, float crown, float density) {
        var geometry = new TreeGeometry(0, 0, trunk, crown, 8, crown, -crown, -crown, crown, crown, new long[]{1});
        return new ForestPlan.Plant("test", "spruce", "spruce", x, 0, z, 15, 1, 0, 1, 1, density, trunk, crown, geometry);
    }
}
