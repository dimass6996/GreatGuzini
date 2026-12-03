package village.region;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.utils.JsonValue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One river cross-section model drives carving, rendered water and shoreline exclusions. */
final class RiverGenerator {
    record Section(float x, float z, float y, float station, float nx, float nz,
                   float left, float right, float depth, float bank, float sand, float rock, float thalweg, float grade) {
        float width(float signed) { return signed < 0 ? left : right; }
    }

    private record Channel(float depth, float bank, float roughness, float sand, boolean canyon) {}
    record Shore(float edge, float sand, float rock) {}
    private record Hit(Section section, float signed, float edge) {}

    private final RegionDesign.Basin bay;
    private final float minX, maxX, minZ, maxZ;
    private final CorridorIndex corridor;
    private final Map<String, List<Section>> courses = new LinkedHashMap<>();
    private final long seed;

    RiverGenerator(RegionDesign design, RegionNetwork network, JsonValue settings, long seed) {
        this.seed = seed;
        bay = coastline(design.bay());
        minX = (float) bay.outline().stream().mapToDouble(RegionDesign.Point::x).min().orElseThrow() - 115;
        maxX = (float) bay.outline().stream().mapToDouble(RegionDesign.Point::x).max().orElseThrow() + 115;
        minZ = (float) bay.outline().stream().mapToDouble(RegionDesign.Point::z).min().orElseThrow() - 115;
        maxZ = (float) bay.outline().stream().mapToDouble(RegionDesign.Point::z).max().orElseThrow() + 115;
        corridor = network.waterAt;
        for (var entry : network.water.entrySet()) {
            var row = settings.require(entry.getKey());
            var channel = new Channel(row.getFloat("depth"), row.getFloat("bankWidth"),
                row.getFloat("roughness"), row.getFloat("sand"), row.getBoolean("canyon"));
            courses.put(entry.getKey(), sections(entry.getKey(), entry.getValue(), channel));
        }
    }

    Iterable<List<Section>> courses() { return courses.values(); }
    RegionDesign.Basin bay() { return bay; }

    private RegionDesign.Basin coastline(RegionDesign.Basin surveyed) {
        var knots = surveyed.outline();
        var shore = new ArrayList<RegionDesign.Point>();
        for (int i = 0; i < knots.size(); i++) {
            var a = knots.get(Math.floorMod(i - 1, knots.size()));
            var b = knots.get(i);
            var c = knots.get((i + 1) % knots.size());
            var d = knots.get((i + 2) % knots.size());
            float dx = c.x() - b.x(), dz = c.z() - b.z();
            float length = (float) Math.hypot(dx, dz);
            int steps = (int) Math.ceil(length / 16);
            for (int j = 0; j < steps; j++) {
                float t = (float) j / steps;
                float x = MathUtils.lerp(b.x(), c.x(), t), z = MathUtils.lerp(b.z(), c.z(), t);
                float curveX = cubic(a.x(), b.x(), c.x(), d.x(), t);
                float curveZ = cubic(a.z(), b.z(), c.z(), d.z(), t);
                float wiggle = 2.8f * TerrainGenerator.noise(seed + 711, x / 43, z / 50);
                float offsetX = Math.clamp(curveX - x, -4.5f, 4.5f);
                float offsetZ = Math.clamp(curveZ - z, -4.5f, 4.5f);
                shore.add(new RegionDesign.Point(x + offsetX + dz / length * wiggle, z + offsetZ - dx / length * wiggle));
            }
        }
        return new RegionDesign.Basin(surveyed.level(), List.copyOf(shore));
    }

    private static float cubic(float a, float b, float c, float d, float t) {
        return b + .5f * t * (c - a + t * (2 * a - 5 * b + 4 * c - d + t * (-a + 3 * b - 3 * c + d)));
    }

    private float coast(float x, float z) {
        if (x < minX || x > maxX || z < minZ || z > maxZ) return Float.POSITIVE_INFINITY;
        return RegionGround.polygonDistance(bay.outline(), x, z);
    }

    private List<Section> sections(String id, RegionPath path, Channel channel) {
        var sections = new ArrayList<Section>();
        long salt = seed + id.hashCode();
        var samples = path.samples();
        for (int i = 0; i < samples.size(); i++) {
            var sample = samples.get(i);
            var prior = samples.get(Math.max(0, i - 1));
            var next = samples.get(Math.min(samples.size() - 1, i + 1));
            float dx = next.x() - prior.x(), dz = next.z() - prior.z();
            float normalizer = 1 / (float) Math.hypot(dx, dz);
            float s = sample.station(), nx = dz * normalizer, nz = -dx * normalizer;
            var back = path.at(s - 18);
            var forward = path.at(s + 18);
            float bend = ((back.x() + forward.x()) * .5f - sample.x()) * nx
                + ((back.z() + forward.z()) * .5f - sample.z()) * nz;
            bend = Math.clamp(bend * .105f, -.75f, .75f);
            float wide = TerrainGenerator.noise(salt, s / 124, 3.17f);
            float pockets = TerrainGenerator.noise(salt + 19, s / 61, 8.31f);
            float side = bend + pockets * .55f;
            float gradual = RegionGround.smooth(.08f, .84f, .5f + .44f * wide);
            float canyon = channel.canyon() ? 1 - RegionGround.smooth(760, 1040, sample.z()) : 0;
            float falls = id.equals("west-river") ? RegionGround.smooth(535, 573, sample.z())
                * (1 - RegionGround.smooth(755, 805, sample.z())) : 0;
            float lockWidth = Math.max(falls, canyon * .65f);
            float bank = channel.bank() * (1 - .34f * Math.max(canyon, falls)) * (.88f + .28f * gradual);
            float shoals = channel.sand() * (1 - Math.max(canyon, falls)) * gradual;
            float rock = Math.max(Math.max(canyon, falls), channel.roughness() * (1 - gradual));
            float base = sample.width() / 2;
            float spread = (1 - lockWidth) * Math.min(base * .22f, 4.5f);
            float width = .20f + .60f * wide;
            float left = base + Math.clamp(spread * (width + side), -4.5f, 1.15f);
            float right = base + Math.clamp(spread * (width - side), -4.5f, 1.15f);
            float depth = channel.depth() * (.88f + .37f * gradual + .20f * Math.abs(bend)) + 4.1f * falls;
            float grade = Math.abs(next.y() - prior.y()) / (next.station() - prior.station());
            sections.add(new Section(sample.x(), sample.z(), sample.y(), s, nx, nz, left, right, depth, bank, shoals, rock, -side * .19f * (1 - falls), grade));
        }
        return List.copyOf(sections);
    }

    private Hit hit(float x, float z) {
        var nearest = corridor.nearest(x, z);
        if (nearest == null) return null;
        var samples = courses.get(nearest.id());
        float station = nearest.position().station();
        int a = 0, b = samples.size() - 1;
        while (b - a > 1) {
            int m = (a + b) / 2;
            if (samples.get(m).station() < station) a = m;
            else b = m;
        }
        Section before = samples.get(a), after = samples.get(b);
        float t = (station - before.station()) / (after.station() - before.station());
        float nx = MathUtils.lerp(before.nx(), after.nx(), t), nz = MathUtils.lerp(before.nz(), after.nz(), t);
        float px = MathUtils.lerp(before.x(), after.x(), t), pz = MathUtils.lerp(before.z(), after.z(), t);
        float signed = Math.copySign(nearest.position().offset(), (x - px) * nx + (z - pz) * nz);
        var section = new Section(px, pz, nearest.position().y(), station, nx, nz,
            MathUtils.lerp(before.left(), after.left(), t), MathUtils.lerp(before.right(), after.right(), t),
            MathUtils.lerp(before.depth(), after.depth(), t), MathUtils.lerp(before.bank(), after.bank(), t),
            MathUtils.lerp(before.sand(), after.sand(), t), MathUtils.lerp(before.rock(), after.rock(), t),
            MathUtils.lerp(before.thalweg(), after.thalweg(), t), MathUtils.lerp(before.grade(), after.grade(), t));
        return new Hit(section, signed, Math.abs(signed) - section.width(signed));
    }

    float carve(float x, float z, float terrain) {
        var hit = hit(x, z);
        if (hit != null && hit.edge() < hit.section().bank()) {
            var s = hit.section();
            float across = hit.signed() / s.width(hit.signed());
            float shifted = across - s.thalweg();
            float u = Math.abs(shifted) / (1 - Math.signum(shifted) * s.thalweg());
            float profile = 1 - RegionGround.smooth(.12f, 1, u);
            float bar = RegionGround.smooth(.37f, .89f, Math.abs(across)) * s.sand();
            float ripple = TerrainGenerator.noise(seed + 83, x / 27, z / 32);
            float bed = s.y() - MathUtils.lerp(.58f, 1.2f, s.rock()) - s.depth() * profile;
            bed += ripple * (.2f + s.rock() * .28f) * profile + bar * .69f;
            float step = MathUtils.lerp(2.1f, 7.3f, s.rock());
            bed += step * RegionGround.smooth(0, s.bank() * (.34f + .28f * s.sand()), hit.edge());
            terrain = MathUtils.lerp(bed, terrain, RegionGround.smooth(0, s.bank(), hit.edge()));
        }
        float coast = coast(x, z);
        if (coast < 27) {
            float pocket = TerrainGenerator.noise(seed + 729, x / 59, z / 79);
            float depth = MathUtils.lerp(.73f, 5.3f + 1.5f * pocket, RegionGround.smooth(0, 115, -coast));
            float bottom = bay.level() - depth + (3.4f + 1.15f * pocket) * RegionGround.smooth(0, 17, coast);
            float adjusted = MathUtils.lerp(bottom, terrain, RegionGround.smooth(0, 27, coast));
            terrain = hit != null && hit.edge() < 0 && coast > 0 ? Math.min(terrain, adjusted) : adjusted;
        }
        return terrain;
    }

    Shore shore(float x, float z) {
        var hit = hit(x, z);
        float coast = coast(x, z);
        if (hit == null || coast < hit.edge()) {
            float pocket = TerrainGenerator.noise(seed + 672, x / 68, z / 91);
            return new Shore(coast, RegionGround.smooth(-.32f, .63f, pocket) * .79f, 0);
        }
        float bar = TerrainGenerator.noise(seed + 372, hit.section().station() / 81, Math.signum(hit.signed()) + 31);
        return new Shore(hit.edge(), hit.section().sand() * RegionGround.smooth(-.48f, .39f, bar), hit.section().rock());
    }
}
