package village.vehicle;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import org.junit.jupiter.api.Test;
import village.interaction.PhysicalItemDefinition;
import village.physics.*;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

final class VehicleCargoTest {
    @Test void measuresWorldBodiesInRotatedVehicleCoordinates() {
        try (var world=new PhysicsWorld(PhysicsConfig.DEFAULT)) {
            var pose=new Matrix4().translate(8,2,-4).rotate(Vector3.Y,90);
            var bounds=new VehicleDefinition.Bounds(new VehicleDefinition.Point(-1,0,-1),
                new VehicleDefinition.Point(1,1,1));
            add(world,new Vector3(.4f,.5f,-.2f).mul(pose),2,CollisionLayer.ITEM);
            add(world,new Vector3(-.2f,.5f,.4f).mul(pose),4,CollisionLayer.ITEM);
            add(world,new Vector3(1.2f,.5f,0).mul(pose),7,CollisionLayer.ITEM);
            add(world,new Vector3(0,.5f,0).mul(pose),10,CollisionLayer.VEHICLE);
            var summary=VehicleCargo.measure(world,pose,bounds);
            assertEquals(2,summary.count());
            assertEquals(6,summary.mass(),.001f);
            assertEquals(0,summary.center().x,.001f);
            assertEquals(.5f,summary.center().y,.001f);
            assertEquals(.2f,summary.center().z,.001f);
        }
    }

    @Test void smallBoxDropsThroughOpeningAndContactsAllFourBootWalls() throws Exception {
        var car=VehicleDefinition.load(resource("vehicle-lab/vaz2106.json"));
        var drive=VehicleDriveSpec.load(resource("vehicle-physics/vaz2106-drive.json"));
        var roads=RoadSurface.load(resource("vehicle-physics/road-surfaces.json"));
        PhysicalItemDefinition item;
        try (var reader=resource("physical-hands/items.json").reader("UTF-8")) {
            item=PhysicalItemDefinition.load(reader).get("small-box");
        }
        try (var world=new PhysicsWorld(PhysicsConfig.DEFAULT)) {
            world.add(new PhysicsBody.Spec(world.nextId(),PhysicsBody.Type.STATIC,new PhysicsShape.Box(40,.5f,40),
                PhysicsPose.at(0,-.25f,0),0,PhysicsMaterial.defaults().get("asphalt"),CollisionLayer.TERRAIN));
            var vehicle=new VehicleDynamics(world,car,drive,roads,PhysicsPose.rotated(3,.1f,-4,Vector3.Y,57));
            for (int tick=0;tick<120;tick++) step(world,vehicle);

            var bootFloor=car.colliders().stream().filter(collider->collider.id().equals("boot-floor")).findFirst().orElseThrow();
            float boxCenterY=bootFloor.center().y()+.5f*(bootFloor.size().y()+item.dimensions().y);
            var frame=new Matrix4();
            var position=new Vector3();
            for (var direction:new Vector3[]{Vector3.X,Vector3.X.cpy().scl(-1),Vector3.Z,Vector3.Z.cpy().scl(-1)}) {
                vehicle.physicsTransform(frame);
                position.set(0,1.45f,bootFloor.center().z()).mul(frame);
                var rotation=frame.getRotation(new Quaternion(),true);
                var spawn=new PhysicsPose(position.x,position.y,position.z,rotation.x,rotation.y,rotation.z,rotation.w);
                int id=world.nextId();
                var box=world.add(new PhysicsBody.Spec(id,PhysicsBody.Type.DYNAMIC,item.bodyShape(),spawn,
                    item.mass(),item.material(),CollisionLayer.ITEM));
                for (int tick=0;tick<90;tick++) step(world,vehicle);

                vehicle.physicsTransform(frame);
                assertEquals(boxCenterY,box.position(position).mul(frame.inv()).y,.02f,"box rests on the boot floor");
                assertEquals(1,VehicleCargo.measure(world,vehicle.physicsTransform(frame),car.cargo()).count());

                var push=direction.cpy().rot(frame).scl(18);
                for (int tick=0;tick<90;tick++) {
                    world.forceAt(id,push,box.position(position));
                    step(world,vehicle);
                }
                var inward=push.cpy().nor().scl(-1);
                assertTrue(world.queries().contacts(id,CollisionLayer.VEHICLE.bit()).stream()
                    .anyMatch(contact->contact.surface().id()==vehicle.id() && contact.surface().normal().dot(inward)>.9f),
                    "box contacts the boot wall in direction "+direction);
                world.remove(id);
            }
        }
    }

    private static FileHandle resource(String name) throws Exception {
        return new FileHandle(Path.of(VehicleCargoTest.class.getResource("/"+name).toURI()).toFile());
    }

    private static void step(PhysicsWorld world,VehicleDynamics vehicle) {
        vehicle.tick(VehicleDynamics.Input.PARKED);
        world.stepOne();
    }

    private static void add(PhysicsWorld world,Vector3 position,float mass,CollisionLayer layer) {
        world.add(new PhysicsBody.Spec(world.nextId(),PhysicsBody.Type.DYNAMIC,new PhysicsShape.Box(.1f,.1f,.1f),
            PhysicsPose.at(position.x,position.y,position.z),mass,PhysicsMaterial.defaults().get("wood"),layer));
    }
}
