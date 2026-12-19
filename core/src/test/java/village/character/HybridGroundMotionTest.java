package village.character;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.math.Vector3;
import org.junit.jupiter.api.Test;
import village.physics.*;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

final class HybridGroundMotionTest {
    private static final PhysicsMaterial MATERIAL = PhysicsMaterial.defaults().get("wood");

    private static HybridSettings settings() {
        var path = Path.of(HybridGroundMotionTest.class.getResource("/character-physics/hybrid.json").getPath());
        return HybridSettings.read(new FileHandle(path.toFile()));
    }

    private static void box(PhysicsWorld world, Vector3 center, Vector3 size, CollisionLayer layer) {
        world.add(new PhysicsBody.Spec(world.nextId(), PhysicsBody.Type.STATIC,
            new PhysicsShape.Box(size.x, size.y, size.z),
            PhysicsPose.at(center.x, center.y, center.z), 0, MATERIAL, layer));
    }

    private static void floor(PhysicsWorld world) {
        box(world, new Vector3(0, -.3f, 0), new Vector3(40, .6f, 40), CollisionLayer.TERRAIN);
    }

    private static void advance(PhysicsWorld world, CharacterWalk walk, float forward, float right,
                                boolean running, int ticks) {
        for (int i = 0; i < ticks; i++) {
            walk.tickHybrid(forward, right, 0, running, false);
            world.stepOne();
        }
    }

    @Test void acceleratesBrakesAndNormalizesDiagonalMovement() {
        try (var world = new PhysicsWorld(PhysicsConfig.DEFAULT)) {
            var tuning = settings();
            var walk = new CharacterWalk(world, new Vector3());
            floor(world);
            walk.place(new Vector3(0, .04f, 0), CharacterWalk.CAPSULE, tuning);
            advance(world, walk, 0, 0, false, 8);
            advance(world, walk, 1, 0, false, 1);
            assertTrue(walk.velocity(new Vector3()).len() < tuning.walkSpeed() * .5f);
            advance(world, walk, 1, 0, false, 40);
            assertEquals(tuning.walkSpeed(), walk.velocity(new Vector3()).z, .015f);
            advance(world, walk, 1, 1, true, 55);
            var diagonal = walk.velocity(new Vector3());
            assertEquals(tuning.runSpeed(), diagonal.len(), .02f);
            assertEquals(-diagonal.x, diagonal.z, .02f);
            advance(world, walk, 0, 0, false, 4);
            var braking = walk.velocity(new Vector3()).len();
            assertTrue(braking > 0 && braking < tuning.runSpeed());
            advance(world, walk, 0, 0, false, 30);
            assertEquals(0, walk.velocity(new Vector3()).len(), .01f);
        }
    }

    @Test void crossesSmallTerrainStepsAndStopsAtWalls() {
        try (var world = new PhysicsWorld(PhysicsConfig.DEFAULT)) {
            var walk = new CharacterWalk(world, new Vector3());
            floor(world);
            box(world, new Vector3(0, .085f, 1.15f), new Vector3(2, .17f, .55f), CollisionLayer.TERRAIN);
            box(world, new Vector3(0, .17f, 1.70f), new Vector3(2, .34f, .55f), CollisionLayer.TERRAIN);
            box(world, new Vector3(0, .9f, 2.45f), new Vector3(2, 1.8f, .1f), CollisionLayer.STRUCTURE);
            walk.place(new Vector3(0, .04f, 0), CharacterWalk.CAPSULE, settings());
            float maxHeight = 0;
            for (int i = 0; i < 145; i++) {
                advance(world, walk, 1, 0, false, 1);
                maxHeight = Math.max(maxHeight, walk.feet(new Vector3()).y);
            }
            assertEquals(.34f + HybridGroundMotion.SKIN, maxHeight, .035f);
            assertTrue(walk.feet(new Vector3()).z > 1.95f);
            assertTrue(walk.feet(new Vector3()).z < 2.17f);
            assertTrue(walk.grounded());
        }
    }

    @Test void jumpsToConfiguredHeightAndStopsOnCeiling() {
        try (var world = new PhysicsWorld(PhysicsConfig.DEFAULT)) {
            var tuning = settings();
            var walk = new CharacterWalk(world, new Vector3());
            floor(world);
            walk.place(new Vector3(0, .04f, 0), CharacterWalk.CAPSULE, tuning);
            advance(world, walk, 0, 0, false, 10);
            float ground = walk.feet(new Vector3()).y;
            walk.tickHybrid(0, 0, 0, false, true);
            world.stepOne();
            float peak = ground;
            for (int i = 0; i < 60; i++) {
                advance(world, walk, 0, 0, false, 1);
                peak = Math.max(peak, walk.feet(new Vector3()).y);
            }
            assertEquals(tuning.jumpHeight(), peak - ground, .018f);
            assertTrue(walk.grounded());

            box(world, new Vector3(0, 1.97f, 0), new Vector3(2, .24f, 2), CollisionLayer.STRUCTURE);
            walk.tickHybrid(0, 0, 0, false, true);
            world.stepOne();
            for (int i = 0; i < 60; i++) {
                advance(world, walk, 0, 0, false, 1);
                assertTrue(walk.feet(new Vector3()).y < .30f);
            }
            assertTrue(walk.grounded());
        }
    }
}
