package village.character;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import village.dev.FrameCapture;
import village.dev.FrameMetrics;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static village.character.CharacterAppearance.*;

/** Screenshot/benchmark runner that uses the scene's actual clickable widgets and pointer handlers. */
final class CreatorReplay implements AutoCloseable {
    private record Step(int waitFrames,Runnable action) {}

    private final CharacterCreator scene;
    private final CreatorUi ui;
    private final Path output;
    private final Path profile;
    private final ArrayDeque<Step> steps=new ArrayDeque<>();
    private final Set<CharacterAppearance> created=new HashSet<>();
    private final FrameMetrics metrics=new FrameMetrics(180);
    private final boolean armsOnly="arms".equals(System.getProperty("village.creator.replay"));
    private int waited,bench,calls;
    private boolean measuring, measured;
    private CharacterAppearance stored,undoPose;

    CreatorReplay(CharacterCreator scene,CreatorUi ui,Path output,Path profile) {
        this.scene=scene;
        this.ui=ui;
        this.output=output;
        this.profile=profile;
        if (armsOnly) {
            armScenarios();
            return;
        }
        add(35,()->shot("categories/01-body"));
        click("tab-HEAD");
        add(32,()->shot("categories/02-head"));
        click("tab-FACE");
        add(13,()->shot("categories/03-face"));
        click("tab-HAIR");
        add(20,()->shot("categories/04-hair"));
        click("tab-WEAR");
        add(20,()->shot("categories/05-wardrobe"));
        wheel(5,false);
        add(27,()->shot("yard-wide"));
        wheel(-3,false);

        if (Gdx.graphics.getWidth()<1600) {
            character("01-max-fullness",0,Measure.MASS);
            character("02-min-fullness",1,Measure.MASS,-1,Measure.TORSO_WIDTH,-.58f,Measure.ARM_WIDTH,-.74f);
            character("03-short-wide",2,Measure.HEIGHT,-1,Measure.TORSO_WIDTH,1,Measure.SHOULDERS,.7f);
            character("04-tall-narrow",0,Measure.HEIGHT,1,Measure.TORSO_WIDTH,-1,Measure.LEG_LENGTH,.75f);
            character("05-big-belly-short-legs",1,Measure.BELLY,1,Measure.LEG_LENGTH,-1,Measure.FOOT_SIZE,.72f);
            character("06-large-head-small-torso",2,Measure.HEAD_SIZE,1,Measure.HEAD_WIDTH,.67f,Measure.TORSO_DEPTH,-.78f);
            character("07-asymmetric-face",0,Measure.EYE_LEFT,1,Measure.EYE_RIGHT,-1,Measure.NOSE_SIZE,.69f,Measure.NOSE_WIDTH,-.65f);
            click("tab-HAIR");
            click("item-mustache-03");
            drag(Measure.MOUSTACHE_SIZE,1);
            add(26,()->shot("moustaches/curled-asymmetric"));
            add(2,()->orbit(65));
            add(24,()->shot("moustaches/curled-three-quarter"));
            add(2,()->orbit(-65));
            click("clip-Walk");
            add(16,()->shot("moustaches/curled-walk"));
            click("clip-Run");
            add(16,()->shot("moustaches/curled-run"));
            click("clip-Jump");
            add(15,()->shot("moustaches/curled-jump"));
            click("clip-Idle");
            click("item-mustache-05");
            drag(Measure.MOUSTACHE_SIZE,0);
            add(21,()->shot("moustaches/horseshoe"));
            click("item-mustache-11");
            add(18,()->shot("moustaches/pencil"));

            click("save");
            add(3,()->stored=scene.current());
            click("reset-all");
            click("undo");
            add(1,()->require(scene.current().equals(stored),"Undo"));
            click("redo");
            click("load");
            add(3,()->require(scene.current().equals(stored),"UI save/load round trip"));
            click("tab-BODY");
            drag(Measure.HEIGHT,.77f);
            add(2,()->undoPose=scene.current());
            click("reset-category");
            click("undo");
            add(2,()->require(scene.current().equals(undoPose),"Reset category restores via undo"));
            click("confirm");
            add(5,()->{
                require(scene.confirmed(),"Confirm");
                try { require(AppearanceFile.read(profile.resolveSibling("confirmed.json")).equals(scene.current()),"Confirmed file"); }
                catch(IOException e) { throw new UncheckedIOException(e); }
                shot("confirmed");
            });
            click("edit-again");
            add(3,()->require(created.size()==7,"Seven distinct profiles"));
            for (var group:Category.values()) {
                if (group==Category.WEAR) continue;
                click("tab-"+group.name());
                click("reset-all");
                for (var key:Measure.values()) if (key.category==group) {
                    for (int value:new int[]{-1,1,0}) {
                        drag(key,value);
                        add(1,()->require(scene.current().get(key)==value,"Slider "+key+" endpoint "+value));
                    }
                }
            }
        }
        click("reset-all");
        click("tab-BODY");
        click("clip-Run");
        add(8,()->measuring=true);
    }

    boolean fixedMotionTime() { return armsOnly; }

    private void armScenarios() {
        add(35,()->shot("00-neutral"));
        armCase("01-belly-short-arms",0,Measure.BELLY,1,Measure.MASS,.82f,Measure.ARM_LENGTH,-1);
        armCase("02-belly-thick-arms",1,Measure.BELLY,1,Measure.MASS,1,Measure.ARM_WIDTH,1,Measure.TORSO_DEPTH,1);
        armCase("03-belly-short-legs",2,Measure.BELLY,1,Measure.MASS,1,Measure.LEG_LENGTH,-1);
        armCase("04-wide-small-hands",0,Measure.TORSO_WIDTH,1,Measure.TORSO_DEPTH,.8f,Measure.HAND_SIZE,-1);
        click("wild");
        drag(Measure.MASS,1);
        drag(Measure.TORSO_WIDTH,1);
        drag(Measure.TORSO_DEPTH,1);
        armViews("05-wild");
        add(3,()->require(created.size()==5,"Five different arm fit profiles"));
        click("clip-Run");
        add(6,()->measuring=true);
    }

    private void armCase(String name,int wardrobe,Object... changes) {
        click("reset-all");
        for (int i=0;i<changes.length;i+=2) drag((Measure)changes[i],((Number)changes[i+1]).floatValue());
        if (wardrobe>0) outfit(wardrobe);
        click("tab-BODY");
        armViews(name);
    }

    private void armViews(String name) {
        click("clip-Idle");
        add(32,()->profile(name+"/idle"));
        add(2,()->orbit(57));
        add(28,()->shot(name+"/idle-angle"));
        add(91,()->shot(name+"/idle-end"));
        for (String motion:List.of("Walk","Run","Jump")) {
            click("clip-"+motion);
            String stem=name+"/"+motion.toLowerCase(Locale.ROOT);
            add(10,()->shot(stem+"-early"));
            add(16,()->shot(stem+"-late"));
            add(1,()->finishClip(stem));
        }
        add(2,()->orbit(-57));
    }

    private void finishClip(String stem) {
        int frames=Math.round(scene.clipDuration()*60);
        int middle=Math.max(29,Math.round(frames*.57f));
        steps.addFirst(new Step(Math.max(1,frames-4-middle),()->shot(stem+"-end")));
        steps.addFirst(new Step(middle-27,()->shot(stem+"-middle")));
    }

    private void character(String name,int wardrobe,Measure extreme) { character(name,wardrobe,extreme,1f); }

    private void character(String name,int wardrobe,Object... changes) {
        click("reset-all");
        for (int i=0;i<changes.length;i+=2) {
            Measure key=(Measure)changes[i];
            click("tab-"+key.category.name());
            drag(key,((Number)changes[i+1]).floatValue());
        }
        if (wardrobe>0) outfit(wardrobe);
        click("tab-BODY");
        click("clip-Idle");
        add(24,()->profile("extremes/"+name));
        if (name.startsWith("01") || name.startsWith("03") || name.startsWith("05")) {
            add(2,()->orbit(144));
            add(23,()->shot("fit/"+name+"-side"));
            add(2,()->orbit(170));
            add(23,()->shot("fit/"+name+"-back"));
            add(2,()->orbit(-314));
        }
        click("clip-Walk");
        add(14,()->shot("motion/"+name+"-walk"));
        click("clip-Run");
        add(14,()->shot("motion/"+name+"-run"));
        click("clip-Jump");
        add(14,()->shot("motion/"+name+"-jump"));
        click("clip-Idle");
    }

    private void outfit(int preset) {
        click("tab-WEAR");
        click("slot-UPPER");
        click(preset==1?"item-shirt":"item-garden-top");
        click("slot-LOWER");
        click(preset==1?"item-slacks":"item-garden-shorts");
        click("slot-SHOES");
        click(preset==1?"item-patent":"item-slide");
        click("slot-HAT");
        click(preset==1?"item-none":"item-hat-04");
    }

    private void add(int frames,Runnable action) { steps.add(new Step(frames,action)); }
    private void click(String id) { add(6,()->press(id,.5f,false)); }
    private void drag(Measure m,float value) { add(6,()->press("slider-"+m.name(),(value+1)*.5f,true)); }
    private void wheel(float amount,boolean panel) {
        add(6,()->{
            var pointer=Gdx.input.getInputProcessor();
            pointer.mouseMoved(panel?ui.left()/2:(Gdx.graphics.getWidth()+ui.left())/2,Gdx.graphics.getHeight()/2);
            require(pointer.scrolled(0,amount),"Mouse wheel");
            calls++;
        });
    }

    private void press(String id,float at,boolean drag) { seek(id,at,drag,0); }

    private void orbit(int dx) {
        int x=(ui.left()+Gdx.graphics.getWidth())/2,y=Gdx.graphics.getHeight()/2;
        var pointer=Gdx.input.getInputProcessor();
        pointer.touchDown(x,y,0,Input.Buttons.LEFT);
        pointer.touchDragged(x+dx,y,0);
        pointer.touchUp(x+dx,y,0,Input.Buttons.LEFT);
        calls++;
    }

    private void seek(String id,float at,boolean drag,int attempt) {
        var box=ui.target(id);
        if (box==null) {
            require(attempt<18,"Missing on-screen control "+id);
            boolean panel=id.startsWith("slider-") || id.startsWith("slot-") || id.startsWith("item-")
                || id.startsWith("main-") || id.startsWith("trim-") || id.startsWith("eyes-");
            require(panel,"Missing fixed control "+id);
            var input=Gdx.input.getInputProcessor();
            input.mouseMoved(ui.left()/2,Gdx.graphics.getHeight()/2);
            input.scrolled(0,attempt==0?-120:2);
            steps.addFirst(new Step(2,()->seek(id,at,drag,attempt+1)));
            return;
        }
        int x=Math.round(box.x()+box.w()*(drag?Math.min(.997f,Math.max(.003f,at)):.5f));
        int y=Math.round(box.y()+box.h()*.47f);
        var pointer=Gdx.input.getInputProcessor();
        pointer.mouseMoved(x,y);
        if (drag) {
            require(pointer.touchDown(Math.round(box.x()+box.w()*.49f),y,0,Input.Buttons.LEFT),"Slider down "+id);
            pointer.touchDragged(x,y,0);
        } else require(pointer.touchDown(x,y,0,Input.Buttons.LEFT),"Pointer down "+id);
        pointer.touchUp(x,y,0,Input.Buttons.LEFT);
        calls++;
    }

    private void profile(String name) {
        var value=scene.current();
        require(created.add(value),"Duplicated appearance");
        try {
            var folder=Files.createDirectories(output.resolve("profiles"));
            String file=armsOnly?name.substring(0,name.indexOf('/')):name.substring(name.lastIndexOf('/')+1);
            Files.writeString(folder.resolve(file+".json"),AppearanceFile.encode(value));
        }
        catch (IOException e) { throw new UncheckedIOException(e); }
        shot(name);
    }

    private void shot(String name) { FrameCapture.save(output.resolve(name+".png")); }

    void startFrame() { metrics.startFrame(); }

    void finishFrame(long start) {
        if (measured || !measuring) {
            if (!steps.isEmpty() && ++waited>=steps.getFirst().waitFrames()) {
                waited=0;
                steps.removeFirst().action.run();
            }
            return;
        }
        Gdx.gl.glFinish();
        if (++bench<=90 || !metrics.addFrame((System.nanoTime()-start)/1e6)) return;
        var result=metrics.summary();
        String csv=String.format(Locale.ROOT,
            "renderer,width,height,samples,mean_ms,p95_ms,fps,min_draw_calls,max_draw_calls%n%s,%d,%d,180,%.4f,%.4f,%.2f,%d,%d%n",
            Gdx.graphics.getGLVersion().getRendererString(),Gdx.graphics.getBackBufferWidth(),Gdx.graphics.getBackBufferHeight(),
            result.meanMs(),result.p95Ms(),1000/result.meanMs(),result.minimumDraws(),result.maximumDraws());
        try { Files.writeString(output.resolve("performance.csv"),csv); }
        catch (IOException e) { throw new UncheckedIOException(e); }
        System.out.printf("Character Creator: %d distinct appearances through %d pointer gestures, saved and restored.%n%s",
            created.size(),calls,csv);
        measuring=false;
        measured=true;
        if (!armsOnly && Gdx.graphics.getWidth()==1280) {
            if (Gdx.graphics.setWindowedMode(1030,620)) {
                add(24,()->shot("resized-1030x620"));
                click("tab-WEAR");
                add(18,()->shot("resized-wardrobe"));
            }
            add(2,Gdx.app::exit);
        } else Gdx.app.exit();
    }

    private static void require(boolean valid,String check) {
        if (!valid) throw new IllegalStateException(check);
    }

    @Override public void close() { metrics.close(); }
}
