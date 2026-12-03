package village.region;

import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.Renderable;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Pool;
import village.assets.AssetCatalog;
import village.assets.ModelLibrary;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class CliffAssets {
    record Model(String id, float height, float radius, List<CliffMeshGenerator.Triangle> triangles,
                 List<Vector3> footing, List<Vector3> leftBack, List<Vector3> rightBack) {}
    record Placed(Model model, Matrix4 transform, float station,
                  List<CliffMeshGenerator.Triangle> triangles, int contacts) {}

    private final AssetCatalog catalog;
    private final ModelLibrary library;
    private final Map<String, Model> cache = new HashMap<>();

    CliffAssets(AssetCatalog catalog, ModelLibrary library) {
        this.catalog = catalog;
        this.library = library;
    }

    Model get(String id) { return cache.computeIfAbsent(id, this::measure); }

    ModelInstance instance(Placed placed) {
        var scene = library.scene(catalog.asset(placed.model().id()).model());
        scene.modelInstance.transform.set(placed.transform());
        return scene.modelInstance;
    }

    private Model measure(String id) {
        var asset = catalog.asset(id);
        var scene = library.scene(asset.model());
        var parts = new Array<Renderable>();
        scene.getRenderables(parts, new Pool<Renderable>() {
            @Override protected Renderable newObject() { return new Renderable(); }
        });
        var faces = new ArrayList<CliffMeshGenerator.Triangle>();
        float radius = 0;
        var bound = new com.badlogic.gdx.math.collision.BoundingBox().inf();
        for (var part : parts) {
            var mesh = part.meshPart.mesh;
            int stride = mesh.getVertexSize() / Float.BYTES;
            int start = mesh.getVertexAttribute(VertexAttributes.Usage.Position).offset / Float.BYTES;
            var raw = new float[mesh.getNumVertices() * stride];
            var indices = new short[part.meshPart.size];
            mesh.getVertices(raw);
            mesh.getIndices(part.meshPart.offset, part.meshPart.size, indices, 0);
            for (int i = 0; i < indices.length; i += 3) {
                var a = point(raw, stride, start, indices[i], part.worldTransform);
                var b = point(raw, stride, start, indices[i + 1], part.worldTransform);
                var c = point(raw, stride, start, indices[i + 2], part.worldTransform);
                radius = Math.max(radius, Math.max(radius(a), Math.max(radius(b), radius(c))));
                bound.ext(a).ext(b).ext(c);
                faces.add(new CliffMeshGenerator.Triangle(a, b, c, 0, false));
            }
        }
        if (faces.isEmpty()) throw new IllegalStateException("No rock triangles for " + id);
        var lower = supportSamples(faces, bound, 0);
        var left = supportSamples(faces, bound, 1);
        var right = supportSamples(faces, bound, -1);
        return new Model(id, bound.getHeight(), radius, List.copyOf(faces), lower, left, right);
    }

    // Sample the lower envelope of actual triangles, in XZ for the foot and XY for the rear.
    private static List<Vector3> supportSamples(List<CliffMeshGenerator.Triangle> mesh,
                                                 com.badlogic.gdx.math.collision.BoundingBox bound, int rear) {
        List<CliffMeshGenerator.Triangle> projected = rear == 0 ? mesh : mesh.stream()
            .map(t -> new CliffMeshGenerator.Triangle(project(t.a(), rear), project(t.b(), rear),
                project(t.c(), rear), 0, false)).toList();
        var out = new ArrayList<Vector3>();
        int cols = 7, rows = rear == 0 ? 7 : 6;
        for (int j = 0; j < rows; j++) for (int i = 0; i < cols; i++) {
            float x = bound.min.x + bound.getWidth() * (i + .5f) / cols;
            float z = rear == 0 ? bound.min.z + bound.getDepth() * (j + .5f) / rows
                : bound.min.y + bound.getHeight() * (.13f + .70f * (j + .5f) / rows);
            float lower = Float.POSITIVE_INFINITY;
            for (var t : projected) {
                float y = CliffCollision.height(t, x, z);
                if (Float.isFinite(y)) lower = Math.min(lower, y);
            }
            if (Float.isFinite(lower)) out.add(rear == 0 ? new Vector3(x, lower, z) : new Vector3(x, z, lower * rear));
        }
        return List.copyOf(out);
    }

    private static Vector3 project(Vector3 p, int rear) { return new Vector3(p.x, p.z * rear, p.y); }

    private static Vector3 point(float[] data, int stride, int start, short index, Matrix4 transform) {
        int i = start + Short.toUnsignedInt(index) * stride;
        return new Vector3(data[i], data[i + 1], data[i + 2]).mul(transform);
    }

    private static float radius(Vector3 v) { return (float) Math.hypot(v.x, v.z); }

    static List<CliffMeshGenerator.Triangle> world(Model model, Matrix4 transform) {
        return model.triangles().stream().map(t -> new CliffMeshGenerator.Triangle(new Vector3(t.a()).mul(transform),
            new Vector3(t.b()).mul(transform), new Vector3(t.c()).mul(transform), 0, false)).toList();
    }

    static float width(Model model, float scale, float skew) {
        float c = com.badlogic.gdx.math.MathUtils.cosDeg(skew);
        float s = com.badlogic.gdx.math.MathUtils.sinDeg(skew);
        float min = Float.POSITIVE_INFINITY, max = Float.NEGATIVE_INFINITY;
        for (var t : model.triangles()) for (Vector3 v : new Vector3[]{t.a(), t.b(), t.c()}) {
            float x = v.x * c + v.z * s;
            min = Math.min(min, x);
            max = Math.max(max, x);
        }
        return (max - min) * scale;
    }
}
