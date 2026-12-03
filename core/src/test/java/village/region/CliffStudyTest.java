package village.region;

import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.Matrix4;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.HashMap;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CliffStudyTest {
    private static RegionDesign design;
    private static RegionNetwork network;
    private static RegionGround ground;
    private static CliffStudy.Plotted plotted;

    @BeforeAll
    static void layout() {
        design = RegionDesign.load();
        network = new RegionNetwork(design);
        ground = new RegionGround(design, network);
        plotted = CliffStudy.design(design, network, ground);
    }

    @Test
    void profilesUseTheSpecifiedStepAndScreeFunctions() {
        var shelves = List.of(new CliffDefinition.Shelf(5, 6, 1, 0));
        assertEquals(.5f, CliffProfile.baseOffset(5, .1f, shelves), .00001f);
        assertEquals(3.55f, CliffProfile.baseOffset(5.5f, .1f, shelves), .00001f);
        assertEquals(6.6f, CliffProfile.baseOffset(6, .1f, shelves), .00001f);
        assertEquals(11.25f, CliffModulePlacer.spacing(10, 20, .25f), .00001f);
        assertEquals(.7 / Math.E, ScreeGenerator.probability(6, .7f, 6), .00001f);
    }

    @Test
    void lengthSamplingAndSeedProduceTheSameMesh() {
        var spline = plotted.spline();
        assertTrue(spline.length() >= 150 && spline.length() <= 250);
        var frames = spline.frames();
        float step = frames.get(1).s() - frames.getFirst().s();
        for (int i = 1; i < frames.size(); i++) {
            var a = frames.get(i - 1);
            var b = frames.get(i);
            assertEquals(step, b.s() - a.s(), .00006f);
            assertEquals(0, b.tx() * b.nx() + b.tz() * b.nz(), .00001f);
        }
        var again = CliffStudy.design(design, network, ground);
        assertEquals(plotted.surface().columns(), again.surface().columns());
    }

    @Test
    void naturalTerracesPinchOutWhileQuarryBenchesRemainContinuous() {
        var natural = CliffDefinition.loadStudy("natural-terrace");
        var naturalSpline = new CliffSpline(natural);
        var naturalProfile = new CliffProfile(natural, naturalSpline,
            new CliffProtection(design, network, natural.protection()));
        for (int i = 0; i < natural.shelves().size(); i++) {
            int band = i;
            var widths = naturalSpline.frames().stream().map(f -> naturalProfile.shelves(f).get(band).width()).toList();
            assertTrue(widths.contains(0f), "Every natural terrace must pinch out somewhere");
            assertTrue(widths.stream().anyMatch(w -> w > 2), "Every natural terrace must have a visible stretch");
            assertTrue(widths.stream().anyMatch(w -> w > 0 && w < .6f), "Terrace ends must taper");
        }

        var quarry = CliffDefinition.loadStudy("stepped-quarry");
        var quarrySpline = new CliffSpline(quarry);
        var quarryProfile = new CliffProfile(quarry, quarrySpline,
            new CliffProtection(design, network, quarry.protection()));
        assertTrue(quarrySpline.frames().stream().flatMap(f -> quarryProfile.shelves(f).stream()).allMatch(b -> b.width() > 2));
    }

    @Test
    void presetsReuseTheMeshPathAndReduceTheTriangleBudget() {
        var original = plotted.surface();
        int originalFaces = original.triangles(0, original.columns().size() - 1, 1).size();
        assertEquals(6, CliffDefinition.presets().size());
        for (String preset : CliffDefinition.presets()) {
            var definition = CliffDefinition.loadStudy(preset);
            var variant = CliffStudy.design(design, network, ground, definition);
            var surface = variant.surface();
            int last = surface.columns().size() - 1;
            var faces = surface.triangles(0, last, 1);
            assertTrue(faces.size() < originalFaces, preset);
            assertEquals(original.bounds().min.z, surface.bounds().min.z, 7, preset);
            assertTrue(faces.stream().allMatch(face -> face.normal().len2() > .99f), preset);
        }
    }

    @Test
    void integratedCliffsHaveClosedCrossSectionsAndClearTheCascade() {
        var fitted = new RegionGround(design, network);
        var scenes = RegionGeology.fit(design, network, fitted);
        var definitions = scenes.stream().map(CliffStudy.Plotted::definition).toList();
        assertEquals(28, CliffDefinition.verifyRegionCoverage(design, definitions));
        assertTrue(scenes.size() > 28, "Separate slopes and rims need independent sections");
        for (var scene : scenes) {
            var surface = scene.surface();
            var faces = surface.triangles(0, surface.columns().size() - 1, 1);
            var edges = new HashMap<Set<Vector3>, Integer>();
            for (var face : faces) {
                edges.merge(Set.of(face.a(), face.b()), 1, Integer::sum);
                edges.merge(Set.of(face.b(), face.c()), 1, Integer::sum);
                edges.merge(Set.of(face.c(), face.a()), 1, Integer::sum);
            }
            assertTrue(edges.values().stream().allMatch(count -> count == 2), scene.definition().id());
        }
        assertEquals(0, CliffAudit.cascadeObstruction(network, fitted, CliffDefinition.cascadeBed()), .1);
    }

    @Test
    void footprintPlacementSettlesAnElevatedBoulderAcrossAllBaseSamples() {
        float x = 1190, z = 1620, groundY = ground.height(x, z);
        var footprint = List.of(new Vector3(-2, 0, -2), new Vector3(2, 0, -2),
            new Vector3(2, 0, 2), new Vector3(-2, 0, 2), new Vector3(0, 0, 0));
        var boulder = new CliffAssets.Model("test-boulder", 8, 3, List.of(), footprint, List.of(), List.of());
        var placement = new NaturalPlacement(ground, CliffDefinition.placementPolicy());
        var initial = new Matrix4().setToTranslation(x, groundY + 3, z);
        var result = placement.ground("test", boulder, initial, 1, true);
        assertNotNull(result);
        assertNotEquals(initial, result.transform());
        assertEquals(1, result.contact().baseRatio());
        assertTrue(result.contact().maxGap() < -1);
    }

    @Test
    void wallFitsAroundRoadsAndItsLowerLodKeepsChunkBoundaries() {
        var cols = plotted.surface().columns();
        var mesh = plotted.surface();
        var near = mesh.triangles(20, 42, 1);
        var far = mesh.triangles(20, 42, 4);
        assertTrue(far.size() < near.size() / 2);
        for (int index : new int[]{20, 42}) for (var v : cols.get(index).vertices()) {
            assertTrue(far.stream().anyMatch(t -> t.a().equals(v) || t.b().equals(v) || t.c().equals(v)));
        }
        var fitted = new RegionGround(design, network);
        fitted.fitCliffTerrain(mesh);
        for (var trace : RegionAudit.trace(design, network, fitted, false)) {
            assertTrue(trace.highestObstruction() <= .05f, trace.toString());
            assertEquals(0, trace.wetWithoutStructure(), trace.toString());
        }
        for (var a : design.plots()) {
            var p = a.area().center();
            assertEquals(ground.height(p.x(), p.z()), fitted.height(p.x(), p.z()));
        }
    }

    @Test
    void collisionUsesTheTrianglesAndStopsAWalkThroughAVerticalFace() {
        var collision = new CliffCollision();
        var a = new Vector3(1, 1, 1);
        var b = new Vector3(1, 1, 9);
        var c = new Vector3(1, 8, 1);
        var d = new Vector3(8, 8, 1);
        collision.add(List.of(new CliffMeshGenerator.Triangle(a, b, c, 0, false),
            new CliffMeshGenerator.Triangle(c, new Vector3(1, 8, 9), d, 1, true)));
        assertTrue(collision.blocks(.78f, 3, 1, .36f));
        assertFalse(collision.blocks(.62f, 3, 1, .36f));
        assertTrue(collision.intersectsSegment(new Vector3(0, 3, 3), new Vector3(2, 3, 3)));
        assertEquals(8, collision.upper(2, 3, 0, 1).y());
    }
}
