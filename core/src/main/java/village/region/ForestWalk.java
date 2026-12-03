package village.region;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

/** Checks a real ground-level connection through the study with the eye controller's clearance. */
final class ForestWalk {
    private static final float STEP = 1;
    private record Step(int cell, float cost, float estimate) {}
    private ForestWalk() {}

    static RegionDesign.Point nearby(ForestPlan plan, float x, float z, int limit, float radius) {
        if (plan.walkable(x, z) && plan.canStand(x, z, radius)) return new RegionDesign.Point(x, z);
        for (int ring = 1; ring <= limit; ring++) {
            for (int a = 0; a < 24; a++) {
                double angle = a * Math.PI / 12;
                float nx = x + ring * (float) Math.cos(angle), nz = z + ring * (float) Math.sin(angle);
                if (plan.walkable(nx, nz) && plan.canStand(nx, nz, radius)) return new RegionDesign.Point(nx, nz);
            }
        }
        return null;
    }

    static List<RegionDesign.Point> path(ForestPlan plan) {
        var study = plan.study;
        var ends = plan.walkEndpoints();
        int side = Math.round(study.size() / STEP) + 1;
        float minX = study.x() - study.size() / 2, minZ = study.z() - study.size() / 2;
        var joined = new ArrayList<RegionDesign.Point>();
        int start = nearestCell(plan, ends.getFirst(), minX, minZ, side);
        joined.add(point(start, minX, minZ, side));
        for (int i = 1; i < ends.size(); i++) {
            int finish = nearestCell(plan, ends.get(i), minX, minZ, side);
            var leg = pathBetween(plan, start, finish, minX, minZ, side);
            if (leg.isEmpty()) return List.of();
            joined.addAll(leg.subList(1, leg.size()));
            start = finish;
        }
        return joined;
    }

    private static List<RegionDesign.Point> pathBetween(ForestPlan plan, int start, int finish,
                                                        float minX, float minZ, int side) {
        int[] previous = new int[side * side];
        Arrays.fill(previous, -1);
        float[] costs = new float[previous.length];
        Arrays.fill(costs, Float.POSITIVE_INFINITY);
        var next = new PriorityQueue<>(Comparator.comparingDouble(Step::estimate).thenComparingInt(Step::cell));
        next.add(new Step(start, 0, distance(start, finish, side)));
        costs[start] = 0;
        previous[start] = start;
        while (!next.isEmpty()) {
            var step = next.remove();
            int current = step.cell();
            if (current == finish) break;
            if (step.cost() > costs[current]) continue;
            int i = current % side, j = current / side;
            var from = point(current, minX, minZ, side);
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                int col = i + dx, row = j + dz;
                if (col < 0 || col >= side || row < 0 || row >= side) continue;
                int at = row * side + col;
                float cost = step.cost() + (float) Math.hypot(dx, dz);
                if (cost >= costs[at]) continue;
                var to = point(at, minX, minZ, side);
                if (!segmentClear(plan, from, to)) continue;
                costs[at] = cost;
                previous[at] = current;
                next.add(new Step(at, cost, cost + distance(at, finish, side)));
            }
        }
        if (previous[finish] < 0) return List.of();
        var points = new ArrayList<RegionDesign.Point>();
        for (int at = finish; at != start; at = previous[at]) points.add(point(at, minX, minZ, side));
        points.add(point(start, minX, minZ, side));
        Collections.reverse(points);
        return points;
    }

    private static float distance(int a, int b, int side) {
        return (float) Math.hypot(a % side - b % side, a / side - b / side);
    }

    private static int nearestCell(ForestPlan plan, RegionDesign.Point desired, float minX, float minZ, int side) {
        int best = -1;
        float distance = Float.POSITIVE_INFINITY;
        for (int at = 0; at < side * side; at++) {
            var point = point(at, minX, minZ, side);
            float dx = point.x() - desired.x(), dz = point.z() - desired.z();
            float d = dx * dx + dz * dz;
            if (d >= distance || !plan.walkable(point.x(), point.z())) continue;
            best = at;
            distance = d;
        }
        if (best < 0 || distance > 12 * 12) throw new IllegalStateException("Blocked forest walk endpoint " + desired);
        return best;
    }

    static boolean segmentClear(ForestPlan plan, RegionDesign.Point from, RegionDesign.Point to) {
        float dx = to.x() - from.x(), dz = to.z() - from.z();
        int samples = Math.max(1, (int) Math.ceil(Math.hypot(dx, dz) / 0.18));
        for (int i = 1; i <= samples; i++) {
            if (!plan.walkable(from.x() + dx * i / samples, from.z() + dz * i / samples)) return false;
        }
        return true;
    }

    private static RegionDesign.Point point(int at, float minX, float minZ, int side) {
        return new RegionDesign.Point(minX + at % side * STEP, minZ + at / side * STEP);
    }
}
