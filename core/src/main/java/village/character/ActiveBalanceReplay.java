package village.character;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import village.controls.TravelFrame;
import village.dev.FrameCapture;
import village.dev.FrameMetrics;
import village.physics.CollisionLayer;
import village.physics.PhysicsBody;
import village.physics.PhysicsConfig;
import village.physics.PhysicsMaterial;
import village.physics.PhysicsPose;
import village.physics.PhysicsShape;
import village.physics.PhysicsQueries;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

final class ActiveBalanceReplay {
    private record Trial(String name,int figure,Vector3 start,float yaw,float forward,float right,int warm,int walk,
                         int duration,int pushAt,Vector3 impulse,int shot,float lookPitch,boolean first,boolean debug) {}

    private final CharacterPhysicsLab lab;
    private final Path output;
    private final List<Trial> trials=new ArrayList<>();
    private final StringBuilder trace=new StringBuilder("trial,profile,ticks,state,x_m,y_m,z_m,along_m,moving_m,peak_speed_mps,settled_mean_mps,anchor_max_m,landings,single_support_ticks,stance_slide_max_m,arm_wall,chest_wall,step_top,dynamic_only,recovery_accepted,recovery_slope_deg,turn_deg,fall_speed_before,fall_speed_after,physics_mean_ms,physics_p95_ms,idle_drift_m,energy_early_j,energy_late_j,response_ticks,motions,rise_m,head_error_deg,door_deg,handle_gap_m,path_m,stumble_ticks,fall_tick,air_ticks,door_blocked_ticks,door_max_deg_s,door_block_angle,door_pelvis_peak_mps,recovery_steps,pass\n");
    private final FrameMetrics frames=new FrameMetrics(80);
    private final List<String> failed=new ArrayList<>();
    private boolean singleSupportShot;
    private static final List<Vector3> FLAT_ROUTE=List.of(new Vector3(-8,0,-1),new Vector3(1,0,-1),
        new Vector3(1,0,-11),new Vector3(-8,0,-11));
    private final Vector3 lastRoutePoint=new Vector3();
    private int routePoint,stumbleTicks,fallTick,airTicks,blockTicks,obstacle,recoverySteps;
    private float travelled,doorRate,blockAngle,lastDoorAngle,doorPelvisPeak;
    private boolean blockingApproachRefused,prepShot,landingShot;
    private final EnumSet<ActiveAnimation.Motion> motions=EnumSet.noneOf(ActiveAnimation.Motion.class);
    private ContextAction doorAction;
    private boolean reachShot;
    private float baseY,rise,gazeSum;
    private int gazeTicks;
    private final Vector3 point=new Vector3(),startMove=new Vector3(),stopMove=new Vector3(),velocity=new Vector3(),direction=new Vector3();
    private int index,tick,landings,singleSupport,settledSamples,response;
    private double[] timings;
    private double settledSpeed,earlyEnergy,lateEnergy;
    private final Matrix4 bodyFrame=new Matrix4();
    private final com.badlogic.gdx.math.Quaternion bodyRotation=new com.badlogic.gdx.math.Quaternion();
    private float peak,anchor,slide,fallBefore,fallAfter,recoverySlope;
    private boolean armWall,chestWall,stepTop,dynamicOnly,recovered,done;

    ActiveBalanceReplay(CharacterPhysicsLab lab,Path output) {
        this.lab=lab;
        this.output=output;
        for (int figure:new int[]{0,1,2,5}) {
            add("stand-"+figure,figure,0,0,0,0,0,0,3600,0,null,3600,figure==0);
            add("walk-"+figure,figure,0,0,0,1,0,300,480,0,null,127,false);
        }
        add("reverse",0,0,0,0,-1,0,240,390,0,null,153,false);
        add("right-turn",0,0,0,74,0,1,240,390,0,null,153,false);
        add("left",0,0,0,0,0,-1,240,390,0,null,143,false);
        add("turn-in-place",0,0,0,115,0,0,0,330,0,null,330,true);
        add("weak-side",0,0,0,0,1,0,210,365,115,new Vector3(-14,0,0),120,true);
        add("weak-front",0,0,0,0,1,0,210,365,115,new Vector3(0,0,-14),120,false);
        add("weak-back",0,0,0,0,1,0,210,365,115,new Vector3(0,0,14),120,false);
        add("strong-side",0,0,0,0,1,0,280,350,112,new Vector3(-240,0,0),146,false);
        add("wall",0,-.55f,7.05f,0,1,0,260,375,0,null,246,true);
        add("arm-wall",0,-.5f,8.66f,-90,0,0,0,175,84,new Vector3(0,0,24),96,true);
        add("shallow-step",0,3.10f,-1.45f,0,1,0,300,430,0,null,230,false);
        add("ledge",0,13.4f,7.00f,0,1,0,450,560,0,null,264,false);
        trials.add(new Trial("slope-recovery",0,new Vector3(-10,1.79f,7.5f),90,0,0,0,0,255,0,null,230,-16,false,false));
        trials.add(new Trial("first-person",5,new Vector3(0,.04f,0),0,1,0,80,120,255,0,null,162,-72,true,false));
        trials.add(new Trial("first-person-standard",0,new Vector3(0,.04f,0),0,1,0,80,120,255,0,null,162,-69,true,false));
        trials.add(new Trial("first-person-idle",0,new Vector3(0,.04f,0),0,0,0,75,0,170,0,null,138,-75,true,false));
        trials.add(new Trial("first-person-passive",0,new Vector3(0,.04f,0),0,0,0,0,0,120,75,
            new Vector3(-240,0,0),100,-57,true,false));
        trials.add(new Trial("performance",0,new Vector3(0,.04f,0),0,1,0,100,100,180,0,null,180,-13,false,false));
        add("run",0,0,-5,0,1,0,300,480,0,null,184,false);
        add("run-short",5,0,-5,0,1,0,240,400,0,null,163,false);
        trials.add(new Trial("jump",0,new Vector3(0,.04f,0),0,1,0,75,105,260,0,null,102,-9,false,true));
        trials.add(new Trial("jump-first-person",5,new Vector3(0,.04f,0),0,0,0,75,0,220,0,null,103,-22,true,false));
        trials.add(new Trial("gaze",0,new Vector3(0,.04f,0),37,0,0,45,0,215,0,null,210,-21,false,true));
        trials.add(new Trial("door",0,new Vector3(),-90,0,0,65,0,270,0,null,145,-13,false,true));
        trials.add(new Trial("door-close",0,new Vector3(),-90,0,0,65,0,270,0,null,151,-13,false,true));
        trials.add(new Trial("muscle-panel",0,new Vector3(0,.04f,0),0,0,0,0,0,88,0,null,88,-13,false,false));
        for (int figure:new int[]{0,1,2,5})
            add("route-"+figure,figure,-8,-10,0,1,0,1800,1970,0,null,1300,figure==0);
        add("route-run",0,-8,-10,0,1,0,1440,1610,0,null,640,false);
        for (int figure:new int[]{0,1,2,5})
            add("jump-idle-"+figure,figure,-2,-4,0,0,0,0,245,0,null,110,false);
        add("jump-run",0,-1,-9,0,1,0,170,345,0,null,135,true);
        trials.add(new Trial("door-person-block",0,new Vector3(4.69f,.04f,-6.27f),-90,0,0,75,0,235,0,null,206,-13,false,true));
        trials.add(new Trial("door-box-block",0,new Vector3(0,.04f,-7),-35,0,0,60,0,390,0,null,178,-13,false,true));
        add("sharp-turns",0,-6,-9,0,1,0,960,1100,0,null,358,true);
        add("reversal-stress",0,-4,-7,0,1,0,840,1000,0,null,411,true);
        add("bumps",0,-3.22f,4.35f,0,1,0,285,415,0,null,235,true);
        add("stair-ascent",0,5,-4,0,1,0,660,830,0,null,706,false);
        trials.add(new Trial("panel",0,new Vector3(0,.04f,0),0,0,0,0,0,80,0,null,80,-13,false,false));
    }

    private void add(String name,int figure,float x,float z,float yaw,float forward,float right,int walk,
                     int duration,int pushAt,Vector3 impulse,int shot,boolean debug) {
        trials.add(new Trial(name,figure,new Vector3(x,.04f,z),yaw,forward,right,75,walk,duration,pushAt,impulse,shot,-13,false,debug));
    }

    private void begin(Trial t) {
        var actor=lab.player();
        lab.profile(t.figure);
        boolean doorTrial=t.name.startsWith("door");
        boolean approach=t.name.equals("door") || t.name.equals("door-close");
        actor.reset(approach?lab.doorStart(new Vector3()):t.start,
            t.name.equals("arm-wall")||t.name.equals("slope-recovery")||doorTrial?t.yaw:0);
        if (lab.camera().first()!=t.first) lab.camera().toggle();
        lab.camera().reset(t.name.equals("arm-wall")?-34:doorTrial?t.yaw:0,t.lookPitch);
        lab.debug(t.debug,false);
        lab.musclePanel(t.name.equals("muscle-panel"));
        if (t.name.equals("panel")) lab.panel(true);
        if (t.name.equals("slope-recovery")) actor.activate(Vector3.Zero,new Vector3(.9f,0,.2f),false);
        else actor.toggleActive();
        timings=new double[t.duration];
        motions.clear();
        gazeTicks=0;
        rise=gazeSum=0;
        baseY=actor.ragdoll.center(point).y;
        doorAction=null;
        routePoint=stumbleTicks=airTicks=blockTicks=recoverySteps=0;
        prepShot=landingShot=false;
        fallTick=-1;
        travelled=doorRate=blockAngle=doorPelvisPeak=0;
        lastDoorAngle=lab.car().angle();
        blockingApproachRefused=false;
        actor.ragdoll.center(lastRoutePoint);
        reachShot=false;
        singleSupport=landings=settledSamples=0;
        response=-1;
        peak=anchor=slide=fallBefore=fallAfter=recoverySlope=0;
        settledSpeed=earlyEnergy=lateEnergy=0;
        armWall=chestWall=stepTop=recovered=false;
        dynamicOnly=true;
        actor.ragdoll.center(startMove);
        stopMove.set(startMove);
        TravelFrame.movement(t.forward,t.right,t.yaw,direction);
        if (t.name.equals("arm-wall")) actor.raiseArm();
        if (t.name.equals("door-box-block")) {
            var world=lab.world();
            obstacle=world.nextId();
            world.add(new PhysicsBody.Spec(obstacle,PhysicsBody.Type.STATIC,new PhysicsShape.Box(.29f,.92f,.27f),
                PhysicsPose.at(4.66f,.50f,-6.29f),0,PhysicsMaterial.defaults().get("wood"),CollisionLayer.STRUCTURE));
        }
    }

    void advance() {
        if (done) return;
        var t=trials.get(index);
        var actor=lab.player();
        if (tick==0) begin(t);
        int nextFrame=tick<t.shot?t.shot:t.duration;
        int stride=t.name.equals("performance")?1:
            t.name.startsWith("door") || t.name.equals("jump-idle-0")?4:24;
        int batch=Math.min(stride,nextFrame-tick);
        frames.startFrame();
        for (int i=0;i<batch;i++,tick++) {
            boolean moving=tick>=t.warm && tick<t.warm+t.walk;
            if (tick==t.warm && actor.ragdoll!=null) actor.ragdoll.center(startMove);
            if (tick>=t.warm && !t.name.equals("arm-wall") && !t.name.equals("door")) lab.camera().yaw=t.yaw;
            if (tick==t.warm && (t.name.equals("door") || t.name.equals("door-close")) && lab.doorAction())
                doorAction=actor.action;
            if (tick==t.warm && t.name.equals("door-person-block")) {
                blockingApproachRefused=!lab.doorAction();
                lab.car().open(true);
            }
            if (t.name.equals("door-box-block")) {
                if (tick==t.warm) lab.car().open(true);
                if (tick==239) lab.world().remove(obstacle);
            }
            int jumpTick=t.name.equals("jump-run")?t.warm+39:t.warm;
            if (tick==jumpTick && t.name.startsWith("jump") && actor.ragdoll!=null) {
                baseY=actor.ragdoll.center(point).y;
                rise=0;
            }
            if (t.impulse!=null && tick==t.pushAt)
                actor.impulse(t.name.equals("arm-wall")?"forearm.L":"chest",t.impulse);
            if (t.name.equals("slope-recovery") && tick>=24 && tick<180 && tick%4==0 && !recovered) {
                recovered=actor.recover();
                if (recovered) {
                    var feet=actor.feet(point);
                    var floor=lab.world().queries().raycast(feet.cpy().add(0,.1f,0),feet.cpy().sub(0,.6f,0),
                        new PhysicsQueries.Filter(CollisionLayer.TERRAIN.bit(),0));
                    if (floor!=null) recoverySlope=(float)Math.toDegrees(Math.acos(floor.normal().y));
                }
            }
            float forward=moving?t.forward:0;
            float right=moving?t.right:0;
            if (moving && t.name.startsWith("route-")) {
                actor.ragdoll.center(point);
                if (point.dst2(FLAT_ROUTE.get(routePoint))<1.38f*1.38f)
                    routePoint=(routePoint+1)%FLAT_ROUTE.size();
                lab.camera().yaw=TravelFrame.heading(velocity.set(FLAT_ROUTE.get(routePoint)).sub(point));
            }
            if (moving && t.name.equals("sharp-turns")) {
                int part=tick-t.warm;
                int leg=part/160;
                forward=part%160<108?1:0;
                lab.camera().yaw=(leg%4)*90;
            }
            if (moving && t.name.equals("reversal-stress")) {
                int leg=(tick-t.warm)/84;
                lab.camera().yaw=(leg/2)%2==0?0:90;
                forward=leg%2==0?1:-1;
            }
            boolean wasActive=actor.balance!=null;
            float prior=actor.velocity(velocity).len();
            boolean sprint=t.name.startsWith("run") || t.name.equals("route-run") || t.name.equals("jump-run");
            lab.proofStep(forward,right,moving && sprint,tick==jumpTick && t.name.startsWith("jump"));
            if (t.name.startsWith("door")) {
                if (tick>=t.warm) doorPelvisPeak=Math.max(doorPelvisPeak,actor.velocity(velocity).len());
                float now=lab.car().angle();
                doorRate=Math.max(doorRate,Math.abs(now-lastDoorAngle)/(float)PhysicsConfig.STEP);
                lastDoorAngle=now;
                if (lab.car().blocked()) {
                    if (blockTicks==0) blockAngle=now;
                    blockTicks++;
                }
            }
            if (wasActive && actor.balance==null) {
                fallTick=tick;
                fallBefore=prior;
                fallAfter=actor.velocity(velocity).len();
            }
            timings[tick]=lab.physicsMs();
            inspect(t);
            if (moving && actor.ragdoll!=null) {
                actor.ragdoll.center(stopMove);
                travelled+=(float)Math.hypot(stopMove.x-lastRoutePoint.x,stopMove.z-lastRoutePoint.z);
                if (response<0 && point.set(stopMove).sub(startMove).dot(direction)>.06f) response=tick-t.warm+1;
            }
            if (actor.ragdoll!=null) actor.ragdoll.center(lastRoutePoint);
        }
    }

    private void inspect(Trial t) {
        var actor=lab.player();
        var motion=actor.motion();
        motions.add(motion);
        if (motion==ActiveAnimation.Motion.STUMBLE) stumbleTicks++;
        if (motion==ActiveAnimation.Motion.JUMP || motion==ActiveAnimation.Motion.FALLING) airTicks++;
        if (actor.ragdoll==null) return;
        rise=Math.max(rise,actor.ragdoll.center(point).y-baseY);
        if (t.name.equals("gaze") && tick>115) {
            var head=actor.ragdoll.body("head").transform(bodyFrame);
            point.set(Vector3.Z).rot(head).nor();
            velocity.set(Vector3.Z).rotate(Vector3.X,-t.lookPitch*.65f).rotate(Vector3.Y,t.yaw);
            gazeSum+=(float)Math.toDegrees(Math.acos(Math.clamp(point.dot(velocity),-1f,1f)));
            gazeTicks++;
        }
        anchor=Math.max(anchor,actor.ragdoll.anchorError());
        float speed=actor.velocity(velocity).len();
        peak=Math.max(peak,speed);
        if (tick>=t.duration-60) {
            settledSpeed+=speed;
            settledSamples++;
        }
        if (t.name.startsWith("stand-")) {
            if (tick>=120 && tick<480) earlyEnergy+=kineticEnergy(actor.ragdoll)/360;
            if (tick>=t.duration-360) lateEnergy+=kineticEnergy(actor.ragdoll)/360;
        }
        if (actor.balance!=null) {
            var a=actor.balance;
            landings=Math.max(landings,a.gait.landings);
            recoverySteps=Math.max(recoverySteps,a.gait.recoveries);
            if (a.contacts()==1) singleSupport++;
            for (int i=0;i<a.feet.length;i++) if (i!=a.gait.swing && a.feet[i].grounded) {
                var f=a.feet[i];
                slide=Math.max(slide,point.set(f.position).sub(f.plant).scl(1,0,1).len());
                for (var hit:f.patch) {
                    if (t.name.equals("stair-ascent")) stepTop|=hit.y>1.105f;
                    else if (t.name.equals("shallow-step") || t.name.equals("bumps")) stepTop|=hit.y>.07f;
                }
            }
        }
        dynamicOnly &= actor.walkerId()==0 && Arrays.stream(actor.ragdoll.bodies)
            .allMatch(body->body.spec().type()==PhysicsBody.Type.DYNAMIC);
        if (t.name.endsWith("wall")) {
            for (int i=0;i<actor.ragdoll.bodies.length;i++) {
                var body=actor.ragdoll.bodies[i];
                String name=actor.ragdoll.rig.parts.get(i).bone();
                for (var contact:lab.world().queries().contacts(body.spec().id(),CollisionLayer.STRUCTURE.bit())) {
                    if (contact.surface().id()!=lab.course().wall) continue;
                    armWall|=name.startsWith("forearm") || name.startsWith("hand") || name.startsWith("upper_arm");
                    chestWall|=name.equals("chest") || name.equals("pelvis");
                }
            }
        }
    }

    private float kineticEnergy(Ragdoll doll) {
        float energy=0;
        for (var body:doll.bodies) {
            energy+=body.velocity(velocity).len2()*body.mass();
            body.transform(bodyFrame).getRotation(bodyRotation,true).conjugate().transform(body.angularVelocity(velocity));
            var inertia=body.localInertia();
            energy+=inertia.x*velocity.x*velocity.x+inertia.y*velocity.y*velocity.y+inertia.z*velocity.z*velocity.z;
        }
        return energy*.5f;
    }

    void frame(long start) {
        if (done) return;
        var t=trials.get(index);
        if (t.name.equals("performance") && tick>100) {
            Gdx.gl.glFinish();
            frames.addFrame((System.nanoTime()-start)/1e6);
        }
        var balance=lab.player().balance;
        if (t.name.equals("walk-0") && !singleSupportShot && balance!=null && balance.contacts()==1
            && balance.gait.swing>=0 && balance.gait.landings>0) {
            FrameCapture.save(output.resolve("single-support.png"));
            singleSupportShot=true;
        }
        if (t.name.equals("door") && !reachShot && doorAction!=null && doorAction.weight>.85f
            && doorAction.phase==ContextAction.Phase.REACH) {
            FrameCapture.save(output.resolve("door-reach.png"));
            reachShot=true;
        }
        if (t.name.equals("jump-idle-0")) {
            var motion=lab.player().motion();
            if (!prepShot && motion==ActiveAnimation.Motion.PREPARE_JUMP && tick>=t.warm+5) {
                FrameCapture.save(output.resolve("jump-preparation.png"));
                prepShot=true;
            }
            if (!landingShot && motion==ActiveAnimation.Motion.LANDING) {
                FrameCapture.save(output.resolve("jump-landing.png"));
                landingShot=true;
            }
        }
        if (tick==t.shot) {
            FrameCapture.save(output.resolve(t.name+".png"));
            if (t.name.equals("arm-wall")) lab.player().raiseArm();
        }
        if (tick!=t.duration) return;
        var actor=lab.player();
        if (actor.ragdoll!=null) actor.ragdoll.center(point);
        else actor.feet(point);
        float x=point.x,y=point.y,z=point.z;
        float drift=point.sub(startMove).scl(1,0,1).len();
        float along=point.dot(direction);
        float moving=point.set(stopMove).sub(startMove).dot(direction);
        float turn=actor.ragdoll==null?actor.yaw():TravelFrame.heading(Vector3.Z.cpy()
            .rot(actor.ragdoll.body("pelvis").transform(new Matrix4())));
        double mean=Arrays.stream(timings).average().orElseThrow();
        Arrays.sort(timings);
        boolean pass=check(t,actor.state(),moving,recoverySlope,drift);
        if (!pass) failed.add(t.name);
        trace.append(String.format(Locale.ROOT,
            "%s,%d,%d,%s,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.4f,%d,%d,%.4f,%b,%b,%b,%b,%b,%.1f,%.1f,%.3f,%.3f,%.4f,%.4f,%.3f,%.3f,%.3f,%d,%s,%.3f,%.1f,%.1f,%.3f,%.3f,%d,%d,%d,%d,%.1f,%.1f,%.3f,%d,%b%n",
            t.name,t.figure,tick,actor.state(),x,y,z,along,moving,peak,settledSpeed/Math.max(1,settledSamples),anchor,
            landings,singleSupport,slide,armWall,chestWall,stepTop,dynamicOnly,recovered,recoverySlope,turn,fallBefore,fallAfter,
            mean,timings[(int)Math.ceil(timings.length*.95)-1],t.name.startsWith("stand-")?drift:0,earlyEnergy,lateEnergy,response,
            String.join("|",motions.stream().map(Enum::name).toList()),rise,gazeSum/Math.max(1,gazeTicks),
            t.name.startsWith("door")?lab.car().angle():0,doorAction==null?-1:doorAction.closest,travelled,stumbleTicks,fallTick,airTicks,blockTicks,doorRate,blockAngle,doorPelvisPeak,recoverySteps,pass));
        if (t.name.equals("performance")) {
            var sample=frames.summary();
            var data=String.format(Locale.ROOT,
                "width,height,renderer,samples,fps,frame_mean_ms,frame_p95_ms,draw_calls_min,draw_calls_max%n%d,%d,%s,80,%.2f,%.3f,%.3f,%d,%d%n",
                Gdx.graphics.getBackBufferWidth(),Gdx.graphics.getBackBufferHeight(),
                Gdx.graphics.getGLVersion().getRendererString(),1000/sample.meanMs(),sample.meanMs(),sample.p95Ms(),
                sample.minimumDraws(),sample.maximumDraws());
            write("render.csv",data);
        }
        if (t.name.equals("door-person-block")) lab.car().reset();
        if (t.name.equals("door-box-block")) lab.car().reset();
        index++;
        tick=0;
        if (index==trials.size()) {
            write("trials.csv",trace.toString());
            done=true;
            Gdx.app.exit();
            if (!failed.isEmpty()) throw new IllegalStateException("Active balance trials: "+failed);
        }
    }

    private boolean check(Trial t,CharacterPhysicsActor.State state,float movement,float slope,float drift) {
        if (!dynamicOnly || anchor>.18f) return false;
        if (t.name.startsWith("stand-"))
            return state==CharacterPhysicsActor.State.ACTIVE && drift<.30f && settledSpeed/settledSamples<.34
                && lateEnergy<earlyEnergy+Math.max(1.5,earlyEnergy*.15);
        if (t.name.startsWith("walk-") || t.name.startsWith("weak-")
            || List.of("reverse","right-turn","left").contains(t.name))
            return state==CharacterPhysicsActor.State.ACTIVE && movement>.57f && landings>0 && singleSupport>0;
        if (t.name.startsWith("jump"))
            return state==CharacterPhysicsActor.State.ACTIVE && rise>=.60f && rise<=.82f && airTicks>28
                && motions.containsAll(EnumSet.of(ActiveAnimation.Motion.PREPARE_JUMP,ActiveAnimation.Motion.JUMP,
                    ActiveAnimation.Motion.FALLING,ActiveAnimation.Motion.LANDING));
        if (t.name.startsWith("route-"))
            return state==CharacterPhysicsActor.State.ACTIVE && travelled>12 && landings>12;
        return switch (t.name) {
            case "sharp-turns","reversal-stress" -> state==CharacterPhysicsActor.State.ACTIVE && travelled>5 && landings>8;
            case "bumps" -> state==CharacterPhysicsActor.State.ACTIVE && movement>1.3f && stepTop;
            case "stair-ascent" -> state==CharacterPhysicsActor.State.ACTIVE && stepTop && landings>6;
            case "wall" -> chestWall && state==CharacterPhysicsActor.State.ACTIVE;
            case "arm-wall" -> armWall;
            case "shallow-step" -> stepTop && movement>1.6f && state==CharacterPhysicsActor.State.ACTIVE;
            case "strong-side" -> state==CharacterPhysicsActor.State.PASSIVE && fallAfter>2.45f
                && motions.contains(ActiveAnimation.Motion.STUMBLE);
            case "run" -> state==CharacterPhysicsActor.State.ACTIVE && movement>6.1f
                && motions.contains(ActiveAnimation.Motion.RUN) && landings>4;
            case "run-short" -> state==CharacterPhysicsActor.State.ACTIVE && movement>2.3f && landings>2;
            case "gaze" -> gazeTicks>0 && gazeSum/gazeTicks<19;
            case "door","door-close" -> state==CharacterPhysicsActor.State.ACTIVE && doorAction!=null
                && doorAction.phase==ContextAction.Phase.COMPLETE && lab.car().settled() && lab.car().opened()==t.name.equals("door");
            case "door-person-block" -> blockingApproachRefused && blockTicks>45 && doorRate<48.1f
                && Math.abs(lab.car().angle()-blockAngle)<2f && drift<.27f && doorPelvisPeak<.63f
                && state==CharacterPhysicsActor.State.ACTIVE;
            case "door-box-block" -> blockTicks>45 && doorRate<48.1f && lab.car().settled() && lab.car().opened()
                && state==CharacterPhysicsActor.State.ACTIVE;
            case "ledge","first-person-passive" -> state==CharacterPhysicsActor.State.PASSIVE;
            case "slope-recovery" -> recovered && slope>15 && state==CharacterPhysicsActor.State.ANIMATED;
            default -> state==CharacterPhysicsActor.State.ACTIVE;
        };
    }

    private void write(String name,String body) {
        try {
            Files.writeString(output.resolve(name),body);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    void close() { frames.close(); }
}
