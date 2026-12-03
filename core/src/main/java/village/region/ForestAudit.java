package village.region;

import village.assets.AssetCatalog;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Exports measured stand statistics and the data behind the review maps. */
public final class ForestAudit {
    private ForestAudit() {}

    public static void main(String[] args) throws IOException {
        boolean study = args.length > 0 && args[0].equals("study");
        long startTime = System.nanoTime();
        var design = RegionDesign.load();
        var network = new RegionNetwork(design);
        var ground = new RegionGround(design, network);
        AssetCatalog catalog;
        try (InputStream source = ForestAudit.class.getResourceAsStream("/ASSET_CATALOG.json")) {
            if (source == null) throw new IllegalStateException("Missing asset catalogue");
            catalog = new AssetCatalog(new String(source.readAllBytes(), StandardCharsets.UTF_8));
        }
        var plan = new ForestPlan(design, ground, network, catalog, study);
        System.out.printf(Locale.ROOT, "Terrain and planting %.2f s%n", (System.nanoTime() - startTime) / 1e9);
        Map<String, Integer> hist = new TreeMap<>();
        Map<String, float[]> heights = new LinkedHashMap<>();
        Map<String, Integer> models = new TreeMap<>();
        var gaps = new ArrayList<Float>();
        var centres = new ArrayList<Float>();
        var densities = new ArrayList<Float>();
        for (var tree : plan.trees) {
            if (plan.conflicts(tree) || plan.excluded(tree)) throw new IllegalStateException("Tree violates placement rules " + tree);
            hist.merge(tree.forest(), 1, Integer::sum);
            models.merge(tree.model(), 1, Integer::sum);
            centres.add(plan.nearest(tree, false));
            gaps.add(plan.nearest(tree, true));
            densities.add(tree.density());
            var pair = heights.computeIfAbsent(tree.species(), id -> new float[]{Float.POSITIVE_INFINITY, 0});
            pair[0] = Math.min(pair[0], tree.height());
            pair[1] = Math.max(pair[1], tree.height());
        }
        System.out.printf(Locale.ROOT, "%d trees%n", plan.trees.size());
        System.out.printf(Locale.ROOT, "%d trees inside the 150 m study square%n",
            plan.trees.stream().filter(t -> plan.study.contains(t.x(), t.z())).count());
        canopy("Whole study square", plan.squareCanopy());
        canopy("Whole camera sample", plan.studyCanopy(0));
        canopy("Dense only (density >= 0.8)", plan.studyCanopy(0.8f));
        hist.forEach((key, count) -> System.out.printf("%s\t%d%n", key, count));
        heights.forEach((key, pair) -> System.out.printf(Locale.ROOT, "%s\t%.1f–%.1f m%n", key, pair[0], pair[1]));
        models.forEach((key, count) -> System.out.printf("%s\t%d%n", key, count));
        System.out.printf("Young trees %d%n", plan.trees.stream().filter(t -> t.species().equals("young")).count());
        distribution("Nearest trunk centre, m", centres);
        distribution("Nearest free trunk gap, m", gaps);
        distribution("Local density", densities);
        var walk = ForestWalk.path(plan);
        if (walk.isEmpty()) throw new IllegalStateException("No traversable path across the study");
        double length = 0;
        for (int i = 1; i < walk.size(); i++) {
            var a = walk.get(i - 1);
            var b = walk.get(i);
            length += Math.hypot(a.x() - b.x(), a.z() - b.z());
        }
        System.out.printf(Locale.ROOT, "Walk %.1f m with 0.72 m body width, %d segments, %s to %s%n",
            length, walk.size() - 1, walk.getFirst(), walk.getLast());
        for (var view : design.views()) {
            if (!view.mode().equals("eye") || (study && !view.id().startsWith("forest-study"))) continue;
            var p = view.position();
            var clear = ForestWalk.nearby(plan, p.x(), p.z(), 12, 0.45f);
            if (clear == null) System.out.printf("Blocked camera %s%n", view.id());
            else if (p.x() != clear.x() || p.z() != clear.z()) System.out.printf("Move camera %s to %.2f %.2f%n",
                view.id(), clear.x(), clear.z());
        }
        if (args.length < 2) return;
        Path destination = Path.of(args[1]);
        Files.createDirectories(destination);
        try (var writer = Files.newBufferedWriter(destination.resolve("trees.tsv"))) {
            writer.write("x\ty\tz\theight\tcrown\ttype\tspecies\tmodel\ttrunk\tdensity\n");
            for (var t : plan.trees) {
                writer.write(String.format(Locale.ROOT, "%.4f\t%.4f\t%.4f\t%.4f\t%.4f\t%s\t%s\t%s\t%.4f\t%.5f%n",
                    t.x(), t.y(), t.z(), t.height(), t.crownRadius(), t.forest(), t.species(), t.model(),
                    t.trunkRadius(), t.density()));
            }
        }
        try (var writer = Files.newBufferedWriter(destination.resolve("terrain.tsv"));
             var density = Files.newBufferedWriter(destination.resolve("density.tsv"))) {
            writer.write("x\tz\ty\n");
            density.write("x\tz\tdensity\n");
            for (float z = 0; z <= design.depth(); z += 10) for (float x = 0; x <= design.width(); x += 10) {
                writer.write(String.format(Locale.ROOT, "%.0f\t%.0f\t%.2f%n", x, z, ground.height(x, z)));
                density.write(String.format(Locale.ROOT, "%.0f\t%.0f\t%.4f%n", x, z, plan.density(x, z)));
            }
        }
        try (var writer = Files.newBufferedWriter(destination.resolve("forest-walk.tsv"))) {
            writer.write("x\tz\n");
            for (var p : walk) writer.write(p.x() + "\t" + p.z() + "\n");
        }
        if (study) {
            try (var writer = Files.newBufferedWriter(destination.resolve("study-density.tsv"))) {
                writer.write("x\tz\tdensity\n");
                float half = plan.study.size() / 2;
                for (float z = plan.study.z() - half; z <= plan.study.z() + half; z += 1) {
                    for (float x = plan.study.x() - half; x <= plan.study.x() + half; x += 1) {
                        writer.write(String.format(Locale.ROOT, "%.1f\t%.1f\t%.4f%n", x, z, plan.density(x, z)));
                    }
                }
            }
        }
    }

    private static void distribution(String label, ArrayList<Float> values) {
        Collections.sort(values);
        System.out.printf(Locale.ROOT, "%s | min/p10/p50/p90/max %.2f / %.2f / %.2f / %.2f / %.2f%n",
            label, values.getFirst(), percentile(values, 0.1f), percentile(values, 0.5f),
            percentile(values, 0.9f), values.getLast());
    }

    private static void canopy(String label, ForestPlan.Canopy sample) {
        System.out.printf(Locale.ROOT, "%s | %d samples | cover %.2f%% | multiple crowns %.2f%%%n",
            label, sample.samples(), sample.covered() * 100, sample.overlapped() * 100);
    }

    private static float percentile(ArrayList<Float> values, float q) {
        return values.get(Math.round(q * (values.size() - 1)));
    }
}
