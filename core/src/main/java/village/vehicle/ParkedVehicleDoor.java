package village.vehicle;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.g3d.Renderable;
import com.badlogic.gdx.graphics.g3d.RenderableProvider;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Pool;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import village.physics.CollisionLayer;
import village.physics.PhysicsBody;
import village.physics.PhysicsConfig;
import village.physics.PhysicsMaterial;
import village.physics.PhysicsPose;
import village.physics.PhysicsQueries;

import java.util.function.IntPredicate;
import village.physics.PhysicsShape;
import village.physics.PhysicsWorld;

/** Parked VAZ using the transport model, door animation and authored vehicle colliders. */
public final class ParkedVehicleDoor implements RenderableProvider, AutoCloseable {
    private final PhysicsWorld world;
    private final VehicleVisual visual;
    private final int chassis,door,driverDoor;
    private final Vector3 axis;
    private final float yaw,openAngle;
    private final Matrix4 frame=new Matrix4(),parked=new Matrix4(),closedFrame=new Matrix4();
    private final Vector3 handle,panelCenter,openApproach,closeApproach;
    private final Vector3 center=new Vector3();
    private final Quaternion rotation=new Quaternion();
    private final PhysicsShape.Box panel,clearance;
    private final PhysicsQueries.Filter obstacles;
    private static final float DT=(float)PhysicsConfig.STEP;
    private float angle,previousAngle,destination,angularSpeed,delay,clearTime;
    private boolean requestedOpen,blocked;

    public ParkedVehicleDoor(PhysicsWorld world,Vector3 position,float yaw) {
        this.world=world;
        this.yaw=yaw;
        var interaction=new JsonReader().parse(Gdx.files.classpath("vehicle-lab/vaz2106-door-interaction.json"));
        handle=vector(interaction,"handleInDoor");
        panelCenter=vector(interaction,"panelCenterInDoor");
        openApproach=vector(interaction,"openApproachInCar");
        closeApproach=vector(interaction,"closeApproachInCar");
        var size=vector(interaction,"panelSize");

        var definition=VehicleDefinition.load(Gdx.files.classpath("vehicle-lab/vaz2106.json"));
        var seat=definition.seats().stream().filter(VehicleDefinition.Seat::driver).findFirst().orElseThrow();
        driverDoor=definition.joints().stream().map(VehicleDefinition.Joint::node).toList().indexOf(seat.door());
        axis=definition.joints().get(driverDoor).axis().vector();
        openAngle=definition.joints().get(driverDoor).openDegrees();
        visual=new VehicleVisual(definition);
        visual.lod(1);
        parked.setToTranslation(position).rotate(Vector3.Y,yaw);
        visual.park(parked);
        visual.socket(seat.door(),closedFrame);
        var pieces=definition.colliders().stream().map(c->new PhysicsShape.Child(
            new PhysicsShape.Box(c.size().x(),c.size().y(),c.size().z()),PhysicsPose.at(c.center().x(),c.center().y(),c.center().z())))
            .toList();
        var material=PhysicsMaterial.defaults().get("metal");
        chassis=world.nextId();
        world.add(new PhysicsBody.Spec(chassis,PhysicsBody.Type.STATIC,new PhysicsShape.Compound(pieces),
            pose(parked,Vector3.Zero),0,material,CollisionLayer.STRUCTURE));
        door=world.nextId();
        panel=new PhysicsShape.Box(size.x,size.y,size.z);
        clearance=new PhysicsShape.Box(size.x+.024f,size.y+.016f,size.z+.024f);
        obstacles=new PhysicsQueries.Filter(CollisionLayer.SOLID|CollisionLayer.VEHICLE.bit(),door,chassis);
        world.add(new PhysicsBody.Spec(door,PhysicsBody.Type.KINEMATIC,panel,
            doorPose(0),0,new PhysicsMaterial("vehicle-door",material.friction(),0,0,0),CollisionLayer.KINEMATIC));
    }

    private static Vector3 vector(JsonValue data,String key) {
        var value=data.get(key);
        return new Vector3(value.getFloat(0),value.getFloat(1),value.getFloat(2));
    }

    public Vector3 handle(Vector3 out) { return out.set(handle); }
    public Vector3 approach(Vector3 out) { return out.set(opened()?closeApproach:openApproach).mul(parked); }
    public Matrix4 frame(Matrix4 out) { return frame(angle,out); }
    private Matrix4 frame(float degrees,Matrix4 out) { return out.set(closedFrame).rotate(axis,degrees); }
    public boolean opened() { return requestedOpen; }
    public float angle() { return angle; }
    public boolean blocked() { return blocked; }
    public void open(boolean open) {
        requestedOpen=open;
        destination=open?openAngle:0;
        delay=.18f;
        blocked=false;
        clearTime=0;
    }

    public void stop() { destination=angle;angularSpeed=0; }
    public boolean settled() { return Math.abs(angle-(opened()?openAngle:0))<.05f; }
    public float approachYaw() { return yaw-90; }

    /** Preview the swept volume for the actor's trunk and legs before taking the handle. */
    public boolean approachClear(boolean opening,IntPredicate bodyInTheWay) {
        float target=opening?openAngle:0;
        int samples=Math.max(1,(int)Math.ceil(Math.abs(target-angle)/3));
        for (int i=0;i<=samples;i++) {
            var candidate=doorPose(angle+(target-angle)*i/samples);
            for (var hit:world.queries().overlap(clearance,candidate,obstacles))
                if (bodyInTheWay.test(hit.id())) return false;
        }
        return true;
    }

    private PhysicsPose doorPose(float degrees) {
        return pose(frame(degrees,frame),panelCenter);
    }

    private PhysicsPose pose(Matrix4 matrix,Vector3 local) {
        center.set(local).mul(matrix);
        matrix.getRotation(rotation,true);
        return new PhysicsPose(center.x,center.y,center.z,rotation.x,rotation.y,rotation.z,rotation.w);
    }

    public void step() {
        previousAngle=angle;
        if (angle==destination) return;
        if (delay>0) {
            delay-=DT;
            return;
        }
        float remaining=Math.abs(destination-angle);
        float speed=Math.min(48,(float)Math.sqrt(2*155*remaining));
        angularSpeed=Math.min(speed,angularSpeed+155*DT);
        float next=angle+Math.copySign(Math.min(remaining,angularSpeed*DT),destination-angle);
        if (remaining<.002f) next=destination;
        var currentPose=doorPose(angle);
        var nextPose=doorPose(next);
        // Sweep every angular increment and test its end pose. The small
        // clearance catches objects before the kinematic panel can push them.
        boolean occupied=world.queries().sweep(clearance,currentPose,nextPose,obstacles)!=null
            || !world.queries().overlap(clearance,nextPose,obstacles).isEmpty();
        if (occupied) {
            blocked=true;
            clearTime=0;
        } else if (blocked) {
            clearTime+=DT;
            if (clearTime>=.14f) blocked=false;
        }
        if (blocked) {
            angularSpeed=0;
            return;
        }
        angle=next;
        world.enqueue(new PhysicsWorld.MoveKinematic(door,nextPose));
    }

    /** Restore the laboratory fixture between independent review scenarios. */
    public void reset() {
        angle=previousAngle=destination=angularSpeed=delay=clearTime=0;
        requestedOpen=blocked=false;
        world.enqueue(new PhysicsWorld.MoveKinematic(door,doorPose(0)));
        present(1);
    }

    public void present(float alpha) {
        visual.panelAngle(driverDoor,previousAngle+(angle-previousAngle)*alpha);
    }

    @Override public void getRenderables(Array<Renderable> out,Pool<Renderable> pool) {
        visual.getRenderables(out,pool);
    }

    @Override public void close() {
        world.remove(door);
        world.remove(chassis);
        visual.close();
    }
}
