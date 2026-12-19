package village.vehicle;

import village.controls.TravelFrame;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import village.physics.*;

final class VehicleDriveCamera {
    private static final PhysicsShape.Sphere CAMERA_VOLUME=new PhysicsShape.Sphere(.19f);
    private final PerspectiveCamera camera;
    private final Vector3 focus=new Vector3(),target=new Vector3(),forward=new Vector3(),wish=new Vector3(),seat=new Vector3();
    private float yaw=-22,pitch=17,lookYaw,lookPitch,zoom=8.1f,arm=8.1f,timeSinceLook=0,carYaw;
    private float lastSpeed,bob;
    private boolean initialized,inside;

    VehicleDriveCamera(PerspectiveCamera camera) { this.camera=camera; }

    void reset() {
        initialized=false;
        yaw=-22; pitch=17;lookYaw=lookPitch=bob=lastSpeed=0;
        arm=zoom=8.1f;inside=false;
    }

    boolean inside() { return inside; }

    void toggle() {
        inside=!inside;
        lookYaw=lookPitch=0;
        initialized=false;
    }

    void orbit(float dx,float dy,boolean inCar) {
        timeSinceLook=0;
        if (inside && inCar) {
            lookYaw=MathUtils.clamp(TravelFrame.yawAfterMouse(lookYaw,dx,.22f),-115,115);
            lookPitch=MathUtils.clamp(lookPitch+dy*.18f,-32,45);
        } else {
            yaw=TravelFrame.yawAfterMouse(yaw,dx,.235f);
            pitch=MathUtils.clamp(pitch+dy*.19f,5,61);
        }
    }

    void zoom(float ticks) { zoom=MathUtils.clamp(zoom+ticks*.63f,3.8f,15); }
    float walkYaw() { return yaw; }
    Vector3 focus() { return focus; }

    void adjustForProof(float yaw,float pitch,float distance) {
        this.yaw=yaw;
        this.pitch=pitch;
        zoom=arm=distance;
        timeSinceLook=0;
        initialized=false;
    }

    void update(PhysicsWorld world,int ignore,float dt,Vector3 feet,VehicleDynamics vehicle,Matrix4 model,
                VehicleDefinition.Camera driverView,VehicleDefinition.Seat occupied,Vector3 localEye) {
        boolean riding=vehicle!=null;
        float rate=(float)(1-Math.exp(-7*Math.min(dt,.06f)));
        camera.up.set(Vector3.Y);
        camera.near=.055f;
        timeSinceLook+=dt;
        if (riding) {
            forward.set(Vector3.Z).rot(model);
            if (forward.x*forward.x+forward.z*forward.z>.07f)
                carYaw=MathUtils.atan2(forward.x,forward.z)*MathUtils.radiansToDegrees;
        }
        if (inside && riding) {
            camera.fieldOfView=driverView.fieldOfView();
            seat.set(localEye==null?driverView.eye().vector():localEye);
            var space=driverView.eyeSpace();
            if (occupied.driver() && space!=null) {
                seat.set(MathUtils.clamp(seat.x,space.min().x(),space.max().x()),
                    MathUtils.clamp(seat.y,space.min().y(),space.max().y()),
                    MathUtils.clamp(seat.z,space.min().z(),space.max().z()));
            } else {
                seat.x=MathUtils.clamp(seat.x,occupied.anchor().x()-.24f,occupied.anchor().x()+.24f);
                seat.y=MathUtils.clamp(seat.y,occupied.anchor().y()+.51f,occupied.roof()-.12f);
                seat.z=Math.min(seat.z,occupied.frontLimit()-.09f);
            }
            float acceleration=(vehicle.signedSpeed()-lastSpeed)/Math.max(dt,.009f);
            bob=MathUtils.lerp(bob,MathUtils.clamp(acceleration*.0032f,-.027f,.027f),rate);
            seat.y=Math.min(seat.y,occupied.roof()-.35f);
            seat.z-=.10f+bob;
            camera.position.set(seat).mul(model);
            wish.set(0,0,1).rotate(Vector3.X,5.7f+lookPitch+MathUtils.clamp(-forward.y*24,-8,8))
                .rotate(Vector3.Y,lookYaw+carYaw);
            camera.direction.set(wish).nor();
            camera.up.lerp(wish.set(Vector3.Y).rot(model),.22f).nor();
            lastSpeed=vehicle.signedSpeed();
            focus.set(0,.82f,0).mul(model);
        } else {
            camera.fieldOfView=56;
            if (riding) {
                if (timeSinceLook>1.7f) yaw=MathUtils.lerpAngleDeg(yaw,carYaw,rate*.44f);
                target.set(0,1.10f,0).mul(model).mulAdd(forward,MathUtils.clamp(vehicle.signedSpeed()*.042f,-.6f,.93f));
                lastSpeed=vehicle.signedSpeed();
            } else target.set(feet).add(0,1.16f,0);
            if (!initialized || focus.dst2(target)>100) focus.set(target);
            else focus.lerp(target,rate);
            wish.set(0,MathUtils.sinDeg(pitch),-MathUtils.cosDeg(pitch)).rotate(Vector3.Y,yaw).scl(zoom).add(focus);
            var from=PhysicsPose.at(focus.x,focus.y,focus.z);
            var to=PhysicsPose.at(wish.x,wish.y,wish.z);
            var hit=world.queries().sweep(CAMERA_VOLUME,from,to,new PhysicsQueries.Filter(CollisionLayer.SOLID,ignore));
            float room=hit==null?zoom:Math.max(.49f,hit.distance()-.12f);
            arm=room<arm?room:MathUtils.lerp(arm,room,rate*.74f);
            camera.position.set(wish).sub(focus).setLength(arm).add(focus);
            camera.lookAt(focus);
        }
        initialized=true;
        camera.update();
    }
}
