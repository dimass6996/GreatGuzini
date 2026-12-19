package village.vehicle;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.Matrix4;
import village.dev.FrameCapture;
import village.dev.FrameMetrics;
import village.physics.*;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Locale;

final class VehiclePhysicsReview implements AutoCloseable {
    private static final int SAMPLES=150;
    private record Stage(String shot,int ticks,float pedal,float steer,boolean handbrake,Runnable setup) {}

    private final VehiclePhysicsLab lab;
    private final Path output;
    private final ArrayDeque<Stage> stages=new ArrayDeque<>();
    private final FrameMetrics metrics=new FrameMetrics(SAMPLES);
    private final Vector3 point=new Vector3();
    private final StringBuilder trace=new StringBuilder("shot,tick,speed_kmh,gear,rpm,mass_kg,front_share,position_x,position_y,position_z,grounded,guard_hits,driver_hand_gap_m\n");
    private final StringBuilder wheels=new StringBuilder("shot,wheel,surface,contact,length_m,load_n,steer_deg,omega_rad_s,slip_m_s,lateral_m_s,locked\n");
    private final StringBuilder steeringTrace=new StringBuilder("shot,yaw,pedal,input_right,right_displacement,right_heading,physical_yaw,rendered_yaw,rendered_rim_side\n");
    private Stage stage;
    private float proofYaw;
    private final Vector3 initial=new Vector3();
    private int frames;
    private boolean bench,airborne,landed,crateMoved,carContact;
    private int airborneTicks;
    private double tickTotal;
    private int tickSamples;

    VehiclePhysicsReview(VehiclePhysicsLab lab,Path output) {
        this.lab=lab;
        this.output=output;
        add("01-start",92,0,0,false,()->lab.proofLook(-45,15,7.2f));
        add("02-open-door",12,0,0,false,lab::proofInteraction);
        add("03-driver",45,0,0,false,()->{});
        add("04-cockpit",10,0,0,false,()->{requireSeat();lab.proofCamera();});
        add("05-122cm",9,0,0,false,()->lab.proofProfile(1));
        add("06-222cm",9,0,0,false,()->lab.proofProfile(2));
        add("07-belly",12,0,0,false,()->lab.proofProfile(4));
        add("07a-load-100kg",55,0,0,false,()->{
            lab.proofProfile(0);lab.proofCamera();lab.proofCargo();lab.proofLook(-43,21,8.0f);
        });
        add("08-load-300kg",64,0,0,false,()->{
            lab.proofFill();lab.proofCargo();lab.proofDebug();
        });
        add("09-accelerating",164,1,0,false,()->{lab.proofFill();lab.proofDebug();});
        add("10-coasting",51,0,0,false,()->{});
        add("11-handbrake",39,0,.70f,true,()->{lab.proofLook(-40,16,7.5f);});
        add("12-reverse",138,-1,0,false,()->{});
        add("13-exit",145,0,0,true,()->{});
        add("14-outside",58,0,0,true,lab::proofInteraction);
        add("15-mixed-wheel-contacts",96,0,0,false,()->{
            lab.reset(VehicleCourse.Zone.MIXED);lab.proofLook(134,22,6.1f);lab.proofDebug();
        });
        add("16-humps",208,1,0,false,()->{
            lab.reset(VehicleCourse.Zone.BUMPS);lab.proofInteraction();
        });
        add("17-ramp",460,1,0,false,()->{requireSeat();lab.proofLook(-28,17,8);});
        add("18-impact-course",625,1,0,false,()->{
            lab.reset(VehicleCourse.Zone.COLLISION);lab.proofInteraction();lab.proofLook(-39,15,7.35f);
        });
        add("19-ditch",253,1,.29f,false,()->{
            lab.reset(VehicleCourse.Zone.DITCH);lab.proofInteraction();lab.proofLook(23,21,8.3f);
        });
        add("20-benchmark",SAMPLES+50,.56f,0,false,()->{
            lab.reset(VehicleCourse.Zone.ASPHALT);lab.proofInteraction();bench=true;metrics.reset();
        });
        add("21-headlamps",13,0,0,false,()->{bench=false;lab.proofLook(147,13,6.6f);lab.proofHeadlamps();});
        add("22-cockpit-turn",35,.64f,.58f,false,lab::proofCamera);
        direction("direction-a",0,1,-1);
        direction("direction-d",23,1,1);
        direction("direction-reverse-a",-20,-1,-1);
        direction("direction-reverse-d",16,-1,1);
        next();
    }

    private void direction(String name,float yaw,float pedal,float steer) {
        add(name,161,pedal,steer*.48f,false,()->{
            lab.reset(VehicleCourse.Zone.ASPHALT,yaw);
            proofYaw=yaw;
            lab.primary().dynamics.physicsTransform(new Matrix4()).getTranslation(initial);
            lab.proofInteraction();
            lab.proofLook(yaw+(steer>0?42:-42),18,6.6f);
            lab.proofDebug();
        });
    }

    private void add(String shot,int duration,float pedal,float steer,boolean handbrake,Runnable setup) {
        stages.add(new Stage(shot,duration,pedal,steer,handbrake,setup));
    }

    private void next() {
        frames=0;
        stage=stages.pollFirst();
        if (stage!=null) {
            stage.setup().run();
            return;
        }
        try {
            Files.createDirectories(output);
            Files.writeString(output.resolve("drive.csv"),trace.toString());
            Files.writeString(output.resolve("wheels.csv"),wheels.toString());
            Files.writeString(output.resolve("directions.csv"),steeringTrace.toString());
            var performance=metrics.summary();
            var summary=String.format(Locale.ROOT,
                "renderer=%s%nwidth=%d%nheight=%d%nframes=%d%nframe_mean_ms=%.3f%nframe_p95_ms=%.3f%nfps=%.2f%ndraws_min=%d%ndraws_max=%d%nbullet_and_wheels_mean_ms=%.4f%nairborne_ticks=%d%nlanded=%s%nitem_contact=%s%ntwo_car_contact=%s%n",
                Gdx.graphics.getGLVersion().getRendererString(),Gdx.graphics.getBackBufferWidth(),
                Gdx.graphics.getBackBufferHeight(),SAMPLES,performance.meanMs(),performance.p95Ms(),1000/performance.meanMs(),
                performance.minimumDraws(),performance.maximumDraws(),tickTotal/Math.max(1,tickSamples),
                airborneTicks,landed,crateMoved,carContact);
            Files.writeString(output.resolve("benchmark.txt"),summary);
            System.out.println(summary);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Gdx.app.exit();
    }

    void advance() {
        metrics.startFrame();
        if (stage==null) return;
        long time=System.nanoTime();
        lab.proofTick(stage.pedal(),stage.steer(),stage.handbrake(),0,0);
        if (bench && frames>=50) {
            tickTotal+=(System.nanoTime()-time)/1e6;
            tickSamples++;
        }
    }

    void frame(long start) {
        if (stage==null) return;
        frames++;
        var car=lab.primary().dynamics;
        int contacts=(int)car.wheels().stream().filter(w->w.grounded).count();
        if (stage.shot().equals("17-ramp")) {
            if (contacts==0 && Math.abs(car.signedSpeed())>3) {
                airborneTicks++;
                if (!airborne) save("17a-airborne");
                airborne=true;
            } else if (airborne && !landed && contacts>=2) {
                save("17b-landing");
                landed=true;
            }
        }
        if (stage.shot().equals("18-impact-course")) {
            if (!crateMoved && !lab.world().queries().contacts(car.id(),CollisionLayer.ITEM.bit()).isEmpty()) {
                crateMoved=true;
                save("18a-crate-impact");
            }
            if (!carContact && !lab.world().queries().contacts(car.id(),CollisionLayer.VEHICLE.bit()).isEmpty()) {
                carContact=true;
                save("18b-car-impact");
            }
        }
        if (bench && frames>50) {
            Gdx.gl.glFinish();
            metrics.addFrame((System.nanoTime()-start)/1e6);
        }
        if (frames>=stage.ticks()) {
            save(stage.shot());
            report(stage.shot(),contacts);
            if (stage.shot().startsWith("direction-")) verifyDirection();
            next();
        }
    }

    private void report(String shot,int grounded) {
        var car=lab.primary().dynamics;
        car.body().position(point);
        var rig=lab.primary();
        int driver=0;
        while (!rig.isDriver(driver)) driver++;
        var position=rig.results[driver];
        trace.append(String.format(Locale.ROOT,"%s,%d,%.3f,%d,%.1f,%.2f,%.3f,%.3f,%.3f,%.3f,%d,%d,%s%n",shot,
            lab.world().tick(),car.signedSpeed()*3.6f,car.gear(),car.rpm(),car.mass(),car.frontDistribution(),
            point.x,point.y,point.z,grounded,car.guardHits(),position==null?"":String.format(Locale.ROOT,"%.3f",position.handGap())));
        for (var wheel:car.wheels()) {
            wheels.append(String.format(Locale.ROOT,"%s,%s,%s,%b,%.4f,%.2f,%.2f,%.3f,%.3f,%.3f,%b%n",shot,
                wheel.definition.node(),wheel.surface==null?"air":wheel.surface.id(),wheel.grounded,wheel.length,
                wheel.load,wheel.steer,wheel.omega,wheel.longSlip,wheel.sideSlip,wheel.locked));
        }
    }

    private void requireSeat() {
        if (!lab.seated()) throw new IllegalStateException("Driver failed to board through the normal entry action");
    }

    private void verifyDirection() {
        requireSeat();
        var car=lab.primary();
        float side=Math.signum(stage.steer());
        var right=new Vector3(-1,0,0).rotate(Vector3.Y,proofYaw);
        var pose=car.dynamics.physicsTransform(new Matrix4());
        float path=pose.getTranslation(new Vector3()).sub(initial).dot(right);
        float heading=Vector3.Z.cpy().rot(pose).dot(right);
        var front=car.dynamics.wheels().stream().filter(w->w.front).findFirst().orElseThrow();
        float visual=car.visual.renderedFrontAxleAngle(front.definition.node());
        float rimSide=car.visual.renderedWheelTwist();
        if (path*side<.15f || heading*side*stage.pedal()<.08f || front.steer*side>=0
            || Math.abs(visual-front.steer)>2 || rimSide*side<=0) {
            throw new IllegalStateException(stage.shot()+": path "+path+", heading "+heading+
                ", physical "+front.steer+", rendered "+visual+", rim "+rimSide);
        }
        steeringTrace.append(String.format(Locale.ROOT,"%s,%.1f,%.1f,%.2f,%.4f,%.4f,%.3f,%.3f,%.3f%n",
            stage.shot(),proofYaw,stage.pedal(),stage.steer(),path,heading,front.steer,visual,rimSide));
    }

    private void save(String name) { FrameCapture.save(output.resolve(name+".png")); }

    @Override public void close() { metrics.close(); }
}
