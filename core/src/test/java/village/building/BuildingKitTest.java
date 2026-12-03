package village.building;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class BuildingKitTest {
    private final BuildingKit kit = new BuildingKit();
    private final BuildingSerializer codec = new BuildingSerializer();
    private final BuildingValidator validator = new BuildingValidator(kit);
    private final BuildingAssembler assembler = new BuildingAssembler(kit);

    @Test void allThreePlansAndExtensionMeetJoinAndSupportConstraints() {
        for (String id : List.of("estate", "cottage", "ribbon", "ribbon-expanded")) {
            var plan = codec.example(id);
            assembler.fitFoundation(plan, BuildingKitLab.GROUND);
            var report = validator.validate(plan, BuildingKitLab.GROUND);
            assertTrue(report.problems().isEmpty(), id + ": " + report.problems());
            assertTrue(report.matchedSockets() > 40);
            assertTrue(report.foundationSamples() > 120);
            assertTrue(report.roofSeams() > 2);
            assertTrue(plan.parts.stream().allMatch(part -> part.version == kit.part(part.part).version()));
        }
    }

    @Test void rejectsMissingCornerRoofOpeningAndFoundationSupport() {
        var estate = codec.example("estate");
        estate.parts.removeIf(part -> part.x == 0 && part.y == 0 && part.z == 0 && part.part.equals("corner-ext"));
        assertTrue(validator.validate(estate, null).problems().stream().anyMatch(s -> s.contains("Open or conflicting socket")));
        var cottage = codec.example("cottage");
        cottage.parts.removeIf(part -> part.part.startsWith("roof-gable") && part.x == 3.5f);
        assertTrue(validator.validate(cottage, null).problems().stream().anyMatch(s -> s.contains("Roof run gap")));
        var ribbon = codec.example("ribbon");
        ribbon.parts.removeIf(part -> part.id.equals("ribbon-entry-frame"));
        ribbon.parts.removeIf(part -> part.part.startsWith("roof-flat") && part.x == 4 && part.z == 4);
        ribbon.parts.removeIf(part -> part.part.startsWith("slab") && part.x == 0 && part.y == 0 && part.z == 0);
        var errors = validator.validate(ribbon, (x,z) -> -4).problems();
        assertTrue(errors.stream().anyMatch(s -> s.contains("opening-ext-door")));
        assertTrue(errors.stream().anyMatch(s -> s.contains("Open flat roof")));
        assertTrue(errors.stream().anyMatch(s -> s.contains("Foundation outside ground envelope")));
        assertTrue(errors.stream().anyMatch(s -> s.contains("Unexpected gap or sealed void in deck")));
    }

    @Test void closedDoorBlocksAndOpenDoorAllowsPassage() {
        var estate = codec.example("estate");
        var entry = estate.parts.stream().filter(p -> p.id.equals("estate-entry-leaf")).findFirst().orElseThrow();
        var space = new BuildingAssembler.WalkSpace(assembler.assemble(estate), BuildingKitLab.GROUND);
        assertTrue(space.canEnter(entry.x + .50f, entry.z, 0));
        entry.open = 0;
        assertFalse(space.canEnter(entry.x + .50f, entry.z, 0));
        assertFalse(space.canEnter(4.0f, .15f, 0), "Body crosses a structural wall");
        var garage = codec.example("cottage");
        var vehicleDoor = garage.parts.stream().filter(p -> p.id.equals("cottage-garage-leaf")).findFirst().orElseThrow();
        var garageSpace = new BuildingAssembler.WalkSpace(assembler.assemble(garage), BuildingKitLab.GROUND);
        assertFalse(garageSpace.canEnter(vehicleDoor.x + 1.5f, vehicleDoor.z, 0));
        vehicleDoor.open = 1;
        assertTrue(garageSpace.canEnter(vehicleDoor.x + 1.5f, vehicleDoor.z, 0));
    }

    @Test void staircaseReachesUpperSlabThroughActualOpening() {
        var plan = codec.example("estate");
        var space = new BuildingAssembler.WalkSpace(assembler.assemble(plan), BuildingKitLab.GROUND,
            kit.fixtureCollisions(plan));
        float previous = 0;
        for (int step = 0; step < 43; step++) {
            float x = 9.125f, z = 2.9f + .1f * step;
            assertTrue(space.canEnter(x,z,previous), "Step blocked at z=" + z + ", floor=" + previous);
            float floor = space.floor(x,z,previous);
            assertTrue(floor >= previous - .001f);
            previous = floor;
        }
        assertEquals(3.0f, previous, .001f);
    }

    @Test void garageClearanceFitsTheActualCarAndAnOpenedDoor() {
        var cottage = codec.example("cottage");
        var gate = cottage.parts.stream().filter(p -> p.id.equals("cottage-garage-leaf")).findFirst().orElseThrow();
        gate.open = 1;
        var car = kit.fixtures.get("scale-car").collision().getFirst();
        float side = (car.maxX() - car.minX()) / 2;
        float length = (car.maxZ() - car.minZ()) / 2;
        assertTrue(side < 1.5f && car.maxY() < 2.5f);
        var blockers = assembler.assemble(cottage).stream()
            .filter(part -> part.definition().support().isEmpty())
            .flatMap(part -> part.definition().collision().stream().map(part::worldBox)).toList();
        for (float z = -2; z < 5.2f; z += .2f) {
            var sweep = new BuildingPartDefinition.Bounds(10.5f - side, .02f, z - length,
                10.5f + side, car.maxY(), z + length);
            assertTrue(blockers.stream().noneMatch(bounds -> bounds.overlaps(sweep,.01f)), "Obstructed garage at z=" + z);
        }
    }

    @Test void appearanceEditAndExpansionRoundTripWithoutChangingOtherBlueprints(@TempDir Path temp) throws IOException {
        var estate = codec.example("estate");
        var originalEstate = codec.encode(estate);
        var ribbon = codec.example("ribbon");
        BuildingEdits.facadeColor(ribbon);
        BuildingEdits.facadeMaterial(ribbon);
        BuildingEdits.facadeMaterial(ribbon);
        BuildingEdits.roof(ribbon);
        BuildingEdits.frames(ribbon);
        BuildingEdits.moveStripes(ribbon);
        BuildingEdits.addWindow(ribbon, kit);
        assertEquals("wall-ext-window", ribbon.parts.stream().filter(p -> p.id.equals("ribbon-edit")).findFirst().orElseThrow().part);
        validator.validate(ribbon, null).requireValid();
        var grown = BuildingEdits.extend(ribbon, codec.example("ribbon-expanded"));
        assertSame(ribbon.appearance, grown.appearance);
        assertTrue(grown.parts.size() > ribbon.parts.size());
        var before = ribbon.parts.stream().filter(p -> p.id.equals("ribbon-entry")).findFirst().orElseThrow();
        assertSame(before, grown.parts.stream().filter(p -> p.id.equals("ribbon-entry")).findFirst().orElseThrow());
        assertEquals("BRICK", grown.appearance.slots.get("wallExterior").pattern.name());
        assertEquals("557b78", grown.appearance.slots.get("windowFrame").color);
        assertNotEquals(ribbon.appearance.slots.get("roof").color, estate.appearance.slots.get("roof").color);
        assertEquals(3, grown.appearance.graphics.getFirst().repeat);
        assertEquals(2.92f, grown.appearance.graphics.getFirst().v);
        var filename = temp.resolve("custom.json");
        codec.save(filename,grown);
        var copy = codec.load(filename);
        assertEquals(codec.encode(grown), codec.encode(copy));
        validator.validate(copy, null).requireValid();
        assertEquals(originalEstate, codec.encode(estate));
        assertTrue(Files.size(filename) < 120000);
    }

    @Test void partitionFinishesAndFurnitureAreIndependentBlueprintData() {
        var plan = codec.example("estate");
        var room = plan.parts.stream().filter(p -> !p.reverseFinish.isEmpty()).findFirst().orElseThrow();
        assertNotEquals(plan.appearance.material(room.finish, "wallInterior").color,
            plan.appearance.material(room.reverseFinish, "wallInterior").color);
        var copy = codec.decode(codec.encode(plan));
        assertEquals(plan.fixtures.size(), copy.fixtures.size());
        var chair = copy.fixtures.stream().filter(p -> p.prop.equals("armchair")).findFirst().orElseThrow();
        chair.y += 1;
        assertTrue(validator.validate(copy, null).problems().contains("Fixture lacks floor support " + chair.id));
    }

    @Test void rejectsTooManyFacadeTexturesAndPreservesOpenings() {
        var plan = codec.example("ribbon");
        var layers = new ArrayList<>(plan.appearance.graphics);
        for (String hash : List.of("a".repeat(64), "b".repeat(64))) {
            var layer = new FacadeGraphicLayer();
            layer.shape = FacadeGraphicLayer.Shape.IMAGE;
            layer.textureHash = hash;
            layers.add(layer);
        }
        plan.appearance.graphics = layers;
        assertTrue(validator.validate(plan, null).problems().contains("Maximum one unique image per blueprint"));
        var aperture = kit.part("wall-ext-garage");
        assertFalse(aperture.collision().stream().anyMatch(box -> box.covers(2f,.15f,0) && box.minY() < 2.50f));
        assertEquals(.3f, kit.part("wall-ext-4").dimensions().z);
        assertEquals(.1f, kit.part("wall-int-4").dimensions().z);
    }

    @Test void everyModuleHasPortableGlbAndShapeMetadata() throws IOException {
        for (var definition : kit.parts.values()) {
            try (var stream = BuildingKit.resource(definition.model())) {
                assertArrayEquals(new byte[]{'g','l','T','F'}, stream.readNBytes(4), definition.id());
            }
            assertTrue(definition.triangles() >= 12, definition.id());
            assertEquals(0f, definition.pivot().len2(), definition.id());
            assertTrue(definition.slots().stream().allMatch(kit.slots::contains), definition.id());
        }
    }
}
