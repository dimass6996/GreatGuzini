package village.character;

import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.Vector3;
import village.controls.TravelFrame;
import village.physics.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class CharacterPhysicsCamera {
    private static final PhysicsShape.Sphere CAST=new PhysicsShape.Sphere(.105f);
    private static final PhysicsQueries.Filter OBSTACLES=new PhysicsQueries.Filter(
        CollisionLayer.SOLID&~CollisionLayer.CHARACTER.bit(),0);
    final PerspectiveCamera view;
    private static final Path SETTINGS=Path.of("game/saves/character/first-person.json");
    private final float thirdPersonFov;
    static final float MIN_FOV=58, MAX_FOV=100, DEFAULT_FOV=90;
    static final float MAX_LOOK_DOWN=-86;
    private static final float MAX_LOOK_UP=74;
    private float fov=DEFAULT_FOV,bobIntensity=.40f,bob;
    private float alpha=1;
    private RagdollSettings defaults;
    private final Vector3 focus=new Vector3(),wish=new Vector3(),head=new Vector3(),direction=new Vector3();
    private final Vector3 safe=new Vector3(),floorNormal=new Vector3(),speed=new Vector3();
    float yaw=-24,pitch=-10;
    private float distance=4.5f,roll,lastY,zoomMix=1;
    private boolean first,initialized;

    CharacterPhysicsCamera() { this(new PerspectiveCamera(65,1280,720)); }
    public CharacterPhysicsCamera(PerspectiveCamera view) {
        this.view=view;
        thirdPersonFov=view.fieldOfView;
        view.near=.042f;
        view.far=108;
    }

    float fov() { return fov; }
    void fov(float value) { fov=Math.clamp(value,MIN_FOV,MAX_FOV); }
    float bobIntensity() { return bobIntensity; }
    void bobIntensity(float value) { bobIntensity=Math.clamp(value,0,1); }
    public void interpolation(float value) { alpha=value; }

    public void loadPreferences() {
        if (!Files.isRegularFile(SETTINGS)) return;
        try {
            var json=new com.badlogic.gdx.utils.JsonReader().parse(Files.readString(SETTINGS));
            float field=json.getFloat("verticalFov"), sway=json.getFloat("bob");
            if (!Float.isFinite(field) || !Float.isFinite(sway)) throw new IllegalArgumentException("Invalid first person settings");
            fov(field);
            bobIntensity(sway);
        } catch (IOException | RuntimeException invalid) {
            com.badlogic.gdx.Gdx.app.error("Character Camera","Invalid "+SETTINGS,invalid);
        }
    }

    String savePreferences() {
        try {
            Files.createDirectories(SETTINGS.getParent());
            Files.writeString(SETTINGS,"""
                {
                  "verticalFov": %s,
                  "bob": %s
                }
                """.formatted(fov,bobIntensity));
            return "Настройки сохранены";
        } catch (IOException failure) {
            com.badlogic.gdx.Gdx.app.error("Character Camera","Cannot save "+SETTINGS,failure);
            return "Ошибка сохранения";
        }
    }

    public float yaw() { return yaw; }
    public float pitch() { return pitch; }
    public void steer(float degrees) { yaw+=degrees; }

    public void update(PhysicsWorld world, CharacterPhysicsActor actor, float dt) {
        if (defaults==null) defaults=new RagdollSettings(com.badlogic.gdx.Gdx.files.classpath("character-physics/rig.json"));
        update(world,actor,defaults,dt);
    }

    public boolean first() { return first; }
    public void toggle() {
        first=!first;
        if (first) {
            // Enter first person at the eyes, without traversing the third-person arm.
            zoomMix=0;
            initialized=false;
        }
    }
    public void look(float dx,float dy) { yaw=TravelFrame.yawAfterMouse(yaw,dx,.22f);pitch=Math.clamp(pitch-dy*.18f,MAX_LOOK_DOWN,MAX_LOOK_UP); }
    public void zoom(float delta) { distance=Math.clamp(distance+delta*.42f,2,9); }

    public void reset(float yaw,float pitch) {
        this.yaw=yaw;this.pitch=pitch;roll=bob=0;initialized=false;zoomMix=first?0:1;
    }

    void update(PhysicsWorld world,CharacterPhysicsActor actor,RagdollSettings tuning,float dt) {
        var smooth=(float)(1-Math.exp(-11*Math.max(.001,dt)));
        if (first) actor.firstPersonSocket(head);
        else actor.eye(head);
        actor.velocity(speed);
        boolean mounted=actor.state()==CharacterPhysicsActor.State.CONTEXT;
        int cabinId=actor.contextVehicle();
        var obstacles=mounted?new PhysicsQueries.Filter(OBSTACLES.mask(),cabinId):OBSTACLES;
        boolean hybrid=actor.state()==CharacterPhysicsActor.State.HYBRID;
        float effectivePitch=Math.clamp(pitch,MAX_LOOK_DOWN,MAX_LOOK_UP);
        view.fieldOfView=first?fov:thirdPersonFov;
        direction.set(Vector3.Z).rotate(Vector3.X,-effectivePitch).rotate(Vector3.Y,yaw).nor();
        if (!initialized) {
            focus.set(head);lastY=head.y;
        }
        float sudden=Math.clamp(head.y-lastY,-.12f,.12f);
        lastY=head.y;
        float horizontal=(float)Math.hypot(speed.x,speed.z);
        double phase=actor.gaitPhase(alpha)*Math.PI*2;
        float stride=hybrid && actor.grounded() && first?Math.clamp((horizontal-.14f)/1.7f,0,1):0;
        float magnitude=(.010f+.017f*actor.gaitRunBlend())*stride;
        bob+=((float)Math.sin(phase*2)*magnitude-bob)*smooth;
        float impact=actor.cameraImpact()*.055f*(first?bobIntensity:1);
        wish.set(head).add(0,bob*bobIntensity-sudden*(1-tuning.camera)*.42f-impact,0);
        focus.lerp(wish,smooth);
        wish.set(head).lerp(focus,1-tuning.camera*.38f);
        if (first && actor.cabin()) {
            // The rendered seat already carries the vehicle interpolation and the occupant's sway.
            focus.set(head);
            wish.set(head);
        } else if (first && hybrid) {
            // The body and eye already share the same interpolated root.
            // World-space smoothing here pulls the camera back over the neckline.
            focus.x=wish.x=head.x;
            focus.z=wish.z=head.z;
        }
        if (first) wish.mulAdd(floorNormal.set(direction).crs(Vector3.Y).nor(),
            (float)Math.sin(phase)*magnitude*bobIntensity*.39f);
        var floor=world.queries().raycast(wish.cpy().add(0,.30f,0),wish.cpy().sub(0,.58f,0),obstacles);
        if (floor!=null && floor.normal().y>.55f) wish.y=Math.max(wish.y,floor.point().y+.13f);

        PhysicsQueries.Filter near=obstacles;
        if (first) {
            int own=actor.ragdoll==null?actor.walkerId():actor.ragdoll.body(RagdollRig.HEAD).spec().id();
            near=new PhysicsQueries.Filter(CollisionLayer.SOLID,own,cabinId);
        }
        if (first) actor.clearCameraTorso(wish,CAST.radius());
        clearOverlap(world,wish,near);
        // A closed cabin has two camera sockets. Switching view must not
        // travel along an orbit arm through the rear window or a door pillar.
        if (actor.cabin()) zoomMix=first?0:1;
        else zoomMix+=((first?0:1)-zoomMix)*smooth;
        if (zoomMix<.004f) zoomMix=0;
        if (zoomMix>.996f) zoomMix=1;
        safe.set(wish).mulAdd(direction,-distance*zoomMix)
            .add(0,zoomMix*.13f,0);
        var hit=world.queries().sweep(CAST,at(wish),at(safe),obstacles);
        if (hit!=null) safe.sub(wish).setLength(Math.max(0,hit.distance()-.075f)).add(wish);
        if (first && initialized && !actor.cabin()) {
            var crossing=world.queries().sweep(CAST,at(view.position),at(safe),obstacles);
            if (crossing!=null && crossing.distance()>.005f)
                safe.sub(view.position).setLength(Math.max(0,crossing.distance()-.025f)).add(view.position);
        }
        clearOverlap(world,safe,near);
        if (first) {
            wish.set(safe);
            actor.clearCameraTorso(wish,CAST.radius());
            if (world.queries().sweep(CAST,at(safe),at(wish),obstacles)==null) safe.set(wish);
        }
        view.position.set(safe);
        view.direction.set(direction);
        float physicalRoll=actor.ragdoll==null?actor.cameraImpact()*1.7f:
            speed.dot(floorNormal.set(direction).crs(Vector3.Y))*.40f;
        float rollTarget=Math.clamp(physicalRoll,-5,5)*tuning.camera*(1-tuning.horizon);
        if (first) rollTarget=rollTarget*bobIntensity+(float)Math.sin(phase)*stride*bobIntensity*.43f;
        roll+=(rollTarget-roll)*smooth;
        view.up.set(Vector3.Y).rotate(Vector3.X,-effectivePitch).rotate(Vector3.Y,yaw).rotate(direction,roll).nor();
        view.update();
        initialized=true;
    }

    private static void clearOverlap(PhysicsWorld world,Vector3 position,PhysicsQueries.Filter filter) {
        for (int attempt=0;attempt<5;attempt++) {
            PhysicsQueries.Hit deepest=null;
            for (var hit:world.queries().overlap(CAST,at(position),filter)) {
                if (deepest==null || hit.distance()<deepest.distance()) deepest=hit;
            }
            if (deepest==null || deepest.distance()>-.001f) break;
            position.mulAdd(deepest.normal(),.014f-deepest.distance());
        }
    }

    private static PhysicsPose at(Vector3 p) { return PhysicsPose.at(p.x,p.y,p.z); }
}
