package village.region;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.math.Vector2;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Continuous paint masks over the surveyed terrain. The source heights and normals stay authoritative. */
final class ArtGround {
    private static final Set<String> FOREST = Set.of("conifer", "mixed", "birch");
    private record Zone(RegionDesign.Biome biome, float x0, float x1, float z0, float z1) {
        float cover(float x, float z) {
            if (x < x0 || x > x1 || z < z0 || z > z1) return 0;
            return 1 - RegionGround.smooth(-11, 12, RegionGround.polygonDistance(biome.outline(), x, z));
        }
    }

    private final RegionGround ground;
    private final List<Zone> zones = new ArrayList<>();
    private final Color meadow;
    private final Color woodland;
    private final Color stone;

    ArtGround(EnvironmentArtDesign art, RegionDesign design, RegionGround ground) {
        this.ground = ground;
        meadow = art.color("meadow");
        woodland = art.color("woodland");
        stone = art.color("stone");
        for (var biome : design.biomes()) {
            float x0 = Float.POSITIVE_INFINITY, z0 = x0, x1 = -x0, z1 = -x0;
            for (var p : biome.outline()) {
                x0 = Math.min(x0, p.x()); x1 = Math.max(x1, p.x());
                z0 = Math.min(z0, p.z()); z1 = Math.max(z1, p.z());
            }
            zones.add(new Zone(biome, x0 - 13, x1 + 13, z0 - 13, z1 + 13));
        }
    }

    // Vertex payload: rock and gravel, litter and moisture, sand and farm soil.
    void paint(float x, float z, float up, Color color, Vector2 weights, float[] vertex) {
        ground.materialWeights(x, z, up, weights);
        var shore = ground.rivers().shore(x, z);
        float forest = 0, field = 0;
        for (var zone : zones) {
            if (FOREST.contains(zone.biome().type())) forest = Math.max(forest, zone.cover(x, z));
            if (zone.biome().type().equals("field")) field = Math.max(field, zone.cover(x, z));
        }
        float blend = TerrainGenerator.noise(462615, x / 25, z / 32);
        float shelf = RegionGround.smooth(.56f, .9f, up);
        float stoneMask = weights.x * (1 - .25f * shelf);
        float damp = 1 - RegionGround.smooth(0, 7 + 4 * (1 - shore.sand()), shore.edge());
        float sand = damp * (.35f + .65f * shore.sand()) * (1 - shore.rock());
        float wet = damp * (1 - sand) * (1 - .7f * shore.rock());
        float litter = forest * (.68f + .16f * blend) * (1 - damp) * (1 - stoneMask);
        float gravel = weights.y * (.66f + blend * .18f)
            * (1 - RegionGround.smooth(.4f, .84f, shore.sand()) * damp);
        float farm = field * shelf * (1 - damp) * .96f;
        color.set(meadow).lerp(woodland, forest * .81f).lerp(stone, stoneMask * .23f);
        color.mul(1 + .085f * blend);
        vertex[6] = color.r; vertex[7] = color.g; vertex[8] = color.b; vertex[9] = 1;
        vertex[10] = stoneMask; vertex[11] = gravel;
        vertex[12] = litter; vertex[13] = wet;
        vertex[14] = sand; vertex[15] = farm;
    }
}
