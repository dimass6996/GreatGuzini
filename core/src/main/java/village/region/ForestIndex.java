package village.region;

import com.badlogic.gdx.utils.LongMap;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

final class ForestIndex {
    record Spacing(float trunkGap, float crownMultiplier, float densityRelief) {
        Spacing {
            if (trunkGap < 0 || densityRelief < 0 || crownMultiplier <= densityRelief) {
                throw new IllegalArgumentException("Invalid forest spacing coefficients");
            }
        }

        float distance(ForestPlan.Plant a, ForestPlan.Plant b) {
            return distance(a.trunkRadius(), b.trunkRadius(), a.crownRadius(), b.crownRadius(),
                (a.density() + b.density()) * 0.5f);
        }

        private float distance(float trunkA, float trunkB, float crownA, float crownB, float density) {
            return Math.max(trunkA + trunkB + trunkGap, (crownA + crownB) * (crownMultiplier - densityRelief * density));
        }
    }

    private final LongMap<List<ForestPlan.Plant>> cells = new LongMap<>();
    private final float cellSide;
    private final Spacing spacing;
    private float maxTrunk, maxCrown, maxRender;

    int auditBuckets() { return cells.size; }
    float auditCellSize() { return cellSide; }

    ForestIndex(float cellSide, Spacing spacing) {
        if (cellSide <= 0) throw new IllegalArgumentException("Invalid forest cell size");
        this.cellSide = cellSide;
        this.spacing = spacing;
    }

    void add(ForestPlan.Plant plant) {
        long key = key(cell(plant.x()), cell(plant.z()));
        List<ForestPlan.Plant> list = cells.get(key);
        if (list == null) {
            list = new ArrayList<>();
            cells.put(key, list);
        }
        list.add(plant);
        maxTrunk = Math.max(maxTrunk, plant.trunkRadius());
        maxCrown = Math.max(maxCrown, plant.crownRadius());
        maxRender = Math.max(maxRender, plant.renderRadius());
    }

    boolean conflicts(ForestPlan.Plant candidate) {
        // A neighbour could have density zero and the largest measured radii in the index.
        float reach = spacing.distance(candidate.trunkRadius(), maxTrunk, candidate.crownRadius(),
            maxCrown, candidate.density() * 0.5f);
        return any(candidate.x(), candidate.z(), reach, other -> {
            if (other == candidate) return false;
            float minDistance = spacing.distance(candidate, other);
            return betweenSquared(candidate.x(), candidate.z(), other.x(), other.z()) < minDistance * minDistance;
        });
    }

    int canopyLayers(float x, float z) {
        int layers = 0;
        int x0 = cell(x - maxRender), x1 = cell(x + maxRender);
        int z0 = cell(z - maxRender), z1 = cell(z + maxRender);
        for (int j = z0; j <= z1; j++) for (int i = x0; i <= x1; i++) {
            var list = cells.get(key(i, j));
            if (list == null) continue;
            for (var tree : list) if (tree.underCrown(x, z) && ++layers == 2) return layers;
        }
        return layers;
    }

    boolean blocked(float x, float z, float feet, float bodyHeight, float bodyRadius) {
        return any(x, z, maxRender + bodyRadius, t -> {
            if (feet >= t.y() + t.height() || feet + bodyHeight <= t.y()) return false;
            float r = t.trunkRadius() + bodyRadius;
            return betweenSquared(x, z, t.x(), t.z()) < r * r
                || (feet + bodyHeight > t.y() + t.geometry().crownBase() * t.scale() && t.underCrown(x, z));
        });
    }

    /** Exact nearest distance, expanding until no point outside the query can improve the result. */
    float nearest(ForestPlan.Plant plant, boolean trunkGap) {
        float reach = cellSide;
        float best = Float.POSITIVE_INFINITY;
        float extra = trunkGap ? plant.trunkRadius() + maxTrunk : 0;
        while (true) {
            int x0 = cell(plant.x() - reach), x1 = cell(plant.x() + reach);
            int z0 = cell(plant.z() - reach), z1 = cell(plant.z() + reach);
            for (int j = z0; j <= z1; j++) for (int i = x0; i <= x1; i++) {
                var list = cells.get(key(i, j));
                if (list == null) continue;
                for (var other : list) {
                    if (other == plant) continue;
                    float d = (float) Math.sqrt(betweenSquared(plant.x(), plant.z(), other.x(), other.z()));
                    if (trunkGap) d -= plant.trunkRadius() + other.trunkRadius();
                    best = Math.min(d, best);
                }
            }
            if (best + extra <= reach || reach >= 8192) return best;
            reach *= 2;
        }
    }

    private boolean any(float x, float z, float reach, Predicate<ForestPlan.Plant> match) {
        int x0 = cell(x - reach), x1 = cell(x + reach), z0 = cell(z - reach), z1 = cell(z + reach);
        for (int j = z0; j <= z1; j++) for (int i = x0; i <= x1; i++) {
            var list = cells.get(key(i, j));
            if (list == null) continue;
            for (var other : list) if (match.test(other)) return true;
        }
        return false;
    }

    private static float betweenSquared(float ax, float az, float bx, float bz) {
        float dx = bx - ax, dz = bz - az;
        return dx * dx + dz * dz;
    }

    private int cell(float x) { return (int) Math.floor(x / cellSide); }
    private static long key(int x, int z) { return ((long) x << 32) ^ (z & 0xFFFFFFFFL); }
}
