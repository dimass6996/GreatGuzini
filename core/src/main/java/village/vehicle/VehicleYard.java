package village.vehicle;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelCache;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.math.Vector3;
import net.mgsx.gltf.loaders.glb.GLBLoader;
import net.mgsx.gltf.scene3d.scene.SceneAsset;
import village.render.Daylight;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

final class VehicleYard implements AutoCloseable {
    private final ModelCache staticSet=new ModelCache();
    private final List<Model> surfaces=new ArrayList<>();
    private final List<SceneAsset> props=new ArrayList<>();

    VehicleYard(Path models,Daylight light) {
        staticSet.begin();
        ground("76955d",60,.18f,60,0,-.214f,0);
        ground("9d8b72",8.8f,.17f,9.3f,0,-.092f,.06f);
        ground("b5a38a",7.9f,.09f,8.35f,0,-.045f,.06f);
        ground("a18e73",3.3f,.04f,14,0,-.102f,-10.7f);
        for (int i=0;i<4;i++) prop("building/modules/rail-2",null,-4+i*2,-.12f,-5.0f,0,1);
        prop("building/props/yard-bench",null,-3.65f,-.12f,-4.24f,30,1);
        prop("building/props/garden-lantern",null,3.83f,-.12f,-4.18f,-26,1);
        prop("character-creator/yard/carrot-crate",null,-3.0f,0,-3.32f,23,.32f);
        prop("building/props/potted-plant",null,-3.81f,0,-3.04f,0,1.3f);
        for (int i=0;i<11;i++) {
            float x=-11+i*2.15f,z=-8.2f-(i%3)*1.93f;
            if (i%2==0) prop("pine-spreading-lod1",models,x,-.15f,z,i*47,.38f+(i%3)*.10f);
            else prop("spruce-column-lod1",models,x,-.15f,z,i*45,.49f);
            prop("meadow-grass-fine",models,x*.51f,-.12f,-5.55f-(i%2)*.34f,i*111,.88f);
        }
        prop("broadleaf-spread-lod1",models,6.6f,-.12f,-5.34f,-24,.30f);
        prop("birch-lod1",models,-6.32f,-.12f,-5.82f,33,.43f);
        prop("flower-bush",models,4.52f,-.12f,-3.62f,23,.73f);
        prop("flower-bush",models,-4.79f,-.12f,-3.29f,90,.63f);
        staticSet.end();
        light.renderer().getRenderableProviders().add(staticSet);
    }

    private void ground(String color,float w,float h,float d,float x,float y,float z) {
        var model=new ModelBuilder().createBox(w,h,d,Daylight.matte(color),Usage.Position|Usage.Normal);
        surfaces.add(model);
        staticSet.add(new ModelInstance(model,x,y,z));
    }

    private void prop(String file,Path models,float x,float y,float z,float yaw,float scale) {
        var handle=models==null?Gdx.files.classpath(file+".glb"):Gdx.files.absolute(models.resolve(file+".glb").toAbsolutePath().toString());
        var asset=new GLBLoader().load(handle);
        props.add(asset);
        var instance=new ModelInstance(asset.scene.model);
        instance.transform.setToTranslation(x,y,z).rotate(Vector3.Y,yaw).scale(scale,scale,scale);
        staticSet.add(instance);
    }

    @Override public void close() {
        staticSet.dispose();
        surfaces.forEach(Model::dispose);
        props.forEach(SceneAsset::dispose);
    }
}
