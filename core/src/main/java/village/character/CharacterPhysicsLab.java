package village.character;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.utils.Align;
import village.controls.TravelFrame;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.ScreenUtils;
import net.mgsx.gltf.scene3d.shaders.PBRShaderProvider;
import village.dev.LabHud;
import village.dev.FrameCapture;
import village.physics.*;
import village.render.Daylight;
import village.render.SkyBackdrop;
import village.vehicle.ParkedVehicleDoor;
import village.vehicle.VehicleInteraction;
import village.vehicle.VehicleRide;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import static com.badlogic.gdx.Input.Keys.*;
import static com.badlogic.gdx.physics.bullet.linearmath.btIDebugDraw.DebugDrawModes.*;
import static village.character.CharacterAppearance.Measure.*;

public final class CharacterPhysicsLab extends ApplicationAdapter {
    static final Path SHOTS=Path.of("game/captures/character-physics");
    private static final String[] PROFILES={"Стандартный","122 см","222 см","Максимальная полнота","Максимальная худоба",
        "Живот и короткие ноги","Большая голова","Случайный экстремальный"};
    private final Path models,capture;
    private final List<CharacterPhysicsActor> actors=new ArrayList<>(12);
    private CharacterPhysicsCamera camera;
    private final Vector3 v=new Vector3(),u=new Vector3(),p=new Vector3(),q=new Vector3(),axis=new Vector3();
    private final GlyphLayout help=new GlyphLayout();
    private static final String HELP="WASD Ходьба   Y Режим   R Падение   T Встать   G Толчок   Shift+G Сильный   C Камера   H Диагностика\n"
        +"Shift Бег   Пробел Прыжок   U Цель   J Скелет   Tab Образ   B Загрузить   1–8 Сценарии   E Дверь   F Авто   N Позы   F1 Физика   F2 Мышцы   F3 Клипы   F4 Походка   F5 Сброс   F6 К ВАЗ   F7 Камера   F11 Экран";
    private final Matrix4 screen=new Matrix4(),jointFrame=new Matrix4(),targetOrigin=new Matrix4();
    private Daylight light;
    private SkyBackdrop sky;
    private CharacterWardrobe wardrobe;
    private PhysicsWorld world;
    private PhysicsDebugRenderer wire;
    private CharacterPhysicsCourse course;
    private CharacterPhysicsActor player;
    private ParkedVehicleDoor car;
    private VehicleRide driveCar;
    private VehicleInteraction interaction;
    private final ContextRehearsal rehearsal=new ContextRehearsal();
    private CharacterPhysicsPanel.Page panelPage=CharacterPhysicsPanel.Page.PHYSICS;
    private static final Path GAIT_CONFIG=Path.of("game/saves/character/locomotion.json");
    private static final Path HYBRID_CONFIG=Path.of("game/saves/character/hybrid.json");
    private CharacterWardrobe.Actor clipPreview;
    private int comparison;
    private final Vector3 previewPosition=new Vector3(),previewTarget=new Vector3();
    private final Matrix4 previewRoot=new Matrix4();
    private static final Vector3 CAR_POSITION=new Vector3(3.05f,.012f,-7.0f);
    private RagdollSettings tuning;
    private HybridSettings hybridTuning;
    private CharacterPhysicsPanel controls;
    private CharacterPhysicsReplay replay;
    private LocomotionReview locomotionReview;
    private ActiveBalanceReplay activeReplay;
    private CharacterVehicleReview vehicleReview;
    private FirstPersonReview firstPersonReview;
    private Controls inputControls;
    private PhysicalHandsCourse handsCourse;
    private PhysicalHandsReview handsReview;
    private final boolean handsMode;
    private static final String HANDS_HELP="ЛКМ Левая рука   ПКМ Правая рука   Колесо Дистанция   R + мышь Вращение   G Бросок\n"
        +"WASD Ходьба   Shift Бег   Пробел Прыжок   E Дверь   F Сесть   I Двигатель   C Камера   H Диагностика\n"
        +"P Падение   T Встать   Tab Образ   F5 Сброс   F6 К ВАЗ   F7 Камера   F11 Экран";
    private static final Vector3 HANDS_START=new Vector3(-.42f,.04f,-11.74f);
    private static final float HANDS_START_PITCH=-67;
    private static final int LEFT_HAND_CLICK=-101, RIGHT_HAND_CLICK=-102;
    private SpriteBatch batch;
    private ShapeRenderer lines;
    private BitmapFont copy,title;
    private boolean debug,hide,menu,jump,wasCaptured;
    private int profile,preset;
    private long physicsNanos;
    private String message="";
    private float notice;
    private final java.util.ArrayDeque<Integer> pending=new java.util.ArrayDeque<>();

    public CharacterPhysicsLab(Path models,Path capture) { this(models,capture,false); }

    public CharacterPhysicsLab(Path models,Path capture,boolean handsMode) {
        this.models=models;
        this.capture=capture;
        this.handsMode=handsMode;
    }

    @Override public void create() {
        world=new PhysicsWorld(PhysicsConfig.DEFAULT);
        camera=new CharacterPhysicsCamera();
        if (capture==null) camera.loadPreferences();
        tuning=new RagdollSettings(Gdx.files.classpath("character-physics/rig.json"));
        if (capture==null && Files.isRegularFile(GAIT_CONFIG)) {
            try {
                tuning.loadGait(GAIT_CONFIG);
            } catch (IOException | RuntimeException invalid) {
                announce("Не удалось прочитать настройки походки");
                Gdx.app.error("CharacterPhysicsLab","Invalid "+GAIT_CONFIG,invalid);
            }
        }
        light=new Daylight(camera.view,1024,23);
        var shader=PBRShaderProvider.createDefaultConfig();
        shader.numBones=24;
        light.renderer().setShaderProvider(PBRShaderProvider.createDefault(shader));
        light.environmentArt();
        sky=new SkyBackdrop();
        course=new CharacterPhysicsCourse(world,light,models);
        boolean firstPersonCapture=capture!=null && Boolean.getBoolean("village.character.firstPersonReview");
        boolean contextualReview=handsMode || firstPersonCapture || capture!=null && Boolean.getBoolean("village.character.vehicleInput");
        if (capture!=null && !contextualReview) {
            car=new ParkedVehicleDoor(world,CAR_POSITION,0);
            light.renderer().getRenderableProviders().add(car);
        } else {
            driveCar=VehicleRide.interactive(world,CAR_POSITION.cpy().add(0,.15f,0),0);
            light.renderer().getRenderableProviders().add(driveCar.renderable());
        }
        wire=new PhysicsDebugRenderer(world);
        wardrobe=new CharacterWardrobe(true);
        player=actor(example(0),new Vector3(0,.04f,0));
        hybridTuning=HybridSettings.read(Gdx.files.classpath("character-physics/hybrid.json"));
        if (capture==null || contextualReview) {
            if (capture==null && Files.isRegularFile(HYBRID_CONFIG)) {
                try {
                    hybridTuning=HybridSettings.read(Gdx.files.local(HYBRID_CONFIG.toString()));
                } catch (RuntimeException invalid) {
                    announce("Не удалось прочитать настройки гибридного режима");
                    Gdx.app.error("CharacterPhysicsLab","Invalid "+HYBRID_CONFIG,invalid);
                }
            }
            player.hybridMode(hybridTuning);
        }
        if (driveCar!=null) interaction=new VehicleInteraction(world,player,List.of(driveCar),this::announce);
        controls=new CharacterPhysicsPanel(tuning,camera,()->actors.forEach(CharacterPhysicsActor::retune),this::preset,this::saveGait);
        lines=new ShapeRenderer(32768);
        batch=new SpriteBatch();
        copy=new BitmapFont(Gdx.files.classpath("character-creator/text.fnt"));
        title=new BitmapFont(Gdx.files.classpath("character-creator/title.fnt"));
        LabHud.smooth(copy);
        LabHud.smooth(title);
        copy.getData().setScale(.40f);title.getData().setScale(.48f);
        String locomotion=System.getProperty("village.character.locomotionReview");
        if (handsMode) {
            player.hands=new PhysicalHands(world,player,this::announce);
            if (interaction!=null) player.hands.cargoReach(interaction::cargoReach);
            handsCourse=new PhysicalHandsCourse(world,light,player.hands);
            player.reset(HANDS_START,0);
            camera.toggle();
            camera.reset(0,HANDS_START_PITCH);
            if (capture!=null) handsReview=new PhysicalHandsReview(this,handsCourse,capture);
            else Gdx.input.setCursorCatched(true);
        } else if (firstPersonCapture) firstPersonReview=new FirstPersonReview(this,capture);
        else if (contextualReview) vehicleReview=new CharacterVehicleReview(this,capture);
        else if (capture!=null && locomotion!=null) locomotionReview=new LocomotionReview(this,capture,locomotion);
        else if (capture!=null && Boolean.getBoolean("village.character.activeReplay")) activeReplay=new ActiveBalanceReplay(this,capture);
        else if (capture!=null) replay=new CharacterPhysicsReplay(this,capture);
        else Gdx.input.setCursorCatched(true);
        inputControls=new Controls();
        Gdx.input.setInputProcessor(inputControls);
        resize(Gdx.graphics.getWidth(),Gdx.graphics.getHeight());
    }

    private CharacterPhysicsActor actor(CharacterAppearance appearance,Vector3 position) {
        var next=new CharacterPhysicsActor(world,wardrobe,tuning,appearance,position);
        actors.add(next);
        light.renderer().getRenderableProviders().add(next.visual);
        return next;
    }

    static CharacterAppearance example(int profile) {
        var base=CharacterWardrobe.appearance(profile%3);
        return switch (profile) {
            case 1 -> base.with(HEIGHT,-1);
            case 2 -> base.with(HEIGHT,1);
            case 3 -> base.with(MASS,1).with(TORSO_WIDTH,1).with(TORSO_DEPTH,1).with(BELLY,1).with(ARM_WIDTH,1);
            case 4 -> base.with(MASS,-1).with(TORSO_WIDTH,-1).with(TORSO_DEPTH,-1).with(LEG_WIDTH,-1).with(ARM_WIDTH,-1);
            case 5 -> base.with(BELLY,1).with(LEG_LENGTH,-1).with(ARM_LENGTH,-1).with(MASS,.8f);
            case 6 -> base.with(HEAD_SIZE,1).with(HEAD_WIDTH,1).with(HEAD_HEIGHT,1).with(EAR_SIZE,1);
            case 7 -> wild(base);
            default -> base;
        };
    }

    private static CharacterAppearance wild(CharacterAppearance base) {
        var random=new Random(781);
        for (var measure:CharacterAppearance.Measure.values())
            base=base.with(measure,Math.round((random.nextFloat()*2-1)*100)/100f);
        return base.with(HEIGHT,.84f).with(LEG_LENGTH,-.93f).with(BELLY,1).with(ARM_WIDTH,.94f);
    }

    private void preset(int index) {
        preset=index;
        tuning.preset(index);
        actors.forEach(CharacterPhysicsActor::retune);
    }

    private static float input(int positive,int negative) {
        return (Gdx.input.isKeyPressed(positive)?1:0)-(Gdx.input.isKeyPressed(negative)?1:0);
    }

    private void simulate(float forward,float right,boolean run,boolean jumpNow) {
        long start=System.nanoTime();
        while (!pending.isEmpty()) execute(pending.removeFirst());
        for (var actor:actors) if (actor!=player)
            actor.step(0,0,camera.yaw,0,false,false,preset==4?.44f:0);
        if (interaction!=null) {
            if (player.hands!=null) player.hands.step(camera.pitch,!interaction.busy());
            if (!interaction.busy()) rehearsal.update(player);
            interaction.step(forward,right,camera.yaw,camera.pitch,run,jumpNow,
                (firstPersonReview==null?Gdx.input.isKeyPressed(SPACE):firstPersonReview.braking()),preset==4?.44f:0);
            if (player.hands!=null && player.state()!=CharacterPhysicsActor.State.HYBRID) player.hands.dropAll();
            course.step();
            physicsNanos=System.nanoTime()-start;
            return;
        }
        var previousAction=player.action;
        player.step(forward,right,camera.yaw,camera.pitch,run,jumpNow,preset==4?.44f:0);
        if (previousAction!=null && previousAction!=player.action) {
            if (previousAction.phase==ContextAction.Phase.CANCELLED) {
                if (car.blocked()) {
                    car.stop();
                    announce("Дверь остановилась перед препятствием");
                } else announce("Рука не достала до ручки. Подойдите ближе");
            } else if (previousAction.phase==ContextAction.Phase.COMPLETE) announce(car.opened()?"Дверь открыта":"Дверь закрыта");
        }
        course.step();
        car.step();
        physicsNanos=System.nanoTime()-start;
    }

    @Override public void render() {
        long start=System.nanoTime();
        float dt=Math.min(.09f,Gdx.graphics.getDeltaTime());
        if (capture==null) {
            boolean captured=Gdx.input.isCursorCatched();
            if (!menu && captured && wasCaptured) mouseLook(Gdx.input.getDeltaX(),Gdx.input.getDeltaY());
            wasCaptured=captured;
            world.advance(dt,()->{
                simulate(menu?0:input(W,S),menu?0:input(D,A),!menu&&Gdx.input.isKeyPressed(SHIFT_LEFT),!menu&&jump);
                jump=false;
            });
            if (player.eye(v).y<-9) reset();
        } else if (handsReview!=null) handsReview.advance();
        else if (firstPersonReview!=null) firstPersonReview.advance();
        else if (vehicleReview!=null) vehicleReview.advance();
        else if (locomotionReview!=null) locomotionReview.advance();
        else if (activeReplay!=null) activeReplay.advance();
        else replay.advance();
        float alpha=capture==null?world.alpha():1;
        float cameraDt=capture==null?dt:(firstPersonReview!=null || handsReview!=null?2:vehicleReview!=null?4:1)*(float)PhysicsConfig.STEP;
        course.renderPose(alpha);
        if (handsCourse!=null) handsCourse.present(alpha);
        if (car!=null) car.present(alpha);
        else {
            driveCar.update(alpha,dt);
            interaction.present(alpha);
            camera.steer(interaction.cameraSteer(camera.yaw(),cameraDt));
        }
        for (var actor:actors) actor.present(alpha);
        camera.interpolation(alpha);
        camera.update(world,player,tuning,cameraDt);
        if (locomotionReview!=null) locomotionReview.camera();
        updateComparison(dt);
        light.sun().setCenter(camera.view.position.x,0,camera.view.position.z);
        light.renderer().update(dt);
        setVisibility();
        light.renderer().renderShadows();
        Gdx.gl.glViewport(0,0,Gdx.graphics.getBackBufferWidth(),Gdx.graphics.getBackBufferHeight());
        ScreenUtils.clear(.60f,.76f,.81f,1,true);
        sky.render(camera.view,light.sun().direction);
        try {
            if (camera.first()) player.presentFirstPerson(camera,alpha,cameraDt);
            light.renderer().renderColors();
        } finally {
            if (camera.first()) player.finishFirstPerson();
        }
        if (debug) {
            Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
            wire.draw(camera.view,DBG_DrawWireframe|DBG_DrawConstraints|DBG_DrawConstraintLimits);
            drawDetails();
            if (player.hands!=null) player.hands.draw(lines,camera.view.combined);
            Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
        }
        notice-=dt;
        if ((locomotionReview==null || locomotionReview.showHud())
            && (firstPersonReview==null || firstPersonReview.showHud())) hud();
        if (menu) controls.draw(lines,batch,copy,title,Gdx.graphics.getWidth(),Gdx.graphics.getHeight(),preset);
        if (replay!=null) replay.frame(start);
        if (activeReplay!=null) activeReplay.frame(start);
        if (locomotionReview!=null) locomotionReview.frame();
        if (vehicleReview!=null) vehicleReview.frame();
        if (firstPersonReview!=null) firstPersonReview.frame(start);
        if (handsReview!=null) handsReview.frame();
    }

    private void setVisibility() {
        var providers=light.renderer().getRenderableProviders();
        for (var actor:actors) {
            boolean present=providers.contains(actor.visual,true);
            if (hide&&present) providers.removeValue(actor.visual,true);
            else if (!hide&&!present) providers.add(actor.visual);
        }
    }

    private void drawDetails() {
        lines.setProjectionMatrix(camera.view.combined);
        lines.begin(ShapeRenderer.ShapeType.Line);
        if (player.ragdoll!=null) {
            var doll=player.ragdoll;
            if (player.balance!=null) {
                var active=player.balance;
                lines.setColor(Color.GREEN);
                for (var foot:active.feet) for (var point:foot.patch)
                    lines.line(point,v.set(point).add(0,.15f,0));
                var hull=active.supportOutline;
                float y=active.support.y+.022f;
                for (int i=0;i<hull.size-2;i+=2)
                    lines.line(hull.get(i),y,hull.get(i+1),hull.get(i+2),y,hull.get(i+3));
                if (active.gait.swing>=0) {
                    lines.setColor(Color.SKY);
                    lines.line(active.feet[active.gait.swing].position,active.gait.target);
                }
            }
            if (player.action!=null) {
                lines.setColor(Color.GOLD);
                for (var goal:player.action.goals()) {
                    goal.position(jointFrame,p);
                    lines.line(doll.body(goal.bone()).position(q),p);
                    lines.line(v.set(p).add(-.045f,0,0),u.set(p).add(.045f,0,0));
                    lines.line(v.set(p).add(0,-.045f,0),u.set(p).add(0,.045f,0));
                }
            }
            lines.setColor(Color.YELLOW);
            doll.center(v);
            lines.line(v.cpy().sub(.14f,0,0),v.cpy().add(.14f,0,0));
            lines.line(v.cpy().sub(0,.14f,0),v.cpy().add(0,.14f,0));
            lines.line(v.cpy().sub(0,0,.14f),v.cpy().add(0,0,.14f));
            lines.setColor(Color.CYAN);
            lines.line(v,u.set(v).mulAdd(player.velocity(p),.22f));
            lines.setColor(Color.ORANGE);
            lines.line(v,u.set(v).mulAdd(doll.body(RagdollRig.PELVIS).angularVelocity(p),.18f));
            var animation=player.targetPose();
            targetOrigin.setToTranslation(doll.body(RagdollRig.PELVIS).position(v)).rotate(Vector3.Y,player.yaw());
            targetOrigin.translate(-v.setZero().mul(doll.rig.parts.getFirst().bind()).mul(animation.get(RagdollRig.PELVIS)).x,
                -v.y,-v.z);
            for (var joint:doll.joints) {
                doll.pivot(joint,false,p);
                doll.pivot(joint,true,q);
                lines.setColor(Color.TEAL);
                lines.line(doll.bodies[joint.spec.a()].position(v),p);
                lines.line(q,doll.bodies[joint.spec.b()].position(v));
                jointFrame.set(doll.bodies[joint.spec.a()].transform(jointFrame)).mul(joint.inParent);
                drawAxis(Color.SALMON,Vector3.X,p);
                drawAxis(Color.GREEN,Vector3.Y,p);
                drawAxis(Color.SKY,Vector3.Z,p);
                if (animation.containsKey(joint.spec.bone())) {
                    v.set(joint.spec.pivot()).mul(animation.get(joint.spec.bone())).mul(targetOrigin);
                    var parent=doll.rig.parts.get(joint.spec.a());
                    parent.bind().getTranslation(u).mul(animation.get(parent.bone())).mul(targetOrigin);
                    lines.setColor(Color.LIME);
                    lines.line(u,v);
                    lines.setColor(Color.GOLD);
                    lines.line(q,v);
                }
                lines.setColor(Color.PINK);
                lines.line(p,q);
                lines.setColor(Color.ORANGE);
                lines.line(p,v.set(Vector3.Y).rot(jointFrame).nor().scl(.007f*joint.torque).add(p));
            }
            for (var contact:world.queries().contacts(0,CollisionLayer.SOLID)) {
                var hit=contact.surface();
                boolean partA=doll.owns(contact.body()),partB=doll.owns(hit.id());
                if (partA==partB) continue;
                lines.setColor(Color.CORAL);
                lines.line(hit.point(),v.set(hit.point()).mulAdd(hit.normal(),partA?.21f:-.21f));
            }
        }
        lines.end();
    }

    private void drawAxis(Color color,Vector3 local,Vector3 origin) {
        lines.setColor(color);
        lines.line(origin,axis.set(local).rot(jointFrame).nor().scl(.10f).add(origin));
    }

    private void hud() {
        var layout = LabHud.current();
        float w = layout.width(), h = layout.height();
        layout.project(screen);
        lines.setProjectionMatrix(screen);
        batch.setProjectionMatrix(screen);
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA);
        help.setText(copy,handsMode?HANDS_HELP:HELP,Color.WHITE,w-52,Align.left,true);
        float helpHeight=menu?28:Math.max(49,help.height+23);
        lines.begin(ShapeRenderer.ShapeType.Filled);
        lines.setColor(.08f,.116f,.078f,.94f);
        lines.rect(16,h-88,412,72);
        lines.rect(Math.max(345,w-366),h-(debug?158:82),350,debug?142:66);
        if (!menu) lines.rect(16,12,w-32,helpHeight);
        lines.end();
        batch.begin();
        title.setColor(Color.valueOf("f4e3b9"));
        copy.setColor(Color.valueOf("f3eddc"));
        title.draw(batch,handsMode?"Полигон физических рук":"Полигон персонажей",28,h-27);
        copy.draw(batch,player.state().label+" / "+player.motion()+" · "+(profile<0?"Из редактора":PROFILES[profile]),28,h-61);
        float tx=Math.max(356,w-354);
        var counts=world.counts();
        copy.draw(batch,String.format(Locale.ROOT,"%d FPS   ·   Физика %.2f мс   ·   Тик %d",Gdx.graphics.getFramesPerSecond(),
            physicsMs(),world.tick()),tx,h-33);
        copy.draw(batch,String.format(Locale.ROOT,"Тел %d · активны %d · контакты %d",counts.dynamics(),counts.active(),
            counts.contactPairs()),tx,h-55);
        if (debug && player.ragdoll!=null) {
            var doll=player.ragdoll;
            copy.draw(batch,String.format(Locale.ROOT,"Суставы %d мм · цель %.0f° · момент %.1f Н·м",
                Math.round(doll.anchorError()*1000),Math.toDegrees(doll.angleError()),doll.motorTorque()),tx,h-76);
            copy.draw(batch,String.format(Locale.ROOT,"Скорость %.2f м/с · вращение %.2f рад/с",player.velocity(v).len(),
                doll.body(RagdollRig.PELVIS).angularVelocity(u).len()),tx,h-96);
        }
        if (debug && player.state()==CharacterPhysicsActor.State.HYBRID) {
            player.velocity(v);
            copy.draw(batch,String.format(Locale.ROOT,"Скорость %.2f м/с · опоры %d",Math.hypot(v.x,v.z),player.plants()),tx,h-76);
        }
        if (debug && handsMode && driveCar!=null) {
            var cargo=driveCar.cargoSummary();
            copy.draw(batch,String.format(Locale.ROOT,"Багажник · %d предметов · %.1f кг",cargo.count(),cargo.mass()),tx,h-116);
        }
        if (debug && player.balance!=null) {
            var gait=player.balance.gait;
            String leg=gait.swing==0?"Л":gait.swing==1?"П":"—";
            copy.draw(batch,String.format(Locale.ROOT,"Опоры %d · нога %s · фаза %.0f%%",player.balance.contacts(),leg,gait.phase()*100),tx,h-116);
            copy.draw(batch,String.format(Locale.ROOT,"Вертикальная поддержка таза %.0f Н",player.balance.verticalHelp()),tx,h-136);
        }
        if (!menu) copy.draw(batch,help,26,helpHeight+3);
        if (!menu && player.hands!=null) {
            copy.draw(batch,"+",w*.5f-4,h*.5f+6);
            copy.draw(batch,player.hands.status(debug),28,h-111,w-56,Align.left,true);
            var target=player.hands.aim(camera.view.position,camera.view.direction);
            if (target!=null) copy.draw(batch,target.definition().name(),0,h*.5f-17,w,Align.center,false);
        }
        if (comparison>0 && !camera.first()) {
            copy.draw(batch,"Клип "+(comparison==1?"Walk":"Run")+" справа · F3",28,h-105);
        }
        if (interaction!=null && !menu) {
            String hint=player.hands!=null && player.hands.approaching()
                ?"Подход к предмету   Любая клавиша или кнопка мыши  Прервать":interaction.hint();
            copy.draw(batch,hint,26,helpHeight+22,w-52,Align.left,true);
        }
        if (notice>0 && !menu) copy.draw(batch,message,26,helpHeight+46,w-52,Align.left,true);
        batch.end();
        Gdx.gl.glDisable(GL20.GL_BLEND);
    }

    double physicsMs() { return (physicsNanos+world.stepNanos())/1e6; }
    PhysicsWorld world() { return world; }
    village.vehicle.VehicleCargo.Summary cargoSummary() { return driveCar.cargoSummary(); }
    Matrix4 cargoVehicleFrame(Matrix4 out) {
        return world.body(driveCar.collisionId()).transform(out).translate(0,-.665f,-.335f);
    }
    Vector3 cargoLocal(Vector3 worldPoint,Vector3 out) {
        return out.set(worldPoint).mul(cargoVehicleFrame(new Matrix4()).inv());
    }
    PhysicsQueries.Hit cargoVerticalHit(Vector3 worldPoint) {
        return world.queries().raycast(worldPoint.cpy().add(0,1.5f,0),worldPoint.cpy().sub(0,1.2f,0),
            new PhysicsQueries.Filter(CollisionLayer.VEHICLE.bit(),0));
    }
    VehicleInteraction interaction() { return interaction; }
    void inputKey(int key) { inputControls.keyDown(key); }
    CharacterPhysicsActor player() { return player; }
    CharacterPhysicsCamera camera() { return camera; }
    CharacterPhysicsCourse course() { return course; }
    void debug(boolean value,boolean only) { debug=value;hide=only; }
    void panel(boolean show) { menu=show; }
    void musclePanel(boolean show) {
        panelPage=show?CharacterPhysicsPanel.Page.MUSCLES:CharacterPhysicsPanel.Page.PHYSICS;
        controls.show(panelPage);
        menu=show;
    }

    private String saveGait() {
        try {
            tuning.gait.save(GAIT_CONFIG);
            return "Настройки сохранены";
        } catch (IOException invalid) {
            Gdx.app.error("CharacterPhysicsLab","Cannot save "+GAIT_CONFIG,invalid);
            return "Ошибка сохранения";
        }
    }

    private void compareClips() {
        comparison=(comparison+1)%3;
        if (comparison==0) return;
        if (camera.first()) camera.toggle();
        if (clipPreview==null) clipPreview=wardrobe.actor(0,0);
        clipPreview.edit(player.visual.appearance());
        clipPreview.animation(comparison==1?"Walk":"Run",true);
    }

    private void updateComparison(float dt) {
        if (clipPreview==null) return;
        var providers=light.renderer().getRenderableProviders();
        if (comparison==0 || camera.first() || hide) {
            providers.removeValue(clipPreview,true);
            return;
        }
        if (!providers.contains(clipPreview,true)) providers.add(clipPreview);
        clipPreview.edit(player.visual.appearance());
        player.eye(previewPosition);
        previewPosition.mulAdd(previewTarget.set(camera.view.direction).crs(Vector3.Y).nor(),player.height()*.80f);
        var ground=world.queries().raycast(previewPosition,previewTarget.set(previewPosition).sub(0,player.height()*1.7f,0),
            new PhysicsQueries.Filter(CollisionLayer.of(CollisionLayer.TERRAIN,CollisionLayer.STRUCTURE),0));
        previewPosition.y=ground==null?previewPosition.y-player.height()*.85f:ground.point().y;
        clipPreview.place(previewRoot.setToTranslation(previewPosition).rotate(Vector3.Y,player.yaw()),null);
        clipPreview.update(dt);
    }
    ParkedVehicleDoor car() { return car; }
    void hybridMode() { player.hybridMode(hybridTuning); }

    HybridSettings hybridSettings() { return hybridTuning; }

    Vector3 doorStart(Vector3 out) { return car!=null?car.approach(out):driveCar.approach(0,out); }

    boolean doorAction() {
        if (!player.canReachDoor()) return false;
        var handle=car.handle(new Vector3());
        var point=handle.cpy().mul(car.frame(new Matrix4()));
        if (player.ragdoll==null) player.feet(v).add(0,player.height()*.28f,0);
        else player.ragdoll.body("pelvis").position(v);
        if (v.dst(point)>1.65f) return false;
        boolean opening=!car.opened();
        if (!car.approachClear(opening,player::doorBody)) {
            announce("Встаньте сбоку, за пределами хода двери");
            return false;
        }
        var goal=new ContextAction.Goal(opening?"hand.L":"hand.R",car::frame,handle,.21f);
        player.action=new ContextAction(new ContextAction.Interaction() {
            @Override public List<ContextAction.Goal> goals() { return List.of(goal); }
            @Override public boolean available() { return true; }
            @Override public float facing(float fallback) { return car.approachYaw(); }
            @Override public void engage() { car.open(opening); }
            @Override public boolean complete() { return car.settled(); }
            @Override public boolean releaseOnEngage() { return true; }
        });
        return true;
    }
    void profile(int index) {
        if (interaction!=null && interaction.busy()) return;
        profile=index;
        player.appearance(example(index));
    }

    void proofStep(float forward,float right,boolean run,boolean jump) {
        simulate(forward,right,run,jump);
        world.stepOne();
    }

    void reset() {
        if (interaction!=null) interaction.reset();
        removeCompanions();
        player.reset(handsMode?HANDS_START:new Vector3(0,.04f,0),0);
        if (handsCourse!=null) handsCourse.reset();
        camera.reset(handsMode?0:-23,handsMode?HANDS_START_PITCH:-10);
    }

    private void removeCompanions() {
        while (actors.size()>1) {
            var last=actors.removeLast();
            light.renderer().getRenderableProviders().removeValue(last.visual,true);
            last.close();
        }
    }

    void populate(int count,boolean driven) {
        removeCompanions();
        player.reset(new Vector3(0,.05f,0),0);
        player.standardMode();
        player.activate(new Vector3(.35f,0,.25f),new Vector3(.18f,0,.48f),driven);
        for (int i=1;i<count;i++) {
            int side=(i-1)%3-1, row=(i-1)/3+1;
            var person=actor(example(i%8),new Vector3(side*1.52f,.18f+((i-1)%2)*.12f,row*1.56f));
            person.activate(new Vector3(-side*.65f,0,-.52f),new Vector3(.22f,0,side*.4f),driven);
        }
    }

    void stir(int sample) {
        for (int i=0;i<actors.size();i++) {
            var actor=actors.get(i);
            if (actor.ragdoll!=null) actor.impulse(RagdollRig.CHEST,
                v.set((i%2==0?1:-1)*10*(sample%2==0?1:-1),48,(i%3-1)*13));
        }
    }

    private void announce(String info) { message=info;notice=4; }

    boolean loadAppearance(Path file) {
        if (interaction!=null && interaction.busy()) return false;
        try {
            player.appearance(AppearanceFile.read(file));
            profile=-1;
            announce("Образ загружен из редактора");
            return true;
        } catch (IOException|IllegalArgumentException unavailable) {
            return false;
        }
    }

    private void load() {
        for (var name:List.of("confirmed.json","profile.json")) {
            if (loadAppearance(Path.of("game/saves/character",name))) return;
        }
        announce("Сохранённый образ не найден");
    }

    private void relocate(Vector3 position,float yaw) {
        if (interaction!=null) interaction.reset();
        boolean active=player.state()==CharacterPhysicsActor.State.ACTIVE;
        player.reset(position,yaw);
        camera.reset(yaw,-13);
        if (active) player.toggleActive();
    }

    private void execute(int key) {
        if (cancelApproach()) return;
        if (player.hands!=null) {
            switch (key) {
                case LEFT_HAND_CLICK, RIGHT_HAND_CLICK -> {
                    player.hands.click(key==LEFT_HAND_CLICK,camera.view.position,camera.view.direction);
                    return;
                }
                case P -> { player.ragdoll(); return; }
                case R -> { return; }
                case G -> {
                    if (!Gdx.input.isKeyPressed(SHIFT_LEFT)) {
                        player.hands.toss(camera.view.direction);
                        return;
                    }
                }
            }
        }
        if (interaction!=null) {
            switch (key) {
                case E -> { interaction.command(VehicleInteraction.Command.DOOR); return; }
                case F -> { interaction.command(VehicleInteraction.Command.BOARD); return; }
                case I -> { interaction.command(VehicleInteraction.Command.IGNITION); return; }
                case N -> {
                    if (!interaction.busy()) announce(rehearsal.next(player));
                    return;
                }
                default -> { }
            }
            if (player.state()==CharacterPhysicsActor.State.CONTEXT && key!=C && key!=F5 && key!=F6 && key!=H) return;
        }
        switch (key) {
            case R -> player.ragdoll();
            case T -> { if (!player.recover()) announce("Для подъёма нужна устойчивая опора и свободное место"); }
            case Y -> {
                var old=player.state();
                player.cycleMode(hybridTuning);
                if (old==player.state() && (old==CharacterPhysicsActor.State.PASSIVE || old==CharacterPhysicsActor.State.ACTIVE))
                    announce("Для смены режима нужна опора и свободное место");
            }
            case U -> player.raiseArm();
            case E -> { if (!doorAction() && notice<=0) announce("В гибридном или активном режиме подойдите к водительской двери"); }
            case F6 -> relocate(doorStart(v),-90);
            case G -> {
                if (player.ragdoll==null && player.state()!=CharacterPhysicsActor.State.HYBRID) player.ragdoll();
                float forward=input(W,S),right=input(D,A);
                if (forward==0 && right==0) right=1;
                float impulse=tuning.mass*(Gdx.input.isKeyPressed(SHIFT_LEFT)?2.7f:.19f);
                player.impulse("chest",TravelFrame.movement(forward,right,camera.yaw,v).scl(impulse));
            }
            case C -> camera.toggle();
            case H -> { debug=!debug;if (!debug) hide=false; }
            case J -> { hide=!hide;if (hide) debug=true; }
            case B -> load();
            case TAB -> profile((profile+1)%PROFILES.length);
            case F5 -> reset();
            case NUM_1 -> populate(1,true);
            case NUM_2 -> populate(4,true);
            case NUM_3 -> populate(8,true);
            case NUM_4 -> populate(12,true);
            case NUM_5 -> relocate(v.set(5,1.16f,1.8f),180);
            case NUM_6 -> relocate(v.set(-10,2.76f,4.52f),0);
            case NUM_7 -> relocate(v.set(-5,1.68f,1.6f),0);
            case NUM_8 -> relocate(v.set(9,.59f,-3.9f),0);
            default -> { }
        }
    }

    void mouseLook(float dx,float dy) {
        if (player.hands!=null && player.hands.holding() && inputControls.rotating) player.hands.rotate(dx,dy);
        else camera.look(dx,dy);
    }

    void inputButton(int button) { inputControls.touchDown(0,0,0,button); }
    void inputWheel(float amount) { inputControls.scrolled(0,amount); }
    void releaseKey(int key) { inputControls.keyUp(key); }
    String latestNotice() { return message; }

    private boolean cancelApproach() {
        if (player.hands!=null && player.hands.cancelApproach()) {
            announce("Подход отменён");
            return true;
        }
        return interaction!=null && interaction.cancelApproach();
    }

    private final class Controls extends InputAdapter {
        boolean rotating;
        @Override public boolean keyUp(int key) {
            if (key==R) rotating=false;
            return false;
        }

        @Override public boolean keyDown(int key) {
            if (cancelApproach()) return true;
            if (handsMode && key==R) { rotating=true; return true; }
            switch (key) {
                case ESCAPE -> {
                    if (interaction!=null && interaction.busy() && player.state()!=CharacterPhysicsActor.State.CONTEXT)
                        interaction.cancel();
                    else Gdx.app.exit();
                }
                case F3 -> compareClips();
                case F1,F2,F4,F7 -> {
                    var requested=key==F7?CharacterPhysicsPanel.Page.CAMERA:key==F2?CharacterPhysicsPanel.Page.MUSCLES
                        :key==F4?CharacterPhysicsPanel.Page.GAIT:CharacterPhysicsPanel.Page.PHYSICS;
                    menu=!menu || panelPage!=requested;
                    panelPage=requested;
                    controls.show(panelPage);
                    Gdx.input.setCursorCatched(!menu);
                    wasCaptured=false;
                }
                case ENTER -> {
                    if (menu) controls.savePage();
                }
                case F12 -> FrameCapture.save(SHOTS.resolve("ragdoll-"+System.currentTimeMillis()+".png"));
                case SPACE -> jump=true;
                default -> pending.addLast(key);
            }
            return true;
        }

        @Override public boolean touchDown(int x,int y,int pointer,int button) {
            if (cancelApproach()) return true;
            if (menu) return controls.pointer(x,y,true);
            if (handsMode && (button==com.badlogic.gdx.Input.Buttons.LEFT || button==com.badlogic.gdx.Input.Buttons.RIGHT)) {
                pending.addLast(button==com.badlogic.gdx.Input.Buttons.LEFT?LEFT_HAND_CLICK:RIGHT_HAND_CLICK);
                return true;
            }
            return false;
        }
        @Override public boolean touchDragged(int x,int y,int pointer) { return menu&&controls.pointer(x,y,false); }
        @Override public boolean scrolled(float sx,float sy) {
            if ((sx!=0 || sy!=0) && cancelApproach()) return true;
            if (!menu) {
                if (player.hands!=null && player.hands.holding()) player.hands.wheel(sy);
                else camera.zoom(sy);
            }
            return true;
        }
    }

    @Override public void resize(int width,int height) {
        camera.view.viewportWidth=width;camera.view.viewportHeight=height;camera.view.update();
    }

    @Override public void dispose() {
        if (replay!=null) replay.close();
        if (activeReplay!=null) activeReplay.close();
        for (var actor:actors) actor.close();
        if (clipPreview!=null) clipPreview.close();
        if (interaction!=null) interaction.close();
        if (driveCar!=null) driveCar.close();
        if (car!=null) car.close();
        if (course!=null) course.close();
        if (handsCourse!=null) handsCourse.close();
        if (wire!=null) wire.close();
        if (world!=null) world.close();
        if (light!=null) light.close();
        if (sky!=null) sky.close();
        if (wardrobe!=null) wardrobe.close();
        if (lines!=null) lines.dispose();
        if (batch!=null) batch.dispose();
        if (copy!=null) copy.dispose();
        if (title!=null) title.dispose();
    }
}
