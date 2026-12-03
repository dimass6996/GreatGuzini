package village.region;

import com.badlogic.gdx.math.Vector3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ForestRendererTest {
    @Test
    void distantWorldCoordinatesDoNotForceAnImpostorForTreesNextToTheCamera() {
        var geometry = new TreeGeometry(0, 0, 1, 5, 9, 7, -5, -5, 5, 5, new long[]{1});
        var first = new ForestPlan.Plant("tree", "spruce", "spruce", 1038, 92, 690, 26, 1, 0, 1, 1, .9f, 1, 5, geometry);
        var second = new ForestPlan.Plant("tree", "spruce", "spruce", 1062, 95, 708, 22, 1, 0, 1, 1, .9f, 1, 5, geometry);
        var bounds = ForestRenderer.chunkBounds(List.of(first, second));

        assertFalse(bounds.contains(Vector3.Zero));
        assertTrue(bounds.contains(new Vector3(1038, 118, 690)));
        assertTrue(bounds.contains(new Vector3(1062, 95, 708)));
        assertEquals(0, ForestRenderer.distanceToChunk(bounds, new Vector3(1036, 94, 687)));
        assertEquals(30, ForestRenderer.distanceToChunk(bounds, new Vector3(bounds.min.x - 30, 94, 687)), 0.001f);
    }
}
