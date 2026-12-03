package village.region;

import com.badlogic.gdx.math.MathUtils;

import java.util.ArrayList;
import java.util.List;

/** A grade profile and tangent circular fillets in the XZ plane, resampled for meshes and queries. */
final class RegionPath {
    private static final float STEP = 4;
    record Knot(float x, float z, float y, float width) {}
    record Sample(float x, float z, float y, float width, float station) {}
    record Projection(float offset, float y, float width, float station) {}

    private final List<Sample> samples;
    private final float minRadius;
    private final float maxGrade;

    RegionPath(List<Knot> knots, float desiredRadius) {
        if (knots.size() < 2) throw new IllegalArgumentException("Path requires two knots");
        Builder path = new Builder(knots.getFirst());
        for (int i = 1; i < knots.size() - 1; i++) path.round(knots.get(i - 1), knots.get(i), knots.get(i + 1), desiredRadius);
        path.line(knots.getLast());
        samples = List.copyOf(path.samples);
        minRadius = path.minRadius;
        maxGrade = path.maxGrade;
    }

    List<Sample> samples() { return samples; }
    float length() { return samples.getLast().station(); }
    float minRadius() { return minRadius; }
    float maxGrade() { return maxGrade; }

    Sample at(float station) {
        if (station <= 0) return samples.getFirst();
        if (station >= length()) return samples.getLast();
        int a = 0, b = samples.size() - 1;
        while (b - a > 1) {
            int middle = (a + b) / 2;
            if (samples.get(middle).station() < station) a = middle;
            else b = middle;
        }
        Sample left = samples.get(a), right = samples.get(b);
        float t = (station - left.station()) / (right.station() - left.station());
        return new Sample(MathUtils.lerp(left.x(), right.x(), t), MathUtils.lerp(left.z(), right.z(), t),
            MathUtils.lerp(left.y(), right.y(), t), MathUtils.lerp(left.width(), right.width(), t), station);
    }

    Projection nearest(float x, float z) {
        Projection nearest = null;
        for (int i = 1; i < samples.size(); i++) {
            Sample a = samples.get(i - 1), b = samples.get(i);
            Projection p = project(a, b, x, z);
            if (nearest == null || p.offset() < nearest.offset()) nearest = p;
        }
        return nearest;
    }

    static Projection project(Sample a, Sample b, float x, float z) {
        float dx = b.x() - a.x(), dz = b.z() - a.z();
        float t = MathUtils.clamp(((x - a.x()) * dx + (z - a.z()) * dz) / (dx * dx + dz * dz), 0, 1);
        float ux = x - a.x() - dx * t, uz = z - a.z() - dz * t;
        return new Projection((float) Math.sqrt(ux * ux + uz * uz), MathUtils.lerp(a.y(), b.y(), t),
            MathUtils.lerp(a.width(), b.width(), t), MathUtils.lerp(a.station(), b.station(), t));
    }

    private static final class Builder {
        final List<Sample> samples = new ArrayList<>();
        Knot tail;
        float station;
        float maxGrade;
        float minRadius = Float.POSITIVE_INFINITY;

        Builder(Knot start) {
            tail = start;
            samples.add(new Sample(start.x(), start.z(), start.y(), start.width(), 0));
        }

        void append(Knot next) {
            float distance = distance(tail, next);
            if (distance < 0.0001f) return;
            maxGrade = Math.max(maxGrade, Math.abs(next.y() - tail.y()) / distance * 100);
            station += distance;
            samples.add(new Sample(next.x(), next.z(), next.y(), next.width(), station));
            tail = next;
        }

        void line(Knot end) {
            Knot start = tail;
            int count = (int) Math.ceil(distance(start, end) / STEP);
            for (int i = 1; i <= count; i++) append(lerp(start, end, (float) i / count));
        }

        void round(Knot a, Knot b, Knot c, float desiredRadius) {
            float in = distance(a, b), out = distance(b, c);
            if (in < 0.01f || out < 0.01f) throw new IllegalArgumentException("Coincident path knots near " + b);
            // Hydraulic drops keep their surveyed lips and toes when the plan view bends.
            if (Math.abs(b.y() - a.y()) > in * 1.5f || Math.abs(c.y() - b.y()) > out * 1.5f) {
                line(b);
                return;
            }
            float ix = (b.x() - a.x()) / in, iz = (b.z() - a.z()) / in;
            float ox = (c.x() - b.x()) / out, oz = (c.z() - b.z()) / out;
            double theta = Math.atan2(ix * oz - iz * ox, ix * ox + iz * oz);
            if (Math.abs(theta) < 0.009) {
                line(b);
                return;
            }
            float tangent = (float) Math.tan(Math.abs(theta) * 0.5);
            float cut = Math.min(desiredRadius * tangent, Math.min(in, out) * 0.46f);
            float radius = cut / tangent;
            minRadius = Math.min(minRadius, radius);
            Knot entry = lerp(a, b, 1 - cut / in), exit = lerp(b, c, cut / out);
            line(entry);
            float sign = (float) Math.signum(theta);
            float cx = entry.x() - iz * radius * sign, cz = entry.z() + ix * radius * sign;
            double start = Math.atan2(entry.z() - cz, entry.x() - cx);
            int steps = Math.max(2, (int) Math.ceil(Math.abs(theta) * radius / STEP));
            // Ease grade across the arc while matching the slopes of both tangent segments.
            float length = (float) Math.abs(theta) * radius;
            float m0 = (b.y() - a.y()) / in * length;
            float m1 = (c.y() - b.y()) / out * length;
            for (int i = 1; i < steps; i++) {
                float t = (float) i / steps;
                double angle = start + theta * t;
                float height = hermite(entry.y(), exit.y(), m0, m1, t);
                append(new Knot(cx + (float) Math.cos(angle) * radius, cz + (float) Math.sin(angle) * radius,
                    height, MathUtils.lerp(entry.width(), exit.width(), t)));
            }
            append(exit);
        }
    }

    private static float hermite(float a, float b, float m0, float m1, float t) {
        return a + t * (m0 + t * (3 * (b - a) - 2 * m0 - m1 + t * (2 * (a - b) + m0 + m1)));
    }

    private static float distance(Knot a, Knot b) {
        return (float) Math.hypot(b.x() - a.x(), b.z() - a.z());
    }

    private static Knot lerp(Knot a, Knot b, float t) {
        return new Knot(MathUtils.lerp(a.x(), b.x(), t), MathUtils.lerp(a.z(), b.z(), t),
            MathUtils.lerp(a.y(), b.y(), t), MathUtils.lerp(a.width(), b.width(), t));
    }
}
