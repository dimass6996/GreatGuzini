package village.physics;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.BufferUtils;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static village.physics.CollisionLayer.*;
import static village.physics.PhysicsBody.Type.*;
import static village.physics.PhysicsShape.*;
import static village.physics.PhysicsWorld.*;

class PhysicsWorldTest {
    private static final PhysicsMaterial WOOD = PhysicsMaterial.defaults().get("wood");
    private static final PhysicsMaterial STONE = PhysicsMaterial.defaults().get("stone");
    private static final PhysicsMaterial GRAVEL = PhysicsMaterial.defaults().get("gravel");
    private static final PhysicsQueries.Filter SOLIDS = PhysicsQueries.Filter.SOLIDS;

    @Test void invalidNativeVelocityDoesNotPoisonTheNextPublishedPose() {
        try (var world = world()) {
            int id=add(world,DYNAMIC,new Box(1.7f,.5f,4),0,1,0,1100,VEHICLE,STONE);
            add(world,STATIC,new Box(12,.5f,12),0,-.25f,0,0,TERRAIN,STONE);
            var body=world.body(id);
            world.stepOne();
            var lastGood=body.state().pose();
            body.rigid.setLinearVelocity(new Vector3(Float.NaN,0,0));
            world.stepOne();
            assertEquals(lastGood,body.state().pose());
            assertEquals(Vector3.Zero,body.velocity(new Vector3()));
            steps(world,60);
            assertEquals(.25f,body.state().pose().y(),.025f);
            assertTrue(world.queries().contacts(id,TERRAIN.bit()).size()>0);
        }
    }

    @Test void frameRates30And60And144ProduceSameStateAfter120Ticks() {
        var baseline = runFrames(60);
        assertEquals(baseline, runFrames(30));
        assertEquals(baseline, runFrames(144));
    }

    private Snapshot runFrames(int fps) {
        try (var world = world()) {
            int ball = add(world, DYNAMIC, new Sphere(.3f), 0, 3, 0, 5, ITEM, WOOD);
            add(world, STATIC, new Box(40, 1, 25), 0, -.5f, 0, 0, TERRAIN, STONE);
            world.schedule(20, new Apply(ball, Action.IMPULSE, new Point(11, 0, 0)));
            world.schedule(55, new Apply(ball, Action.FORCE, new Point(42, 18, 5)));
            world.schedule(90, new Spawn(new PhysicsBody.Spec(37, STATIC, new Box(.3f, 3, 3),
                PhysicsPose.at(4, 1.5f, 0), 0, STONE, STRUCTURE)));
            world.schedule(115, new Remove(37));
            for (int i = 0; i < fps * 2; i++) world.advance(1.0 / fps);
            assertEquals(120, world.tick());
            assertEquals(0, world.droppedSteps());
            return world.snapshot();
        }
    }

    @Test void timeScalePauseExactlyOneStepAndCatchUpAreControlledOutsideBullet() {
        try (var world = world()) {
            world.setPaused(true);
            assertEquals(0, world.advance(2));
            assertEquals(0, world.tick());
            world.stepOne();
            assertEquals(1, world.tick());
            world.setPaused(false);
            world.setTimeScale(.25);
            assertEquals(1, world.advance(4 * PhysicsConfig.STEP));
            world.setTimeScale(1);
            assertEquals(5, world.advance(2));
            assertEquals(115, world.droppedSteps());
            assertEquals(7, world.tick());
        }
    }

    @Test void gravityIgnoresMassAndVisualInterpolationUsesAdjacentTicks() {
        try (var world = world()) {
            int light = add(world, DYNAMIC, new Sphere(.4f), -2, 12, 0, 1, ITEM, WOOD);
            int heavy = add(world, DYNAMIC, new Sphere(.4f), 2, 12, 0, 100, ITEM, WOOD);
            steps(world, 30);
            float y = position(world, heavy).y;
            assertEquals(y, position(world, light).y, 1e-6);
            assertEquals(12 - 9.81f * 30 * 31 / (2 * 60 * 60), y, 1e-4);
            assertEquals(-4.905f, world.body(heavy).velocity(new Vector3()).y, 1e-5);
            world.advance(PhysicsConfig.STEP * .5);
            float drawY = world.body(heavy).interpolate(world.alpha(), new Matrix4()).getTranslation(new Vector3()).y;
            assertEquals(y + 4.905f / 120, drawY, 1e-4);
        }
    }

    @Test void sameImpulseChangesLightVelocityMoreAndCollisionTransfersMomentum() {
        try (var world = new PhysicsWorld(new PhysicsConfig(0, 5, 12))) {
            int light = add(world, DYNAMIC, new Box(1, 1, 1), -5, 1, 0, 2, ITEM, WOOD);
            int heavy = add(world, DYNAMIC, new Box(1, 1, 1), 0, 1, 0, 10, ITEM, WOOD);
            world.enqueue(new Apply(light, Action.IMPULSE, new Point(12, 0, 0)));
            world.enqueue(new Apply(heavy, Action.IMPULSE, new Point(12, 0, 0)));
            world.stepOne();
            assertEquals(6, world.body(light).velocity(new Vector3()).x, 1e-5);
            assertEquals(1.2f, world.body(heavy).velocity(new Vector3()).x, 1e-5);
            steps(world, 90);
            assertTrue(world.body(heavy).velocity(new Vector3()).x > 1.2f);
            assertTrue(world.body(light).velocity(new Vector3()).x < 6);
        }
    }

    @Test void elevatedDeckCatchesBodyAndCanBeRemovedAndReplacedDuringSimulation() {
        try (var world = world()) {
            int floor = add(world, STATIC, new Box(12, .5f, 12), 0, -.25f, 0, 0, TERRAIN, STONE);
            int ball = add(world, DYNAMIC, new Sphere(.4f), 0, 5, 0, 4, ITEM, WOOD);
            steps(world, 10);
            int deck = world.nextId();
            world.enqueue(new Spawn(new PhysicsBody.Spec(deck, STATIC, new Box(8, .4f, 2),
                PhysicsPose.at(0, 2.8f, 0), 0, WOOD, STRUCTURE)));
            steps(world, 120);
            assertEquals(3.4, position(world, ball).y, .025);
            var support = world.queries().surfaceBelow(ball, 10, SOLID);
            assertEquals(deck, support.id());
            assertEquals(3, support.point().y, .005f);
            assertTrue(world.queries().contacts(ball, SOLID).stream().anyMatch(c -> c.surface().id() == deck));
            world.enqueue(new Remove(deck));
            world.enqueue(new Apply(ball, Action.FORCE, new Point(0, -1, 0)));
            steps(world, 120);
            assertEquals(.4, position(world, ball).y, .025);
            assertEquals(floor, world.queries().surfaceBelow(ball, 10, SOLID).id());
            assertNull(world.body(deck));
            assertFalse(world.remove(deck));
        }
    }

    @Test void removingSupportWakesBody() {
        try (var world = world()) {
            int base = add(world, STATIC, new Box(5, 1, 5), 0, -.5f, 0, 0, TERRAIN, STONE);
            int object = add(world, DYNAMIC, new Box(.8f, .8f, .8f), 0, 2, 0, 3, ITEM, WOOD);
            steps(world, 300);
            assertFalse(world.body(object).active());
            world.remove(base);
            steps(world, 30);
            assertTrue(position(world, object).y < 0);
        }
    }

    @Test void addingObstacleWakesOnlyNearbyFilteredBodies() {
        try (var world = world()) {
            add(world, STATIC, new Box(18, 1, 18), 0, -.5f, 0, 0, TERRAIN, STONE);
            int nearby = add(world, DYNAMIC, new Box(1, 1, 1), 0, 1, 0, 4, ITEM, WOOD);
            int far = add(world, DYNAMIC, new Box(1, 1, 1), 6, 1, 0, 4, ITEM, WOOD);
            steps(world, 300);
            assertEquals(2, world.counts().sleeping());
            add(world, STATIC, new Box(.3f, 1.4f, 1), .5f, .7f, 0, 0, STRUCTURE, STONE);
            assertTrue(world.body(nearby).active());
            assertFalse(world.body(far).active());
        }
    }

    @Test void sleepingBodyWakesWithImpulseAndLayerMaskIsTwoSided() {
        try (var world = world()) {
            add(world, STATIC, new Box(18, 1, 18), 0, -.5f, 0, 0, TERRAIN, STONE);
            world.add(new PhysicsBody.Spec(world.nextId(), STATIC, new Box(4, .4f, 4), PhysicsPose.at(0, 2, 0),
                0, STONE, STRUCTURE, CHARACTER.bit(), 0));
            int ball = add(world, DYNAMIC, new Sphere(.32f), 0, 4, 0, 2, ITEM, WOOD);
            steps(world, 330);
            assertEquals(.32, position(world, ball).y, .02);
            assertEquals(1, world.counts().sleeping());
            world.enqueue(new Apply(ball, Action.IMPULSE, new Point(0, 7, 0)));
            steps(world, 4);
            assertTrue(world.body(ball).active());
            assertTrue(position(world, ball).y > .45);
        }
    }

    @Test void raySweepAndOverlapUseWorldSpaceExclusionAndMaterial() {
        try (var world = world()) {
            int upper = add(world, STATIC, new Box(3, 1, 3), 0, 2, 0, 0, STRUCTURE, WOOD);
            int lower = add(world, STATIC, new Box(4, 1, 4), 0, -.5f, 0, 0, TERRAIN, STONE);
            var start = new Vector3(0, 6, 0);
            var end = new Vector3(0, -5, 0);
            var queries = world.queries();
            var hit = queries.raycast(start, end, SOLIDS);
            assertEquals(upper, hit.id());
            assertEquals(WOOD, hit.material());
            assertEquals(3.5, hit.distance(), .001);
            assertEquals(Vector3.Y, hit.normal());
            assertEquals(lower, queries.raycast(start, end, new PhysicsQueries.Filter(SOLID, upper)).id());
            assertEquals(List.of(upper, lower), queries.raycastAll(start, end, SOLIDS).stream().map(PhysicsQueries.Hit::id).toList());
            var sweep = queries.sweep(new Sphere(.5f), PhysicsPose.at(0, 6, 0), PhysicsPose.at(0, -5, 0), SOLIDS);
            assertEquals(upper, sweep.id());
            assertEquals(3, sweep.distance(), .02);
            var volume = new Sphere(.5f);
            assertTrue(queries.overlap(volume, PhysicsPose.at(0, 2.7f, 0), SOLIDS).stream().anyMatch(p -> p.id() == upper));
            assertTrue(queries.overlap(volume, PhysicsPose.at(0, 2.7f, 0), new PhysicsQueries.Filter(SOLID, upper)).isEmpty());
        }
    }

    @Test void triggerAndSensorReportContactsWithoutSupportingTheFallingObject() {
        for (var layer : List.of(TRIGGER, SENSOR)) try (var world = world()) {
            int trigger = add(world, STATIC, new Box(3, 2, 3), 0, 2, 0, 0, layer, STONE);
            int item = add(world, DYNAMIC, new Sphere(.3f), 0, 4, 0, 4, ITEM, WOOD);
            int floor = add(world, STATIC, new Box(6, 1, 6), 0, -.5f, 0, 0, TERRAIN, STONE);
            boolean detected = false;
            for (int i = 0; i < 100; i++) {
                world.stepOne();
                if (world.queries().contacts(item, layer.bit()).stream().anyMatch(c -> c.surface().id() == trigger)) detected = true;
            }
            assertTrue(detected, layer.toString());
            assertEquals(.3f, position(world, item).y, .02);
            assertEquals(floor, world.queries().surfaceBelow(item, 10, SOLID).id());
        }
    }

    @Test void kinematicBodyRaisesDynamicLoadThroughContacts() {
        try (var world = world()) {
            int pad = add(world, PhysicsBody.Type.KINEMATIC, new Box(3, .4f, 3), 0, 0, 0, 0, CollisionLayer.KINEMATIC, STONE);
            int crate = add(world, DYNAMIC, new Box(.6f, .6f, .6f), 0, 1, 0, 7, ITEM, WOOD);
            steps(world, 90);
            assertEquals(.5, position(world, crate).y, .03);
            for (int i = 1; i <= 90; i++) {
                world.enqueue(new MoveKinematic(pad, PhysicsPose.at(0, i * .02f, 0)));
                world.stepOne();
            }
            assertEquals(1.8, position(world, pad).y, .001);
            assertEquals(2.3, position(world, crate).y, .08);
        }
    }

    @Test void actualHeightfieldAndTriangleMeshJoinAndRayNormalsMatchPlane() {
        try (var world = world()) {
            var heightfield = new Heightfield(3, 3, 1, List.of(1f, 1f, 1f, 1.2f, 1.2f, 1.2f, 1.4f, 1.4f, 1.4f));
            var a = new Point(0, 1, -1);
            var b = new Point(3, 1, -1);
            var c = new Point(0, 1.4f, 1);
            var d = new Point(3, 1.4f, 1);
            add(world, STATIC, heightfield, -1, 1.2f, 0, 0, TERRAIN, GRAVEL);
            add(world, STATIC, new TriangleMesh(List.of(a, c, b, b, c, d)), 0, 0, 0, 0, TERRAIN, STONE);
            for (float x : new float[]{-.5f, -.001f, .001f, .5f}) {
                var hit = world.queries().raycast(new Vector3(x, 6, .35f), new Vector3(x, -6, .35f), SOLIDS);
                assertNotNull(hit);
                assertEquals(1.27, hit.point().y, .001);
                assertEquals(.9806, hit.normal().y, .001);
            }
            int sphere = add(world, DYNAMIC, new Sphere(.25f), -.75f, 1.48f, 0, 2, ITEM, WOOD);
            world.enqueue(new Apply(sphere, Action.VELOCITY, new Point(2.5f, 0, 0)));
            for (int i = 0; i < 40; i++) {
                world.stepOne();
                assertTrue(position(world, sphere).y > 1.2f, "unexpected seam drop on tick " + i);
            }
            assertTrue(position(world, sphere).x > .2f);
        }
    }

    @Test void realNativeShapesStayFiniteAndTheirOwnershipBalancesOverRepeatedWorlds() {
        int initialBytes = nativeBufferBytes();
        var hull = new Hull(List.of(new Point(-.5f, -.4f, -.5f), new Point(.5f, -.4f, -.5f),
            new Point(0, -.4f, .5f), new Point(0, .6f, 0)));
        var compound = new Compound(List.of(new Child(hull, PhysicsPose.at(0, 0, 0)),
            new Child(new Sphere(.3f), PhysicsPose.at(.4f, .3f, 0))));
        for (int run = 0; run < 6; run++) {
            var world = world();
            try (world) {
                add(world, STATIC, new Heightfield(2, 2, 20, List.of(0f, 0f, 0f, 0f)), 0, 0, 0, 0, TERRAIN, STONE);
                var dynamic = List.of(hull, compound, new Cylinder(.4f, .8f), new Capsule(.3f, .5f));
                var ids = new ArrayList<Integer>();
                for (int i = 0; i < 20; i++) ids.add(add(world, DYNAMIC, dynamic.get(i % dynamic.size()), (i % 5 - 2) * 2,
                    2, (i / 5 - 1.5f) * 2, i + 1, ITEM, WOOD));
                steps(world, 220);
                for (var state : world.snapshot().bodies()) {
                    var p = state.pose();
                    assertTrue(Float.isFinite(p.x() + p.y() + p.z() + p.qw() + state.velocity().x()));
                    assertTrue(p.y() > -.25f, state.toString());
                }
                ids.forEach(world::remove);
                assertEquals(1, world.counts().shapes());
            }
            assertDoesNotThrow(world::close);
            assertThrows(IllegalStateException.class, world::stepOne);
            assertEquals(initialBytes, nativeBufferBytes());
        }
    }

    private static int nativeBufferBytes() {
        com.badlogic.gdx.utils.GdxNativesLoader.load();
        return BufferUtils.getAllocatedBytesUnsafe();
    }

    private static PhysicsWorld world() { return new PhysicsWorld(PhysicsConfig.DEFAULT); }

    private static Vector3 position(PhysicsWorld world, int id) { return world.body(id).position(new Vector3()); }

    private static void steps(PhysicsWorld world, int n) {
        for (int i = 0; i < n; i++) world.stepOne();
    }

    private static int add(PhysicsWorld world, PhysicsBody.Type type, PhysicsShape shape, float x, float y, float z, float mass,
                           CollisionLayer layer, PhysicsMaterial material) {
        int id = world.nextId();
        world.add(new PhysicsBody.Spec(id, type, shape, PhysicsPose.at(x, y, z), mass, material, layer));
        return id;
    }
}
