package village.region;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.math.Vector3;

import java.util.ArrayList;
import java.util.List;

final class RegionGround {
    static final int STEP = 5;
    private static final Color OPEN = linear("83a765");
    private static final Color HIGH = linear("92ac70");
    private static final Color STONE = linear("8d9394");
    private static final Color BEDROCK_SHADE = linear("79858a");
    private static final Color BEDROCK_LIGHT = linear("a6a99b");
    private static final Color SHORE = linear("c1ac80");
    private static final Color DIRT = linear("a9956a");
    private static final Color TALUS = linear("a6a18a");
    private record Axis(float cos, float sin) {
        Axis(float angle) { this(MathUtils.cosDeg(angle), MathUtils.sinDeg(angle)); }
        float x(float x, float z) { return x * cos - z * sin; }
        float z(float x, float z) { return x * sin + z * cos; }
    }
    private record Form(RegionDesign.Landform spec, Axis axis, float reach, boolean ridge, boolean rock) {}
    private record Pad(RegionDesign.Area area, Axis axis, float margin, float reach) {}
    private record BiomeMask(RegionDesign.Biome biome, Color color, float minX, float maxX, float minZ, float maxZ) {}
    private record CliffBlend(CliffSurface surface, Color mineral) {}
    private record RockLayer(CliffCollision geometry, float vegetation) {}

    private final RegionDesign design;
    private final RegionNetwork network;
    private final List<Form> forms = new ArrayList<>();
    private final List<Pad> pads = new ArrayList<>();
    private final List<BiomeMask> masks = new ArrayList<>();
    private final float[][] heights;
    private final boolean[][] rockyScarp;
    private float[][] naturalSurvey;
    private boolean[][] landscapeChanged;
    private RiverGenerator rivers;
    private final int columns;
    private final int rows;
    private final List<RockLayer> rocks = new ArrayList<>();
    private final List<CliffBlend> cliffGround = new ArrayList<>();
    private boolean validatedRocks;
    private CliffDefinition.Bedrock bedrock;
    private float[][] bedrockDelta;

    RegionGround(RegionDesign design, RegionNetwork network) {
        this.design = design;
        this.network = network;
        for (var form : design.landforms()) {
            forms.add(new Form(form, new Axis(form.heading()), Math.max(form.radii().x(), form.radii().z()) * 1.16f,
                form.kind().equals("ridge"), !form.kind().equals("hill")));
        }
        for (var plot : design.plots()) addPad(plot.area(), 43);
        for (var site : design.sites()) addPad(site.area(), 42);
        for (var zone : design.biomes()) {
            float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY;
            float minZ = Float.POSITIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
            for (var p : zone.outline()) {
                minX = Math.min(minX, p.x()); maxX = Math.max(maxX, p.x());
                minZ = Math.min(minZ, p.z()); maxZ = Math.max(maxZ, p.z());
            }
            Color color = linear(switch (zone.type()) {
                case "conifer" -> "527652";
                case "mixed" -> "668a54";
                case "birch" -> "88a75f";
                case "meadow" -> "9ebd70";
                case "field" -> "b7ad70";
                default -> throw new IllegalArgumentException("Unknown biome " + zone.type());
            });
            masks.add(new BiomeMask(zone, color, minX, maxX, minZ, maxZ));
        }
        columns = (int) (design.width() / STEP);
        rows = (int) (design.depth() / STEP);
        heights = new float[rows + 1][columns + 1];
        rockyScarp = new boolean[rows + 1][columns + 1];
        naturalSurvey = new float[rows + 1][columns + 1];
        for (int j = 0; j <= rows; j++) {
            for (int i = 0; i <= columns; i++) heights[j][i] = profile(i, j);
        }
    }

    void generateLandscape() {
        var settings = TerrainGenerator.settings();
        var terrain = new TerrainGenerator(design, settings);
        rivers = new RiverGenerator(design, network, settings.require("rivers"), terrain.seed);
        var protection = new float[rows + 1][columns + 1];
        var old = new float[rows + 1][];
        landscapeChanged = new boolean[rows + 1][columns + 1];
        for (int j = 0; j <= rows; j++) {
            old[j] = heights[j].clone();
            for (int i = 0; i <= columns; i++) {
                float x = i * STEP, z = j * STEP;
                var shape = terrain.shape(x, z, valley(x, z), naturalSurvey[j][i], rockyScarp[j][i]);
                float road = network.roadsAt.edgeDistance(x, z);
                float foundation = 1;
                for (var pad : pads) {
                    var dx = x - pad.area().center().x();
                    var dz = z - pad.area().center().z();
                    if (Math.abs(dx) > pad.reach() || Math.abs(dz) > pad.reach()) continue;
                    foundation = Math.min(foundation, smooth(2, terrain.structureFade, padEdge(pad, dx, dz)));
                }
                float exposed = smooth(6, terrain.roadFade, road) * foundation;
                protection[j][i] = exposed;
                rockyScarp[j][i] = shape.stone();
                heights[j][i] = engineered(x, z, MathUtils.lerp(naturalSurvey[j][i], shape.height(), exposed));
            }
        }
        terrain.erode(heights, protection);
        for (int j = 0; j <= rows; j++) for (int i = 0; i <= columns; i++) {
            float x = i * STEP, z = j * STEP;
            float carved = rivers.carve(x, z, heights[j][i]);
            float edge = network.roadsAt.edgeDistance(x, z);
            float y = MathUtils.lerp(old[j][i], carved, smooth(5, 14, edge));
            heights[j][i] = y;
            landscapeChanged[j][i] = Math.abs(y - old[j][i]) > .01f;
        }
        naturalSurvey = null;
    }

    RiverGenerator rivers() { return rivers; }

    float waterEdge(float x, float z) {
        return rivers == null
            ? Math.min(network.waterAt.edgeDistance(x, z), polygonDistance(design.bay().outline(), x, z))
            : rivers.shore(x, z).edge();
    }

    private void addPad(RegionDesign.Area area, float margin) {
        float reach = (float) Math.hypot(area.width() / 2 + margin, area.depth() / 2 + margin);
        pads.add(new Pad(area, new Axis(area.heading()), margin, reach));
    }

    int columns() { return columns; }
    int rows() { return rows; }

    void fitCliffTerrain(CliffSurface surface) {
        var bound = surface.bounds();
        float margin = surface.terrainMargin(rivers != null);
        int firstX = Math.max(0, (int) Math.floor((bound.min.x - margin) / STEP));
        int lastX = Math.min(columns, (int) Math.ceil((bound.max.x + margin) / STEP));
        int firstZ = Math.max(0, (int) Math.floor((bound.min.z - margin) / STEP));
        int lastZ = Math.min(rows, (int) Math.ceil((bound.max.z + margin) / STEP));
        for (int j = firstZ; j <= lastZ; j++) for (int i = firstX; i <= lastX; i++) {
            heights[j][i] = surface.heightUnderMesh(i * STEP, j * STEP, heights[j][i], rivers != null);
        }
    }

    void fitCascadeBed(CliffDefinition.CascadeBed bed) {
        var river = network.water.get(bed.river());
        int first = Math.max(0, (int) (bed.fromZ() / STEP));
        int last = Math.min(rows, (int) (bed.toZ() / STEP) + 1);
        for (int j = first; j <= last; j++) for (int i = 0; i <= columns; i++) {
            float x = i * STEP, z = j * STEP;
            var nearest = network.waterAt.nearest(x, z);
            if (nearest == null || !bed.river().equals(nearest.id()) || network.roadsAt.edgeDistance(x, z) < 6) continue;
            var hit = nearest.position();
            float bank = hit.offset() - hit.width() * .5f;
            float blend = (1 - smooth(2, bed.bankFade(), bank)) * smooth(bed.fromZ(), bed.fromZ() + 16, z)
                * (1 - smooth(bed.toZ() - 13, bed.toZ(), z));
            if (blend <= 0) continue;
            // The five-metre grid spans very steep falls. Seat the bed below the downstream edge of its cell.
            float downstream = river.at(hit.station() + bed.lookAhead()).y() - bed.depth();
            float y = heights[j][i];
            heights[j][i] = MathUtils.lerp(y, Math.min(y, downstream), blend);
        }
    }

    void shapeExposedBedrock(CliffDefinition.Bedrock style, CliffDefinition.Protection rule) {
        bedrock = style;
        var protection = new CliffProtection(design, network, rule);
        bedrockDelta = new float[rows + 1][columns + 1];
        var gradient = new Vector3();
        for (int j = 0; j <= rows; j++) for (int i = 0; i <= columns; i++) {
            if (!rockyScarp[j][i]) continue;
            float x = i * STEP, z = j * STEP;
            float slope = 1 - smooth(.51f, .86f, normal(x, z, gradient).y);
            if (slope <= 0) continue;
            float safe = protection.blend(x, z);
            if (safe <= 0) continue;
            float bands = bedBand(x, heights[j][i], z);
            float outcrops = OpenSimplex2.noise2(91357, x / style.outcropXPeriod(), z / style.outcropZPeriod());
            bedrockDelta[j][i] = (style.bedAmplitude() * bands + style.outcropAmplitude() * outcrops) * slope * safe;
        }
        for (int j = 0; j <= rows; j++) for (int i = 0; i <= columns; i++) heights[j][i] += bedrockDelta[j][i];
    }

    private float bedBand(float x, float y, float z) {
        float bed = y + bedrock.dipX() * x + bedrock.dipZ() * z;
        return OpenSimplex2.noise2(91337, bed / bedrock.bedPeriod(), (x + z) / bedrock.lateralPeriod());
    }

    void cliff(CliffCollision surface, float vegetationCoverage) {
        rocks.add(new RockLayer(surface, vegetationCoverage));
    }

    List<CliffCollision> auditRockLayers() { return rocks.stream().map(RockLayer::geometry).toList(); }

    float plantHeight(float x, float z) {
        return supportHeight(x, z);
    }

    float supportHeight(float x, float z) {
        float result = height(x, z);
        for (var layer : rocks) result = layer.geometry().upper(x, z, result, 1).y();
        return result;
    }

    float plantSlope(float x, float z, float baseline) {
        var result = new CliffCollision.Contact(height(x, z), baseline);
        for (var layer : rocks) result = layer.geometry().upper(x, z, result.y(), result.up());
        return result.up();
    }

    Vector3 surfaceNormal(float x, float z, Vector3 normal) {
        float d = .6f;
        return normal.set(supportHeight(x - d, z) - supportHeight(x + d, z), 2 * d,
            supportHeight(x, z - d) - supportHeight(x, z + d)).nor();
    }

    boolean cliffBlocks(float x, float z, float feet, float radius) {
        for (var layer : rocks) if (layer.geometry().blocks(x, z, feet, radius)) return true;
        return false;
    }

    boolean canTraverseRock(float x, float z, float toX, float toZ) {
        for (var layer : rocks) {
            if (!layer.geometry().hasGeometryNear(toX, toZ, .6f)) continue;
            float from = walkHeight(x, z), to = walkHeight(toX, toZ);
            return Math.abs(to - from) <= .43f && !cliffBlocks(toX, toZ, Math.min(from, to), .36f);
        }
        return true;
    }

    float cliffVegetation(float x, float z) {
        float best = height(x, z) - .025f, result = 1;
        for (var layer : rocks) {
            var face = layer.geometry().upper(x, z, best, 1);
            if (face.y() <= best) continue;
            best = face.y();
            float slope = (float) Math.toDegrees(Math.acos(Math.clamp(face.up(), -1, 1)));
            result = layer.vegetation() * (1 - smooth(25, 40, slope));
        }
        return result;
    }

    boolean cliffSupportsTree(float x, float z, float radius) {
        boolean near = false;
        for (var layer : rocks) near |= layer.geometry().hasGeometryNear(x, z, radius);
        if (!near) return true;
        if (cliffVegetation(x, z) <= 0) return false;
        float y = plantHeight(x, z);
        for (int i = 0; i < 8; i++) {
            float nx = x + radius * MathUtils.cosDeg(i * 45), nz = z + radius * MathUtils.sinDeg(i * 45);
            if (Math.abs(plantHeight(nx, nz) - y) > radius + .5f) return false;
        }
        return true;
    }

    void validatedRocks() { validatedRocks = true; }
    boolean usesValidatedRocks() { return validatedRocks; }
    void dressCliffGround(CliffSurface surface, CliffDefinition.Stone stone) {
        cliffGround.add(new CliffBlend(surface, linear(stone.face()).lerp(linear(stone.sun()), .22f)));
    }

    boolean affectsPlanting(float x, float z, float radius) {
        if (bedrockDelta != null || landscapeChanged != null) {
            int firstX = Math.max(0, (int) Math.floor((x - radius) / STEP));
            int lastX = Math.min(columns, (int) Math.ceil((x + radius) / STEP));
            int firstZ = Math.max(0, (int) Math.floor((z - radius) / STEP));
            int lastZ = Math.min(rows, (int) Math.ceil((z + radius) / STEP));
            for (int j = firstZ; j <= lastZ; j++) {
                for (int i = firstX; i <= lastX; i++) {
                    if (landscapeChanged != null && landscapeChanged[j][i]
                        || bedrockDelta != null && bedrockDelta[j][i] != 0) return true;
                }
            }
        }
        for (var surface : cliffGround) if (surface.surface().affectsTerrain(x, z, radius, rivers != null)) return true;
        for (var layer : rocks) if (layer.geometry().hasGeometryNear(x, z, radius)) return true;
        return false;
    }

    private float profile(int i, int j) {
        float x = i * STEP, z = j * STEP;
        float valley = valley(x, z);
        float terrain = valley;
        boolean rocky = false;
        for (Form form : forms) {
            var a = form.spec();
            float dx = x - a.center().x(), dz = z - a.center().z();
            if (Math.abs(dx) >= form.reach() || Math.abs(dz) >= form.reach()) continue;
            float ax = form.axis().x(dx, dz) / a.radii().x();
            float az = form.axis().z(dx, dz) / a.radii().z();
            // The asymmetry and shelf are fixed parts of each authored profile.
            float radius = (float) Math.hypot(ax, az);
            if (radius > 1.19f) continue;
            float shape = radius > 0.00001f ? (ax * ax * ax - 3 * ax * az * az) / (radius * radius) : 0;
            float r = radius * (1 + 0.11f * ax - 0.055f * az + 0.09f * ax * az + shape * 0.13f);
            if (r >= 1) continue;
            float shoulder = 1 - smooth(form.ridge() ? 0.33f : 0.63f, 1, r);
            float crown;
            if (form.ridge()) {
                crown = (1 - r) * (1 - smooth(0.72f, 1, r));
            } else if (form.rock()) {
                float scarp = 1 - smooth(a.rim() - 0.035f, a.rim() + 0.08f, r);
                float bench = 1 - smooth(a.rim() + 0.14f, a.rim() + 0.24f, r);
                crown = 0.73f * scarp + 0.27f * bench;
            } else {
                crown = 1 - smooth(a.rim(), Math.min(1, a.rim() + 0.58f), r);
            }
            float summit = a.top() - (form.rock() ? 9f : 4f) * r;
            float landHeight = valley + (a.base() - valley) * shoulder + (summit - a.base()) * crown;
            if (landHeight > terrain) {
                terrain = landHeight;
                rocky = form.rock();
            }
        }
        var water = network.waterAt.nearest(x, z);
        boolean gorge = water != null && water.id().equals("east-canyon") && z < 890;
        if (gorge) {
            var p = water.position();
            float edge = p.offset() - p.width() / 2;
            float lift = (1 - smooth(70, 183, edge)) * (1 - smooth(790, 1000, z));
            float variation = (float) Math.sin(z * 0.018f) * 0.5f + 0.5f;
            float flank = p.y() + 7 + MathUtils.lerp(42, 63, variation) * smooth(8, 24 + 8 * variation, edge);
            if (flank > terrain) {
                terrain = MathUtils.lerp(terrain, flank, lift);
                rocky |= lift > .35f;
            }
        }
        naturalSurvey[j][i] = terrain;
        terrain = engineered(x, z, terrain);
        if (water != null) {
            var p = water.position();
            float edge = p.offset() - p.width() / 2;
            boolean plunge = water.id().equals("west-river") && z > 659 && z < 745;
            float depth = 1.5f + (plunge ? 8f : 4.5f) * (1 - smooth(0, p.width() * 0.51f, p.offset()));
            float bank = p.y() - depth + 3.8f * smooth(0, 10, edge);
            terrain = MathUtils.lerp(bank, terrain, smooth(0.5f, gorge ? 13 : plunge ? 24 : 32, edge));
        }
        float coast = polygonDistance(design.bay().outline(), x, z);
        if (coast < 27) {
            float bank = design.bay().level() - 2 + 5.2f * smooth(0, 16, coast);
            terrain = MathUtils.lerp(bank, terrain, smooth(0, 27, coast));
        }
        rockyScarp[j][i] = rocky;
        return terrain;
    }

    private static float valley(float x, float z) {
        return 21 + .008f * Math.abs(x - 1510) + .003f * Math.max(0, 1700 - z);
    }

    private static float padEdge(Pad pad, float dx, float dz) {
        return Math.max(Math.abs(pad.axis().x(dx, dz)) - pad.area().width() / 2,
            Math.abs(pad.axis().z(dx, dz)) - pad.area().depth() / 2);
    }

    private float engineered(float x, float z, float terrain) {
        for (Pad pad : pads) {
            var a = pad.area();
            float dx = x - a.center().x(), dz = z - a.center().z();
            if (Math.abs(dx) > pad.reach() || Math.abs(dz) > pad.reach()) continue;
            float edge = padEdge(pad, dx, dz);
            terrain = MathUtils.lerp(terrain, a.grade(), 1 - smooth(0, pad.margin(), edge));
        }

        var road = network.roadsAt.nearest(x, z);
        if (road != null) {
            var p = road.position();
            float edge = p.offset() - p.width() / 2;
            float broad = MathUtils.clamp(Math.abs(terrain - p.y()) * 1.15f + 20, 29, 65);
            terrain = MathUtils.lerp(terrain, p.y() - 0.26f, 1 - smooth(5, broad, edge));
            terrain = network.roadsAt.belowNearbyRoads(x, z, terrain);
        }
        return terrain;
    }

    float height(float x, float z) {
        float gx = MathUtils.clamp(x / STEP, 0, columns), gz = MathUtils.clamp(z / STEP, 0, rows);
        int i = Math.min(columns - 1, (int) gx), j = Math.min(rows - 1, (int) gz);
        float u = gx - i, v = gz - j, a = heights[j][i], b = heights[j][i + 1];
        float c = heights[j + 1][i], d = heights[j + 1][i + 1];
        return u + v <= 1 ? a + (b - a) * u + (c - a) * v : d + (c - d) * (1 - u) + (b - d) * (1 - v);
    }

    float walkHeight(float x, float z) {
        var hit = network.roadsAt.nearest(x, z);
        if (hit != null && hit.position().offset() <= hit.position().width() * 0.5f) {
            return hit.position().y() + 0.11f;
        }
        return plantHeight(x, z);
    }

    Vector3 normal(float x, float z, Vector3 normal) {
        return normal.set(height(x - STEP, z) - height(x + STEP, z), 2 * STEP,
            height(x, z - STEP) - height(x, z + STEP)).nor();
    }

    Color tint(float x, float z, float up, Color color) {
        float elevation = height(x, z);
        color.set(OPEN).lerp(HIGH, smooth(55, 190, elevation) * 0.65f);
        if (rivers == null) {
            BiomeMask mask = mask(x, z);
            if (mask != null) color.set(mask.color());
        } else {
            for (var mask : masks) {
                if (x < mask.minX() - 27 || x > mask.maxX() + 27 || z < mask.minZ() - 27 || z > mask.maxZ() + 27) continue;
                float wiggle = 10 * TerrainGenerator.noise(9269, x / 42, z / 48);
                float edge = polygonDistance(mask.biome().outline(), x, z) + wiggle;
                color.lerp(mask.color(), 1 - smooth(-19, 17, edge));
            }
        }
        if (rivers != null) {
            float broad = TerrainGenerator.noise(492532, x / 120, z / 144);
            float exposure = TerrainGenerator.noise(698123, x / 39, z / 55);
            color.mul(1 + .20f * broad + .07f * exposure);
        }
        if (up < 0.94f) color.lerp(STONE, 1 - smooth(0.42f, 0.94f, up));
        if (height(x, z) > 160) color.lerp(STONE, smooth(161, 297, height(x, z)) * 0.88f);
        if (bedrock != null && rockyScarp[(int) (z / STEP)][(int) (x / STEP)]) {
            float amount = 1 - smooth(.46f, .89f, up);
            if (amount > 0) {
                float tone = bedBand(x, height(x, z), z);
                color.lerp(BEDROCK_SHADE, amount * (.40f - .28f * tone));
                color.lerp(BEDROCK_LIGHT, amount * (.29f + .24f * tone));
            }
        }
        for (var cliff : cliffGround) {
            float layer = cliff.surface().weatheredGround(x, z, rivers != null);
            if (layer <= 0) continue;
            float weathering = .50f + .30f * TerrainGenerator.noise(8454, x / 19, z / 23);
            if (rivers == null) color.lerp(TALUS, layer * weathering * .72f);
            else {
                float exposure = (1 - smooth(.50f, .96f, up)) * .78f + weathering * .22f;
                color.lerp(cliff.mineral(), layer * exposure);
            }
        }
        if (rivers != null) {
            var water = rivers.shore(x, z);
            float wet = 1 - smooth(2, 14, water.edge());
            color.lerp(SHORE, wet * water.sand());
            color.lerp(STONE, wet * water.rock() * .83f);
        } else {
            var shore = network.waterAt.nearest(x, z);
            if (shore != null) {
                var p = shore.position();
                float edge = p.offset() - p.width() / 2;
                boolean rocky = shore.id().equals("east-canyon") && z < 890
                    || shore.id().equals("west-river") && z < 758;
                float shoal = shore.id().equals("west-river")
                    ? Math.max(fadeBand(z, 1150, 1305), fadeBand(z, 1665, 1830)) : fadeBand(z, 1720, 1885);
                color.lerp(rocky ? STONE : SHORE,
                    (1 - smooth(1.3f, rocky ? 16 : 12, edge)) * (rocky ? 0.94f : shoal * 0.9f));
            }
            float coast = polygonDistance(design.bay().outline(), x, z);
            if (coast < 15) {
                float picnic = fadeBand(x, 1000, 1570) * smooth(2020, 2170, z);
                color.lerp(SHORE, picnic * (1 - smooth(2, 15, coast)));
            }
        }
        var road = network.roadsAt.nearest(x, z);
        if (road != null) {
            var p = road.position();
            color.lerp(DIRT, (1 - smooth(0.5f, 9.5f, p.offset() - p.width() / 2)) * 0.65f);
        }
        return color;
    }

    void materialWeights(float x, float z, float up, Vector2 weights) {
        float variation = TerrainGenerator.noise(25779, x / 29, z / 37);
        float slope = (float) Math.toDegrees(Math.acos(Math.clamp(up, -1, 1)));
        boolean scarp = rockyScarp[(int) (z / STEP)][(int) (x / STEP)];
        float stone = smooth(scarp ? 23 : 30, 55, slope + 7 * variation);
        stone = Math.max(stone, smooth(150, 260, height(x, z)) * (.68f + .19f * variation));
        var water = rivers.shore(x, z);
        var nearWater = 1 - smooth(2, 13, water.edge());
        stone = Math.max(stone, nearWater * water.rock());
        float road = 1 - smooth(.15f, 9, network.roadsAt.edgeDistance(x, z));
        float soil = Math.max(road * .78f, nearWater * Math.max(.19f, water.sand()));
        for (var cliff : cliffGround) {
            float talus = cliff.surface().weatheredGround(x, z, true);
            soil = Math.max(soil, talus * (.49f + .21f * variation));
            float outcrop = smooth(.22f, .78f, .52f + .42f * variation);
            stone = Math.max(stone, talus * Math.max(outcrop, 1 - smooth(.53f, .94f, up)));
        }
        weights.set(stone, Math.min(1 - stone, soil));
    }

    private static float fadeBand(float value, float start, float end) {
        return smooth(start, start + 35, value) * (1 - smooth(end - 35, end, value));
    }

    String biome(float x, float z) {
        var mask = mask(x, z);
        return mask == null ? "" : mask.biome().type();
    }

    private BiomeMask mask(float x, float z) {
        for (int i = masks.size() - 1; i >= 0; i--) {
            var mask = masks.get(i);
            if (x >= mask.minX() && x <= mask.maxX() && z >= mask.minZ() && z <= mask.maxZ()
                && inside(mask.biome().outline(), x, z)) return mask;
        }
        return null;
    }

    static boolean inside(List<RegionDesign.Point> ring, float x, float z) {
        boolean inside = false;
        var a = ring.getLast();
        for (var b : ring) {
            if ((a.z() > z) != (b.z() > z) && x < (b.x() - a.x()) * (z - a.z()) / (b.z() - a.z()) + a.x()) {
                inside = !inside;
            }
            a = b;
        }
        return inside;
    }

    static float polygonDistance(List<RegionDesign.Point> ring, float x, float z) {
        var a = ring.getLast();
        float best = Float.POSITIVE_INFINITY;
        for (var b : ring) {
            float dx = b.x() - a.x(), dz = b.z() - a.z();
            float t = MathUtils.clamp(((x - a.x()) * dx + (z - a.z()) * dz) / (dx * dx + dz * dz), 0, 1);
            float ux = x - a.x() - dx * t, uz = z - a.z() - dz * t;
            best = Math.min(best, ux * ux + uz * uz);
            a = b;
        }
        float magnitude = (float) Math.sqrt(best);
        return inside(ring, x, z) ? -magnitude : magnitude;
    }

    static float areaDistance(RegionDesign.Area area, float x, float z) {
        var axis = new Axis(area.heading());
        float dx = x - area.center().x(), dz = z - area.center().z();
        return Math.max(Math.abs(axis.x(dx, dz)) - area.width() / 2,
            Math.abs(axis.z(dx, dz)) - area.depth() / 2);
    }

    static float smooth(float low, float high, float value) {
        float t = MathUtils.clamp((value - low) / (high - low), 0, 1);
        return t * t * (3 - 2 * t);
    }

    static Color linear(String hex) {
        Color c = Color.valueOf(hex);
        return c.set((float) Math.pow(c.r, 2.2), (float) Math.pow(c.g, 2.2), (float) Math.pow(c.b, 2.2), 1);
    }
}
