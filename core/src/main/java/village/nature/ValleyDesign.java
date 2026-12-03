package village.nature;

import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import java.util.ArrayList;
import java.util.List;

public record ValleyDesign(int size, long seed, List<Landform> landforms, Watercourse river,
                           Watercourse road, List<Placement> placements, List<Grove> groves,
                           List<List<Vector3>> ridges, List<View> views) {
    public record Landform(float x, float z, float radiusX, float radiusZ, float height, float plateau) {}
    public record Placement(String asset, float x, float z, float yOffset, float yaw, float sx, float sy, float sz) {}
    public record Grove(String asset, float x, float z, float radiusX, float radiusZ,
                        int count, float spacing, float minSize, float maxSize) {}
    public record View(String name, Vector3 position, Vector3 target, boolean eye) {}

    static ValleyDesign parse(String json) {
        JsonValue root = new JsonReader().parse(json);
        List<Landform> landforms = new ArrayList<>();
        for (JsonValue row : root.get("landforms")) {
            landforms.add(new Landform(row.getFloat(0), row.getFloat(1), row.getFloat(2),
                row.getFloat(3), row.getFloat(4), row.getFloat(5)));
        }
        List<Placement> placements = new ArrayList<>();
        for (JsonValue row : root.get("placements")) {
            placements.add(new Placement(row.getString(0), row.getFloat(1), row.getFloat(2),
                row.getFloat(3), row.getFloat(4), row.getFloat(5), row.getFloat(6), row.getFloat(7)));
        }
        List<Grove> groves = new ArrayList<>();
        for (JsonValue row : root.get("groves")) {
            groves.add(new Grove(row.getString(0), row.getFloat(1), row.getFloat(2), row.getFloat(3),
                row.getFloat(4), row.getInt(5), row.getFloat(6), row.getFloat(7), row.getFloat(8)));
        }
        List<View> views = new ArrayList<>();
        for (JsonValue row : root.get("views")) {
            boolean eye = row.get(2).isNull();
            views.add(new View(row.getString(0), new Vector3(row.getFloat(1), eye ? 0 : row.getFloat(2),
                row.getFloat(3)), new Vector3(row.getFloat(4), row.getFloat(5), row.getFloat(6)), eye));
        }
        List<List<Vector3>> ridges = new ArrayList<>();
        for (JsonValue ridge : root.get("ridges")) {
            List<Vector3> points = new ArrayList<>();
            for (JsonValue row : ridge) points.add(new Vector3(row.getFloat(0), row.getFloat(1), row.getFloat(2)));
            ridges.add(List.copyOf(points));
        }
        return new ValleyDesign(root.getInt("size"), root.getLong("seed"), List.copyOf(landforms),
            path(root.get("river")), path(root.get("road")), List.copyOf(placements), List.copyOf(groves),
            List.copyOf(ridges), List.copyOf(views));
    }

    private static Watercourse path(JsonValue points) {
        var knots = new ArrayList<Watercourse.Knot>();
        for (JsonValue row : points) {
            knots.add(new Watercourse.Knot(row.getFloat(0), row.getFloat(1), row.getFloat(2), row.getFloat(3)));
        }
        return new Watercourse(knots);
    }
}
