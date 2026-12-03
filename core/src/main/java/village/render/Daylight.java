package village.render;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Cubemap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import net.mgsx.gltf.scene3d.attributes.PBRCubemapAttribute;
import net.mgsx.gltf.scene3d.attributes.PBRColorAttribute;
import net.mgsx.gltf.scene3d.attributes.PBRFloatAttribute;
import net.mgsx.gltf.scene3d.attributes.PBRTextureAttribute;
import net.mgsx.gltf.scene3d.lights.DirectionalShadowLight;
import net.mgsx.gltf.scene3d.scene.SceneManager;
import net.mgsx.gltf.scene3d.utils.IBLBuilder;

public final class Daylight implements AutoCloseable {
    private final SceneManager renderer = new SceneManager();
    private final DirectionalShadowLight sun;
    private final Cubemap ambient;
    private final Texture brdf;

    public Daylight(Camera camera, int shadowResolution, float shadowExtent) {
        renderer.setCamera(camera);
        sun = new DirectionalShadowLight(shadowResolution, shadowResolution, shadowExtent, shadowExtent, 1, shadowExtent * 3);
        renderer.environment.add(sun);
        renderer.environment.set(new PBRFloatAttribute(PBRFloatAttribute.ShadowBias, 0.0008f));
        IBLBuilder sky = IBLBuilder.createOutdoor(sun);
        sky.lights.clear();
        sky.renderGradient = true;
        sky.renderSun = false;
        sky.farSkyColor.set(Color.valueOf("e4efff"));
        sky.nearSkyColor.set(Color.valueOf("e8ede7"));
        sky.nearGroundColor.set(Color.valueOf("abaeaa"));
        sky.farGroundColor.set(Color.valueOf("928e82"));
        ambient = sky.buildIrradianceMap(32);
        sky.dispose();
        renderer.environment.set(PBRCubemapAttribute.createDiffuseEnv(ambient));
        brdf = new Texture(Gdx.files.classpath("net/mgsx/gltf/shaders/brdfLUT.png"));
        brdf.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
        renderer.environment.set(PBRTextureAttribute.createBRDFLookupTexture(brdf));
        preset(false);
    }

    public SceneManager renderer() {
        return renderer;
    }

    public DirectionalShadowLight sun() {
        return sun;
    }

    public void preset(boolean overcast) {
        if (overcast) {
            sun.set(new Color(0.82f, 0.91f, 1, 1), -0.3f, -0.7f, -0.5f);
            sun.intensity = 0.85f;
            renderer.environment.set(ColorAttribute.createAmbientLight(0.56f, 0.60f, 0.67f, 1));
        } else {
            sun.set(new Color(1f, 0.92f, 0.78f, 1), 0.53f, -0.82f, -0.60f);
            sun.intensity = 2.06f;
            renderer.environment.set(ColorAttribute.createAmbientLight(0.49f, 0.51f, 0.55f, 1));
        }
        sun.updateColor();
    }

    public void environmentArt() {
        sun.set(new Color(1f, .92f, .75f, 1f), -.46f, -.78f, -.41f);
        sun.intensity = 1.77f;
        sun.updateColor();
        renderer.environment.set(ColorAttribute.createAmbientLight(.48f, .54f, .60f, 1));
    }

    public static Material matte(String hex) {
        Color srgb = Color.valueOf(hex);
        Color linear = new Color((float) Math.pow(srgb.r, 2.2), (float) Math.pow(srgb.g, 2.2),
            (float) Math.pow(srgb.b, 2.2), 1);
        return new Material(PBRColorAttribute.createBaseColorFactor(linear),
            PBRFloatAttribute.createRoughness(0.96f), PBRFloatAttribute.createMetallic(0));
    }

    @Override
    public void close() {
        renderer.dispose();
        sun.dispose();
        ambient.dispose();
        brdf.dispose();
    }
}
