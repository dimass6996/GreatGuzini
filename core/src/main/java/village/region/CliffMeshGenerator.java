package village.region;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;

import java.util.ArrayList;
import java.util.List;

final class CliffMeshGenerator {
    record Triangle(Vector3 a, Vector3 b, Vector3 c, int layer, boolean cap) {
        Vector3 normal() { return new Vector3(b).sub(a).crs(new Vector3(c).sub(a)).nor(); }
    }
    record Column(CliffSpline.Frame frame, List<Vector3> vertices, List<Float> offsets, int crestRow) {}

    private final CliffDefinition definition;
    private final CliffSpline spline;
    private final CliffProfile profile;
    private final CliffProtection protection;

    CliffMeshGenerator(CliffDefinition definition, CliffSpline spline, CliffProtection protection) {
        this.definition = definition;
        this.spline = spline;
        this.protection = protection;
        profile = new CliffProfile(definition, spline, protection);
    }

    CliffSurface generate(RegionGround ground) {
        var columns = new ArrayList<Column>();
        for (var frame : spline.frames()) columns.add(column(frame, ground));
        smoothRear(columns, ground);
        validate(columns);
        return new CliffSurface(spline, profile, protection, List.copyOf(columns), definition.style().terrainBlending(),
            definition.relief());
    }

    private Column column(CliffSpline.Frame frame, RegionGround ground) {
        var shelf = profile.shelves(frame);
        var heights = new ArrayList<Float>();
        float at = 0;
        heights.add(-Math.max(1.6f, frame.height() * definition.relief().massEmbed()));
        heights.add(0f);
        for (var band : shelf) {
            rows(heights, at, band.height(), 4);
            rows(heights, band.height(), band.height() + band.epsilon(), definition.style().edgeBevel() > 0 ? 4 : 2);
            at = band.height() + band.epsilon();
        }
        rows(heights, at, frame.height(), 6);

        var vertices = new ArrayList<Vector3>();
        var offsets = new ArrayList<Float>();
        for (float h : heights) {
            float depth = profile.offset(frame, shelf, h);
            Vector3 vertex = point(frame, depth, frame.foot() + h);
            if (h < 0 && definition.relief().massEmbed() > 0) {
                vertex.y = Math.min(vertex.y, ground.height(vertex.x, vertex.z) - .65f);
            }
            vertices.add(vertex);
            offsets.add(depth);
        }
        int crest = vertices.size() - 1;
        float topDepth = offsets.getLast();
        float rear = MathUtils.lerp(Math.min(definition.plateauDepth(), 5), definition.plateauDepth(), spline.taper(frame.s()));
        for (float d = 2; d <= rear; d += 2) {
            var p = point(frame, topDepth + d, frame.crest());
            if (protection.clearance(p.x, p.z) < 0.6f) {
                rear = Math.max(0, d - 2);
                break;
            }
        }
        if (rear < 2) throw new IllegalArgumentException("The cliff crest is too close to a protected corridor at " + frame.s());
        return cap(new Column(frame, List.copyOf(vertices), List.copyOf(offsets), crest), rear, ground);
    }

    private void smoothRear(List<Column> columns, RegionGround ground) {
        float[] width = new float[columns.size()];
        for (int i = 0; i < width.length; i++) {
            Column c = columns.get(i);
            width[i] = c.offsets().getLast() - c.offsets().get(c.crestRow());
        }
        float change = definition.step() * .62f;
        for (int i = 1; i < width.length; i++) width[i] = Math.min(width[i], width[i - 1] + change);
        for (int i = width.length - 2; i >= 0; i--) width[i] = Math.min(width[i], width[i + 1] + change);
        for (int i = 0; i < width.length; i++) columns.set(i, cap(columns.get(i), width[i], ground));
    }

    private Column cap(Column column, float rear, RegionGround ground) {
        var frame = column.frame();
        int crest = column.crestRow();
        var vertices = new ArrayList<>(column.vertices().subList(0, crest + 1));
        var offsets = new ArrayList<>(column.offsets().subList(0, crest + 1));
        float topDepth = offsets.getLast();
        var edge = point(frame, topDepth + rear, 0);
        float join = ground.height(edge.x, edge.z) + .02f;
        float tilt = .026f * OpenSimplex2.noise2(definition.seed() + 297, frame.s() / 24, .6);
        float blending = definition.style().terrainBlending();
        // The rear exposes the same strata where the existing road passes below the shelf.
        for (float along : new float[]{.26f, .51f, .58f, .65f, .72f, .79f, .85f, .92f, .97f, 1}) {
            float depth = topDepth + rear * along;
            Vector3 p = point(frame, depth, frame.crest());
            float blend = RegionGround.smooth(.53f, 1, along);
            if (join < frame.crest() - 3) {
                blend = .10f * blend + .52f * RegionGround.smooth(.59f + tilt, .69f + tilt, along)
                    + .38f * RegionGround.smooth(.81f - tilt, .94f - tilt, along);
            }
            blend = MathUtils.lerp(blend, RegionGround.smooth(.12f, 1, along), blending);
            p.y = MathUtils.lerp(frame.crest(), join, blend);
            offsets.add(depth);
            vertices.add(p);
        }
        return new Column(frame, List.copyOf(vertices), List.copyOf(offsets), crest);
    }

    private static void rows(List<Float> target, float a, float b, int steps) {
        for (int i = 1; i <= steps; i++) target.add(MathUtils.lerp(a, b, (float) i / steps));
    }

    static Vector3 point(CliffSpline.Frame f, float depth, float y) {
        return new Vector3(f.x() - f.nx() * depth, y, f.z() - f.nz() * depth);
    }

    private void validate(List<Column> columns) {
        for (int i = 0; i < columns.size(); i++) {
            var col = columns.get(i);
            for (int r = 0; r < col.vertices().size(); r++) {
                var a = col.vertices().get(r);
                if (!Float.isFinite(a.x + a.y + a.z) || protection.clearance(a.x, a.z) < 0) {
                    throw new IllegalArgumentException("Cliff intersects a protected corridor at " + a + " station " + col.frame().s());
                }
                if (r > 0 && r <= col.crestRow() && a.y <= col.vertices().get(r - 1).y) {
                    throw new IllegalArgumentException("Overlapping cliff shelves");
                }
                if (i > 0 && r <= col.crestRow()) {
                    var previous = columns.get(i - 1).vertices().get(r);
                    float forward = (a.x - previous.x) * col.frame().tx() + (a.z - previous.z) * col.frame().tz();
                    if (forward <= 0.05f) throw new IllegalArgumentException("Cliff offset folds over at " + col.frame().s());
                }
            }
        }
        // Curves may bend, but distinct cross sections must never cut through the same horizontal area.
        for (int i = 0; i < columns.size(); i++) {
            var a = columns.get(i);
            var oa = point(a.frame(), a.offsets().stream().min(Float::compare).orElse(0f), 0);
            for (int j = i + 2; j < columns.size(); j++) {
                var b = columns.get(j);
                var ob = point(b.frame(), b.offsets().stream().min(Float::compare).orElse(0f), 0);
                if (crosses(oa, a.vertices().getLast(), ob, b.vertices().getLast())) {
                    throw new IllegalArgumentException("Cliff sections intersect at " + a.frame().s() + " and " + b.frame().s());
                }
            }
        }
    }

    private static boolean crosses(Vector3 a, Vector3 b, Vector3 c, Vector3 d) {
        return side(a, b, c) * side(a, b, d) < 0 && side(c, d, a) * side(c, d, b) < 0;
    }

    private static float side(Vector3 a, Vector3 b, Vector3 p) {
        return (b.x - a.x) * (p.z - a.z) - (b.z - a.z) * (p.x - a.x);
    }
}
