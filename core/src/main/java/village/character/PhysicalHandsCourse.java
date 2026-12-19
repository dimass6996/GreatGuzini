package village.character;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.graphics.g3d.utils.MeshPartBuilder;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import net.mgsx.gltf.loaders.glb.GLBLoader;
import net.mgsx.gltf.scene3d.scene.Scene;
import net.mgsx.gltf.scene3d.scene.SceneAsset;
import village.interaction.PhysicalItemDefinition;
import village.physics.*;
import village.render.Daylight;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Equipment added to the existing character and vehicle course. */
final class PhysicalHandsCourse implements AutoCloseable {
    private static final long VERTICES=Usage.Position|Usage.Normal;
    record Spawn(String item,float x,float y,float z) {}
    private record Prop(PhysicalHands.Item item, ModelInstance model) {}
    private final Map<String,PhysicalItemDefinition> definitions;
    private final Map<String,Model> models=new LinkedHashMap<>();
    private final Map<String,SceneAsset> assets=new LinkedHashMap<>();
    private final Map<String,Prop> props=new LinkedHashMap<>();
    private final List<Model> furniture=new ArrayList<>();
    private final ModelBuilder builder=new ModelBuilder();
    private final PhysicsWorld world;
    private final Daylight light;
    private final PhysicalHands hands;
    private final Matrix4 frame=new Matrix4();
    private final Map<String,Spawn> stock=new LinkedHashMap<>();


    PhysicalHandsCourse(PhysicsWorld world,Daylight light,PhysicalHands hands) {
        this.world=world;
        this.light=light;
        this.hands=hands;
        try (var reader=Gdx.files.classpath("physical-hands/items.json").reader("UTF-8")) {
            definitions=PhysicalItemDefinition.load(reader);
        } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
        var layout=new com.badlogic.gdx.utils.JsonReader().parse(Gdx.files.classpath("physical-hands/stock.json"));
        for (var entry:layout) {
            var point=entry.get("position");
            var spawn=new Spawn(entry.getString("item"),point.getFloat(0),point.getFloat(1),point.getFloat(2));
            if (stock.putIfAbsent(entry.getString("id"),spawn)!=null)
                throw new IllegalArgumentException("Duplicate stock id "+entry.getString("id"));
        }
        table(0,-10.94f,2.4f,.78f,.69f);
        table(1.65f,-9.45f,1.25f,.76f,.65f);
        table(-7f,-12f,2.4f,.78f,.69f);
        // Working shelves and a separate opening sized for a player without bulky freight.
        for (float y:new float[]{.18f,.76f,1.34f}) block(-3.2f,y,-10.3f,1.46f,.09f,.47f,"a77a4f");
        for (float x:new float[]{-3.88f,-2.52f}) block(x,.76f,-10.3f,.10f,1.53f,.49f,"5c6872");
        block(4.10f,1.10f,-4.40f,.7f,2.2f,.28f,"8c8173");
        block(5.69f,1.10f,-4.40f,.7f,2.2f,.28f,"8c8173");
        block(4.895f,2.24f,-4.40f,2.29f,.22f,.28f,"8c8173");
        block(1.0f,.67f,-7.2f,1.55f,1.34f,.23f,"918472");
        reset();
    }

    private void table(float x,float z,float width,float depth,float top) {
        block(x,top-.035f,z,width,.07f,depth,"b58251");
        for (int i:new int[]{-1,1}) for (int j:new int[]{-1,1})
            block(x+i*(width*.5f-.09f),top*.46f,z+j*(depth*.5f-.085f),.085f,top*.92f,.085f,"785135");
    }

    private void block(float x,float y,float z,float w,float h,float depth,String color) {
        var model=builder.createBox(w,h,depth,Daylight.matte(color),VERTICES);
        furniture.add(model);
        light.renderer().getRenderableProviders().add(new ModelInstance(model,x,y,z));
        world.add(new PhysicsBody.Spec(world.nextId(),PhysicsBody.Type.STATIC,new PhysicsShape.Box(w,h,depth),
            PhysicsPose.at(x,y,z),0,PhysicsMaterial.defaults().get("wood"),CollisionLayer.STRUCTURE));
    }

    void reset() {
        for (var entry:props.values()) {
            hands.remove(entry.item);
            light.renderer().getRenderableProviders().removeValue(entry.model,true);
            world.remove(entry.item.id());
        }
        props.clear();
        stock.forEach(this::spawn);
    }

    PhysicalHands.Item spawn(String id, Spawn spawn) {
        if (props.containsKey(id)) throw new IllegalArgumentException("Duplicate lab item "+id);
        var def=java.util.Objects.requireNonNull(definitions.get(spawn.item),spawn.item);
        var center=def.centerOfMass();
        var size=def.dimensions();
        var body=world.add(new PhysicsBody.Spec(world.nextId(),PhysicsBody.Type.DYNAMIC,def.bodyShape(),
            PhysicsPose.at(spawn.x+center.x,spawn.y+center.y,spawn.z+center.z),def.mass(),def.material(),
            CollisionLayer.ITEM,CollisionLayer.ITEM.mask(),Math.min(size.x,Math.min(size.y,size.z))*.28f));
        world.damping(body.spec().id(),.10f,.22f);
        var item=new PhysicalHands.Item(def,body);
        var instance=def.model().endsWith(".glb")
            ?new Scene(assets.computeIfAbsent(def.model(),name->new GLBLoader().load(Gdx.files.classpath(name))).scene).modelInstance
            :new ModelInstance(models.computeIfAbsent(def.id(),unused->buildModel(def)));
        props.put(id,new Prop(item,instance));
        hands.add(item);
        light.renderer().getRenderableProviders().add(instance);
        return item;
    }

    private Model buildModel(PhysicalItemDefinition def) {
        var s=def.dimensions();
        builder.begin();
        switch (def.model()) {
            case "bottle" -> {
                cylinder("bottle",s.x,s.y*.69f,-s.y*.155f,"357f72");
                cylinder("shoulder",s.x*.75f,s.y*.16f,s.y*.27f,"357f72");
                cylinder("neck",s.x*.42f,s.y*.20f,s.y*.39f,"357f72");
                cylinder("cap",s.x*.52f,s.y*.09f,s.y*.455f,"d5c386");
                cylinder("label",s.x*1.012f,s.y*.26f,-s.y*.15f,"dad7a8");
            }
            case "barrel" -> {
                cylinder("shell",s.x,s.y,0,"4a6f83");
                for (float y:new float[]{-.39f,-.21f,.21f,.39f}) cylinder("rim",s.x*1.037f,.034f,y,"283d4c");
            }
            case "hammer" -> {
                cuboid("handle",.046f,.285f,.047f,0,-.021f,0,"ab7440");
                cuboid("head",s.x,.084f,s.z,0,.123f,0,"4c5558");
            }
            case "sack" -> {
                part("cloth","a39478").sphere(s.x,s.y*1.26f,s.z,12,8);
                cuboid("seam",s.x*.88f,.022f,.034f,0,.059f,0,"e4d7b6");
            }
            default -> {
                String color=switch (def.model()) {
                    case "brick" -> "ba6544";
                    case "plank" -> "c19664";
                    default -> "bb8d53";
                };
                cuboid("case",s.x,s.y,s.z,0,0,0,color);
                if (def.model().equals("box")) {
                    cuboid("tape",s.x*.16f,.003f,s.z,0,s.y*.5f+.001f,0,"e6bf82");
                    cuboid("fold",s.x*.16f,s.y*.36f,.004f,0,s.y*.32f,-s.z*.5f,"e6bf82");
                }
            }
        }
        return builder.end();
    }

    private MeshPartBuilder part(String name,String color) {
        return builder.part(name,com.badlogic.gdx.graphics.GL20.GL_TRIANGLES,VERTICES,Daylight.matte(color));
    }

    private void cylinder(String name,float width,float h,float y,String color) {
        var part=part(name,color);
        part.setVertexTransform(frame.setToTranslation(0,y,0));
        part.cylinder(width,h,width,14);
    }

    private void cuboid(String name,float w,float h,float d,float x,float y,float z,String color) {
        part(name,color).box(x,y,z,w,h,d);
    }

    PhysicalHands.Item find(String definition) {
        return props.values().stream().map(Prop::item).filter(item->item.definition().id().equals(definition)).findFirst().orElseThrow();
    }

    void present(float alpha) {
        for (var prop:props.values()) {
            var center=prop.item.definition().centerOfMass();
            prop.item.body().interpolate(alpha,prop.model.transform);
            prop.model.transform.translate(-center.x,-center.y,-center.z);
        }
    }

    @Override public void close() {
        furniture.forEach(Model::dispose);
        models.values().forEach(Model::dispose);
        assets.values().forEach(SceneAsset::dispose);
    }
}
