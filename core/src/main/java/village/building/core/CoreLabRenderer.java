package village.building.core;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.graphics.g3d.environment.DirectionalLight;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.FloatArray;
import net.mgsx.gltf.loaders.glb.GLBLoader;
import net.mgsx.gltf.scene3d.attributes.PBRColorAttribute;
import net.mgsx.gltf.scene3d.scene.Scene;
import net.mgsx.gltf.scene3d.scene.SceneAsset;
import net.mgsx.gltf.scene3d.scene.SceneManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static village.building.core.BuildingStandard.mm;
import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;
import static village.building.core.CoreSurfaces.*;

final class CoreLabRenderer implements AutoCloseable {
    private static final String VERTEX="""
        attribute vec3 a_position;
        attribute vec3 a_normal;
        attribute vec3 a_color;
        attribute float a_facade;
        uniform mat4 u_camera;
        varying vec3 v_world;
        varying vec3 v_normal;
        varying vec3 v_color;
        varying float v_facade;
        void main() {
            v_world=a_position; v_normal=a_normal; v_color=a_color; v_facade=a_facade;
            gl_Position=u_camera*vec4(a_position,1.0);
        }
        """;
    private static final String FRAGMENT="""
        #ifdef GL_ES
        precision mediump float;
        #endif
        varying vec3 v_world;
        varying vec3 v_normal;
        varying vec3 v_color;
        varying float v_facade;
        uniform int u_layers;
        uniform float u_clip;
        uniform float u_alpha;
        uniform float u_elevation;
        uniform vec4 u_facade[8];
        uniform vec4 u_pattern[8];
        uniform vec3 u_color[8];
        uniform vec4 u_width[8];
        void main() {
            if(v_world.y>u_clip) discard;
            vec3 color=v_color;
            if(v_facade>0.5) {
                for(int i=0;i<8;i++) {
                    if(i>=u_layers) break;
                    vec4 f=u_facade[i]; vec4 p=u_pattern[i];
                    float component=f.x>0.5?v_normal.z:v_normal.x;
                    float plane=f.x>0.5?v_world.z:v_world.x;
                    float u=f.x>0.5?v_world.x:v_world.z;
                    float coord=(u*f.w-(v_world.y-u_elevation)*p.x)-p.y;
                    float ink=mod(coord,p.z);
                    if(component*f.z>0.9 && abs(plane-f.y)<0.02 && coord>=0.0 && coord<p.z*p.w && ink<u_width[i].x) {
                        color=u_color[i];
                    }
                }
            }
            vec3 n=normalize(v_normal);
            float light=max(0.0,dot(n,normalize(vec3(-0.45,0.82,-0.52))));
            float skylight=max(0.0,n.y);
            gl_FragColor=vec4(color*(0.66+0.29*light+0.08*skylight),u_alpha);
        }
        """;
    private record Entry(List<Face> faces,List<Paint> finishes,Mesh mesh,BoundingBox bounds,int triangles) {}

    private final BuildingStandard standard;
    private final ShaderProgram shader;
    private final SceneManager nativeRenderer=new SceneManager();
    private final Map<Tile,Entry> cache=new HashMap<>();
    private final List<Scene> inserts=new ArrayList<>();
    private SceneAsset asset;
    private Mesh site,preview;
    private final boolean outdoor;
    private CoreGeometry.Ground ground;
    private int triangles,visible,uploads;
    private long vertexBytes;
    private final float[] planes=new float[32],patterns=new float[32],colors=new float[24];
    private int layers;
    private float elevation;

    CoreLabRenderer(BuildingStandard standard,Camera camera) { this(standard,camera,false); }

    CoreLabRenderer(BuildingStandard standard,Camera camera,boolean outdoor) {
        this.standard=standard;
        this.outdoor=outdoor;
        shader=new ShaderProgram(VERTEX,FRAGMENT);
        if(!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        nativeRenderer.setCamera(camera);
        nativeRenderer.environment.set(ColorAttribute.createAmbientLight(.67f,.69f,.72f,1));
        nativeRenderer.environment.add(new DirectionalLight().set(.9f,.93f,1,-.45f,-.82f,.52f));
    }

    private final float[] widths=new float[32];

    void rebuild(Blueprint p,World world) { rebuild(p, world, true); }

    void rebuild(Blueprint p,World world,boolean technical) {
        uploads=0;
        if(ground!=world.ground()) {
            ground=world.ground();
            if(site!=null) site.dispose();
            site=createSite();
        }
        if(!technical) return;
        Map<Tile,List<Face>> zones=build(standard,p,world);
        cache.entrySet().removeIf(item->{
            if(zones.containsKey(item.getKey())) return false;
            item.getValue().mesh.dispose();return true;
        });
        zones.forEach((key,faces)->{
            List<Paint> paints=faces.stream().map(face->p.paint().get(face.owner()+":"+face.slot())).toList();
            var old=cache.get(key);
            if(old!=null && old.faces.equals(faces) && old.finishes.equals(paints)) return;
            if(old!=null) old.mesh.dispose();
            FloatArray data=new FloatArray();
            BoundingBox bounds=new BoundingBox().inf();
            for(int i=0;i<faces.size();i++) {
                Face face=faces.get(i);
                Paint paint=paints.get(i);
                Color color=paint==null?defaultColor(face.slot()):Color.valueOf(paint.rgb());
                List<V> polygon=face.vertices();
                for(int j=1;j<polygon.size()-1;j++) {
                    add(data,polygon.getFirst(),face.normal(),color,face.slot()==Slot.EXTERIOR);
                    add(data,polygon.get(j),face.normal(),color,face.slot()==Slot.EXTERIOR);
                    add(data,polygon.get(j+1),face.normal(),color,face.slot()==Slot.EXTERIOR);
                }
                for(V v:polygon) bounds.ext((float)v.x(),(float)v.y(),(float)v.z());
            }
            if(data.size==0) return;
            cache.put(key,new Entry(faces,paints,mesh(data),bounds,data.size/30));
            uploads++;
        });
        vertexBytes=cache.values().stream().mapToLong(e->e.triangles*3L*10*4).sum();
        layers=p.graphics().size();
        elevation=(float)mm(p.elevationMm());
        for(int i=0;i<layers;i++) {
            Bands b=p.graphics().get(i);
            double angle=Math.toRadians(b.angleDegrees());
            float base=standard.outerMm()*.0005f*b.side();
            float[] facade={b.xAxis()?1:0,(float)standard.m(b.planeTick())+base,b.side(),(float)Math.cos(angle)};
            float[] pattern={(float)Math.sin(angle),(float)mm(b.phaseMm()),(float)mm(b.periodMm()),b.count()};
            Color color=Color.valueOf(b.rgb());
            System.arraycopy(facade,0,planes,i*4,4);
            System.arraycopy(pattern,0,patterns,i*4,4);
            widths[i*4]=(float)mm(b.widthMm());
            colors[i*3]=color.r;colors[i*3+1]=color.g;colors[i*3+2]=color.b;
        }
        nativeParts(p,world);
    }

    private void nativeParts(Blueprint p,World world) {
        inserts.forEach(nativeRenderer::removeScene);inserts.clear();
        for(Insert insert:p.all(Insert.class)) {
            if(!insert.asset().equals(ArtContract.WINDOW_ASSET)) continue;
            for(Portal portal:world.portals()) {
                if(!portal.opening().id().equals(insert.opening())) continue;
                if(asset==null) asset=new GLBLoader().load(Gdx.files.classpath(ArtContract.WINDOW_RESOURCE));
                var model=new ModelInstance(asset.scene.model,ArtContract.WINDOW_NODE,true,false,false);
                var bounds=model.calculateBoundingBox(new BoundingBox());
                float w=bounds.getWidth();
                if(w<=0) throw new IllegalStateException("Missing native GLB window mesh");
                var mount=ArtContract.opening(portal);
                float scale=(float)mount.width()/w;
                V v=mount.origin();
                float inset=(float)(mount.height()-bounds.getHeight()*scale)*.5f;
                model.transform.setToTranslation((float)v.x(),(float)v.y()+inset,(float)v.z())
                    .rotate(Vector3.Y,portal.alongX()?0:-90).scale(scale,scale,scale)
                    .translate(-bounds.min.x,-bounds.min.y,-(bounds.min.z+bounds.max.z)/2);
                for(var material:model.materials) {
                    Slot slot=material.id.equals("glass")?Slot.GLASS:Slot.FRAME;
                    Paint paint=p.paint().get(insert.id()+":"+slot);
                    if(paint!=null) {
                        Color tint=Color.valueOf(paint.rgb());
                        var original=(PBRColorAttribute)material.get(PBRColorAttribute.BaseColorFactor);
                        if(original!=null) tint.a=original.color.a;
                        material.set(PBRColorAttribute.createBaseColorFactor(tint));
                    }
                }
                Scene scene=new Scene(model);
                inserts.add(scene);nativeRenderer.addScene(scene,false);
            }
        }
    }

    private static Color defaultColor(Slot slot) {
        return switch(slot) {
            case EXTERIOR -> Color.valueOf("b1bac1");
            case INTERIOR -> Color.valueOf("c8c9c4");
            case REVEAL -> Color.valueOf("85939d");
            case END -> Color.valueOf("9da9b3");
            case FLOOR -> Color.valueOf("91a6b0");
            case CEILING -> Color.valueOf("bdc1bb");
            case FOUNDATION -> Color.valueOf("777b83");
            case ROOF -> Color.valueOf("465462");
            case GLASS -> Color.valueOf("648b9c");
            default -> Color.valueOf("6c858c");
        };
    }

    void draw(Camera camera,float clip) { draw(camera, clip, true); }

    void draw(Camera camera,float clip,boolean technical) { draw(camera,clip,technical,true); }

    void draw(Camera camera,float clip,boolean technical,boolean drawSite) {
        triangles=0;visible=0;
        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glEnable(GL20.GL_CULL_FACE);
        Gdx.gl.glCullFace(GL20.GL_BACK);
        Gdx.gl.glDepthMask(true);
        shader.bind();
        shader.setUniformMatrix("u_camera",camera.combined);
        shader.setUniformi("u_layers",layers);
        shader.setUniformf("u_clip",clip);
        shader.setUniformf("u_alpha",1);
        shader.setUniformf("u_elevation",elevation);
        if(layers>0) {
            shader.setUniform4fv("u_facade[0]",planes,0,32);
            shader.setUniform4fv("u_pattern[0]",patterns,0,32);
            shader.setUniform4fv("u_width[0]",widths,0,32);
            shader.setUniform3fv("u_color[0]",colors,0,24);
        }
        if(drawSite) site.render(shader,GL20.GL_TRIANGLES);
        if(!technical) {
            Gdx.gl.glDisable(GL20.GL_CULL_FACE);
            return;
        }
        for(Entry entry:cache.values()) {
            if(entry.bounds.min.y>clip || !camera.frustum.boundsInFrustum(entry.bounds)) continue;
            entry.mesh.render(shader,GL20.GL_TRIANGLES);
            triangles+=entry.triangles;visible++;
        }
        if(!inserts.isEmpty()) {
            nativeRenderer.setCamera(camera);
            nativeRenderer.update(0);
            nativeRenderer.renderColors();
        }
        Gdx.gl.glDisable(GL20.GL_CULL_FACE);
    }

    void markPreview(PlayConstruction.Preview pending,Blueprint plan,World world) {
        if(preview!=null) {preview.dispose();preview=null;}
        if(pending==null || pending.snap()==null) return;
        Color tint=pending.allowed()?Color.valueOf("55e4b7"):Color.valueOf("ff645a");
        var data=new FloatArray();
        var bodies=new ArrayList<>(pending.bodies());
        Portal fit=pending.fixture();
        if(fit!=null) {
            bodies.add(new Body("ghost-fixture",Function.GLASS,fit.hall(.014,.028),false));
        }
        var geometry=new World(bodies,pending.planes(),pending.panels(),List.of(),List.of(),List.of(),world.floors(),Map.of(),world.ground());
        var choice=pending.proposal()==null?plan:pending.proposal().candidate();
        for(var tile:build(standard,choice,geometry).values()) for(Face f:tile) {
            List<V> v=f.vertices();
            for(int j=1;j<v.size()-1;j++) {
                add(data,v.getFirst(),f.normal(),tint,false);
                add(data,v.get(j),f.normal(),tint,false);
                add(data,v.get(j+1),f.normal(),tint,false);
            }
        }
        if(data.size>0) preview=mesh(data);
    }

    void drawPreview(Camera camera) {
        if(preview==null) return;
        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glEnable(GL20.GL_CULL_FACE);
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA);
        Gdx.gl.glDepthFunc(GL20.GL_LEQUAL);
        Gdx.gl.glEnable(GL20.GL_POLYGON_OFFSET_FILL);
        Gdx.gl.glPolygonOffset(-1,-1);
        Gdx.gl.glDepthMask(false);
        shader.bind();
        shader.setUniformMatrix("u_camera",camera.combined);
        shader.setUniformf("u_clip",10000);
        shader.setUniformi("u_layers",0);
        shader.setUniformf("u_alpha",.57f);
        preview.render(shader,GL20.GL_TRIANGLES);
        Gdx.gl.glDepthMask(true);
        Gdx.gl.glDepthFunc(GL20.GL_LESS);
        Gdx.gl.glDisable(GL20.GL_POLYGON_OFFSET_FILL);
        Gdx.gl.glDisable(GL20.GL_CULL_FACE);
    }

    int triangles() { return triangles; }
    int visible() { return visible; }
    int uploads() { return uploads; }
    long vertexBytes() { return vertexBytes; }

    private Mesh createSite() {
        FloatArray data=new FloatArray();
        for(int z=-24;z<33;z++) for(int x=-26;x<34;x++) {
            boolean even=((x+z)&1)==0;
            var c=outdoor?(even?Color.valueOf("96ab82"):Color.valueOf("93a880"))
                :(even?Color.valueOf("c4cbd0"):Color.valueOf("bdc6cc"));
            V a=new V(x,ground.height(x,z),z),b=new V(x,ground.height(x,z+1),z+1);
            V q=new V(x+1,ground.height(x+1,z+1),z+1),r=new V(x+1,ground.height(x+1,z),z);
            V n=new V(a.y()-r.y(),1,a.y()-b.y());
            for(V point:List.of(a,b,q,a,q,r)) add(data,point,n,c,false);
        }
        return mesh(data);
    }

    private static void add(FloatArray a,V p,V n,Color c,boolean facade) {
        a.add((float)p.x(),(float)p.y(),(float)p.z());
        a.add((float)n.x(),(float)n.y(),(float)n.z());
        a.add(c.r,c.g,c.b);a.add(facade?1:0);
    }

    private static Mesh mesh(FloatArray data) {
        var mesh=new Mesh(true,data.size/10,0,VertexAttribute.Position(),VertexAttribute.Normal(),
            new VertexAttribute(Usage.ColorUnpacked,3,"a_color"),new VertexAttribute(Usage.Generic,1,"a_facade"));
        mesh.setVertices(data.items,0,data.size);return mesh;
    }

    @Override public void close() {
        cache.values().forEach(e->e.mesh.dispose());
        if(site!=null) site.dispose();
        if(preview!=null) preview.dispose();
        shader.dispose();
        nativeRenderer.dispose();
        if(asset!=null) asset.dispose();
    }
}
