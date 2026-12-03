package village.nature;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class ValleyDesignTest {
    private static ValleyDesign design;
    private static GroundSurface ground;

    @BeforeAll
    static void loadDesign() throws IOException {
        try (InputStream input = ValleyDesignTest.class.getResourceAsStream("/nature/valley.json")) {
            assertNotNull(input);
            design = ValleyDesign.parse(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
        ground = new GroundSurface(design);
    }

    @Test
    void riverDescendsAndKeepsChannelDepthAtAuthoredBends() {
        var sections = design.river().sections();
        for (int index = 1; index < sections.size(); index++) {
            var a = sections.get(index - 1);
            var b = sections.get(index);
            assertTrue(b.distance() > a.distance());
            assertTrue(b.height() <= a.height() + 0.0001f);
            assertTrue(b.width() > 0);
        }
        assertTrue(sections.stream().anyMatch(section -> section.slope() > 1));
        for (var section : sections) {
            if (Math.abs(section.z()) <= 125) {
                assertTrue(ground.height(section.x(), section.z()) < section.height(),
                    "Dry river centre at " + section);
            }
        }
    }

    @Test
    void authoredEyeLevelViewsAreAboveWater() {
        assertEquals(10, design.views().size());
        for (var view : design.views()) {
            if (!view.eye()) continue;
            float x = view.position().x, z = view.position().z;
            var river = design.river().sample(x, z);
            if (river.offset() <= river.width() * 0.5f) {
                assertTrue(ground.height(x, z) + 1.65f > river.height() + 0.025f, view.name());
            }
        }
    }
}
