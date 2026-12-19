package village.vehicle;

import village.controls.TravelFrame;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import village.physics.CollisionLayer;
import village.physics.PhysicsBody;
import village.physics.PhysicsConfig;
import village.physics.PhysicsMaterial;
import village.physics.PhysicsPose;
import village.physics.PhysicsQueries;
import village.physics.PhysicsShape;
import village.physics.PhysicsWorld;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Headless vehicle controller. Bullet integrates the chassis and resolves solid-body contacts. */
final class VehicleDynamics {
    static final float DT=(float)PhysicsConfig.STEP;
    static final int GROUND=CollisionLayer.of(CollisionLayer.TERRAIN,CollisionLayer.STRUCTURE,CollisionLayer.KINEMATIC,
        CollisionLayer.ITEM,CollisionLayer.VEHICLE);
    private static final PhysicsMaterial BODY_MATERIAL=new PhysicsMaterial("vehicle-body",.49f,.07f,.009f,.01f);
    // Raycast wheels apply explicit forces. Limit the acceleration they can impart
    // to movable luggage before the chassis contacts are resolved by Bullet.
    private static final float MAX_ITEM_WHEEL_ACCELERATION=45;

    record Input(float pedal,float steering,boolean handbrake,boolean driver,boolean creep) {
        static final Input PARKED=new Input(0,0,true,false);
        Input(float pedal,float steering,boolean handbrake,boolean driver) { this(pedal,steering,handbrake,driver,false); }
    }

    static final class Wheel {
        final VehicleDefinition.Wheel definition;
        final boolean front,driven;
        final Vector3 localMount, mount=new Vector3(), contact=new Vector3(), normal=new Vector3();
        RoadSurface surface;
        float length,previousLength,omega,spin,previousSpin,steer,previousSteer;
        float load,longSlip,sideSlip,torque;
        boolean grounded,locked;
        Wheel(VehicleDefinition.Wheel definition,VehicleDriveSpec spec) {
            this.definition=definition;
            front=spec.front(definition);
            driven=spec.driven(definition);
            float rise=spec.suspension().rest()-spec.suspension().nominalSag();
            localMount=definition.center().vector().add(0,rise,0);
            length=previousLength=spec.suspension().rest();
        }
    }

    private final PhysicsWorld world;
    private final VehicleDefinition definition;
    private final VehicleDriveSpec spec;
    private final Map<String,RoadSurface> surfaces;
    private final int id,frontWheels,rearWheels,drivenWheels;
    private final float drivenRadius,rearAxleZ;
    private final PhysicsQueries.Filter wheelFilter,fastObstacleFilter;
    private final PhysicsShape.Box sweepShape;
    private final List<Wheel> wheels;
    private final Vector3 center=new Vector3();
    private PhysicsBody chassis;
    private float mass,cargoKg;
    private int passengerCount;

    private final Matrix4 pose=new Matrix4();
    private final Vector3 p=new Vector3(),v=new Vector3(),omega=new Vector3(),up=new Vector3(),ahead=new Vector3();
    private final Vector3 rayEnd=new Vector3(),relative=new Vector3(),pointSpeed=new Vector3(),groundSpeed=new Vector3();
    private final Vector3 force=new Vector3(),tangent=new Vector3(),across=new Vector3(),sample=new Vector3();
    private float signedSpeed,rpm,gas,brake,steer,previousSteer,shift,reverseWait;
    private int gear=1,guardHits;
    private boolean handbrake;

    VehicleDynamics(PhysicsWorld world,VehicleDefinition definition,VehicleDriveSpec spec,Map<String,RoadSurface> surfaces,
                    PhysicsPose visualOrigin) {
        if (!definition.id().equals(spec.vehicle())) throw new IllegalArgumentException("Unmatched vehicle and driving config");
        this.world=world;
        this.definition=definition;
        this.spec=spec;
        this.surfaces=surfaces;
        id=world.nextId();
        wheels=definition.wheels().stream().map(wheel->new Wheel(wheel,spec)).toList();
        frontWheels=(int)wheels.stream().filter(wheel->wheel.front).count();
        rearWheels=wheels.size()-frontWheels;
        drivenWheels=(int)wheels.stream().filter(wheel->wheel.driven).count();
        if (drivenWheels==0) throw new IllegalArgumentException("No driven wheels");
        drivenRadius=(float)wheels.stream().filter(wheel->wheel.driven).mapToDouble(wheel->wheel.definition.radius()).average().orElseThrow();
        rearAxleZ=(float)wheels.stream().filter(wheel->!wheel.front).mapToDouble(wheel->wheel.definition.center().z())
            .average().orElse(spec.axleSplitZ());
        wheelFilter=new PhysicsQueries.Filter(GROUND,id);
        fastObstacleFilter=new PhysicsQueries.Filter(CollisionLayer.of(CollisionLayer.STRUCTURE,CollisionLayer.KINEMATIC,
            CollisionLayer.VEHICLE,CollisionLayer.VEGETATION),id);
        var sweepSize=spec.sweepHull().size();
        sweepShape=new PhysicsShape.Box(sweepSize.x()*.95f,sweepSize.y()*.86f,sweepSize.z()*.97f);
        rpm=spec.power().idleRpm();
        configureLoad(visualOrigin.matrix(new Matrix4()),List.of(),0,new Vector3());
    }

    int id() { return id; }
    PhysicsBody body() { return chassis; }
    float signedSpeed() { return signedSpeed; }
    float rpm() { return rpm; }
    float throttle() { return gas; }
    float brake() { return brake; }
    float steer(float alpha) { return MathUtils.lerp(previousSteer,steer,alpha); }
    boolean handbrake() { return handbrake; }
    int gear() { return gear; }
    int guardHits() { return guardHits; }
    float mass() { return mass; }
    float cargoKg() { return cargoKg; }
    int passengers() { return passengerCount; }
    Vector3 center(Vector3 out) { return out.set(center); }
    List<Wheel> wheels() { return wheels; }
    float frontDistribution() {
        return MathUtils.clamp((center.z-rearAxleZ)/definition.wheelbase(),0,1);
    }

    private void configureLoad(Matrix4 model,List<VehicleDefinition.Seat> seats,float cargo,Vector3 position) {
        float bare=definition.massKg(), occupant=spec.passengerMass();
        mass=bare+cargo+occupant*seats.size();
        center.set(spec.unladenCenter().vector()).scl(bare);
        for (var seat:seats) center.mulAdd(seat.anchor().vector().add(0,spec.passengerCenterLift(),0),occupant);
        center.mulAdd(position,cargo).scl(1/mass);
        var pieces=new ArrayList<PhysicsShape.Child>();
        for (var box:spec.chassis()) {
            var c=box.center().vector().sub(center);
            var extent=box.size();
            pieces.add(new PhysicsShape.Child(new PhysicsShape.Box(extent.x(),extent.y(),extent.z()),PhysicsPose.at(c.x,c.y,c.z)));
        }
        var worldCenter=new Vector3(center).mul(model);
        var q=model.getRotation(new Quaternion(),true);
        var shape=new PhysicsShape.Compound(pieces);
        var bodyPose=new PhysicsPose(worldCenter.x,worldCenter.y,worldCenter.z,q.x,q.y,q.z,q.w);
        chassis=world.add(new PhysicsBody.Spec(id,PhysicsBody.Type.DYNAMIC,shape,bodyPose,mass,BODY_MATERIAL,
            CollisionLayer.VEHICLE,CollisionLayer.VEHICLE.mask(),spec.handling().ccdRadius()));
        world.damping(id,0,spec.handling().airAngularDamping());
        this.cargoKg=cargo;
        passengerCount=seats.size();
    }

    /** Refits the origin about the loaded CoM while stationary. Keeps ID and visible chassis pose. */
    boolean load(List<VehicleDefinition.Seat> seats,float cargo,Vector3 position) {
        if (!Float.isFinite(cargo) || cargo<0 || !Float.isFinite(position.len2()) || seats.size()>definition.seats().size()) {
            throw new IllegalArgumentException("Invalid load");
        }
        if (chassis.velocity(v).len2()>.42f*.42f || chassis.angularVelocity(omega).len2()>.45f*.45f) return false;
        transform(1,pose);
        world.remove(id);
        configureLoad(pose,seats,cargo,position);
        return true;
    }

    Matrix4 transform(float alpha,Matrix4 out) {
        return chassis.interpolate(alpha,out).translate(-center.x,-center.y,-center.z);
    }

    Matrix4 physicsTransform(Matrix4 out) {
        return chassis.transform(out).translate(-center.x,-center.y,-center.z);
    }

    void tick(Input input) {
        var handling=spec.handling();
        chassis.position(p);
        chassis.velocity(v);
        chassis.angularVelocity(omega);
        physicsTransform(pose);
        up.set(Vector3.Y).rot(pose).nor();
        ahead.set(Vector3.Z).rot(pose).nor();
        signedSpeed=v.dot(ahead);
        float speed=v.len();
        updateControls(input,speed);
        float torque=engineTorque();
        for (var wheel:wheels) tickWheel(wheel,torque);
        if (speed>.001f) world.forceAt(id,force.set(v).scl(-handling.drag()*speed),p);
        if (speed>handling.sweepSpeed()) guardFastHull(speed);
    }

    private void updateControls(Input input,float speed) {
        var h=spec.handling();
        var power=spec.power();
        handbrake=input.handbrake() || !input.driver();
        float demand=MathUtils.clamp(input.pedal(),-1,1);
        int requested=demand<0?-1:1;
        float motor=Math.abs(demand),stop=0;
        if (motor>0 && signedSpeed*requested < -h.directionSwitchSpeed()) {
            stop=motor;
            motor=0;
            reverseWait=power.shiftSeconds()*.75f;
        } else if (motor>0 && (gear<0)!=(demand<0)) {
            if (Math.abs(signedSpeed)<h.directionSwitchSpeed()) reverseWait=Math.max(0,reverseWait-DT);
            if (reverseWait==0) {
                gear=requested;
                shift=power.shiftSeconds()*.63f;
            } else {
                stop=motor;
                motor=0;
            }
        }
        if (input.creep() && motor>0) {
            motor*=.58f*MathUtils.clamp((power.creepSpeed()-Math.abs(signedSpeed))*.85f,0,1);
            stop=Math.max(stop,.32f*MathUtils.clamp((Math.abs(signedSpeed())-power.creepSpeed()-.18f),0,1));
        }
        float targetGas=input.driver()?motor:0;
        gas=approach(gas,targetGas,(targetGas<gas?h.brakeResponse():h.gasResponse())*DT);
        brake=approach(brake,input.driver()?stop:0,h.brakeResponse()*DT);
        float fade=MathUtils.clamp(speed/h.steerFadeSpeed(),0,1);
        float limit=MathUtils.lerp(h.maxSteer(),h.fastSteer(),fade*(2-fade));
        previousSteer=steer;
        steer=approach(steer,TravelFrame.vehicleYaw(MathUtils.clamp(input.steering(),-1,1))*limit,h.steerResponse()*limit*DT);
    }

    private float engineTorque() {
        var power=spec.power();
        shift=Math.max(0,shift-DT);
        float wheelSpeed=0;
        for (var wheel:wheels) if (wheel.driven) wheelSpeed+=Math.abs(wheel.omega);
        wheelSpeed/=drivenWheels;
        float ratio=gear<0?power.reverse():power.gears().get(gear-1);
        float speedRpm=wheelSpeed*ratio*power.finalDrive()*9.5493f;
        float roadRpm=Math.abs(signedSpeed)*ratio*power.finalDrive()*9.5493f/drivenRadius;
        // Allow clutch slip near rest, and avoid shifting into a lower gear below its usable range.
        float coupled=Math.max(power.idleRpm()+gas*570,speedRpm);
        rpm=MathUtils.lerp(rpm,MathUtils.clamp(coupled,power.idleRpm(),power.redlineRpm()),.20f);
        if (gear>0 && shift==0) {
            int target=gear;
            if (rpm>power.shiftUp() && roadRpm>power.shiftUp()*power.shiftRoadGate()
                && gas>.23f && gear<power.gears().size()) target++;
            else if ((rpm<power.shiftDown() || roadRpm<power.shiftDown()*.81f) && gear>1) target--;
            if (target!=gear) {
                gear=target;
                shift=power.shiftSeconds();
            }
        }
        float length=power.redlineRpm()-power.peakRpm();
        float shape=rpm<power.peakRpm()
            ?MathUtils.lerp(power.idleTorqueFraction(),1,(rpm-power.idleRpm())/(power.peakRpm()-power.idleRpm()))
            :MathUtils.lerp(1,.57f,MathUtils.clamp((rpm-power.peakRpm())/length,0,1));
        float closeToLimit=Math.abs(signedSpeed)/(gear<0?power.reverseSpeed():power.topSpeed());
        float limiter=1-MathUtils.clamp((closeToLimit-.88f)/.12f,0,1);
        float revLimiter=1-MathUtils.clamp((speedRpm-power.redlineRpm()*.95f)/(power.redlineRpm()*.14f),0,1);
        float shiftCut=shift>0?.11f:1;
        float output=shape*power.torqueNm()*ratio*power.finalDrive()*power.efficiency()/drivenWheels;
        return Math.signum(gear)*output*gas*limiter*revLimiter*shiftCut*(1-brake);
    }

    private void tickWheel(Wheel wheel,float torque) {
        var h=spec.handling();
        var s=spec.suspension();
        float r=wheel.definition.radius();
        wheel.previousLength=wheel.length;
        wheel.previousSpin=wheel.spin;
        wheel.previousSteer=wheel.steer;
        wheel.steer=steeredAngle(wheel);
        wheel.mount.set(wheel.localMount).mul(pose);
        rayEnd.set(wheel.mount).mulAdd(up,-(s.rest()+s.droop()+r));
        var hit=world.queries().raycast(wheel.mount,rayEnd,wheelFilter);
        float min=s.rest()-s.compression(),max=s.rest()+s.droop();
        wheel.grounded=hit!=null && hit.normal().dot(up)>.42f;
        wheel.load=wheel.longSlip=wheel.sideSlip=0;
        wheel.locked=false;
        wheel.torque=wheel.driven?torque:0;
        float torqueBrake=wheel.front?h.frontBrakeShare()/Math.max(1,frontWheels):(1-h.frontBrakeShare())/Math.max(1,rearWheels);
        torqueBrake*=h.serviceBrakeNm()*brake;
        if (handbrake && !wheel.front) torqueBrake+=h.handbrakeNm()/Math.max(1,rearWheels);
        float omegaFree=wheel.omega+wheel.torque*DT/h.wheelInertia();
        omegaFree=approach(omegaFree,0,DT*(torqueBrake+.62f*Math.abs(omegaFree))/h.wheelInertia());
        if (!wheel.grounded) {
            wheel.length=max;
            wheel.surface=null;
            wheel.omega=omegaFree;
        } else {
            wheel.contact.set(hit.point());
            wheel.normal.set(hit.normal()).nor();
            float measured=hit.distance()-r;
            wheel.length=MathUtils.clamp(measured,min,max);
            relative.set(wheel.contact).sub(p);
            pointSpeed.set(omega).crs(relative).add(v);
            var support=world.body(hit.id());
            if (support.spec().type()!=PhysicsBody.Type.STATIC) {
                support.angularVelocity(groundSpeed).crs(relative.set(wheel.contact).sub(support.position(sample)));
                groundSpeed.add(support.velocity(sample));
                pointSpeed.sub(groundSpeed);
            }
            float approach=-pointSpeed.dot(wheel.normal);
            float spring=(wheel.front?s.frontSpring():s.rearSpring())*(s.rest()-wheel.length);
            float bump=s.bumpStop()*Math.max(0,min-measured);
            float damping=(approach>0?s.bumpDamping():s.reboundDamping())*approach;
            float loadCap=s.loadCap();
            if (support.spec().type()==PhysicsBody.Type.DYNAMIC && support.spec().layer()==CollisionLayer.ITEM)
                loadCap=Math.min(loadCap,support.mass()*MAX_ITEM_WHEEL_ACCELERATION);
            wheel.load=MathUtils.clamp(spring+bump+damping,0,loadCap);
            wheel.surface=RoadSurface.resolve(surfaces,hit.material());
            grip(wheel,omegaFree,torqueBrake,r,hit.id());
        }
        wheel.spin+=wheel.omega*DT*MathUtils.radiansToDegrees;
        if (Math.abs(wheel.spin)>720) {
            float wrap=wheel.spin>=0?360:-360;
            wheel.spin-=wrap;
            wheel.previousSpin-=wrap;
        }
    }

    private float steeredAngle(Wheel wheel) {
        if (!wheel.definition.steering() || Math.abs(steer)<.01f) return 0;
        float radius=definition.wheelbase()/MathUtils.tanDeg(Math.abs(steer));
        float local=radius-Math.signum(steer)*wheel.definition.center().x();
        return Math.signum(steer)*MathUtils.atan2(definition.wheelbase(),Math.max(local,.50f))*MathUtils.radiansToDegrees;
    }

    private void grip(Wheel wheel,float omegaFree,float torqueBrake,float radius,int support) {
        var h=spec.handling();
        tangent.set(ahead).rotate(up,wheel.steer).mulAdd(wheel.normal,-tangent.dot(wheel.normal)).nor();
        across.set(wheel.normal).crs(tangent).nor();
        float longitudinal=pointSpeed.dot(tangent),lateral=pointSpeed.dot(across);
        float slip=omegaFree*radius-longitudinal;
        boolean lock=Math.abs(omegaFree)<.08f && torqueBrake>wheel.load*wheel.surface.longitudinal()*radius*.75f;
        float compliance=1/h.longitudinalStiffness()+(lock?0:DT*radius*radius/h.wheelInertia())
            +DT*wheels.size()/mass;
        float fx=slip/compliance;
        float fy=-lateral*h.lateralStiffness();
        var material=wheel.surface;
        float sliding=MathUtils.clamp((Math.max(Math.abs(slip),Math.abs(lateral))-.9f)/4,0,1);
        float grip=MathUtils.lerp(1,material.sliding(),sliding);
        // Combined longitudinal and lateral force share the same contact patch.
        float sideGrip=material.lateral()*(lock?h.lockedLateral():1);
        float norm=(float)Math.hypot(fx/material.longitudinal(),fy/sideGrip);
        float limit=wheel.load*grip;
        if (norm>limit) {
            fx*=limit/norm;
            fy*=limit/norm;
        }
        wheel.locked=lock && Math.abs(longitudinal)>.6f;
        wheel.omega=lock?0:omegaFree-fx*radius*DT/h.wheelInertia();
        wheel.longSlip=wheel.omega*radius-longitudinal;
        wheel.sideSlip=lateral;
        float rolling=-wheel.load*material.rolling()*MathUtils.clamp(longitudinal*2.7f,-1,1);
        force.set(wheel.normal).scl(wheel.load).mulAdd(tangent,fx+rolling).mulAdd(across,fy);
        world.forceAt(id,force,wheel.contact);
        world.forceAt(support,force.scl(-1),wheel.contact);
    }

    private void guardFastHull(float speed) {
        var c=spec.sweepHull().center().vector().mul(pose);
        var rotation=pose.getRotation(new Quaternion(),true);
        var from=new PhysicsPose(c.x,c.y,c.z,rotation.x,rotation.y,rotation.z,rotation.w);
        c.mulAdd(v,DT);
        var to=new PhysicsPose(c.x,c.y,c.z,rotation.x,rotation.y,rotation.z,rotation.w);
        var hit=world.queries().sweep(sweepShape,from,to,fastObstacleFilter);
        if (hit!=null) {
            float pushing=-v.dot(hit.normal());
            float allowed=(hit.distance()+.035f)/DT;
            if (pushing>0 && allowed<speed) {
                float loss=pushing*(1-allowed/speed);
                world.impulseAt(id,force.set(hit.normal()).scl(mass*loss),p);
                guardHits++;
            }
        }
    }
    private static float approach(float now,float target,float step) {
        return now+MathUtils.clamp(target-now,-step,step);
    }
}
