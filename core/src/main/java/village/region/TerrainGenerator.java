package village.region;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class TerrainGenerator {
    record Form(RegionDesign.Landform data, float cos, float sin, long seed) {}
    record Land(float height, boolean stone) {}
    record Ravine(float width, float depth, RegionPath path) {}

    final long seed;
    private final float summitRadius, ridgeContrast, lowlandRelief, uplandRelief, ridgeDetail;
    private final float heightChangeLimit;
    final float structureFade, roadFade;
    private final float erosionDepth;
    private final List<Form> forms = new ArrayList<>();
    private final List<Ravine> ravines = new ArrayList<>();
    private final CorridorIndex ravineIndex = new CorridorIndex();

    static JsonValue settings() {
        try (var source = TerrainGenerator.class.getResourceAsStream("/region/landscape.json")) {
            if (source == null) throw new IllegalStateException("Missing landscape configuration");
            return new JsonReader().parse(source);
        } catch (java.io.IOException error) {
            throw new java.io.UncheckedIOException(error);
        }
    }

    static List<RegionDesign.View> views() { return CliffDefinition.views(settings().require("views")); }

    TerrainGenerator(RegionDesign design, JsonValue settings) {
        seed = settings.getLong("seed");
        summitRadius = settings.getFloat("summitRadius");
        ridgeContrast = settings.getFloat("ridgeContrast");
        lowlandRelief = settings.getFloat("lowlandRelief");
        uplandRelief = settings.getFloat("uplandRelief");
        ridgeDetail = settings.getFloat("ridgeDetail");
        heightChangeLimit = settings.getFloat("heightChangeLimit");
        structureFade = settings.getFloat("structureFade");
        roadFade = settings.getFloat("roadFade");
        erosionDepth = settings.getFloat("erosionDepth");
        for (var form : design.landforms()) {
            forms.add(new Form(form, MathUtils.cosDeg(form.heading()), MathUtils.sinDeg(form.heading()),
                seed + form.name().hashCode() * 31L));
        }
        for (var item : settings.require("ravines")) {
            float width = item.getFloat("width"), depth = item.getFloat("depth");
            var knots = new ArrayList<RegionPath.Knot>();
            for (var point : item.get("path")) knots.add(new RegionPath.Knot(point.getFloat(0), point.getFloat(1), 0, width));
            var path = new RegionPath(knots, 28);
            ravineIndex.add(Integer.toString(ravines.size()), path, width * 1.5f);
            ravines.add(new Ravine(width, depth, path));
        }
    }

    Land shape(float x, float z, float valley, float surveyedFloor, boolean rock) {
        float height = valley;
        boolean stone = false;
        for (var form : forms) {
            var a = form.data();
            float dx = x - a.center().x(), dz = z - a.center().z();
            float u = (dx * form.cos() - dz * form.sin()) / a.radii().x();
            float v = (dx * form.sin() + dz * form.cos()) / a.radii().z();
            if (u * u + v * v > 1.32f) continue;
            float bend = .11f * noise(form.seed(), u * 1.5f, v * 1.5f);
            float wx = u + bend * v + .067f * noise(form.seed() + 57, 2 * u + .5f, 2 * v);
            float wz = v - bend * u + .087f * noise(form.seed() + 91, 2 * u, 2 * v + .4f);
            float radius = (float) Math.hypot(wx, wz);
            float skew = 1 + .18f * wx - .09f * wz + .11f * wx * wz;
            float r = radius * skew;
            if (r >= 1.03f) continue;
            boolean ridge = a.kind().equals("ridge");
            boolean scarp = !a.kind().equals("hill");
            float shoulder = 1 - RegionGround.smooth(ridge ? .31f : .52f, 1, r);
            float top = a.top() - 6 * r;
            float crown;
            if (ridge) {
                // Three offset ridgelines merge above the same surveyed foothill.
                float centre = roundedRadius(wx * .86f, wz * 1.10f, summitRadius);
                float left = roundedRadius((wx + .25f) * 1.18f, (wz - .10f) * 1.13f, summitRadius);
                float right = roundedRadius((wx - .30f) * 1.12f, (wz + .19f) * 1.12f, summitRadius);
                crown = smoothMax(1 - centre, .89f - left, .085f);
                crown = smoothMax(crown, .78f - right, .08f);
                float ribs = noise(form.seed() + 141, wx * 4.1f, wz * 6.6f);
                crown = Math.max(0, crown + ribs * ridgeContrast * RegionGround.smooth(.17f, .85f, r))
                    * (1 - RegionGround.smooth(.72f, 1.0f, r));
            } else if (scarp) {
                float brokenRim = a.rim() + .10f * noise(form.seed() + 109, wx * 2.8f, wz * 2.8f);
                crown = .64f * (1 - RegionGround.smooth(brokenRim - .13f, brokenRim + .14f, r))
                    + .36f * (1 - RegionGround.smooth(brokenRim + .11f, brokenRim + .34f, r));
                top += (4 * wx - 3.5f * wz) + 10 * noise(form.seed() + 191, u * 1.8f, v * 1.8f);
            } else {
                crown = 1 - RegionGround.smooth(a.rim() * .65f, Math.min(1, a.rim() + .58f), r);
            }
            float shape = valley + (a.base() - valley) * shoulder + (top - a.base()) * crown;
            if (shape > height) stone = scarp;
            height = smoothMax(height, shape, 2.7f * shoulder);
        }

        // Bound the fit against the master-plan survey, particularly around existing rock fronts.
        float relief = RegionGround.smooth(34, 145, surveyedFloor);
        float envelope = MathUtils.lerp(3.2f, heightChangeLimit, relief);
        float difference = height - surveyedFloor;
        height = surveyedFloor + difference / (float) Math.hypot(1, difference / envelope);
        float broad = noise(seed + 317, x / 139, z / 174);
        float detail = noise(seed + 503, (x + 4.5f * broad) / 36, (z - 5 * broad) / 53);
        float incision = gully(x, z);
        height += broad * MathUtils.lerp(lowlandRelief, uplandRelief, relief)
            + detail * MathUtils.lerp(.46f, ridgeDetail, relief) - incision;
        return new Land(height, stone || rock);
    }

    private float gully(float x, float z) {
        var hit = ravineIndex.nearest(x, z);
        if (hit == null) return 0;
        var ravine = ravines.get(Integer.parseInt(hit.id()));
        var p = hit.position();
        float s = p.station() / ravine.path().length();
        float width = ravine.width() * (.85f + .28f * noise(seed + 667, s * 4.7f, ravine.depth()));
        float lateral = p.offset() / width;
        float ends = RegionGround.smooth(0, .19f, s) * RegionGround.smooth(0, .25f, 1 - s);
        return (float) Math.exp(-2.2 * lateral * lateral) * ends * ravine.depth();
    }

    void erode(float[][] heights, float[][] protection) {
        // Route runoff on a coarser grid, then interpolate the incisions back over the real terrain vertices.
        int rows = (heights.length + 1) / 2, cols = (heights[0].length + 1) / 2;
        long[] order = new long[rows * cols];
        var flow = new float[rows][cols];
        var cut = new float[rows][cols];
        for (int j = 0; j < rows; j++) for (int i = 0; i < cols; i++) {
            int id = j * cols + i;
            int bits = Float.floatToIntBits(heights[j * 2][i * 2] + 1024);
            order[id] = ((long) bits << 32) | id;
        }
        Arrays.sort(order);
        for (int at = order.length - 1; at >= 0; at--) {
            int id = (int) order[at], i = id % cols, j = id / cols;
            float y = heights[j * 2][i * 2], best = 0;
            int toX = i, toZ = j;
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                int x = i + dx, z = j + dz;
                if (x < 0 || z < 0 || x >= cols || z >= rows) continue;
                float gradient = (y - heights[z * 2][x * 2]) * (dx != 0 && dz != 0 ? .707f : 1);
                if (gradient > best) { best = gradient; toX = x; toZ = z; }
            }
            if (i != toX || j != toZ) flow[toZ][toX] += flow[j][i] + 1;
            cut[j][i] = erosionDepth * RegionGround.smooth(1.7f, 5.2f, (float) Math.log1p(flow[j][i]))
                * RegionGround.smooth(1.25f, 8, best) * RegionGround.smooth(38, 84, y);
        }
        for (int j = 0; j < heights.length; j++) for (int i = 0; i < heights[0].length; i++) {
            int x = i / 2, z = j / 2;
            float a = MathUtils.lerp(cut[z][x], cut[z][Math.min(cols - 1, x + 1)], (i & 1) * .5f);
            int next = Math.min(rows - 1, z + 1);
            float b = MathUtils.lerp(cut[next][x], cut[next][Math.min(cols - 1, x + 1)], (i & 1) * .5f);
            heights[j][i] -= MathUtils.lerp(a, b, (j & 1) * .5f) * protection[j][i];
        }
    }

    private static float roundedRadius(float u, float v, float width) {
        return ((float) Math.sqrt(u * u + v * v + width * width) - width) / ((float) Math.hypot(1, width) - width);
    }

    private static float smoothMax(float a, float b, float radius) {
        if (radius <= 0) return Math.max(a, b);
        float h = Math.max(0, radius - Math.abs(a - b)) / radius;
        return Math.max(a, b) + h * h * radius * .25f;
    }

    static float noise(long seed, float x, float z) { return OpenSimplex2.noise2(seed, x, z); }
}
