package village.nature;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;

final class GroundSurface {
    static final float STEP = 1.6f;
    private static final Color MEADOW_DARK = linear("709c45");
    private static final Color MEADOW_LIGHT = linear("a8c665");
    private static final Color FOREST = linear("53764a");
    private static final Color ROCK = linear("938f88");
    private static final Color SHORE = linear("c5ab7c");
    private static final Color ROAD = linear("c5a172");
    private static final Color BEYOND = linear("759355");
    private final ValleyDesign design;
    private final float[][] heights;
    private final float half;
    private final int segments;

    GroundSurface(ValleyDesign design) {
        this.design = design;
        segments = (int) ((design.size() + 180) / STEP);
        half = segments * STEP * 0.5f;
        heights = new float[segments + 1][segments + 1];
        for (int z = 0; z <= segments; z++) {
            for (int x = 0; x <= segments; x++) heights[z][x] = profile(world(x), world(z));
        }
    }

    int segments() { return segments; }
    float world(int index) { return index * STEP - half; }

    private float profile(float x, float z) {
        Watercourse.Sample river = design.river().sample(x, z);
        Watercourse.Sample road = design.road().sample(x, z);
        float natural = 4.4f + 1.1f * (float) Math.cos((x + z * 0.48f) * 0.036f);
        for (ValleyDesign.Landform form : design.landforms()) {
            float u = (x - form.x()) / form.radiusX(), v = (z - form.z()) / form.radiusZ();
            float d = (float) Math.sqrt(u * u + v * v);
            natural += form.height() * (1 - smooth(form.plateau(), 1, d));
        }
        float roadBlend = 1 - smooth(road.width() * 0.42f, road.width() * 0.5f + 7, road.offset());
        natural = MathUtils.lerp(natural, road.height(), roadBlend);
        float edge = river.offset() - river.width() * 0.5f;
        float depth = 0.17f + 2.2f * (1 - smooth(0, river.width() * 0.5f, river.offset()));
        float bank = river.height() - depth + 2.5f * smooth(-0.15f, 4, edge);
        float shoreBlend = smooth(1.40f, 10.0f, edge);
        float beyond = smooth(169, half - 2, Math.max(Math.abs(x), Math.abs(z)));
        return MathUtils.lerp(MathUtils.lerp(bank, natural, shoreBlend), -5.06f, beyond);
    }

    float height(float x, float z) {
        float gx = MathUtils.clamp((x + half) / STEP, 0, segments);
        float gz = MathUtils.clamp((z + half) / STEP, 0, segments);
        int i = Math.min((int) gx, segments - 1), j = Math.min((int) gz, segments - 1);
        float u = gx - i, v = gz - j;
        float a = heights[j][i], b = heights[j][i + 1];
        float c = heights[j + 1][i], d = heights[j + 1][i + 1];
        if (u + v <= 1) return a + (b - a) * u + (c - a) * v;
        return d + (c - d) * (1 - u) + (b - d) * (1 - v);
    }

    Vector3 normal(float x, float z, Vector3 normal) {
        float dx = height(x - STEP, z) - height(x + STEP, z);
        float dz = height(x, z - STEP) - height(x, z + STEP);
        return normal.set(dx, 2 * STEP, dz).nor();
    }

    Color color(float x, float z, float up, Color color) {
        float tone = 0.5f + 0.22f * MathUtils.sin(x * 0.061f + z * 0.051f)
            + 0.16f * MathUtils.sin(z * 0.119f - x * 0.092f)
            + 0.065f * MathUtils.sin(x * 1.13f - z * 0.93f) * MathUtils.cos(z * 1.49f + x * 1.6f);
        color.set(MEADOW_DARK).lerp(MEADOW_LIGHT, tone);
        float shade = 0;
        for (ValleyDesign.Grove grove : design.groves()) {
            if (!grove.asset().startsWith("pine")) continue;
            float dx = (x - grove.x()) / grove.radiusX(), dz = (z - grove.z()) / grove.radiusZ();
            shade = Math.max(shade, 1 - smooth(0.38f, 1.05f, dx * dx + dz * dz));
        }
        color.lerp(FOREST, shade * 0.76f).lerp(ROCK, 1 - smooth(0.48f, 0.82f, up));
        Watercourse.Sample river = design.river().sample(x, z);
        Watercourse.Sample road = design.road().sample(x, z);
        float edge = river.offset() - river.width() * 0.5f;
        color.lerp(SHORE, 1 - smooth(0.4f, 4.6f, edge));
        float path = (1 - smooth(road.width() * 0.32f, road.width() * 0.69f, road.offset())) * smooth(0.4f, 1.8f, edge);
        float beyond = smooth(169, half - 2, Math.max(Math.abs(x), Math.abs(z)));
        return color.lerp(ROAD, path).lerp(BEYOND, beyond);
    }

    static float smooth(float low, float high, float value) {
        float t = MathUtils.clamp((value - low) / (high - low), 0, 1);
        return t * t * (3 - 2 * t);
    }

    static Color linear(String hex) {
        Color srgb = Color.valueOf(hex);
        return srgb.set((float) Math.pow(srgb.r, 2.2), (float) Math.pow(srgb.g, 2.2),
            (float) Math.pow(srgb.b, 2.2), 1);
    }
}
