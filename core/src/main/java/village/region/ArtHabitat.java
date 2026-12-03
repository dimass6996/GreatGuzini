package village.region;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;

import java.util.ArrayList;
import java.util.List;

final class ArtHabitat {
    record Site(float road, float shore, float slope, float height, float canopy, float biome) {}
    private record Obstacle(float x, float z, float radius) {}
    private record Pad(RegionDesign.Area area, float reach) {}

    private final RegionGround ground;
    private final RegionNetwork network;
    private final ForestPlan forest;
    private final List<Pad> pads = new ArrayList<>();
    private final List<Obstacle> stones = new ArrayList<>();
    private final Vector3 normal = new Vector3();

    ArtHabitat(RegionDesign design, RegionGround ground, RegionNetwork network, ForestPlan forest) {
        this.ground = ground;
        this.network = network;
        this.forest = forest;
        design.plots().forEach(p -> reserve(p.area()));
        design.sites().forEach(s -> reserve(s.area()));
    }

    private void reserve(RegionDesign.Area area) {
        pads.add(new Pad(area, (float) Math.hypot(area.width(), area.depth()) / 2 + 5));
    }

    boolean protectedAt(float x, float z, float radius) {
        for (var pad : pads) {
            var c = pad.area().center();
            if (Math.abs(x - c.x()) < pad.reach() + radius && Math.abs(z - c.z()) < pad.reach() + radius
                && RegionGround.areaDistance(pad.area(), x, z) < radius) return true;
        }
        return false;
    }

    Site sample(String habitat, float x, float z) {
        float road = network.roadsAt.edgeDistance(x, z), shore = ground.waterEdge(x, z);
        float terrainNormal = ground.normal(x, z, normal).y;
        float slope = ground.plantSlope(x, z, terrainNormal);
        float canopy = forest.density(x, z);
        String biome = ground.biome(x, z);
        float biomeCover = switch (habitat) {
            case "forest" -> biome.equals("field") ? 0 : .46f + .54f * canopy;
            case "terrace" -> biome.equals("field") ? .25f : .89f;
            default -> biome.equals("field") ? .07f : 1 - .53f * canopy;
        };
        return new Site(road, shore, slope, ground.supportHeight(x, z), canopy, biomeCover);
    }

    boolean clear(float x, float z, float radius) { return forest.canStand(x, z, radius); }
    void occupy(float x, float z, float radius) { stones.add(new Obstacle(x, z, radius)); }

    boolean underStone(float x, float z) {
        for (var stone : stones) {
            float dx = x - stone.x(), dz = z - stone.z();
            if (dx * dx + dz * dz < stone.radius() * stone.radius()) return true;
        }
        return false;
    }

    float surface(float x, float z) { return ground.supportHeight(x, z); }

    static float density(EnvironmentArtDesign.Plot plot, float x, float z) {
        float u = ((x - plot.x()) / plot.rx() + 1) * .5f, v = ((z - plot.z()) / plot.rz() + 1) * .5f;
        if (u <= 0 || v <= 0 || u >= 1 || v >= 1) return 0;
        float[][] samples = plot.density();
        float col = u * (samples[0].length - 1), row = v * (samples.length - 1);
        int i = (int) col, j = (int) row;
        float a = MathUtils.lerp(samples[j][i], samples[j][i + 1], col - i);
        float b = MathUtils.lerp(samples[j + 1][i], samples[j + 1][i + 1], col - i);
        float edge = Math.min(Math.min(u, 1 - u), Math.min(v, 1 - v));
        return MathUtils.lerp(a, b, row - j) * RegionGround.smooth(0, .13f, edge);
    }
}
