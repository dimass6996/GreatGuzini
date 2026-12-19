package village.vehicle;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import village.dev.FrameCapture;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.function.BooleanSupplier;

import static com.badlogic.gdx.Input.Keys.*;

/** Replays keyboard edges, held keys and relative mouse input through the live lab controls. */
final class VehicleInteractionReview {
    private record Stage(String name,int minimum,int limit,Runnable input,BooleanSupplier ready) {}
    private final VehiclePhysicsLab lab;
    private final Path output;
    private final ArrayDeque<Stage> stages=new ArrayDeque<>();
    private final StringBuilder trace=new StringBuilder("stage,tick,state,seat,door,speed,car_z,player_x,player_y,player_z,hand_gap,frame_cpu_ms,live_fps\n");
    private final Vector3 car=new Vector3(),player=new Vector3();
    private final Matrix4 pose=new Matrix4();
    private Stage stage;
    private int tick,frame,profile;
    private int obstacle;
    private final boolean traceOnly=Boolean.getBoolean("village.vehicle.contextTraceOnly");

    VehicleInteractionReview(VehiclePhysicsLab lab,Path output) {
        this.lab=lab;
        this.output=output;
        for (int body:new int[]{0,1,2,3}) {
            add("profile-"+body,35,35,()->{
                profile=body;
                lab.reset(VehicleCourse.Zone.ASPHALT);
                lab.proofProfile(body);
            });
            add("approach",26,26,()->{lab.inputMouse(13,0); key(W,true);});
            add("open",100,310,()->{key(W,false); press(E);},()->lab.interaction().doorFraction()>.98f && !lab.interaction().busy());
            add("enter",75,330,()->press(F),()->lab.interaction().seated() && lab.interaction().doorFraction()<.02f);
            add("cockpit",45,45,()->{press(C);lab.inputMouse(-40,38);});
            add("ignite",25,25,()->press(I));
            add("drive",body==0?174:74,body==0?174:74,()->key(W,true));
            add("turn",body==0?25:10,body==0?25:10,()->key(D,true));
            add("speed-lock",12,12,()->press(F),()->lab.interaction().seated() && lab.interaction().doorFraction()<.02f);
            add("brake",90,240,()->{key(W,false);key(D,false);key(SPACE,true);},
                ()->Math.abs(lab.primary().speed())<.2f);
            add("exit",100,340,()->{key(SPACE,false);press(C);press(F);},
                ()->!lab.interaction().busy() && lab.pilot().walkerId()!=0 && lab.pilot().grounded());
            add("walk-away",34,34,()->key(S,true));
            add("done",12,12,()->key(S,false));
        }
        for (int seat:new int[]{1,2,3}) {
            add("passenger-"+seat,52,52,()->{
                profile=10+seat;
                lab.reset(VehicleCourse.Zone.ASPHALT,seat==2?23:0);
                lab.proofProfile(seat==3?3:0);
                positionAtSeat(seat,2.28f,0);
            });
            add("passenger-door",115,360,()->press(E),()->lab.interaction().seat()==seat
                && lab.interaction().doorFraction()>.98f && !lab.interaction().busy());
            add("passenger-enter",140,390,()->press(F),()->lab.interaction().seated()
                && lab.interaction().seat()==seat && lab.interaction().doorFraction()<.02f);
            add("passenger-exit",145,400,()->press(F),()->!lab.interaction().busy() && lab.pilot().walkerId()!=0 && lab.pilot().grounded());
            add("passenger-close",90,330,()->press(E),()->!lab.interaction().busy()
                && lab.interaction().doorFraction()<.02f);
        }
        add("nose",62,62,()->{
            profile=21;
            lab.reset(VehicleCourse.Zone.ASPHALT);
            lab.pilot().reset(new Vector3(0,.05f,5.75f),180);
        });
        add("nose-door",120,430,()->press(E),()->lab.interaction().doorFraction()>.98f && !lab.interaction().busy());
        add("tail",62,62,()->{
            profile=22;
            lab.reset(VehicleCourse.Zone.ASPHALT);
            lab.pilot().reset(new Vector3(-.2f,.05f,.28f),0);
        });
        add("tail-door",120,430,()->press(E),()->lab.interaction().doorFraction()>.98f && !lab.interaction().busy());
        add("near-sweep",54,54,()->{
            profile=23;
            lab.reset(VehicleCourse.Zone.ASPHALT);
            lab.proofProfile(0);
            positionAtSeat(0,1.42f,0);
        });
        add("blocked-panel",135,220,()->{
            if (!lab.primary().doors.at(0).blockedByActor(lab.pilot().walkerId(),true))
                fail("the player should start inside the swing arc");
            placeBlocker(0);press(E);
        },
            ()->lab.primary().doors.at(0).blocked && lab.interaction().doorFraction()<.94f);
        add("clear-panel",145,275,()->lab.world().remove(obstacle),
            ()->lab.interaction().doorFraction()>.98f && !lab.interaction().busy());
        next();
    }

    private void positionAtSeat(int seat,float x,float offset) {
        var car=lab.primary();
        var door=car.doors.at(seat);
        var position=door.seat.entry().vector();
        position.set(door.side*x,.04f,position.z+offset).mul(car.dynamics.physicsTransform(new Matrix4()));
        lab.pilot().reset(position,door.side>0?-90:90);
    }

    private void placeBlocker(int seat) {
        var car=lab.primary();
        var door=car.doors.at(seat);
        var position=door.center.cpy().mul(door.frame(door.joint.openDegrees()*.91f,
            car.dynamics.physicsTransform(new Matrix4()),new Matrix4())).add(0,-.17f,0);
        var world=lab.world();
        obstacle=world.nextId();
        world.add(new village.physics.PhysicsBody.Spec(obstacle,village.physics.PhysicsBody.Type.STATIC,
            new village.physics.PhysicsShape.Box(.22f,.38f,.22f),
            village.physics.PhysicsPose.at(position.x,position.y,position.z),0,
            village.physics.PhysicsMaterial.defaults().get("wood"),village.physics.CollisionLayer.STRUCTURE));
    }

    private void press(int key) { key(key,true);key(key,false); }
    private void key(int key,boolean press) { lab.inputKey(key,press); }

    private void add(String name,int minimum,int limit,Runnable setup) {
        add(name,minimum,limit,setup,()->true);
    }

    private void add(String name,int minimum,int limit,Runnable setup,BooleanSupplier ready) {
        stages.add(new Stage(name,minimum,limit,setup,ready));
    }

    private void next() {
        tick=0;
        stage=stages.pollFirst();
        if (stage==null) {
            saveTrace();
            Gdx.app.exit();
        } else stage.input.run();
    }

    void advance() {
        if (stage==null) return;
        for (int i=0;i<2;i++) {
            lab.inputStep();
            tick++;
        }
    }

    void frame(long start) {
        if (stage==null) return;
        if (Boolean.getBoolean("village.vehicle.contextHudOnly") && tick==24) {
            FrameCapture.save(output.resolve("hud.png"));
            Gdx.app.exit();
            return;
        }
        var interaction=lab.interaction();
        lab.primary().dynamics.physicsTransform(pose).getTranslation(car);
        lab.pilot().feet(player);
        var fit=lab.primary().results[0];
        if ((stage.name.equals("drive") || stage.name.equals("turn"))
            && Math.abs(lab.primary().speed())>1.6f) {
            var eye=interaction.cabinEye(new Vector3()).mul(lab.primary().pose);
            if (lab.camera().position.dst2(eye)>.025f*.025f) fail("camera drifted away from the seat");
        }
        trace.append(String.format(Locale.ROOT,"%s/%s,%d,%s,%d,%.4f,%.3f,%.3f,%.3f,%.3f,%.3f,%s,%.3f,%d%n",
            profile,stage.name,tick,interaction.status(),interaction.seat(),interaction.doorFraction(),lab.primary().speed(),
            car.z,player.x,player.y,player.z,fit==null?"":String.format(Locale.ROOT,"%.4f",fit.handGap()),
            (System.nanoTime()-start)/1e6,Gdx.graphics.getFramesPerSecond()));
        if (!traceOnly && profile==0) {
            FrameCapture.save(output.resolve("frames").resolve(String.format(Locale.ROOT,"%05d.png",frame++)));
        }
        if (tick>=stage.minimum && stage.ready.getAsBoolean()) {
            if (stage.name.equals("drive") && Math.abs(lab.primary().speed())<1.6f) fail("driver did not move");
            if (stage.name.equals("done") && lab.interaction().seated()) fail("walking did not resume");
            next();
        } else if (tick>=stage.limit) fail("timed out");
    }

    private void fail(String reason) {
        saveTrace();
        throw new IllegalStateException("Profile "+profile+" "+stage.name+": "+reason+" ("+lab.interaction().status()+")");
    }

    private void saveTrace() {
        try {
            Files.createDirectories(output);
            Files.writeString(output.resolve("cycle.csv"),trace);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
