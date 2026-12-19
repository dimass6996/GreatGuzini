package village.physics;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.physics.bullet.collision.*;
import com.badlogic.gdx.utils.BufferUtils;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

final class PhysicsShapeFactory {
    private final Map<PhysicsShape, Entry> shapes = new HashMap<>();

    private static final class Entry {
        btCollisionShape shape;
        btTriangleMesh mesh;
        ByteBuffer heightData;
        int references = 1;
    }

    btCollisionShape acquire(PhysicsShape spec) {
        Entry existing = shapes.get(spec);
        if (existing != null) {
            existing.references++;
            return existing.shape;
        }
        var entry = new Entry();
        var children = new ArrayList<PhysicsShape>();
        try {
            entry.shape = switch (spec) {
                case PhysicsShape.Box b -> new btBoxShape(new Vector3(b.width() / 2, b.height() / 2, b.depth() / 2));
                case PhysicsShape.Sphere s -> new btSphereShape(s.radius());
                case PhysicsShape.Capsule c -> new btCapsuleShape(c.radius(), c.shaftHeight());
                case PhysicsShape.Cylinder c -> new btCylinderShape(new Vector3(c.radius(), c.height() / 2, c.radius()));
                case PhysicsShape.Hull hull -> {
                    var nativeHull = new btConvexHullShape();
                    entry.shape = nativeHull;
                    var point = new Vector3();
                    for (var p : hull.vertices()) nativeHull.addPoint(vector(p, point), false);
                    nativeHull.setMargin(hull.margin());
                    nativeHull.recalcLocalAabb();
                    yield nativeHull;
                }
                case PhysicsShape.Compound compound -> {
                    var nativeCompound = new btCompoundShape();
                    entry.shape = nativeCompound;
                    var transform = new Matrix4();
                    for (var child : compound.children()) {
                        var shape = acquire(child.shape());
                        children.add(child.shape());
                        nativeCompound.addChildShape(child.pose().matrix(transform), shape);
                    }
                    yield nativeCompound;
                }
                case PhysicsShape.TriangleMesh triangles -> {
                    entry.mesh = new btTriangleMesh();
                    var a = new Vector3();
                    var b = new Vector3();
                    var c = new Vector3();
                    var points = triangles.triangles();
                    for (int i = 0; i < points.size(); i += 3)
                        entry.mesh.addTriangle(vector(points.get(i), a), vector(points.get(i + 1), b),
                            vector(points.get(i + 2), c), false);
                    yield new btBvhTriangleMeshShape(entry.mesh, true);
                }
                case PhysicsShape.Heightfield height -> {
                    entry.heightData = BufferUtils.newUnsafeByteBuffer(height.heights().size() * Float.BYTES);
                    var heights = entry.heightData.asFloatBuffer();
                    float min = Float.POSITIVE_INFINITY;
                    float max = Float.NEGATIVE_INFINITY;
                    for (float sample : height.heights()) {
                        heights.put(sample);
                        min = Math.min(min, sample);
                        max = Math.max(max, sample);
                    }
                    heights.flip();
                    var terrain = new btHeightfieldTerrainShape(height.width(), height.depth(), heights,
                        1, min, max, 1, false);
                    entry.shape = terrain;
                    terrain.setLocalScaling(new Vector3(height.spacing(), 1, height.spacing()));
                    yield terrain;
                }
            };
            shapes.put(spec, entry);
            return entry.shape;
        } catch (RuntimeException | Error failure) {
            releaseNative(entry);
            children.forEach(this::release);
            throw failure;
        }
    }

    void release(PhysicsShape spec) {
        Entry entry = shapes.get(spec);
        if (--entry.references != 0) return;
        shapes.remove(spec);
        releaseNative(entry);
        if (spec instanceof PhysicsShape.Compound compound)
            for (var child : compound.children()) release(child.shape());
    }

    int count() { return shapes.size(); }

    private static void releaseNative(Entry entry) {
        if (entry.shape != null) entry.shape.dispose();
        if (entry.mesh != null) entry.mesh.dispose();
        if (entry.heightData != null) BufferUtils.disposeUnsafeByteBuffer(entry.heightData);
    }

    static Vector3 vector(PhysicsShape.Point point, Vector3 out) {
        return out.set(point.x(), point.y(), point.z());
    }
}
