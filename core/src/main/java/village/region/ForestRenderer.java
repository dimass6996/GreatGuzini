package village.region;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.g3d.Renderable;
import com.badlogic.gdx.graphics.g3d.attributes.FloatAttribute;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix3;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Pool;
import net.mgsx.gltf.scene3d.attributes.PBRColorAttribute;
import net.mgsx.gltf.scene3d.attributes.PBRTextureAttribute;
import net.mgsx.gltf.scene3d.lights.DirectionalShadowLight;
import village.assets.AssetCatalog;
import village.assets.ModelLibrary;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Four distance bands of the same imported tree, submitted as GL instances. */
final class ForestRenderer implements AutoCloseable {
    private static final int CHUNK_SIDE = 64;
    private static final int STRIDE = 8;
    private static final int FAR = 3;
    private static final int OVERHEAD = 4;
    private static final int IMPOSTOR_SIZE = 160;
    private static final float[] BAKE = {0, 0, 0, 1, 0, 1, 1, 1};
    private final ShaderProgram shader;
    private final Texture white;
    private final List<Prototype> prototypes = new ArrayList<>();
    private final List<Patch> patches;
    private final Vector3 center = new Vector3();
    private final Vector3 lighting = new Vector3(0.5f, 0.8f, 0.45f).nor();
    private final Matrix4 noShadow = new Matrix4();
    private final float near, detail, medium;
    private int visibleTrees;
    private long extraIndices;
    private final boolean environmentArt;

    private record Part(Mesh mesh, Texture texture, Color factor, float cutoff, float foliage, int indices) {}
    private record Entry(Prototype prototype, ForestPlan.Plant plant) {}
    private record Patch(BoundingBox bounds, List<Entry> entries) {}
    private record Cell(int x, int z) {}

    private static final class Prototype {
        final AssetCatalog.Asset asset;
        final TreeGeometry geometry;
        final List<List<Part>> meshes = new ArrayList<>();
        final FrameBuffer sideImage;
        final FrameBuffer crownImage;
        final float[][] data;
        final int[] write = new int[OVERHEAD + 1];

        Prototype(AssetCatalog.Asset asset, TreeGeometry geometry, int instances) {
            this.asset = asset;
            this.geometry = geometry;
            data = new float[OVERHEAD + 1][instances * STRIDE];
            sideImage = impostorBuffer();
            crownImage = impostorBuffer();
        }

        void store(int level, ForestPlan.Plant plant) {
            float[] stream = data[level];
            int i = write[level];
            stream[i++] = plant.x();
            stream[i++] = plant.y();
            stream[i++] = plant.z();
            stream[i++] = plant.scale();
            stream[i++] = (float) Math.sin(plant.yaw());
            stream[i++] = (float) Math.cos(plant.yaw());
            stream[i++] = plant.fullness();
            stream[i++] = plant.tint();
            write[level] = i;
        }
    }

    private static FrameBuffer impostorBuffer() {
        var image = new FrameBuffer(Pixmap.Format.RGBA8888, IMPOSTOR_SIZE, IMPOSTOR_SIZE, true);
        image.getColorBufferTexture().setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
        return image;
    }

    ForestRenderer(ForestPlan plan, AssetCatalog catalog, ModelLibrary library, float viewDistance, boolean environmentArt) {
        this.environmentArt = environmentArt;
        near = viewDistance * 1.30f;
        detail = viewDistance * 3.0f;
        medium = viewDistance * 5.3f;
        shader = new ShaderProgram(Gdx.files.classpath("shaders/region-tree.vert"),
            Gdx.files.classpath("shaders/region-tree.frag"));
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        Pixmap pixel = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        pixel.setColor(Color.WHITE);
        pixel.fill();
        white = new Texture(pixel);
        pixel.dispose();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (var plant : plan.trees) counts.merge(plant.model(), 1, Integer::sum);
        Map<String, Prototype> models = new LinkedHashMap<>();
        for (var item : counts.entrySet()) {
            var asset = catalog.asset(item.getKey());
            int capacity = Math.max(1, item.getValue());
            var prototype = new Prototype(asset, plan.geometry(asset.id()), capacity);
            for (int level = 0; level < FAR; level++) {
                String filename = asset.levels().get(Math.min(level, asset.levels().size() - 1));
                prototype.meshes.add(importParts(library, filename, prototype, level, capacity));
            }
            bake(prototype, false);
            bake(prototype, true);
            prototype.meshes.add(List.of(quad(prototype, capacity, false)));
            prototype.meshes.add(List.of(quad(prototype, capacity, true)));
            prototypes.add(prototype);
            models.put(asset.id(), prototype);
        }
        Map<Cell, List<Entry>> cells = new LinkedHashMap<>();
        for (var plant : plan.trees) {
            var entry = new Entry(models.get(plant.model()), plant);
            var cell = new Cell((int) (plant.x() / CHUNK_SIDE), (int) (plant.z() / CHUNK_SIDE));
            cells.computeIfAbsent(cell, key -> new ArrayList<>()).add(entry);
        }
        patches = new ArrayList<>(cells.size());
        for (var entries : cells.values()) {
            var bounds = chunkBounds(entries.stream().map(Entry::plant).toList());
            patches.add(new Patch(bounds, entries));
        }
    }

    void startFrame() { extraIndices = 0; }
    long extraIndices() { return extraIndices; }
    int visibleTrees() { return visibleTrees; }
    int chunks() { return patches.size(); }

    static BoundingBox chunkBounds(List<ForestPlan.Plant> plants) {
        var bounds = new BoundingBox().inf();
        for (var plant : plants) {
            float radius = plant.renderRadius();
            bounds.ext(plant.x() - radius, plant.y(), plant.z() - radius);
            bounds.ext(plant.x() + radius, plant.y() + plant.height(), plant.z() + radius);
        }
        return bounds;
    }

    static float distanceToChunk(BoundingBox bounds, Vector3 position) {
        float dx = outside(bounds.min.x, bounds.max.x, position.x);
        float dy = outside(bounds.min.y, bounds.max.y, position.y);
        float dz = outside(bounds.min.z, bounds.max.z, position.z);
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static float outside(float min, float max, float point) {
        return Math.max(0, Math.max(min - point, point - max));
    }

    private List<Part> importParts(ModelLibrary library, String filename, Prototype prototype, int level, int capacity) {
        var asset = prototype.asset;
        var scene = library.scene(filename);
        if (level == 0) {
            var bounds = scene.modelInstance.calculateBoundingBox(new BoundingBox());
            if (!bounds.isValid() || Math.abs(bounds.getHeight() - asset.height()) > 0.015f) {
                throw new IllegalStateException("Tree height mismatch " + asset.id() + " loaded " + bounds.getHeight());
            }
            System.out.printf(Locale.ROOT, "Tree import | %s | %.2f x %.2f x %.2f m%n", filename,
                bounds.getWidth(), bounds.getHeight(), bounds.getDepth());
        }
        var input = new Array<Renderable>();
        scene.getRenderables(input, new Pool<Renderable>() {
            @Override protected Renderable newObject() { return new Renderable(); }
        });
        List<Part> output = new ArrayList<>();
        for (Renderable part : input) {
            Mesh source = part.meshPart.mesh;
            int stride = source.getVertexSize() / Float.BYTES;
            float[] src = new float[source.getNumVertices() * stride];
            source.getVertices(src);
            int position = source.getVertexAttribute(Usage.Position).offset / Float.BYTES;
            int normal = source.getVertexAttribute(Usage.Normal).offset / Float.BYTES;
            var uvAttribute = source.getVertexAttribute(Usage.TextureCoordinates);
            int uv = uvAttribute == null ? -1 : uvAttribute.offset / Float.BYTES;
            float[] vertices = new float[source.getNumVertices() * STRIDE];
            Matrix3 normalMatrix = new Matrix3().set(part.worldTransform).inv().transpose();
            Vector3 point = new Vector3(), n = new Vector3();
            for (int i = 0; i < source.getNumVertices(); i++) {
                int s = i * stride, d = i * STRIDE;
                point.set(src[s + position], src[s + position + 1], src[s + position + 2]).mul(part.worldTransform);
                n.set(src[s + normal], src[s + normal + 1], src[s + normal + 2]).mul(normalMatrix).nor();
                vertices[d] = point.x - prototype.geometry.stemX();
                vertices[d+1] = point.y;
                vertices[d+2] = point.z - prototype.geometry.stemZ();
                vertices[d+3] = n.x; vertices[d+4] = n.y; vertices[d+5] = n.z;
                if (uv >= 0) {
                    vertices[d+6] = src[s + uv];
                    vertices[d+7] = src[s + uv + 1];
                }
            }
            short[] indices = new short[part.meshPart.size];
            source.getIndices(part.meshPart.offset, part.meshPart.size, indices, 0);
            var material = part.material;
            PBRTextureAttribute textured = material.get(PBRTextureAttribute.class, PBRTextureAttribute.BaseColorTexture);
            PBRColorAttribute factor = material.get(PBRColorAttribute.class, PBRColorAttribute.BaseColorFactor);
            FloatAttribute alpha = material.get(FloatAttribute.class, FloatAttribute.AlphaTest);
            output.add(part(vertices, indices, textured == null ? white : textured.textureDescription.texture,
                factor == null ? Color.WHITE : factor.color, alpha == null ? 0.02f : alpha.value,
                asset.id().startsWith("kaykit-tree-") ? 2f
                    : material.id.toLowerCase(Locale.ROOT).contains("lea") ? 1f : 0f, capacity));
        }
        return List.copyOf(output);
    }

    private Part quad(Prototype tree, int capacity, boolean overhead) {
        float half = tree.geometry.renderRadius(), h = tree.asset.height();
        float crown = h * 0.84f;
        float[] vertices = overhead
            ? new float[]{-half, crown, half, 0, 1, 0, 0, 0, half, crown, half, 0, 1, 0, 1, 0,
                half, crown, -half, 0, 1, 0, 1, 1, -half, crown, -half, 0, 1, 0, 0, 1}
            : new float[]{-half, 0, 0, 0, 0, 1, 0, 0, half, 0, 0, 0, 0, 1, 1, 0,
                half, h, 0, 0, 0, 1, 1, 1, -half, h, 0, 0, 0, 1, 0, 1};
        var texture = (overhead ? tree.crownImage : tree.sideImage).getColorBufferTexture();
        return part(vertices, new short[]{0, 1, 2, 0, 2, 3}, texture, Color.WHITE, 0.47f, 0, capacity);
    }

    private static Part part(float[] vertices, short[] indices, Texture texture, Color factor, float cutoff,
                             float foliage, int capacity) {
        var mesh = new Mesh(true, vertices.length / STRIDE, indices.length,
            VertexAttribute.Position(), VertexAttribute.Normal(), VertexAttribute.TexCoords(0));
        mesh.setVertices(vertices).setIndices(indices);
        mesh.enableInstancedRendering(false, capacity, new VertexAttribute(Usage.Generic, 4, "i_location"),
            new VertexAttribute(Usage.Generic, 4, "i_appearance"));
        return new Part(mesh, texture, new Color(factor), cutoff, foliage, indices.length);
    }

    private void bake(Prototype prototype, boolean overhead) {
        float h = prototype.asset.height();
        float span = 2 * prototype.geometry.renderRadius();
        var camera = new OrthographicCamera(span, overhead ? span : h);
        camera.near = 0.2f;
        camera.far = h * 6;
        if (overhead) {
            camera.position.set(0, 2 * h, 0);
            camera.direction.set(0, -1, 0);
            camera.up.set(0, 0, -1);
        } else {
            camera.position.set(h * 1.5f, h * 0.5f, h * 2.4f);
            camera.lookAt(0, h * 0.5f, 0);
        }
        camera.update();
        var image = overhead ? prototype.crownImage : prototype.sideImage;
        image.begin();
        Gdx.gl.glClearColor(0, 0, 0, 0);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT | GL20.GL_DEPTH_BUFFER_BIT);
        setup(camera, null, false, true);
        draw(prototype.meshes.getFirst(), BAKE, STRIDE);
        image.end();
    }

    void render(Camera camera, DirectionalShadowLight sun, boolean receiveShadows) {
        fill(camera, false);
        setup(camera, receiveShadows ? sun : null, false, false);
        lighting.set(sun.direction).scl(-1);
        shader.setUniformf("u_sun", lighting);
        display();
    }

    void shadows(DirectionalShadowLight sun) {
        // The static world has already filled this FBO. Append nearby instanced casters into the same depth map.
        Camera camera = sun.getCamera();
        fill(camera, true);
        sun.getFrameBuffer().begin();
        setup(camera, null, true, false);
        display();
        sun.getFrameBuffer().end();
    }

    private void fill(Camera camera, boolean shadow) {
        for (var prototype : prototypes) java.util.Arrays.fill(prototype.write, 0);
        visibleTrees = 0;
        for (var patch : patches) {
            if (!camera.frustum.boundsInFrustum(patch.bounds())) continue;
            float distance = distanceToChunk(patch.bounds(), camera.position);
            int level = distance < near ? 0 : distance < detail ? 1 : distance < medium ? 2 : FAR;
            if (level == FAR) {
                patch.bounds().getCenter(center);
                if (camera.position.y - center.y > center.dst(camera.position) * 0.53f) level = OVERHEAD;
            }
            for (var entry : patch.entries()) {
                entry.prototype().store(shadow ? 2 : level, entry.plant());
                visibleTrees++;
            }
        }
    }

    private void setup(Camera camera, DirectionalShadowLight sun, boolean depth, boolean baking) {
        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glDepthFunc(GL20.GL_LEQUAL);
        Gdx.gl.glDepthMask(true);
        Gdx.gl.glDisable(GL20.GL_BLEND);
        Gdx.gl.glDisable(GL20.GL_CULL_FACE);
        shader.bind();
        shader.setUniformi("u_texture", 0);
        shader.setUniformi("u_art", environmentArt ? 1 : 0);
        shader.setUniformi("u_shadowDepth", 1);
        shader.setUniformi("u_depthOnly", depth ? 1 : 0);
        shader.setUniformi("u_fog", !baking && !(camera instanceof OrthographicCamera) ? 1 : 0);
        shader.setUniformi("u_impostor", 0);
        shader.setUniformi("u_useShadow", sun == null ? 0 : 1);
        shader.setUniformMatrix("u_camera", camera.combined);
        shader.setUniformMatrix("u_shadow", sun == null ? noShadow : sun.getProjViewTrans());
        shader.setUniformf("u_eye", camera.position);
        shader.setUniformf("u_sun", lighting);
        shader.setUniformf("u_texel", sun == null ? 0 : 1f / sun.getFrameBuffer().getWidth());
        if (sun != null) sun.getDepthMap().texture.bind(1);
        else white.bind(1);
    }

    private void display() {
        for (int level = 0; level <= OVERHEAD; level++) {
            shader.setUniformi("u_impostor", Math.max(0, level - FAR + 1));
            for (var prototype : prototypes) {
                int count = prototype.write[level];
                if (count != 0) draw(prototype.meshes.get(level), prototype.data[level], count);
            }
        }
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0);
    }

    private void draw(List<Part> parts, float[] poses, int count) {
        for (var part : parts) {
            part.texture().bind(0);
            shader.setUniformf("u_factor", part.factor());
            shader.setUniformf("u_cutout", part.cutoff());
            shader.setUniformf("u_foliage", part.foliage());
            part.mesh().setInstanceData(poses, 0, count);
            part.mesh().render(shader, GL20.GL_TRIANGLES, 0, part.indices());
            extraIndices += (long) part.indices() * (count / STRIDE - 1);
        }
    }

    @Override public void close() {
        for (var model : prototypes) {
            for (var level : model.meshes) for (var part : level) part.mesh().dispose();
            model.sideImage.dispose();
            model.crownImage.dispose();
        }
        white.dispose();
        shader.dispose();
    }
}
