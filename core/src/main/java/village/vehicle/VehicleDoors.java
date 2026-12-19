package village.vehicle;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.JsonReader;
import village.physics.*;

/** Kinematic panels and their object-space interaction frames. Angles are shared by Bullet and the model. */
final class VehicleDoors implements AutoCloseable {
    private static final float DT=(float) PhysicsConfig.STEP;
    private static final PhysicsMaterial MATERIAL=new PhysicsMaterial("vehicle-panel",.48f,0,0,0);
    private final PhysicsWorld world;
    private final VehicleRide car;
    private final Door[] doors;
    private final Matrix4 carFrame=new Matrix4(), poseFrame=new Matrix4();
    private final Quaternion rotation=new Quaternion();
    private final Vector3 point=new Vector3();

    final class Door {
        final VehicleDefinition.Seat seat;
        final VehicleDefinition.Joint joint;
        final int index, panelIndex, id;
        final float side;
        final Matrix4 hinge;
        final Vector3 outerHandle, innerHandle, center, openStand, closeStand, boardStand;
        final PhysicsShape.Box panel, clearance;
        float angle, previous, target, rate, clearTime;
        boolean blocked, requestedOpen;

        Door(int slot, com.badlogic.gdx.utils.JsonValue data) {
            index=slot;
            seat=car.definition.seats().get(slot);
            int i=0;
            while (!car.definition.joints().get(i).node().equals(seat.door())) i++;
            panelIndex=i;
            joint=car.definition.joints().get(i);
            side=Math.signum(seat.anchor().x());
            var row=data.get(seat.id());
            outerHandle=vector(row,"outerHandle");
            innerHandle=vector(row,"innerHandle");
            center=vector(row,"panelCenter");
            openStand=vector(row,"openStand");
            closeStand=vector(row,"closeStand");
            boardStand=vector(row,"boardStand");
            var size=vector(row,"panelSize");
            panel=new PhysicsShape.Box(size.x,size.y,size.z);
            clearance=new PhysicsShape.Box(size.x+.018f,size.y+.01f,size.z+.018f);
            hinge=car.visual.socket(seat.door(),new Matrix4());
            id=world.nextId();
            world.add(new PhysicsBody.Spec(id,PhysicsBody.Type.KINEMATIC,panel,pose(this,0,carFrame),0,MATERIAL,CollisionLayer.KINEMATIC));
        }

        boolean open() { return fraction()>.94f; }
        boolean closed() { return Math.abs(angle)<.065f; }
        float fraction() { return angle/joint.openDegrees(); }
        boolean settled() { return Math.abs(target-angle)<.05f; }
        boolean wantsOpen() { return target!=0; }
        boolean opensOnNextRequest() { return blocked ? requestedOpen : !wantsOpen(); }
        void request(boolean value) {
            requestedOpen=value;
            target=value?joint.openDegrees():0;
            rate=clearTime=0;
            blocked=false;
        }
        void stop() { target=angle; rate=0; }
        Matrix4 frame(Matrix4 out) { return frame(angle,car.dynamics.physicsTransform(carFrame),out); }
        Matrix4 frame(float degrees,Matrix4 carPose,Matrix4 out) {
            return out.set(carPose).mul(hinge).rotate(joint.axis().vector(),degrees);
        }

        boolean clearFor(PhysicsShape.Capsule body,Vector3 feet,boolean opens) {
            var standing=PhysicsPose.at(feet.x,feet.y+body.radius()+body.shaftHeight()*.5f,feet.z);
            car.dynamics.physicsTransform(carFrame);
            float destination=opens?joint.openDegrees():0;
            int samples=Math.max(1,(int)Math.ceil(Math.abs(destination-angle)/5));
            // The probe covers the future actor position even before the actor walks there.
            for (int i=0;i<=samples;i++) {
                if (intersects(body,standing,pose(this,angle+(destination-angle)*i/samples,carFrame),clearance)) return false;
            }
            return true;
        }

        boolean blockedByActor(int actor,boolean opens) {
            car.dynamics.physicsTransform(carFrame);
            float destination=opens?joint.openDegrees():0;
            int samples=Math.max(1,(int)Math.ceil(Math.abs(destination-angle)/4));
            var actorFilter=new PhysicsQueries.Filter(CollisionLayer.CHARACTER.bit(),0);
            for (int i=0;i<=samples;i++) {
                for (var hit:world.queries().overlap(clearance,pose(this,angle+(destination-angle)*i/samples,carFrame),actorFilter)) {
                    if (hit.id()==actor) return true;
                }
            }
            return false;
        }
    }

    VehicleDoors(PhysicsWorld world,VehicleRide car) {
        this.world=world;
        this.car=car;
        car.dynamics.physicsTransform(carFrame);
        var data=new JsonReader().parse(Gdx.files.classpath("vehicle-lab/vaz2106-doors.json"));
        doors=new Door[car.definition.seats().size()];
        for (int i=0;i<doors.length;i++) doors[i]=new Door(i,data);
    }

    Door at(int index) { return doors[index]; }
    boolean shut() {
        for (var door:doors) if (!door.closed() || door.wantsOpen()) return false;
        return true;
    }

    private static Vector3 vector(com.badlogic.gdx.utils.JsonValue data,String key) {
        var v=data.get(key);
        return new Vector3(v.getFloat(0),v.getFloat(1),v.getFloat(2));
    }

    private PhysicsPose pose(Door door,float degrees,Matrix4 carPose) {
        door.frame(degrees,carPose,poseFrame);
        point.set(door.center).mul(poseFrame);
        poseFrame.getRotation(rotation,true);
        return new PhysicsPose(point.x,point.y,point.z,rotation.x,rotation.y,rotation.z,rotation.w);
    }

    // Closest point between a vertical segment and the oriented door box.
    private boolean intersects(PhysicsShape.Capsule capsule,PhysicsPose body,PhysicsPose door,PhysicsShape.Box box) {
        Matrix4 inverse=door.matrix(new Matrix4()).inv();
        Vector3 position=body.position();
        float half=capsule.shaftHeight()*.5f;
        float radius=capsule.radius()+.046f;
        for (int sample=0;sample<=8;sample++) {
            var local=position.cpy().add(0,-half+2*half*sample/8,0).mul(inverse);
            float dx=Math.max(0,Math.abs(local.x)-box.width()*.5f);
            float dy=Math.max(0,Math.abs(local.y)-box.height()*.5f);
            float dz=Math.max(0,Math.abs(local.z)-box.depth()*.5f);
            if (dx*dx+dy*dy+dz*dz<radius*radius) return true;
        }
        return false;
    }

    void step() {
        car.dynamics.physicsTransform(carFrame);
        for (var door:doors) {
            world.ignorePair(door.id,car.dynamics.id());
            door.previous=door.angle;
            if (door.angle!=door.target) advance(door);
            world.enqueue(new PhysicsWorld.MoveKinematic(door.id,pose(door,door.angle,carFrame)));
        }
    }

    private void advance(Door door) {
        float remaining=Math.abs(door.target-door.angle);
        float speed=Math.min(75,(float)Math.sqrt(2*230*remaining));
        door.rate=Math.min(speed,door.rate+230*DT);
        float next=remaining<.002f?door.target:door.angle+Math.copySign(Math.min(remaining,door.rate*DT),door.target-door.angle);
        var from=pose(door,door.angle,carFrame);
        var to=pose(door,next,carFrame);
        var filter=new PhysicsQueries.Filter(CollisionLayer.SOLID,door.id,car.dynamics.id());
        var query=world.queries();
        var hit=query.sweep(door.clearance,from,to,filter);
        // A shallow initial touch can be left behind when the panel reverses direction.
        boolean occupied=(hit!=null && hit.distance()>.001f)
            || query.overlap(door.clearance,to,filter).stream().anyMatch(contact->contact.distance()<-.002f);
        if (occupied) {
            door.blocked=true;
            door.clearTime=door.rate=0;
            return;
        }
        if (door.blocked && (door.clearTime+=DT)<.12f) return;
        door.blocked=false;
        door.angle=next;
    }

    void present(float alpha) {
        for (var door:doors) car.visual.panelAngle(door.panelIndex,door.previous+(door.angle-door.previous)*alpha);
    }

    @Override public void close() {
        for (var door:doors) world.remove(door.id);
    }
}
