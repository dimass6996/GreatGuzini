package village.character;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.math.Vector3;
import village.dev.FrameCapture;

import java.io.UncheckedIOException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static com.badlogic.gdx.Input.Keys.*;

/** Records real frames and camera-space hand samples from Character Physics Lab. */
final class FirstPersonReview {
    private record Shot(String name,int profile,float x,float z,int frames) {}
    private static final List<Shot> SHOTS=List.of(
        new Shot("walk",0,-3,-12,134),new Shot("run",0,-6.8f,-12,90),
        new Shot("run-camera",0,-6.8f,-12,90),new Shot("jump",0,-3,-12,82),new Shot("stairs",0,5,-4,115),
        new Shot("short",1,-3,-12,90),new Shot("tall",2,-3,-12,90),
        new Shot("full",3,-3,-12,90),new Shot("belly",5,-3,-12,90),
        new Shot("wall",0,-.55f,7.28f,70),new Shot("eye-pitch",0,-3,-12,60),new Shot("fall",0,-3,-12,123),
        new Shot("vehicle",0,0,0,408),new Shot("third",0,-3,-12,1),
        new Shot("shadow",0,-3,-12,1),new Shot("hud",0,-3,-12,1));
    private final CharacterPhysicsLab lab;
    private final Path output;
    private final List<Shot> shots;
    private final Vector3 point=new Vector3(),speed=new Vector3(),left=new Vector3(),right=new Vector3();
    private final Vector3 levelEye=new Vector3();
    private final StringBuilder trace=new StringBuilder("shot,frame,state,motion,speed,y,pitch,left_x,left_y,right_x,right_y,interaction,car_mps,cpu_ms,fps,horizontal_eye_offset_m\n");
    private final boolean samplesOnly=Boolean.getBoolean("village.character.firstPersonSamples");
    private final boolean traceOnly=Boolean.getBoolean("village.character.firstPersonTrace");
    private int index,frame;
    private boolean brake;
    private int leftFrames,rightFrames;
    private float maxSpeed;

    FirstPersonReview(CharacterPhysicsLab lab,Path output) {
        this.lab=lab;
        this.output=output;
        String filter=System.getProperty("village.character.firstPersonViews","all");
        var requested=List.of(filter.split(","));
        shots=SHOTS.stream().filter(s->filter.equals("all") || requested.contains(s.name)).toList();
        if (shots.isEmpty()) throw new IllegalArgumentException("Unknown first person shots "+filter);
    }

    boolean braking() { return brake; }
    boolean showHud() { return shots.get(index).name.equals("hud"); }

    void advance() {
        var shot=shots.get(index);
        var actor=lab.player();
        var camera=lab.camera();
        String name=shot.name;
        if (frame==0) {
            leftFrames=rightFrames=0;
            maxSpeed=0;
            lab.reset();
            lab.profile(shot.profile);
            boolean first=!name.equals("third");
            if (camera.first()!=first) lab.inputKey(C);
            float yaw=name.equals("shadow")?-132:0;
            actor.reset(point.set(shot.x,.045f,shot.z),yaw);
            camera.reset(yaw,0);
            for (int i=0;i<25;i++) lab.proofStep(0,0,false,false);
            camera.reset(yaw,0);
            if (showHud()) lab.inputKey(F7);
        }

        if (name.equals("vehicle")) {
            vehicle();
            return;
        }
        brake=false;
        boolean moving=switch (name) {
            case "walk" -> frame>=18 && frame<104;
            case "run","run-camera" -> frame>=10 && frame<77;
            case "fall" -> frame<22 || frame>102;
            case "third","shadow","hud","eye-pitch" -> false;
            default -> frame<shot.frames-15;
        };
        if (name.equals("eye-pitch")) {
            if (frame>=8 && frame<44) lab.mouseLook(0,14);
        } else camera.pitch=switch (name) {
            case "walk" -> -82*HybridFeet.smooth((frame-79)/31f)+82*HybridFeet.smooth((frame-118)/15f);
            case "short","tall","full","belly" -> -82*HybridFeet.smooth((frame-45)/27f);
            case "stairs" -> -9-30*HybridFeet.smooth((frame-55)/38f);
            case "fall" -> -15;
            case "run-camera" -> -12;
            case "shadow" -> -43;
            case "wall" -> -82*HybridFeet.smooth((frame-31)/26f);
            default -> 0;
        };
        if (name.equals("fall") && frame==22) lab.inputKey(R);
        if (name.equals("run-camera")) camera.yaw=21*HybridFeet.smooth((frame-40)/16f);
        boolean running=name.equals("run") || name.equals("run-camera");
        for (int i=0;i<2;i++) lab.proofStep(moving?1:0,0,running,name.equals("jump") && frame==23 && i==0);
    }

    private void vehicle() {
        if (frame==0) lab.inputKey(F6);
        if (frame==17) lab.inputKey(E);
        if (frame==96) {
            check(lab.interaction().seat()==0 && lab.interaction().doorFraction()>.98f,"driver door");
            lab.inputKey(F);
        }
        if (frame==172) lab.inputKey(I);
        if (frame==293) {
            check(lab.interaction().seated() && lab.interaction().seat()==0 && maxSpeed>1,"driving");
            lab.inputKey(F);
        }
        float focus=HybridFeet.smooth((frame-2)/24f);
        if (frame<100) lab.camera().yaw=-90+52*focus+42*HybridFeet.smooth((frame-50)/30f);
        lab.camera().pitch=-13-16*focus+16*HybridFeet.smooth((frame-65)/40f);
        float glance=HybridFeet.smooth((frame-157)/20f)-HybridFeet.smooth((frame-187)/20f);
        if (frame>=157 && frame<208) lab.camera().yaw=55*glance;
        lab.camera().pitch-=31*glance;
        if (frame>=330) lab.camera().yaw=85*HybridFeet.smooth((frame-330)/49f);
        brake=frame>=237 && frame<293;
        for (int i=0;i<2;i++) lab.proofStep(frame>=180 && frame<237 || frame>=390?1:0,
            frame>=211 && frame<228?.46f:0,false,false);
    }

    void frame(long start) {
        var shot=shots.get(index);
        var actor=lab.player();
        var camera=lab.camera();
        actor.velocity(speed);
        project(actor.renderedHand(".L",left));
        project(actor.renderedHand(".R",right));
        var ride=lab.interaction().riding();
        float carSpeed=ride==null?0:ride.speed();
        maxSpeed=Math.max(maxSpeed,carSpeed);
        if (camera.pitch==0 && speed.len2()>2.25f) {
            if (inFrame(left)) leftFrames++;
            if (inFrame(right)) rightFrames++;
        }
        check(Float.isFinite(camera.view.position.len2()),"camera position");
        float eyeHeight=camera.view.position.y-actor.feet(point).y;
        actor.eye(point);
        double eyeOffset=Math.hypot(camera.view.position.x-point.x,camera.view.position.z-point.z);
        // The middle of this shot is an unobstructed sprint with a change of heading.
        if (shot.name.equals("run-camera") && frame>=24 && frame<=66) {
            check(actor.motion()==ActiveAnimation.Motion.RUN,"running during camera check");
            check(eyeOffset<.015,"camera within 1.5 cm of the eye socket");
        }
        if (shot.name.equals("eye-pitch")) {
            if (frame==7) levelEye.set(camera.view.position);
            if (frame>7) check(camera.view.position.dst(levelEye)<.005f,"pitch keeps the camera at the same point");
            if (frame==44) check(camera.pitch==CharacterPhysicsCamera.MAX_LOOK_DOWN
                && camera.view.direction.z>.06f,"view stops before vertical");
        }
        trace.append(String.format(Locale.ROOT,"%s,%d,%s,%s,%.3f,%.3f,%.2f,%.4f,%.4f,%.4f,%.4f,%s,%.3f,%.3f,%d,%.4f%n",
            shot.name,frame,actor.state(),actor.motion(),Math.hypot(speed.x,speed.z),
            eyeHeight,camera.pitch,left.x,left.y,right.x,right.y,
            lab.interaction().status(),carSpeed,
            (System.nanoTime()-start)/1e6,Gdx.graphics.getFramesPerSecond(),eyeOffset));
        if (!traceOnly && (!samplesOnly || frame%6==0)) {
            FrameCapture.save(output.resolve(shot.name).resolve(String.format(Locale.ROOT,"%04d.png",frame)));
        }
        if (++frame<shot.frames) return;
        switch (shot.name) {
            case "walk","run","short","tall","full","belly" -> check(leftFrames>0 && rightFrames>0,"visible palms");
            case "vehicle" -> check(!lab.interaction().busy() && actor.walkerId()!=0,"exit");
            case "fall" -> check(actor.motion()==ActiveAnimation.Motion.WALK,"recovery");
            case "stairs" -> check(actor.feet(point).y>1,"stair ascent");
        }
        frame=0;
        if (++index<shots.size()) return;
        try {
            Files.createDirectories(output);
            Files.writeString(output.resolve("camera.csv"),trace);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        Gdx.app.exit();
    }

    private static boolean inFrame(Vector3 hand) {
        return hand.x>0 && hand.x<1 && hand.y>0 && hand.y<1;
    }

    private void check(boolean passed,String expected) {
        if (!passed) throw new IllegalStateException(shots.get(index).name+" at "+frame+" expected "+expected);
    }

    private void project(Vector3 hand) {
        var camera=lab.camera().view;
        if (point.set(hand).sub(camera.position).dot(camera.direction)<=camera.near) {
            hand.set(-1,-1,0);
        } else {
            camera.project(hand);
            hand.x/=Gdx.graphics.getWidth();
            hand.y/=Gdx.graphics.getHeight();
        }
    }
}
