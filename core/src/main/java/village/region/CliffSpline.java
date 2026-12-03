package village.region;

import com.badlogic.gdx.math.MathUtils;

import java.util.ArrayList;
import java.util.List;

/** A metre-indexed Catmull–Rom curve with separate surveyed foot and crest elevations. */
final class CliffSpline {
    private record Sample(float x, float z, float foot, float crest, float s) {}
    record Frame(float x, float z, float foot, float crest, float s, float tx, float tz, float nx, float nz) {
        float height() { return crest - foot; }
    }
    record Projection(float s, float depth, float distance) {}

    private final List<Sample> samples;
    private final List<Frame> frames;
    private final int sign;
    private final long seed;
    private final float heightVariation;
    private final CliffDefinition.Relief relief;

    CliffSpline(CliffDefinition definition) {
        sign = definition.side();
        seed = definition.seed();
        heightVariation = definition.relief().heightVariation();
        relief = definition.relief();
        var knots = definition.knots();
        var dense = new ArrayList<Sample>();
        var first = knots.getFirst();
        dense.add(new Sample(first.x(), first.z(), first.foot(), first.crest(), 0));
        for (int i = 0; i + 1 < knots.size(); i++) {
            var a = knots.get(Math.max(0, i - 1));
            var b = knots.get(i);
            var c = knots.get(i + 1);
            var d = knots.get(Math.min(knots.size() - 1, i + 2));
            float length = length(c.x() - b.x(), c.z() - b.z());
            if (length < 2 || length > 500) throw new IllegalArgumentException("Cliff knots are too near or far apart");
            int count = Math.max(12, (int) Math.ceil(length / 0.65));
            for (int j = 1; j <= count; j++) {
                float t = (float) j / count;
                float x = curve(a.x(), b.x(), c.x(), d.x(), t), z = curve(a.z(), b.z(), c.z(), d.z(), t);
                float foot = elevation(a.foot(), b.foot(), c.foot(), d.foot(), t);
                float crest = elevation(a.crest(), b.crest(), c.crest(), d.crest(), t);
                var prev = dense.getLast();
                dense.add(new Sample(x, z, foot, crest, prev.s() + length(x - prev.x(), z - prev.z())));
            }
        }
        samples = List.copyOf(dense);
        int n = (int) Math.ceil(length() / definition.step());
        if (n > 1600) throw new IllegalArgumentException("Split long cliffs into authored sections");
        var arc = new ArrayList<Frame>(n + 1);
        for (int i = 0; i <= n; i++) arc.add(at(length() * i / n));
        frames = List.copyOf(arc);
    }

    List<Frame> frames() { return frames; }
    float length() { return samples.getLast().s(); }

    Frame at(float station) {
        float s = MathUtils.clamp(station, 0, length());
        var p = interpolate(s);
        var a = interpolate(Math.max(0, s - 0.7f));
        var b = interpolate(Math.min(length(), s + 0.7f));
        float dx = b.x() - a.x(), dz = b.z() - a.z(), distance = length(dx, dz);
        if (distance < .01f) throw new IllegalArgumentException("Degenerate cliff curve at " + s);
        float tx = dx / distance, tz = dz / distance;
        float rise = heightVariation * OpenSimplex2.noise2(seed + 431, s / 124, .37)
            * RegionGround.smooth(0, 27, Math.min(s, length() - s));
        float height = Math.max(6, p.crest() + rise - p.foot());
        if (relief.tipHeight() > 0) height = MathUtils.lerp(relief.tipHeight(), height, taper(s));
        return new Frame(p.x(), p.z(), p.foot(), p.foot() + height, s, tx, tz, -sign * tz, sign * tx);
    }

    float taper(float s) {
        if (relief.tipHeight() == 0) return 1;
        float start = Math.min(relief.startBlend(), length() * .28f);
        float end = Math.min(relief.endBlend(), length() * .28f);
        return Math.min(RegionGround.smooth(0, start, s), RegionGround.smooth(0, end, length() - s));
    }

    Projection project(float x, float z) {
        float best = Float.POSITIVE_INFINITY, at = 0;
        for (int i = 1; i < frames.size(); i++) {
            var a = frames.get(i - 1);
            var b = frames.get(i);
            float dx = b.x() - a.x(), dz = b.z() - a.z();
            float t = MathUtils.clamp(((x - a.x()) * dx + (z - a.z()) * dz) / (dx * dx + dz * dz), 0, 1);
            float ox = x - a.x() - t * dx, oz = z - a.z() - t * dz;
            float sq = ox * ox + oz * oz;
            if (sq < best) {
                best = sq;
                at = MathUtils.lerp(a.s(), b.s(), t);
            }
        }
        var p = at(at);
        return new Projection(at, -(x - p.x()) * p.nx() - (z - p.z()) * p.nz(), (float) Math.sqrt(best));
    }

    private Sample interpolate(float s) {
        int a = 0, b = samples.size() - 1;
        while (a + 1 < b) {
            int m = (a + b) / 2;
            if (samples.get(m).s() <= s) a = m; else b = m;
        }
        var p = samples.get(a);
        var q = samples.get(b);
        float t = (s - p.s()) / (q.s() - p.s());
        return new Sample(MathUtils.lerp(p.x(), q.x(), t), MathUtils.lerp(p.z(), q.z(), t),
            MathUtils.lerp(p.foot(), q.foot(), t), MathUtils.lerp(p.crest(), q.crest(), t), s);
    }

    private static float elevation(float a, float b, float c, float d, float t) {
        return MathUtils.clamp(curve(a, b, c, d, t), Math.min(b, c), Math.max(b, c));
    }

    private static float curve(float a, float b, float c, float d, float t) {
        return b + .5f * t * ((c - a) + t * (2 * a - 5 * b + 4 * c - d + t * (3 * (b - c) + d - a)));
    }

    private static float length(float x, float z) { return (float) Math.hypot(x, z); }
}
