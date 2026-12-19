package village.character;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.MathUtils;
import village.controls.TravelFrame;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import village.physics.*;

import java.util.LinkedHashMap;
import java.util.Map;

/** Owns the animation and body handoff. Input, presentation and test scenarios are outside the state machine. */
public final class CharacterPhysicsActor implements AutoCloseable {
    public enum State {
        ANIMATED("Обычное управление"), HYBRID("Гибрид"), PASSIVE("Пассивная кукла"), ACTIVE("Активная физика"), DRIVEN("Управляемая поза"), RECOVERY("Подъём"), CONTEXT("Взаимодействие");
        final String label;
        State(String label) { this.label=label; }
    }

    private static final float DT=(float)PhysicsConfig.STEP;
    private static final float RECOVERY_SECONDS=.57f;
    private static final PhysicsQueries.Filter CAMERA_SOLID=
        new PhysicsQueries.Filter(CollisionLayer.SOLID&~CollisionLayer.CHARACTER.bit(),0);
    private final PhysicsWorld world;
    private final RagdollSettings settings;
    final CharacterWardrobe.Actor visual;
    private final ActiveAnimation activeAnimation;
    private final CharacterWalk walker;
    private final Map<String,Matrix4> animation=new LinkedHashMap<>();
    private final Map<String,Matrix4> beforeRecovery=new LinkedHashMap<>();
    private final Map<String,Matrix4> blend=new LinkedHashMap<>();
    private final Matrix4 root=new Matrix4(),standRoot=new Matrix4(),sample=new Matrix4();
    private final Vector3 point=new Vector3(),cameraHead=new Vector3(),motion=new Vector3(),restEye=new Vector3();
    private final Quaternion qa=new Quaternion(),qb=new Quaternion();
    private RagdollRig rig;
    private AvatarGeometry.FitShape fitted;
    private final Matrix4 cameraTorso=new Matrix4(),inverseCameraTorso=new Matrix4();
    private final Vector3 localCamera=new Vector3();
    Ragdoll ragdoll;
    ActiveBalance balance;
    private boolean resumeActive, useHybrid;
    private HybridSettings hybridSettings;
    private HybridLocomotion hybrid;
    private FirstPersonArms firstPersonArms;
    private Map<String,Matrix4> renderedHybridPose,localPose;
    private final Vector3 visualVelocity=new Vector3();
    private float passiveTime, nextRecoveryCheck;
    private final Vector3 visualFeet = new Vector3();
    private String clip="Idle";
    private State state=State.ANIMATED;
    private float recovery,headingRate,targetTime;
    private boolean raiseArm;
    ContextAction action;
    PhysicalHands hands;
    private Map<String, Matrix4> contextPose;
    private final Vector3 contextEye=new Vector3(), contextFeet=new Vector3(), contextFirstEye=new Vector3();
    private int contextVehicle;
    private boolean cabin;
    private CharacterWardrobe ownedWardrobe;

    public static CharacterPhysicsActor createHybrid(PhysicsWorld world, CharacterAppearance profile, Vector3 spawn) {
        var wardrobe=new CharacterWardrobe(true);
        var rigFile=com.badlogic.gdx.Gdx.files.classpath("character-physics/rig.json");
        var actor=new CharacterPhysicsActor(world,wardrobe,new RagdollSettings(rigFile),profile,spawn);
        actor.ownedWardrobe=wardrobe;
        actor.hybridMode(HybridSettings.read(com.badlogic.gdx.Gdx.files.classpath("character-physics/hybrid.json")));
        return actor;
    }

    public CharacterAppearance profile() { return visual.appearance(); }
    public com.badlogic.gdx.graphics.g3d.RenderableProvider renderable() { return visual; }
    public VehicleAvatars.Person seatModel() { return new VehicleAvatars.Person(visual,visual.appearance(),true); }
    public Vector3 restJoint(String name) { return visual.poseGeometry().restJoint(name); }

    public Map<String,Matrix4> worldPalette(Vector3 at,float yaw,boolean current) {
        var palette=new LinkedHashMap<String, Matrix4>();
        if (current && hybrid!=null && hybrid.started())
            hybrid.current().forEach((name,bone)->palette.put(name,bone.cpy()));
        else if (!beforeContext.isEmpty()) beforeContext.forEach((name,bone)->palette.put(name,bone.cpy()));
        else visual.poseGeometry().sampleAnimation(palette);
        var origin=new Matrix4().translate(at).rotate(Vector3.Y,yaw);
        palette.values().forEach(bone->bone.mulLeft(origin));
        return palette;
    }

    private final Map<String,Matrix4> beforeContext=new LinkedHashMap<>();

    public void beginContext(int vehicleId) {
        if (state!=State.HYBRID) throw new IllegalStateException("Context movement needs the hybrid controller");
        beforeContext.clear();
        visual.animation("Idle",true);
        visual.poseGeometry().sampleAnimation(beforeContext);
        if (action!=null) action.cancel();
        action=null;
        closeHybrid();
        walker.leaveGround();
        state=State.CONTEXT;
        contextVehicle=vehicleId;
    }

    public void contextPose(Map<String, Matrix4> pose,Vector3 feet,Vector3 eye,Vector3 firstEye,boolean seated) {
        contextPose=pose;
        contextFeet.set(feet);
        contextEye.set(eye);
        contextFirstEye.set(firstEye);
        cabin=seated;
    }

    public void endContext(Vector3 feet,float yaw) { reset(feet,yaw); }

    public int contextVehicle() { return contextVehicle; }
    public boolean cabin() { return cabin; }

    public boolean startAction(ContextAction next) {
        if (state!=State.HYBRID || !walker.grounded() || action!=null) return false;
        if (next.goals().stream().anyMatch(goal -> !handAvailable(goal.bone()))) return false;
        action=next;
        return true;
    }

    public void cancelAction() {
        if (action!=null) action.cancel();
        action=null;
    }

    CharacterPhysicsActor(PhysicsWorld world,CharacterWardrobe wardrobe,RagdollSettings settings,
                          CharacterAppearance appearance,Vector3 spawn) {
        this.world=world;
        this.settings=settings;
        this.visual=wardrobe.actor(0,0);
        activeAnimation=new ActiveAnimation(visual);
        walker=new CharacterWalk(world,spawn);
        appearance(appearance);
        cameraHead.set(spawn).add(0,visual.poseGeometry().stature()*.85f,0);
    }

    public State state() { return state; }
    ActiveAnimation.Motion motion() {
        return switch (state) {
            case ACTIVE -> balance.motion;
            case HYBRID -> hybrid.motion;
            case CONTEXT -> ActiveAnimation.Motion.INTERACT;
            case PASSIVE -> ActiveAnimation.Motion.RAGDOLL;
            case RECOVERY -> ActiveAnimation.Motion.RECOVERY;
            case DRIVEN -> ActiveAnimation.Motion.IDLE;
            case ANIMATED -> switch (clip) {
                case "Walk" -> ActiveAnimation.Motion.WALK;
                case "Run" -> ActiveAnimation.Motion.RUN;
                case "Jump" -> ActiveAnimation.Motion.JUMP;
                default -> ActiveAnimation.Motion.IDLE;
            };
        };
    }

    public boolean handAvailable(String bone) {
        return hands==null || !bone.startsWith("hand.") || !hands.reserves(bone.substring(4));
    }

    Vector3 handPosition(String side, Vector3 out) {
        if (hybrid!=null && hybrid.started()) return hybrid.hand("hand"+side,out);
        return restPoint("hand"+side,out);
    }

    Vector3 shoulderPosition(String side, Vector3 out) {
        if (hybrid!=null && hybrid.started()) return hybrid.joint("upper_arm"+side,out);
        return restPoint("upper_arm"+side,out);
    }

    private Vector3 restPoint(String bone,Vector3 out) {
        out.set(rig.pivot(bone)).rotate(Vector3.Y,walker.heading());
        return out.add(walker.feet(new Vector3()));
    }

    float bodyFront() { return fitted.torso().max.z; }
    float bodyFrontAt(float y) {
        var slices=fitted.slices();
        if (slices.length==0) return bodyFront();
        float[] nearest=slices[0];
        for (var slice:slices) if (Math.abs(slice[0]-y)<Math.abs(nearest[0]-y)) nearest=slice;
        return nearest[3];
    }
    float bodyWidth() { return fitted.torso().getWidth(); }
    float armReach() {
        var elbow=rig.pivot("forearm.L");
        return elbow.dst(rig.pivot("upper_arm.L"))+elbow.dst(rig.pivot("hand.L"));
    }

    public float height() { return visual.poseGeometry().stature(); }
    public int walkerId() { return walker.id(); }
    public float yaw() { return walker.heading(); }
    public Vector3 feet(Vector3 out) { return state==State.CONTEXT?out.set(contextFeet):walker.feet(out); }
    public Vector3 velocity(Vector3 out) {
        return ragdoll==null?walker.velocity(out):ragdoll.body(RagdollRig.PELVIS).velocity(out);
    }

    public void appearance(CharacterAppearance next) {
        boolean active=state==State.ACTIVE;
        var nextPosition=walker.feet(new Vector3());
        if (state!=State.ANIMATED) {
            var nextSpace=availableStandingPoint(walker.heading());
            if (nextSpace!=null) nextPosition.set(nextSpace);
        }
        visual.edit(next);
        var morph=new CharacterMorph(next);
        // Set the socket behind the eye surface in bind space, at pupil height.
        morph.point(.115f,1.456f,.220f,null,0,restEye);
        restEye.lerp(morph.point(-.115f,1.456f,.220f,null,0,new Vector3()),.5f);
        var geometry=visual.poseGeometry();
        fitted=geometry.fitShape();
        rig=new RagdollRig(next,geometry::restJoint,fitted,settings);
        reset(nextPosition,walker.heading());
        if (active) toggleActive();
    }

    public void reset(Vector3 spawn,float yaw) {
        if (ragdoll!=null) {
            ragdoll.close();
            ragdoll=null;
        }
        closeHybrid();
        balance=null;
        contextPose=null;
        contextVehicle=0;
        cabin=false;
        beforeContext.clear();
        raiseArm=false;
        action=null;
        resumeActive=false;
        placeWalker(spawn);
        walker.heading(yaw);
        state=useHybrid ? State.HYBRID : State.ANIMATED;
        recovery=targetTime=headingRate=passiveTime=0;
        if (useHybrid) clip="";
        animation("Idle");
        if (useHybrid) createHybrid();
        visual.place(root.setToTranslation(spawn).rotate(Vector3.Y,yaw),null);
        cameraHead.set(spawn).add(0,height()*.85f,0);
    }

    void ragdoll() {
        if (state==State.ANIMATED || state==State.HYBRID)
            activate(walker.velocity(new Vector3()),state==State.HYBRID?Vector3.Zero:new Vector3(0,headingRate,0),false);
        else if (state==State.DRIVEN || state==State.ACTIVE) release();
        else if (state==State.PASSIVE) recover();
    }

    void toggleActive() {
        if (state==State.ACTIVE) {
            if (recover(false)) resumeActive=false;
        } else if (state==State.ANIMATED) {
            activate(walker.velocity(new Vector3()),new Vector3(0,headingRate,0),false);
            startBalance();
        } else if (ragdoll!=null) {
            recover(true);
        }
    }

    void standardMode() {
        if (!useHybrid) return;
        useHybrid = false;
        reset(walker.feet(new Vector3()),walker.heading());
    }

    void hybridMode(HybridSettings tuning) {
        hybridSettings = tuning;
        useHybrid = true;
        reset(walker.feet(new Vector3()), walker.heading());
    }

    void cycleMode(HybridSettings tuning) {
        if (state == State.HYBRID) {
            standardMode();
        } else if (state == State.ANIMATED) {
            toggleActive();
        } else {
            hybridSettings = tuning;
            boolean selected = useHybrid;
            useHybrid = true;
            if (!recover(false)) useHybrid = selected;
        }
    }

    private void placeWalker(Vector3 position) {
        if (useHybrid) walker.place(position, capsule(), hybridSettings);
        else walker.place(position);
    }

    public PhysicsShape.Capsule capsule() {
        float total = height() * .96f;
        float radius = Math.clamp(Math.max(fitted.torso().getWidth(), fitted.torso().getDepth()) * .45f,
            .25f, total * .33f);
        return new PhysicsShape.Capsule(radius, total - 2 * radius);
    }

    private void createHybrid() {
        closeHybrid();
        hybrid = new HybridLocomotion(world, visual, activeAnimation, rig, fitted, settings, hybridSettings);
        firstPersonArms = new FirstPersonArms(world,visual.poseGeometry()::restJoint,restEye.y);
    }

    private void closeHybrid() {
        firstPersonArms=null;
        renderedHybridPose=null;
        if (hands!=null) hands.dropAll();
        if (hybrid != null) {
            hybrid.close();
            hybrid = null;
        }
    }

    private void startBalance() {
        ragdoll.activeFeet(true);
        activeAnimation.reset();
        clip="";
        balance=new ActiveBalance(world,ragdoll,settings,height(),walker.heading());
        resumeActive=true;
        state=State.ACTIVE;
    }

    private void release() {
        if (balance!=null) ragdoll.activeFeet(false);
        balance=null;
        action=null;
        state=State.PASSIVE;
    }

    void drivePose() {
        if (state==State.ANIMATED || state==State.HYBRID)
            activate(walker.velocity(new Vector3()),new Vector3(0,headingRate,0),true);
        else if (state==State.PASSIVE) state=State.DRIVEN;
        else if (state==State.DRIVEN) state=State.PASSIVE;
    }

    void raiseArm() { raiseArm=!raiseArm; }

    void activate(Vector3 linear,Vector3 angular,boolean driven) {
        activate(linear, angular, driven, false);
    }

    private void activate(Vector3 linear, Vector3 angular, boolean driven, boolean addImpact) {
        if (state!=State.ANIMATED && state!=State.HYBRID) return;
        boolean posed = hybrid != null && hybrid.started();
        if (!posed) visual.poseGeometry().sampleAnimation(animation);
        root.setToTranslation(walker.feet(point)).rotate(Vector3.Y,walker.heading());
        var next=new Ragdoll(world,rig,settings,root,posed?hybrid.current():animation,linear,angular);
        if (posed) hybrid.transferMotion(next, linear, angular, addImpact);
        closeHybrid();
        walker.leaveGround();
        ragdoll=next;
        action=null;
        state=driven?State.DRIVEN:State.PASSIVE;
        targetTime=passiveTime=0;
        nextRecoveryCheck=.70f;
    }

    boolean recover() { return recover(resumeActive); }

    private boolean recover(boolean active) {
        if (ragdoll==null) return false;
        if (state!=State.ACTIVE) {
            boolean grounded=false;
            for (var body:ragdoll.bodies) {
                if (body.velocity(point).len2()>1.15f*1.15f || body.angularVelocity(point).len2()>3.8f*3.8f)
                    return false;
                for (var contact:world.queries().contacts(body.spec().id(),CAMERA_SOLID.mask())) {
                    var hit=contact.surface();
                    grounded|=hit.normal().y>(useHybrid?HybridGroundMotion.MIN_NORMAL:.84f) && hit.layer()!=CollisionLayer.ITEM;
                }
            }
            if (!grounded) return false;
        }
        var pose=ragdoll.renderPose(1);
        var lastDirection=Vector3.Z.cpy().rot(pose.get(RagdollRig.CHEST));
        float heading=lastDirection.x*lastDirection.x+lastDirection.z*lastDirection.z>.15f
            ?village.controls.TravelFrame.heading(lastDirection):walker.heading();
        Vector3 position=availableStandingPoint(heading);
        if (position==null) return false;
        walker.heading(heading);
        pose.forEach((name,transform)->beforeRecovery.computeIfAbsent(name,key->new Matrix4()).set(transform));
        ragdoll.close();
        ragdoll=null;
        balance=null;
        action=null;
        resumeActive=active;
        placeWalker(position);
        standRoot.setToTranslation(position).rotate(Vector3.Y,walker.heading());
        state=State.RECOVERY;
        recovery=0;
        if (useHybrid) clip="";
        animation("Idle");
        return true;
    }

    private Vector3 availableStandingPoint(float heading) {
        if (ragdoll==null) return walker.feet(new Vector3());
        var pelvis=ragdoll.body(RagdollRig.PELVIS).position(new Vector3());
        var floor=world.queries().raycast(pelvis.cpy().add(0,.23f,0),pelvis.cpy().sub(0,1.52f,0),CAMERA_SOLID);
        if (floor==null || floor.normal().y<(useHybrid?HybridGroundMotion.MIN_NORMAL:.84f)
            || floor.layer()==CollisionLayer.ITEM) return null;
        var feet=floor.point().cpy().add(0,.026f,0);
        // Keep the re-entry upright on a slope. Raise the fit just enough to clear
        // the uphill sole, then check the full morphed shape including the head.
        float rise=floor.normal().y>.995f?.05f:.29f;
        for (float lift=0;lift<=rise;lift+=.025f) {
            var standing=feet.cpy().add(0,lift,0);
            if (standingClear(standing,heading,floor.id())) return standing;
        }
        if (useHybrid) {
            for (float distance : new float[]{.22f, .43f}) {
                for (int angle=0; angle<360; angle+=90) {
                    var neighbor=feet.cpy().add(new Vector3(0,0,distance).rotate(Vector3.Y,heading+angle));
                    var support=world.queries().raycast(neighbor.cpy().add(0,.27f,0),neighbor.cpy().sub(0,.34f,0),CAMERA_SOLID);
                    if (support==null || support.normal().y<HybridGroundMotion.MIN_NORMAL
                        || support.layer()==CollisionLayer.ITEM) continue;
                    neighbor.y=support.point().y+.035f;
                    if (standingClear(neighbor,heading,support.id())) return neighbor;
                }
            }
        }
        return null;
    }

    private boolean standingClear(Vector3 feet,float heading,int floorId) {
        if (useHybrid) {
            for (var hit : world.queries().overlap(capsule(), PhysicsPose.at(feet.x,feet.y+height()*.48f,feet.z),
                PhysicsQueries.Filter.SOLIDS)) {
                if (!ragdoll.owns(hit.id()) && hit.distance()<-.012f) return false;
            }
        }
        var standingRoot=new Matrix4().translate(feet).rotate(Vector3.Y,heading);
        var rigid=new Matrix4();
        for (var part:rig.parts) {
            var fitting=Ragdoll.physicsPose(rigid.set(standingRoot).mul(part.bind()));
            for (var hit:world.queries().overlap(part.shape(),fitting,PhysicsQueries.Filter.SOLIDS)) {
                if (!ragdoll.owns(hit.id()) && hit.distance()<-.012f) return false;
            }
        }
        // Check the route from the lying torso to the upright torso for overhangs.
        // Initial overlap with the ground is expected at the start of this sweep.
        var from=ragdoll.body(RagdollRig.CHEST).position(new Vector3()).add(0,.18f,0);
        var to=rig.parts.get(rig.index.get(RagdollRig.CHEST)).bind().getTranslation(new Vector3()).mul(standingRoot);
        return world.queries().sweep(new PhysicsShape.Sphere(.18f),PhysicsPose.at(from.x,from.y,from.z),
            PhysicsPose.at(to.x,to.y,to.z),new PhysicsQueries.Filter(CAMERA_SOLID.mask(),floorId))==null;
    }

    public void step(float forward,float right,float yaw,float pitch,boolean run,boolean jump,float unstable) {
        switch (state) {
            case ANIMATED -> {
                float old=walker.heading();
                walker.tick(forward,right,yaw,run,jump);
                headingRate=(float)Math.toRadians(Math.IEEEremainder(walker.heading()-old,360))/DT;
                animation(walker.grounded()?(walker.moving()?(run?"Run":"Walk"):"Idle"):"Jump");
                visual.update(DT);
            }
            case CONTEXT -> { }
            case HYBRID -> stepHybrid(forward,right,yaw,pitch,run,jump);
            case ACTIVE -> {
                float facing=yaw;
                if (action!=null) {
                    action.step(ragdoll,DT);
                    if (action.phase==ContextAction.Phase.COMPLETE || action.phase==ContextAction.Phase.CANCELLED)
                        action=null;
                    else {
                        var goal=action.goals().getFirst();
                        motion.set(goal.position(sample,point)).sub(ragdoll.body("pelvis").position(cameraHead));
                        facing=action.interaction.facing(TravelFrame.heading(motion));
                        forward=right=0;
                        jump=false;
                    }
                }
                walker.heading(MathUtils.lerpAngleDeg(walker.heading(),facing,.07f));
                targetTime+=DT;
                if (!balance.step(animation,walker.heading(),forward,right,1-unstable*(.5f+.5f*(float)Math.sin(targetTime*3.1f)),
                    activeAnimation,action==null?yaw:facing,pitch,raiseArm,run,jump,action)) release();
            }
            case DRIVEN -> {
                animation(raiseArm?"Interact":"Idle");
                visual.update(DT);
                visual.poseGeometry().sampleAnimation(animation);
                targetTime+=DT;
                ragdoll.step(animation,true,1-unstable*(.5f+.5f*(float)Math.sin(targetTime*3.1f)));
            }
            case PASSIVE -> {
                ragdoll.step(null,false,1);
                if (useHybrid && (passiveTime+=DT)>=nextRecoveryCheck) {
                    nextRecoveryCheck=passiveTime+.16f;
                    recover(false);
                }
            }
            case RECOVERY -> {
                recovery+=DT;
                visual.update(DT);
                if (recovery>=recoveryDuration()) {
                    state=useHybrid?State.HYBRID:State.ANIMATED;
                    if (useHybrid) createHybrid();
                    else if (resumeActive) {
                        activate(Vector3.Zero,Vector3.Zero,false);
                        startBalance();
                    }
                }
            }
        }
    }

    private void stepHybrid(float forward, float right, float yaw, float pitch, boolean run, boolean jump) {
        float facing = yaw;
        if (action != null) {
            if (hybrid.started()) action.step(hybrid::hand,DT);
            if (action.phase==ContextAction.Phase.COMPLETE || action.phase==ContextAction.Phase.CANCELLED) action=null;
            else {
                if (!action.interaction.allowsMovement() && !action.goals().isEmpty()) {
                    var goal=action.goals().getFirst();
                    point.set(goal.position(sample,point)).sub(walker.feet(motion));
                    facing=action.interaction.facing(TravelFrame.heading(point));
                }
                if (!action.interaction.allowsMovement()) {
                    forward=right=0;
                    jump=false;
                }
            }
        }
        float old = walker.heading();
        walker.heading(MathUtils.lerpAngleDeg(old,facing,.16f));
        headingRate = (float)Math.toRadians(HybridFeet.angle(old,walker.heading())) / DT;
        var approach=hands==null?null:hands.approachInput(yaw,forward,right,jump,motion);
        if (approach!=null) {
            forward=approach.z;
            right=-approach.x;
            run=false;
        }
        float carrySpeed=hands==null?1:hands.speedFactor();
        walker.tickHybrid(forward*carrySpeed,right*carrySpeed,yaw,run,jump);
        var impact = hybrid.step(walker,headingRate,action==null?yaw:facing,pitch,raiseArm,action,animation,hands);
        if (impact!=null) activate(impact,Vector3.Zero,false);
    }

    private float recoveryDuration() { return useHybrid?.86f:RECOVERY_SECONDS; }

    boolean canReachDoor() {
        return action==null && (state==State.ACTIVE && balance.contacts()>0
            || state==State.HYBRID && walker.grounded());
    }

    boolean doorBody(int id) {
        if (state==State.HYBRID) return id==walker.id();
        if (ragdoll==null) return false;
        for (int i=0;i<ragdoll.bodies.length;i++) if (ragdoll.id(i)==id) {
            return switch (rig.parts.get(i).group()) {
                case "chest","pelvis","head","thigh","shin","foot" -> true;
                default -> false;
            };
        }
        return false;
    }

    public boolean grounded() { return walker.grounded(); }

    int plants() { return hybrid==null?0:hybrid.plants(); }

    boolean planted(int index) { return hybrid!=null && hybrid.planted(index); }

    long contact(int index) { return hybrid==null?-1:hybrid.contact(index); }

    Vector3 hybridFoot(String side, Vector3 out) {
        var name="foot"+side;
        var part=rig.parts.get(rig.index.get(name));
        var pose = hybrid.started() ? hybrid.current() : animation;
        return part.bind().getTranslation(out).mul(pose.get(name)).rotate(Vector3.Y,yaw()).add(walker.feet(point));
    }

    float cameraImpact() { return hybrid==null?0:hybrid.cameraImpact(); }

    void previewClip(String name) { animation(name); }

    void advanceClip() {
        visual.update(DT);
        visual.poseGeometry().sampleAnimation(animation);
    }

    Vector3 clipFoot(String side,Vector3 out) {
        String name="foot"+side;
        return rig.parts.get(rig.index.get(name)).bind().getTranslation(out).mul(animation.get(name));
    }

    Matrix4 clipBone(String name) { return animation.get(name); }

    float clipKnee(String side) {
        var thigh=animation.get("thigh"+side).getRotation(qa,true);
        var shin=animation.get("shin"+side).getRotation(qb,true);
        for (var link:rig.links) if (link.bone().equals("shin"+side)) {
            link.basis().transform(point.set(Vector3.Z));
            thigh.conjugate().mul(shin).nor();
            if (thigh.w<0) thigh.mul(-1);
            return (float)Math.toDegrees(2*Math.atan2(thigh.x*point.x+thigh.y*point.y+thigh.z*point.z,thigh.w));
        }
        throw new IllegalArgumentException(side);
    }

    private void animation(String name) {
        if (!clip.equals(name)) {
            clip=name;
            visual.animation(name,!"Jump".equals(name));
        }
    }

    public void present(float alpha) {
        localPose=renderedHybridPose=null;
        var geometry=visual.poseGeometry();
        if (state==State.CONTEXT && contextPose!=null) {
            visual.place(root.idt(),contextPose);
            cameraHead.set(contextEye);
            cameraTorso.set(contextPose.get(RagdollRig.CHEST));
        } else if (ragdoll!=null) {
            var palette=ragdoll.renderPose(alpha);
            visual.place(root.idt(),palette);
            eyeRest(cameraHead).mul(palette.get(RagdollRig.HEAD));
            cameraTorso.set(palette.get(RagdollRig.CHEST));
        } else if (state==State.RECOVERY) {
            geometry.sampleAnimation(animation);
            float progress=Math.clamp(recovery/recoveryDuration(),0,1);
            float mix=progress*progress*(3-2*progress);
            for (var entry:beforeRecovery.entrySet()) {
                var old=entry.getValue();
                sample.set(standRoot).mul(animation.get(entry.getKey()));
                old.getRotation(qa,true);
                sample.getRotation(qb,true);
                var position=old.getTranslation(point).lerp(sample.getTranslation(motion),mix);
                if (useHybrid && !entry.getKey().startsWith("foot") && !entry.getKey().startsWith("toe"))
                    position.y-=.13f*(float)Math.sin(progress*Math.PI);
                blend.computeIfAbsent(entry.getKey(),key->new Matrix4()).set(position,qa.slerp(qb,mix));
            }
            visual.place(root.idt(),blend);
            eyeRest(cameraHead).mul(blend.get(RagdollRig.HEAD));
            cameraTorso.set(blend.get(RagdollRig.CHEST));
        } else {
            walker.interpolate(alpha,visualFeet);
            root.setToTranslation(visualFeet).rotate(Vector3.Y,walker.heading());
            renderedHybridPose=hybrid!=null && hybrid.started()?hybrid.present(alpha):null;
            visual.place(root,renderedHybridPose);
            geometry.attach(RagdollRig.HEAD,sample);
            eyeRest(cameraHead).mul(sample).mul(root);
            geometry.attach(RagdollRig.CHEST,sample);
            cameraTorso.set(root).mul(sample);
            if (state==State.HYBRID) eyeRest(cameraHead).mul(root);
        }
    }

    /** Called after the complete body has already rendered into the shadow map. */
    public void presentFirstPerson(CharacterPhysicsCamera camera,float alpha,float dt) {
        visual.firstPerson(true);
        if (renderedHybridPose==null || action!=null || raiseArm || firstPersonArms==null) return;
        velocity(visualVelocity);
        float speed=(float)Math.hypot(visualVelocity.x,visualVelocity.z);
        localPose=firstPersonArms.pose(renderedHybridPose,root,camera.view,walker.id(),speed,hybrid.gaitPhase(alpha),
            hybrid.gaitRunBlend(),hybrid.motion,hybrid.cameraImpact(),dt,side->hands!=null && hands.occupied(side));
        if (localPose!=renderedHybridPose) visual.renderPose(localPose);
    }

    public void finishFirstPerson() {
        visual.firstPerson(false);
        if (localPose!=null && localPose!=renderedHybridPose) visual.renderPose(renderedHybridPose);
    }

    float gaitPhase(float alpha) { return hybrid==null?0:hybrid.gaitPhase(alpha); }

    float gaitRunBlend() { return hybrid==null?0:hybrid.gaitRunBlend(); }

    Vector3 renderedHand(String side,Vector3 out) {
        String bone="hand"+side;
        var part=rig.parts.get(rig.index.get(bone));
        if (localPose!=null) sample.set(localPose.get(bone));
        else visual.poseGeometry().attach(bone,sample);
        return part.bind().getTranslation(out).mul(sample).mul(root);
    }

    void firstPersonSocket(Vector3 out) {
        if (state==State.CONTEXT) {
            out.set(contextFirstEye);
            return;
        }
        if (state==State.HYBRID) {
            out.set(cameraHead);
            return;
        }
        localCamera.set(cameraHead).mul(inverseCameraTorso.set(cameraTorso).inv());
        float top=fitted.torso().max.y;
        localCamera.y=Math.max(localCamera.y,top+.105f);
        out.set(localCamera.mul(cameraTorso));
    }

    void clearCameraTorso(Vector3 camera,float radius) {
        if (state==State.CONTEXT || fitted.slices().length<2) return;
        localCamera.set(camera).mul(inverseCameraTorso.set(cameraTorso).inv());
        float top=fitted.torso().max.y+radius;
        if (localCamera.y>=top || localCamera.y<fitted.torso().min.y-radius) return;
        var slices=fitted.slices();
        float width=0,back=Float.MAX_VALUE,front=-Float.MAX_VALUE;
        for (int i=1;i<slices.length;i++) {
            var a=slices[i-1];
            var b=slices[i];
            if (a[0]>localCamera.y+radius || b[0]<localCamera.y-radius) continue;
            width=Math.max(width,Math.max(a[1],b[1]));
            back=Math.min(back,Math.min(a[2],b[2]));
            front=Math.max(front,Math.max(a[3],b[3]));
        }
        if (Math.abs(localCamera.x)>width+radius || localCamera.z<back-radius || localCamera.z>front+radius) return;
        float forward=front+radius-localCamera.z;
        float backward=localCamera.z-back+radius;
        float lift=top-localCamera.y;
        if (lift<Math.min(forward,backward)+.12f) localCamera.y=top+.003f;
        else localCamera.z=forward<backward?front+radius+.003f:back-radius-.003f;
        camera.set(localCamera.mul(cameraTorso));
    }

    public Vector3 eye(Vector3 out) { return out.set(cameraHead); }

    Vector3 eyeRest(Vector3 out) {
        return out.set(restEye);
    }

    Map<String,Matrix4> targetPose() { return animation; }

    void impulse(String bone,Vector3 impulse) {
        if (state==State.HYBRID) {
            if (impulse.len() >= settings.mass*hybridSettings.pushSpeed()) {
                var push = impulse.cpy().scl(1/settings.mass);
                var center=rig.parts.get(rig.index.get(bone)).bind().getTranslation(new Vector3());
                var lever=center.sub(rig.parts.getFirst().bind().getTranslation(new Vector3())).rotate(Vector3.Y,yaw());
                activate(push,lever.crs(push).scl(1.7f),false,true);
            } else hybrid.impulse(bone,impulse);
            return;
        }
        if (ragdoll==null) return;
        var body=ragdoll.body(bone);
        world.impulseAt(body.spec().id(),impulse,body.position(point));
    }

    void retune() {
        if (ragdoll!=null) ragdoll.retune();
        if (hybrid!=null) hybrid.retune();
    }

    @Override public void close() {
        closeHybrid();
        if (ragdoll!=null) ragdoll.close();
        walker.leaveGround();
        visual.close();
        if (ownedWardrobe!=null) ownedWardrobe.close();
    }
}
