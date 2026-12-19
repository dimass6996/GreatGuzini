package village.physics;

import java.util.List;

public sealed interface PhysicsShape permits PhysicsShape.Box, PhysicsShape.Sphere, PhysicsShape.Capsule,
    PhysicsShape.Cylinder, PhysicsShape.Hull, PhysicsShape.Compound, PhysicsShape.TriangleMesh, PhysicsShape.Heightfield {

    default boolean staticOnly() { return false; }

    // Dimensions are full extents. Bullet capsules and cylinders have their axis along Y.
    record Box(float width, float height, float depth) implements PhysicsShape {
        public Box { positive(width); positive(height); positive(depth); }
    }

    record Sphere(float radius) implements PhysicsShape {
        public Sphere { positive(radius); }
    }

    record Capsule(float radius, float shaftHeight) implements PhysicsShape {
        public Capsule { positive(radius); positive(shaftHeight); }
    }

    record Cylinder(float radius, float height) implements PhysicsShape {
        public Cylinder { positive(radius); positive(height); }
    }

    record Point(float x, float y, float z) {
        public Point {
            if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z))
                throw new IllegalArgumentException("Non-finite shape vertex");
        }
    }

    record Hull(List<Point> vertices,float margin) implements PhysicsShape {
        public Hull {
            vertices = List.copyOf(vertices);
            if (vertices.size() < 4 || !(margin>0 && Float.isFinite(margin)))
                throw new IllegalArgumentException("Invalid convex hull");
        }
        public Hull(List<Point> vertices) { this(vertices,.04f); }
    }

    record Child(PhysicsShape shape, PhysicsPose pose) {
        public Child {
            java.util.Objects.requireNonNull(shape);
            java.util.Objects.requireNonNull(pose);
        }
    }

    record Compound(List<Child> children) implements PhysicsShape {
        public Compound {
            children = List.copyOf(children);
            if (children.isEmpty()) throw new IllegalArgumentException("Empty compound");
        }

        @Override public boolean staticOnly() { return children.stream().anyMatch(c -> c.shape().staticOnly()); }
    }

    /** Consecutive triples are triangles. Input coordinates are local metres. */
    record TriangleMesh(List<Point> triangles) implements PhysicsShape {
        public TriangleMesh {
            triangles = List.copyOf(triangles);
            if (triangles.isEmpty() || triangles.size() % 3 != 0) throw new IllegalArgumentException("Invalid triangles");
        }

        @Override public boolean staticOnly() { return true; }
    }

    /** X-fast rows running along +Z; X, Y and Z bounds are centred on the body pose. */
    record Heightfield(int width, int depth, float spacing, List<Float> heights) implements PhysicsShape {
        public Heightfield {
            positive(spacing);
            heights = List.copyOf(heights);
            if (width < 2 || depth < 2 || (long) width * depth != heights.size()
                || heights.stream().anyMatch(v -> !Float.isFinite(v)))
                throw new IllegalArgumentException("Invalid heightfield dimensions or samples");
        }

        @Override public boolean staticOnly() { return true; }
    }

    private static void positive(float value) {
        if (!Float.isFinite(value) || value <= 0) throw new IllegalArgumentException("Invalid shape dimension " + value);
    }
}
