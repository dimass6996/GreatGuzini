package village.physics.lab;

import village.physics.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;

import static village.physics.PhysicsBody.Type.DYNAMIC;
import static village.physics.PhysicsWorld.*;

final class LabBenchmark {
    private static final int TICKS = 300;

    static void run(Path directory) throws IOException {
        var csv = new StringBuilder("bodies,phase,samples,mean_ms,p95_ms,p99_ms,mean_active,mean_contact_pairs,rss_mib,heap_mib\n");
        for (int size : PhysicsFixtures.LOADS) {
            try (var world = new PhysicsWorld(PhysicsConfig.DEFAULT)) {
                new PhysicsFixtures(world, PhysicsFixtures.Zone.LOAD, size);
                for (int i = 0; i < 80; i++) {
                    if (i % 40 == 0) energize(world);
                    world.stepOne();
                }
                measure(csv, world, size, "active");
                for (int i = 0; i < 900; i++) world.stepOne();
                measure(csv, world, size, "15s-after-impulses");
            }
            try (var world = new PhysicsWorld(PhysicsConfig.DEFAULT)) {
                placeSleepingBaseline(world, size);
                for (int i = 0; i < 300; i++) world.stepOne();
                if (world.counts().sleeping() != size) throw new IllegalStateException("Sleeping baseline did not settle");
                measure(csv, world, size, "sleeping-baseline");
            }
        }
        Files.writeString(directory.resolve("physics-steps.csv"), csv);
        Files.writeString(directory.resolve("churn.csv"), churn());
    }

    static void energize(PhysicsWorld world) {
        for (var body : world.bodies()) if (body.spec().type() == DYNAMIC) {
            int id = body.spec().id();
            float x = id % 2 == 0 ? 1.15f : -1.15f;
            float z = id % 3 == 0 ? -.7f : .45f;
            world.enqueue(new Apply(id, Action.IMPULSE, new PhysicsShape.Point(x, 4.2f, z)));
        }
    }

    private static void placeSleepingBaseline(PhysicsWorld world, int size) {
        var wood = PhysicsMaterial.defaults().get("wood");
        var ground = new PhysicsShape.Box(27, .6f, 22);
        world.add(new PhysicsBody.Spec(world.nextId(), PhysicsBody.Type.STATIC, ground, PhysicsPose.at(0, -.3f, 0), 0,
            wood, CollisionLayer.TERRAIN));
        for (int i = 0; i < size; i++) {
            var pose = PhysicsPose.at(i % 25 - 12, .32f, i / 25 - 9.5f);
            world.add(new PhysicsBody.Spec(world.nextId(), DYNAMIC, PhysicsFixtures.LOAD_BODY, pose, 2, wood, CollisionLayer.ITEM));
        }
    }

    private static void measure(StringBuilder csv, PhysicsWorld world, int size, String phase) {
        var steps = new long[TICKS];
        int moving = 0, contactPairs = 0, samples = 0;
        for (int i = 0; i < TICKS; i++) {
            if (phase.equals("active") && i % 48 == 0) energize(world);
            world.stepOne();
            steps[i] = world.stepNanos();
            if (i % 10 == 0) {
                var counts = world.counts();
                moving += counts.active();
                contactPairs += counts.contactPairs();
                samples++;
            }
        }
        csv.append(String.format(Locale.ROOT, "%d,%s,%d,%.5f,%.5f,%.5f,%.2f,%.2f,%.2f,%.2f%n",
            size, phase, TICKS, mean(steps), percentile(steps, .95), percentile(steps, .99),
            (double) moving / samples, (double) contactPairs / samples, rss(), heap()));
    }

    private static String churn() {
        var out = new StringBuilder("batch,add_remove_pairs,elapsed_ms,live_shapes,live_bodies,rss_mib,heap_mib\n");
        var shape = new PhysicsShape.Compound(java.util.List.of(
            new PhysicsShape.Child(new PhysicsShape.Box(1, 1, 1), PhysicsPose.at(0, 0, 0)),
            new PhysicsShape.Child(new PhysicsShape.Sphere(.4f), PhysicsPose.at(.5f, 0, 0))));
        var mat = PhysicsMaterial.defaults().get("wood");
        try (var world = new PhysicsWorld(PhysicsConfig.DEFAULT)) {
            for (int batch = 1; batch <= 5; batch++) {
                long start = System.nanoTime();
                for (int i = 0; i < 2000; i++) {
                    int id = world.nextId();
                    world.add(new PhysicsBody.Spec(id, DYNAMIC, shape, PhysicsPose.at(0, 2, 0), 2, mat, CollisionLayer.ITEM));
                    world.stepOne();
                    world.remove(id);
                }
                out.append(String.format(Locale.ROOT, "%d,2000,%.3f,%d,%d,%.2f,%.2f%n", batch,
                    (System.nanoTime() - start) / 1e6, world.counts().shapes(), world.bodies().size(), rss(), heap()));
            }
        }
        return out.toString();
    }

    static double percentile(long[] samples, double quantile) {
        var sorted = samples.clone();
        Arrays.sort(sorted);
        return sorted[(int) Math.ceil(sorted.length * quantile) - 1] / 1e6;
    }

    static double mean(long[] samples) { return Arrays.stream(samples).average().orElse(0) / 1e6; }
    static double heap() { return (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1048576d; }

    static double rss() {
        try {
            for (String line : Files.readAllLines(Path.of("/proc/self/status"))) if (line.startsWith("VmRSS:"))
                return Long.parseLong(line.split("\\s+")[1]) / 1024d;
        } catch (IOException ignored) {
            return Double.NaN;
        }
        return Double.NaN;
    }
}
