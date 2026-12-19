package village.vehicle;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import org.junit.jupiter.api.Test;
import village.physics.*;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class VehicleDynamicsTest {
    private static FileHandle resource(String name) {
        return new FileHandle(Path.of(VehicleDynamicsTest.class.getResource("/"+name).getPath()).toFile());
    }

    private static final VehicleDefinition CAR=VehicleDefinition.load(resource("vehicle-lab/vaz2106.json"));
    private static final VehicleDriveSpec DRIVE=VehicleDriveSpec.load(resource("vehicle-physics/vaz2106-drive.json"));
    private static final java.util.Map<String,RoadSurface> ROADS=RoadSurface.load(resource("vehicle-physics/road-surfaces.json"));
    private static final VehicleDynamics.Input GAS=new VehicleDynamics.Input(1,0,false,true);
    private static final VehicleDynamics.Input REVERSE=new VehicleDynamics.Input(-1,0,false,true);
    private static final VehicleDynamics.Input COAST=new VehicleDynamics.Input(0,0,false,true);

    private static VehicleDynamics car(PhysicsWorld world,float x) {
        return new VehicleDynamics(world,CAR,DRIVE,ROADS,PhysicsPose.at(x,.10f,0));
    }

    private static void box(PhysicsWorld world,CollisionLayer layer,String material,
                            float x,float y,float z,float w,float h,float d) {
        world.add(new PhysicsBody.Spec(world.nextId(),PhysicsBody.Type.STATIC,new PhysicsShape.Box(w,h,d),
            PhysicsPose.at(x,y,z),0,PhysicsMaterial.defaults().get(material),layer));
    }

    private static void ground(PhysicsWorld world,String material) {
        box(world,CollisionLayer.TERRAIN,material,0,-.25f,80,240,.5f,400);
    }

    private static void step(PhysicsWorld world,VehicleDynamics vehicle,int ticks,VehicleDynamics.Input input) {
        for (int i=0;i<ticks;i++) {
            vehicle.tick(input);
            world.stepOne();
        }
    }

    @Test void thrownCardboardBoxCanCrossWheelPath() {
        var carton=new PhysicsMaterial("cardboard",.62f,.06f,0,0);
        for (boolean large:new boolean[]{false,true}) {
            float mass=large?9.5f:2.9f;
            var size=large?new PhysicsShape.Box(1.04f,.43f,.365f):new PhysicsShape.Box(.39f,.27f,.325f);
            for (float height:new float[]{.15f,.27f,.40f,.60f,.84f}) {
                for (float offset:new float[]{-.26f,-.11f,0,.10f,.23f}) {
                    try (var world=new PhysicsWorld(PhysicsConfig.DEFAULT)) {
                        ground(world,"asphalt");
                        var vehicle=car(world,0);
                        step(world,vehicle,115,VehicleDynamics.Input.PARKED);
                        var wheel=vehicle.wheels().stream().filter(w->w.definition.center().x()>0 && w.front).findFirst().orElseThrow();
                        float z=wheel.contact.z+offset;
                        var box=world.add(new PhysicsBody.Spec(world.nextId(),PhysicsBody.Type.DYNAMIC,size,
                            PhysicsPose.at(1.60f,height,z),mass,carton,CollisionLayer.ITEM,CollisionLayer.ITEM.mask(),.08f));
                        world.damping(box.spec().id(),.10f,.22f);
                        world.impulseAt(box.spec().id(),new Vector3(-Math.min(25,mass*5.2f),mass*.38f,0),box.position(new Vector3()));
                        for (int tick=0;tick<150;tick++) {
                            step(world,vehicle,1,VehicleDynamics.Input.PARKED);
                            assertTrue(Float.isFinite(vehicle.body().position(new Vector3()).len2()),
                                "chassis after "+size+" at "+height+"/"+offset+" tick "+tick);
                            assertTrue(Float.isFinite(box.position(new Vector3()).len2()),
                                "box after "+size+" at "+height+"/"+offset+" tick "+tick);
                            float boxSpeed=box.velocity(new Vector3()).len();
                            assertTrue(boxSpeed<10,
                                "wheel accelerated "+size+" at "+height+"/"+offset+" tick "+tick+" to "+boxSpeed+" m/s");
                        }
                    }
                }
            }
        }
    }

    @Test void rightPositiveSteeringUsesDriverFrameInBothGears() {
        for (float yaw : new float[]{0,110,-145}) {
            for (float side : new float[]{-1,1}) {
                for (float pedal : new float[]{-1,1}) {
                    try (var world=new PhysicsWorld(PhysicsConfig.DEFAULT)) {
                        box(world,CollisionLayer.TERRAIN,"asphalt",0,-.25f,0,180,.50f,180);
                        var rotation=new com.badlogic.gdx.math.Quaternion().setFromAxis(Vector3.Y,yaw);
                        var car=new VehicleDynamics(world,CAR,DRIVE,ROADS,
                            new PhysicsPose(0,.1f,0,rotation.x,rotation.y,rotation.z,rotation.w));
                        step(world,car,90,VehicleDynamics.Input.PARKED);
                        var initial=car.physicsTransform(new Matrix4()).getTranslation(new Vector3());
                        var right=new Vector3(-1,0,0).rotate(Vector3.Y,yaw);
                        step(world,car,170,new VehicleDynamics.Input(pedal,side*.54f,false,true));
                        var model=car.physicsTransform(new Matrix4());
                        var heading=new Vector3(Vector3.Z).rot(model);
                        var displacement=model.getTranslation(new Vector3()).sub(initial);
                        assertTrue(car.signedSpeed()*pedal>1,"signed speed "+car.signedSpeed());
                        assertTrue(displacement.dot(right)*side>.15f,"driver-side path "+displacement+" / "+yaw);
                        assertTrue(heading.dot(right)*side*pedal>.12f,"heading "+heading+" / "+yaw);
                        assertTrue(car.wheels().stream().filter(w->w.front)
                            .allMatch(w->w.steer*side<0),"physical steer sign");
                        assertTrue(village.controls.TravelFrame.steeringWheelRotation(car.steer(1))*side>0);
                    }
                }
            }
        }
    }

    @Test void rearDriveShiftsCoastsAndBrakesBeforeReversing() {
        try(var world=new PhysicsWorld(PhysicsConfig.DEFAULT)) {
            ground(world,"asphalt");
            var car=car(world,0);
            step(world,car,120,VehicleDynamics.Input.PARKED);
            assertEquals(4,car.wheels().stream().filter(w->w.grounded).count());
            step(world,car,360,GAS);
            assertTrue(car.signedSpeed()>12,"speed "+car.signedSpeed());
            assertTrue(car.gear()>=2,"gear "+car.gear());
            assertTrue(car.wheels().stream().filter(w->w.front).allMatch(w->w.torque==0));
            assertTrue(car.wheels().stream().filter(w->!w.front).allMatch(w->w.torque>0));
            float speed=car.signedSpeed();
            step(world,car,30,COAST);
            assertTrue(car.signedSpeed()>speed*.82 && car.signedSpeed()<speed,"coast "+car.signedSpeed());
            step(world,car,5,REVERSE);
            assertTrue(car.brake()>0 && car.gear()>0);
            step(world,car,280,REVERSE);
            assertTrue(car.signedSpeed()<-1 && car.gear()==-1,"reverse "+car.signedSpeed()+" gear "+car.gear());
        }
    }

    @Test void mixedContactMaterialsAndCargoAffectIndividualWheels() {
        try(var world=new PhysicsWorld(PhysicsConfig.DEFAULT)) {
            box(world,CollisionLayer.TERRAIN,"asphalt",-10,-.25f,0,20,.50f,80);
            box(world,CollisionLayer.TERRAIN,"grass",10,-.25f,0,20,.50f,80);
            var car=car(world,0);
            step(world,car,140,VehicleDynamics.Input.PARKED);
            assertEquals(2,car.wheels().stream().filter(w->w.surface!=null && w.surface.id().equals("grass")).count());
            float front=car.frontDistribution();
            float rearLength=car.wheels().stream().filter(w->!w.front).findFirst().orElseThrow().length;
            assertTrue(car.load(List.of(CAR.seats().getFirst()),300,new Vector3(.31f,.68f,-1.8f)));
            step(world,car,140,VehicleDynamics.Input.PARKED);
            assertEquals(1475,car.mass());
            assertTrue(car.frontDistribution()<front-.10f);
            var rear=car.wheels().stream().filter(w->!w.front).toList();
            assertTrue(rear.getFirst().length<rearLength-.03f);
            assertNotEquals(rear.getFirst().length,rear.getLast().length,.006f);
            assertTrue(car.body().velocity(new Vector3()).len()<.05f);
        }
    }

    @Test void airborneWheelsExtendAndReconnectWithoutGainingStationaryEnergy() {
        try(var world=new PhysicsWorld(PhysicsConfig.DEFAULT)) {
            ground(world,"asphalt");
            var car=new VehicleDynamics(world,CAR,DRIVE,ROADS,PhysicsPose.at(0,3.8f,0));
            step(world,car,10,VehicleDynamics.Input.PARKED);
            assertTrue(car.wheels().stream().noneMatch(w->w.grounded));
            assertEquals(DRIVE.suspension().rest()+DRIVE.suspension().droop(),car.wheels().getFirst().length,.002f);
            step(world,car,220,VehicleDynamics.Input.PARKED);
            assertEquals(4,car.wheels().stream().filter(w->w.grounded).count());
            assertTrue(car.body().velocity(new Vector3()).len()<.06f);
            assertTrue(car.body().angularVelocity(new Vector3()).len()<.06f);
        }
    }

    @Test void chassisHitsThinWallWithoutTunnelling() {
        try(var world=new PhysicsWorld(PhysicsConfig.DEFAULT)) {
            ground(world,"asphalt");
            box(world,CollisionLayer.STRUCTURE,"stone",0,1.3f,56,8,2.60f,.16f);
            var car=car(world,0);
            step(world,car,110,VehicleDynamics.Input.PARKED);
            step(world,car,480,GAS);
            assertTrue(car.body().position(new Vector3()).z<55,"end "+car.body().position(new Vector3()));
            assertTrue(car.body().position(new Vector3()).z>44);
            assertTrue(car.guardHits()>0 || !world.queries().contacts(car.id(),CollisionLayer.STRUCTURE.bit()).isEmpty());
        }
    }

    @Test void fixedTickDoesNotDependOnRenderCadence() {
        assertEquals(runAt(30),runAt(120),.001f);
    }

    @Test void handbrakeLocksRearWheelsAndLeavesFrontsSteering() {
        try(var world=new PhysicsWorld(PhysicsConfig.DEFAULT)) {
            ground(world,"asphalt");
            var car=car(world,0);
            step(world,car,120,VehicleDynamics.Input.PARKED);
            step(world,car,305,GAS);
            float initial=car.signedSpeed();
            step(world,car,22,new VehicleDynamics.Input(0,.84f,true,true));
            assertTrue(car.wheels().stream().filter(w->!w.front).anyMatch(w->w.locked));
            assertTrue(car.wheels().stream().filter(w->w.front).allMatch(w->!w.locked && Math.abs(w.steer)>3));
            assertTrue(car.signedSpeed()<initial);
        }
    }

    @Test void blockedDriverExitUsesTheOtherSideAndRejectsExitAtSpeed() {
        try(var world=new PhysicsWorld(PhysicsConfig.DEFAULT)) {
            ground(world,"asphalt");
            var car=car(world,0);
            step(world,car,130,VehicleDynamics.Input.PARKED);
            int wall=world.nextId();
            world.add(new PhysicsBody.Spec(wall,PhysicsBody.Type.STATIC,new PhysicsShape.Box(.80f,2.4f,3.8f),
                PhysicsPose.at(1.59f,1.2f,0),0,PhysicsMaterial.defaults().get("stone"),CollisionLayer.STRUCTURE));
            var exit=VehicleAccess.exit(world,car,CAR.seats(),0,new boolean[]{true,false,false,false});
            assertNotNull(exit);
            assertTrue(exit.feet().x<0,"exit "+exit.feet());
            world.remove(wall);
            step(world,car,120,GAS);
            assertNull(VehicleAccess.exit(world,car,CAR.seats(),0,new boolean[]{true,false,false,false}));
        }
    }

    @Test void rotatedChassisCanComeToRestOnItsRoof() {
        try(var world=new PhysicsWorld(PhysicsConfig.DEFAULT)) {
            ground(world,"asphalt");
            var car=new VehicleDynamics(world,CAR,DRIVE,ROADS,PhysicsPose.rotated(0,3.7f,0,Vector3.Z,169));
            step(world,car,290,VehicleDynamics.Input.PARKED);
            var up=Vector3.Y.cpy().rot(car.physicsTransform(new Matrix4()));
            assertTrue(up.y<-.65f);
            assertTrue(car.wheels().stream().noneMatch(w->w.grounded));
            assertFalse(world.queries().contacts(car.id(),CollisionLayer.TERRAIN.bit()).isEmpty());
            assertTrue(car.body().velocity(new Vector3()).len()<.20f);
        }
    }

    @Test void creepConvergesToWalkingSpeedAndWheelspinDoesNotSelectTopGear() {
        try(var world=new PhysicsWorld(PhysicsConfig.DEFAULT)) {
            ground(world,"mud");
            var car=car(world,0);
            step(world,car,110,VehicleDynamics.Input.PARKED);
            step(world,car,360,new VehicleDynamics.Input(1,0,false,true,true));
            assertTrue(car.signedSpeed()>1 && car.signedSpeed()<DRIVE.power().creepSpeed()+.4f);
            assertEquals(1,car.gear());
        }
    }

    private static float runAt(int fps) {
        try(var world=new PhysicsWorld(PhysicsConfig.DEFAULT)) {
            ground(world,"asphalt");
            var car=car(world,0);
            for (int i=0;i<fps*5;i++) {
                world.advance(1.0/fps,()->car.tick(world.tick()<90?VehicleDynamics.Input.PARKED:GAS));
            }
            return car.transform(1,new Matrix4()).getTranslation(new Vector3()).z;
        }
    }
}
