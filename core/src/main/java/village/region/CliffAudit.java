package village.region;

import java.util.Locale;

public final class CliffAudit {
    private CliffAudit() {}

    public static void main(String[] args) {
        Locale.setDefault(Locale.ROOT);
        var design = RegionDesign.load();
        var network = new RegionNetwork(design);
        if (args.length == 1 && args[0].equals("survey")) {
            var ground = new RegionGround(design, network);
            ground.fitCascadeBed(CliffDefinition.cascadeBed());
            int failed = 0;
            for (var definition : CliffDefinition.regionCliffs()) {
                try {
                    var cliff = CliffStudy.design(design, network, ground, definition);
                    System.out.printf("OK %s %.1f m%n", definition.id(), cliff.spline().length());
                } catch (IllegalArgumentException error) {
                    failed++;
                    System.out.printf("FAIL %s %s%n", definition.id(), error.getMessage());
                }
            }
            if (failed > 0) throw new IllegalArgumentException(failed + " invalid regional cliff sections");
        } else if (args.length == 1 && args[0].equals("region")) {
            var ground = new RegionGround(design, network);
            var forms = RegionGeology.fit(design, network, ground);
            float highest = verifyRoads(design, network, ground);
            for (var plot : forms) {
                audit(plot, ground, network, highest, false);
            }
            var bed = CliffDefinition.cascadeBed();
            float gap = cascadeObstruction(network, ground, bed);
            System.out.printf("Silver Cascade | maximum terrain above centre 84%% of water strip %.3f m%n", gap);
            if (gap > .1f) throw new IllegalStateException("Terrain crosses the Silver Cascade water strip");
        } else if (args.length == 1 && args[0].equals("all")) {
            for (String preset : CliffDefinition.presets()) audit(design, network, preset);
        } else {
            audit(design, network, args.length == 0 ? "original" : args[0]);
        }
    }

    private static void audit(RegionDesign design, RegionNetwork network, String preset) {
        var ground = new RegionGround(design, network);
        var plot = CliffStudy.design(design, network, ground, CliffDefinition.loadStudy(preset));
        ground.fitCliffTerrain(plot.surface());
        audit(plot, ground, network, verifyRoads(design, network, ground), true);
    }

    private static void audit(CliffStudy.Plotted plot, RegionGround ground, RegionNetwork network, float highest, boolean cameras) {
        var surface = plot.surface();
        int last = surface.columns().size() - 1;
        var faces = surface.triangles(0, last, 1);
        var collision = new CliffCollision();
        collision.add(faces);
        float clearance = Float.POSITIVE_INFINITY;
        int verified = 0, facing = 0, concealed = 0;
        for (var t : faces) {
            float x = (t.a().x + t.b().x + t.c().x) / 3;
            float y = (t.a().y + t.b().y + t.c().y) / 3;
            float z = (t.a().z + t.b().z + t.c().z) / 3;
            clearance = Math.min(clearance, plot.protection().clearance(x, z));
            var normal = t.normal();
            if (t.cap() && normal.y > .906) {
                if (collision.upper(x, z, Float.NEGATIVE_INFINITY, 0).y() + .03f < y) {
                    throw new IllegalStateException("A visible plateau is missing collision at " + x + " " + z);
                }
                verified++;
            }
            if (!t.cap() && normal.y < .57f && y > plot.spline().at(plot.spline().project(x, z).s()).foot() + 1.5) {
                facing++;
                if (ground.height(x, z) > y + .25f) concealed++;
            }
        }
        if (clearance < 0) throw new IllegalStateException("A face extends into the protected corridor");
        System.out.printf("Cliff %s | length %.2f m | heights %.2f–%.2f m | %d shelf profiles | %d stations%n",
            plot.definition().id(), plot.spline().length(),
            plot.spline().frames().stream().mapToDouble(CliffSpline.Frame::height).min().orElseThrow(),
            plot.spline().frames().stream().mapToDouble(CliffSpline.Frame::height).max().orElseThrow(),
            plot.definition().shelves().size(), plot.spline().frames().size());
        System.out.printf("Wall and plateau triangles %d | LOD1 %d | LOD2 %d | plateau contacts %d%n", faces.size(),
            surface.triangles(0, last, 2).size(), surface.triangles(0, last, 4).size(), verified);
        System.out.printf("Protected corridor centroid clearance %.2f m | max terrain above roads %.2f m | %d connected roads%n",
            clearance, highest, network.connectedAutomotiveRoads().size());
        System.out.printf("Basement and end joins hide %d / %d tested wall faces%n", concealed, facing);
        if (!cameras) {
            long unburied = surface.columns().stream().map(col -> col.vertices().getFirst())
                .filter(p -> p.y > ground.height(p.x, p.z) + .05f).count();
            System.out.printf("Foundation samples above terrain %d / %d%n", unburied, surface.columns().size());
            if (unburied != 0) throw new IllegalStateException("Unburied foundation at " + plot.definition().id());
            return;
        }
        for (var camera : plot.definition().views()) {
            var p = camera.position();
            var road = network.roadsAt.nearest(p.x(), p.z());
            var bank = network.waterAt.nearest(p.x(), p.z());
            String roadInfo = road == null ? "outside road corridor" : String.format("%s road offset %.2f m", road.id(),
                road.position().offset());
            System.out.printf("%s | ground %.2f m | %s | %s%n", camera.id(), ground.height(p.x(), p.z()),
                bank == null ? "outside water corridor" : String.format("water %.2f m", bank.position().y()), roadInfo);
        }
    }

    static float cascadeObstruction(RegionNetwork network, RegionGround ground, CliffDefinition.CascadeBed bed) {
        var samples = network.water.get(bed.river()).samples();
        float obstruction = 0;
        for (int i = 0; i < samples.size(); i++) {
            var p = samples.get(i);
            if (p.z() < bed.fromZ() + 16 || p.z() > bed.toZ() - 13) continue;
            var side = RegionMeshes.lateral(samples, i);
            for (int f = -3; f <= 3; f++) {
                float d = p.width() * .14f * f;
                obstruction = Math.max(obstruction, ground.height(p.x() + d * side.x, p.z() + d * side.z) - p.y() - .07f);
            }
        }
        return obstruction;
    }

    private static float verifyRoads(RegionDesign design, RegionNetwork network, RegionGround ground) {
        float highest = 0;
        for (var road : RegionAudit.trace(design, network, ground, true)) {
            highest = Math.max(highest, road.highestObstruction());
            if (road.highestObstruction() > .05f || road.wetWithoutStructure() != 0) {
                throw new IllegalStateException("Cliff affects the road audit: " + road);
            }
        }
        return highest;
    }
}
