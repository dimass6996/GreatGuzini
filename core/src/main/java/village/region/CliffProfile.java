package village.region;

import com.badlogic.gdx.math.MathUtils;

import java.util.ArrayList;
import java.util.List;

final class CliffProfile {
    private final CliffDefinition definition;
    private final CliffSpline spline;
    private final CliffProtection protection;
    private final float bedGrade;

    CliffProfile(CliffDefinition definition, CliffSpline spline, CliffProtection protection) {
        this.definition = definition;
        this.spline = spline;
        this.protection = protection;
        bedGrade = (float) Math.tan(Math.toRadians(definition.style().geologicalTilt()));
    }

    // Scale shelf elevations together where the authored wall tapers towards its ends.
    List<CliffDefinition.Shelf> shelves(CliffSpline.Frame frame) {
        var result = new ArrayList<CliffDefinition.Shelf>();
        var shelves = definition.shelves();
        if (shelves.isEmpty()) return result;
        var style = definition.style();
        int count = shelves.size();
        float high = shelves.getLast().height() + shelves.getLast().epsilon() + 1.8f;
        float compression = Math.min(1, frame.height() / high);
        float centre = frame.s() - spline.length() * .5f;
        float[] activity = new float[count];
        float[] transitions = new float[count];
        float[] ceilings = new float[count];
        float ceiling = frame.height() - 1.8f * compression;
        for (int i = count - 1; i >= 0; i--) {
            var band = shelves.get(i);
            float next = i + 1 < count ? shelves.get(i + 1).height() : high;
            float room = next - band.height() - band.epsilon() - .38f;
            float bevel = Math.min(style.edgeBevel(), Math.max(0, room * .72f));
            transitions[i] = (band.epsilon() + bevel) * compression;
            ceilings[i] = Math.min(ceiling - transitions[i],
                frame.height() - (high - band.height() + bevel) * compression);
            ceiling = ceilings[i] - .38f * compression;
            activity[i] = terraceActivity(frame.s(), i);
        }
        float previous = Math.min(.65f, frame.height() * .1f);
        for (int i = 0; i < count; i++) {
            var band = shelves.get(i);
            float heightNoise = bedNoise(frame.s(), i, 61);
            float widthNoise = bedNoise(frame.s(), i, 104);
            float warp = style.terraceVariation() * 3 * heightNoise;
            float width = band.width() * (1 + widthNoise * style.terraceVariation() * .64f);
            // A dying shelf can feed one wider bed. Its share also draws the common level toward it.
            float drift = 0;
            if (i > 0) {
                var lower = shelves.get(i - 1);
                float moved = lower.width() * (1 - activity[i - 1]) * .36f;
                width += moved;
                drift += moved * (lower.height() - band.height());
            }
            if (i + 1 < count) {
                var upper = shelves.get(i + 1);
                float moved = upper.width() * (1 - activity[i + 1]) * .24f;
                width += moved;
                drift += moved * (upper.height() - band.height());
            }
            warp += .70f * style.terraceVariation() * drift / Math.max(.01f, width);
            float slope = band.tilt() + bedGrade;
            float elevation = (band.height() + centre * slope + warp) * compression;
            elevation = MathUtils.clamp(elevation, previous, Math.max(previous, ceilings[i]));
            width *= activity[i] * MathUtils.lerp(.58f, 1, compression) * MathUtils.lerp(.12f, 1, spline.taper(frame.s()));
            result.add(new CliffDefinition.Shelf(elevation, width, transitions[i], slope));
            previous = elevation + transitions[i] + .38f * compression;
        }
        return result;
    }

    private float terraceActivity(float s, int band) {
        float continuity = definition.style().terraceContinuity();
        if (continuity == 0 || continuity == 1) return continuity;
        float period = definition.relief().ledgeLength() > 0 ? definition.relief().ledgeLength()
            : 54 + 20 * definition.style().rockScale();
        float drift = bedNoise(s, band, 175) * .19f;
        float wave = .5f + .5f * MathUtils.cos(MathUtils.PI2 * (s / period + band * .31f + drift));
        return 1 - RegionGround.smooth(continuity - .13f, continuity + .13f, wave);
    }

    private float bedNoise(float s, int band, long offset) {
        return OpenSimplex2.noise2(definition.seed() + offset, s / (36 * definition.style().rockScale()),
            .17 + band * .79);
    }

    static float baseOffset(float h, float incline, List<CliffDefinition.Shelf> shelves) {
        float result = h * incline;
        for (var shelf : shelves) result += shelf.width() * RegionGround.smooth(shelf.height(), shelf.height() + shelf.epsilon(), h);
        return result;
    }

    float offset(CliffSpline.Frame frame, List<CliffDefinition.Shelf> shelves, float h) {
        float grade = definition.incline() * (1 + definition.relief().inclineVariation()
            * OpenSimplex2.noise2(definition.seed() + 322, frame.s() / 106, .68));
        float nominal = baseOffset(h, grade, shelves);
        var noise = definition.noise();
        var style = definition.style();
        float rockScale = style.rockScale();
        // On heavily weathered slopes, ease the foot and shoulders into the steeper middle.
        float rounding = RegionGround.smooth(.45f, .9f, definition.incline())
            * RegionGround.smooth(1.5f, 4.5f, style.edgeBevel()) * style.terrainBlending();
        if (rounding > 0) {
            float t = MathUtils.clamp(h / frame.height(), 0, 1);
            nominal += rounding * .57f * definition.incline() * frame.height()
                * (float) Math.sin(MathUtils.PI2 * t) / MathUtils.PI2;
        }
        long seed = definition.seed();
        float s = frame.s();
        float largePeriod = noise.largePeriod() * rockScale;
        float finePeriod = noise.finePeriod() * rockScale;
        float low = noise.large() * OpenSimplex2.noise2(seed, s / largePeriod, h / largePeriod);
        float fine = noise.fine() / rockScale * OpenSimplex2.noise2(seed ^ 0x9E3779B97F4A7C15L,
            s / finePeriod, h / finePeriod);
        float edge = RegionGround.smooth(0, 9, Math.min(s, spline.length() - s));
        float vertical = RegionGround.smooth(0, 3.2f, h) * RegionGround.smooth(0, 4.5f, frame.height() - h);
        float safe = protection.blend(frame.x() - frame.nx() * nominal, frame.z() - frame.nz() * nominal);
        return (nominal + (low + fine + joints(s, h)) * definition.relief().protrusion() * edge * vertical * safe)
            * definition.relief().horizontalScale();
    }

    float joints(float s, float h) {
        // Several aligned fractures with mildly leaning edges; the geology continues between modules.
        var style = definition.style();
        if (style.fractureDensity() == 0) return 0;
        float u = s + (.085f - .32f * bedGrade) * h + 18;
        float period = definition.stone().fracturePeriod() * style.rockScale() / style.fractureDensity();
        int index = MathUtils.floor(u / period);
        float delta = Float.POSITIVE_INFINITY;
        for (int i = index - 1; i <= index + 1; i++) {
            float centre = i * period + .2f * period * OpenSimplex2.noise2(definition.seed() + 44, i * .93, .12);
            delta = Math.min(delta, Math.abs(u - centre));
        }
        float depth = 2.4f * Math.min(1, .34f + .66f * style.fractureDensity());
        float edge = 2.9f * style.rockScale() + style.edgeBevel() * .34f;
        return depth * (1 - RegionGround.smooth(.30f, edge, delta));
    }
}
