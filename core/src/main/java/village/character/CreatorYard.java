package village.character;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelCache;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import net.mgsx.gltf.loaders.glb.GLBLoader;
import net.mgsx.gltf.scene3d.scene.SceneAsset;
import village.render.Daylight;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/** Fixed portrait set. Geometry and landscaping live in the creator scene. */
final class CreatorYard implements AutoCloseable {
    private static final float GRADE=-.36f;
    private static final String[] CONIFERS={"spruce-column","pine-tall","pine-spreading","spruce-broad"};
    private final Map<String,SceneAsset> assets=new HashMap<>();
    private final Path library;
    private final ModelCache lit=new ModelCache(), backdrop=new ModelCache();
    private final Model ground;

    CreatorYard(Path library,Daylight light) {
        this.library=library;
        ground=terrain();
        lit.begin();
        lit.add(new ModelInstance(ground));
        for (int x=-2;x<2;x++) for (int z=-1;z<1;z++) {
            add(lit,"brick-collection/kit","hearth-deck",x+.5f,0,z+.5f,0,1);
        }
        prop("building/modules/porch-steps",-1.02f,0,1,0,1);
        prop("building/props/yard-bench",-1.81f,groundY(-1.81f,-1.55f),-1.55f,-18,.92f);
        prop("building/props/potted-plant",-1.27f,0,-.66f,114,.89f);
        prop("building/props/potted-plant",1.58f,0,-.73f,24,1.08f);
        prop("character-creator/yard/carrot-crate",1.27f,.008f,-.41f,-17,.24f);
        rooted(lit,"building/props/garden-lantern",2.57f,-2.36f,-16,.86f);
        rooted(lit,"river-boulder",2.37f,-.21f,33,.43f);
        rooted(lit,"woodland-stump",-2.48f,-1.74f,50,.92f);
        for (int x=-8;x<8;x+=2) {
            if (x==2) continue;
            prop("building/modules/rail-2",x,groundY(x+1,-2.67f)-.10f,-2.67f,0,1);
        }
        rooted(lit,"birch",-4.28f,-6.78f,22,.35f);
        rooted(lit,"broadleaf-spread",5.79f,-8.92f,63,.26f);
        rooted(lit,"broadleaf-round-lod1",-5.52f,-13.28f,19,.29f);
        rooted(lit,"pine-spreading-lod1",-8.15f,-17.87f,132,.47f);
        rooted(lit,"pine-tall-lod1",6.73f,-19.44f,-63,.44f);
        rooted(lit,"spruce-broad-lod1",4.74f,-18.93f,16,.44f);
        rooted(lit,"suburban-house",5.5f,-17.5f,32,.32f);
        plantedBeds();
        lit.end();

        backdrop.begin();
        var random=new Random(12865);
        for (int row=0;row<3;row++) for (int column=0;column<19;column++) {
            float x=-28+column*3.15f+(random.nextFloat()-.5f)*2.5f;
            float z=-28-row*7.4f-random.nextFloat()*3.9f;
            float scale=.29f+random.nextFloat()*.24f;
            rooted(backdrop,CONIFERS[(column+row*3)%CONIFERS.length]+"-lod1",x,z,random.nextFloat()*360,scale);
        }
        backdrop.end();
        light.renderer().getRenderableProviders().add(lit);
        light.renderer().getRenderableProviders().add(backdrop);
    }

    private void plantedBeds() {
        var random=new Random(24615);
        for (int cluster=0;cluster<10;cluster++) {
            float x=(cluster<5?-1:1)*(2.12f+cluster%5*.57f), z=-1.05f-(cluster%5)*1.25f;
            if (cluster%3==0) rooted(lit,"flower-bush",x,z,cluster*44,.53f);
            else rooted(lit,"kaykit-woodland-bush",x,z,cluster*26,.57f);
            for (int i=0;i<6;i++) {
                float px=x+(random.nextFloat()-.5f)*1.04f, pz=z+(random.nextFloat()-.5f)*1.17f;
                if (Math.abs(px-pathX(pz))<pathWidth(pz)*.88f) continue;
                String asset=i==0?"meadow-blossom-white":i==1?"meadow-blossom-blue":"meadow-grass-fine";
                rooted(lit,asset,px,pz,random.nextFloat()*360,.69f+random.nextFloat()*.48f);
            }
        }
        for (int i=0;i<76;i++) {
            float x=(random.nextFloat()-.5f)*24,z=2.4f-random.nextFloat()*20.5f;
            if ((Math.abs(x)<2.06f && z>-1.1f) || Math.abs(x-pathX(z))<pathWidth(z)+.1f) continue;
            rooted(lit,"meadow-grass-fine",x,z,random.nextFloat()*360,.62f+random.nextFloat()*.48f);
        }
        rooted(lit,"fern",-2.43f,-3.66f,11,.62f);
        rooted(lit,"fern",2.65f,-4.82f,92,.53f);
        rooted(lit,"meadow-blossom-blue",-1.92f,-2.36f,20,.96f);
        rooted(lit,"meadow-blossom-white",1.75f,-1.80f,130,.94f);
        rooted(lit,"flower-bush",2.04f,-3.41f,220,.71f);
    }

    private static Model terrain() {
        int wide=145, deep=137, count=wide*deep;
        float[] vertices=new float[count*10];
        short[] indices=new short[(wide-1)*(deep-1)*6];
        var n=new Vector3();
        var grass=new Color();
        var path=new Color(.40f,.306f,.176f,1);
        for (int row=0;row<deep;row++) for (int col=0;col<wide;col++) {
            float x=(col-(wide-1)/2f)*.65f,z=8-row*.45f;
            float y=groundY(x,z);
            n.set((groundY(x-.1f,z)-groundY(x+.1f,z))/.2f,1,
                (groundY(x,z-.1f)-groundY(x,z+.1f))/.2f).nor();
            float tint=.040f*MathUtils.sin(x*.72f+z*.44f)+.024f*MathUtils.sin(z*1.72f-x*.42f);
            grass.set(.224f+tint,.351f+tint,.104f+tint*.54f,1);
            float edge=Math.abs(x-pathX(z))-pathWidth(z)+.15f*MathUtils.sin(z*2.7f+x*2);
            float blend=MathUtils.clamp((edge+.13f)/.59f,0,1);
            grass.lerp(path,1-blend*blend*(3-2*blend));
            int a=(row*wide+col)*10;
            vertices[a]=x;
            vertices[a+1]=y;
            vertices[a+2]=z;
            vertices[a+3]=n.x;
            vertices[a+4]=n.y;
            vertices[a+5]=n.z;
            vertices[a+6]=grass.r;
            vertices[a+7]=grass.g;
            vertices[a+8]=grass.b;
            vertices[a+9]=grass.a;
        }
        int at=0;
        for (int row=0;row<deep-1;row++) for (int col=0;col<wide-1;col++) {
            int v=row*wide+col;
            indices[at++]=(short)v;
            indices[at++]=(short)(v+1);
            indices[at++]=(short)(v+wide);
            indices[at++]=(short)(v+1);
            indices[at++]=(short)(v+wide+1);
            indices[at++]=(short)(v+wide);
        }
        var mesh=new Mesh(true,count,indices.length,VertexAttribute.Position(),VertexAttribute.Normal(),VertexAttribute.ColorUnpacked());
        mesh.setVertices(vertices).setIndices(indices);
        var builder=new ModelBuilder();
        builder.begin();
        builder.part("creator-yard-grade",mesh,GL20.GL_TRIANGLES,Daylight.matte("ffffff"));
        return builder.end();
    }

    private static float pathX(float z) {
        return 2.85f+1.64f*MathUtils.sin((z-2)*.24f)+.046f*Math.max(0,-z-13);
    }
    private static float pathWidth(float z) { return .65f+.12f*MathUtils.cos(z*.62f); }

    private static float groundY(float x,float z) {
        float rise=MathUtils.clamp((-z-2)/13,0,1);
        float hills=rise*(.42f+.66f*MathUtils.sin(x*.17f+z*.131f)+.83f*MathUtils.cos(z*.16f-x*.21f));
        float near=.19f*MathUtils.sin(x*.92f-z*.51f)*MathUtils.clamp((Math.abs(x)-1.8f)*.62f,0,1);
        return GRADE+hills+near;
    }

    private void rooted(ModelCache cache,String key,float x,float z,float yaw,float scale) {
        add(cache,key,null,x,groundY(x,z)-.028f,z,yaw,scale);
    }

    private void prop(String key,float x,float y,float z,float yaw,float scale) {
        add(lit,key,null,x,y,z,yaw,scale);
    }

    private void add(ModelCache cache,String key,String node,float x,float y,float z,float yaw,float scale) {
        var asset=assets.computeIfAbsent(key,id->new GLBLoader().load(id.contains("/")
            ?Gdx.files.classpath(id+".glb"):Gdx.files.absolute(library.resolve(id+".glb").toAbsolutePath().toString())));
        var instance=node==null?new ModelInstance(asset.scene.model):new ModelInstance(asset.scene.model,node);
        instance.transform.setToTranslation(x,y,z).rotate(Vector3.Y,yaw).scale(scale,scale,scale);
        cache.add(instance);
    }

    /** Far foliage is rendered in color, outside the local shadow map. */
    void shadows(Daylight light) {
        var providers=light.renderer().getRenderableProviders();
        providers.removeValue(backdrop,true);
        light.renderer().renderShadows();
        providers.add(backdrop);
    }

    @Override public void close() {
        lit.dispose();
        backdrop.dispose();
        ground.dispose();
        assets.values().forEach(SceneAsset::dispose);
    }
}
