package village.character;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.graphics.g3d.environment.DirectionalLight;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.utils.ScreenUtils;
import net.mgsx.gltf.scene3d.attributes.PBRFloatAttribute;
import net.mgsx.gltf.scene3d.attributes.FogAttribute;
import village.dev.FrameCapture;
import village.render.Daylight;
import village.render.SkyBackdrop;

import java.io.IOException;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;

import static village.character.CharacterAppearance.*;
import static village.character.CreatorText.tr;

/** Standalone onboarding scene. The confirmed profile is ready for an application-level handoff. */
public final class CharacterCreator extends ApplicationAdapter {
    private static final String[] TINTS={"3e536a","516341","815443","49719b","645473","9d6652","6b5142","82945d"};
    private final Path models, capture, profile;
    private final Consumer<CharacterAppearance> complete;
    private final Random random;
    private CreatorCamera camera;
    private final CharacterAppearance defaults=CharacterWardrobe.appearance(0);
    private final CreatorHistory history=new CreatorHistory(defaults);
    private CreatorUi ui;
    private CreatorYard yard;
    private CharacterWardrobe wardrobe;
    private CharacterWardrobe.Actor actor;
    private CreatorEyes eyes;
    private CreatorThumbnails thumbnails;
    private SkyBackdrop sky;
    private Daylight light;
    private CreatorReplay replay;
    private CharacterAppearance applied;
    private boolean fitFace=true,confirmed,turn;
    private int pointerX,pointerY;
    private float idleTime,messageTime;
    private String message="",clip="Idle";

    public CharacterCreator(Path models, Path capture) {
        this(models,capture,capture==null?Path.of("game/saves/character/profile.json"):capture.resolve("playtest/profile.json"),
            appearance->{});
    }

    public CharacterCreator(Path models,Path capture,Path profile,Consumer<CharacterAppearance> complete) {
        this.models=models;
        this.capture=capture;
        this.profile=profile;
        this.complete=complete;
        random=capture==null?new Random():new Random(73_086);
    }

    @Override public void create() {
        camera=new CreatorCamera();
        light=new Daylight(camera.view,1536,7.4f);
        light.sun().set(Color.valueOf("fff2d6"),.55f,-.71f,-.39f);
        light.sun().intensity=1.74f;
        light.sun().updateColor();
        light.sun().setCenter(0,.52f,-.88f);
        var environment=light.renderer().environment;
        environment.set(ColorAttribute.createAmbientLight(.40f,.48f,.57f,1));
        environment.set(new ColorAttribute(ColorAttribute.Fog,Color.valueOf("a5beb4")));
        environment.set(FogAttribute.createFog(17,58,1.26f));
        environment.set(new PBRFloatAttribute(PBRFloatAttribute.ShadowBias,.0031f));
        environment.add(new DirectionalLight().set(new Color(.49f,.455f,.33f,1),-.50f,-.42f,.73f));
        sky=new SkyBackdrop();
        yard=new CreatorYard(models,light);
        wardrobe=new CharacterWardrobe(true);
        actor=wardrobe.actor(0,0);
        light.renderer().getRenderableProviders().add(actor);
        eyes=new CreatorEyes(actor.editableBody());
        thumbnails=new CreatorThumbnails(wardrobe,light.renderer().environment);
        ui=new CreatorUi(this,wardrobe,thumbnails);
        resize(Gdx.graphics.getWidth(),Gdx.graphics.getHeight());
        Gdx.input.setInputProcessor(new Controls());
        if (capture!=null) replay=new CreatorReplay(this,ui,capture,profile);
    }

    CharacterAppearance current() { return history.value(); }
    boolean canUndo() { return history.canUndo(); }
    boolean canRedo() { return history.canRedo(); }
    boolean confirmed() { return confirmed; }
    String clip() { return clip; }
    float clipDuration() { return actor.duration(); }
    String message() { return messageTime>0?message:""; }
    boolean faceView() { return ui.isFace() && fitFace; }
    void toggleFraming() { fitFace=!fitFace; camera.resetZoom(); }

    void categoryChanged() {
        fitFace=true;
        camera.resetZoom();
        clip("Idle");
    }

    void clip(String name) {
        clip=name;
        actor.animation(name,true);
        idleTime=0;
        if ("Idle".equals(name) && faceView()) actor.update(.17f);
    }

    void begin() { history.begin(); }
    void end() { history.commit(); }
    void undo() { history.undo(); }
    void redo() { history.redo(); }
    void slider(Measure key,float value) { history.preview(current().with(key,value)); }
    void eyeColor(String hex) { history.choose(current().withEyes(hex)); }
    void reset(Category category) { history.choose(current().reset(category,defaults)); }
    void resetAll() { history.choose(defaults); }

    void item(Slot slot,CharacterWardrobe.Part part) {
        var current=current().get(slot);
        String id=part==null?"":part.id();
        if (current.id().equals(id)) return;
        var choice=new Garment(id,current.color(),current.trim());
        if (part!=null) {
            for (int i=0;i<CharacterWardrobe.PRESETS.length;i++) {
                var ready=CharacterWardrobe.appearance(i).get(slot);
                if (ready.id().equals(id)) {
                    choice=ready;
                    break;
                }
            }
        }
        history.choose(current().with(slot,choice));
    }

    void itemColor(Slot slot,String hex,boolean trim) {
        var old=current().get(slot);
        history.choose(current().with(slot,new Garment(old.id(),trim?old.color():hex,trim?hex:old.trim())));
    }

    void randomize(boolean wild) {
        var values=new EnumMap<Measure,Float>(Measure.class);
        for (var m:Measure.values()) {
            float magnitude=wild?(random.nextBoolean()?.90f:.67f):.45f;
            values.put(m,Math.round((random.nextFloat()*2-1)*magnitude*100)/100f);
        }
        if (wild) {
            values.put(Measure.BELLY,.99f);
            values.put(Measure.NOSE_SIZE,.96f);
            values.put(Measure.EYE_LEFT,.91f);
            values.put(Measure.EYE_RIGHT,-.84f);
            values.put(Measure.MOUSTACHE_SIZE,.93f);
            values.put(Measure.LEG_LENGTH,-.72f);
            values.put(Measure.EAR_SIZE,.95f);
        }
        var outfit=new EnumMap<Slot,Garment>(Slot.class);
        for (var slot:Slot.values()) {
            var options=wardrobe.choices(slot);
            var part=options.get(random.nextInt(options.size()));
            String id=slot==Slot.HAT && random.nextBoolean()?"":part.id();
            String color=slot==Slot.SHOES || slot==Slot.HAT?"ffffff":TINTS[random.nextInt(TINTS.length)];
            if (slot==Slot.FACIAL || slot==Slot.HAIR) color=random.nextBoolean()?"463122":"724627";
            outfit.put(slot,new Garment(id,color,wild?"e2ba6e":"f6ebd0"));
        }
        var iris=List.of("","62804c","4b729b","956d45","663d57");
        history.choose(new CharacterAppearance(values,outfit,iris.get(random.nextInt(iris.size()))));
        flash(tr(wild?"status.wild":"status.random"));
    }

    void save() { write(profile,tr("status.saved")); }

    void load() {
        try {
            var loaded=AppearanceFile.read(profile);
            wardrobe.validate(loaded);
            history.choose(loaded);
            flash(tr("status.loaded"));
        } catch (IOException | IllegalArgumentException problem) {
            flash(tr("status.load-error"));
        }
    }

    void confirm() {
        if (write(profile.resolveSibling("confirmed.json"),tr("status.confirmed"))) {
            confirmed=true;
            complete.accept(current());
        }
    }

    void editAgain() { confirmed=false; }

    private boolean write(Path target,String status) {
        try {
            AppearanceFile.write(target,current());
            flash(status);
            return true;
        } catch (IOException problem) {
            Gdx.app.error("Character Creator","Profile write failed",problem);
            flash(tr("status.save-error"));
            return false;
        }
    }

    private void flash(String value) { message=value; messageTime=3.4f; }

    @Override public void resize(int width,int height) {
        if (ui==null || width<1 || height<1) return;
        ui.size(width,height);
        camera.view.viewportWidth=width-ui.left();
        camera.view.viewportHeight=height;
        camera.view.update();
    }

    @Override public void render() {
        long start=System.nanoTime();
        if (replay!=null) replay.startFrame();
        float elapsed=replay!=null && replay.fixedMotionTime()?1/60f:Math.min(.05f,Gdx.graphics.getDeltaTime());
        messageTime-=elapsed;
        if (!current().equals(applied)) {
            actor.edit(current());
            eyes.color(current().eyes());
            applied=current();
        }
        thumbnails.warm(ui.visibleItems());
        camera.update(elapsed,actor.stature(),faceView());
        boolean neutral=faceView() && clip.equals("Idle");
        if (!neutral) idleTime+=elapsed;
        boolean idle=clip.equals("Idle");
        float pose=idle && !neutral?MathUtils.sin(idleTime*.61f)+.36f*MathUtils.sin(idleTime*1.73f):0;
        float breath=idle && !neutral?.010f*MathUtils.sin(idleTime*2.35f):0;
        actor.breathe(breath,camera.yaw()+pose*1.8f);
        actor.headGesture(pose*3.1f,pose*1.7f);
        float blinkTime=(idleTime+.72f)%4.21f;
        actor.blink(idle && !neutral && blinkTime<.19f?MathUtils.sin(blinkTime/.19f*MathUtils.PI):0);
        actor.update(neutral?0:elapsed);
        light.renderer().update(elapsed);
        yard.shadows(light);
        int bufferWidth=Gdx.graphics.getBackBufferWidth(), bufferHeight=Gdx.graphics.getBackBufferHeight();
        Gdx.gl.glViewport(0,0,bufferWidth,bufferHeight);
        ScreenUtils.clear(.95f,.91f,.82f,1,true);
        int startX=Math.round((float)ui.left()*bufferWidth/Gdx.graphics.getWidth());
        Gdx.gl.glViewport(startX,0,bufferWidth-startX,bufferHeight);
        sky.render(camera.view,light.sun().direction);
        light.renderer().renderColors();
        Gdx.gl.glViewport(0,0,bufferWidth,bufferHeight);
        ui.draw(elapsed);
        if (replay!=null) replay.finishFrame(start);
    }

    private final class Controls extends InputAdapter {
        private int lastX=-1;

        @Override public boolean mouseMoved(int x,int y) { lastX=x; return false; }

        @Override public boolean touchDown(int x,int y,int pointer,int button) {
            lastX=x;
            if (ui.down(x,y,button)) return true;
            if (button==Input.Buttons.LEFT || button==Input.Buttons.RIGHT) {
                turn=true;
                pointerX=x;
                pointerY=y;
                return true;
            }
            return false;
        }
        @Override public boolean touchDragged(int x,int y,int pointer) {
            lastX=x;
            if (ui.drag(x,y)) return true;
            if (!turn) return false;
            camera.turn(x-pointerX,y-pointerY);
            pointerX=x;
            pointerY=y;
            return true;
        }
        @Override public boolean touchUp(int x,int y,int pointer,int button) {
            boolean used=turn;
            turn=false;
            return ui.up(x,y) || used;
        }
        @Override public boolean scrolled(float x,float y) {
            if ((lastX<0?Gdx.input.getX():lastX)<ui.left()) ui.wheel(y);
            else camera.zoom(y);
            return true;
        }
        @Override public boolean keyDown(int key) {
            if (key==Input.Keys.F12) {
                Path target=capture==null?Path.of("game/captures/character-creator"):capture;
                FrameCapture.save(target.resolve("manual-"+System.currentTimeMillis()+".png"));
                return true;
            }
            if (key==Input.Keys.ESCAPE && confirmed) { editAgain(); return true; }
            if (Gdx.input.isKeyPressed(Input.Keys.CONTROL_LEFT)) {
                if (key==Input.Keys.Z) { undo(); return true; }
                if (key==Input.Keys.Y) { redo(); return true; }
            }
            return ui.keyboard(key);
        }
    }

    @Override public void dispose() {
        if (replay!=null) replay.close();
        if (ui!=null) ui.close();
        if (thumbnails!=null) thumbnails.close();
        if (eyes!=null) eyes.close();
        if (actor!=null) actor.close();
        if (wardrobe!=null) wardrobe.close();
        if (yard!=null) yard.close();
        if (light!=null) light.close();
        if (sky!=null) sky.close();
    }
}
