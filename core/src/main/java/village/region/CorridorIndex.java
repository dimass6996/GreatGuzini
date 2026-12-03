package village.region;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Indexes corridor segments into the cells their terrain influence can reach. */
final class CorridorIndex {
    private static final int CELL_SIZE = 64;
    record Segment(String id, RegionPath.Sample a, RegionPath.Sample b) {}
    record Hit(String id, RegionPath.Projection position) {}
    private final Map<Long, List<Segment>> cells = new HashMap<>();

    void add(String id, RegionPath path, float padding) {
        var points = path.samples();
        for (int i = 1; i < points.size(); i++) {
            var a = points.get(i - 1);
            var b = points.get(i);
            float reach = padding + Math.max(a.width(), b.width()) / 2;
            int startX = cell(Math.min(a.x(), b.x()) - reach), endX = cell(Math.max(a.x(), b.x()) + reach);
            int startZ = cell(Math.min(a.z(), b.z()) - reach), endZ = cell(Math.max(a.z(), b.z()) + reach);
            Segment segment = new Segment(id, a, b);
            for (int z = startZ; z <= endZ; z++) {
                for (int x = startX; x <= endX; x++) cells.computeIfAbsent(key(x, z), k -> new ArrayList<>()).add(segment);
            }
        }
    }

    Hit nearest(float x, float z) {
        var segments = cells.get(key(cell(x), cell(z)));
        if (segments == null) return null;
        RegionPath.Projection best = null;
        String id = null;
        for (Segment segment : segments) {
            var p = RegionPath.project(segment.a(), segment.b(), x, z);
            if (best == null || p.offset() < best.offset()) {
                best = p;
                id = segment.id();
            }
        }
        return new Hit(id, best);
    }

    float edgeDistance(float x, float z) {
        var segments = cells.get(key(cell(x), cell(z)));
        float best = Float.POSITIVE_INFINITY;
        if (segments == null) return best;
        for (var segment : segments) {
            var p = RegionPath.project(segment.a(), segment.b(), x, z);
            best = Math.min(best, p.offset() - p.width() * 0.5f);
        }
        return best;
    }

    float belowNearbyRoads(float x, float z, float terrain) {
        var segments = cells.get(key(cell(x), cell(z)));
        if (segments == null) return terrain;
        // A terrain triangle at a paved junction must clear every overlapping road crown.
        for (Segment segment : segments) {
            var p = RegionPath.project(segment.a(), segment.b(), x, z);
            float edge = p.offset() - p.width() * 0.5f;
            if (edge >= 9) continue;
            float t = RegionGround.smooth(5.5f, 9f, edge);
            float cut = p.y() - 0.42f;
            if (cut < terrain) terrain = cut + (terrain - cut) * t;
        }
        return terrain;
    }

    private static int cell(float coordinate) { return (int) Math.floor(coordinate / CELL_SIZE); }
    private static long key(int x, int z) { return ((long) x << 32) ^ (z & 0xffffffffL); }
}
