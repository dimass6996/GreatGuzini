package village.character;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.g3d.Environment;
import com.badlogic.gdx.graphics.g3d.ModelBatch;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.graphics.g3d.environment.DirectionalLight;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.ScreenUtils;
import net.mgsx.gltf.scene3d.attributes.PBRCubemapAttribute;
import net.mgsx.gltf.scene3d.attributes.PBRTextureAttribute;
import net.mgsx.gltf.scene3d.shaders.PBRShaderProvider;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** An on-demand cache of actual GLB previews, shared by wardrobe cards. */
final class CreatorThumbnails implements AutoCloseable {
    private final Map<String,FrameBuffer> images=new LinkedHashMap<>();
    private final Map<String,TextureRegion> regions=new LinkedHashMap<>();
    private final ModelBatch batch=new ModelBatch(PBRShaderProvider.createDefault(24));
    private final Environment studio=new Environment();
    private final PerspectiveCamera camera=new PerspectiveCamera(36,144,144);
    private final CharacterWardrobe wardrobe;

    CreatorThumbnails(CharacterWardrobe wardrobe,Environment daylight) {
        this.wardrobe=wardrobe;
        studio.set(daylight.get(PBRCubemapAttribute.DiffuseEnv),daylight.get(PBRTextureAttribute.BRDFLUTTexture));
        studio.set(ColorAttribute.createAmbientLight(.66f,.66f,.66f,1));
        studio.add(new DirectionalLight().set(new Color(1.42f,1.31f,1.18f,1),-.56f,-.76f,-.52f));
        camera.near=.006f;
        camera.far=25;
    }

    void warm(List<CharacterWardrobe.Part> visible) {
        for (var item:visible) if (!regions.containsKey(item.id())) {
            render(item);
            return;
        }
    }

    TextureRegion get(String key) { return regions.get(key); }

    private void render(CharacterWardrobe.Part item) {
        var models=wardrobe.preview(item);
        var bounds=new BoundingBox().inf();
        for (var model:models) bounds.ext(model.calculateBoundingBox(new BoundingBox()));
        var center=bounds.getCenter(new Vector3());
        var extent=bounds.getDimensions(new Vector3());
        float size=Math.max(extent.x,Math.max(extent.y,extent.z));
        camera.position.set(center).add(size*.46f,size*.36f,size*1.78f);
        camera.lookAt(center);
        camera.update();
        var image=new FrameBuffer(Pixmap.Format.RGBA8888,144,144,true);
        image.begin();
        ScreenUtils.clear(0,0,0,0,true);
        batch.begin(camera);
        for (var model:models) batch.render(model,studio);
        batch.end();
        image.end(0,0,Gdx.graphics.getBackBufferWidth(),Gdx.graphics.getBackBufferHeight());
        var region=new TextureRegion(image.getColorBufferTexture());
        region.flip(false,true);
        regions.put(item.id(),region);
        images.put(item.id(),image);
    }

    @Override public void close() {
        batch.dispose();
        images.values().forEach(FrameBuffer::dispose);
    }
}
