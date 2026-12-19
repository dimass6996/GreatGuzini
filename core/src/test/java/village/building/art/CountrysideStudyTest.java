package village.building.art;

import org.junit.jupiter.api.Test;
import village.building.core.BlueprintIO;
import village.building.core.BuildingStandard;
import village.building.core.Construction;
import village.building.core.CorePhysics;
import village.building.core.CoreGeometry.V;
import village.building.core.CoreSurfaces;
import village.building.core.CoreValidator;

import static org.junit.jupiter.api.Assertions.*;

class CountrysideStudyTest {
    private final BuildingStandard standard = BuildingStandard.load();
    private final CoreValidator validator = new CoreValidator(standard, CountrysideStudy.GROUND);

    @Test void assemblyRoundTripsWithTheSameCollisionAndSeparateGable() {
        var plan = CountrysideStudy.plan(standard);
        var original = validator.inspect(plan, true);
        assertTrue(original.valid(), () -> original.issues().toString());
        var restored = BlueprintIO.decode(BlueprintIO.encode(plan));
        assertEquals(plan, restored);
        assertEquals(original.world().bodies(), validator.inspect(restored, true).world().bodies());
        assertEquals("936B49", restored.paint().get("end-panel:EXTERIOR").rgb());
        assertEquals(1, original.world().closures().size());
    }

    @Test void authoredModelsFitTheExactOpeningAndPostContracts() {
        var plan = CountrysideStudy.plan(standard);
        var world = validator.inspect(plan, false).world();
        var catalog = CountrysideCatalog.load();
        CountrysideStudy.MODELS.forEach((element, variant) -> {
            var model = catalog.get(variant);
            assertNotNull(getClass().getResource("/" + CountrysideCatalog.RESOURCES + model.file()));
            assertEquals(variant, CountrysideCatalog.mount(model, plan.elements().get(element), world).model().id());
        });
        assertThrows(IllegalArgumentException.class,
            () -> CountrysideCatalog.mount(catalog.get("countryside.window"), plan.elements().get("door"), world));
    }

    @Test void theExistingPlayerBodyCanUseTheDoorAndSteps() {
        var world = validator.inspect(CountrysideStudy.plan(standard), false).world();
        var physics = new CorePhysics(standard, world);
        var approach = new V(4.5, CountrysideStudy.GROUND.height(4.5, -1.65), -1.65);
        assertTrue(physics.move(approach, 0, 2.6).z() < 0);
        physics.toggle("door");
        V inside = physics.move(approach, 0, 2.6);
        assertTrue(inside.z() > .85, () -> inside.toString());
        assertEquals(0, inside.y(), 1e-6);
    }

    @Test void fullAndHalfDeckSurfacesHaveNoDoubleFaceAtTheSeam() {
        var plan = CountrysideStudy.plan(standard);
        var world = validator.inspect(plan, false).world();
        var faces = CoreSurfaces.build(standard, plan, world).values().stream().flatMap(java.util.Collection::stream);
        assertFalse(faces.anyMatch(f -> (f.owner().equals("right-floor") || f.owner().equals("half-floor"))
            && f.slot() == Construction.Slot.END && f.vertices().stream().allMatch(v -> Math.abs(v.z()-3) < 1e-6)));
    }
}
