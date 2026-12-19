package village.character;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import net.mgsx.gltf.loaders.glb.GLBLoader;
import net.mgsx.gltf.scene3d.scene.Scene;
import net.mgsx.gltf.scene3d.scene.SceneAsset;
import village.physics.*;
import village.render.Daylight;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

final class CharacterPhysicsCourse implements AutoCloseable {
    private record Moving(PhysicsBody body,ModelInstance model) {}
    private final PhysicsWorld world;
    private final Daylight light;
    private final List<Model> models=new ArrayList<>();
    private final List<ModelInstance> visuals=new ArrayList<>();
    private final List<SceneAsset> assets=new ArrayList<>();
    private final List<Moving> items=new ArrayList<>();
    private final ModelBuilder builder=new ModelBuilder();
    private final Matrix4 temp=new Matrix4();
    private final Material grass=Daylight.matte("78945c"),earth=Daylight.matte("ccab78"),
        wood=Daylight.matte("b17f4b"),rock=Daylight.matte("8d8377"),ice=Daylight.matte("a5d5dc"),
        plank=Daylight.matte("b79665"),iron=Daylight.matte("557178");
    final int wall,crate,stairs,hill;
    private final PhysicsBody platform;

    CharacterPhysicsCourse(PhysicsWorld world,Daylight light,Path source) {
        this.world=world;this.light=light;
        // Leave an actual hole in both the geometry and the Bullet layout.
        block(-5,-.35f,3,34,.70f,36,0,"grass",grass,true);
        block(12,-.35f,-3.75f,9,.70f,22.5f,0,"grass",grass,true);
        block(12,-.35f,16.75f,9,.70f,8.5f,0,"grass",grass,true);
        block(21.25f,-.35f,3,9.5f,.70f,36,0,"grass",grass,true);
        block(13.45f,-1.90f,10,5.9f,.42f,5,0,"soil",earth,true);
        block(9.75f,-.78f,10,1.5f,1.56f,5,0,"stone",rock,true);
        for (int i=0;i<5;i++)
            block(16.6f,-.85f+i*.145f,8+i*.8f,1.1f,1.7f-i*.11f,.86f,0,"stone",rock,true);

        // Raised landing deck and actual stair treads.
        stairs=block(5,.56f,2.1f,3.8f,1.12f,2.3f,0,"wood",plank,true);
        for (int i=0;i<7;i++)
            block(5,.08f*(i+1),-2.57f+.49f*i,3.4f,.16f*(i+1),.491f,0,"wood",wood,true);
        block(5,.045f,-3.1f,3.4f,.09f,.42f,0,"wood",plank,true);
        block(-5,.82f,1.5f,2.35f,1.64f,2.4f,0,"wood",plank,true);
        wall=block(-.45f,1.0f,9.35f,4.35f,2,.34f,0,"stone",rock,false);

        hill=block(-10,1.0f,8.4f,4.7f,.63f,7,24,"soil",earth,true);
        block(-10,1.35f,4.46f,4.7f,2.70f,1.80f,0,"grass",grass,true);
        block(-14,.84f,9.75f,3.2f,.34f,4.6f,45,"soil",earth,true);
        block(-13.8f,.065f,1.80f,4.1f,.13f,4.4f,0,"ice",ice,true);
        for (int i=0;i<5;i++) {
            block(-2.8f,.048f*(i%3+1),5.2f+i*.50f,1.6f,.096f*(i%3+1),.48f,0,"soil",earth,true);
        }
        block(3.1f,.044f,.2f,1.7f,.088f,.29f,0,"wood",wood,true);
        if (source!=null) {
            var handle=Gdx.files.absolute(source.resolve("river-boulder.glb").toAbsolutePath().toString());
            if (handle.exists()) {
                var asset=new GLBLoader().load(handle);
                assets.add(asset);
                boulder(asset,-5.7f,6.1f,1.05f);
                boulder(asset,8.0f,5.25f,.76f);
                boulder(asset,9.4f,3.46f,.58f);
            }
            var tree=Gdx.files.absolute(source.resolve("pine-spreading-lod1.glb").toAbsolutePath().toString());
            if (tree.exists()) {
                var asset=new GLBLoader().load(tree);
                assets.add(asset);
                for (int i=0;i<7;i++) {
                    var model=new Scene(asset.scene).modelInstance;
                    model.transform.setToTranslation(-17+i*5.2f,-.08f,20+(i%2)*2).scale(.55f,.55f,.55f);
                    display(model);
                }
            }
        }
        platform=moving(new PhysicsShape.Box(2.5f,.18f,2.2f),
            builder.createBox(2.5f,.18f,2.2f,plank,Usage.Position|Usage.Normal),
            pose(9,.41f,-3.9f,0),0,"wood",CollisionLayer.KINEMATIC);
        crate=crate(2.7f,.40f,4.45f,.68f,13).spec().id();
        crate(-2.60f,.32f,3.80f,.58f,11);
        crate(4.0f,.26f,7.1f,.48f,8);
        for (int i=0;i<2;i++) {
            moving(new PhysicsShape.Cylinder(.28f,.72f),
                builder.createCylinder(.56f,.72f,.56f,16,iron,Usage.Position|Usage.Normal),
                pose(-3.55f+i*.63f,.405f,7.9f,0),17,"wood",CollisionLayer.ITEM);
        }
    }

    private PhysicsBody crate(float x,float y,float z,float size,float mass) {
        return moving(new PhysicsShape.Box(size,size,size),
            builder.createBox(size,size,size,wood,Usage.Position|Usage.Normal),pose(x,y,z,0),mass,"wood",CollisionLayer.ITEM);
    }

    private void boulder(SceneAsset asset,float x,float z,float scale) {
        var model=new Scene(asset.scene).modelInstance;
        var bounds=model.calculateBoundingBox(new BoundingBox());
        var dimensions=bounds.getDimensions(new Vector3()).scl(scale);
        var center=bounds.getCenter(new Vector3()).scl(scale);
        model.transform.setToTranslation(x-center.x,-bounds.min.y*scale,z-center.z).scale(scale,scale,scale);
        display(model);
        var hull=new ArrayList<PhysicsShape.Point>();
        for (int dx=-1;dx<=1;dx++) for (int dy=-1;dy<=1;dy++) for (int dz=-1;dz<=1;dz++) {
            if (dx==0 && dy==0 && dz==0) continue;
            var direction=new Vector3(dx,dy,dz);
            var extreme=new Vector3();
            float best=-Float.MAX_VALUE;
            for (var node:model.nodes) best=rockSupport(node,direction,extreme,best);
            var local=extreme.scl(scale).sub(center);
            hull.add(new PhysicsShape.Point(local.x,local.y,local.z));
        }
        world.add(new PhysicsBody.Spec(world.nextId(),PhysicsBody.Type.STATIC,new PhysicsShape.Hull(hull,.028f),
            PhysicsPose.at(x,center.y-bounds.min.y*scale,z),0,PhysicsMaterial.defaults().get("stone"),CollisionLayer.STRUCTURE));
    }

    private static float rockSupport(com.badlogic.gdx.graphics.g3d.model.Node node,Vector3 direction,Vector3 extreme,float best) {
        for (var part:node.parts) {
            var mesh=part.meshPart.mesh;
            var vertices=new float[mesh.getNumVertices()*mesh.getVertexSize()/Float.BYTES];
            mesh.getVertices(vertices);
            int position=mesh.getVertexAttribute(Usage.Position).offset/Float.BYTES;
            var point=new Vector3();
            for (int i=position;i<vertices.length;i+=mesh.getVertexSize()/Float.BYTES) {
                point.set(vertices[i],vertices[i+1],vertices[i+2]).mul(node.globalTransform);
                float support=point.dot(direction);
                if (support>best) {
                    best=support;
                    extreme.set(point);
                }
            }
        }
        for (var child:node.getChildren()) best=rockSupport(child,direction,extreme,best);
        return best;
    }

    private int block(float x,float y,float z,float w,float h,float d,float degrees,
                      String material,Material paint,boolean support) {
        var model=builder.createBox(w,h,d,paint,Usage.Position|Usage.Normal);
        models.add(model);
        var instance=new ModelInstance(model);
        var pose=pose(x,y,z,degrees);
        pose.matrix(instance.transform);
        display(instance);
        int id=world.nextId();
        world.add(new PhysicsBody.Spec(id,PhysicsBody.Type.STATIC,new PhysicsShape.Box(w,h,d),pose,0,
            PhysicsMaterial.defaults().get(material),support?CollisionLayer.TERRAIN:CollisionLayer.STRUCTURE));
        return id;
    }

    private PhysicsBody moving(PhysicsShape shape,Model model,PhysicsPose pose,float mass,String material,CollisionLayer layer) {
        models.add(model);
        var instance=new ModelInstance(model);
        display(instance);
        var body=world.add(new PhysicsBody.Spec(world.nextId(),mass>0?PhysicsBody.Type.DYNAMIC:PhysicsBody.Type.KINEMATIC,
            shape,pose,mass,PhysicsMaterial.defaults().get(material),layer,layer.mask(),mass>0?.14f:0));
        items.add(new Moving(body,instance));
        return body;
    }

    private void display(ModelInstance model) {
        visuals.add(model);
        light.renderer().getRenderableProviders().add(model);
    }

    void step() {
        float time=(float)(world.tick()*PhysicsConfig.STEP);
        world.enqueue(new PhysicsWorld.MoveKinematic(platform.spec().id(),pose(9,.43f,-3.9f,
            11*(float)Math.sin(time*1.9f))));
    }

    void renderPose(float alpha) {
        for (var item:items) item.model.transform.set(item.body.interpolate(alpha,temp));
    }

    static PhysicsPose pose(float x,float y,float z,float degrees) {
        if (degrees==0) return PhysicsPose.at(x,y,z);
        var rotation=new com.badlogic.gdx.math.Quaternion().setFromAxis(Vector3.X,degrees);
        return new PhysicsPose(x,y,z,rotation.x,rotation.y,rotation.z,rotation.w);
    }

    @Override public void close() {
        for (var visual:visuals) light.renderer().getRenderableProviders().removeValue(visual,true);
        assets.forEach(SceneAsset::dispose);
        models.forEach(Model::dispose);
    }
}
