package village.interaction;

import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import org.junit.jupiter.api.Test;
import village.physics.*;

import static org.junit.jupiter.api.Assertions.*;

final class PhysicalHoldTest {
    @Test void boundedForceMovesDynamicBodyAndReleasesAfterSustainedOverreach() {
        try (var world = new PhysicsWorld(PhysicsConfig.DEFAULT)) {
            int id = world.nextId();
            world.add(new PhysicsBody.Spec(id, PhysicsBody.Type.DYNAMIC, new PhysicsShape.Box(.2f,.2f,.2f),
                PhysicsPose.at(0, 1, 0), 2, PhysicsMaterial.defaults().get("wood"), CollisionLayer.ITEM));
            var hold = new PhysicalHold(world, id, 100, 25, 2, .2f);
            var target = new Vector3(.3f, 1, 0);
            for (int i = 0; i < 120; i++) {
                hold.step(target, new Quaternion(), Vector3.Zero, 1f/60);
                assertTrue(hold.force() <= 100.001f);
                world.stepOne();
            }
            assertTrue(world.body(id).position(new Vector3()).dst(target) < .08f);
            target.set(10, 1, 0);
            for (int i = 0; i < 20; i++) {
                hold.step(target, new Quaternion(), Vector3.Zero, 1f/60);
                world.stepOne();
            }
            assertFalse(hold.attached());
            assertEquals(0, hold.force());
        }
    }

    @Test void heldItemStopsAtWallAndDisengagesUnderSustainedLoad() {
        try (var world=new PhysicsWorld(PhysicsConfig.DEFAULT)) {
            var wood=PhysicsMaterial.defaults().get("wood");
            world.add(new PhysicsBody.Spec(world.nextId(),PhysicsBody.Type.STATIC,new PhysicsShape.Box(.06f,4,4),
                PhysicsPose.at(.4f,1,0),0,wood,CollisionLayer.STRUCTURE));
            int id=world.nextId();
            var body=world.add(new PhysicsBody.Spec(id,PhysicsBody.Type.DYNAMIC,new PhysicsShape.Box(.2f,.2f,.2f),
                PhysicsPose.at(0,1,0),2,wood,CollisionLayer.ITEM,CollisionLayer.ITEM.mask(),.04f));
            var hold=new PhysicalHold(world,id,145,24,1,.25f);
            var position=new Vector3();
            var target=new Vector3(.94f,1,0);
            var rotation=new Quaternion();
            for (int i=0;i<80;i++) {
                hold.step(target,rotation,Vector3.Zero,1f/60);
                world.stepOne();
                assertTrue(body.position(position).x<.34f,"wall blocks dynamic body");
            }
            assertTrue(hold.attached(),"moderate distortion remains held");
            target.x=2;
            for (int i=0;i<24;i++) {
                hold.step(target,rotation,Vector3.Zero,1f/60);
                world.stepOne();
            }
            assertFalse(hold.attached());
        }
    }

    @Test void thrownOffsetConvexBodyCannotCrossThinWallInOneTick() throws Exception {
        try (var world=new PhysicsWorld(PhysicsConfig.DEFAULT);
             var stream=java.util.Objects.requireNonNull(getClass().getResourceAsStream("/physical-hands/items.json"));
             var reader=new java.io.InputStreamReader(stream,java.nio.charset.StandardCharsets.UTF_8)) {
            var hammer=PhysicalItemDefinition.load(reader).get("hammer");
            assertInstanceOf(PhysicsShape.Hull.class,hammer.bodyShape());
            world.add(new PhysicsBody.Spec(world.nextId(),PhysicsBody.Type.STATIC,new PhysicsShape.Box(3,3,.035f),
                PhysicsPose.at(0,1,.30f),0,hammer.material(),CollisionLayer.STRUCTURE));
            int id=world.nextId();
            var body=world.add(new PhysicsBody.Spec(id,PhysicsBody.Type.DYNAMIC,hammer.bodyShape(),
                PhysicsPose.at(0,1,0),hammer.mass(),hammer.material(),CollisionLayer.ITEM,CollisionLayer.ITEM.mask(),.02f));
            world.impulseAt(id,new Vector3(0,0,hammer.mass()*20),new Vector3(0,1,0));
            var position=new Vector3();
            for (int i=0;i<10;i++) {
                world.stepOne();
                assertTrue(body.position(position).z<.30f,"CCD keeps the item on the approach side");
            }
        }
    }
}
