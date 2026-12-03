package village.region;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.math.EarClippingTriangulator;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.ShortArray;
import net.mgsx.gltf.scene3d.lights.DirectionalShadowLight;

import java.util.ArrayList;
import java.util.List;

final class RegionWater implements AutoCloseable {
    private static final int BANK_STEPS = 14;
    private static final int TILES = 72;
    private static final float SURFACE_LIFT = .07f;

    private record Tile(Mesh mesh, BoundingBox bounds) {}

    private final com.badlogic.gdx.graphics.glutils.ShaderProgram shader =
        LandscapeRender.loadShader("regional-river", "regional-river");
    private final List<Tile> tiles = new ArrayList<>();
    private final Vector3 towardSun = new Vector3();
    private float[] wakeRocks;

    RegionWater(RegionGround ground) {
        var bay = ground.rivers().bay();
        for (var course : ground.rivers().courses()) {
            for (int first = 0; first < course.size() - 1; first += TILES) {
                int last = Math.min(first + TILES, course.size() - 1);
                addCourse(course, first, last, bay, ground);
            }
        }
        addBay(bay, ground);
    }

    private void addCourse(List<RiverGenerator.Section> course, int first, int last,
                           RegionDesign.Basin bay, RegionGround ground) {
        var vertices = new FloatArray();
        var indices = new ShortArray();
        var bounds = new BoundingBox().inf();
        for (int i = first; i <= last; i++) {
            var s = course.get(i);
            float drop = RegionGround.smooth(.65f, 2.45f, s.grade());
            float baseFoam = fallWash(course, i) * (1 - drop);
            for (int j = 0; j <= BANK_STEPS; j++) {
                float across = 2f * j / BANK_STEPS - 1;
                float bank = (1 - drop * (.095f + .065f * TerrainGenerator.noise(823991,
                    s.y() / 12, Math.signum(across) + s.station() / 17)));
                float d = across * s.width(across) * bank;
                float convex = drop * (1.45f - .95f * across * across);
                float x = s.x() + s.nx() * d - s.nz() * convex;
                float z = s.z() + s.nz() * d + s.nx() * convex;
                float y = s.y() + SURFACE_LIFT;
                if (y < bay.level() + 1.4f && RegionGround.inside(bay.outline(), x, z)) {
                    y = Math.min(y, bay.level() - .18f);
                }
                point(vertices, bounds, x, y, z, s.station(), across,
                    Math.max(0, y - ground.height(x, z)), s.grade(), baseFoam);
                if (i == last || j == BANK_STEPS) continue;
                int a = (i - first) * (BANK_STEPS + 1) + j;
                int c = a + BANK_STEPS + 1;
                indices.add((short) a, (short) c, (short) (a + 1));
                indices.add((short) (a + 1), (short) c, (short) (c + 1));
            }
        }
        tile(vertices, indices, bounds);
    }

    private static float fallWash(List<RiverGenerator.Section> course, int row) {
        float wet = 0;
        var current = course.get(row);
        for (int i = row - 1; i >= 0; i--) {
            var upstream = course.get(i);
            float distance = current.station() - upstream.station();
            if (distance > 22) break;
            wet = Math.max(wet, RegionGround.smooth(.65f, 2.45f, upstream.grade())
                * (1 - RegionGround.smooth(2, 22, distance)));
        }
        return wet;
    }

    private void addBay(RegionDesign.Basin bay, RegionGround ground) {
        float[] outline = new float[bay.outline().size() * 2];
        for (int i = 0; i < bay.outline().size(); i++) {
            outline[i * 2] = bay.outline().get(i).x();
            outline[i * 2 + 1] = bay.outline().get(i).z();
        }
        var triangles = new EarClippingTriangulator().computeTriangles(outline);
        var vertices = new FloatArray();
        var indices = new ShortArray();
        var bounds = new BoundingBox().inf();
        int steps = 15;
        for (int t = 0; t < triangles.size; t += 3) {
            var a = bay.outline().get(triangles.get(t));
            var b = bay.outline().get(triangles.get(t + 1));
            var c = bay.outline().get(triangles.get(t + 2));
            int row = vertices.size / 9;
            for (int i = 0; i <= steps; i++) {
                int count = steps - i + 1;
                float u = (float) i / steps;
                for (int j = 0; j < count; j++) {
                    float v = (float) j / steps;
                    float x = a.x() + (b.x() - a.x()) * u + (c.x() - a.x()) * v;
                    float z = a.z() + (b.z() - a.z()) * u + (c.z() - a.z()) * v;
                    float y = bay.level() + SURFACE_LIFT;
                    point(vertices, bounds, x, y, z, z, 0, Math.max(0, y - ground.height(x, z)), -.25f, 0);
                    if (j + 1 >= count) continue;
                    short p = (short) (row + j), q = (short) (p + count);
                    indices.add(p, q, (short) (p + 1));
                    if (j + 2 < count) indices.add((short) (p + 1), q, (short) (q + 1));
                }
                row += count;
            }
        }
        tile(vertices, indices, bounds);
    }

    private static void point(FloatArray vertices, BoundingBox bounds, float x, float y, float z,
                              float station, float across, float depth, float grade, float foam) {
        vertices.add(x, y, z);
        vertices.add(station, across, depth, grade);
        vertices.add(foam, 0f);
        bounds.ext(x, y, z);
    }

    private void tile(FloatArray vertices, ShortArray indices, BoundingBox bounds) {
        var mesh = new Mesh(true, vertices.size / 9, indices.size,
            VertexAttribute.Position(), VertexAttribute.TexCoords(0), VertexAttribute.TexCoords(1), VertexAttribute.TexCoords(2));
        mesh.setVertices(vertices.items, 0, vertices.size);
        mesh.setIndices(indices.items, 0, indices.size);
        tiles.add(new Tile(mesh, bounds));
    }

    void dress(float[] wakeRocks) { this.wakeRocks = wakeRocks; }

    void render(Camera camera, DirectionalShadowLight sun, float seconds, boolean atmosphere) {
        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glDepthFunc(GL20.GL_LEQUAL);
        Gdx.gl.glDisable(GL20.GL_CULL_FACE);
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        Gdx.gl.glDepthMask(false);
        shader.bind();
        shader.setUniformMatrix("u_camera", camera.combined);
        shader.setUniformf("u_eye", camera.position);
        shader.setUniformf("u_sun", towardSun.set(sun.direction).scl(-1));
        shader.setUniformf("u_time", seconds);
        shader.setUniformf("u_atmosphere", atmosphere ? 1f : 0f);
        shader.setUniformi("u_art", wakeRocks != null ? 1 : 0);
        if (wakeRocks != null) {
            shader.setUniformi("u_wakeCount", wakeRocks.length / 3);
            if (wakeRocks.length > 0) shader.setUniform3fv("u_wakes[0]", wakeRocks, 0, wakeRocks.length);
            shader.setUniformMatrix("u_sunMatrix", sun.getProjViewTrans());
            sun.getDepthMap().texture.bind(2);
            shader.setUniformi("u_shadow", 2);
        }
        for (var tile : tiles) {
            if (camera.frustum.boundsInFrustum(tile.bounds())) tile.mesh().render(shader, GL20.GL_TRIANGLES);
        }
        Gdx.gl.glDepthMask(true);
        Gdx.gl.glDisable(GL20.GL_BLEND);
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0);
    }

    @Override public void close() {
        for (var tile : tiles) tile.mesh().dispose();
        shader.dispose();
    }
}
