package village.region;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

record RegionDesign(float width, float depth, Map<String, RoadClass> classes, List<Road> roads,
                    List<Water> water, Basin bay, List<Bridge> bridges, List<Plot> plots, List<Site> sites,
                    List<Landform> landforms, List<Rock> rocks, List<Biome> biomes, List<Landmark> landmarks,
                    List<View> views, List<Tour> tours) {
    record Point(float x, float z) {}
    record Location(float x, float z, float y) {}
    record RoadClass(float width, float radius, float maxGrade) {}
    record Road(String id, String type, String parent, String outlet, List<String> serves, List<Location> points) {}
    record Water(String id, List<RegionPath.Knot> points) {}
    record Basin(float level, List<Point> outline) {}
    record Bridge(String id, String road, Point at, float length, String kind) {}
    record Plot(String id, String name, Area area, float houseWidth, float houseDepth, float houseHeight) {}
    record Site(String id, String name, Area area, List<Building> buildings) {}
    record Building(float x, float z, float width, float depth, float height, String use) {}
    record Biome(String id, String type, List<Point> outline) {}
    record Landmark(String id, String name, Location location) {}
    record Rock(String model, float scale, float x, float z, float yaw, float crest) {}
    record View(String id, String mode, Location position, Location target) {}
    record Tour(String id, List<String> paths, float speed, boolean water, Point turnAt) {}

    record Area(Point center, float grade, float width, float depth, float heading) {}
    record Landform(String name, Point center, Point radii, float top, float base,
                    float rim, float heading, String kind) {}

    static RegionDesign load() {
        try (var stream = RegionDesign.class.getResourceAsStream("/region/master-plan.json")) {
            if (stream == null) throw new IllegalStateException("Missing region/master-plan.json");
            var root = new JsonReader().parse(stream);
            if (root.getInt("version") != 1) throw new IllegalArgumentException("Unknown master plan format");
            return parse(root);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static RegionDesign parse(JsonValue root) {
        var classes = new LinkedHashMap<String, RoadClass>();
        for (var c : root.get("roadClasses")) {
            classes.put(c.name, new RoadClass(c.getFloat(0), c.getFloat(1), c.getFloat(2)));
        }
        var roads = read(root, "roads", row -> new Road(row.getString("id"), row.getString("class"),
            row.getString("join", null), row.getString("joinsAtEnd", null), strings(row, "serves"),
            read(row, "points", RegionDesign::location)));
        var water = read(root, "water", row -> new Water(row.getString("id"), read(row, "points",
            p -> new RegionPath.Knot(p.getFloat(0), p.getFloat(1), p.getFloat(2), p.getFloat(3)))));
        var bay = root.get("bay");
        return new RegionDesign(root.get("size").getFloat(0), root.get("size").getFloat(1), Map.copyOf(classes),
            roads, water, new Basin(bay.getFloat("level"), read(bay, "outline", RegionDesign::point)),
            read(root, "bridges", r -> new Bridge(r.getString("id"), r.getString("road"), point(r.get("at")),
                r.getFloat("length"), r.getString("kind"))),
            read(root, "plots", r -> new Plot(r.getString("id"), r.getString("name"), area(r),
                r.get("house").getFloat(0), r.get("house").getFloat(1), r.get("house").getFloat(2))),
            read(root, "sites", r -> new Site(r.getString("id"), r.getString("name"), area(r),
                read(r, "buildings", b -> new Building(b.getFloat(0), b.getFloat(1), b.getFloat(2), b.getFloat(3),
                    b.getFloat(4), b.getString(5))))),
            read(root, "landforms", r -> new Landform(r.getString("name"), point(r.get("center")), point(r.get("radii")),
                r.getFloat("top"), r.getFloat("base"), r.getFloat("rim"), r.getFloat("heading"), r.getString("kind"))),
            read(root, "rockPlacements", r -> new Rock(r.getString(0), r.getFloat(1), r.getFloat(2), r.getFloat(3),
                r.getFloat(4), r.size == 6 ? r.getFloat(5) : Float.NaN)),
            read(root, "biomes", r -> new Biome(r.getString("id"), r.getString("type"), read(r, "outline", RegionDesign::point))),
            read(root, "landmarks", r -> new Landmark(r.getString("id"), r.getString("name"), location(r.get("position")))),
            read(root, "views", r -> new View(r.getString("id"), r.getString("eye"), location(r.get("position")), location(r.get("target")))),
            read(root, "routes", r -> new Tour(r.getString("id"), strings(r, "paths"), r.getFloat("speed"),
                r.getString("mode").equals("water"), r.has("turnAt") ? point(r.get("turnAt")) : null)));
    }

    private static Point point(JsonValue v) { return new Point(v.getFloat(0), v.getFloat(1)); }

    private static Location location(JsonValue v) {
        return new Location(v.getFloat(0), v.getFloat(1), v.getFloat(2));
    }

    private static Area area(JsonValue v) {
        return new Area(point(v.get("center")), v.getFloat("grade"), v.getFloat("width"),
            v.getFloat("depth"), v.getFloat("heading"));
    }

    private static List<String> strings(JsonValue v, String name) {
        return v.has(name) ? List.of(v.get(name).asStringArray()) : List.of();
    }

    private static <T> List<T> read(JsonValue root, String name, Function<JsonValue, T> converter) {
        List<T> result = new ArrayList<>();
        for (JsonValue child : root.get(name)) result.add(converter.apply(child));
        return List.copyOf(result);
    }
}
