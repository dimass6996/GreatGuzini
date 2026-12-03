package village.nature;

import com.badlogic.gdx.math.MathUtils;
import java.util.ArrayList;
import java.util.List;

/** Shared plan-view spline for surface strips and terrain masks. */
final class Watercourse {
    record Knot(float x, float z, float height, float width) {}
    record Section(float x, float z, float height, float width, float distance, float slope) {}
    record Sample(float offset, float height, float width) {}
    private final List<Section> sections;

    Watercourse(List<Knot> knots) {
        List<Section> route = new ArrayList<>();
        Knot first = knots.getFirst();
        route.add(new Section(first.x(), first.z(), first.height(), first.width(), 0, 0));
        float distance = 0;
        for (int i = 0; i < knots.size() - 1; i++) {
            Knot a = knots.get(Math.max(0, i - 1)), b = knots.get(i);
            Knot c = knots.get(i + 1), d = knots.get(Math.min(knots.size() - 1, i + 2));
            int steps = (int) Math.ceil(Math.hypot(c.x() - b.x(), c.z() - b.z()) / 1.5);
            for (int step = 1; step <= steps; step++) {
                float t = (float) step / steps;
                float x = curve(a.x(), b.x(), c.x(), d.x(), t);
                float z = curve(a.z(), b.z(), c.z(), d.z(), t);
                float h = MathUtils.lerp(b.height(), c.height(), t);
                float width = MathUtils.lerp(b.width(), c.width(), t);
                Section last = route.getLast();
                float length = (float) Math.hypot(x - last.x(), z - last.z());
                distance += length;
                route.add(new Section(x, z, h, width, distance, (last.height() - h) / length));
            }
        }
        sections = List.copyOf(route);
    }

    List<Section> sections() {
        return sections;
    }

    Sample sample(float x, float z) {
        float nearest = Float.POSITIVE_INFINITY;
        float height = 0, width = 0;
        Section a = sections.getFirst();
        for (int i = 1; i < sections.size(); i++) {
            Section b = sections.get(i);
            float dx = b.x() - a.x(), dz = b.z() - a.z();
            float t = MathUtils.clamp(((x - a.x()) * dx + (z - a.z()) * dz) / (dx * dx + dz * dz), 0, 1);
            float u = x - a.x() - dx * t, v = z - a.z() - dz * t;
            float sq = u * u + v * v;
            if (sq < nearest) {
                nearest = sq;
                height = MathUtils.lerp(a.height(), b.height(), t);
                width = MathUtils.lerp(a.width(), b.width(), t);
            }
            a = b;
        }
        return new Sample((float) Math.sqrt(nearest), height, width);
    }

    private static float curve(float a, float b, float c, float d, float t) {
        return b + t * (0.5f * (c - a) + t * (a - 2.5f * b + 2 * c - 0.5f * d
            + t * (0.5f * (d - a) + 1.5f * (b - c))));
    }
}
