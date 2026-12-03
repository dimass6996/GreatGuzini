package village.building;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.model.Node;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.FloatArray;
import net.mgsx.gltf.loaders.glb.GLBLoader;
import net.mgsx.gltf.scene3d.scene.SceneAsset;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** One CPU mesh per catalogue GLB. Static instances are emitted together at assembly time. */
final class BuildingMeshes {
    static final int FLOATS = 8;
    record Surface(String slot, float[] triangles) {}
    private final Map<String, List<Surface>> source = new HashMap<>();

    List<Surface> geometry(BuildingPartDefinition definition) {
        return source.computeIfAbsent(definition.model(), ignored -> read(definition));
    }

    private static List<Surface> read(BuildingPartDefinition definition) {
        SceneAsset asset = new GLBLoader().load(Gdx.files.classpath(BuildingKit.ROOT + definition.model()));
        try {
            var instance = new ModelInstance(asset.scene.model);
            List<Surface> result = new ArrayList<>();
            for (Node node : instance.nodes) collect(node, definition, result);
            int triangles = result.stream().mapToInt(s -> s.triangles.length / 18).sum();
            if (triangles != definition.triangles()) {
                throw new IllegalStateException("GLB triangle count differs for " + definition.id() + ": " + triangles);
            }
            var bounds = new com.badlogic.gdx.math.collision.BoundingBox().inf();
            for (Surface surface : result) {
                for (int i = 0; i < surface.triangles.length; i += 6) {
                    bounds.ext(surface.triangles[i], surface.triangles[i+1], surface.triangles[i+2]);
                }
            }
            var expected = definition.bounds();
            if (!bounds.min.epsilonEquals(expected.minX(), expected.minY(), expected.minZ(), .004f)
                || !bounds.max.epsilonEquals(expected.maxX(), expected.maxY(), expected.maxZ(), .004f)) {
                throw new IllegalStateException("GLB bounds differ from catalogue " + definition.id() + ": " + bounds);
            }
            return List.copyOf(result);
        } finally {
            asset.dispose();
        }
    }

    private static void collect(Node node, BuildingPartDefinition definition, List<Surface> out) {
        for (var part : node.parts) {
            var section = part.meshPart;
            var mesh = section.mesh;
            float[] vertices = new float[mesh.getNumVertices() * mesh.getVertexSize() / Float.BYTES];
            mesh.getVertices(vertices);
            short[] indices = new short[section.size];
            boolean indexed = mesh.getNumIndices() != 0;
            if (indexed) mesh.getIndices(section.offset, section.size, indices, 0);
            int stride = mesh.getVertexSize() / Float.BYTES;
            int pos = mesh.getVertexAttribute(VertexAttributes.Usage.Position).offset / Float.BYTES;
            int nor = mesh.getVertexAttribute(VertexAttributes.Usage.Normal).offset / Float.BYTES;
            float[] triangles = new float[6 * section.size];
            var point = new Vector3();
            var normal = new Vector3();
            for (int i = 0; i < section.size; i++) {
                int from = stride * (indexed ? Short.toUnsignedInt(indices[i]) : section.offset + i);
                point.set(vertices[from + pos], vertices[from + pos + 1], vertices[from + pos + 2]).mul(node.globalTransform);
                normal.set(vertices[from + nor], vertices[from + nor + 1], vertices[from + nor + 2]).rot(node.globalTransform).nor();
                int to = i * 6;
                triangles[to] = point.x;
                triangles[to + 1] = point.y;
                triangles[to + 2] = point.z;
                triangles[to + 3] = normal.x;
                triangles[to + 4] = normal.y;
                triangles[to + 5] = normal.z;
            }
            String material = part.material.id;
            String name = definition.slots().stream().filter(slot -> material.equals(slot) || material.startsWith(slot + "."))
                .findFirst().orElseThrow(() -> new IllegalStateException("Unknown GLB material " + material + " in " + definition.id()));
            out.add(new Surface(name, triangles));
        }
        for (Node child : node.getChildren()) collect(child, definition, out);
    }

    static void append(FloatArray target, Surface surface, Matrix4 transform, int style, int reverse) {
        float[] data = surface.triangles;
        var point = new Vector3();
        var normal = new Vector3();
        float faceZone = switch (surface.slot) {
            case "wallExterior" -> 1;
            case "wallInterior", "floor", "ceiling" -> 2;
            default -> 0;
        };
        int chosen = style;
        for (int i = 0; i < data.length; i += 6) {
            if (reverse != style && i % 18 == 0) {
                float side = (data[i+2]+data[i+8]+data[i+14]) / 3;
                chosen = side > .05f ? reverse : style;
            }
            point.set(data[i], data[i + 1], data[i + 2]).mul(transform);
            normal.set(data[i + 3], data[i + 4], data[i + 5]).rot(transform);
            vertex(target, point, normal, chosen, faceZone);
        }
    }

    static void vertex(FloatArray output, Vector3 point, Vector3 normal, int material, float faceZone) {
        output.add(point.x, point.y, point.z);
        output.add(normal.x, normal.y, normal.z);
        output.add(material, faceZone);
    }

    static Mesh upload(FloatArray values) {
        if (values.isEmpty()) return null;
        Mesh mesh = new Mesh(true, values.size / FLOATS, 0, VertexAttribute.Position(), VertexAttribute.Normal(),
            new VertexAttribute(VertexAttributes.Usage.Generic, 2, "a_style"));
        mesh.setVertices(values.items, 0, values.size);
        return mesh;
    }
}
