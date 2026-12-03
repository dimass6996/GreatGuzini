package village.region;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g3d.Renderable;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.FlushablePool;
import net.mgsx.gltf.scene3d.lights.DirectionalShadowLight;

final class LandscapeRender implements AutoCloseable {
    private final ShaderProgram shader;
    private final Texture[] textures;
    private final com.badlogic.gdx.graphics.Color[] pigments;
    private static final String[] ART_PIGMENTS = {"stone", "gravel", "litter", "wet", "sand", "field"};
    private final Vector3 towardSun = new Vector3();
    private final Array<Renderable> geometry = new Array<>();
    private final FlushablePool<Renderable> pool = new FlushablePool<>() {
        @Override protected Renderable newObject() { return new Renderable(); }
    };

    LandscapeRender(EnvironmentArtDesign art) {
        if (art == null) {
            shader = loadShader("landscape", "landscape");
            textures = new Texture[]{tile("grass"), tile("soil"), tile("stone")};
            pigments = null;
        } else {
            shader = loadShader("environment-ground", "environment-ground");
            textures = new Texture[]{tile("environment-detail")};
            pigments = java.util.Arrays.stream(ART_PIGMENTS).map(art::color).toArray(com.badlogic.gdx.graphics.Color[]::new);
        }
    }

    static ShaderProgram loadShader(String vertex, String fragment) {
        var program = new ShaderProgram(Gdx.files.classpath("shaders/" + vertex + ".vert"),
            Gdx.files.classpath("shaders/" + fragment + ".frag"));
        if (!program.isCompiled()) throw new IllegalStateException(fragment + ": " + program.getLog());
        return program;
    }

    private static Texture tile(String id) {
        var texture = new Texture(Gdx.files.classpath("materials/landscape/" + id + ".png"), true);
        texture.setWrap(Texture.TextureWrap.Repeat, Texture.TextureWrap.Repeat);
        texture.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear);
        return texture;
    }

    void render(RegionBatch surfaces, Camera camera, DirectionalShadowLight sun, boolean atmosphere) {
        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glDepthFunc(GL20.GL_LEQUAL);
        Gdx.gl.glDepthMask(true);
        Gdx.gl.glDisable(GL20.GL_BLEND);
        Gdx.gl.glEnable(GL20.GL_CULL_FACE);
        Gdx.gl.glCullFace(GL20.GL_BACK);
        shader.bind();
        for (int i = 0; i < textures.length; i++) textures[i].bind(i);
        var depth = sun.getDepthMap().texture;
        depth.bind(3);
        if (pigments == null) {
            shader.setUniformi("u_grass", 0);
            shader.setUniformi("u_soil", 1);
            shader.setUniformi("u_stone", 2);
        } else {
            shader.setUniformi("u_detail", 0);
            for (int i = 0; i < pigments.length; i++) {
                var pigment = pigments[i];
                shader.setUniformf("u_" + ART_PIGMENTS[i], pigment.r, pigment.g, pigment.b);
            }
        }
        shader.setUniformi("u_shadow", 3);
        shader.setUniformf("u_shadowPixel", 1f / depth.getWidth());
        shader.setUniformf("u_atmosphere", atmosphere ? 1f : 0f);
        shader.setUniformMatrix("u_camera", camera.combined);
        shader.setUniformMatrix("u_sunMatrix", sun.getProjViewTrans());
        shader.setUniformf("u_eye", camera.position);
        shader.setUniformf("u_sun", towardSun.set(sun.direction).scl(-1));
        shader.setUniformf("u_lightColor", sun.color.r / sun.intensity, sun.color.g / sun.intensity, sun.color.b / sun.intensity);
        surfaces.view(camera);
        surfaces.getRenderables(geometry, pool);
        for (var item : geometry) item.meshPart.render(shader);
        geometry.clear();
        pool.flush();
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0);
    }

    @Override public void close() {
        shader.dispose();
        for (var texture : textures) texture.dispose();
    }
}
