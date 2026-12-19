package village.character;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import village.character.CharacterAppearance.Slot;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.ScreenUtils;
import net.mgsx.gltf.scene3d.attributes.PBRFloatAttribute;
import village.dev.FrameCapture;
import village.dev.FrameMetrics;
import village.dev.LabHud;
import village.render.Daylight;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.badlogic.gdx.Input.Keys.*;

public final class CharacterCustomizationLab extends ApplicationAdapter {
    private static final String[] CLIPS = {"Idle","Walk","Run","Jump","Interact","Wave"};
    private static final String[] FILE_TAGS = {"country-driver","town-gentleman","garden-regular"};
    private static final Color BG = Color.valueOf("b3c2c3");
    private static final Color INK = Color.valueOf("1d2c31");
    private static final Color ACCENT = Color.valueOf("bfe2ca");
    private static final int WARMUP = 90, SAMPLES = 180;

    private record Shot(String name, int outfit, float azimuth, float elevation,
                        float height, float distance, String clip, float progress) {}

    private final Path capture;
    private final Matrix4 screen = new Matrix4();
    private final Vector3 center = new Vector3();
    private final CharacterWardrobe.Actor[] actors = new CharacterWardrobe.Actor[3];
    private CharacterWardrobe wardrobe;
    private Slot slot = Slot.HAT;
    private Daylight light;
    private PerspectiveCamera camera;
    private Model ground;
    private final List<Model> stands = new ArrayList<>();
    private final List<ModelInstance> pedestals = new ArrayList<>();
    private ShapeRenderer shapes;
    private SpriteBatch batch;
    private BitmapFont font;
    private FrameMetrics frames;
    private boolean focused, paused, takeShot, caseMeasured;
    private int selected, clip, frame, shotIndex;
    private List<Shot> shots = List.of();
    private Shot shot;
    private float azimuth = 8, elevation = 7, targetHeight = .91f, distance = 5.2f;

    public CharacterCustomizationLab(Path capture) { this.capture=capture; }

    @Override public void create() {
        camera=new PerspectiveCamera(38,Gdx.graphics.getWidth(),Gdx.graphics.getHeight());
        camera.near=.04f;
        camera.far=80;
        light=new Daylight(camera,2048,8);
        light.preset(true);
        var sun=light.sun();
        sun.set(new Color(1f, .94f, .86f, 1),-.36f,-.89f,-.34f);
        sun.intensity=2.06f;
        sun.updateColor();
        sun.setCenter(0,.82f,0);
        light.renderer().environment.set(new PBRFloatAttribute(PBRFloatAttribute.ShadowBias,.0027f));
        ground=new ModelBuilder().createBox(80,.12f,80, Daylight.matte("b1c6c2"), Usage.Position|Usage.Normal);
        var platform=new ModelInstance(ground);
        platform.transform.setToTranslation(0,-.116f,0);
        light.renderer().getRenderableProviders().add(platform);
        wardrobe=new CharacterWardrobe();
        String[] plinths={"81b4ac","a1adb5","abb785"};
        for(int i=0;i<actors.length;i++) {
            actors[i]=wardrobe.actor(i,(i-1)*1.94f);
            var model=new ModelBuilder().createCylinder(1.57f,.061f,1.52f,64,
                Daylight.matte(plinths[i]),Usage.Position|Usage.Normal);
            stands.add(model);
            var stand=new ModelInstance(model);
            stand.transform.setToTranslation(actors[i].x,-.049f,0);
            pedestals.add(stand);
        }
        showActors();
        for(var actor:actors) actor.update(0);
        shapes=new ShapeRenderer();
        batch=new SpriteBatch();
        font=LabHud.font();
        frames=new FrameMetrics(SAMPLES);
        if(capture!=null) {
            for(var actor:actors) wardrobe.validate(actor);
            verifyMotion();
            shots=buildShots();
            apply(shots.getFirst());
        } else {
            Gdx.input.setInputProcessor(new InputAdapter() {
                @Override public boolean scrolled(float x,float y) {
                    zoom(y*.105f);
                    return true;
                }
            });
        }
        System.out.printf("Character Customization Lab | %s | %dx%d%n",
            Gdx.graphics.getGLVersion().getRendererString(),Gdx.graphics.getBackBufferWidth(),Gdx.graphics.getBackBufferHeight());
    }

    private void verifyMotion() {
        int samples=0;
        for (String motion:CLIPS) {
            for (var actor:actors) actor.animation(motion,true);
            int steps=MathUtils.ceil(actors[0].duration()*30);
            for(int step=0;step<steps;step++) for(var actor:actors) {
                actor.update(1f/30);
                actor.verifyGarmentPose();
                samples++;
            }
        }
        System.out.printf("Verified %d animated wardrobe poses across %d clips%n",samples,CLIPS.length);
    }

    private List<Shot> buildShots() {
        var list=new ArrayList<Shot>();
        list.add(new Shot("lineup", -1, 0, 7,.91f,5.2f,"Idle",.04f));
        for(int i=0;i<FILE_TAGS.length;i++) {
            String tag=FILE_TAGS[i];
            list.add(new Shot(tag+"-front",i,0,5,.92f,3.55f,"Idle",.09f));
            list.add(new Shot(tag+"-side",i,90,4,.93f,3.60f,"Idle",.09f));
            list.add(new Shot(tag+"-rear",i,180,4,.93f,3.60f,"Idle",.09f));
            list.add(new Shot(tag+"-face",i,11,2,1.415f,1.51f,"Idle",.09f));
            list.add(new Shot(tag+"-shoes",i,19,10,.134f,1.30f,"Idle",.09f));
            list.add(new Shot(tag+"-top",i,26,10,.88f,1.59f,"Idle",.09f));
            list.add(new Shot(tag+"-cuffs",i,40,9,.315f,1.50f,"Idle",.09f));
            list.add(new Shot(tag+"-shoulders-rear",i,151,18,1.01f,1.62f,"Idle",.09f));
            list.add(new Shot(tag+"-hem-low",i,31,-13,.60f,1.67f,"Idle",.09f));
            list.add(new Shot(tag+"-footwear-side",i,104,10,.165f,1.52f,"Idle",.09f));
        }
        float[] progress={.49f,.31f,.20f,.39f,.48f,.38f};
        for(int i=0;i<CLIPS.length;i++) {
            String c=CLIPS[i];
            list.add(new Shot("animation-"+c.toLowerCase(Locale.ROOT),-1,12,8,c.equals("Jump")?1.12f:.91f,
                5.25f,c,progress[i]));
        }
        for(int outfit=0;outfit<FILE_TAGS.length;outfit++) {
            for(int i=1;i<CLIPS.length;i++) {
                String c=CLIPS[i];
                String prefix=FILE_TAGS[outfit]+"-"+c.toLowerCase(Locale.ROOT);
                boolean jump=c.equals("Jump");
                list.add(new Shot(prefix+"-front",outfit,21,6,jump?1.17f:.88f,3.25f,c,progress[i]));
                list.add(new Shot(prefix+"-side",outfit,107,6,jump?1.04f:.88f,3.25f,c,jump?.58f:.73f));
            }
        }
        return List.copyOf(list);
    }

    private void apply(Shot next) {
        shot=next;
        focused=next.outfit()>=0;
        selected=Math.max(0,next.outfit());
        showActors();
        azimuth=next.azimuth();
        elevation=next.elevation();
        targetHeight=next.height();
        distance=next.distance();
        for(var actor:actors) {
            actor.animation(next.clip(),true);
            actor.update(actor.duration()*next.progress());
            actor.verifyGarmentPose();
        }
    }

    private void showActors() {
        var providers=light.renderer().getRenderableProviders();
        for(var actor:actors) providers.removeValue(actor,true);
        for(var pedestal:pedestals) providers.removeValue(pedestal,true);
        for(int i=0;i<actors.length;i++) if(!focused || i==selected) {
            providers.add(actors[i]);
            providers.add(pedestals.get(i));
        }
    }

    private void input(float seconds) {
        var in=Gdx.input;
        if(in.isKeyJustPressed(ESCAPE)) {Gdx.app.exit();return;}
        for(int i=0;i<actors.length;i++) if(in.isKeyJustPressed(NUM_1+i)) {
            selected=i;
            if(focused) showActors();
        }
        if(in.isButtonPressed(Input.Buttons.LEFT) || in.isButtonPressed(Input.Buttons.RIGHT)) {
            azimuth-=in.getDeltaX()*.36f;
            elevation+=in.getDeltaY()*.31f;
        }
        if(in.isKeyPressed(Q)) azimuth+=78*seconds;
        if(in.isKeyPressed(E)) azimuth-=78*seconds;
        elevation=MathUtils.clamp(elevation,-12,65);
        if(in.isKeyPressed(Z)) zoom(-seconds);
        if(in.isKeyPressed(X)) zoom(seconds);
        if(in.isKeyJustPressed(V)) focus(!focused);
        if(in.isKeyJustPressed(F1)) cameraPreset(0,5,.92f,3.5f);
        if(in.isKeyJustPressed(F2)) cameraPreset(90,4,.92f,3.5f);
        if(in.isKeyJustPressed(F3)) cameraPreset(180,4,.92f,3.5f);
        if(in.isKeyJustPressed(F4)) cameraPreset(11,2,1.415f,1.51f);
        if(in.isKeyJustPressed(F5)) cameraPreset(19,10,.134f,1.30f);
        if(in.isKeyJustPressed(F6)) cameraPreset(26,10,.88f,1.59f);
        if(in.isKeyJustPressed(TAB)) {
            var slots=Slot.values();
            slot=slots[Math.floorMod(slot.ordinal()+(in.isKeyPressed(SHIFT_LEFT)?-1:1),slots.length)];
        }
        if(in.isKeyJustPressed(LEFT)) actors[selected].cycle(slot,-1);
        if(in.isKeyJustPressed(RIGHT)) actors[selected].cycle(slot,1);
        if(in.isKeyJustPressed(UP)) actors[selected].cycleColor(slot,1);
        if(in.isKeyJustPressed(DOWN)) actors[selected].cycleColor(slot,-1);
        if(in.isKeyJustPressed(SPACE)) {
            clip=(clip+1)%CLIPS.length;
            for(var actor:actors) actor.animation(CLIPS[clip],true);
        }
        if(in.isKeyJustPressed(P)) paused=!paused;
        if(in.isKeyJustPressed(R)) actors[selected].restore();
        if(in.isKeyJustPressed(F12)) takeShot=true;
    }

    private void focus(boolean value) {
        focused=value;
        targetHeight=.91f;
        distance=focused?3.5f:5.2f;
        showActors();
    }

    private void cameraPreset(float a,float e,float h,float d) {
        focused=true;
        showActors();
        azimuth=a;
        elevation=e;
        targetHeight=h;
        distance=d;
    }

    private void zoom(float delta) {
        distance=MathUtils.clamp(distance*(1+delta),.72f,11.5f);
    }

    private void moveCamera() {
        center.set(focused?actors[selected].x:0,targetHeight,0);
        float horizontal=distance*MathUtils.cosDeg(elevation);
        camera.position.set(center).add(horizontal*MathUtils.sinDeg(azimuth),distance*MathUtils.sinDeg(elevation),
            horizontal*MathUtils.cosDeg(azimuth));
        camera.up.set(Vector3.Y);
        camera.lookAt(center);
        camera.update();
    }

    @Override public void resize(int width,int height) {
        if(camera==null || width<=0 || height<=0) return;
        camera.viewportWidth=width;
        camera.viewportHeight=height;
        camera.update();
    }

    @Override public void render() {
        long start=System.nanoTime();
        frames.startFrame();
        float elapsed=Math.min(.05f,Gdx.graphics.getDeltaTime());
        if(capture==null) input(elapsed);
        moveCamera();
        float dt=capture!=null?(caseMeasured?1f/60:0):(paused?0:elapsed);
        for(var actor:actors) actor.update(dt);
        light.renderer().update(dt);
        light.renderer().renderShadows();
        ScreenUtils.clear(BG,true);
        light.renderer().renderColors();
        drawInterface();
        if(capture!=null) {
            Gdx.gl.glFinish();
            automated(start);
        } else if(takeShot) {
            FrameCapture.save(Path.of("game/captures/character-customization/manual-"+System.currentTimeMillis()+".png"));
            takeShot=false;
        }
    }

    private void drawInterface() {
        var layout = LabHud.current();
        float w = layout.width(), h = layout.height();
        layout.project(screen);
        shapes.setProjectionMatrix(screen);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(INK);
        shapes.rect(20,h-70,368,50);
        if(capture==null) shapes.rect(21,21,Math.min(w-42,1006),69);
        shapes.end();
        batch.setProjectionMatrix(screen);
        batch.begin();
        font.setColor(ACCENT);
        font.draw(batch,"VILLAGE  /  CHARACTER CUSTOMIZATION LAB",30,h-30);
        font.setColor(Color.WHITE);
        String description=focused?CharacterWardrobe.PRESETS[selected].title():"Country driver  /  Town gentleman  /  Garden regular";
        if(capture!=null && shot!=null && !shot.clip().equals("Idle")) description=shot.clip()+"  /  "+description;
        font.draw(batch,description,30,h-49);
        if(capture==null) {
            var actor=actors[selected];
            font.draw(batch, "1–3 Select   V Lineup / focus   Drag orbit   Wheel zoom   F1–F6 Views   Esc Exit",31,79);
            font.draw(batch, "Tab Slot   Left/Right Item   Up/Down Colour   Space Clip   P Pause   R Restore   F12 Capture",31,60);
            font.setColor(ACCENT);
            font.draw(batch, CharacterWardrobe.PRESETS[selected].title()+"   |   "+slot.label+"  "+actor.label(slot)
                +(actor.canTint(slot)?"  /  "+actor.finish(slot).name():"")+"   |   "+CLIPS[clip]+(paused?"  /  paused":""),31,42);
        }
        batch.end();
    }

    private void automated(long start) {
        if(!caseMeasured) {
            if(++frame<3) return;
            FrameCapture.save(capture.resolve(shot.name()+".png"));
            frame=0;
            if(++shotIndex<shots.size()) apply(shots.get(shotIndex));
            else {
                caseMeasured=true;
                apply(new Shot("benchmark",-1,7,6,.94f,5.2f,"Run",.11f));
            }
            return;
        }
        if(++frame<=WARMUP || !frames.addFrame((System.nanoTime()-start)/1e6)) return;
        var sample=frames.summary();
        int registered=0;
        for(var actor:actors) registered+=actor.triangles();
        String text=String.format(Locale.ROOT,
            "renderer,width,height,samples,mean_ms,p95_ms,fps,min_draw_calls,max_draw_calls,registered_triangles,submitted_indices%n%s,%d,%d,%d,%.4f,%.4f,%.2f,%d,%d,%d,%d%n",
            Gdx.graphics.getGLVersion().getRendererString(),Gdx.graphics.getBackBufferWidth(),Gdx.graphics.getBackBufferHeight(),
            SAMPLES,sample.meanMs(),sample.p95Ms(),1000/sample.meanMs(),sample.minimumDraws(),sample.maximumDraws(),
            registered,frames.submittedVertices());
        try { Files.writeString(capture.resolve("performance.csv"),text); }
        catch(IOException e) { throw new UncheckedIOException(e); }
        System.out.print(text);
        Gdx.app.exit();
    }

    @Override public void dispose() {
        if(frames!=null) frames.close();
        if(font!=null) font.dispose();
        if(batch!=null) batch.dispose();
        if(shapes!=null) shapes.dispose();
        if(light!=null) light.close();
        if(wardrobe!=null) wardrobe.close();
        if(ground!=null) ground.dispose();
        stands.forEach(Model::dispose);
    }
}
