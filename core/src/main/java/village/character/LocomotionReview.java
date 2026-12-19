package village.character;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.Matrix4;
import village.physics.*;
import village.dev.FrameCapture;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** Fixed-step recordings from the existing character physics scene. */
final class LocomotionReview {
    private record Shot(String name, int profile, float x, float z, float angle, boolean authored, boolean run, int frames) {
        Shot(String name,int profile,float x,float z,float angle,boolean authored,boolean run) {
            this(name,profile,x,z,angle,authored,run,108);
        }
    }

    private static final List<Shot> SHOTS=List.of(
        new Shot("clip-walk",0,-3,-9,90,true,false),
        new Shot("clip-run",0,-3,-9,90,true,true),
        new Shot("side",0,-3,-9,90,false,false),
        new Shot("front",0,-3,-9,0,false,false),
        new Shot("rear",0,-3,-9,180,false,false),
        new Shot("run",0,-3,-9,90,false,true),
        new Shot("tall",2,-3,-9,90,false,false),
        new Shot("short",5,-3,-9,90,false,false),
        new Shot("stairs",0,5,-4,82,false,false,330),
        new Shot("turn",0,-3,-9,45,false,false,150),
        new Shot("bumps",0,-2.8f,4.35f,85,false,false),
        new Shot("shallow",0,3.10f,-1.45f,80,false,false,180),
        new Shot("wall",0,-.55f,7.05f,72,false,false,180));

    private static final List<Shot> HYBRID_SHOTS=List.of(
        new Shot("front",0,-3,-9,0,false,false,126),
        new Shot("side",0,-3,-9,90,false,false,126),
        new Shot("rear",0,-3,-9,180,false,false,126),
        new Shot("first",0,-3,-9,180,false,false,126),
        new Shot("run",0,-3,-9,85,false,true,88),
        new Shot("jump",0,-3,-9,88,false,false,70),
        new Shot("stairs",0,5,-4,82,false,false,118),
        new Shot("bumps",0,-2.8f,4.35f,85,false,false,63),
        new Shot("slope",0,-10,4.52f,70,false,false,83),
        new Shot("step",0,2.70f,-1.45f,80,false,false,60),
        new Shot("turn",0,-3,-9,58,false,false,95),
        new Shot("back",0,-3,-9,55,false,false,60),
        new Shot("strafe",0,-3,-9,55,false,false,60),
        new Shot("wall",0,-.55f,7.05f,72,false,false,88),
        new Shot("collision",0,-.55f,6f,72,false,true,140),
        new Shot("tall",2,-3,-9,90,false,false,68),
        new Shot("short",1,-3,-9,90,false,false,68),
        new Shot("wide",3,-3,-9,90,false,false,68),
        new Shot("thin",4,-3,-9,90,false,false,68),
        new Shot("belly",5,-3,-9,90,false,false,68),
        new Shot("large-head",6,-3,-9,90,false,false,68),
        new Shot("asymmetric",7,-3,-9,90,false,false,68),
        new Shot("creator",7,-3,-9,90,false,false,68),
        new Shot("push",0,-3,-9,90,false,false,78),
        new Shot("fall",0,-3,-9,74,false,false,150),
        new Shot("drop",0,-3,-9,80,false,false,150),
        new Shot("manual",0,-3,-9,80,false,true,145),
        new Shot("vehicle",0,-3,-9,75,false,false,150),
        new Shot("door",0,0,0,65,false,false,145),
        new Shot("door-close",0,0,0,65,false,false,145),
        new Shot("door-person-block",0,4.69f,-6.27f,48,false,false,115),
        new Shot("door-box-block",0,0,-7,65,false,false,130),
        new Shot("compare",0,-3,-9,78,false,false,140),
        new Shot("hud",0,-3,-9,78,false,false,1));


    private final CharacterPhysicsLab lab;
    private final Path output;
    private final List<Shot> shots;
    private final boolean hybrid;
    private final StringBuilder hybridTrace=new StringBuilder("shot,frame,state,motion,grounded,plant_left,plant_right,contact_left,contact_right,door_angle,door_blocked,action_gap,frame_ms,live_fps\n");
    private int impactor;
    private ContextAction interaction;
    private long frameStart;
    private boolean doorChecks;
    private final Vector3 point=new Vector3(), velocity=new Vector3(), left=new Vector3(), right=new Vector3();
    private final StringBuilder trace=new StringBuilder("shot,frame,state,x,y,z,vx,vy,vz,left_x,left_y,left_z,right_x,right_y,right_z,contacts,swing,phase,left_knee_deg,right_knee_deg,left_sole_deg,right_sole_deg,target_y,target_z,vertical_n,internal_contact,step_ms\n");
    private final Matrix4 footFrame=new Matrix4();
    private final Vector3 sole=new Vector3();
    private int shotIndex,frame;

    LocomotionReview(CharacterPhysicsLab lab,Path output,String filter) {
        this.lab=lab;
        this.output=output;
        hybrid=Boolean.getBoolean("village.character.hybridReview");
        var requested=List.of(filter.split(","));
        var available=hybrid?HYBRID_SHOTS:SHOTS;
        shots=available.stream().filter(shot->filter.equals("all") || requested.contains(shot.name)).toList();
        if (shots.isEmpty()) throw new IllegalArgumentException("Unknown locomotion views "+filter);
    }

    void advance() {
        frameStart=System.nanoTime();
        var shot=shots.get(shotIndex);
        var actor=lab.player();
        if (hybrid) {
            advanceHybrid(shot,actor);
            return;
        }
        if (frame==0) {
            lab.profile(shot.profile);
            actor.reset(point.set(shot.x,.04f,shot.z),0);
            lab.camera().reset(0,-8);
            if (!shot.authored) actor.toggleActive();
            for (int i=0;i<60;i++) lab.proofStep(0,0,false,false);
            if (shot.authored) actor.previewClip(shot.run?"Run":"Walk");
        }
        if (shot.name.equals("turn")) lab.camera().yaw=frame<55?0:frame<104?75:-28;
        for (int i=0;i<2;i++) {
            if (shot.authored) actor.advanceClip();
            else lab.proofStep(1,0,shot.run,false);
        }
    }

    private void advanceHybrid(Shot shot, CharacterPhysicsActor actor) {
        String name=shot.name;
        if (frame==0) {
            if (lab.camera().first()!=name.equals("first")) lab.camera().toggle();
            lab.profile(shot.profile);
            if (name.equals("creator")) {
                if (!lab.loadAppearance(Path.of("game/captures/character-creator/profiles/05-short-villager.json")))
                    throw new IllegalStateException("Could not load the saved creator profile");
            }
            boolean door=name.startsWith("door");
            lab.car().reset();
            if (name.equals("door-close")) {
                lab.car().open(true);
                for (int i=0;i<100;i++) lab.proofStep(0,0,false,false);
            }
            boolean approach=name.equals("door") || name.equals("door-close");
            float yaw=door?lab.car().approachYaw():0;
            actor.reset(approach?lab.doorStart(point):point.set(shot.x,name.equals("slope")?2.77f:.04f,shot.z),yaw);
            lab.hybridMode();
            lab.camera().reset(yaw,name.equals("first")?-61:-8);
            for (int i=0;i<24;i++) lab.proofStep(0,0,false,false);
            if (name.equals("drop")) actor.reset(point.set(shot.x,3.4f,shot.z),yaw);
            if (approach) {
                if (!lab.doorAction()) throw new IllegalStateException("Hybrid door approach refused: "+name);
                interaction=actor.action;
            }
            if (name.equals("door-person-block") || name.equals("door-box-block")) {
                if (name.equals("door-box-block")) addImpactor(CollisionLayer.ITEM, new Vector3(4.69f,.35f,-6.27f));
                lab.car().open(true);
            }
        }
        if (name.equals("compare") && (frame==20 || frame==57 || frame==92)) {
            actor.cycleMode(lab.hybridSettings());
            var expected=frame==20?CharacterPhysicsActor.State.ANIMATED
                :frame==57?CharacterPhysicsActor.State.ACTIVE:CharacterPhysicsActor.State.RECOVERY;
            if (actor.state()!=expected) throw new IllegalStateException("Could not switch to "+expected);
        }
        if (name.equals("turn")) lab.camera().yaw=frame<25?0:frame<52?85:-40;
        if (name.equals("first")) {
            lab.camera().pitch=-63+50*HybridFeet.smooth((frame-43)/16f)-48*HybridFeet.smooth((frame-84)/19f);
        }
        if (frame==20) {
            if (name.equals("push")) actor.impulse("chest",point.set(0,0,27));
            if (name.equals("fall")) actor.impulse("chest",point.set(0,15,230));
            if (name.equals("vehicle")) addImpactor(CollisionLayer.VEHICLE,new Vector3(-5.3f,.50f,-9));
            if (name.equals("manual")) actor.ragdoll();
        }
        if (frame==53 && name.equals("door-box-block")) removeImpactor();
        boolean moving=!name.startsWith("door") && !List.of("hud","vehicle","drop","fall","push").contains(name);
        float forward=!moving || name.equals("strafe") || (name.equals("manual") && frame>=20) ? 0
            :name.equals("back")?-1:1;
        if (name.equals("stairs") && frame>90 || name.equals("bumps") && frame>45 || name.equals("slope") && frame>65
            || name.equals("compare"))
            forward=0;
        for (int i=0;i<2;i++) lab.proofStep(forward,name.equals("strafe")?1:0,shot.run,i==0 && name.equals("jump") && frame==15);
        if (lab.car().blocked()) doorChecks=true;
    }

    private void addImpactor(CollisionLayer layer, Vector3 position) {
        var world=lab.world();
        impactor=world.nextId();
        float size=layer==CollisionLayer.VEHICLE?1.0f:.55f;
        world.add(new PhysicsBody.Spec(impactor,PhysicsBody.Type.DYNAMIC,new PhysicsShape.Box(size,size,size),
            PhysicsPose.at(position.x,position.y,position.z),layer==CollisionLayer.VEHICLE?800:34,
            PhysicsMaterial.defaults().get("wood"),layer));
        if (layer==CollisionLayer.VEHICLE) world.velocity(impactor,new Vector3(9,0,0),Vector3.Zero);
    }

    private void removeImpactor() {
        if (impactor==0) return;
        lab.world().remove(impactor);
        impactor=0;
    }

    boolean showHud() { return hybrid && shots.get(shotIndex).name.equals("hud"); }

    void camera() {
        var shot=shots.get(shotIndex);
        var actor=lab.player();
        if (hybrid && shot.name.equals("first")) return;
        poseCenter(actor);
        point.y+=actor.height()*.21f;
        var view=lab.camera().view;
        view.position.set(point).add(0,.13f,actor.height()*(hybrid?1.50f:1.28f));
        view.position.sub(point).rotate(Vector3.Y,shot.angle).add(point);
        view.up.set(Vector3.Y);
        view.lookAt(point);
        view.update();
    }

    private void poseCenter(CharacterPhysicsActor actor) {
        if (actor.ragdoll==null) actor.feet(point).add(0,actor.height()*.25f,0);
        else actor.ragdoll.body("pelvis").position(point);
    }

    void frame() {
        var shot=shots.get(shotIndex);
        var actor=lab.player();
        poseCenter(actor);
        actor.velocity(velocity);
        int contacts=-1,swing=-1;
        float phase=0;
        if (actor.balance!=null) {
            contacts=actor.balance.contacts();
            swing=actor.balance.gait.swing;
            phase=actor.balance.gait.phase();
        }
        float leftKnee,rightKnee,leftSole=0,rightSole=0,targetY=0,targetZ=0,vertical=0;
        String internal="";
        if (actor.balance!=null) {
            var active=actor.balance;
            targetY=active.gait.swing<0?0:active.gait.target.y;
            targetZ=active.gait.swing<0?0:active.gait.target.z;
            vertical=active.verticalHelp();
        }
        if (actor.ragdoll!=null) {
            actor.ragdoll.body("foot.L").position(left);
            actor.ragdoll.body("foot.R").position(right);
            leftKnee=physicalKnee(actor,"shin.L");
            rightKnee=physicalKnee(actor,"shin.R");
            leftSole=tilt(actor.ragdoll.body("foot.L").transform(footFrame));
            rightSole=tilt(actor.ragdoll.body("foot.R").transform(footFrame));
            if (Boolean.getBoolean("village.character.traceOnly")) {
                var doll=actor.ragdoll;
                for (String foot:List.of("foot.L","foot.R")) {
                    for (var hit:lab.world().queries().contacts(doll.body(foot).spec().id(),CollisionLayer.CHARACTER.bit())) {
                        for (var part:doll.rig.parts) if (doll.body(part.bone()).spec().id()==hit.surface().id())
                            internal+=foot+":"+part.bone()+" ";
                    }
                }
            }
        } else {
            if (actor.state()==CharacterPhysicsActor.State.HYBRID) {
                actor.hybridFoot(".L",left);
                actor.hybridFoot(".R",right);
                contacts=actor.plants();
            } else if (actor.clipBone("foot.L")!=null) {
                actor.clipFoot(".L",left);
                actor.clipFoot(".R",right);
            } else {
                left.setZero();
                right.setZero();
            }
            if (actor.clipBone("foot.L")!=null) {
                leftKnee=actor.clipKnee(".L");
                rightKnee=actor.clipKnee(".R");
                leftSole=tilt(actor.clipBone("foot.L"));
                rightSole=tilt(actor.clipBone("foot.R"));
            } else leftKnee=rightKnee=0;
        }
        trace.append(String.format(Locale.ROOT,"%s,%d,%s,%.4f,%.4f,%.4f,%.3f,%.3f,%.3f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%d,%d,%.3f,%.1f,%.1f,%.1f,%.1f,%.4f,%.4f,%.1f,%s,%.3f%n",
            shot.name,frame,actor.state(),point.x,point.y,point.z,velocity.x,velocity.y,velocity.z,
            left.x,left.y,left.z,right.x,right.y,right.z,contacts,swing,phase,leftKnee,rightKnee,leftSole,rightSole,targetY,targetZ,vertical,internal,lab.physicsMs()));
        if (hybrid) hybridTrace.append(String.format(Locale.ROOT,"%s,%d,%s,%s,%b,%b,%b,%d,%d,%.2f,%b,%.4f,%.2f,%d%n",
            shot.name,frame,actor.state(),actor.motion(),actor.grounded(),actor.planted(0),actor.planted(1),
            actor.contact(0),actor.contact(1),lab.car().angle(),lab.car().blocked(),interaction==null?-1:interaction.closest,
            (System.nanoTime()-frameStart)/1e6,Gdx.graphics.getFramesPerSecond()));
        if (!Boolean.getBoolean("village.character.traceOnly")) {
            FrameCapture.save(output.resolve(shot.name).resolve(String.format(Locale.ROOT,"%04d.png",frame)));
        }
        if (++frame<shot.frames) return;
        frame=0;
        removeImpactor();
        if (hybrid && interaction!=null) {
            if (interaction.phase!=ContextAction.Phase.COMPLETE || lab.car().opened()!=shot.name.equals("door"))
                throw new IllegalStateException("Hybrid door did not complete: "+shot.name+" "+interaction.phase+" gap="+interaction.closest);
            interaction=null;
        }
        if (hybrid && shot.name.endsWith("-block")) {
            if (!doorChecks || shot.name.equals("door-box-block") && !lab.car().settled())
                throw new IllegalStateException("Door obstruction failed: "+shot.name);
            doorChecks=false;
        }
        if (++shotIndex==shots.size()) {
            try {
                Files.createDirectories(output);
                Files.writeString(output.resolve("movement.csv"),trace);
                if (hybrid) Files.writeString(output.resolve("hybrid.csv"),hybridTrace);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
            Gdx.app.exit();
        }
    }

    private float tilt(Matrix4 transform) {
        sole.set(Vector3.Y).rot(transform).nor();
        return (float)Math.toDegrees(Math.acos(Math.clamp(sole.y,-1,1)));
    }

    private static float physicalKnee(CharacterPhysicsActor actor,String bone) {
        for (var joint:actor.ragdoll.joints) {
            if (joint.spec.bone().equals(bone)) return (float)Math.toDegrees(joint.constraint.hingeAngle());
        }
        throw new IllegalArgumentException(bone);
    }
}
