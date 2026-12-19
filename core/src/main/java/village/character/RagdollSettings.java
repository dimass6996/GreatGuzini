package village.character;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.badlogic.gdx.utils.JsonWriter;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import village.physics.PhysicsJoint;
import village.physics.PhysicsMaterial;

import java.util.LinkedHashMap;
import java.util.Map;

import static com.badlogic.gdx.math.MathUtils.degreesToRadians;

final class RagdollSettings {
    record Joint(PhysicsJoint.Limit limits,float stiffness,float damping,float maxTorque) {}

    record Muscle(float spring,float damping,float torque,float reaction) {}
    final Map<String,Muscle> muscles=new LinkedHashMap<>();
    final Map<String,Float> tone=new LinkedHashMap<>();

    final Map<String,Float> weights=new LinkedHashMap<>();
    final Map<String,Joint> joints=new LinkedHashMap<>();
    final float baseMass,baseFriction,baseBounce,baseLinear,baseAngular,passiveDrag;
    float mass,torsoBias,friction,bounce,linear,angular,stiffness,strength,muscleDamping,torque,camera,horizon;

    float trunkSupport,balance,walkSpeed,fallThreshold,jumpHeight;
    Gait gait=new Gait();

    static final class Gait {
        float pelvisHeight, support, damping, forceLimit, stepLength, lift, cadence, width, knees, ankles, sway;

        void read(JsonValue data) {
            pelvisHeight=setting(data,"pelvisHeight",.97f,.80f,1.08f);
            support=setting(data,"support",.86f,0,1.4f);
            damping=setting(data,"damping",19,6,36);
            forceLimit=setting(data,"forceLimit",1.58f,.70f,2.4f);
            stepLength=setting(data,"stepLength",.84f,.40f,1.08f);
            lift=setting(data,"lift",.29f,.09f,.43f);
            cadence=setting(data,"cadence",3.25f,1.8f,4.7f);
            width=setting(data,"width",1.08f,.90f,1.40f);
            knees=setting(data,"knees",1, .40f,2);
            ankles=setting(data,"ankles",1.18f,.40f,2);
            sway=setting(data,"sway",1,0,1.7f);
        }

        private static float setting(JsonValue data,String key,float fallback,float min,float max) {
            float value=data==null?fallback:data.getFloat(key,fallback);
            return Float.isFinite(value)?Math.clamp(value,min,max):fallback;
        }

        void save(Path path) throws IOException {
            var out=new StringWriter();
            try (var json=new JsonWriter(out)) {
                json.setOutputType(JsonWriter.OutputType.json);
                json.object().set("pelvisHeight",pelvisHeight).set("support",support).set("damping",damping)
                    .set("forceLimit",forceLimit).set("stepLength",stepLength).set("lift",lift)
                    .set("cadence",cadence).set("width",width).set("knees",knees).set("ankles",ankles).set("sway",sway).pop();
            }
            Files.createDirectories(path.toAbsolutePath().getParent());
            AppearanceFile.store(path,new JsonReader().parse(out.toString()).prettyPrint(JsonWriter.OutputType.json,80)+"\n");
        }
    }

    private final float defaultWalkSpeed,defaultFallThreshold,defaultJumpHeight;

    RagdollSettings(FileHandle resource) {
        var data=new JsonReader().parse(resource);
        var active=data.get("active");
        gait.read(active.get("gait"));
        defaultJumpHeight=active.getFloat("jumpHeight",.71f);
        defaultWalkSpeed=active.getFloat("walkSpeed");
        defaultFallThreshold=active.getFloat("fallThreshold");
        baseMass=data.getFloat("mass");
        baseFriction=data.getFloat("friction");
        baseBounce=data.getFloat("restitution");
        baseLinear=data.getFloat("linearDamping");
        baseAngular=data.getFloat("angularDamping");
        passiveDrag=data.getFloat("passiveJointDamping");
        for (var value:data.get("parts")) weights.put(value.name,value.asFloat());
        for (var value:data.get("muscles")) {
            muscles.put(value.name,new Muscle(value.getFloat("kp"),value.getFloat("kd"),value.getFloat("torque"),
                value.getFloat("reaction")));
            tone.put(value.name,1f);
        }
        for (var value:data.get("joints")) {
            var hinge=value.get("hinge");
            PhysicsJoint.Limit limits;
            if (hinge!=null) {
                limits=new PhysicsJoint.Hinge(hinge.getFloat(0)*degreesToRadians,hinge.getFloat(1)*degreesToRadians);
            } else {
                var cone=value.get("cone");
                limits=new PhysicsJoint.Cone(cone.getFloat(0)*degreesToRadians,cone.getFloat(1)*degreesToRadians,
                    cone.getFloat(2)*degreesToRadians);
            }
            joints.put(value.name,new Joint(limits,value.getFloat("kp"),value.getFloat("kd"),value.getFloat("torque")));
        }
        preset(0);
    }

    void loadGait(Path path) throws IOException {
        var data=new JsonReader().parse(Files.readString(path));
        if (!data.isObject()) throw new IllegalArgumentException("Expected a JSON object");
        var saved=new Gait();
        saved.read(data);
        gait=saved;
    }

    void preset(int index) {
        mass=baseMass; torsoBias=1;
        tone.replaceAll((name,value)->1f);
        trunkSupport=balance=1;
        walkSpeed=defaultWalkSpeed;
        jumpHeight=defaultJumpHeight;
        fallThreshold=defaultFallThreshold;
        friction=baseFriction; bounce=baseBounce; linear=baseLinear; angular=baseAngular;
        stiffness=strength=muscleDamping=torque=1; camera=.55f; horizon=.9f;
        switch (index) {
            case 1 -> { stiffness=.55f; strength=.65f; angular=.51f; }
            case 2 -> { strength=0; angular=.41f; }
            case 3 -> { stiffness=1.48f; strength=1.35f; torque=1.40f; muscleDamping=1.38f; }
            case 4 -> { stiffness=.56f; strength=.55f; muscleDamping=.57f; camera=.76f; horizon=.8f; }
            default -> { }
        }
    }

    PhysicsMaterial material() { return new PhysicsMaterial("character",friction,bounce,.012f,.02f); }
}
