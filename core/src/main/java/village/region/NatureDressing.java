package village.region;

import com.badlogic.gdx.graphics.g3d.ModelCache;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.FloatArray;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Random;

/** Small assets follow habitat, shore, clearances and measured GLB foot contact. */
final class NatureDressing {
    record Result(RegionBatch batches, float[] wakeRocks) {}
    private record Cell(int x, int z) {}
    private record Foot(float x, float z, float radius) {}
    private record Dressed(ModelInstance model, boolean plant) {}

    private static final String[] FLOWERS = {"meadow-blossom-white", "meadow-blossom-blue"};

    private final ArtHabitat terrain;
    private final NaturalPlacement placement;
    private final CliffAssets assets;
    private final RegionGround ground;
    private final LinkedHashMap<Cell, List<Dressed>> models = new LinkedHashMap<>();
    private final LinkedHashMap<Cell, List<Foot>> occupancy = new LinkedHashMap<>();
    private final FloatArray wakeRocks = new FloatArray();

    NatureDressing(ArtHabitat terrain, RegionGround ground, NaturalPlacement placement, CliffAssets assets) {
        this.terrain = terrain;
        this.ground = ground;
        this.placement = placement;
        this.assets = assets;
    }

    Result grow(EnvironmentArtDesign design) {
        for (var plot : design.plots()) {
            var random = new Random(design.seed() * 37 + plot.id().hashCode());
            for (var a : plot.anchors()) place(plot, a.model(), a.x(), a.z(), a.size(), a.yaw());
            if (plot.habitat().equals("meadow")) riverBank(plot, random);
            scatter(plot, random);
            for (var island : plot.flowers()) {
                for (int i = 0; i < (int) (island.radius() * island.radius() * .95f); i++) {
                    float x = randomOffset(random, island.radius()), z = randomOffset(random, island.radius());
                    if (x * x + z * z >= island.radius() * island.radius()) continue;
                    place(plot, FLOWERS[island.species()], x + island.x(), z + island.z(),
                        .46f + random.nextFloat() * .68f, random.nextFloat() * 360);
                }
            }
        }
        var batches = new RegionBatch();
        var box = new BoundingBox();
        for (var instances : models.values()) {
            var cache = new ModelCache();
            cache.begin();
            var bounds = new BoundingBox().inf();
            int plants = 0;
            for (var item : instances) {
                var instance = item.model();
                bounds.ext(instance.calculateBoundingBox(box).mul(instance.transform));
                cache.add(instance);
                if (item.plant()) plants++;
            }
            cache.end();
            batches.cache(cache, bounds, 175, plants);
        }
        return new Result(batches, wakeRocks.toArray());
    }

    private void riverBank(EnvironmentArtDesign.Plot plot, Random random) {
        for (var run : ground.rivers().courses()) for (var section : run) {
            if (Math.abs(section.x() - plot.x()) > plot.rx() + 42 || Math.abs(section.z() - plot.z()) > plot.rz() + 42) continue;
            for (int sign : new int[]{-1, 1}) {
                float patch = .48f + TerrainGenerator.noise(38828, section.station() / 20, sign + 4) * .43f;
                float center = section.width(sign) * sign;
                float px = section.x() + section.nx() * center;
                float pz = section.z() + section.nz() * center;
                float density = ArtHabitat.density(plot, px, pz);
                if (density < .21f) continue;
                if (random.nextFloat() < .13f * density
                    && place(plot, "river-boulder", px, pz, .54f + .46f * random.nextFloat(), random.nextFloat() * 360)
                    && wakeRocks.size < 36) {
                    wakeRocks.add(px, pz, 1.55f);
                }
                if (random.nextFloat() > patch * density) continue;
                for (int i = 0, amount = 5 + random.nextInt(5); i < amount; i++) {
                    float across = sign * (.65f + random.nextFloat() * 4.7f);
                    float along = randomOffset(random, 3.8f);
                    float x = px + section.nx() * across - section.nz() * along;
                    float z = pz + section.nz() * across + section.nx() * along;
                    place(plot, i < 2 ? "shore-pebbles" : "meadow-shore-grass", x, z, .47f + random.nextFloat() * .62f,
                        random.nextFloat() * 360);
                }
            }
        }
    }

    private void scatter(EnvironmentArtDesign.Plot plot, Random random) {
        for (float z0 = plot.z() - plot.rz(); z0 < plot.z() + plot.rz(); z0 += 3.8f) {
            for (float x0 = plot.x() - plot.rx(); x0 < plot.x() + plot.rx(); x0 += 3.8f) {
                float x = x0 + random.nextFloat() * 3.8f, z = z0 + random.nextFloat() * 3.8f;
                float edge = ArtHabitat.density(plot, x, z);
                if (edge < .16f) continue;
                float clumps = TerrainGenerator.noise(32337, x / 7.5f, z / 11);
                float picks = random.nextFloat();
                var sample = terrain.sample(plot.habitat(), x, z);
                float cameraClear = sample.road();
                float chance = edge * (.17f + .43f * RegionGround.smooth(-.21f, .8f, clumps));
                if (plot.habitat().equals("forest")) chance *= .67f + sample.canopy();
                if (picks > chance || cameraClear < .39f) continue;
                String species = switch (plot.habitat()) {
                    case "forest" -> forest(random.nextFloat(), sample.canopy());
                    case "terrace" -> clumps < .23f ? "shore-pebbles" : sample.slope() > .83f ? "kaykit-woodland-grass" : "woodland-moss";
                    default -> clumps > .50f ? "meadow-grass-fine" : clumps < .12f ? "shore-pebbles"
                        : sample.canopy() > .13f ? "fern" : "grass";
                };
                place(plot, species, x, z, .57f + random.nextFloat() * .69f, random.nextFloat() * 360);
            }
        }
    }

    private static String forest(float pick, float canopy) {
        if (pick < .035f) return "forest-log";
        if (pick < .085f) return "woodland-stump";
        if (pick < .32f) return "woodland-moss";
        if (pick < .61f) return "fern";
        return canopy > .25f && pick > .79f ? "kaykit-woodland-bush" : "kaykit-woodland-grass";
    }

    private boolean place(EnvironmentArtDesign.Plot plot, String id, float x, float z, float scale, float yaw) {
        var model = assets.get(id);
        float radius = Math.max(.07f, model.radius() * scale);
        var s = terrain.sample(plot.habitat(), x, z);
        boolean rock = id.equals("shore-pebbles") || id.equals("river-boulder") || id.startsWith("kaykit-rock");
        if (s.road() < radius + .19f || s.shore() < (rock ? -.75f : .45f) || s.slope() < (rock ? .55f : .66f)
            || terrain.protectedAt(x, z, radius) || !terrain.clear(x, z, radius * .78f) || overlaps(x, z, radius)) return false;
        var transform = new Matrix4().setToTranslation(x, s.height(), z)
            .rotate(Vector3.Y, yaw).scale(scale, scale, scale);
        var seat = placement.ground("art-" + plot.id(), model, transform, scale, rock);
        if (seat == null) return false;
        var object = assets.instance(new CliffAssets.Placed(model, seat.transform(), 0, List.of(), 0));
        models.computeIfAbsent(cell(x, z, 20), ignored -> new ArrayList<>()).add(new Dressed(object, !rock));
        if (rock && model.height() * scale > .40f) terrain.occupy(x, z, radius * .62f);
        occupancy.computeIfAbsent(cell(x, z, 4), ignored -> new ArrayList<>()).add(new Foot(x, z, radius));
        return true;
    }

    private boolean overlaps(float x, float z, float radius) {
        Cell c = cell(x, z, 4);
        int cells = 1 + (int) Math.ceil(radius / 4);
        for (int j = -cells; j <= cells; j++) for (int i = -cells; i <= cells; i++) {
            var near = occupancy.get(new Cell(c.x() + i, c.z() + j));
            if (near == null) continue;
            for (var object : near) {
                float dx = object.x() - x, dz = object.z() - z, gap = (object.radius() + radius) * .77f;
                if (dx * dx + dz * dz < gap * gap) return true;
            }
        }
        return false;
    }

    private static Cell cell(float x, float z, float width) { return new Cell((int) (x / width), (int) (z / width)); }
    private static float randomOffset(Random random, float range) { return (random.nextFloat() * 2 - 1) * range; }
}
