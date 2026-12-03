package village.region;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.ShortArray;
import net.mgsx.gltf.scene3d.lights.DirectionalShadowLight;
import village.assets.AssetCatalog;

import java.util.List;
import java.util.Random;

/** Shares folded blade meshes through GPU instancing and selects one distance band per patch. */
final class GrassRenderer implements AutoCloseable {
    private static final int BANDS = 3;
    private final List<GrassGenerator.Patch> patches;
    private final Mesh[][] forms = new Mesh[GrassGenerator.VARIANTS][BANDS];
    private final FloatArray[][] visible = new FloatArray[GrassGenerator.VARIANTS][BANDS];
    private final ShaderProgram shader = LandscapeRender.loadShader("environment-grass", "environment-grass");
    private final Color base;
    private final float near, mid, far;
    private final Vector3 towardSun = new Vector3();
    private final Vector3 lastEye = new Vector3(Float.NaN, 0, 0);
    private final Vector3 lastDirection = new Vector3();
    private float lastWidth, lastHeight;
    private int shown;
    private long extraIndices;

    GrassRenderer(List<GrassGenerator.Patch> patches, EnvironmentArtDesign art, AssetCatalog catalog, float detail) {
        this.patches = patches;
        base = art.color("meadow");
        near = MathUtils.lerp(17, 26, RegionGround.smooth(42, 110, detail));
        mid = MathUtils.lerp(33, 54, RegionGround.smooth(42, 110, detail));
        far = MathUtils.lerp(60, 84, RegionGround.smooth(42, 110, detail));
        var sources = List.of(catalog.asset("grass"), catalog.asset("meadow-grass-fine"), catalog.asset("kaykit-woodland-grass"));
        for (int type = 0; type < forms.length; type++) {
            int capacity = 0;
            for (var patch : patches) capacity += patch.groups()[type].length / GrassGenerator.STRIDE;
            for (int band = 0; band < BANDS; band++) {
                forms[type][band] = type == GrassGenerator.REED ? reeds(band, Math.max(1, capacity))
                    : mesh(type, band, Math.max(1, capacity), sources.get(type));
                visible[type][band] = new FloatArray();
            }
        }
    }

    private static Mesh mesh(int type, int band, int capacity, AssetCatalog.Asset source) {
        var verts = new FloatArray();
        var indices = new ShortArray();
        int blades = band == 0 ? new int[]{5, 6, 4}[type] : band == 1 ? 3 : 2;
        float proportions = Math.clamp(source.depth() / source.width(), .62f, 1.3f);
        var random = new Random(711 + type * 3);
        for (int i = 0; i < blades; i++) {
            float angle = i * 2.399963f + random.nextFloat() * .57f;
            float dx = MathUtils.cos(angle), dz = MathUtils.sin(angle);
            float root = .09f + random.nextFloat() * .15f;
            float fold = type == 1 ? .13f : .24f;
            float height = .57f + .43f * random.nextFloat();
            float width = (type == 1 ? .044f : .076f) * (1 + .34f * random.nextFloat());
            float ox = dx * root, oz = dz * root * proportions;
            float tipX = ox + dx * (fold + .12f), tipZ = oz + dz * (fold + .12f) * proportions;
            short a = (short) (verts.size / 4);
            verts.add(ox - dz * width, 0, oz + dx * width, 0);
            verts.add(ox + dz * width, 0, oz - dx * width, 0);
            if (band != 0) {
                verts.add(tipX, height, tipZ, 0);
                indices.add(a, (short) (a + 1), (short) (a + 2));
                continue;
            }
            float cx = ox + dx * fold * .39f, cz = oz + dz * fold * .39f;
            verts.add(cx - dz * width * .64f, height * .58f, cz + dx * width * .64f, 0);
            verts.add(cx + dz * width * .64f, height * .58f, cz - dx * width * .64f, 0);
            verts.add(cx + dx * .047f, height * .63f, cz + dz * .047f, 0);
            verts.add(tipX, height, tipZ, 0);
            indices.add(a, (short) (a + 1), (short) (a + 4));
            indices.add(a, (short) (a + 4), (short) (a + 2));
            indices.add((short) (a + 1), (short) (a + 3), (short) (a + 4));
            indices.add((short) (a + 2), (short) (a + 4), (short) (a + 5));
            indices.add((short) (a + 4), (short) (a + 3), (short) (a + 5));
        }
        return instanced(verts, indices, capacity);
    }

    private static Mesh reeds(int band, int capacity) {
        var verts = new FloatArray();
        var indices = new ShortArray();
        int stems = band == 0 ? 3 : band == 1 ? 2 : 1;
        for (int i = 0; i < stems; i++) {
            float x = MathUtils.cos(i * 2.4f) * .23f, z = MathUtils.sin(i * 2.4f) * .23f;
            float top = 1 - i * .12f;
            short a = (short) (verts.size / 4);
            verts.add(x - .026f, 0, z, 0);
            verts.add(x + .026f, 0, z, 0);
            verts.add(x + .036f, top * .91f, z + .10f, 0);
            verts.add(x, top * .91f, z + .10f, 0);
            verts.add(x + .39f, top * .52f, z + .25f, 0);
            verts.add(x - .27f, top * .43f, z - .27f, 0);
            indices.add(a, (short) (a + 1), (short) (a + 2));
            indices.add(a, (short) (a + 2), (short) (a + 3));
            indices.add(a, (short) (a + 1), (short) (a + 4));
            indices.add(a, (short) (a + 1), (short) (a + 5));
            int sides = band == 0 ? 5 : 3;
            short head = (short) (verts.size / 4);
            for (int side = 0; side < sides; side++) {
                float angle = 360f / sides * side;
                float px = x + .02f + MathUtils.cosDeg(angle) * .054f;
                float pz = z + .1f + MathUtils.sinDeg(angle) * .054f;
                verts.add(px, top * .77f, pz, 1);
                verts.add(px, top * .96f, pz, 1);
                short here = (short) (head + side * 2);
                short next = (short) (head + (side + 1) % sides * 2);
                indices.add(here, next, (short) (here + 1));
                indices.add(next, (short) (next + 1), (short) (here + 1));
            }
        }
        return instanced(verts, indices, capacity);
    }

    private static Mesh instanced(FloatArray verts, ShortArray indices, int capacity) {
        var mesh = new Mesh(true, verts.size / 4, indices.size, VertexAttribute.Position(),
            new VertexAttribute(Usage.Generic, 1, "a_seed"));
        mesh.setVertices(verts.toArray());
        mesh.setIndices(indices.toArray());
        mesh.enableInstancedRendering(false, capacity, new VertexAttribute(Usage.Generic, 4, "i_patch"),
            new VertexAttribute(Usage.Generic, 4, "i_blade"));
        return mesh;
    }

    private void collect(Camera camera) {
        shown = 0;
        for (var variant : visible) for (var buffer : variant) buffer.clear();
        for (var patch : patches) {
            if (!camera.frustum.boundsInFrustum(patch.bounds())) continue;
            float distance = ForestRenderer.distanceToChunk(patch.bounds(), camera.position);
            if (distance > far) continue;
            int band = distance <= near ? 0 : distance <= mid ? 1 : 2;
            int skip = band == 0 ? 1 : band == 1 ? 2 : 5;
            for (int i = 0; i < patch.groups().length; i++) {
                float[] group = patch.groups()[i];
                FloatArray buffer = visible[i][band];
                for (int index = 0; index < group.length; index += GrassGenerator.STRIDE * skip) {
                    buffer.addAll(group, index, GrassGenerator.STRIDE);
                    shown++;
                }
            }
        }
        for (int i = 0; i < forms.length; i++) for (int band = 0; band < BANDS; band++) {
            var buffer = visible[i][band];
            if (buffer.size > 0) forms[i][band].setInstanceData(buffer.items, 0, buffer.size);
        }
    }

    void render(Camera camera, DirectionalShadowLight sun, float seconds) {
        if (!camera.position.epsilonEquals(lastEye, .02f) || !camera.direction.epsilonEquals(lastDirection, .0003f)
            || camera.viewportWidth != lastWidth || camera.viewportHeight != lastHeight) {
            collect(camera);
            lastEye.set(camera.position);
            lastDirection.set(camera.direction);
            lastWidth = camera.viewportWidth;
            lastHeight = camera.viewportHeight;
        }
        extraIndices = 0;
        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glDepthFunc(GL20.GL_LEQUAL);
        Gdx.gl.glDepthMask(true);
        Gdx.gl.glDisable(GL20.GL_CULL_FACE);
        Gdx.gl.glDisable(GL20.GL_BLEND);
        shader.bind();
        sun.getDepthMap().texture.bind(1);
        shader.setUniformi("u_shadow", 1);
        shader.setUniformMatrix("u_camera", camera.combined);
        shader.setUniformMatrix("u_sunMatrix", sun.getProjViewTrans());
        shader.setUniformf("u_eye", camera.position);
        shader.setUniformf("u_sun", towardSun.set(sun.direction).scl(-1));
        shader.setUniformf("u_time", seconds);
        shader.setUniformf("u_far", far);
        for (int i = 0; i < forms.length; i++) {
            shader.setUniformf("u_grass", base.r * (i == 1 ? 1.13f : i == 2 ? .75f : .9f),
                base.g * (i == 1 ? 1.06f : i == 2 ? .89f : 1), base.b * (i == 1 ? .93f : 1.11f));
            for (int band = 0; band < BANDS; band++) {
                var form = forms[i][band];
                var buffer = visible[i][band];
                if (buffer.size == 0) continue;
                shader.setUniformf("u_lod", band);
                form.render(shader, GL20.GL_TRIANGLES, 0, form.getNumIndices());
                extraIndices += (long) form.getNumIndices() * (buffer.size / GrassGenerator.STRIDE - 1);
            }
        }
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0);
    }

    int visible() { return shown; }
    long extraIndices() { return extraIndices; }

    @Override public void close() {
        for (var variant : forms) for (var mesh : variant) mesh.dispose();
        shader.dispose();
    }
}
