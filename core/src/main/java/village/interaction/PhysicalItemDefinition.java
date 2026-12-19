package village.interaction;

import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import village.physics.PhysicsMaterial;
import village.physics.PhysicsShape;

import java.io.Reader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Immutable definitions use item-local coordinates in metres. */
public record PhysicalItemDefinition(String id, String name, String category, String model,
                                     PhysicsShape shape, float mass, Vector3 centerOfMass,
                                     Vector3 dimensions, PhysicsMaterial material,
                                     int requiredHands, float holdingForce, List<Grip> grips) {
    public record Grip(String id, String hand, Vector3 position) {
        public Grip {
            if (id == null || id.isBlank() || !List.of("left", "right", "either").contains(hand))
                throw new IllegalArgumentException("Invalid grip");
            position = position.cpy();
        }
        @Override public Vector3 position() { return position.cpy(); }
    }

    public PhysicalItemDefinition {
        if (id == null || id.isBlank() || name == null || name.isBlank() || category == null || category.isBlank()
            || model == null || model.isBlank() || shape == null || shape.staticOnly()
            || !Float.isFinite(mass) || mass <= 0 || !Float.isFinite(holdingForce) || holdingForce <= 0
            || requiredHands < 1 || requiredHands > 2 || grips == null || grips.size() < requiredHands
            || centerOfMass == null || dimensions == null || material == null
            || !finite(centerOfMass) || !finite(dimensions)
            || dimensions.x <= 0 || dimensions.y <= 0 || dimensions.z <= 0)
            throw new IllegalArgumentException("Invalid item definition " + id);
        centerOfMass = centerOfMass.cpy();
        dimensions = dimensions.cpy();
        grips = List.copyOf(grips);
        if (grips.stream().map(Grip::id).distinct().count() != grips.size())
            throw new IllegalArgumentException("Duplicate grip in " + id);
    }

    @Override public Vector3 centerOfMass() { return centerOfMass.cpy(); }
    @Override public Vector3 dimensions() { return dimensions.cpy(); }

    /** A translated convex hull keeps Bullet CCD available for offset centres of mass. */
    public PhysicsShape bodyShape() {
        if (centerOfMass.isZero()) return shape;
        var vertices=new ArrayList<PhysicsShape.Point>();
        if (shape instanceof PhysicsShape.Box) {
            for (float x:new float[]{-.5f,.5f}) for (float y:new float[]{-.5f,.5f}) for (float z:new float[]{-.5f,.5f})
                vertices.add(translated(x*dimensions.x,y*dimensions.y,z*dimensions.z));
        } else if (shape instanceof PhysicsShape.Cylinder cylinder) {
            for (int ring:new int[]{-1,1}) for (int i=0;i<16;i++) {
                double angle=i*Math.PI/8;
                vertices.add(translated(cylinder.radius()*(float)Math.cos(angle),ring*cylinder.height()*.5f,
                    cylinder.radius()*(float)Math.sin(angle)));
            }
        } else if (shape instanceof PhysicsShape.Sphere sphere) {
            for (int row=0;row<=8;row++) for (int i=0;i<16;i++) {
                double latitude=(row/8.0-.5)*Math.PI, angle=i*Math.PI/8;
                float r=sphere.radius()*(float)Math.cos(latitude);
                vertices.add(translated(r*(float)Math.cos(angle),sphere.radius()*(float)Math.sin(latitude),r*(float)Math.sin(angle)));
            }
        } else throw new IllegalArgumentException("Unsupported offset shape for "+id);
        return new PhysicsShape.Hull(vertices,.003f);
    }

    private PhysicsShape.Point translated(float x,float y,float z) {
        return new PhysicsShape.Point(x-centerOfMass.x,y-centerOfMass.y,z-centerOfMass.z);
    }

    public static Map<String, PhysicalItemDefinition> load(Reader reader) {
        var root = new JsonReader().parse(reader);
        if (!root.isArray()) throw new IllegalArgumentException("Expected item array");
        Map<String, PhysicalItemDefinition> result = new LinkedHashMap<>();
        for (var entry : root) {
            String id = entry.getString("id");
            Vector3 size = vector(entry.get("dimensions"));
            var shape = switch (entry.getString("shape")) {
                case "box" -> new PhysicsShape.Box(size.x, size.y, size.z);
                case "cylinder" -> new PhysicsShape.Cylinder(size.x * .5f, size.y);
                case "sphere" -> new PhysicsShape.Sphere(size.x * .5f);
                default -> throw new IllegalArgumentException("Unsupported shape for " + id);
            };
            if (shape instanceof PhysicsShape.Cylinder && Math.abs(size.x-size.z)>.0001f
                || shape instanceof PhysicsShape.Sphere && (Math.abs(size.x-size.z)>.0001f || Math.abs(size.x-size.y)>.0001f))
                throw new IllegalArgumentException("Incompatible dimensions for "+id);
            var grips = new ArrayList<Grip>();
            for (var grip : entry.get("grips")) grips.add(new Grip(grip.getString("id"),
                grip.getString("hand", "either"), vector(grip.get("position"))));
            var material = new PhysicsMaterial(id, entry.getFloat("friction"), entry.getFloat("restitution"), 0, 0);
            var item = new PhysicalItemDefinition(id, entry.getString("name"), entry.getString("category"),
                entry.getString("model"), shape, entry.getFloat("mass"), vector(entry.get("centerOfMass")), size,
                material, entry.getInt("requiredHands"), entry.getFloat("holdingForce"), grips);
            if (result.putIfAbsent(id, item) != null) throw new IllegalArgumentException("Duplicate item " + id);
        }
        return Map.copyOf(result);
    }

    private static Vector3 vector(JsonValue value) {
        if (value == null || !value.isArray() || value.size != 3) throw new IllegalArgumentException("Expected vector of 3 values");
        return new Vector3(value.getFloat(0), value.getFloat(1), value.getFloat(2));
    }

    private static boolean finite(Vector3 vector) {
        return Float.isFinite(vector.x) && Float.isFinite(vector.y) && Float.isFinite(vector.z);
    }
}
