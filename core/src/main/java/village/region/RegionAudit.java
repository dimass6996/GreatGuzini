package village.region;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class RegionAudit {
    record Trace(String id, float length, float width, float maxGrade, float radius,
                 float wetWithoutStructure, float highestObstruction, float minClearance) {}

    private RegionAudit() {}

    public static void main(String[] args) {
        Locale.setDefault(Locale.ROOT);
        var design = RegionDesign.load();
        var network = new RegionNetwork(design);
        var ground = new RegionGround(design, network);
        var report = trace(design, network, ground, true);
        System.out.println("road\tlength_m\twidth_m\tmax_grade_pct\tmin_radius_m\tunbridged_water_m\tmax_ground_above_road_m\tmin_wet_clearance_m");
        for (Trace line : report) {
            System.out.printf("%s\t%.1f\t%.1f\t%.2f\t%.1f\t%.1f\t%.2f\t%.2f%n", line.id(), line.length(),
                line.width(), line.maxGrade(), line.radius(), line.wetWithoutStructure(), line.highestObstruction(), line.minClearance());
        }
        for (var entry : access(design, network).entrySet()) System.out.printf("Access %s %.1f m%n", entry.getKey(), entry.getValue());
        System.out.printf("Connected automotive corridors %d%n", network.connectedAutomotiveRoads().size());
    }

    static List<Trace> trace(RegionDesign design, RegionNetwork network, RegionGround ground, boolean diagnostic) {
        List<Trace> results = new ArrayList<>();
        for (var road : network.roads.values()) {
            float obstruction = 0, uncovered = 0, clearance = Float.POSITIVE_INFINITY;
            float obstructionAt = -1;
            var samples = road.path().samples();
            if (diagnostic && road.path().maxGrade() > road.standards().maxGrade() + 0.01f) {
                for (int i = 1; i < samples.size(); i++) {
                    var a = samples.get(i - 1);
                    var b = samples.get(i);
                    float grade = Math.abs(b.y() - a.y()) * 100 / (b.station() - a.station());
                    if (grade >= road.path().maxGrade() - 0.02f) {
                        System.out.printf("# grade %s %.2f at %.1f x%.1f z%.1f%n", road.design().id(), grade, b.station(), b.x(), b.z());
                    }
                }
            }
            for (float station = 2; station < road.path().length(); station += 4) {
                var point = road.path().at(station);
                var a = road.path().at(station - 1);
                var b = road.path().at(station + 1);
                float dx = b.x() - a.x(), dz = b.z() - a.z(), distance = (float) Math.hypot(dx, dz);
                var crossing = network.crossing(road.design().id(), station);
                float worstY = Float.NEGATIVE_INFINITY;
                for (float fraction : OFFSETS) {
                    float d = road.standards().width() * fraction / Math.max(distance, 0.01f);
                    float x = point.x() + dz * d, z = point.z() - dx * d;
                    var wet = network.waterAt.nearest(x, z);
                    if (wet != null && wet.position().offset() < wet.position().width() * 0.5f - 0.5f) {
                        worstY = Math.max(worstY, wet.position().y());
                    }
                    if (RegionGround.inside(design.bay().outline(), x, z)) worstY = Math.max(worstY, design.bay().level());
                    float penetration = ground.height(x, z) - (point.y() + 0.11f);
                    if (crossing == null && penetration > obstruction) {
                        obstruction = penetration;
                        obstructionAt = station;
                    }
                }
                if (Float.isFinite(worstY)) {
                    clearance = Math.min(clearance, point.y() - worstY);
                    if (crossing == null) uncovered += 4;
                    if (diagnostic && crossing == null) System.out.printf("# wet %s %.1f x%.1f z%.1f road %.2f water %.2f%n",
                        road.design().id(), station, point.x(), point.z(), point.y(), worstY);
                }
            }
            if (diagnostic && obstruction > 0.10f) {
                var p = road.path().at(obstructionAt);
                System.out.printf("# ground %s %.2f at %.1f x%.1f z%.1f%n", road.design().id(), obstruction, obstructionAt, p.x(), p.z());
            }
            results.add(new Trace(road.design().id(), samples.getLast().station(), road.standards().width(),
                road.path().maxGrade(), road.path().minRadius(), uncovered, obstruction, clearance));
        }
        return List.copyOf(results);
    }

    private static final float[] OFFSETS = {-0.48f, 0f, 0.48f};

    static Map<String, Float> access(RegionDesign design, RegionNetwork network) {
        Map<String, Float> approach = new LinkedHashMap<>();
        for (var plot : design.plots()) approach.put(plot.id(), nearestOutlet(network, plot.id(), plot.area()));
        for (var site : design.sites()) approach.put(site.id(), nearestOutlet(network, site.id(), site.area()));
        return approach;
    }

    private static float nearestOutlet(RegionNetwork network, String id, RegionDesign.Area area) {
        float nearest = Float.POSITIVE_INFINITY;
        var connected = network.connectedAutomotiveRoads();
        for (var road : network.roads.values()) {
            if (!road.design().serves().contains(id)) continue;
            if (!connected.contains(road.design().id()) && !id.equals("CAMP")) continue;
            for (var p : road.path().samples()) nearest = Math.min(nearest, RegionGround.areaDistance(area, p.x(), p.z()));
        }
        return nearest;
    }
}
