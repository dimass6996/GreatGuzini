package village.physics.lab;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.graphics.g3d.utils.MeshPartBuilder;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.graphics.g3d.utils.shapebuilders.*;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import village.physics.PhysicsBody;
import village.physics.PhysicsShape;

import java.util.HashMap;
import java.util.Map;

import static village.physics.PhysicsShape.*;

final class LabModels implements AutoCloseable {
    private static final Map<String, String> COLORS = Map.of("asphalt", "4f5c69", "soil", "9c6d4f", "grass", "638d5d",
        "sand", "e5b46e", "gravel", "788794", "stone", "7c858e", "wood", "cd8c46", "metal", "5494a9", "rubber", "d75b65", "ice", "9ed9e7");
    private record Style(PhysicsShape shape, String material) {}
    private final Map<Style, Model> models = new HashMap<>();

    ModelInstance instance(PhysicsBody.Spec spec) {
        var style = new Style(spec.shape(), spec.material().id());
        return new ModelInstance(models.computeIfAbsent(style, this::model));
    }

    static Color color(String material) {
        return Color.valueOf(COLORS.getOrDefault(material, "e3dcbf"));
    }

    private Model model(Style style) {
        var builder = new ModelBuilder();
        builder.begin();
        var material = new Material(ColorAttribute.createDiffuse(color(style.material())));
        var mesh = builder.part("geometry", GL20.GL_TRIANGLES, Usage.Position | Usage.Normal, material);
        build(mesh, style.shape(), new Matrix4());
        return builder.end();
    }

    private void build(MeshPartBuilder mesh, PhysicsShape shape, Matrix4 transform) {
        mesh.setVertexTransform(transform);
        switch (shape) {
            case Box b -> BoxShapeBuilder.build(mesh, b.width(), b.height(), b.depth());
            case Sphere s -> SphereShapeBuilder.build(mesh, s.radius() * 2, s.radius() * 2, s.radius() * 2, 16, 12);
            case Capsule c -> CapsuleShapeBuilder.build(mesh, c.radius(), c.shaftHeight() + 2 * c.radius(), 16);
            case Cylinder c -> CylinderShapeBuilder.build(mesh, c.radius() * 2, c.height(), c.radius() * 2, 16);
            case Hull h -> {
                // The lab exposes a single faceted rock. Other hulls can use independent art models.
                int[] faces = {0, 4, 2, 4, 1, 2, 1, 5, 2, 5, 0, 2, 4, 0, 3, 1, 4, 3, 5, 1, 3, 0, 5, 3};
                for (int i = 0; i < faces.length; i += 3)
                    triangle(mesh, vector(h.vertices().get(faces[i])), vector(h.vertices().get(faces[i + 2])),
                        vector(h.vertices().get(faces[i + 1])));
            }
            case Compound c -> {
                for (var child : c.children()) build(mesh, child.shape(), new Matrix4(transform).mul(child.pose().matrix(new Matrix4())));
            }
            case TriangleMesh t -> {
                var list = t.triangles();
                for (int i = 0; i < list.size(); i += 3)
                    triangle(mesh, vector(list.get(i)), vector(list.get(i + 1)), vector(list.get(i + 2)));
            }
            case Heightfield h -> {
                float middle = (java.util.Collections.min(h.heights()) + java.util.Collections.max(h.heights())) / 2;
                for (int z = 0; z < h.depth() - 1; z++) for (int x = 0; x < h.width() - 1; x++) {
                    var a = vertex(h, x, z, middle);
                    var b = vertex(h, x + 1, z, middle);
                    var c = vertex(h, x, z + 1, middle);
                    var d = vertex(h, x + 1, z + 1, middle);
                    triangle(mesh, a, c, b);
                    triangle(mesh, b, c, d);
                }
            }
        }
    }

    private static Vector3 vertex(Heightfield h, int x, int z, float middle) {
        return new Vector3((x - (h.width() - 1) / 2f) * h.spacing(), h.heights().get(x + z * h.width()) - middle,
            (z - (h.depth() - 1) / 2f) * h.spacing());
    }

    private static Vector3 vector(Point p) { return new Vector3(p.x(), p.y(), p.z()); }

    private static void triangle(MeshPartBuilder mesh, Vector3 a, Vector3 b, Vector3 c) {
        var normal = new Vector3(b).sub(a).crs(new Vector3(c).sub(a)).nor();
        mesh.triangle(new MeshPartBuilder.VertexInfo().setPos(a).setNor(normal),
            new MeshPartBuilder.VertexInfo().setPos(b).setNor(normal), new MeshPartBuilder.VertexInfo().setPos(c).setNor(normal));
    }

    @Override public void close() {
        models.values().forEach(Model::dispose);
        models.clear();
    }
}
