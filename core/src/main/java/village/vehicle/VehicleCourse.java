package village.vehicle;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelCache;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.utils.MeshPartBuilder;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import net.mgsx.gltf.loaders.glb.GLBLoader;
import net.mgsx.gltf.scene3d.scene.SceneAsset;
import village.physics.*;
import village.render.Daylight;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** An isolated course. The generated track triangles are shared by Bullet and the render mesh. */
final class VehicleCourse implements AutoCloseable {
    enum Zone {
        ASPHALT("Асфальт",0,3), MIXED("Граница покрытий",4.4f,5),
        BUMPS("Неровности и трамплин",18,4), COLLISION("Столкновения",-14,4),
        DITCH("Кювет и уклон",30,29);
        final String label;
        final float x,z;
        Zone(String label,float x,float z) { this.label=label;this.x=x;this.z=z; }
    }

    private record Prop(PhysicsBody body,ModelInstance model) {}
    private record MeshPart(String material,ArrayList<PhysicsShape.Point> triangles) {}
    private record BoxKey(String color,float width,float height,float depth) {}
    private final PhysicsWorld world;
    private final Map<BoxKey,Model> boxes=new HashMap<>();
    private final List<SceneAsset> foliage=new ArrayList<>();
    private final List<Prop> props=new ArrayList<>();
    private final ModelCache landscape=new ModelCache();
    private Model ground;

    VehicleCourse(PhysicsWorld world,Daylight light,Path models) {
        this.world=world;
        var mapping=new HashMap<String,MeshPart>();
        strip(mapping,"asphalt",-4.4f,4.4f,-35,158);
        strip(mapping,"soil",-21,-4.4f,-35,158);
        strip(mapping,"gravel",4.4f,12,-35,158);
        strip(mapping,"grass",-55,-21,-35,158);
        strip(mapping,"mud",25,30,-35,158);
        strip(mapping,"grass",42,60,-35,158);
        strip(mapping,"grass",12,15,-35,158);
        strip(mapping,"gravel",15,21,-35,9);
        strip(mapping,"gravel",15,21,53,158);
        strip(mapping,"grass",21,25,-35,158);
        ditch(mapping);
        embankment(mapping);
        buildGround(mapping);
        landscape.begin();
        landscape.add(new ModelInstance(ground));
        roadside(models);
        for (int i=0;i<34;i++) {
            float z=-26+i*5.2f;
            visualBox("road paint","e6d6ad",0,.013f,z,.105f,.014f,2.1f);
            for (float side:new float[]{-1,1}) {
                visualBox("shoulder paint","d9d3ba",side*4.18f,.008f,z,.084f,.018f,4.86f);
            }
        }
        for (int i=0;i<5;i++) {
            staticBox("road barrier","9e8d75","stone",-15+i*1.25f,1.05f,106,1.24f,2.10f,.23f);
            visualBox("barrier cap","bd8649",-15+i*1.25f,1.65f,105.87f,1.12f,.135f,.035f);
        }
        for (int i=0;i<7;i++) {
            float z=13+17*i;
            staticBox("guide post","c9c0a3","wood",5.04f,.46f,z,.115f,.92f,.115f);
            visualBox("post top","aa5944",5.04f,.86f,z,.127f,.19f,.127f);
        }
        for (int i=0;i<4;i++) {
            float z=15+i*13;
            visualBox("lane marker","cfb797",-21.4f,.035f,z,.61f,.07f,.32f);
        }
        landscape.end();
        light.renderer().getRenderableProviders().add(landscape);
        for (int i=0;i<3;i++) {
            float x=-14+i*.72f;
            dynamicBox(light,"crate","ae7550","wood",x,.42f,28+i*1.6f,.68f,.70f,.68f,18+i*4);
        }
        for (int i=0;i<3;i++) barrel(light,-11.6f-i*.80f,35+i*1.4f);
    }

    private void embankment(Map<String,MeshPart> parts) {
        float[] z={9,12.5f,14.4f,16.3f,19,21.2f,23,26,29,33,39,45,46.8f,47.5f,48.25f,53};
        float[] y={0,0,.25f,.095f,.0f,.19f,0,0,.20f,.75f,1.55f,1.70f,1.79f,1.83f,0,0};
        for (int i=0;i<z.length-1;i++) {
            quad(parts,"gravel",15,z[i],0,15,z[i+1],0,16.7f,z[i+1],y[i+1],16.7f,z[i],y[i]);
            quad(parts,"gravel",16.7f,z[i],y[i],16.7f,z[i+1],y[i+1],20,z[i+1],y[i+1],20,z[i],y[i]);
            quad(parts,"soil",20,z[i],y[i],20,z[i+1],y[i+1],21,z[i+1],0,21,z[i],0);
        }
        // Exposed lip and drop let the wheel rays leave the deck on the far edge.
        quad(parts,"soil",16.7f,47.5f,0,16.7f,47.5f,1.83f,20,47.5f,1.83f,20,47.5f,0);
    }

    private void ditch(Map<String,MeshPart> parts) {
        float[] x={30,31,34,37,42};
        float[] h={0,.09f,-1.15f,-.89f,0};
        for (int i=0;i<x.length-1;i++)
            quad(parts,i==2?"mud":"grass",x[i],-35,h[i],x[i],158,h[i],x[i+1],158,h[i+1],x[i+1],-35,h[i+1]);
    }

    private static void strip(Map<String,MeshPart> parts,String surface,float a,float b,float z0,float z1) {
        quad(parts,surface,a,z0,0,a,z1,0,b,z1,0,b,z0,0);
    }

    private static void quad(Map<String,MeshPart> parts,String material,float ax,float az,float ay,float bx,float bz,float by,
                             float cx,float cz,float cy,float dx,float dz,float dy) {
        var triangles=parts.computeIfAbsent(material,key->new MeshPart(key,new ArrayList<>())).triangles();
        var a=new PhysicsShape.Point(ax,ay,az);
        var b=new PhysicsShape.Point(bx,by,bz);
        var c=new PhysicsShape.Point(cx,cy,cz);
        var d=new PhysicsShape.Point(dx,dy,dz);
        triangles.addAll(List.of(a,b,c,a,c,d));
    }

    private void buildGround(Map<String,MeshPart> parts) {
        var materials=Map.of("asphalt","6c746f","soil","b48f63","gravel","a4a48e","grass","82995d","mud","766049");
        var builder=new ModelBuilder();
        builder.begin();
        for (var entry:materials.entrySet()) {
            var strip=parts.get(entry.getKey());
            if (strip==null) continue;
            var tris=strip.triangles();
            add(new PhysicsShape.TriangleMesh(tris),PhysicsPose.at(0,0,0),0,strip.material(),CollisionLayer.TERRAIN);
            var mesh=builder.part(strip.material(),com.badlogic.gdx.graphics.GL20.GL_TRIANGLES,Usage.Position|Usage.Normal,
                Daylight.matte(entry.getValue()));
            for (int i=0;i<tris.size();i+=3) {
                var a=vector(tris.get(i));var b=vector(tris.get(i+1));var c=vector(tris.get(i+2));
                var n=b.cpy().sub(a).crs(c.cpy().sub(a)).nor();
                mesh.triangle(new MeshPartBuilder.VertexInfo().setPos(a).setNor(n),
                    new MeshPartBuilder.VertexInfo().setPos(b).setNor(n),new MeshPartBuilder.VertexInfo().setPos(c).setNor(n));
            }
        }
        ground=builder.end();
    }

    private void roadside(Path root) {
        Path birch=root.resolve("birch-lod1.glb");
        Path pine=root.resolve("pine-spreading-lod1.glb");
        if (!Files.isRegularFile(birch) || !Files.isRegularFile(pine)) return;
        var birches=new GLBLoader().load(Gdx.files.absolute(birch.toAbsolutePath().toString()));
        var pines=new GLBLoader().load(Gdx.files.absolute(pine.toAbsolutePath().toString()));
        foliage.add(birches);foliage.add(pines);
        for (int i=0;i<16;i++) {
            float z=-14+11.8f*i;
            int k=i;
            for (float side:new float[]{-1,1}) {
                float x=side*(side>0?47+4*(k%3):25+6*(k%3));
                var model=new ModelInstance((i%3==0?birches:pines).scene.model);
                float scale=.43f+.09f*(i%4);
                model.transform.setToTranslation(x,0,z).rotate(Vector3.Y,52*i).scale(scale,scale,scale);
                landscape.add(model);
                add(new PhysicsShape.Cylinder(.26f,3.8f),PhysicsPose.at(x,1.9f,z),0,"wood",CollisionLayer.VEGETATION);
            }
        }
    }

    private void staticBox(String title,String color,String material,float x,float y,float z,float w,float h,float d) {
        add(new PhysicsShape.Box(w,h,d),PhysicsPose.at(x,y,z),0,material,CollisionLayer.STRUCTURE);
        visualBox(title,color,x,y,z,w,h,d);
    }

    private void visualBox(String title,String color,float x,float y,float z,float w,float h,float d) {
        var model=box(color,w,h,d);
        landscape.add(new ModelInstance(model,x,y,z));
    }

    private Model box(String color,float w,float h,float d) {
        return boxes.computeIfAbsent(new BoxKey(color,w,h,d),key->new ModelBuilder()
            .createBox(w,h,d,Daylight.matte(color),Usage.Position|Usage.Normal));
    }

    private void dynamicBox(Daylight light,String label,String color,String material,float x,float y,float z,
                            float w,float h,float d,float kilograms) {
        var body=add(new PhysicsShape.Box(w,h,d),PhysicsPose.at(x,y,z),kilograms,material,CollisionLayer.ITEM);
        prop(light,body,new ModelInstance(box(color,w,h,d)));
    }

    private void barrel(Daylight light,float x,float z) {
        var body=add(new PhysicsShape.Cylinder(.32f,.89f),PhysicsPose.at(x,.51f,z),26,"wood",CollisionLayer.ITEM);
        var model=boxes.computeIfAbsent(new BoxKey("barrel",.64f,.89f,.64f),key->{
            var b=new ModelBuilder();
            b.begin();
            Material wood=Daylight.matte("78674e"),band=Daylight.matte("39403d");
            b.part("barrel",com.badlogic.gdx.graphics.GL20.GL_TRIANGLES,Usage.Position|Usage.Normal,wood)
                .cylinder(.64f,.89f,.64f,18);
            var metal=b.part("bands",com.badlogic.gdx.graphics.GL20.GL_TRIANGLES,Usage.Position|Usage.Normal,band);
            for (float dy:new float[]{-.29f,.24f}) {
                metal.setVertexTransform(new Matrix4().setToTranslation(0,dy,0));
                metal.cylinder(.654f,.066f,.654f,18);
            }
            return b.end();
        });
        prop(light,body,new ModelInstance(model));
    }

    private void prop(Daylight light,PhysicsBody body,ModelInstance model) {
        props.add(new Prop(body,model));
        light.renderer().getRenderableProviders().add(model);
    }

    void update() {
        for (var prop:props) prop.body().interpolate(world.alpha(),prop.model().transform);
    }

    private PhysicsBody add(PhysicsShape shape,PhysicsPose p,float mass,String material,CollisionLayer layer) {
        return world.add(new PhysicsBody.Spec(world.nextId(),mass>0?PhysicsBody.Type.DYNAMIC:PhysicsBody.Type.STATIC,
            shape,p,mass,PhysicsMaterial.defaults().get(material),layer));
    }

    private static Vector3 vector(PhysicsShape.Point p) { return new Vector3(p.x(),p.y(),p.z()); }

    @Override public void close() {
        landscape.dispose();
        ground.dispose();
        boxes.values().forEach(Model::dispose);
        foliage.forEach(SceneAsset::dispose);
    }
}
