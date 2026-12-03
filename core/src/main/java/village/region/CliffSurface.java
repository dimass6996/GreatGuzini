package village.region;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;

import java.util.ArrayList;
import java.util.List;

final class CliffSurface {
    private final CliffSpline spline;
    private final CliffProfile profile;
    private final CliffProtection protection;
    private final List<CliffMeshGenerator.Column> columns;
    private final float terrainBlending;
    private final CliffDefinition.Relief relief;
    private final BoundingBox bounds = new BoundingBox().inf();

    CliffSurface(CliffSpline spline, CliffProfile profile, CliffProtection protection,
                 List<CliffMeshGenerator.Column> columns, float terrainBlending, CliffDefinition.Relief relief) {
        this.spline = spline;
        this.profile = profile;
        this.protection = protection;
        this.columns = columns;
        this.terrainBlending = terrainBlending;
        this.relief = relief;
        for (var col : columns) for (var v : col.vertices()) bounds.ext(v);
    }

    BoundingBox bounds() { return bounds; }
    float terrainMargin(boolean landscaped) {
        return landscaped ? 35 + 25 * terrainBlending : 20 + 20 * terrainBlending;
    }
    List<CliffMeshGenerator.Column> columns() { return columns; }

    List<CliffMeshGenerator.Triangle> triangles(int first, int last, int stride) {
        var result = new ArrayList<CliffMeshGenerator.Triangle>();
        for (int i = first; i < last; i += stride) {
            var a = columns.get(i);
            var b = columns.get(Math.min(last, i + stride));
            var outward = new Vector3(a.frame().nx(), 0, a.frame().nz());
            for (int r = 0; r < a.vertices().size() - 1; r++) {
                var p = a.vertices().get(r);
                var q = b.vertices().get(r);
                var u = a.vertices().get(r + 1);
                var v = b.vertices().get(r + 1);
                boolean cap = r >= a.crestRow();
                Vector3 reference = cap ? Vector3.Y : outward;
                face(result, p, q, u, r, cap, reference);
                face(result, q, v, u, r, cap, reference);
            }
            if (relief.massEmbed() > 0) {
                var rearA = a.vertices().getLast();
                var rearB = b.vertices().getLast();
                var bottomA = rearFoot(a);
                var bottomB = rearFoot(b);
                var inward = new Vector3(outward).scl(-1);
                face(result, rearA, rearB, bottomA, -1, false, inward);
                face(result, rearB, bottomB, bottomA, -1, false, inward);
                var down = new Vector3(0, -1, 0);
                face(result, bottomA, bottomB, a.vertices().getFirst(), -1, false, down);
                face(result, bottomB, b.vertices().getFirst(), a.vertices().getFirst(), -1, false, down);
            }
        }
        if (first == 0) end(result, columns.getFirst(), -1);
        if (last == columns.size() - 1) end(result, columns.getLast(), 1);
        return result;
    }

    private static void end(List<CliffMeshGenerator.Triangle> result, CliffMeshGenerator.Column c, int direction) {
        var f = c.frame();
        var base = rearFoot(c);
        var normal = new Vector3(f.tx() * direction, 0, f.tz() * direction);
        for (int r = 0; r + 1 < c.vertices().size(); r++) {
            face(result, base, c.vertices().get(r), c.vertices().get(r + 1), r, false, normal);
        }
    }

    private static Vector3 rearFoot(CliffMeshGenerator.Column c) {
        var rear = c.vertices().getLast();
        return new Vector3(rear.x, Math.min(c.vertices().getFirst().y - .2f, rear.y - .35f), rear.z);
    }

    private static void face(List<CliffMeshGenerator.Triangle> result, Vector3 a, Vector3 b, Vector3 c, int layer,
                             boolean cap, Vector3 reference) {
        var t = new CliffMeshGenerator.Triangle(a, b, c, layer, cap);
        result.add(t.normal().dot(reference) >= 0 ? t : new CliffMeshGenerator.Triangle(a, c, b, layer, cap));
    }

    /** Depth of the actual tessellated section at the given arc length, used by the module seating probes. */
    float faceDepth(float station, float y) {
        int count = columns.size() - 1;
        float position = MathUtils.clamp(station / spline.length(), 0, 1) * count;
        int i = Math.min(count - 1, (int) position);
        return MathUtils.lerp(columnDepth(columns.get(i), y), columnDepth(columns.get(i + 1), y), position - i);
    }

    private static float columnDepth(CliffMeshGenerator.Column column, float y) {
        var v = column.vertices();
        if (y <= v.getFirst().y) return column.offsets().getFirst();
        if (y >= v.get(column.crestRow()).y) return column.offsets().get(column.crestRow());
        for (int i = 1; i <= column.crestRow(); i++) {
            if (v.get(i).y >= y) {
                float t = (y - v.get(i - 1).y) / (v.get(i).y - v.get(i - 1).y);
                return MathUtils.lerp(column.offsets().get(i - 1), column.offsets().get(i), t);
            }
        }
        throw new IllegalStateException("Cliff section has no height interval");
    }

    float heightUnderMesh(float x, float z, float original, boolean landscaped) {
        float margin = terrainMargin(landscaped);
        if (x < bounds.min.x - margin || x > bounds.max.x + margin
            || z < bounds.min.z - margin || z > bounds.max.z + margin) return original;
        var closest = spline.project(x, z);
        var frame = spline.at(closest.s());
        float d = closest.depth();
        int last = columns.size() - 1;
        float position = MathUtils.clamp(closest.s() / spline.length(), 0, 1) * last;
        int i = Math.min(last - 1, (int) position);
        var a = columns.get(i);
        var b = columns.get(i + 1);
        float rear = MathUtils.lerp(a.offsets().getLast(), b.offsets().getLast(), position - i);
        float crest = MathUtils.lerp(a.offsets().get(a.crestRow()), b.offsets().get(b.crestRow()), position - i);
        float end = Math.min(RegionGround.smooth(0, relief.startBlend() + 14 * terrainBlending, closest.s()),
            RegionGround.smooth(0, relief.endBlend() + 14 * terrainBlending, spline.length() - closest.s()));
        float outside = landscaped ? -33 - 25 * terrainBlending : -17 - 20 * terrainBlending;
        float collar = RegionGround.smooth(outside, -3f, d)
            * (1 - RegionGround.smooth(rear - 1.5f, rear + 3 + 11 * terrainBlending, d)) * end;
        if (collar <= 0) return original;
        float allowed = protection.blend(x, z);
        float foot = frame.foot() - .32f;
        if (landscaped) {
            float exposure = MathUtils.lerp(1.8f, 5.2f, terrainBlending);
            foot += Math.clamp(original - foot, -3.2f, exposure);
        }
        float top = MathUtils.lerp(topHeight(a, d), topHeight(b, d), position - i) - .70f;
        // The tall backing starts behind the crest, keeping the terrain grid out of the visible fronts.
        float back = RegionGround.smooth(crest + 1.6f, crest + 6.6f, d);
        return MathUtils.lerp(original, MathUtils.lerp(foot, top, back), collar * allowed);
    }

    private static float topHeight(CliffMeshGenerator.Column c, float depth) {
        int crest = c.crestRow();
        if (depth <= c.offsets().get(crest)) return c.frame().crest();
        for (int row = crest + 1; row < c.vertices().size(); row++) {
            if (depth <= c.offsets().get(row)) {
                var previous = c.offsets().get(row - 1);
                var current = c.offsets().get(row);
                return MathUtils.lerp(c.vertices().get(row - 1).y, c.vertices().get(row).y, (depth - previous) / (current - previous));
            }
        }
        return c.vertices().getLast().y;
    }

    float fractured(float station, float h) { return profile.joints(station, h); }

    float weatheredGround(float x, float z, boolean landscaped) {
        float margin = terrainMargin(landscaped);
        if (x < bounds.min.x - margin || x > bounds.max.x + margin || z < bounds.min.z - margin
            || z > bounds.max.z + margin) return 0;
        var spot = spline.project(x, z);
        float distance = spot.depth();
        float width = landscaped ? 25 + terrainBlending * 19 : 12 + terrainBlending * 13;
        float fade = 1 - RegionGround.smooth(2, width, Math.abs(distance + 2));
        float ends = Math.min(RegionGround.smooth(0, relief.startBlend(), spot.s()),
            RegionGround.smooth(0, relief.endBlend(), spline.length() - spot.s()));
        return fade * ends * protection.blend(x, z);
    }

    float backSupport(float x, float y, float z) {
        var p = spline.project(x, z);
        var f = spline.at(p.s());
        if (p.s() < .15f || p.s() > spline.length() - .15f || y > f.crest()
            || y < f.foot() - Math.max(1.6f, f.height() * relief.massEmbed())) return -100;
        int last = columns.size() - 1;
        float at = p.s() / spline.length() * last;
        int i = Math.min(last - 1, (int) at);
        var a = columns.get(i);
        var b = columns.get(i + 1);
        float rear = MathUtils.lerp(a.offsets().getLast(), b.offsets().getLast(), at - i);
        float top = MathUtils.lerp(topHeight(a, p.depth()), topHeight(b, p.depth()), at - i);
        if (y > top) return -100;
        return Math.min(p.depth() - faceDepth(p.s(), y), rear - p.depth());
    }

    boolean affectsTerrain(float x, float z, float radius, boolean landscaped) {
        float margin = terrainMargin(landscaped) + radius;
        return x >= bounds.min.x - margin && x <= bounds.max.x + margin
            && z >= bounds.min.z - margin && z <= bounds.max.z + margin;
    }
}
