package village.nature;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Vector3;
import village.render.SkyBackdrop;

import java.util.List;

final class ValleyEffects implements AutoCloseable {
    private static final int BANK_STEPS = 12;
    private final SkyBackdrop sky = new SkyBackdrop();
    private final ShaderProgram riverShader = shader("valley-river");
    private final Mesh river;
    private final Vector3 towardSun = new Vector3();

    ValleyEffects(Watercourse course, GroundSurface ground) {
        List<Watercourse.Section> sections = course.sections();
        int columns = BANK_STEPS + 1;
        float[] vertices = new float[sections.size() * columns * 7];
        short[] triangles = new short[(sections.size() - 1) * BANK_STEPS * 6];
        int vertex = 0, index = 0;
        for (int i = 0; i < sections.size(); i++) {
            var a = sections.get(Math.max(0, i - 1));
            var b = sections.get(Math.min(sections.size() - 1, i + 1));
            var point = sections.get(i);
            float dx = b.x() - a.x(), dz = b.z() - a.z();
            float normalScale = point.width() / (2 * (float) Math.hypot(dx, dz));
            for (int j = 0; j < columns; j++) {
                float across = (2f * j / BANK_STEPS) - 1;
                float x = point.x() + dz * normalScale * across;
                float z = point.z() - dx * normalScale * across;
                float height = point.height() + 0.025f;
                vertices[vertex++] = x;
                vertices[vertex++] = height;
                vertices[vertex++] = z;
                vertices[vertex++] = point.distance();
                vertices[vertex++] = across;
                float actualDepth = Math.max(0, height - ground.height(x, z));
                float outletFade = 1 - GroundSurface.smooth(166, 212, Math.max(Math.abs(x), Math.abs(z)));
                vertices[vertex++] = actualDepth * outletFade;
                vertices[vertex++] = point.slope();
                if (i == sections.size() - 1 || j == BANK_STEPS) continue;
                short low = (short) (i * columns + j);
                triangles[index++] = low;
                triangles[index++] = (short) (low + 1);
                triangles[index++] = (short) (low + columns);
                triangles[index++] = (short) (low + 1);
                triangles[index++] = (short) (low + columns + 1);
                triangles[index++] = (short) (low + columns);
            }
        }
        river = new Mesh(true, vertices.length / 7, triangles.length,
            VertexAttribute.Position(), VertexAttribute.TexCoords(0), VertexAttribute.TexCoords(1));
        river.setVertices(vertices);
        river.setIndices(triangles);
    }

    private static ShaderProgram shader(String name) {
        var source = "shaders/" + name;
        ShaderProgram program = new ShaderProgram(Gdx.files.classpath(source + ".vert"), Gdx.files.classpath(source + ".frag"));
        if (!program.isCompiled()) throw new IllegalStateException(name + ": " + program.getLog());
        return program;
    }

    void sky(Camera camera, Vector3 sunlight) {
        sky.render(camera, sunlight);
    }

    void river(Camera camera, Vector3 sunlight, float seconds) {
        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glDepthFunc(GL20.GL_LEQUAL);
        Gdx.gl.glDisable(GL20.GL_CULL_FACE);
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        Gdx.gl.glDepthMask(false);
        riverShader.bind();
        riverShader.setUniformMatrix("u_camera", camera.combined);
        riverShader.setUniformf("u_eye", camera.position);
        riverShader.setUniformf("u_sun", towardSun.set(sunlight).scl(-1));
        riverShader.setUniformf("u_time", seconds);
        river.render(riverShader, GL20.GL_TRIANGLES);
        Gdx.gl.glDepthMask(true);
        Gdx.gl.glDisable(GL20.GL_BLEND);
    }

    @Override
    public void close() {
        sky.close();
        river.dispose();
        riverShader.dispose();
    }
}
