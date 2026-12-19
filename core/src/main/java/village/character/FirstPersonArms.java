package village.character;

import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import village.physics.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/** Builds a color-pass palette from the final hybrid pose. Interaction and physics use their original palettes. */
final class FirstPersonArms {
    private static final PhysicsShape.Sphere WRIST=new PhysicsShape.Sphere(.052f);
    private record Arm(String clavicle,String upper,String lower,String wrist,Vector3 pivot,Vector3 shoulder,Vector3 elbow,Vector3 hand,
                       float upperLength,float lowerLength,float side) {
        Arm(Function<String,Vector3> rest,String suffix,float side) {
            this("clavicle"+suffix,"upper_arm"+suffix,"forearm"+suffix,"hand"+suffix,
                rest.apply("clavicle"+suffix),
                rest.apply("upper_arm"+suffix),rest.apply("forearm"+suffix),rest.apply("hand"+suffix),
                rest.apply("upper_arm"+suffix).dst(rest.apply("forearm"+suffix)),
                rest.apply("forearm"+suffix).dst(rest.apply("hand"+suffix)),side);
        }
    }

    private final Arm[] arms;
    private final float lift,shoulderSwing;
    private final Vector3 collar=new Vector3(),armAxis=new Vector3(0,1,-.28f).nor(),upperAxis=new Vector3();
    private final Matrix4 swingTransform=new Matrix4();
    private final TwoBoneIk ik=new TwoBoneIk();
    private final PhysicsWorld world;
    private final Map<String, Matrix4> local=new LinkedHashMap<>();
    private final Map<String, Matrix4> corrected=new LinkedHashMap<>();
    private final Quaternion rotation=new Quaternion(),bend=new Quaternion();
    private final Vector3 shoulder=new Vector3(),elbow=new Vector3(),wrist=new Vector3(),target=new Vector3();
    private final Vector3 solvedElbow=new Vector3(),solvedWrist=new Vector3(),pole=new Vector3();
    private final Vector3 originalAxis=new Vector3(),newAxis=new Vector3(),from=new Vector3(),to=new Vector3();
    private float walk,run,air,landing,lead;

    FirstPersonArms(PhysicsWorld world,Function<String,Vector3> rest,float eyeHeight) {
        this.world=world;
        arms=new Arm[]{new Arm(rest,".L",1),new Arm(rest,".R",-1)};
        var arm=arms[0];
        float ratio=(eyeHeight-arm.shoulder.y)/(arm.upperLength+arm.lowerLength);
        lift=Math.clamp((ratio-1.10f)*.7f,-.11f,.24f);
        shoulderSwing=Math.clamp(15+(ratio-1.10f)*40+Math.max(0,.37f-arm.upperLength-arm.lowerLength)*100,13,38);
    }

    Map<String, Matrix4> pose(Map<String, Matrix4> base,Matrix4 root,PerspectiveCamera view,int walker,
                              float speed,float phase,float running,ActiveAnimation.Motion motion,float impact,float dt) {
        return pose(base,root,view,walker,speed,phase,running,motion,impact,dt,side->false);
    }

    Map<String, Matrix4> pose(Map<String, Matrix4> base,Matrix4 root,PerspectiveCamera view,int walker,
                              float speed,float phase,float running,ActiveAnimation.Motion motion,float impact,float dt,java.util.function.Predicate<String> occupied) {
        float response=1-(float)Math.exp(-11*dt);
        boolean airborne=motion==ActiveAnimation.Motion.JUMP || motion==ActiveAnimation.Motion.FALLING;

        walk=approach(walk,airborne?0:Math.clamp((speed-.17f)/1.30f,0,1),response);
        run=approach(run,running,response);
        air=approach(air,airborne?1:0,response);
        landing=approach(landing,motion==ActiveAnimation.Motion.LANDING?.60f:0,response);
        lead=approach(lead,Math.clamp((speed-2)*.025f,-.04f,.05f),response*.65f);
        // Keep the source pose visible through the additive layer, especially during impacts.
        float stability=1-Math.clamp(impact*1.35f,0,.92f);
        float pitch=(float)Math.toDegrees(Math.asin(Math.clamp(view.direction.y,-1,1)));
        float down=HybridFeet.smooth((-pitch-24)/42);
        if (Math.max(Math.max(walk,air),Math.max(landing,down))<.002f) return base;
        local.putAll(base);
        for (int i=0;i<arms.length;i++) {
            if (occupied.test(i==0?".L":".R")) continue;
            // The arm moves forward opposite its own foot. A rounded peak leaves
            // most of the stride in the original relaxed authored pose.
            float swing=(float)Math.sin((phase+(i==0?0:.5f))*Math.PI*2);
            float peak=HybridFeet.smooth((swing+.60f)/1.56f);
            float balance=Math.max(air*.84f,landing*.67f);
            float forward=Math.max(walk*peak,balance);
            float blend=approach(forward,.62f+.25f*walk*peak,down)*stability;
            if (blend<.002f) continue;
            solve(arms[i],base,root,walker,blend,peak,down);
        }
        return local;
    }

    private void solve(Arm a,Map<String, Matrix4> base,Matrix4 root,int walker,float amount,float swing,float down) {
        shoulder.set(a.shoulder).mul(base.get(a.upper));
        elbow.set(a.elbow).mul(base.get(a.lower));
        wrist.set(a.hand).mul(base.get(a.wrist));
        upperAxis.set(elbow).sub(shoulder);
        // Short reach is helped by the clavicle rotating around the chest.
        // Rotate the shoulder along the same arc, never scale the arm bones.
        if (shoulderSwing>0) {
            collar.set(a.pivot).mul(base.get(a.clavicle));
            swingTransform.set(collar,rotation.setFromAxis(armAxis,-a.side*shoulderSwing*amount))
                .translate(-collar.x,-collar.y,-collar.z);
            shoulder.mul(swingTransform);
        }
        float reach=a.upperLength+a.lowerLength;
        float height=.56f+lift+.13f*run+.18f*air+lead;
        // Bring the wrist above the belly during the forward half of the step
        // while the elbow stays outside the shirt and keeps its anatomical length.
        float inward=(.16f+.13f*run+.32f*Math.max(0,lift))*swing-.04f*air;
        target.set(-a.side*approach(inward,-.32f,down),approach(height,-.86f,down),1).nor()
            .scl(reach*(.97f-.09f*run)).add(shoulder);
        target.lerp(wrist,1-amount);
        pole.set(upperAxis).nor().lerp(newAxis.set(a.side*(.68f+.22f*run),-1,.12f),amount);
        ik.solve(shoulder,target,pole,a.upperLength,a.lowerLength,solvedElbow,solvedWrist);

        var filter=new PhysicsQueries.Filter(CollisionLayer.SOLID,walker);
        from.set(wrist).mul(root);
        to.set(solvedWrist).mul(root);
        if (!from.epsilonEquals(to,.006f)) {
            var hit=world.queries().sweep(WRIST,at(from),at(to),filter);
            if (hit!=null) {
                float fraction=Math.clamp((hit.distance()-.027f)/from.dst(to),0,1);
                if (fraction<.09f) return;
                target.set(wrist).lerp(solvedWrist,fraction);
                ik.solve(shoulder,target,pole,a.upperLength,a.lowerLength,solvedElbow,solvedWrist);
            }
        }
        if (shoulderSwing>0) local.put(a.clavicle,corrected.computeIfAbsent(a.clavicle,key->new Matrix4())
            .set(swingTransform).mul(base.get(a.clavicle)));
        put(a.upper,a.shoulder,shoulder,solvedElbow,base,upperAxis);
        put(a.lower,a.elbow,solvedElbow,solvedWrist,base,originalAxis.set(wrist).sub(elbow));
        var wristRotation=local.get(a.lower).getRotation(rotation,true)
            .mul(base.get(a.lower).getRotation(bend,true).conjugate())
            .mul(base.get(a.wrist).getRotation(bend,true));
        // Relax the wrist on tightly folded, short forearms.
        float flex=Math.clamp((.36f-reach)*260,0,27)*amount;
        if (flex>0) wristRotation.mulLeft(bend.setFromAxis(Vector3.X,flex));
        apply(a.wrist,a.hand,solvedWrist,wristRotation);
    }

    private void put(String bone,Vector3 bind,Vector3 origin,Vector3 destination,Map<String,Matrix4> base,Vector3 source) {
        newAxis.set(destination).sub(origin).nor();
        bend.setFromCross(source.nor(),newAxis).mul(base.get(bone).getRotation(rotation,true));
        apply(bone,bind,origin,bend);
    }

    private void apply(String bone,Vector3 bind,Vector3 origin,Quaternion turn) {
        local.put(bone,corrected.computeIfAbsent(bone,name->new Matrix4()).set(origin,turn).translate(-bind.x,-bind.y,-bind.z));
    }

    private static float approach(float a,float b,float blend) { return a+(b-a)*blend; }
    private static PhysicsPose at(Vector3 p) { return PhysicsPose.at(p.x,p.y,p.z); }
}
