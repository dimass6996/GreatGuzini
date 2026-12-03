package village.region;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class RegionNetwork {
    record Road(RegionDesign.Road design, RegionDesign.RoadClass standards, RegionPath path) {}
    record Crossing(RegionDesign.Bridge design, float start, float end) {}

    final Map<String, Road> roads = new LinkedHashMap<>();
    final Map<String, RegionPath> water = new LinkedHashMap<>();
    final CorridorIndex roadsAt = new CorridorIndex();
    final CorridorIndex waterAt = new CorridorIndex();
    final List<Crossing> crossings = new ArrayList<>();

    RegionNetwork(RegionDesign design) {
        for (var river : design.water()) {
            var path = new RegionPath(river.points(), 62);
            water.put(river.id(), path);
            waterAt.add(river.id(), path, river.id().equals("east-canyon") ? 190 : 62);
        }
        for (var spec : design.roads()) {
            var standards = design.classes().get(spec.type());
            List<RegionPath.Knot> knots = new ArrayList<>();
            for (var p : spec.points()) knots.add(new RegionPath.Knot(p.x(), p.z(), p.y(), standards.width()));
            if (spec.parent() != null) snap(knots, 0, spec.parent());
            if (spec.outlet() != null) snap(knots, knots.size() - 1, spec.outlet());
            var path = new RegionPath(knots, standards.radius());
            roads.put(spec.id(), new Road(spec, standards, path));
            roadsAt.add(spec.id(), path, 74);
        }
        for (var bridge : design.bridges()) {
            var path = roads.get(bridge.road()).path();
            float station = path.nearest(bridge.at().x(), bridge.at().z()).station();
            crossings.add(new Crossing(bridge, station - bridge.length() / 2, station + bridge.length() / 2));
        }
    }

    private void snap(List<RegionPath.Knot> knots, int index, String parent) {
        var p = knots.get(index);
        var path = roads.get(parent).path();
        var trace = path.nearest(p.x(), p.z());
        var join = path.at(trace.station());
        knots.set(index, new RegionPath.Knot(join.x(), join.z(), join.y(), p.width()));
    }

    Crossing crossing(String road, float station) {
        for (Crossing c : crossings) {
            if (c.design().road().equals(road) && station >= c.start() && station <= c.end()) return c;
        }
        return null;
    }

    java.util.Set<String> connectedAutomotiveRoads() {
        Map<String, java.util.Set<String>> graph = new LinkedHashMap<>();
        for (Road road : roads.values()) {
            if (!road.design().type().equals("trail")) graph.put(road.design().id(), new java.util.HashSet<>());
        }
        for (Road road : roads.values()) {
            if (!graph.containsKey(road.design().id())) continue;
            connect(graph, road.design().id(), road.design().parent());
            connect(graph, road.design().id(), road.design().outlet());
        }
        var visited = new java.util.LinkedHashSet<String>();
        var next = new java.util.ArrayDeque<String>();
        next.add("valley-highway");
        while (!next.isEmpty()) {
            String id = next.remove();
            if (visited.add(id)) next.addAll(graph.get(id));
        }
        return visited;
    }

    private static void connect(Map<String, java.util.Set<String>> graph, String a, String b) {
        if (b == null || !graph.containsKey(b)) return;
        graph.get(a).add(b);
        graph.get(b).add(a);
    }
}
