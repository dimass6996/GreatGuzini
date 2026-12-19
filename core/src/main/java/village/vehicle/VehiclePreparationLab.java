package village.vehicle;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.InputMultiplexer;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Cubemap;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.graphics.g3d.environment.DirectionalLight;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.ScreenUtils;
import net.mgsx.gltf.scene3d.attributes.PBRCubemapAttribute;
import net.mgsx.gltf.scene3d.attributes.PBRFloatAttribute;
import net.mgsx.gltf.scene3d.utils.IBLBuilder;
import village.character.AppearanceFile;
import village.character.CharacterAppearance;
import village.character.VehicleAvatars;
import village.render.Daylight;
import village.render.SkyBackdrop;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static village.character.CharacterAppearance.Measure;

public final class VehiclePreparationLab extends ApplicationAdapter {
    private static final String DATA="vehicle-lab/vaz2106.json";
    private static final List<Integer> FILL_PROFILES=List.of(0,1,5,3);
    private final Path models,capture;
    private VehicleDefinition definition;
    private VehicleVisual vehicle;
    private VehicleYard yard;
    private VehicleUi ui;
    private Daylight light;
    private SkyBackdrop sky;
    private Cubemap skyReflection;
    private ShapeRenderer guides;
    private PerspectiveCamera camera;
    private VehicleAvatars avatars;
    private VehicleAvatars.Person[] people;
    private CharacterAppearance[] appearances;
    private VehicleSeatFit.Fit[] fits;
    private VehicleAvatars.SeatResult[] results;
    private Vector3[] steeringSockets;
    private boolean[] seated,exited;
    private float[] slide,lift;
    private VehicleReview review;
    private final Vector3 focus=new Vector3(0,.95f,0), desiredFocus=new Vector3(0,.95f,0);
    private float yaw=47,pitch=17,distance=7.6f,lookYaw,lookPitch;
    private float idealYaw=47,idealPitch=17,idealDistance=7.6f,steeringInput,lastSteer;
    private int selected,driver;
    private float wheelOverlap;
    private boolean interior,debug,dirty=true;
    private boolean shadows=true;
    private String cabinCamera="driver-eye";
    private VehicleControlFit.Controls driverControls;
    private boolean observeDriver;
    private String notification="";
    private float messageTime;

    public VehiclePreparationLab(Path models,Path capture) {
        this.models=models;
        this.capture=capture;
    }

    @Override public void create() {
        definition=VehicleDefinition.load(Gdx.files.classpath(DATA));
        driver=definition.seats().indexOf(definition.seats().stream()
            .filter(VehicleDefinition.Seat::driver).findFirst().orElseThrow());
        camera=new PerspectiveCamera(38,900,720);
        camera.near=.04f;
        camera.far=85;
        light=new Daylight(camera,1536,12.4f);
        light.sun().set(Color.valueOf("fff1d2"),.55f,-.79f,-.37f);
        light.sun().intensity=1.81f;
        light.sun().updateColor();
        light.sun().setCenter(0,.39f,-.17f);
        light.renderer().environment.set(ColorAttribute.createAmbientLight(.48f,.52f,.59f,1));
        light.renderer().environment.set(new PBRFloatAttribute(PBRFloatAttribute.ShadowBias,.00165f));
        light.renderer().environment.add(new DirectionalLight().set(new Color(.35f,.38f,.43f,1),-.45f,-.39f,.79f));
        var reflection=IBLBuilder.createOutdoor(light.sun());
        reflection.lights.clear();
        reflection.renderSun=false;
        reflection.farSkyColor.set(Color.valueOf("b8d5f1"));
        reflection.nearSkyColor.set(Color.valueOf("ecece2"));
        reflection.nearGroundColor.set(Color.valueOf("a69d81"));
        reflection.farGroundColor.set(Color.valueOf("696c53"));
        try {
            skyReflection=reflection.buildRadianceMap(6);
        } finally {
            reflection.dispose();
        }
        reflections(true);
        sky=new SkyBackdrop();
        yard=new VehicleYard(models,light);
        vehicle=new VehicleVisual(definition);
        light.renderer().getRenderableProviders().add(vehicle);
        guides=new ShapeRenderer();
        avatars=new VehicleAvatars();
        int n=definition.seats().size();
        people=new VehicleAvatars.Person[n];
        appearances=new CharacterAppearance[n];
        Arrays.setAll(appearances,i->example(0));
        fits=new VehicleSeatFit.Fit[n];
        results=new VehicleAvatars.SeatResult[n];
        seated=new boolean[n];
        exited=new boolean[n];
        slide=new float[n];
        lift=new float[n];
        ui=new VehicleUi(this);
        resize(Gdx.graphics.getWidth(),Gdx.graphics.getHeight());
        Gdx.input.setInputProcessor(new InputMultiplexer(ui.stage(),new Interaction()));
        if (capture!=null) review=new VehicleReview(this,ui,capture);
    }

    VehicleDefinition definition() { return definition; }
    VehicleVisual vehicle() { return vehicle; }
    CharacterAppearance appearance() { return appearances[selected]; }
    boolean isSeated() { return seated[selected]; }
    int seatIndex() { return selected; }
    boolean debug() { return debug; }
    float steeringInput() { return steeringInput; }
    float slideInput() { return slide[selected]; }
    float liftInput() { return lift[selected]; }

    int occupied() {
        int count=0;
        for (boolean access:seated) if (access) count++;
        return count;
    }

    String status() {
        if (messageTime>0) return notification;
        if (vehicle.isOriginal()) return "Исходная поверхность Rodin · просмотр с уменьшенной сеткой";
        if (!isSeated()) return "Колёсная база "+String.format(Locale.forLanguageTag("ru"),"%.2f",definition.wheelbase())
            +" м\nБагажник "+Math.round(definition.cargo().volume()*1_000)+" л";
        var fit=fits[selected];
        return fit==null?"Посадка":String.format(Locale.ROOT,"До крыши %.0f см · место %d из %d\nШирина модели %.0f%%",
            fit.roofGap()*100,selected+1,seated.length,fit.scale().x*100);
    }

    void selectSeat(int number) {
        selected=number;
        ui.refresh();
    }

    void profile(int index) {
        messageTime=0;
        appearances[selected]=example(index);
        if (people[selected]!=null) people[selected].appearance(appearances[selected]);
        dirty=true;
        ui.refresh();
    }

    static CharacterAppearance example(int index) {
        var base=VehicleAvatars.preset(index%3);
        return switch(index) {
            case 0 -> base.with(Measure.HEIGHT,.06f);
            case 1 -> base.with(Measure.HEIGHT,-1);
            case 2 -> base.with(Measure.HEIGHT,1);
            case 3 -> base.with(Measure.MASS,1).with(Measure.TORSO_WIDTH,.93f).with(Measure.TORSO_DEPTH,.85f);
            case 4 -> base.with(Measure.BELLY,1).with(Measure.MASS,.75f).with(Measure.ARM_LENGTH,-1);
            case 5 -> base.with(Measure.HEAD_SIZE,1).with(Measure.HEAD_WIDTH,.79f).with(Measure.HEAD_HEIGHT,.83f);
            default -> throw new IllegalArgumentException("Profile "+index);
        };
    }

    void measure(Measure measure,float value) {
        appearances[selected]=appearance().with(measure,value);
        dirty=true;
    }

    void load() {
        load(Path.of("game/saves/character"));
    }

    boolean load(Path directory) {
        for (String file:List.of("confirmed.json","profile.json")) {
            try {
                var value=AppearanceFile.read(directory.resolve(file));
                // Reuse the wardrobe's validation as soon as the profile is used.
                person(selected).appearance(value);
                appearances[selected]=value;
                dirty=true;
                message("Образ загружен из редактора");
                ui.refresh();
                return true;
            } catch (IOException|IllegalArgumentException ignored) {
                continue;
            }
        }
        message("Подходящее сохранение не найдено");
        return false;
    }

    private VehicleAvatars.Person person(int index) {
        if (people[index]==null) people[index]=avatars.create(appearances[index]);
        return people[index];
    }

    void toggleOccupant() {
        occupant(selected,!seated[selected],true);
        dirty=true;
        ui.refresh();
    }

    void occupant(int index,boolean occupied,boolean showExit) {
        seated[index]=occupied;
        exited[index]=!occupied && showExit;
        if (occupied || showExit) person(index);
        if (showExit) {
            var door=definition.seats().get(index).door();
            for (int j=0;j<definition.joints().size();j++) {
                if (definition.joints().get(j).node().equals(door)) vehicle.open(j,true);
            }
        }
        dirty=true;
    }

    void fill() {
        boolean add=occupied()<seated.length;
        for (int i=0;i<seated.length;i++) {
            if (add && !seated[i]) appearances[i]=example(FILL_PROFILES.get(i%FILL_PROFILES.size()));
            occupant(i,add,false);
        }
        ui.refresh();
    }

    void toggleJoint(int i) { vehicle.open(i,!vehicle.open(i)); ui.refresh(); }
    void openAll(boolean value) { vehicle.all(value); ui.refresh(); }
    void paint(int color) { vehicle.paint(color); ui.refresh(); }
    void toggleRaw() { vehicle.original(!vehicle.isOriginal()); dirty=true; ui.refresh(); }
    void cycleLod() { vehicle.lod(vehicle.lod()+1); dirty=true; ui.refresh(); }
    void toggleDebug() { debug=!debug; ui.refresh(); }
    void toggleLights() { vehicle.lights(!vehicle.lights()); ui.refresh(); }
    void spin() { vehicle.spin(120); }

    void reflections(boolean enabled) {
        var environment=light.renderer().environment;
        if (enabled) environment.set(PBRCubemapAttribute.createSpecularEnv(skyReflection));
        else environment.remove(PBRCubemapAttribute.SpecularEnv);
    }

    void shadows(boolean enabled) { shadows=enabled; }

    void steerSlider(double value) {
        steeringInput=(float)value*33;
        vehicle.steer(steeringInput);
    }

    void slide(double value) { slide[selected]=(float)value; dirty=true; }
    void lift(double value) { lift[selected]=(float)value; dirty=true; }

    private void message(String text) {
        notification=text;
        messageTime=3.0f;
    }

    void view(String key) {
        observeDriver=key.equals("hands") || key.equals("instruments");
        interior=key.equals("inside") || observeDriver;
        cabinCamera=key.equals("instruments")?"instruments":observeDriver?"passenger-eye":"driver-eye";
        vehicle.cutaway(key.equals("top"));
        lookYaw=0;
        lookPitch=0;
        desiredFocus.set(0,.88f,0);
        switch (key) {
            case "inside","hands","instruments" -> { }
            case "lamps" -> {
                viewAngle(13,10,3.8f);
                desiredFocus.set(.10f,.94f,2.01f);
            }
            case "wheel" -> {
                viewAngle(73,13,3.9f);
                desiredFocus.set(.86f,.47f,1.42f);
            }
            case "tail-lamps" -> {
                viewAngle(165,13,3.8f);
                desiredFocus.set(.11f,.86f,-2.00f);
            }
            case "top" -> viewAngle(30,74,6.65f);
            case "fit" -> { viewAngle(112,17,6.2f); desiredFocus.set(.10f,1.02f,.06f); }
            case "front" -> viewAngle(0,8,7.15f);
            case "rear" -> viewAngle(180,9,7.15f);
            case "side" -> viewAngle(90,8,7.6f);
            case "cargo" -> {
                viewAngle(153,28,5.25f);
                desiredFocus.set(0,.85f,-1.00f);
                vehicle.open(5,true);
            }
            default -> viewAngle(47,17,7.6f);
        }
        dirty=true;
    }

    void viewAngle(float yaw,float pitch,float distance) {
        idealYaw=yaw;
        idealPitch=pitch;
        idealDistance=distance;
    }

    void settle() {
        yaw=idealYaw; pitch=idealPitch; distance=idealDistance; focus.set(desiredFocus);
        vehicle.settle();
        dirty=true;
    }

    VehicleSeatFit.Fit fit(int index) { return fits[index]; }
    VehicleAvatars.SeatResult result(int index) { return results[index]; }

    float wheelOverlap() { return wheelOverlap; }

    private void arrange() {
        var providers=light.renderer().getRenderableProviders();
        for (int i=0;i<people.length;i++) {
            if (people[i]!=null && !people[i].appearance().equals(appearances[i])) {
                people[i].appearance(appearances[i]);
            }
        }
        for (int i=0;i<people.length;i++) {
            var person=people[i];
            var seat=definition.seats().get(i);
            if (person==null) continue;
            providers.removeValue(person,true);
            if (vehicle.isOriginal()) continue;
            if (seated[i]) {
                VehicleAvatars.Envelope nextTo=null;
                float closest=Float.POSITIVE_INFINITY;
                boolean behind=false;
                for (int j=0;j<seated.length;j++) if (i!=j && seated[j]) {
                    var other=definition.seats().get(j).anchor();
                    float lateral=Math.abs(other.x()-seat.anchor().x());
                    if (Math.abs(other.z()-seat.anchor().z())<.35f && lateral<closest) {
                        nextTo=people[j].envelope();
                        closest=lateral;
                    }
                    behind|=other.z()<seat.anchor().z()-.35f && lateral<.38f;
                }
                var fit=VehicleSeatFit.solve(seat,person.envelope(),nextTo,behind,slide[i],lift[i],
                    lean->person.headHeight((float)lean));
                VehicleControlFit.Controls controls;
                if (seat.driver()) {
                    var driving=VehicleControlFit.fitDriver(person,fit,seat,vehicle);
                    fit=driving.fit();
                    controls=driving.controls();
                    driverControls=controls;
                } else controls=VehicleControlFit.solve(person,fit,seat,vehicle);
                fits[i]=fit;
                poseOccupant(i,controls);
                vehicle.seat(seat.node(),fit.pelvis().x-seat.anchor().x(),fit.slide(),fit.lift());
                boolean blocksEye=observeDriver?seat.anchor().x()*definition.seats().get(driver).anchor().x()<0
                    && Math.abs(seat.anchor().z()-definition.seats().get(driver).anchor().z())<.35f:i==driver;
                if (!interior || !blocksEye) providers.add(person);
            } else {
                vehicle.seat(seat.node(),0,0,0);
                if (exited[i]) {
                    person.stand(seat.exit().vector(),i%2==0?35:-35);
                    providers.add(person);
                }
            }
        }
        if (!seated[driver] && !vehicle.isOriginal()) {
            vehicle.controls(Vector3.Zero,Vector3.Zero);
            steeringSockets=null;
            wheelOverlap=0;
            driverControls=null;
        }
        dirty=false;
        lastSteer=vehicle.steering();
    }

    private void poseOccupant(int index,VehicleControlFit.Controls controls) {
        var seat=definition.seats().get(index);
        var fit=fits[index];
        var person=people[index];
        if (seat.driver()) {
            vehicle.controls(controls.wheel(),controls.pedals());
            steeringSockets=controls.hands();
            wheelOverlap=controls.wheelOverlap();
        }
        results[index]=person.sit(fit.pelvis(),fit.scale(),fit.lean(),controls.hands(),controls.feet(),
            seat.floor(),fit.minX(),fit.maxX(),fit.torsoDepth());
    }

    @Override public void resize(int width,int height) {
        if (ui!=null) ui.size(width,height);
    }

    @Override public void render() {
        long start=System.nanoTime();
        if (review!=null) review.startFrame();
        float elapsed=Math.min(.05f,Gdx.graphics.getDeltaTime());
        messageTime-=elapsed;
        vehicle.update(elapsed);
        if (dirty) arrange();
        else if (!vehicle.isOriginal() && seated[driver] && Math.abs(lastSteer-vehicle.steering())>.45f) {
            poseOccupant(driver,VehicleControlFit.regrip(people[driver],fits[driver],vehicle,driverControls));
            lastSteer=vehicle.steering();
        }
        for (int i=0;i<people.length;i++) if (exited[i] && people[i]!=null) people[i].update(elapsed);
        updateCamera(elapsed);
        light.renderer().update(elapsed);
        if (shadows) light.renderer().renderShadows();
        else light.renderer().environment.shadowMap=null;
        int w=Gdx.graphics.getBackBufferWidth(),h=Gdx.graphics.getBackBufferHeight();
        Gdx.gl.glViewport(0,0,w,h);
        ScreenUtils.clear(PAPER_R,PAPER_G,PAPER_B,1,true);
        int startX=Math.round((float)ui.left()*w/Gdx.graphics.getWidth());
        Gdx.gl.glViewport(startX,0,w-startX,h);
        sky.render(camera,light.sun().direction);
        light.renderer().renderColors();
        if (debug && !vehicle.isOriginal()) drawGuides();
        Gdx.gl.glViewport(0,0,w,h);
        ui.draw(elapsed);
        if (review!=null) review.finishFrame(start);
    }

    private static final float PAPER_R=.95f,PAPER_G=.917f,PAPER_B=.843f;

    private void updateCamera(float elapsed) {
        float blend=1-(float)Math.exp(-9*elapsed);
        camera.viewportWidth=Math.max(1,Gdx.graphics.getWidth()-ui.left());
        camera.viewportHeight=Gdx.graphics.getHeight();
        camera.up.set(Vector3.Y);
        if (interior) {
            var viewpoint=definition.camera(cabinCamera);
            camera.fieldOfView=viewpoint.fieldOfView();
            camera.near=.024f;
            camera.position.set(!observeDriver && seated[driver] && results[driver]!=null?results[driver].eye():viewpoint.eye().vector());
            if (viewpoint.eyeSpace()!=null) clampEye(camera.position,viewpoint.eyeSpace());
            camera.direction.set(viewpoint.target().vector()).sub(viewpoint.eye().vector())
                .rotate(Vector3.Y,lookYaw).rotate(Vector3.X,lookPitch).nor();
        } else {
            yaw=MathUtils.lerp(yaw,idealYaw,blend);
            pitch=MathUtils.lerp(pitch,idealPitch,blend);
            distance=MathUtils.lerp(distance,idealDistance,blend);
            focus.lerp(desiredFocus,blend);
            camera.fieldOfView=38;
            camera.near=.04f;
            float ground=distance*MathUtils.cosDeg(pitch);
            camera.position.set(focus).add(ground*MathUtils.sinDeg(yaw),distance*MathUtils.sinDeg(pitch),ground*MathUtils.cosDeg(yaw));
            camera.lookAt(focus);
        }
        camera.update();
    }

    private static void clampEye(Vector3 point,VehicleDefinition.Bounds bounds) {
        point.set(MathUtils.clamp(point.x,bounds.min().x(),bounds.max().x()),
            MathUtils.clamp(point.y,bounds.min().y(),bounds.max().y()),
            MathUtils.clamp(point.z,bounds.min().z(),bounds.max().z()));
    }

    private void guideBox(BoundingBox box) {
        guides.box(box.min.x,box.min.y,box.max.z,box.getWidth(),box.getHeight(),box.getDepth());
    }

    private void drawGuides() {
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
        guides.setProjectionMatrix(camera.combined);
        guides.begin(ShapeRenderer.ShapeType.Line);
        guides.setColor(.96f,.71f,.27f,1);
        for (var c:definition.colliders()) {
            var p=c.center();var d=c.size();
            guides.box(p.x()-d.x()/2,p.y()-d.y()/2,p.z()+d.z()/2,d.x(),d.y(),d.z());
        }
        var a=definition.cargo().min();var b=definition.cargo().max();
        guides.setColor(.26f,.89f,.82f,1);
        guides.box(a.x(),a.y(),b.z(),b.x()-a.x(),b.y()-a.y(),b.z()-a.z());
        for (var s:definition.seats()) {
            guides.setColor(.45f,.97f,.57f,1);
            marker(s.anchor().vector(),.13f);
            guides.setColor(.4f,.78f,1,1);
            guides.line(s.entry().vector(),s.exit().vector());
            marker(s.exit().vector(),.14f);
            for (var foot:s.feet()) marker(foot.vector(),.07f);
        }
        guides.setColor(.98f,.38f,.46f,1);
        for (var grip:steeringSockets==null?vehicle.handTargets():steeringSockets) marker(grip,.075f);
        for (int i=0;i<seated.length;i++) if (seated[i] && results[i]!=null) {
            var seat=definition.seats().get(i);
            var pose=results[i];
            var fit=fits[i];
            guides.setColor(.91f,.72f,.28f,1);
            float rear=Math.min(seat.anchor().z()-.32f,fit.pelvis().z-.30f);
            guides.box(fit.minX(),seat.floor(),seat.frontLimit(),fit.maxX()-fit.minX(),
                seat.roof()-seat.floor(),seat.frontLimit()-rear);
            guides.setColor(.41f,.84f,1,1);
            guideBox(pose.head());
            guides.setColor(.50f,1,.67f,1);
            guideBox(pose.torso());
        }
        guides.end();
        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
    }

    private void marker(Vector3 point,float r) {
        guides.line(point.x-r,point.y,point.z,point.x+r,point.y,point.z);
        guides.line(point.x,point.y-r,point.z,point.x,point.y+r,point.z);
        guides.line(point.x,point.y,point.z-r,point.x,point.y,point.z+r);
    }

    private final class Interaction extends InputAdapter {
        private int x,y;
        private boolean drag;
        @Override public boolean touchDown(int sx,int sy,int pointer,int button) {
            if (sx<ui.left() || button!=Input.Buttons.LEFT) return false;
            drag=true;
            x=sx;y=sy;
            return true;
        }
        @Override public boolean touchDragged(int sx,int sy,int pointer) {
            if(!drag) return false;
            if(interior) {
                lookYaw=MathUtils.clamp(lookYaw+(sx-x)*.24f,-110,110);
                lookPitch=MathUtils.clamp(lookPitch+(sy-y)*.20f,-45,60);
            } else {
                idealYaw-=(sx-x)*.39f;
            idealPitch=MathUtils.clamp(idealPitch+(sy-y)*.28f,2,76);
            }
            x=sx;y=sy;
            return true;
        }
        @Override public boolean touchUp(int x,int y,int pointer,int button) { boolean active=drag; drag=false; return active; }
        @Override public boolean scrolled(float sx,float sy) {
            if (Gdx.input.getX()<ui.left() || interior) return false;
            idealDistance=MathUtils.clamp(idealDistance*(1+sy*.1f),3.0f,17);
            return true;
        }
        @Override public boolean keyDown(int key) {
            if (key==Input.Keys.ESCAPE && interior) { view("orbit"); return true; }
            return false;
        }
    }

    @Override public void dispose() {
        if (review!=null) review.close();
        if (ui!=null) ui.close();
        if (guides!=null) guides.dispose();
        if (avatars!=null) avatars.close();
        if (vehicle!=null) vehicle.close();
        if (yard!=null) yard.close();
        if (sky!=null) sky.close();
        if (light!=null) light.close();
        if (skyReflection!=null) skyReflection.dispose();
    }
}
