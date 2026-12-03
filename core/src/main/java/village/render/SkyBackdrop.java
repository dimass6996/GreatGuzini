package village.render;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Vector3;

public final class SkyBackdrop implements AutoCloseable {
    private final ShaderProgram shader;
    private final Mesh quad;
    private final Vector3 towardSun = new Vector3();

    public SkyBackdrop() {
        shader = new ShaderProgram(Gdx.files.classpath("shaders/valley-sky.vert"), Gdx.files.classpath("shaders/valley-sky.frag"));
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        quad = new Mesh(true, 4, 0, new VertexAttribute(Usage.Position, 2, ShaderProgram.POSITION_ATTRIBUTE));
        quad.setVertices(new float[]{-1, -1, 1, -1, -1, 1, 1, 1});
    }

    public void render(Camera camera, Vector3 lightDirection) {
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glDisable(GL20.GL_CULL_FACE);
        Gdx.gl.glDisable(GL20.GL_BLEND);
        Gdx.gl.glDepthMask(false);
        shader.bind();
        shader.setUniformMatrix("u_inverseCamera", camera.invProjectionView);
        shader.setUniformf("u_eye", camera.position);
        shader.setUniformf("u_sun", towardSun.set(lightDirection).scl(-1));
        quad.render(shader, GL20.GL_TRIANGLE_STRIP);
        Gdx.gl.glDepthMask(true);
    }

    @Override public void close() {
        quad.dispose();
        shader.dispose();
    }
}
