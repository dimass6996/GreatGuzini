package village.vehicle;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g3d.environment.SpotLight;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.ScreenUtils;
import net.mgsx.gltf.scene3d.shaders.PBRShaderProvider;
import village.dev.LabHud;
import village.character.CharacterWalk;
import village.character.CharacterPhysicsActor;
import village.character.CharacterPhysicsCamera;
import com.badlogic.gdx.utils.IntSet;
import village.character.AppearanceFile;
import village.character.CharacterAppearance;
import village.character.VehicleAvatars;
import village.dev.FrameCapture;
import village.physics.*;
import village.render.Daylight;
import village.render.SkyBackdrop;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.badlogic.gdx.Input.Keys.*;

public final class VehiclePhysicsLab extends ApplicationAdapter {
    private static final String DEFINITION="vehicle-lab/vaz2106.json";
    private static final Path SHOTS=Path.of("game/captures/vehicle-physics");
    private record Boarding(VehicleRide car,int seat) {}
    private record CloseDoor(VehicleRide car,int seat,long tick) {}

    private final Path models,capture;
    private final List<VehicleRide> cars=new ArrayList<>();
    private final List<CloseDoor> pending=new ArrayList<>();
    private final List<VehicleAvatars.Person> companions=new ArrayList<>();
    private final Matrix4 hudProjection=new Matrix4(),sampleCar=new Matrix4();
    private final Vector3 walkPoint=new Vector3(),sample=new Vector3(),lampPosition=new Vector3(),lampDirection=new Vector3();
    private final TrackSpot[] spots={new TrackSpot(-1),new TrackSpot(1)};

    private VehicleDefinition definition;
    private VehicleDriveSpec spec;
    private Map<String,RoadSurface> materials;
    private PhysicsWorld world;
    private VehicleCourse course;
    private VehicleCourse.Zone zone;
    private CharacterWalk walker;
    private Daylight light;
    private SkyBackdrop sky;
    private PerspectiveCamera camera;
    private VehicleDriveCamera view;
    private VehicleDriveAudio sound;
    private ShapeRenderer guides;
    private SpriteBatch batch;
    private BitmapFont copy,title;
    private VehicleAvatars avatars;
    private VehicleAvatars.Person player;
    private CharacterAppearance appearance;
    private VehicleRide riding;
    private int playerSeat=-1,profile;
    private Boarding boarding;
    private long enterAt;
    private boolean requestInteraction,debug;
    private float toastTime;
    private String toast="";
    private float previousVelocity,impact;
    private VehiclePhysicsReview review;
    private final boolean contextual;
    private CharacterPhysicsActor pilot;
    private VehicleInteraction interaction;
    private CharacterPhysicsCamera pilotView;
    private Controls controls;
    private VehicleInteractionReview interactionReview;
    private final ArrayList<VehicleInteraction.Command> commands=new ArrayList<>(4);
    private final IntSet held=new IntSet();
    private boolean capturedMouse;

    public VehiclePhysicsLab(Path models,Path capture) {
        this.models=models;
        this.capture=capture;
        contextual=capture==null || Boolean.getBoolean("village.vehicle.contextReview");
    }

    @Override public void create() {
        definition=VehicleDefinition.load(Gdx.files.classpath(DEFINITION));
        spec=VehicleDriveSpec.load(Gdx.files.classpath("vehicle-physics/vaz2106-drive.json"));
        materials=RoadSurface.load(Gdx.files.classpath("vehicle-physics/road-surfaces.json"));
        appearance=VehiclePreparationLab.example(0);
        camera=new PerspectiveCamera(56,1280,720);
        camera.far=235;
        light=new Daylight(camera,1536,32);
        var shader=PBRShaderProvider.createDefaultConfig();
        shader.numBones=24;
        shader.numSpotLights=2;
        light.renderer().setShaderProvider(PBRShaderProvider.createDefault(shader));
        light.sun().set(Color.valueOf("fff0d9"),-.54f,-.79f,.24f);
        light.sun().intensity=1.81f;
        light.sun().updateColor();
        sky=new SkyBackdrop();
        view=new VehicleDriveCamera(camera);
        if (contextual) {
            pilotView=new CharacterPhysicsCamera(camera);
            if (capture==null) pilotView.loadPreferences();
            camera.far=235;
        }
        guides=new ShapeRenderer();
        batch=new SpriteBatch();
        copy=new BitmapFont(Gdx.files.classpath("character-creator/text.fnt"));
        title=new BitmapFont(Gdx.files.classpath("character-creator/title.fnt"));
        LabHud.smooth(copy);
        LabHud.smooth(title);
        copy.getData().setScale(.40f);
        title.getData().setScale(.48f);
        try {
            sound=new VehicleDriveAudio();
        } catch (RuntimeException unavailable) {
            Gdx.app.error("Vehicle audio","Audio device or samples unavailable",unavailable);
        }
        reset(VehicleCourse.Zone.ASPHALT);
        controls=new Controls();
        Gdx.input.setInputProcessor(controls);
        if (contextual && capture==null) Gdx.input.setCursorCatched(true);
        resize(Gdx.graphics.getWidth(),Gdx.graphics.getHeight());
        if (capture!=null) {
            if (contextual) interactionReview=new VehicleInteractionReview(this,capture);
            else review=new VehiclePhysicsReview(this,capture);
        }
    }

    void reset(VehicleCourse.Zone requested) {
        reset(requested,requested==VehicleCourse.Zone.DITCH?16:0);
    }

    void reset(VehicleCourse.Zone requested,float yaw) {
        releaseCourse();
        zone=requested;
        debug=false;
        previousVelocity=impact=0;
        world=new PhysicsWorld(PhysicsConfig.DEFAULT);
        course=new VehicleCourse(world,light,models);
        addCar(zone.x,zone.z,yaw,0,0);
        if (zone==VehicleCourse.Zone.COLLISION) addCar(zone.x+.45f,50,180,1,1);
        else addCar(-7,6,0,1,2);
        avatars=new VehicleAvatars();
        companions.clear();
        var spawn=new Vector3(2.85f,.055f,.55f).rotate(Vector3.Y,yaw).add(zone.x,0,zone.z);
        if (contextual) {
            pilot=CharacterPhysicsActor.createHybrid(world,appearance,spawn);
            player=pilot.seatModel();
            interaction=new VehicleInteraction(world,pilot,cars,this::announce);
            pilotView.reset(yaw-90,-10);
            light.renderer().getRenderableProviders().add(pilot.renderable());
        } else {
            player=avatars.create(appearance);
            walker=new CharacterWalk(world,new Vector3(2.10f,.055f,.42f).rotate(Vector3.Y,yaw).add(zone.x,0,zone.z));
            light.renderer().getRenderableProviders().add(player);
        }
        riding=null;
        playerSeat=-1;
        boarding=null;
        requestInteraction=false;
        pending.clear();
        view.reset();
        announce(zone.label);
    }

    private VehicleRide addCar(float x,float z,float yaw,int lod,int paint) {
        var car=new VehicleRide(world,definition,spec,materials,PhysicsPose.rotated(x,.15f,z,Vector3.Y,yaw),lod,paint,contextual);
        cars.add(car);
        light.renderer().getRenderableProviders().add(car.visual);
        return car;
    }

    private void releaseCourse() {
        if (world==null) return;
        light.renderer().getRenderableProviders().clear();
        if (interaction!=null) interaction.close();
        if (pilot!=null) pilot.close();
        if (contextual && player!=null) player.close();
        for (var car:cars) car.close();
        cars.clear();
        course.close();
        avatars.close();
        world.close();
    }

    private void announce(String message) { toast=message;toastTime=3.0f; }

    private Boarding nearestDoor() {
        if (riding!=null || boarding!=null) return null;
        var position=walker.feet(walkPoint);
        float shortest=2.15f*2.15f;
        Boarding closest=null;
        for (var ride:cars) if (ride.dynamics.body().velocity(sample).len2()<.37f*.37f) {
            ride.dynamics.physicsTransform(sampleCar);
            for (int i=0;i<ride.occupants.length;i++) if (ride.available(i)) {
                var point=definition.seats().get(i).entry().vector().mul(sampleCar);
                float distance=point.dst2(position);
                if (distance<shortest && VehicleAccess.canApproach(world,position,point,walker.id())) {
                    shortest=distance;
                    closest=new Boarding(ride,i);
                }
            }
        }
        return closest;
    }

    private void interact() {
        if (boarding!=null) return;
        if (riding==null) {
            var door=nearestDoor();
            if (door==null) {
                announce("Подойдите к свободной двери");
                return;
            }
            boarding=door;
            door.car().door(door.seat(),true);
            player.enterGesture();
            enterAt=world.tick()+18;
            return;
        }
        if (riding.dynamics.body().velocity(sample).len()>VehicleAccess.EXIT_SPEED) {
            announce("Сначала остановитесь");
            return;
        }
        var exit=VehicleAccess.exit(world,riding.dynamics,definition.seats(),playerSeat,riding.occupancy());
        if (exit==null) {
            announce("У дверей занято");
            return;
        }
        var car=riding;
        car.door(exit.index(),true);
        car.occupant(playerSeat,null);
        car.applyOccupantMass();
        walker.place(exit.feet());
        player.firstPerson(false);
        player.idle();
        riding=null;
        playerSeat=-1;
        if (view.inside()) view.toggle();
        pending.add(new CloseDoor(car,exit.index(),world.tick()+38));
        announce("Вы вышли из машины");
    }

    private void finishBoarding() {
        var door=boarding;
        boarding=null;
        if (!door.car().available(door.seat()) || door.car().dynamics.body().velocity(sample).len()>.48f) {
            door.car().door(door.seat(),false);
            player.idle();
            announce("Машина сдвинулась");
            return;
        }
        riding=door.car();
        playerSeat=door.seat();
        walker.leaveGround();
        riding.occupant(playerSeat,player);
        riding.applyOccupantMass();
        pending.add(new CloseDoor(riding,playerSeat,world.tick()+20));
        announce(riding.isDriver(playerSeat)?"Вы за рулём":"Вы пассажир");
    }

    private void doorEvents() {
        if (boarding!=null && world.tick()>=enterAt) finishBoarding();
        for (int i=pending.size()-1;i>=0;i--) {
            var event=pending.get(i);
            if (event.tick()>world.tick()) continue;
            event.car().door(event.seat(),false);
            if (sound!=null) sound.effect("door",camera,event.car().dynamics.body().position(sample),.49f);
            pending.remove(i);
        }
    }

    private void tick(VehicleDynamics.Input drive,float walkForward,float walkStrafe,boolean run) {
        if (requestInteraction) {
            requestInteraction=false;
            interact();
        }
        doorEvents();
        if (riding==null && boarding==null) walker.tick(walkForward,walkStrafe,view.walkYaw(),run);
        for (var car:cars) {
            car.refreshMass();
            var baseline=car==riding && car.isDriver(playerSeat)?drive:VehicleDynamics.Input.PARKED;
            car.dynamics.tick(baseline);
        }
        if (riding!=null) {
            float velocity=riding.dynamics.signedSpeed();
            if (Math.abs(previousVelocity-velocity)>1.30f && !world.queries().contacts(riding.dynamics.id(),
                CollisionLayer.SOLID).isEmpty()) impact=Math.max(impact,Math.abs(previousVelocity-velocity));
            previousVelocity=velocity;
        } else previousVelocity=0;
    }

    private VehicleDynamics.Input input(float pedal,float steering,boolean handbrake,boolean creep) {
        return new VehicleDynamics.Input(pedal,steering,handbrake,true,creep);
    }

    @Override public void render() {
        long start=System.nanoTime();
        float dt=Math.min(.09f,Gdx.graphics.getDeltaTime());
        if (contextual) {
            if (interactionReview!=null) interactionReview.advance();
            else {
                if (capturedMouse) controls.mouse(Gdx.input.getDeltaX(),Gdx.input.getDeltaY());
                capturedMouse=Gdx.input.isCursorCatched();
                world.advance(dt,this::contextTick);
            }
            if (pilot.feet(sample).y<-9) reset(zone);
        } else if (review==null) {
            float forward=axis(W,S),strafe=axis(D,A);
            boolean shift=Gdx.input.isKeyPressed(SHIFT_LEFT);
            var drive=input(forward,strafe,Gdx.input.isKeyPressed(SPACE),shift);
            world.advance(dt,()->tick(drive,forward,strafe,shift));
            if (riding!=null && riding.dynamics.body().position(sample).y<-9 || riding==null && walker.feet(sample).y<-9) reset(zone);
        } else review.advance();
        toastTime-=dt;
        course.update();
        for (var car:cars) car.update(world.alpha(),dt);
        float cameraDt=interactionReview==null?dt:2*(float)PhysicsConfig.STEP;
        if (contextual) {
            interaction.present(world.alpha());
            pilot.present(world.alpha());
            pilotView.steer(interaction.cameraSteer(pilotView.yaw(),cameraDt));
            pilotView.interpolation(world.alpha());
            pilotView.update(world,pilot,cameraDt);
        } else if (riding==null) {
            player.firstPerson(false);
            walker.interpolate(world.alpha(),walkPoint);
            player.walk(walkPoint,walker.heading(),walker.moving(),dt);
            view.update(world,walker.id(),dt,walkPoint,null,sampleCar,definition.camera("driver-eye"),null,null);
        } else {
            var result=riding.results[playerSeat];
            player.firstPerson(false);
            view.update(world,riding.dynamics.id(),dt,walkPoint,riding.dynamics,riding.pose,
                definition.camera("driver-eye"),definition.seats().get(playerSeat),result==null?null:result.eye());
        }
        updateLamps();
        if (sound!=null) {
            if (impact>0 && riding!=null) sound.impact(camera,riding.dynamics.body().position(sample),impact);
            sound.update(riding==null?null:riding.dynamics,spec.power(),camera,riding!=null && riding.isDriver(playerSeat) && (!contextual || riding.engine),dt);
        }
        impact=0;
        var center=contextual?pilot.feet(walkPoint):view.focus();
        light.sun().setCenter(Math.round(center.x*2)*.5f,1.3f,Math.round(center.z*2)*.5f);
        light.renderer().update(dt);
        light.renderer().renderShadows();
        Gdx.gl.glViewport(0,0,Gdx.graphics.getBackBufferWidth(),Gdx.graphics.getBackBufferHeight());
        ScreenUtils.clear(.60f,.76f,.79f,1,true);
        sky.render(camera,light.sun().direction);
        try {
            if (contextual && pilotView.first()) pilot.presentFirstPerson(pilotView,world.alpha(),cameraDt);
            else if (!contextual && riding!=null && view.inside()) player.firstPerson(true);
            light.renderer().renderColors();
        } finally {
            if (contextual && pilotView.first()) pilot.finishFirstPerson();
            else if (!contextual) player.firstPerson(false);
        }
        if (debug) geometry();
        hud();
        if (review!=null) review.frame(start);
        if (interactionReview!=null) interactionReview.frame(start);
    }

    private void contextTick() {
        for (var command:commands) interaction.command(command);
        commands.clear();
        float forward=(held.contains(W)?1:0)-(held.contains(S)?1:0);
        float right=(held.contains(D)?1:0)-(held.contains(A)?1:0);
        boolean space=held.contains(SPACE);
        interaction.step(forward,right,pilotView.yaw(),pilotView.pitch(),held.contains(SHIFT_LEFT),
            space && !interaction.busy(),space,0);
        riding=interaction.riding();
        playerSeat=interaction.seat();
    }

    private static float axis(int positive,int negative) {
        return (Gdx.input.isKeyPressed(positive)?1:0)-(Gdx.input.isKeyPressed(negative)?1:0);
    }

    private void updateLamps() {
        // Keep only the locally controlled pair in the dynamic light budget.
        boolean active=riding!=null && riding.visual.lights();
        for (var spot:spots) {
            if (active && !spot.active) light.renderer().environment.add(spot.light);
            else if (!active && spot.active) light.renderer().environment.remove(spot.light);
            spot.active=active;
            if (active) {
                lampPosition.set(spot.side*.69f,.906f,2.29f).mul(riding.pose);
                lampDirection.set(spot.side*.07f,-.165f,1).rot(riding.pose).nor();
                spot.light.set(Color.valueOf("fff0ba"),lampPosition,lampDirection,5.1f,38f,8f);
            }
        }
    }

    private static final class TrackSpot {
        final SpotLight light=new SpotLight();
        final float side;
        boolean active;
        TrackSpot(float side) { this.side=side; }
    }

    private void geometry() {
        guides.setProjectionMatrix(camera.combined);
        guides.begin(ShapeRenderer.ShapeType.Line);
        for (var car:cars) for (var wheel:car.dynamics.wheels()) {
            guides.setColor(wheel.grounded?Color.SKY:Color.ORANGE);
            if (wheel.grounded) {
                guides.line(wheel.mount,wheel.contact);
                guides.line(wheel.contact,sample.set(wheel.contact).mulAdd(wheel.normal,.28f+wheel.load*.00006f));
            } else guides.line(wheel.mount,sample.set(wheel.mount).sub(0,wheel.length,0));
        }
        guides.end();
    }

    private void hud() {
        var layout = LabHud.current();
        float w = layout.width(), h = layout.height();
        var car=riding==null?cars.getFirst():riding;
        var body=car.dynamics;
        guides.setProjectionMatrix(layout.project(hudProjection));
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA);
        guides.begin(ShapeRenderer.ShapeType.Filled);
        guides.setColor(.10f,.14f,.11f,.88f);
        guides.rect(16,h-100,326,84);
        guides.rect(16,16,w-32,view.inside()&&riding!=null?32:54);
        if (riding!=null || debug) {
            guides.rect(w-288,h-143,272,127);
            float x=w-270;
            for (var wheel:body.wheels()) {
                guides.setColor(.37f,.41f,.34f,.93f);
                guides.rect(x,h-106,50,5);
                guides.setColor(wheel.grounded?new Color(.72f,.80f,.58f,1):Color.ORANGE);
                guides.rect(x,h-106,50*Math.min(1,wheel.load/6500),5);
                x+=60;
            }
        }
        guides.end();
        Gdx.gl.glDisable(GL20.GL_BLEND);
        batch.setProjectionMatrix(hudProjection);
        batch.begin();
        title.setColor(Color.valueOf("f4e9c9"));
        copy.setColor(Color.valueOf("efe7d1"));
        title.draw(batch,"Деревенский автополигон",29,h-29);
        copy.draw(batch,zone.label+"  ·  "+definition.label(),29,h-66);
        if (contextual) {
            copy.draw(batch,interaction.hint(),28,59,w-56,com.badlogic.gdx.utils.Align.left,true);
            copy.setColor(Color.valueOf("bdbd9f"));
            copy.draw(batch,"1–5  Участок   Tab  Образ   B  Загрузить   R  Сброс   F11  Экран",28,34);
        } else if (view.inside() && riding!=null) {
            copy.draw(batch,"WASD  Движение    F  Выйти    C  Камера    L  Фары    H  Сигнал    Пробел  Ручник    F11  Экран",28,37);
        } else {
            copy.draw(batch,"WASD  Движение    F  Дверь    C  Камера    L  Фары    H  Сигнал    Пробел  Ручник    Мышь  Осмотр",28,59);
            copy.setColor(Color.valueOf("bdbd9f"));
            copy.draw(batch,"1–5  Участок    G / J  Груз    P  Пассажиры    Tab  Образ    B  Загрузить    V  Контакты    R  Сброс    F11  Экран",28,35);
        }
        if (riding!=null || debug) {
            title.draw(batch,String.format(Locale.ROOT,"%03d км/ч   %s",Math.round(Math.abs(body.signedSpeed())*3.6f),
                body.gear()<0?"R":Integer.toString(body.gear())),w-268,h-30);
            copy.setColor(Color.valueOf("efe7d1"));
            copy.draw(batch,String.format(Locale.ROOT,"%d об/мин · %.0f кг · груз %.0f кг",
                Math.round(body.rpm()),body.mass(),body.cargoKg()),w-268,h-68);
            var names=new StringBuilder();
            for (var wheel:body.wheels()) {
                if (!names.isEmpty()) names.append(" / ");
                names.append(wheel.surface==null?"—":surfaceName(wheel.surface.id()));
            }
            copy.draw(batch,names,w-270,h-113);
        }
        if (toastTime>0) {
            copy.setColor(Color.valueOf("f4efda"));
            copy.draw(batch,toast,28,95);
        }
        batch.end();
    }

    private static String surfaceName(String id) {
        return switch (id) {
            case "asphalt"->"асф";
            case "soil"->"грн";
            case "mud"->"грз";
            case "grass"->"трв";
            case "gravel"->"грв";
            default->"твд";
        };
    }

    @Override public void resize(int width,int height) {
        camera.viewportWidth=width;camera.viewportHeight=height;camera.update();
    }

    private void cargo(boolean changePlace) {
        var car=riding==null?cars.getFirst():riding;
        boolean changed=changePlace?car.moveCargo():car.changeCargo();
        announce(changed?"Груз "+Math.round(car.dynamics.cargoKg())+" кг · "+car.cargoLabel():"Для изменения груза остановитесь");
    }

    private void fill() {
        var car=riding==null?cars.getFirst():riding;
        if (contextual && interaction.busy() || car.dynamics.body().velocity(sample).len()>.38f) {
            announce("Для пассажиров остановитесь");
            return;
        }
        boolean add=true;
        for (int i=0;i<car.occupants.length;i++) {
            if (!car.isDriver(i) && car.occupants[i]!=null && car.occupants[i]!=player) add=false;
        }
        var renders=light.renderer().getRenderableProviders();
        int[] variants={1,2,5,4,3};
        for (int i=0;i<car.occupants.length;i++) if (!car.isDriver(i) && car.occupants[i]!=player) {
            if (add && car.available(i)) {
                while (companions.size()<=i) companions.add(avatars.create(VehiclePreparationLab.example(variants[companions.size()%variants.length])));
                var person=companions.get(i);
                boolean used=false;
                for (var ride:cars) for (var occupant:ride.occupants) used|=occupant==person;
                if (used) {
                    person=avatars.create(VehiclePreparationLab.example(variants[i%variants.length]));
                    companions.set(i,person);
                }
                car.occupant(i,person);
                renders.add(person);
            } else if (!add && !car.available(i)) {
                renders.removeValue(car.occupants[i],true);
                car.occupant(i,null);
            }
        }
        car.applyOccupantMass();
        announce(add?"Пассажиры в салоне":"Пассажиры вышли");
    }

    private void appearance(CharacterAppearance next) {
        if (contextual && interaction.busy()) return;
        if (contextual) pilot.appearance(next);
        player.appearance(next);
        appearance=next;
        if (riding!=null) riding.profileChanged();
    }

    private void loadAppearance() {
        for (String file:new String[]{"confirmed.json","profile.json"}) {
            try {
                appearance(AppearanceFile.read(Path.of("game/saves/character",file)));
                announce("Образ загружен из редактора");
                return;
            } catch (IOException|IllegalArgumentException unavailable) {
                // A missing confirmed file may have a working preview beside it.
            }
        }
        announce("Сохранённый образ не найден");
    }

    private void action(int key) {
        if (contextual) switch (key) {
            case E -> { commands.add(VehicleInteraction.Command.DOOR); return; }
            case F -> { commands.add(VehicleInteraction.Command.BOARD); return; }
            case I -> { commands.add(VehicleInteraction.Command.IGNITION); return; }
            case C -> { pilotView.toggle(); return; }
            case ESCAPE -> {
                if (interaction.busy() && !interaction.seated()) {
                    commands.add(VehicleInteraction.Command.CANCEL);
                    return;
                }
            }
            default -> { }
        }
        if (key>=NUM_1 && key<=NUM_5) reset(VehicleCourse.Zone.values()[key-NUM_1]);
        else switch (key) {
            case F -> requestInteraction=true;
            case C -> { if (riding!=null) view.toggle(); }
            case R -> reset(zone);
            case V -> debug=!debug;
            case G -> cargo(false);
            case J -> cargo(true);
            case P -> fill();
            case K -> { var car=riding==null?cars.getFirst():riding; car.visual.paint(car.visual.paint()+1); }
            case L -> { var car=riding==null?cars.getFirst():riding;car.visual.lights(!car.visual.lights()); }
            case H -> { if (sound!=null && riding!=null) sound.effect("horn",camera,riding.dynamics.body().position(sample),.72f); }
            case M -> { if (sound!=null) sound.mute(); }
            case U,I -> {
                var car=riding==null?cars.getFirst():riding;
                if (car.dynamics.body().velocity(sample).len()<.44f) car.togglePanel(key==U?"Hood":"Trunk");
            }
            case TAB -> {
                profile=(profile+1)%6;
                appearance(VehiclePreparationLab.example(profile));
                announce("Образ "+(profile+1)+" из 6");
            }
            case B -> loadAppearance();
            case F12 -> FrameCapture.save(SHOTS.resolve("drive-"+System.currentTimeMillis()+".png"));
            case ESCAPE -> Gdx.app.exit();
            default -> { }
        }
    }

    private final class Controls extends InputAdapter {
        private int x,y;
        @Override public boolean keyDown(int key) {
            if (!contextual || held.add(key) && !interaction.cancelApproach()) action(key);
            return true;
        }
        @Override public boolean keyUp(int key) { held.remove(key); return true; }
        void mouse(int dx,int dy) { if (contextual) pilotView.look(dx,dy); }
        @Override public boolean touchDown(int sx,int sy,int pointer,int button) {
            if (contextual) interaction.cancelApproach();
            x=sx;y=sy;
            return true;
        }
        @Override public boolean touchDragged(int sx,int sy,int pointer) {
            view.orbit(sx-x,sy-y,riding!=null);
            x=sx;y=sy;
            return true;
        }
        @Override public boolean scrolled(float sx,float sy) {
            if (contextual && (sx!=0 || sy!=0) && interaction.cancelApproach()) return true;
            if (contextual) pilotView.zoom(sy); else view.zoom(sy);
            return true;
        }
    }

    void inputKey(int key,boolean press) { if (press) controls.keyDown(key); else controls.keyUp(key); }
    void inputMouse(int dx,int dy) { controls.mouse(dx,dy); }
    void inputStep() { contextTick(); world.stepOne(); }
    CharacterPhysicsActor pilot() { return pilot; }
    VehicleInteraction interaction() { return interaction; }
    PerspectiveCamera camera() { return camera; }

    VehicleRide primary() { return cars.getFirst(); }
    PhysicsWorld world() { return world; }
    boolean seated() { return riding!=null; }
    void proofInteraction() { requestInteraction=true; }
    void proofCamera() { if (riding!=null) view.toggle(); }
    void proofLook(float yaw,float pitch,float distance) { view.adjustForProof(yaw,pitch,distance); }
    void proofProfile(int selected) { appearance(VehiclePreparationLab.example(selected)); }
    void proofFill() { fill(); }
    void proofCargo() { cargo(false); }
    void proofHeadlamps() { action(L); }
    void proofDebug() { debug=!debug; }

    void proofTick(float pedal,float steer,boolean handbrake,float walkFrom,float walkSide) {
        tick(input(pedal,steer,handbrake,false),walkFrom,walkSide,false);
        world.stepOne();
    }

    @Override public void dispose() {
        releaseCourse();
        if (review!=null) review.close();
        if (sound!=null) sound.close();
        if (copy!=null) copy.dispose();
        if (title!=null) title.dispose();
        if (batch!=null) batch.dispose();
        if (guides!=null) guides.dispose();
        if (sky!=null) sky.close();
        if (light!=null) light.close();
    }
}
