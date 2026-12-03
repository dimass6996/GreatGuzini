package village.building;

import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class BuildingKit {
    static final String ROOT = "building/";
    final Map<String, BuildingPartDefinition> parts = new LinkedHashMap<>();
    final List<String> slots;
    final Map<String, Fixture> fixtures = new LinkedHashMap<>();

    record Fixture(String socket, List<BuildingPartDefinition.Bounds> collision) {}

    BuildingKit() {
        try (InputStream input = resource("kit.json")) {
            JsonValue root = new JsonReader().parse(input);
            if (root.getInt("schema") != 1) throw new IllegalArgumentException("Unknown kit schema");
            slots = List.of(root.get("slots").asStringArray());
            for (JsonValue part : root.get("parts")) {
                List<BuildingSocket> sockets = new ArrayList<>();
                List<BuildingPartDefinition.Bounds> collision = new ArrayList<>();
                for (JsonValue value : part.get("sockets")) {
                    sockets.add(new BuildingSocket(value.getString("kind"), vector(value.get("point")),
                        value.getInt("direction"), value.getBoolean("required")));
                }
                for (JsonValue value : part.get("collision")) collision.add(bounds(value));
                List<Integer> turns = new ArrayList<>();
                for (int turn : part.get("orientations").asIntArray()) turns.add(turn);
                var definition = new BuildingPartDefinition(part.getString("id"), part.getInt("version"),
                    BuildingPartDefinition.Type.valueOf(part.getString("type")), part.getString("model"),
                    vector(part.get("dimensions")), vector(part.get("pivot")), bounds(part), List.copyOf(turns),
                    List.copyOf(sockets), List.copyOf(collision), List.of(part.get("slots").asStringArray()),
                    BuildingPartDefinition.Movement.valueOf(part.getString("movement")), part.getString("opening"),
                    part.getString("support"), part.getString("placement"), part.getInt("triangles"));
                if (parts.putIfAbsent(definition.id(), definition) != null) {
                    throw new IllegalArgumentException("Duplicate part " + definition.id());
                }
            }
        } catch (java.io.IOException error) {
            throw new java.io.UncheckedIOException(error);
        }
        try (InputStream source = resource("props/sources.json")) {
            for (JsonValue asset : new JsonReader().parse(source)) {
                List<BuildingPartDefinition.Bounds> bodies = new ArrayList<>();
                for (JsonValue volume : asset.get("collision")) bodies.add(bounds(volume));
                fixtures.put(asset.getString("id"), new Fixture(asset.getString("socket"), List.copyOf(bodies)));
            }
        } catch (java.io.IOException error) {
            throw new java.io.UncheckedIOException(error);
        }
    }

    static InputStream resource(String name) {
        InputStream input = BuildingKit.class.getClassLoader().getResourceAsStream(ROOT + name);
        if (input == null) throw new IllegalArgumentException("Missing kit resource " + name);
        return input;
    }

    List<BuildingPartDefinition.Bounds> fixtureCollisions(BuildingBlueprint plan) {
        List<BuildingPartDefinition.Bounds> areas = new ArrayList<>();
        for (BuildingFixtureInstance object : plan.fixtures) {
            for (var box : fixtures.get(object.prop).collision()) areas.add(box.transformed(object.transform()));
        }
        return List.copyOf(areas);
    }

    BuildingPartDefinition part(String id) {
        BuildingPartDefinition part = parts.get(id);
        if (part == null) throw new IllegalArgumentException("Unknown part " + id);
        return part;
    }

    static Vector3 vector(JsonValue data) {
        return new Vector3(data.getFloat(0), data.getFloat(1), data.getFloat(2));
    }

    static BuildingPartDefinition.Bounds bounds(JsonValue data) {
        Vector3 min = vector(data.get("min"));
        Vector3 max = vector(data.get("max"));
        return new BuildingPartDefinition.Bounds(min.x, min.y, min.z, max.x, max.y, max.z);
    }
}
