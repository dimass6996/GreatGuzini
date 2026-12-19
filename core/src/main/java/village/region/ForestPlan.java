package village.region;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import village.assets.AssetCatalog;

import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Deterministic forest placement shared by the study and all regional biomes. */
final class ForestPlan {
    record Plant(String model, String forest, String species, float x, float y, float z, float height, float scale,
                 float yaw, float fullness, float tint, float density, float trunkRadius, float crownRadius,
                 TreeGeometry geometry) {
        float horizontalScale() { return scale * fullness; }
        float renderRadius() { return geometry.renderRadius() * horizontalScale(); }

        boolean underCrown(float worldX, float worldZ) {
            float xOffset = (worldX - x) / horizontalScale(), zOffset = (worldZ - z) / horizontalScale();
            float s = MathUtils.sin(yaw), c = MathUtils.cos(yaw);
            return geometry.underCrown(c * xOffset - s * zOffset, s * xOffset + c * zOffset);
        }
    }

    record Study(float x, float z, float size) {
        boolean contains(float px, float pz) {
            return Math.abs(x - px) <= size / 2 && Math.abs(z - pz) <= size / 2;
        }
    }
    record Canopy(int samples, float covered, float overlapped) {}
    record Stand(String id, String type, List<RegionDesign.Point> ring, Bounds bounds) {}
    private record Style(float peak, float minHeight, float maxHeight, List<String> species) {}
    private record Glade(float x, float z, float rx, float rz) {}
    private record Bounds(float minX, float minZ, float maxX, float maxZ) {
        boolean contains(float x, float z) { return x >= minX && x <= maxX && z >= minZ && z <= maxZ; }
    }
    private record Patch(Stand stand, float x, float z) {}
    private record SaplingGroup(float x, float z) {}

    final Study study;
    final List<Stand> stands;
    final List<Plant> trees;
    private final ForestIndex index;
    private final Map<String, Style> styles = new LinkedHashMap<>();
    private final Map<String, List<String>> variants = new LinkedHashMap<>();
    private final Map<String, TreeGeometry> geometries = TreeGeometry.load();
    private final List<Glade> glades = new ArrayList<>();
    private final RegionGround ground;
    private final ForestMasks masks;
    private final AssetCatalog catalog;
    private final long seed;
    private final JsonValue placement;

    ForestPlan(RegionDesign region, RegionGround ground, RegionNetwork network, AssetCatalog catalog, boolean studyOnly) {
        this(region, ground, network, catalog, studyOnly, List.of());
    }

    ForestPlan(RegionDesign region, RegionGround ground, RegionNetwork network, AssetCatalog catalog,
               boolean studyOnly, List<Stand> localStands) {
        this(region, ground, network, catalog, studyOnly, localStands, null);
    }

    ForestPlan(RegionDesign region, RegionGround ground, RegionNetwork network, AssetCatalog catalog,
               boolean studyOnly, List<Stand> localStands, List<Plant> existing) {
        this.ground = ground;
        this.catalog = catalog;
        masks = new ForestMasks(region, ground, network, catalog);
        var source = source();
        seed = source.getLong("seed");
        placement = source.get("placement");
        var spacing = placement.get("spacing");
        index = new ForestIndex(placement.getFloat("indexCell"), new ForestIndex.Spacing(
            spacing.getFloat("trunkGap"), spacing.getFloat("crownMultiplier"), spacing.getFloat("densityRelief")));
        for (var entry : source.get("types")) {
            styles.put(entry.name, new Style(entry.getFloat("density"), entry.get("height").getFloat(0),
                entry.get("height").getFloat(1), List.of(entry.get("species").asStringArray())));
        }
        for (var entry : source.get("variants")) variants.put(entry.name, List.of(entry.asStringArray()));
        for (var item : source.get("glades")) glades.add(new Glade(item.getFloat(0), item.getFloat(1), item.getFloat(2), item.getFloat(3)));
        var sample = source.get("study");
        study = new Study(sample.getFloat(0), sample.getFloat(1), sample.getFloat(2));

        var zones = new ArrayList<Stand>();
        if (studyOnly) {
            float half = study.size() / 2;
            zones.add(stand("study", "spruce", List.of(
                new RegionDesign.Point(study.x() - half, study.z() - half),
                new RegionDesign.Point(study.x() + half, study.z() - half),
                new RegionDesign.Point(study.x() + half, study.z() + half),
                new RegionDesign.Point(study.x() - half, study.z() + half))));
        } else {
            var assignment = source.get("assignment");
            for (var biome : region.biomes()) {
                String type = assignment.getString(biome.id(), null);
                if (type != null) zones.add(stand(biome.id(), type, biome.outline()));
            }
            for (var entry : source.get("extraStands")) {
                var outline = new ArrayList<RegionDesign.Point>();
                for (var pt : entry.get("ring")) outline.add(new RegionDesign.Point(pt.getFloat(0), pt.getFloat(1)));
                zones.add(stand(entry.getString("id"), entry.getString("type"), List.copyOf(outline)));
            }
        }
        var all = new ArrayList<>(zones);
        all.addAll(localStands);
        stands = List.copyOf(all);
        var result = new ArrayList<Plant>();
        if (existing == null) scatter(zones, result, new Random(seed));
        else reseat(existing, result);
        if (!localStands.isEmpty()) scatter(localStands, result, new Random(seed ^ 0x434C494646L));
        trees = List.copyOf(result);
    }

    private void reseat(List<Plant> existing, List<Plant> result) {
        var local = new ArrayList<Plant>();
        for (var tree : existing) {
            if (ground.affectsPlanting(tree.x(), tree.z(), tree.trunkRadius())) local.add(tree);
            else {
                result.add(tree);
                index.add(tree);
            }
        }
        int adjusted = 0, rejected = 0;
        for (var tree : local) {
            float x = tree.x(), z = tree.z(), radius = tree.trunkRadius();
            float density = density(x, z);
            if (density <= .025f || masks.excludes(x, z, radius)) {
                rejected++;
                continue;
            }
            float y = rootHeight(x, z, radius);
            var reseated = new Plant(tree.model(), tree.forest(), tree.species(), x, y, z, tree.height(),
                tree.scale(), tree.yaw(), tree.fullness(), tree.tint(), density, radius, tree.crownRadius(), tree.geometry());
            if (index.conflicts(reseated)) {
                rejected++;
                continue;
            }
            if (Math.abs(y - tree.y()) > .025f) adjusted++;
            result.add(reseated);
            index.add(reseated);
        }
        System.out.printf("Tree terrain review | unchanged region %d | local checked %d | reseated %d | rejected %d%n",
            existing.size() - local.size(), local.size(), adjusted, rejected);
    }

    private static JsonValue source() {
        try (var stream = ForestPlan.class.getResourceAsStream("/region/forest.json")) {
            if (stream == null) throw new IllegalStateException("Missing forest design");
            return new JsonReader().parse(stream);
        } catch (java.io.IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void scatter(List<Stand> zones, List<Plant> result, Random random) {
        float side = placement.getFloat("patchSide");
        var patches = new ArrayList<Patch>();
        for (var zone : zones) {
            var b = zone.bounds();
            for (float z = b.minZ() + side / 2; z - side / 2 < b.maxZ(); z += side) {
                for (float x = b.minX() + side / 2; x - side / 2 < b.maxX(); x += side) {
                    if (RegionGround.polygonDistance(zone.ring(), x, z) < side + 19) patches.add(new Patch(zone, x, z));
                }
            }
        }
        Collections.shuffle(patches, random);
        int attempts = Math.round(side * side * placement.getFloat("adultAttemptsPerSquareMeter"));
        for (var patch : patches) {
            for (int i = 0; i < attempts; i++) propose(patch, side / 2, null, random, result);
        }
        // Establish the adult canopy before cohorts compete for the smaller gaps.
        float groupChance = placement.getFloat("saplingGroupChance");
        int groupAttempts = placement.getInt("saplingAttempts");
        for (var patch : patches) {
            if (random.nextFloat() >= groupChance) continue;
            float x = patch.x() + (random.nextFloat() - 0.5f) * side;
            float z = patch.z() + (random.nextFloat() - 0.5f) * side;
            float density = density(x, z);
            if (density < 0.20f || density > 0.87f) continue;
            float radius = MathUtils.lerp(5, 10.5f, random.nextFloat());
            var group = new SaplingGroup(x, z);
            for (int i = 0; i < groupAttempts; i++) propose(patch, radius, group, random, result);
        }
    }

    private void propose(Patch patch, float reach, SaplingGroup group, Random random, List<Plant> result) {
        Stand zone = patch.stand();
        Style style = styles.get(zone.type());
        float anchorX = group == null ? patch.x() : group.x();
        float anchorZ = group == null ? patch.z() : group.z();
        String species = group != null ? "young" : species(style, anchorX, anchorZ, random);
        var models = variants.get(species);
        var asset = catalog.asset(models.get(random.nextInt(models.size())));
        var geometry = geometry(asset.id());
        float maxAltitude = ground.height(anchorX, anchorZ);
        float height = plantHeight(style, species, maxAltitude, random);
        float scale = height / asset.height();
        float fullness = MathUtils.lerp(0.87f, 1.13f, random.nextFloat());
        float yaw = random.nextFloat() * MathUtils.PI2;
        float tint = MathUtils.lerp(0.84f, 1.08f, random.nextFloat());
        float trunk = geometry.trunkRadius() * scale * fullness;
        float crown = geometry.crownRadius() * scale * fullness;

        float dx = random.nextFloat() * 2 - 1, dz = random.nextFloat() * 2 - 1;
        if (group != null && dx * dx + dz * dz > 1) return;
        float x = anchorX + dx * reach, z = anchorZ + dz * reach;
        Habitat habitat = habitat(x, z);
        if (habitat.stand() != zone || random.nextFloat() >= habitat.density() || masks.excludes(x, z, trunk)) return;
        // Seat the base slightly below the lowest part of its footprint on a slope.
        var candidate = new Plant(asset.id(), zone.type(), species, x, rootHeight(x, z, trunk), z, height, scale, yaw, fullness, tint,
            habitat.density(), trunk, crown, geometry);
        if (index.conflicts(candidate)) return;
        result.add(candidate);
        index.add(candidate);
    }

    private float rootHeight(float x, float z, float radius) {
        float base = ground.supportHeight(x, z);
        for (int i = 0; i < 8; i++) {
            base = Math.min(base,
                ground.supportHeight(x + radius * MathUtils.cosDeg(i * 45), z + radius * MathUtils.sinDeg(i * 45)));
        }
        return base - .08f;
    }

    void auditSupport() {
        float maxGap = 0;
        for (var tree : trees) {
            maxGap = Math.max(maxGap, tree.y() - (rootHeight(tree.x(), tree.z(), tree.trunkRadius()) + .08f));
            if (index.conflicts(tree) || maxGap > .025f) throw new IllegalStateException("Tree spacing or support " + tree);
        }
        System.out.printf(java.util.Locale.ROOT, "Tree support audit | %d trees | max sampled root gap %.3f m | spacing violations 0%n",
            trees.size(), maxGap);
    }

    TreeGeometry geometry(String model) {
        var shape = geometries.get(model);
        if (shape == null) throw new IllegalArgumentException("Unmeasured forest model " + model);
        return shape;
    }

    private String species(Style style, float x, float z, Random random) {
        float group = field(x / 48f + 32, z / 48f - 19, 4713);
        float q = MathUtils.clamp(group * 0.52f + random.nextFloat() * 0.48f, 0, 0.999f);
        if (masks.waterEdge(x, z) < 33 && random.nextFloat() < 0.19f) return "birch";
        return style.species().get((int) (q * style.species().size()));
    }

    private static float plantHeight(Style style, String species, float altitude, Random random) {
        if (species.equals("young")) return MathUtils.lerp(3.4f, 8, random.nextFloat());
        if (species.equals("birch")) return MathUtils.lerp(12, 24.9f, random.nextFloat());
        if (species.equals("broadleaf")) return MathUtils.lerp(12, 25f, random.nextFloat());
        float h = MathUtils.lerp(style.minHeight(), style.maxHeight(), random.nextFloat());
        if (random.nextFloat() < 0.035f) h = MathUtils.lerp(30, 37.5f, random.nextFloat());
        return h * MathUtils.lerp(1, 0.83f, RegionGround.smooth(190, 325, altitude));
    }

    private record Habitat(Stand stand, float density) {}
    private static final Habitat OPEN = new Habitat(null, 0);

    private Habitat habitat(float x, float z) {
        float coarse = field(x / 62f, z / 62f, 1047);
        float pockets = field(x / 21f, z / 21f, 6865);
        float patchiness = MathUtils.lerp(0.49f, 1f, RegionGround.smooth(0.15f, 0.85f, coarse * 0.68f + pockets * 0.32f));
        float best = 0;
        float slope = Float.NaN;
        Stand zone = null;
        for (var stand : stands) {
            if (!stand.bounds().contains(x, z)) continue;
            float edge = -RegionGround.polygonDistance(stand.ring(), x, z) + (pockets - 0.5f) * 28;
            float rim = RegionGround.smooth(-5, 29, edge);
            if (rim <= 0) continue;
            if (Float.isNaN(slope)) slope = masks.slopeNormal(x, z);
            float slopeFade = RegionGround.smooth(0.52f, stand.type().equals("mountain") ? 0.79f : 0.89f, slope);
            float local = styles.get(stand.type()).peak() * rim * patchiness * slopeFade;
            if (local > best) {
                best = local;
                zone = stand;
            }
        }
        if (zone == null) return OPEN;
        for (var glade : glades) {
            float dx = (x - glade.x()) / glade.rx(), dz = (z - glade.z()) / glade.rz();
            best *= RegionGround.smooth(0.68f, 1.65f, (float) Math.hypot(dx, dz) + (pockets - 0.5f) * 0.35f);
        }
        if (best == 0) return OPEN;
        best *= masks.suitability(x, z);
        return new Habitat(zone, MathUtils.clamp(best, 0, 1));
    }

    float density(float x, float z) { return habitat(x, z).density(); }
    List<RegionDesign.Point> walkEndpoints() {
        var points = new ArrayList<RegionDesign.Point>();
        for (var point : placement.get("walkWaypoints")) points.add(new RegionDesign.Point(point.getFloat(0), point.getFloat(1)));
        return points;
    }
    boolean excluded(Plant plant) { return masks.excludes(plant.x(), plant.z(), plant.trunkRadius()); }
    boolean excludesDecoration(float x, float z, float radius) {
        float base = ground.supportHeight(x, z);
        return masks.excludes(x, z, radius) || index.blocked(x, z, base, 1, radius);
    }
    boolean conflicts(Plant plant) { return index.conflicts(plant); }
    float nearest(Plant plant, boolean trunkGap) { return index.nearest(plant, trunkGap); }

    boolean canStand(float x, float z, float clearance) {
        float feet = ground.walkHeight(x, z);
        return !index.blocked(x, z, feet, 1.78f, clearance) && !ground.cliffBlocks(x, z, feet, clearance);
    }

    boolean cameraClear(float x, float y, float z, float clearance) {
        return !index.blocked(x, z, y - 0.20f, 0.40f, clearance);
    }

    boolean walkable(float x, float z) {
        return masks.slopeNormal(x, z) >= 0.71f && masks.waterEdge(x, z) >= 0 && canStand(x, z, 0.36f);
    }

    int auditBuckets() { return index.auditBuckets(); }
    float auditCellSize() { return index.auditCellSize(); }

    Canopy studyCanopy(float minimumDensity) {
        return canopy(study.x() - 55, study.x() + 31, study.z() - 47, study.z() + 38, minimumDensity);
    }

    Canopy squareCanopy() {
        float half = study.size() / 2;
        return canopy(study.x() - half, study.x() + half, study.z() - half, study.z() + half, 0);
    }

    private Canopy canopy(float minX, float maxX, float minZ, float maxZ, float minimumDensity) {
        int total = 0, covered = 0, overlapped = 0;
        for (float z = minZ; z <= maxZ; z += 1.5f) {
            for (float x = minX; x <= maxX; x += 1.5f) {
                if (minimumDensity > 0 && density(x, z) < minimumDensity) continue;
                total++;
                int layers = index.canopyLayers(x, z);
                if (layers > 0) covered++;
                if (layers > 1) overlapped++;
            }
        }
        return total == 0 ? new Canopy(0, 0, 0) : new Canopy(total, covered / (float) total, overlapped / (float) total);
    }

    static Stand stand(String id, String type, List<RegionDesign.Point> ring) {
        float x0 = Float.POSITIVE_INFINITY, z0 = Float.POSITIVE_INFINITY, x1 = -x0, z1 = -z0;
        for (var p : ring) {
            x0 = Math.min(x0, p.x()); x1 = Math.max(x1, p.x());
            z0 = Math.min(z0, p.z()); z1 = Math.max(z1, p.z());
        }
        return new Stand(id, type, ring, new Bounds(x0 - 20, z0 - 20, x1 + 20, z1 + 20));
    }

    private static float field(float x, float z, int salt) {
        int i = (int) Math.floor(x), j = (int) Math.floor(z);
        float u = RegionGround.smooth(0, 1, x - i), v = RegionGround.smooth(0, 1, z - j);
        return MathUtils.lerp(MathUtils.lerp(value(i, j, salt), value(i + 1, j, salt), u),
            MathUtils.lerp(value(i, j + 1, salt), value(i + 1, j + 1, salt), u), v);
    }

    private static float value(int x, int z, int salt) {
        int n = (x * 0x9E3779B9) ^ (z * 0x85EBCA6B) ^ salt;
        n ^= n >>> 16; n *= 0x7FEB352D; n ^= n >>> 15; n *= 0x846CA68B; n ^= n >>> 16;
        return (n >>> 8) / 16777215f;
    }
}
