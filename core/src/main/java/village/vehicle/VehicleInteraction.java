package village.vehicle;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import village.character.CharacterPhysicsActor;
import village.character.ContextAction;
import village.character.ContextPoseTrack;
import village.character.VehicleAvatars;
import village.controls.TravelFrame;
import village.physics.*;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Resolves player intent, approach, door movement and the hand-off to a seat. */
public final class VehicleInteraction implements AutoCloseable {
    public enum Command { DOOR, BOARD, IGNITION, CANCEL }
    private enum Phase { WALK, APPROACH, HANDLE, ENTER, SEATED, EXIT_DOOR, EXIT }
    private enum Intent { OPEN, CLOSE, ENTER }
    private record Selection(VehicleRide car,VehicleDoors.Door door) {}
    private record Probe(String bone,float radius,float lift) {}

    private static final float DT=(float)PhysicsConfig.STEP;
    private static final float STOPPED=.45f;
    private static final float TRANSFER=1.36f;
    private static final Probe[] PROBES={new Probe("pelvis",.22f,0),new Probe("chest",.24f,.05f),
        new Probe("head",.19f,.13f),new Probe("foot.L",.07f,.06f),new Probe("foot.R",.07f,.06f)};
    private final PhysicsWorld world;
    private final CharacterPhysicsActor actor;
    private final List<VehicleRide> cars;
    private final Consumer<String> message;
    private final Matrix4 carFrame=new Matrix4(), inverse=new Matrix4();
    private final Vector3 point=new Vector3(), goal=new Vector3(), temp=new Vector3();
    private final ArrayDeque<Vector3> waypoints=new ArrayDeque<>();
    private Phase phase=Phase.WALK;
    private Intent intent;
    private Selection selected, favorite;
    private ContextAction reach;
    private ContextPoseTrack track;
    private VehicleAvatars.Person person;
    private VehicleAvatars.SeatResult fitted;
    private Vector3 standingFeet;
    private final Vector3 transferCabinEye=new Vector3();
    private float standingYaw, elapsed, noProgress, lastDistance, transferEyeStart;
    private float approachYaw, lastCabinYaw;
    private boolean autoShut, reversing, obstructed, releasedMovement;
    private boolean cabinHandle, cabinOpening;
    private float cabinTime;

    public VehicleInteraction(PhysicsWorld world,CharacterPhysicsActor actor,List<VehicleRide> cars,Consumer<String> message) {
        this.world=world;
        this.actor=actor;
        this.cars=cars;
        this.message=message;
    }

    public boolean seated() { return phase==Phase.SEATED || phase==Phase.EXIT_DOOR; }
    public boolean busy() { return phase!=Phase.WALK; }
    public VehicleRide riding() { return seated() || phase==Phase.EXIT?selected.car:null; }
    public int seat() { return selected==null?-1:selected.door.index; }
    public String status() { return phase.name(); }
    public float doorFraction() { return selected==null?0:selected.door.fraction(); }

    public String hint() {
        return switch (phase) {
            case WALK -> {
                var trunk=pickTrunk();
                if (trunk!=null) yield "E  "+(trunk.panelOpen("Trunk")?"Закрыть":"Открыть")+" · Багажник   F  Сесть   C  Камера";
                var nearby=pick(false);
                yield nearby==null?"E  Дверь   F  Сесть   C  Камера"
                    :"E  "+(nearby.door.opensOnNextRequest()?"Открыть":"Закрыть")+" · "+nearby.door.joint.label()
                        +"   F  Сесть   C  Камера";
            }
            case APPROACH -> "Подход к двери   Любая клавиша или кнопка мыши  Прервать";
            case HANDLE -> "Рука на ручке   E / движение  Прервать";
            case ENTER -> "Посадка";
            case EXIT_DOOR, EXIT -> "Выход";
            case SEATED -> selected.car.isDriver(seat())
                ?(selected.car.engine?"WASD  Машина   Пробел  Тормоз   I  Заглушить   F  Выйти   C  Камера"
                    :"I  Завести   E  Дверь   F  Выйти   C  Камера")
                :"Вы пассажир   E  Дверь   F  Выйти   C  Камера";
        };
    }

    public void command(Command command) {
        if (command==Command.CANCEL) {
            cancel();
            return;
        }
        if (phase==Phase.APPROACH || phase==Phase.HANDLE) {
            cancel();
            return;
        }
        if (phase==Phase.SEATED) {
            if (command==Command.IGNITION && selected.car.isDriver(seat())) {
                selected.car.engine=!selected.car.engine;
                message.accept(selected.car.engine?"Двигатель запущен":"Двигатель заглушён");
            } else if (command==Command.DOOR || command==Command.BOARD) cabinDoor(command==Command.BOARD);
            return;
        }
        if (phase!=Phase.WALK || command==Command.IGNITION) return;
        if (actor.state()!=CharacterPhysicsActor.State.HYBRID || !groundNear()) {
            message.accept("Для взаимодействия встаньте на опору в гибридном режиме");
            return;
        }

        boolean enter=command==Command.BOARD;
        if (!actor.handAvailable("hand.R") || enter && !actor.handAvailable("hand.L")) {
            message.accept(enter?"Освободите руки перед посадкой":"Освободите правую руку для двери");
            return;
        }

        if (!enter) {
            var trunk=pickTrunk();
            if (trunk!=null) {
                trunk.togglePanel("Trunk");
                message.accept(trunk.panelOpen("Trunk")?"Багажник открыт":"Багажник закрыт");
                return;
            }
        }

        selected=pick(enter);
        if (selected==null) {
            message.accept("Подойдите к двери");
            return;
        }
        var door=selected.door;
        if (enter && !selected.car.available(door.index)) {
            message.accept("Место занято");
            return;
        }
        if (enter && !door.open()) {
            message.accept(door.wantsOpen()?"Подождите, пока дверь откроется":"E — сначала откройте дверь");
            return;
        }
        intent=enter?Intent.ENTER:door.opensOnNextRequest()?Intent.OPEN:Intent.CLOSE;
        if (!planApproach()) {
            message.accept("У двери нет свободного подхода");
            return;
        }
        favorite=selected;
        elapsed=noProgress=0;
        releasedMovement=false;
        lastDistance=Float.POSITIVE_INFINITY;
        phase=Phase.APPROACH;
        message.accept("");
    }

    private boolean groundNear() {
        if (actor.grounded()) return true;
        var feet=actor.feet(new Vector3());
        int surfaces=CollisionLayer.of(CollisionLayer.TERRAIN,CollisionLayer.STRUCTURE,CollisionLayer.KINEMATIC);
        var hit=world.queries().raycast(feet.cpy().add(0,.04f,0),feet.cpy().sub(0,.095f,0),
            new PhysicsQueries.Filter(surfaces,actor.walkerId()));
        return hit!=null && hit.normal().y>.66f;
    }

    private VehicleRide pickTrunk() {
        var feet=actor.feet(new Vector3());
        VehicleRide closest=null;
        float best=Float.POSITIVE_INFINITY;
        for (var car:cars) {
            if (car.doors==null || !stopped(car,STOPPED)) continue;
            temp.set(feet).mul(inverse.set(car.dynamics.physicsTransform(carFrame)).inv());
            if (Math.abs(temp.x)>1.05f || temp.z> -2.05f || temp.z< -3.15f || Math.abs(temp.y)>.8f) continue;
            float distance=temp.x*temp.x+(temp.z+2.05f)*(temp.z+2.05f);
            if (distance<best) {
                closest=car;
                best=distance;
            }
        }
        return closest;
    }

    /** Whether an item is in the open cargo area of the stopped car behind which the actor stands. */
    public boolean cargoReach(Vector3 itemPosition) {
        if (phase!=Phase.WALK) return false;
        var car=pickTrunk();
        if (car==null || !car.panelOpen("Trunk")) return false;
        var local=itemPosition.cpy().mul(inverse.set(car.dynamics.physicsTransform(carFrame)).inv());
        var bounds=car.definition.cargo();
        var min=bounds.min();
        var max=bounds.max();
        return local.x>=min.x() && local.x<=max.x() && local.y>=min.y() && local.y<=max.y()
            && local.z>=min.z() && local.z<=max.z();
    }

    private Selection pick(boolean enter) {
        var feet=actor.feet(new Vector3());
        if (favorite!=null && (enter && favorite.door.open() || !enter && favorite.door.blocked)
            && stopped(favorite.car,STOPPED)
            && favorite.door.seat.entry().vector().mul(favorite.car.dynamics.physicsTransform(carFrame)).dst2(feet)<3.15f) {
            return favorite;
        }
        Selection closest=null;
        float best=Float.POSITIVE_INFINITY;
        for (var car:cars) {
            if (car.doors==null || !stopped(car,STOPPED)) continue;
            car.dynamics.physicsTransform(carFrame);
            temp.set(feet).mul(inverse.set(carFrame).inv());
            float sideGap=Math.max(0,Math.abs(temp.x)-.94f);
            float endGap=Math.max(0,Math.abs(temp.z)-2.08f);
            if (sideGap*sideGap+endGap*endGap>2.05f*2.05f || Math.abs(temp.y)>.8f) continue;
            for (int i=0;i<car.occupants.length;i++) {
                var door=car.doors.at(i);
                float opposite=door.side*temp.x<-.15f?1.5f:0;
                float distance=door.seat.entry().vector().dst2(temp)+opposite;
                if (enter && door.open()) distance-=.32f;
                if (distance<best) {
                    best=distance;
                    closest=new Selection(car,door);
                }
            }
        }
        return closest;
    }

    private boolean planApproach() {
        var door=selected.door;
        var car=selected.car;
        car.dynamics.physicsTransform(carFrame);
        var feet=actor.feet(new Vector3());
        var base=intent==Intent.ENTER?door.boardStand:intent==Intent.OPEN?door.openStand:door.closeStand;
        var source=feet.cpy().mul(inverse.set(carFrame).inv());
        var target=new Vector3();
        if (intent!=Intent.ENTER && !door.blockedByActor(actor.walkerId(),intent==Intent.OPEN)
            && door.outerHandle.cpy().mul(door.frame(new Matrix4())).scl(1,0,1).dst(feet.cpy().scl(1,0,1))<.64f) {
            target.set(feet);
        } else {
            float best=Float.POSITIVE_INFINITY;
            var grip=door.outerHandle.cpy().mul(door.frame(new Matrix4()));
            for (float lateral:new float[]{0,.12f,-.08f,-.20f,-.31f,.24f,.37f}) {
                for (float longitudinal:new float[]{0,-.15f,.15f,.28f,-.30f,-.43f}) {
                    if (intent==Intent.ENTER && lateral<-.08f) continue;
                    var candidate=base.cpy().add(door.side*lateral,0,longitudinal).mul(carFrame);
                    if (!standing(candidate,actor.walkerId()) || intent!=Intent.ENTER
                        && !door.clearFor(actor.capsule(),candidate,intent==Intent.OPEN)) continue;
                    if (intent==Intent.ENTER && !pathClear(feet,candidate,actor.walkerId())) continue;
                    float score;
                    if (intent==Intent.ENTER) score=lateral*lateral+longitudinal*longitudinal;
                    else if (actor.height()>1.48f) score=lateral*lateral+longitudinal*longitudinal;
                    else {
                        float facing=handleYaw(grip,candidate);
                        var shoulder=actor.restJoint("upper_arm.R").rotate(Vector3.Y,facing).add(candidate);
                        score=grip.dst2(shoulder)+feet.dst(candidate)*.10f;
                    }
                    if (score<best) {
                        best=score;
                        target.set(candidate);
                    }
                }
            }
            if (!Float.isFinite(best)) return false;
        }
        waypoints.clear();
        if (!pathClear(feet,target,actor.walkerId())) {
            float side=door.side, skirt=side*(door.open()?2.28f:1.75f);
            var targetLocal=target.cpy().mul(inverse);
            if (side*source.x<-.20f) {
                float end=source.z>0?2.79f:-2.76f;
                var first=new Vector3(-side*1.72f,.04f,end).mul(carFrame);
                var second=new Vector3(skirt,.04f,end).mul(carFrame);
                if (!append(feet,first) || !append(first,second)) return false;
            } else if (Math.abs(source.x)<Math.abs(skirt)-.12f) {
                var flank=new Vector3(skirt,.04f,source.z).mul(carFrame);
                if (!append(feet,flank)) {
                    // A point directly across a wing can be reached from its nearest end.
                    var end=new Vector3(source.x,.04f,source.z>0?2.83f:-2.80f).mul(carFrame);
                    if (!append(feet,end) || !append(end,new Vector3(skirt,.04f,source.z>0?2.83f:-2.80f).mul(carFrame))) return false;
                }
            }
            var corner=new Vector3(skirt,.04f,targetLocal.z).mul(carFrame);
            var from=waypoints.isEmpty()?feet:waypoints.peekLast();
            if (!pathClear(from,target,actor.walkerId()) && !append(from,corner)) return false;
        }
        var from=waypoints.isEmpty()?feet:waypoints.peekLast();
        if (!append(from,target)) return false;
        if (intent!=Intent.ENTER) shortenHandleApproach(from,target);
        return true;
    }

    private void shortenHandleApproach(Vector3 from,Vector3 target) {
        var door=selected.door;
        var grip=door.outerHandle.cpy().mul(door.frame(new Matrix4()));
        var shoulder=actor.restJoint("upper_arm.R");
        var elbow=actor.restJoint("forearm.R");
        float reach=shoulder.dst(elbow)+elbow.dst(actor.restJoint("hand.R"))+.16f;
        float length=from.dst(target);
        var candidate=new Vector3();
        for (float distance=0;distance<length-.07f;distance+=.055f) {
            candidate.set(from).lerp(target,distance/length);
            if (Math.hypot(grip.x-candidate.x,grip.z-candidate.z)>.90f) continue;
            if (!standing(candidate,actor.walkerId())
                || shoulder.cpy().rotate(Vector3.Y,handleYaw(grip,candidate)).add(candidate).dst2(grip)>reach*reach
                || !door.clearFor(actor.capsule(),candidate,intent==Intent.OPEN)
                || !pathClear(from,candidate,actor.walkerId())) continue;
            waypoints.removeLast();
            waypoints.add(candidate);
            return;
        }
    }

    private boolean append(Vector3 from,Vector3 to) {
        if (!standing(to,actor.walkerId()) || !pathClear(from,to,actor.walkerId())) return false;
        waypoints.add(to);
        return true;
    }

    private boolean standing(Vector3 feet,int ignore) {
        var floor=world.queries().raycast(feet.cpy().add(0,.60f,0),feet.cpy().sub(0,.96f,0),
            new PhysicsQueries.Filter(CollisionLayer.SOLID,ignore));
        if (floor==null || floor.normal().y<.66f
            || floor.layer()==CollisionLayer.CHARACTER || floor.layer()==CollisionLayer.VEHICLE
            || floor.layer()==CollisionLayer.ITEM || floor.layer()==CollisionLayer.KINEMATIC) return false;
        feet.y=floor.point().y+.024f;
        return world.queries().overlap(actor.capsule(),center(feet),new PhysicsQueries.Filter(CollisionLayer.SOLID,ignore))
            .stream().noneMatch(hit->hit.distance()<-.008f);
    }

    private boolean pathClear(Vector3 from,Vector3 to,int ignore) {
        if (from.epsilonEquals(to,.06f)) return true;
        var hit=world.queries().sweep(actor.capsule(),center(from),center(to),
            new PhysicsQueries.Filter(CollisionLayer.SOLID&~CollisionLayer.TERRAIN.bit(),ignore));
        return hit==null;
    }

    private PhysicsPose center(Vector3 feet) {
        var shape=actor.capsule();
        return PhysicsPose.at(feet.x,feet.y+shape.radius()+shape.shaftHeight()*.5f,feet.z);
    }

    public void step(float forward,float right,float yaw,float pitch,boolean run,boolean jump,boolean brake,float unstable) {
        // Leave the steering and acceleration model unchanged. A driver gets input only after the mount is complete.
        if (phase==Phase.APPROACH || phase==Phase.HANDLE) {
            boolean movement=Math.abs(forward)+Math.abs(right)>.1f || jump;
            if (!movement) releasedMovement=true;
            if ((releasedMovement && movement) || !stopped(selected.car,STOPPED)
                || actor.state()!=CharacterPhysicsActor.State.HYBRID) cancel();
        }
        switch (phase) {
            case WALK -> actor.step(forward,right,yaw,pitch,run,jump,unstable);
            case APPROACH -> walkToDoor(pitch);
            case HANDLE -> {
                actor.step(0,0,approachYaw,pitch,false,false,0);
                if (reach.finished() || actor.state()!=CharacterPhysicsActor.State.HYBRID) {
                    if (!reach.completed()) message.accept(selected.door.blocked?"Дверь встретила препятствие":"Ручка вне досягаемости");
                    phase=Phase.WALK;
                    reach=null;
                }
            }
            case ENTER, EXIT -> transfer();
            case SEATED -> {
                elapsed+=DT;
                selected.car.look(angle(carYaw(selected.car),yaw),pitch);
                if (autoShut && elapsed>.26f) {
                    insideHandle(false);
                    autoShut=false;
                }
            }
            case EXIT_DOOR -> {
                elapsed+=DT;
                if (selected.door.open() && selected.door.settled()) tryExit();
                else if (elapsed>3.5f) {
                    phase=Phase.SEATED;
                    selected.door.stop();
                    message.accept("Дверь заблокирована");
                }
            }
        }
        tickCabinHandle();
        for (var car:cars) {
            boolean drive=phase==Phase.SEATED && selected.car==car && car.engine && car.isDriver(seat()) && car.doors.shut() && !cabinHandle;
            car.tick(drive?new VehicleDynamics.Input(forward,right,brake,true,run):VehicleDynamics.Input.PARKED);
        }
    }

    private void walkToDoor(float pitch) {
        var door=selected.door;
        var feet=actor.feet(point);
        goal.set(waypoints.getFirst()).sub(feet);
        goal.y=0;
        float distance=goal.len();
        if (distance<(intent==Intent.ENTER?.10f:.045f)) {
            if (waypoints.size()==1 && intent==Intent.ENTER) {
                approachYaw=carYaw(selected.car)-door.side*62;
                actor.step(0,0,approachYaw,pitch,false,false,0);
                if (Math.abs(angle(actor.yaw(),approachYaw))>12 || actor.velocity(temp).len2()>.16f) return;
                waypoints.clear();
                prepareEntry();
                return;
            }
            waypoints.removeFirst();
            lastDistance=Float.POSITIVE_INFINITY;
            if (waypoints.isEmpty()) {
                actor.step(0,0,approachYaw,pitch,false,false,0);
                startReach();
                return;
            }
            goal.set(waypoints.getFirst()).sub(feet);
            goal.y=0;
            distance=goal.len();
        }
        noProgress=distance<lastDistance-.004f?0:noProgress+DT;
        lastDistance=distance;
        elapsed+=DT;
        if (noProgress>.66f || elapsed>7) {
            phase=Phase.WALK;
            message.accept("Путь к двери перекрыт");
            return;
        }
        approachYaw=TravelFrame.heading(goal);
        actor.step(Math.clamp(distance*4,.19f,.78f),0,approachYaw,pitch,false,false,0);
    }

    private void startReach() {
        var door=selected.door;
        boolean opening=intent==Intent.OPEN;
        if (door.blockedByActor(actor.walkerId(),opening)) {
            if (planApproach()) {
                noProgress=0;
                lastDistance=Float.POSITIVE_INFINITY;
            } else {
                cancel();
                message.accept("Отойдите от траектории двери");
            }
            return;
        }
        var socket=new ContextAction.Goal("hand.R",door::frame,door.outerHandle,.235f);
        approachYaw=facingHandle(socket);
        reach=new ContextAction(new ContextAction.Interaction() {
            @Override public List<ContextAction.Goal> goals() { return List.of(socket); }
            @Override public float facing(float fallback) { return facingHandle(socket); }
            @Override public boolean available() { return stopped(selected.car,STOPPED); }
            @Override public float shoulderTravel() { return .13f; }
            @Override public ContextAction.Posture posture() {
                float lift=Math.clamp((1.62f-actor.height())*.11f,0,.052f);
                return new ContextAction.Posture(-lift,8,0);
            }
            @Override public void engage() { door.request(opening); }
            @Override public boolean complete() { return door.settled() && !door.blocked; }
            @Override public float reachWeight() {
                float distance=socket.position(new Matrix4(),new Vector3()).sub(actor.feet(new Vector3())).scl(1,0,1).len();
                return Math.clamp((1.17f-distance)/.30f,.07f,1);
            }
            @Override public float timeout() { return 5.4f; }
            @Override public void cancel() { door.stop(); }
        });
        if (actor.startAction(reach)) phase=Phase.HANDLE;
        else {
            phase=Phase.WALK;
            message.accept("Остановитесь у двери");
        }
    }

    private float facingHandle(ContextAction.Goal socket) {
        return handleYaw(socket.position(new Matrix4(),new Vector3()),actor.feet(new Vector3()));
    }

    private float handleYaw(Vector3 handle,Vector3 feet) {
        float assist=Math.clamp((1.73f-actor.height())*44,0,23);
        return TravelFrame.heading(handle.cpy().sub(feet))+39+assist;
    }

    private void prepareEntry() {
        var car=selected.car;
        if (!selected.door.open() || !car.available(seat())) {
            cancel();
            message.accept("Проём закрыт или место занято");
            return;
        }
        standingFeet=actor.feet(new Vector3());
        standingYaw=actor.yaw();
        var carPose=car.dynamics.physicsTransform(new Matrix4());
        var standingPose=actor.worldPalette(standingFeet,standingYaw,true);
        toLocal(standingPose,carPose);
        person=actor.seatModel();
        fitted=car.previewSeat(seat(),person);
        cabinEye(transferCabinEye);
        track=makeTrack(standingPose,person.seatedPalette());
        transferEyeStart=actor.height()*.82f;
        if (!clearTrack(carPose,0,1,actor.walkerId())) {
            person.close();
            person=null;
            phase=Phase.WALK;
            message.accept("Проём занят");
            return;
        }
        actor.beginContext(car.dynamics.id());
        phase=Phase.ENTER;
        elapsed=0;
        reversing=obstructed=false;
    }

    private ContextPoseTrack makeTrack(Map<String, Matrix4> outside,Map<String, Matrix4> inside) {
        float side=selected.door.side;
        return new ContextPoseTrack(outside,inside,actor::restJoint,(bone,t)->{
            if (leg(bone)) {
                boolean near=bone.endsWith(side>0?".R":".L");
                return ContextPoseTrack.ease((t-(near?.14f:.29f))/(near?.68f:.69f));
            }
            return ContextPoseTrack.ease((t-.05f)/.91f);
        },(bone,t,p)->{
            float curve=(float)Math.sin(t*Math.PI);
            if (leg(bone)) p.y+=curve*(bone.startsWith("foot") || bone.startsWith("toe")?.27f:.15f);
            else {
                // Fold before the head reaches the roof edge, then straighten into the fitted seat.
                float height=actor.height();
                if (bone.equals("head") || bone.equals("neck")) p.y-=curve*.12f*height;
                else if (bone.equals("pelvis") || bone.equals("root")) p.y+=curve*.075f;
                else p.y-=curve*.031f*height;
                p.x+=side*.10f*curve;
            }
            float center=selected.door.joint.pivot().z()-.58f;
            p.z+=(center-p.z)*curve*.82f;
        });
    }

    private static boolean leg(String bone) {
        return bone.startsWith("thigh") || bone.startsWith("shin") || bone.startsWith("foot") || bone.startsWith("toe");
    }

    private static void toLocal(Map<String,Matrix4> palette,Matrix4 car) {
        var fromWorld=car.cpy().inv();
        palette.values().forEach(bone->bone.mulLeft(fromWorld));
    }

    private boolean clearTrack(Matrix4 car,float from,float to,int actorId) {
        // The hull is a solid proxy even through the cabin. Only this hull is omitted
        // while checking the authored aperture. Every physical door remains in the query.
        var filter=new PhysicsQueries.Filter(CollisionLayer.SOLID,selected.car.dynamics.id(),actorId);
        Vector3[] start=new Vector3[PROBES.length];
        int steps=Math.max(1,(int)Math.ceil(Math.abs(to-from)*16));
        for (int j=0;j<=steps;j++) {
            var palette=track.sample(from+(to-from)*j/steps,car);
            for (int i=0;i<PROBES.length;i++) {
                var probe=PROBES[i];
                var position=actor.restJoint(probe.bone).mul(palette.get(probe.bone)).add(0,probe.lift,0);
                var sphere=new PhysicsShape.Sphere(probe.radius);
                var overlaps=world.queries().overlap(sphere,at(position),filter);
                if (overlaps.stream().anyMatch(hit->hit.distance()<-.008f)) {
                    if (Boolean.getBoolean("village.vehicle.contextTraceOnly"))
                        System.out.println("Blocked "+probe.bone+" u="+(from+(to-from)*j/steps)+" "+position+" "+overlaps);
                    return false;
                }
                if (j>0 && start[i].dst2(position)>.00001f) {
                    var obstacle=world.queries().sweep(sphere,at(start[i]),at(position),filter);
                    if (obstacle!=null) {
                        if (Boolean.getBoolean("village.vehicle.contextTraceOnly"))
                            System.out.println("Sweep "+probe.bone+" u="+(from+(to-from)*j/steps)+" "+position+" "+obstacle);
                        return false;
                    }
                }
                start[i]=position;
            }
        }
        return true;
    }

    private void transfer() {
        boolean entering=phase==Phase.ENTER;
        float progress=Math.clamp(elapsed/TRANSFER,0,1);
        float next=Math.clamp(progress+(reversing?-1:1)*DT/TRANSFER,0,1);
        var car=selected.car;
        car.dynamics.physicsTransform(carFrame);
        if (!selected.door.open() || !clearTrack(carFrame,entering?progress:1-progress,entering?next:1-next,0)) {
            if (!obstructed) message.accept("Путь через проём перекрыт");
            obstructed=true;
            reversing=true;
            return;
        }
        elapsed=next*TRANSFER;
        if (next>=1 || reversing && next==0) {
            if (!reversing) {
                if (entering) {
                    car.occupant(seat(),person);
                    car.applyOccupantMass();
                    seatArrived();
                    autoShut=true;
                } else {
                    car.occupant(seat(),null);
                    car.applyOccupantMass();
                    actor.endContext(standingFeet,standingYaw);
                    person.close();
                    person=null;
                    phase=Phase.WALK;
                    message.accept("Вы вышли из машины");
                }
            } else if (entering) {
                actor.endContext(standingFeet,standingYaw);
                person.close();
                person=null;
                phase=Phase.WALK;
            } else seatArrived();
            reversing=false;
        }
    }

    private void seatArrived() {
        phase=Phase.SEATED;
        elapsed=0;
        lastCabinYaw=carYaw(selected.car);
        message.accept(selected.car.isDriver(seat())?"Вы за рулём. I — завести":"Вы пассажир");
    }

    private void cabinDoor(boolean exit) {
        var car=selected.car;
        var door=selected.door;
        if (!stopped(car,VehicleAccess.EXIT_SPEED)) {
            message.accept("Сначала остановитесь");
            return;
        }
        autoShut=false;
        if (exit) {
            if (door.open() && door.settled()) tryExit();
            else {
                insideHandle(true);
                phase=Phase.EXIT_DOOR;
                elapsed=0;
            }
        } else insideHandle(door.opensOnNextRequest());
    }

    private void insideHandle(boolean opening) {
        cabinHandle=true;
        cabinOpening=opening;
        cabinTime=0;
    }

    private void tickCabinHandle() {
        if (!cabinHandle || selected==null) return;
        var door=selected.door;
        var car=selected.car;
        cabinTime+=DT;
        car.dynamics.physicsTransform(carFrame);
        var handle=door.innerHandle.cpy().mul(door.frame(door.angle,new Matrix4().idt(),new Matrix4()));
        float lateral=Math.abs(handle.x-door.seat.anchor().x());
        float weight=ContextPoseTrack.ease(cabinTime/.24f)*Math.clamp((1.58f-lateral)/.72f,.22f,1);
        car.insideHandle(handle,weight);
        if (cabinTime-DT<.24f && cabinTime>=.24f) door.request(cabinOpening);
        if ((cabinTime>.48f && door.settled()) || cabinTime>3.1f || !seated()) {
            cabinHandle=false;
            car.insideHandle(null,0);
            if (door.blocked && phase!=Phase.EXIT_DOOR) {
                door.stop();
                message.accept("Дверь встретила препятствие");
            }
        }
    }

    private void tryExit() {
        var car=selected.car;
        var door=selected.door;
        car.dynamics.physicsTransform(carFrame);
        standingYaw=carYaw(car)+door.side*90;
        for (float longitudinal:new float[]{-.20f,-.35f,0,.15f}) {
            for (float extra:new float[]{0,.18f,.34f,.52f}) {
                var position=door.boardStand.cpy().add(door.side*extra,0,longitudinal).mul(carFrame);
                if (!standing(position,0) || !exitSupport(position)) continue;
                var outside=actor.worldPalette(position,standingYaw,false);
                toLocal(outside,carFrame);
                var result=car.results[seat()];
                if (result==null) continue;
                track=makeTrack(outside,person.seatedPalette());
                if (!clearTrack(carFrame,1,0,0)) continue;
                standingFeet=position;
                fitted=result;
                cabinEye(transferCabinEye);
                phase=Phase.EXIT;
                elapsed=0;
                reversing=obstructed=false;
                return;
            }
        }
        phase=Phase.SEATED;
        message.accept("Место выхода занято");
    }

    private boolean exitSupport(Vector3 feet) {
        var shape=actor.capsule();
        var margin=new PhysicsShape.Capsule(shape.radius()+.04f,shape.shaftHeight());
        var from=feet.cpy().add(0,.07f,0);
        var middle=center(from).position();
        var bodies=CollisionLayer.SOLID&~CollisionLayer.TERRAIN.bit();
        if (!world.queries().overlap(margin,at(middle),new PhysicsQueries.Filter(bodies,0)).isEmpty()) return false;
        int surfaces=CollisionLayer.of(CollisionLayer.TERRAIN,CollisionLayer.STRUCTURE);
        return world.queries().sweepSupport(shape,center(from),center(feet.cpy().sub(0,.12f,0)),
            new PhysicsQueries.Filter(surfaces,0),.66f)!=null;
    }

    private static PhysicsPose at(Vector3 p) { return PhysicsPose.at(p.x,p.y,p.z); }
    private static boolean stopped(VehicleRide car,float speed) { return car.dynamics.body().velocity(new Vector3()).len2()<speed*speed; }
    private static float carYaw(VehicleRide car) {
        return TravelFrame.heading(Vector3.Z.cpy().rot(car.dynamics.physicsTransform(new Matrix4())));
    }
    private static float angle(float a,float b) { return (float)Math.IEEEremainder(b-a,360); }

    public float cameraSteer(float cameraYaw,float dt) {
        if (!seated()) return 0;
        float yaw=carYaw(selected.car);
        float delta=angle(lastCabinYaw,yaw);
        lastCabinYaw=yaw;
        if (phase==Phase.SEATED && elapsed<.62f)
            delta+=angle(cameraYaw+delta,yaw)*(1-(float)Math.exp(-6*dt));
        return delta;
    }

    Vector3 cabinEye(Vector3 out) {
        person.seatedEye(out);
        var seat=selected.door.seat;
        out.y=Math.min(out.y,seat.roof()-.14f);
        out.z=Math.clamp(out.z,seat.anchor().z()-.18f,seat.frontLimit()-.12f);
        return out;
    }

    public void present(float alpha) {
        if (phase!=Phase.ENTER && phase!=Phase.EXIT && !seated()) return;
        var car=selected.car;
        Map<String,Matrix4> palette;
        Vector3 eye,firstEye;
        Vector3 feet;
        boolean cabin=seated();
        if (cabin) {
            var result=car.results[seat()];
            if (result==null) return;
            palette=person.seatedPalette();
            palette.values().forEach(bone->bone.mulLeft(car.pose));
            eye=result.eye().cpy();
            var seat=selected.door.seat;
            eye.y=Math.min(eye.y,seat.roof()-.20f);
            eye.z=Math.clamp(eye.z+.025f,seat.anchor().z()-.18f,seat.frontLimit()-.09f);
            eye.mul(car.pose);
            firstEye=cabinEye(new Vector3()).mul(car.pose);
            feet=seat.anchor().vector().mul(car.pose);
        } else {
            float t=Math.clamp((elapsed+(reversing?-alpha:alpha)*DT)/TRANSFER,0,1);
            if (phase==Phase.EXIT) t=1-t;
            palette=track.sample(t,car.pose);
            var eyeStart=standingFeet.cpy().add(0,transferEyeStart,0);
            var eyeSeat=fitted.eye().cpy().mul(car.pose);
            float eyeBlend=ContextPoseTrack.ease((t-.06f)/.94f);
            float duck=-(float)Math.sin(t*Math.PI)*.14f;
            firstEye=eyeStart.cpy().lerp(transferCabinEye.cpy().mul(car.pose),eyeBlend).add(0,duck,0);
            eye=eyeStart.lerp(eyeSeat,eyeBlend).add(0,duck,0);
            feet=standingFeet.cpy().lerp(selected.door.seat.anchor().vector().mul(car.pose),ContextPoseTrack.ease(t));
        }
        actor.contextPose(palette,feet,eye,firstEye,cabin);
    }

    public void cancel() {
        if (phase==Phase.ENTER || phase==Phase.EXIT) {
            reversing=true;
            return;
        }
        if (phase==Phase.EXIT_DOOR) {
            cabinHandle=false;
            selected.car.insideHandle(null,0);
            selected.door.stop();
            phase=Phase.SEATED;
            return;
        }
        if (phase!=Phase.APPROACH && phase!=Phase.HANDLE) return;
        if (reach!=null) {
            actor.cancelAction();
            reach=null;
        }
        waypoints.clear();
        phase=Phase.WALK;
    }

    public boolean cancelApproach() {
        if (phase!=Phase.APPROACH) return false;
        cancel();
        message.accept("Подход отменён");
        return true;
    }

    public void reset() {
        cancel();
        if (person!=null) {
            if (selected.car.occupants[seat()]==person) {
                selected.car.occupant(seat(),null);
                selected.car.applyOccupantMass();
            }
            person.close();
            person=null;
        }
        phase=Phase.WALK;
        if (selected!=null) selected.car.insideHandle(null,0);
        cabinHandle=autoShut=false;
        selected=favorite=null;
    }

    @Override public void close() { reset(); }
}
