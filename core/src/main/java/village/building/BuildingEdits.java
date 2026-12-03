package village.building;

import com.badlogic.gdx.math.Vector3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;

import static village.building.BuildingMaterialDefinition.Pattern.*;

final class BuildingEdits {
    private BuildingEdits() {}

    static void facadeColor(BuildingBlueprint blueprint) {
        var current = blueprint.appearance.slots.get("wallExterior");
        current.color = current.color.equals("668483") ? "aa7655" : "668483";
    }

    static void facadeMaterial(BuildingBlueprint blueprint) {
        var current = blueprint.appearance.slots.get("wallExterior");
        blueprint.appearance.slots.put("wallExterior", current.pattern == SIDING
            ? new BuildingMaterialDefinition(BRICK, "a15d49") : new BuildingMaterialDefinition(SIDING, "b28a60"));
    }

    static void roof(BuildingBlueprint blueprint) {
        var current = blueprint.appearance.slots.get("roof");
        blueprint.appearance.slots.put("roof", current.pattern == STANDING_SEAM
            ? new BuildingMaterialDefinition(SHINGLE, "956a56") : new BuildingMaterialDefinition(STANDING_SEAM, "4c6667"));
        var porch = blueprint.appearance.finishes.get("porch");
        if (porch != null) porch.slots.remove("roof");
    }

    static void frames(BuildingBlueprint blueprint) {
        var current = blueprint.appearance.slots.get("windowFrame");
        current.color = current.color.equals("557b78") ? "e6ba7c" : "557b78";
    }

    static void moveStripes(BuildingBlueprint blueprint) {
        if (blueprint.appearance.graphics.isEmpty()) return;
        var layer = blueprint.appearance.graphics.getFirst();
        layer.v = layer.v > 3.0f ? 2.92f : 3.80f;
        layer.rotation = -layer.rotation;
    }

    static void addWindow(BuildingBlueprint blueprint, BuildingKit kit) {
        for (int i = 0; i < blueprint.parts.size(); i++) {
            BuildingPartInstance wall = blueprint.parts.get(i);
            if (!wall.id.equals("ribbon-edit") || !wall.part.equals("wall-ext-2")) continue;
            var replacement = wall.withPart("wall-ext-window");
            var connection = kit.part(replacement.part).sockets().stream().filter(s -> s.kind().startsWith("opening-")).findFirst().orElseThrow();
            Vector3 mount = connection.placed(replacement);
            var frame = wall.withPart("frame-ext-window");
            frame.id = wall.id + "-frame";
            frame.x = mount.x;
            frame.y = mount.y;
            frame.z = mount.z;
            blueprint.parts.set(i, replacement);
            blueprint.parts.add(frame);
            return;
        }
    }

    static BuildingBlueprint extend(BuildingBlueprint current, BuildingBlueprint expansion) {
        if (!current.id.startsWith("ribbon")) return current;
        record Piece(String part, float x, float y, float z, int turn, String finish, String reverseFinish) {
            Piece(BuildingPartInstance instance) {
                this(instance.part, instance.x, instance.y, instance.z, instance.turn, instance.finish, instance.reverseFinish);
            }
        }
        var previous = new HashMap<Piece, BuildingPartInstance>();
        var occupied = new HashSet<String>();
        for (var instance : current.parts) {
            previous.put(new Piece(instance), instance);
            occupied.add(instance.id);
        }
        var expanded = new ArrayList<BuildingPartInstance>();
        for (var candidate : expansion.parts) {
            var old = previous.get(new Piece(candidate));
            if (old != null) expanded.add(old);
            else {
                if (occupied.contains(candidate.id)) candidate.id = "ext-" + candidate.id;
                expanded.add(candidate);
            }
        }
        expansion.parts = expanded;
        expansion.appearance = current.appearance;
        expansion.fixtures = current.fixtures;
        return expansion;
    }
}
