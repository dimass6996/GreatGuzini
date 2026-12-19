package village.character;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import village.controls.TravelFrame;
import village.physics.*;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

final class RagdollTest {
    private static RagdollSettings tuning() {
        return new RagdollSettings(new FileHandle(Path.of(RagdollTest.class.getResource("/character-physics/rig.json").getPath()).toFile()));
    }

    private static void floor(PhysicsWorld world) {
        world.add(new PhysicsBody.Spec(world.nextId(),PhysicsBody.Type.STATIC,new PhysicsShape.Box(100,.6f,100),
            PhysicsPose.at(0,-.30f,0),0,PhysicsMaterial.defaults().get("soil"),CollisionLayer.TERRAIN));
    }

    private static final Map<String,Vector3> REST=Map.ofEntries(
        Map.entry("pelvis",v(0,.43f,-.065f)),Map.entry("spine",v(0,.59f,-.045f)),
        Map.entry("chest",v(0,.76f,-.022f)),Map.entry("head",v(0,1.148f,-.018f)),
        Map.entry("upper_arm",v(.412f,1.027f,-.082f)),Map.entry("forearm",v(.581f,.937f,-.052f)),
        Map.entry("hand",v(.735f,.826f,-.014f)),Map.entry("thigh",v(.229f,.451f,-.072f)),
        Map.entry("shin",v(.232f,.272f,-.039f)),Map.entry("foot",v(.248f,.105f,-.072f)));

    private static Vector3 v(float x,float y,float z) { return new Vector3(x,y,z); }

    private static RagdollRig rig(int profile,RagdollSettings settings) {
        var appearance=CharacterPhysicsLab.example(profile);
        var morph=new CharacterMorph(appearance);
        return new RagdollRig(appearance,name->{
            var joint=REST.get(RagdollRig.group(name));
            return morph.point(joint.x*(name.endsWith(".R")?-1:1),joint.y,joint.z,null,0,new Vector3());
        },null,settings);
    }

    private static Map<String,Matrix4> rest(RagdollRig rig) {
        var pose=new LinkedHashMap<String,Matrix4>();
        for (var part:rig.parts) pose.put(part.bone(),new Matrix4());
        return pose;
    }

    @Test void interpolatedLimbsStayLinkedAndSettleAcrossAllEightProfiles() {
        for (int i=0;i<8;i++) {
            var settings=tuning();
            var rig=rig(i,settings);
            try (var world=new PhysicsWorld(PhysicsConfig.DEFAULT)) {
                floor(world);
                try (var doll=new Ragdoll(world,rig,settings,new Matrix4().translate(0,.6f,0),
                    rest(rig),v(0,0,1.3f),v(.75f,0,.33f))) {
                    assertEquals(15,world.counts().dynamics());
                    assertEquals(14,doll.joints.size());
                    var pelvis=doll.body("pelvis");
                    var expected=v(.75f,0,.33f).crs(pelvis.position(new Vector3()).sub(0,.6f,0)).add(0,0,1.3f);
                    assertTrue(expected.epsilonEquals(pelvis.velocity(new Vector3()),.001f));
                    float max=0;
                    for (int step=0;step<620;step++) {
                        doll.step(null,false,1);
                        world.stepOne();
                        max=Math.max(max,doll.anchorError());
                        assertTrue(doll.center(new Vector3()).y>.04f,"underground profile "+i);
                    }
                    assertTrue(max<.16f,"anchor max "+max+", profile "+i);
                    assertTrue(doll.center(new Vector3()).y<.93f,"did not fall "+i);
                    assertTrue(doll.body("pelvis").velocity(new Vector3()).len()<.20f,"did not settle "+i);
                }
                assertEquals(0,world.counts().dynamics());
                assertEquals(1,world.counts().shapes());
            }
        }
    }

    @Test void separatesNeighboursWhileKeepingOtherCharacterContacts() {
        var settings=tuning();
        var rig=rig(0,settings);
        try (var world=new PhysicsWorld(PhysicsConfig.DEFAULT);
             var a=new Ragdoll(world,rig,settings,new Matrix4().translate(0,.8f,-.9f),rest(rig),v(0,0,2.4f),v(1,0,0));
             var b=new Ragdoll(world,rig,settings,new Matrix4().translate(0,.8f,.9f),rest(rig),v(0,0,-2.4f),v(-1,0,0))) {
            floor(world);
            boolean contact=false;
            for (int i=0;i<100;i++) {
                a.step(null,false,1);
                b.step(null,false,1);
                world.stepOne();
                for (var hit:world.queries().contacts(0,CollisionLayer.CHARACTER.bit())) {
                    contact|=a.owns(hit.body())&&b.owns(hit.surface().id()) || b.owns(hit.body())&&a.owns(hit.surface().id());
                    for (var joint:a.joints) assertFalse(
                        hit.body()==a.id(joint.spec.a())&&hit.surface().id()==a.id(joint.spec.b())
                            ||hit.body()==a.id(joint.spec.b())&&hit.surface().id()==a.id(joint.spec.a()),
                        "adjacent "+joint.spec.bone()+" step "+i+" distance "+hit.surface().distance());
                }
            }
            assertTrue(contact);
        }
    }

    @Test void physicalMotorUsesBoundedTorqueAndResistsAnImpulse() {
        var settings=tuning();
        var rig=rig(0,settings);
        try (var world=new PhysicsWorld(PhysicsConfig.DEFAULT);
             var doll=new Ragdoll(world,rig,settings,new Matrix4().translate(0,.34f,0),rest(rig),new Vector3(),new Vector3())) {
            floor(world);
            var target=rest(rig);
            var shoulder=REST.get("upper_arm");
            target.get("upper_arm.L").translate(shoulder).rotate(Vector3.Z,26).translate(shoulder.cpy().scl(-1));
            target.get("forearm.L").set(target.get("upper_arm.L"));
            target.get("hand.L").set(target.get("upper_arm.L"));
            for (int i=0;i<90;i++) { doll.step(target,true,1);world.stepOne(); }
            var body=doll.body("forearm.L");
            var point=body.position(new Vector3());
            world.impulseAt(body.spec().id(),v(0,0,21),point);
            float maxTorque=0,maxSpeed=0;
            for (int i=0;i<72;i++) {
                doll.step(target,true,1);
                world.stepOne();
                maxTorque=Math.max(maxTorque,doll.motorTorque());
                maxSpeed=Math.max(maxSpeed,body.velocity(new Vector3()).len());
            }
            assertTrue(maxSpeed>1);
            assertTrue(maxTorque>1 && maxTorque<=59);
            assertTrue(doll.anchorError()<.12f);
        }
    }

    @Test void walkAndMouseUseScreenRightForSeveralHeadings() {
        try(var world=new PhysicsWorld(PhysicsConfig.DEFAULT)) {
            floor(world);
            var walk=new CharacterWalk(world,new Vector3());
            for (float yaw:new float[]{0,90,-137}) {
                for (int sign:new int[]{-1,1}) {
                    walk.place(v(0,.04f,0));
                    var forward=new Vector3(Vector3.Z).rotate(Vector3.Y,yaw);
                    var right=forward.cpy().crs(Vector3.Y).nor();
                    for (int i=0;i<30;i++) { walk.tick(0,sign,yaw,false);world.stepOne(); }
                    assertTrue(walk.feet(new Vector3()).dot(right)*sign>1.3);
                    assertTrue(new Vector3(Vector3.Z).rotate(Vector3.Y,TravelFrame.yawAfterMouse(yaw,20,.23f)).dot(right)>.05f);
                }
            }
        }
    }

    @Test void gaitTargetsBendBothKneesAboutTheirHingeAxes() {
        for (int profile:new int[]{0,1,2,5}) {
            var settings=tuning();
            var rig=rig(profile,settings);
            try (var world=new PhysicsWorld(PhysicsConfig.DEFAULT);
                 var doll=new Ragdoll(world,rig,settings,new Matrix4(),rest(rig),new Vector3(),new Vector3())) {
                var gait=new ActiveGait(world,rig,settings,0);
                assertTrue(gait.standHeight()>gait.legLength()*.72f);
                var feet=new ActiveBalance.Foot[]{new ActiveBalance.Foot(doll,"foot.L",0),new ActiveBalance.Foot(doll,"foot.R",0)};
                var goal=rest(rig);
                var pelvis=doll.body("pelvis").position(new Vector3());
                for (var foot:feet) foot.plant.add(0,gait.legLength()*.25f,gait.legLength()*.16f);
                gait.adapt(feet,goal,pelvis,0,0,false);
                for (String side:new String[]{".L",".R"}) {
                    var joint=rig.links.stream().filter(link->link.bone().equals("shin"+side)).findFirst().orElseThrow();
                    var axis=joint.basis().transform(new Vector3(Vector3.Z));
                    var parent=goal.get("thigh"+side).getRotation(new Quaternion(),true);
                    var child=goal.get("shin"+side).getRotation(new Quaternion(),true);
                    var relative=parent.conjugate().mul(child).nor();
                    var twist=new Vector3(relative.x,relative.y,relative.z);
                    assertTrue(twist.len()>.09f);
                    assertTrue(twist.nor().dot(axis)>.999f, "profile "+profile+" "+side);
                    var floorUp=new Vector3(Vector3.Y).rot(goal.get("foot"+side));
                    assertTrue(floorUp.epsilonEquals(Vector3.Y,.0001f));
                }
            }
        }
    }

    @Test void gaitSettingsRoundTripWithoutChangingPhysicsPresets(@TempDir Path directory) throws Exception {
        var settings=tuning();
        settings.gait.pelvisHeight=.91f;
        settings.gait.cadence=3.54f;
        settings.gait.support=.76f;
        settings.gait.ankles=1.44f;
        var file=directory.resolve("locomotion.json");
        settings.gait.save(file);

        var loaded=tuning();
        loaded.loadGait(file);
        loaded.preset(3);
        assertEquals(.91f,loaded.gait.pelvisHeight);
        assertEquals(3.54f,loaded.gait.cadence);
        assertEquals(.76f,loaded.gait.support);
        assertEquals(1.44f,loaded.gait.ankles);
        assertEquals(1.48f,loaded.stiffness);
    }

    @Test void simulationDoesNotDependOnFrameCadence() {
        assertEquals(cadence(30),cadence(60));
        assertEquals(cadence(60),cadence(144));
    }

    private static PhysicsWorld.Snapshot cadence(int fps) {
        var settings=tuning();
        var rig=rig(2,settings);
        try (var world=new PhysicsWorld(PhysicsConfig.DEFAULT);
             var doll=new Ragdoll(world,rig,settings,new Matrix4().translate(0,.58f,0),rest(rig),v(0,0,1.4f),v(.7f,0,.2f))) {
            floor(world);
            for (int i=0;i<fps*3;i++) world.advance(1.0/fps,()->doll.step(null,false,1));
            assertEquals(180,world.tick());
            return world.snapshot();
        }
    }
}
