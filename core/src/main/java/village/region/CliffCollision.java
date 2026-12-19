package village.region;

import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.Intersector;
import com.badlogic.gdx.math.collision.Ray;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.LongMap;

import java.util.ArrayList;
import java.util.List;

/** Spatial index over the actual near visual triangles, including seated modules and talus. */
final class CliffCollision {
    private static final float CELL = 7;
    private record Face(CliffMeshGenerator.Triangle triangle, float normalY, float minY, float maxY) {}
    record Contact(float y, float up) {}
    private final LongMap<List<Face>> grid = new LongMap<>();
    private final List<CliffMeshGenerator.Triangle> triangles = new ArrayList<>();
    private final BoundingBox bounds = new BoundingBox().inf();

    List<CliffMeshGenerator.Triangle> triangles() { return triangles; }
    int auditBuckets() { return grid.size; }
    static float auditCellSize() { return CELL; }

    void add(List<CliffMeshGenerator.Triangle> geometry) {
        for (var t : geometry) {
            var a = t.a();
            var b = t.b();
            var c = t.c();
            bounds.ext(a).ext(b).ext(c);
            float normalY = t.normal().y;
            var face = new Face(t, normalY, Math.min(a.y, Math.min(b.y, c.y)), Math.max(a.y, Math.max(b.y, c.y)));
            triangles.add(t);
            for (int z = cell(Math.min(a.z, Math.min(b.z, c.z))); z <= cell(Math.max(a.z, Math.max(b.z, c.z))); z++) {
                for (int x = cell(Math.min(a.x, Math.min(b.x, c.x))); x <= cell(Math.max(a.x, Math.max(b.x, c.x))); x++) {
                    long id = key(x, z);
                    var bucket = grid.get(id);
                    if (bucket == null) {
                        bucket = new ArrayList<>();
                        grid.put(id, bucket);
                    }
                    bucket.add(face);
                }
            }
        }
    }

    Contact upper(float x, float z, float fallback, float up) {
        if (!within(x, z, 0)) return new Contact(fallback, up);
        var faces = grid.get(key(cell(x), cell(z)));
        if (faces == null) return new Contact(fallback, up);
        float highest = fallback, normal = up;
        for (var face : faces) {
            if (face.normalY() <= .001f || face.maxY() <= highest) continue;
            float y = height(face.triangle(), x, z);
            if (y > highest) {
                highest = y;
                normal = face.normalY();
            }
        }
        return new Contact(highest, normal);
    }

    boolean hasGeometryNear(float x, float z, float radius) {
        if (!within(x, z, radius)) return false;
        for (int j = cell(z - radius); j <= cell(z + radius); j++) {
            for (int i = cell(x - radius); i <= cell(x + radius); i++) {
                if (grid.containsKey(key(i, j))) return true;
            }
        }
        return false;
    }

    boolean blocks(float x, float z, float feet, float radius) {
        if (!within(x, z, radius)) return false;
        float low = feet + .33f, high = feet + 1.76f;
        for (int j = cell(z - radius); j <= cell(z + radius); j++) for (int i = cell(x - radius); i <= cell(x + radius); i++) {
            var faces = grid.get(key(i, j));
            if (faces == null) continue;
            for (var face : faces) {
                if (face.maxY() < low || face.minY() > high) continue;
                // Clip the projected triangle to the body's height before the horizontal test.
                var t = face.triangle();
                var polygon = clip(clip(List.of(t.a(), t.b(), t.c()), low, true), high, false);
                if (polygon.size() < 2) continue;
                if (height(t, x, z) >= low && height(t, x, z) <= high) return true;
                var previous = polygon.getLast();
                for (var point : polygon) {
                    if (segmentDistance2(x, z, previous, point) < radius * radius) return true;
                    previous = point;
                }
            }
        }
        return false;
    }

    boolean intersectsSegment(Vector3 a, Vector3 b) {
        float length = a.dst2(b);
        if (length <= .000001f) return false;
        var ray = new Ray(a, new Vector3(b).sub(a).nor());
        var point = new Vector3();
        float low = Math.min(a.y, b.y), high = Math.max(a.y, b.y);
        for (int j = cell(Math.min(a.z, b.z)); j <= cell(Math.max(a.z, b.z)); j++) {
            for (int i = cell(Math.min(a.x, b.x)); i <= cell(Math.max(a.x, b.x)); i++) {
                var faces = grid.get(key(i, j));
                if (faces == null) continue;
                for (var face : faces) {
                    if (face.maxY() < low || face.minY() > high) continue;
                    var t = face.triangle();
                    if (Intersector.intersectRayTriangle(ray, t.a(), t.b(), t.c(), point)
                        && point.dst2(a) <= length + .00001f) return true;
                }
            }
        }
        return false;
    }

    private static List<Vector3> clip(List<Vector3> original, float y, boolean above) {
        if (original.isEmpty()) return original;
        var polygon = new ArrayList<Vector3>(5);
        var prev = original.getLast();
        for (var next : original) {
            boolean a = above ? prev.y >= y : prev.y <= y;
            boolean b = above ? next.y >= y : next.y <= y;
            if (a != b) polygon.add(new Vector3(prev).lerp(next, (y - prev.y) / (next.y - prev.y)));
            if (b) polygon.add(next);
            prev = next;
        }
        return polygon;
    }

    static float height(CliffMeshGenerator.Triangle t, float x, float z) {
        var a = t.a();
        var b = t.b();
        var c = t.c();
        float bx = b.x - a.x, bz = b.z - a.z, cx = c.x - a.x, cz = c.z - a.z;
        float det = bx * cz - bz * cx;
        if (Math.abs(det) < .00001f) return Float.NEGATIVE_INFINITY;
        float u = ((x - a.x) * cz - (z - a.z) * cx) / det;
        float v = (bx * (z - a.z) - bz * (x - a.x)) / det;
        if (u < -.0001f || v < -.0001f || u + v > 1.0001f) return Float.NEGATIVE_INFINITY;
        return a.y + u * (b.y - a.y) + v * (c.y - a.y);
    }

    private static float segmentDistance2(float x, float z, Vector3 a, Vector3 b) {
        float dx = b.x - a.x, dz = b.z - a.z;
        float length = dx * dx + dz * dz;
        float f = length <= .000001f ? 0 : Math.clamp(((x - a.x) * dx + (z - a.z) * dz) / length, 0, 1);
        float ox = x - a.x - f * dx, oz = z - a.z - f * dz;
        return ox * ox + oz * oz;
    }

    private static int cell(float x) { return (int) Math.floor(x / CELL); }

    private boolean within(float x, float z, float r) {
        return x + r >= bounds.min.x && x - r <= bounds.max.x && z + r >= bounds.min.z && z - r <= bounds.max.z;
    }
    private static long key(int x, int z) { return ((long) x << 32) ^ (z & 0xFFFFFFFFL); }
}
