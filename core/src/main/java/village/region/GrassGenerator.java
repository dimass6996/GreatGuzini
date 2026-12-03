package village.region;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.FloatArray;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/** Produces deterministic, jittered cohorts of grass from authored density maps. */
final class GrassGenerator {
    static final int STRIDE = 8;
    static final int REED = 3;
    static final int VARIANTS = 4;
    private static final float CHUNK = 12;
    record Patch(BoundingBox bounds, float[][] groups) {}

    static List<Patch> grow(EnvironmentArtDesign art, ArtHabitat habitat) {
        var result = new ArrayList<Patch>();
        for (var plot : art.plots()) {
            int amount = 0;
            var random = new Random(art.seed() ^ plot.id().hashCode());
            float spacing = plot.spacing();
            boolean shaded = plot.habitat().equals("forest");
            boolean alpine = plot.habitat().equals("terrace");
            float x0 = plot.x() - plot.rx(), z0 = plot.z() - plot.rz();
            for (float zz = z0; zz < plot.z() + plot.rz(); zz += CHUNK) {
                for (float xx = x0; xx < plot.x() + plot.rx(); xx += CHUNK) {
                    var groups = new FloatArray[VARIANTS];
                    for (int type = 0; type < VARIANTS; type++) groups[type] = new FloatArray();
                    var bounds = new BoundingBox().inf();
                    int steps = (int) Math.ceil(CHUNK / spacing);
                    float step = CHUNK / steps;
                    for (int j = 0; j < steps; j++) for (int i = 0; i < steps; i++) {
                        float x = xx + step * (i + random.nextFloat()), z = zz + step * (j + random.nextFloat());
                        float map = ArtHabitat.density(plot, x, z);
                        if (map <= .025f || habitat.protectedAt(x, z, .32f)) continue;
                        float belt = TerrainGenerator.noise(art.seed() + 218, x / 11f, z / 19f);
                        float clumps = TerrainGenerator.noise(art.seed() + 631, x / 2.8f, z / 3.2f);
                        float chance = map * (.94f + belt * .42f + clumps * .27f);
                        float pick = random.nextFloat();
                        if (pick >= chance) continue;
                        var s = habitat.sample(plot.habitat(), x, z);
                        float shore = RegionGround.smooth(.15f, 1.15f, s.shore());
                        float bank = RegionGround.smooth(.61f, .84f, s.slope());
                        float road = RegionGround.smooth(.22f, 1.45f, s.road());
                        boolean reeds = plot.habitat().equals("meadow") && s.shore() > .04f && s.shore() < 1.8f
                            && belt > .07f && pick < chance * .13f * road * bank;
                        if (!reeds && pick >= chance * shore * road * bank * s.biome()) continue;
                        if (!habitat.clear(x, z, .10f) || habitat.underStone(x, z)) continue;
                        int type = reeds ? REED : (int) (REED * random.nextFloat());
                        if (shaded && belt + clumps * .38f < -.13f && !reeds) type = 2;
                        float size = MathUtils.lerp(.09f, alpine ? .20f : .26f, random.nextFloat());
                        size *= 1f + .18f * belt + .15f * clumps;
                        if (type == 2) size *= 1.12f;
                        float width = MathUtils.lerp(.24f, .43f, random.nextFloat()) * (1 + clumps * .10f);
                        if (reeds) {
                            size = .56f + .41f * random.nextFloat();
                            width *= 1.23f;
                        }
                        float angle = random.nextFloat() * MathUtils.PI2;
                        float brightness = MathUtils.lerp(.76f, 1.18f, random.nextFloat()) * (1 + .11f * belt);
                        if (shaded) brightness *= .84f;
                        if (alpine) brightness *= 1.06f;
                        float y = Math.min(s.height(), habitat.surface(x + .055f, z + .055f)) - .014f;
                        groups[type].add(x, y, z, size);
                        groups[type].add(MathUtils.sin(angle), MathUtils.cos(angle), width, brightness);
                        bounds.ext(x - .53f, y, z - .53f).ext(x + .53f, y + size + .15f, z + .53f);
                        amount++;
                    }
                    if (bounds.isValid()) {
                        var data = new float[VARIANTS][];
                        for (int type = 0; type < VARIANTS; type++) data[type] = groups[type].toArray();
                        result.add(new Patch(bounds, data));
                    }
                }
            }
            System.out.printf(Locale.ROOT, "Ground cover %s | %,d tufts | guide spacing %.2f m%n", plot.id(), amount, spacing);
        }
        return List.copyOf(result);
    }

    private GrassGenerator() {}
}
