package village.physics.lab;

import com.badlogic.gdx.math.Vector3;
import village.physics.*;

import java.util.ArrayList;
import java.util.List;

import static village.physics.CollisionLayer.ITEM;
import static village.physics.CollisionLayer.STRUCTURE;
import static village.physics.CollisionLayer.TERRAIN;
import static village.physics.PhysicsBody.Type.*;
import static village.physics.PhysicsShape.*;
import static village.physics.PhysicsWorld.*;

final class PhysicsFixtures {
    enum Zone {
        GRAVITY("A  Gravity and mass"), FRICTION("B  Friction lanes"), SLOPES("C  Slopes"),
        ITEMS("D  Physical items"), STRUCTURES("E  Construction"), LANDSCAPE("F  Terrain seam"), LOAD("G  Load test");
        final String title;
        Zone(String title) { this.title = title; }
    }

    static final int[] ANGLES = {5, 15, 30, 45, 60};
    static final int[] LOADS = {10, 50, 100, 250, 500};
    static final String[] LANES = {"wood", "soil", "asphalt", "ice"};
    static final float DECK_Y = 2.45f;
    static final Box LOAD_BODY = new Box(.60f, .60f, .60f);
    static final Box SLIDER = new Box(.95f, .52f, .95f);
    static final Hull ROCK = new Hull(List.of(new Point(-.44f, -.06f, 0), new Point(.49f, .04f, 0),
        new Point(0, .47f, 0), new Point(0, -.37f, 0), new Point(0, .06f, -.48f), new Point(0, -.04f, .42f)));

    final PhysicsWorld world;
    final List<Integer> laneBodies = new ArrayList<>();
    final List<Integer> slopeBodies = new ArrayList<>();
    final List<Integer> crates = new ArrayList<>();
    final float[] laneDistance = new float[LANES.length];
    int gate, platform, bridge, bridgeProbe, seamProbe;
    private float gateY = 1.25f, platformY = .35f;
    private static final float START = -10;

    PhysicsFixtures(PhysicsWorld world, Zone zone, int load) {
        this.world = world;
        switch (zone) {
            case GRAVITY -> gravity();
            case FRICTION -> friction();
            case SLOPES -> slopes();
            case ITEMS -> items();
            case STRUCTURES -> structures();
            case LANDSCAPE -> landscape();
            case LOAD -> load(load);
        }
    }

    private void gravity() {
        floor(16, 13);
        PhysicsShape[] shapes = {new Box(.9f, .9f, .9f), new Sphere(.47f), new Cylinder(.45f, .95f)};
        for (int i = 0; i < shapes.length; i++) {
            add(shapes[i], -3, 5.2f, -3 + 2.6f * i, 2, "rubber");
            add(shapes[i], 1, 5.2f, -3 + 2.6f * i, 42, "rubber");
        }
        int heavy = add(new Box(1.05f, 1.05f, 1.05f), -5, .55f, 4.3f, 45, "metal");
        add(new Box(.72f, .72f, .72f), 1.8f, .39f, 4.3f, 4, "wood");
        world.schedule(40, new Apply(heavy, Action.IMPULSE, new Point(260, 0, 0)));
    }

    private void friction() {
        for (int i = 0; i < LANES.length; i++) {
            ground(new Box(3.1f, .65f, 28), -5.25f + i * 3.5f, -.325f, 1, LANES[i]);
        }
        launchSliders();
    }

    void launchSliders() {
        for (int old : laneBodies) world.remove(old);
        laneBodies.clear();
        java.util.Arrays.fill(laneDistance, 0);
        for (int i = 0; i < LANES.length; i++) {
            int id = add(SLIDER, -5.25f + i * 3.5f, .29f, START, 8, "wood");
            laneBodies.add(id);
            world.enqueue(new Apply(id, Action.VELOCITY, new Point(0, 0, 6)));
        }
    }

    float sliderDistance(int lane, Vector3 position) {
        laneDistance[lane] = Math.max(laneDistance[lane], world.body(laneBodies.get(lane)).position(position).z - START);
        return laneDistance[lane];
    }

    private void slopes() {
        floor(24, 21);
        for (int i = 0; i < ANGLES.length; i++) {
            float x = slopeX(i);
            float rise = slopeRise(i);
            world.add(spec(STATIC, new Box(3.3f, .30f, 6), PhysicsPose.rotated(x, rise + .22f, 0, Vector3.X, ANGLES[i]),
                0, "stone", STRUCTURE));
            wall(x, .12f, 5, 3.3f, .24f, 3.4f, "wood");
        }
        launchSlopes();
    }

    void launchSlopes() {
        for (int old : slopeBodies) world.remove(old);
        slopeBodies.clear();
        for (int i = 0; i < ANGLES.length; i++) {
            float x = slopeX(i);
            float spawn = slopeRise(i) + 1.1f + (float) Math.sin(Math.toRadians(ANGLES[i])) * 1.5f;
            slopeBodies.add(add(new Sphere(.39f), x - .57f, spawn, -1.05f, 5, "wood"));
            slopeBodies.add(add(new Box(.68f, .68f, .68f), x + .56f, spawn, -1.05f, 5, "wood"));
        }
    }

    static float slopeX(int i) { return -8 + 4 * i; }
    private static float slopeRise(int i) { return (float) Math.sin(Math.toRadians(ANGLES[i])) * 3; }

    private void items() {
        floor(17, 15);
        for (int i = 0; i < 5; i++) {
            crates.add(add(new Box(.97f, .76f, .8f), -4, .45f + .80f * i, -1.8f, 7, "wood"));
            if (i < 4) add(new Box(.84f, .38f, .49f), -.6f, .21f + .41f * i, -2, 13, "stone");
        }
        var barrel = new Cylinder(.52f, 1.34f);
        add(barrel, 3.8f, .71f, -1.5f, 18, "metal");
        add(barrel, 5.2f, .71f, -.5f, 36, "metal");
        var log = new Compound(List.of(new Child(new Cylinder(.31f, 2.45f), PhysicsPose.rotated(0, 0, 0, Vector3.Z, 90)),
            new Child(new Sphere(.22f), PhysicsPose.at(.83f, .22f, .04f))));
        add(log, -3.1f, .94f, 2.3f, 18, "wood");
        add(log, -2.7f, 2.0f, 2.5f, 25, "wood");
        add(new Box(3.65f, .15f, .48f), .45f, .75f, 3.4f, 6, "wood");
        add(new Box(1.9f, .64f, 1.03f), 3.65f, .365f, 3.3f, 120, "stone");
        add(new Box(.85f, .64f, .70f), 2.15f, .36f, -.52f, 3, "soil");
        add(new Capsule(.32f, .73f), 4.0f, 2.5f, .9f, 12, "rubber");
    }

    private void structures() {
        ground(new Box(20, .8f, 16), 0, -1.5f, 0, "soil");
        ground(new Box(7, 1.15f, 14), -6.3f, -.55f, 0, "stone");
        ground(new Box(7, 1.15f, 14), 6.3f, -.55f, 0, "stone");
        bridge = wall(0, DECK_Y - .21f, 1.8f, 9.2f, .42f, 3.15f, "wood");
        wall(-4.4f, 1.02f, 1.8f, .65f, 2.0f, 3.0f, "stone");
        wall(4.4f, 1.02f, 1.8f, .65f, 2.0f, 3.0f, "stone");
        for (int i = 0; i < 8; i++) {
            float h = (i + 1) * .30f;
            wall(-5.65f, h / 2, 5.9f - .37f * i, 1.6f, h, .38f, "stone");
        }
        world.add(spec(STATIC, new Box(2.0f, .24f, 4.8f), PhysicsPose.rotated(5.5f, 1.18f, 3.85f, Vector3.X, 29),
            0, "wood", STRUCTURE));
        wall(-5.6f, 1.32f, -3.4f, 1.9f, 2.6f, .42f, "stone");
        wall(-1.9f, 1.32f, -3.4f, 1.35f, 2.6f, .42f, "stone");
        wall(-3.75f, 2.65f, -3.4f, 3.3f, .38f, .47f, "wood");
        wall(-5.2f, 2.85f, -5.0f, 4.3f, .18f, 3.4f, "wood");
        gate = world.add(spec(KINEMATIC, new Box(2.12f, 2.40f, .26f), PhysicsPose.at(-3.6f, 1.25f, -3.4f),
            0, "metal", CollisionLayer.KINEMATIC)).spec().id();
        platform = world.add(spec(KINEMATIC, new Box(2.35f, .32f, 2.35f), PhysicsPose.at(4.7f, .35f, -3.3f),
            0, "metal", CollisionLayer.KINEMATIC)).spec().id();
        bridgeProbe = add(new Sphere(.48f), .2f, 5.4f, 1.5f, 8, "rubber");
        add(new Box(.66f, .66f, .66f), 4.65f, 3.0f, -3.3f, 12, "wood");
        int missile = add(new Sphere(.3f), -3.5f, .45f, -6.2f, 5, "stone");
        world.schedule(24, new Apply(missile, Action.IMPULSE, new Point(0, 0, 24)));
    }

    void moveMechanisms(boolean open) {
        if (gate == 0) return;
        float targetGate = open ? 3.75f : 1.25f, targetPlatform = open ? 1.7f : .35f;
        if (gateY != targetGate && world.body(gate) != null) {
            gateY += Math.clamp(targetGate - gateY, -.035f, .035f);
            world.enqueue(new MoveKinematic(gate, PhysicsPose.at(-3.6f, gateY, -3.4f)));
        }
        if (platformY != targetPlatform && world.body(platform) != null) {
            platformY += Math.clamp(targetPlatform - platformY, -.018f, .018f);
            world.enqueue(new MoveKinematic(platform, PhysicsPose.at(4.7f, platformY, -3.3f)));
        }
    }

    private void landscape() {
        int cells = 12;
        float spacing = .75f, half = cells * spacing / 2;
        var heights = new ArrayList<Float>();
        var triangles = new ArrayList<Point>();
        for (int z = 0; z <= cells; z++)
            for (int x = 0; x <= cells; x++) heights.add(terrain(-2 * half + x * spacing, -half + z * spacing));
        float middle = (java.util.Collections.min(heights) + java.util.Collections.max(heights)) / 2;
        world.add(spec(STATIC, new Heightfield(cells + 1, cells + 1, spacing, heights), PhysicsPose.at(-half, middle, 0),
            0, "grass", TERRAIN));
        for (int z = 0; z < cells; z++) for (int x = 0; x < cells; x++) {
            var a = point(x * spacing, -half + z * spacing);
            var b = point((x + 1) * spacing, a.z());
            var c = point(a.x(), a.z() + spacing);
            var d = point(b.x(), c.z());
            triangles.addAll(List.of(a, c, b, b, c, d));
        }
        world.add(spec(STATIC, new TriangleMesh(triangles), PhysicsPose.at(0, 0, 0), 0, "gravel", TERRAIN));
        ground(new Box(22, .48f, 12), 0, -1.14f, 0, "soil");
        for (int i = 0; i < 5; i++) {
            int id = add(i % 2 == 0 ? ROCK : new Sphere(.40f), -5.5f - .25f * i, 2.75f + .4f * i,
                -2.5f + 1.28f * i, 9, "stone");
            world.schedule(60 + i * 5, new Apply(id, Action.VELOCITY, new Point(2.7f, 0, 0)));
        }
        seamProbe = add(new Sphere(.31f), -1.35f, 1.6f, .55f, 4, "rubber");
        world.schedule(65, new Apply(seamProbe, Action.VELOCITY, new Point(4.7f, 0, 0)));
    }

    static float terrain(float x, float z) {
        return .44f * (float) Math.sin(x * .48 + z * .24) + .28f * (float) Math.cos(z * .8) - .08f * x;
    }

    private static Point point(float x, float z) { return new Point(x, terrain(x, z), z); }

    private void load(int count) {
        floor(12, 12);
        wall(0, .9f, -6, 12, 1.8f, .25f, "metal");
        wall(0, .9f, 6, 12, 1.8f, .25f, "metal");
        wall(-6, .9f, 0, .25f, 1.8f, 12, "metal");
        wall(6, .9f, 0, .25f, 1.8f, 12, "metal");
        for (int i = 0; i < count; i++) {
            int col = i % 10, row = i / 10 % 10, stack = i / 100;
            add(LOAD_BODY, (col - 4.5f) * .91f, .32f + .67f * stack, (row - 4.5f) * .91f, 2, "wood");
        }
    }

    private void floor(float width, float depth) { ground(new Box(width, .6f, depth), 0, -.3f, 0, "stone"); }

    private void ground(PhysicsShape shape, float x, float y, float z, String material) {
        world.add(spec(STATIC, shape, PhysicsPose.at(x, y, z), 0, material, TERRAIN));
    }

    private int wall(float x, float y, float z, float w, float h, float d, String material) {
        return world.add(spec(STATIC, new Box(w, h, d), PhysicsPose.at(x, y, z), 0, material, STRUCTURE)).spec().id();
    }

    private int add(PhysicsShape shape, float x, float y, float z, float mass, String material) {
        return world.add(spec(DYNAMIC, shape, PhysicsPose.at(x, y, z), mass, material, ITEM)).spec().id();
    }

    PhysicsBody.Spec spec(PhysicsBody.Type type, PhysicsShape shape, PhysicsPose pose, float mass, String material,
                          CollisionLayer layer) {
        return new PhysicsBody.Spec(world.nextId(), type, shape, pose, mass, PhysicsMaterial.defaults().get(material), layer,
            layer.mask(), type == DYNAMIC && mass > 0 ? .08f : 0);
    }
}
