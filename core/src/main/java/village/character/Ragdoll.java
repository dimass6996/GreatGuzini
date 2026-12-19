package village.character;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import village.physics.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.badlogic.gdx.math.MathUtils.degreesToRadians;

/** Dynamic articulated body. No rendering, input or animation clock is owned here. */
final class Ragdoll implements AutoCloseable {
    static final class Joint {
        final RagdollRig.Link spec;
        final PhysicsJoint constraint;
        final Matrix4 inParent,inChild;
        final String group;
        float error,torque,inertiaScale=1,effectiveInertia,activation;
        Joint(RagdollRig.Link spec,PhysicsJoint constraint,Matrix4 inParent,Matrix4 inChild) {
            group=RagdollRig.group(spec.bone());
            this.spec=spec;this.constraint=constraint;this.inParent=inParent;this.inChild=inChild;
        }
    }

    private final PhysicsWorld world;
    final RagdollRig rig;
    private final RagdollSettings tuning;
    final List<Joint> joints=new ArrayList<>(14);
    final PhysicsBody[] bodies;
    private final Matrix4[] inverseBind;
    private final Quaternion[] targets,pose;
    private final float[] masses;
    private final Map<String,Matrix4> palette=new LinkedHashMap<>();
    private final Matrix4 temp=new Matrix4(),sample=new Matrix4();
    private final Quaternion parentQ=new Quaternion(),delta=new Quaternion();
    private final Vector3 vector=new Vector3(),relative=new Vector3(),effort=new Vector3();
    private float tension;
    private final Quaternion headTarget=new Quaternion();
    private ActiveAnimation.Motion action=ActiveAnimation.Motion.IDLE;
    private boolean activeMuscles,reach;
    private int swing=-1;

    void activeTargets(Quaternion look,ActiveAnimation.Motion motion,int swing,boolean reach) {
        headTarget.set(look);
        action=motion;
        this.swing=swing;
        this.reach=reach;
    }
    private boolean closed,activeFeet;
    private final boolean anchored;

    Ragdoll(PhysicsWorld world,RagdollRig rig,RagdollSettings tuning,Matrix4 root,Map<String,Matrix4> animated,
            Vector3 linear,Vector3 angular) {
        this(world,rig,tuning,root,animated,linear,angular,false);
    }

    Ragdoll(PhysicsWorld world,RagdollRig rig,RagdollSettings tuning,Matrix4 root,Map<String,Matrix4> animated,
            Vector3 linear,Vector3 angular,boolean anchored) {
        this.rig=rig;
        this.world=world;
        this.anchored=anchored;
        this.tuning=tuning;
        int count=rig.parts.size();
        bodies=new PhysicsBody[count];
        inverseBind=new Matrix4[count];
        targets=new Quaternion[count];
        pose=new Quaternion[count];
        masses=new float[count];
        computeMasses();
        var material=tuning.material();
        try {
            for (int i=0;i<count;i++) {
                var part=rig.parts.get(i);
                inverseBind[i]=part.bind().cpy().inv();
                targets[i]=new Quaternion();
                pose[i]=new Quaternion();
                palette.put(part.bone(),new Matrix4());
                temp.set(root).mul(animated.get(part.bone())).mul(part.bind());
                // Bullet 2.87 predictive CCD does not consult the linked-body ignore list.
                // Keep discrete contacts for the articulation so neighbours cannot block its own integration.
                if (anchored && i==0) {
                    bodies[i]=world.add(new PhysicsBody.Spec(world.nextId(),PhysicsBody.Type.KINEMATIC,part.shape(),
                        physicsPose(temp),0,material,CollisionLayer.SENSOR,0,0));
                    continue;
                }
                var layer=anchored?CollisionLayer.CHARACTER_REACTION:CollisionLayer.CHARACTER;
                bodies[i]=world.add(new PhysicsBody.Spec(world.nextId(),PhysicsBody.Type.DYNAMIC,part.shape(),
                    physicsPose(temp),masses[i],material,layer,layer.mask(),0));
                world.damping(id(i),tuning.linear,tuning.angular);
                var fromRoot=temp.getTranslation(new Vector3()).sub(root.getTranslation(new Vector3()));
                world.velocity(id(i),fromRoot.crs(angular).scl(-1).add(linear),angular);
            }
            rig.followers.forEach((name,parent)->palette.put(name,palette.get(parent)));
            for (var link:rig.links) addJoint(link,root,animated);
            if (!anchored) for (String side:List.of(".L",".R")) {
                // Hip shell and shins are separated by a very short thigh. Their proxies may
                // meet at rest under extreme morphs. Keep opposite legs and all hands collidable.
                ignore("pelvis","shin"+side);
                ignore("chest","thigh"+side);
                ignore("head","upper_arm"+side);
            }
            updateInertia();
            copyTargets(animated);
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    static PhysicsPose physicsPose(Matrix4 transform) {
        var p=transform.getTranslation(new Vector3());
        var q=transform.getRotation(new Quaternion(),true).nor();
        return new PhysicsPose(p.x,p.y,p.z,q.x,q.y,q.z,q.w);
    }

    private void ignore(String a,String b) { world.ignorePair(body(a).spec().id(),body(b).spec().id()); }

    private void addJoint(RagdollRig.Link link,Matrix4 root,Map<String,Matrix4> animated) {
        var a=rig.parts.get(link.a());
        var b=rig.parts.get(link.b());
        // Construct both anchors from the same world pivot, including the arm-clearance correction.
        // Frame B uses its own bind orientation so the angular limits are relative to the authored rest pose.
        var pivot=link.pivot().cpy().mul(animated.get(b.bone())).mul(root);
        var qA=temp.set(root).mul(animated.get(a.bone())).getRotation(new Quaternion(),true).mul(link.basis());
        var qB=temp.set(root).mul(animated.get(b.bone())).getRotation(new Quaternion(),true).mul(link.basis());
        var frameA=bodies[link.a()].transform(temp).inv().mul(sample.set(pivot,qA.cpy())).cpy();
        var frameB=bodies[link.b()].transform(temp).inv().mul(sample.set(pivot,qB.cpy())).cpy();
        joints.add(new Joint(link,world.joint(id(link.a()),id(link.b()),frameA,frameB,link.tuning().limits()),frameA,frameB));
    }

    private void computeMasses() {
        float total=0;
        for (int i=0;i<masses.length;i++) {
            var part=rig.parts.get(i);
            float volumeBias=switch (part.group()) {
                case "pelvis","chest" -> tuning.torsoBias;
                case "head" -> (float)Math.sqrt(Math.clamp(part.size()/.026f,.35f,2.4f));
                case "hand","foot" -> (float)Math.sqrt(Math.clamp(part.size()/.0015f,.56f,1.43f));
                default -> (float)Math.sqrt(Math.clamp(part.size()/.0018f,.55f,1.66f));
            };
            masses[i]=tuning.weights.get(part.group())*volumeBias;
            total+=masses[i];
        }
        for (int i=0;i<masses.length;i++) masses[i]*=tuning.mass/total;
    }

    void retune() {
        computeMasses();
        var material=tuning.material();
        var sole=new PhysicsMaterial("character-sole",material.friction()*1.64f,material.restitution(),
            material.rolling(),material.spinning());
        for (int i=anchored?1:0;i<bodies.length;i++) world.dynamics(id(i),masses[i],
            activeFeet && rig.parts.get(i).group().equals("foot")?sole:material,tuning.linear,tuning.angular);
        updateInertia();
    }

    void activeFeet(boolean active) {
        if (activeFeet==active) return;
        activeFeet=active;
        for (String side:List.of(".L",".R")) {
            int shoe=body("foot"+side).spec().id();
            // The broad body proxies overlap the shoe during regular flexion,
            // particularly on the short-legged morph. The opposite leg still collides.
            for (String name:List.of("thigh"+side,"pelvis","chest")) {
                int other=body(name).spec().id();
                if (active) world.ignorePair(shoe,other);
                else world.allowPair(shoe,other);
            }
        }
        for (var joint:joints) if (joint.group.equals("foot")) {
            var limits=(PhysicsJoint.Cone)joint.spec.tuning().limits();
            // The ankle frame's Z points along the anatomical pitch axis.
            joint.constraint.coneLimits(active?new PhysicsJoint.Cone(limits.swingY(),
                70*degreesToRadians,limits.twist()):limits);
        }
        retune();
    }

    private void updateInertia() {
        for (var joint:joints) {
            var a=bodies[joint.spec.a()].localInertia();
            var b=bodies[joint.spec.b()].localInertia();
            float ia=(a.x+a.y+a.z)/3,ib=(b.x+b.y+b.z)/3;
            float reference=switch(rig.parts.get(joint.spec.b()).group()) {
                case "chest" -> 1.2f;
                case "head" -> .35f;
                case "thigh" -> .075f;
                case "shin","upper_arm" -> .036f;
                case "foot","forearm" -> .020f;
                default -> .009f;
            };
            joint.effectiveInertia=anchored?ib:ia*ib/(ia+ib);
            joint.inertiaScale=Math.clamp(joint.effectiveInertia/reference,.23f,3.8f);
        }
    }

    private void copyTargets(Map<String,Matrix4> animated) {
        for (int i=0;i<bodies.length;i++) {
            var part=rig.parts.get(i);
            temp.set(animated.get(part.bone())).mul(part.bind()).getRotation(targets[i],true);
        }
    }

    void step(Map<String,Matrix4> goal,boolean driven,float muscleMultiplier) {
        step(goal,driven,muscleMultiplier,false);
    }

    void step(Map<String,Matrix4> goal,boolean driven,float muscleMultiplier,boolean active) {
        float requested=driven?tuning.strength*muscleMultiplier:0;
        tension+=(requested-tension)*.085f;
        if (driven) activeMuscles=active;
        boolean muscles=tension>.006f;
        if (muscles && goal!=null) copyTargets(goal);
        for (int i=0;i<bodies.length;i++) bodies[i].transform(temp).getRotation(pose[i],true);
        for (var joint:joints) {
            var link=joint.spec;
            int a=link.a(),b=link.b();
            bodies[b].angularVelocity(relative).sub(bodies[a].angularVelocity(vector));
            effort.set(relative).scl(-tuning.passiveDrag);
            var muscle=tuning.muscles.get(joint.group);
            if (activeMuscles) {
                float target=driven?requested*tuning.tone.get(joint.group)*tone(joint):0;
                float response=driven?muscle.reaction():19;
                joint.activation+=(target-joint.activation)*(1-(float)Math.exp(-response*PhysicsConfig.STEP));
            }
            float strength=activeMuscles?joint.activation:tension;
            if (strength>.006f) {
                if (activeMuscles && joint.group.equals("head")) {
                    delta.set(headTarget);
                    relative.set(bodies[b].angularVelocity(relative));
                } else {
                    parentQ.set(targets[a]).conjugate().mul(targets[b]);
                    delta.set(pose[a]).mul(parentQ);
                }
                delta.mul(parentQ.set(pose[b]).conjugate()).nor();
                if (delta.w<0) delta.mul(-1);
                vector.set(delta.x,delta.y,delta.z);
                float sin=vector.len();
                joint.error=2*(float)Math.atan2(sin,Math.max(0,delta.w));
                if (sin>.000001f) vector.scl(joint.error/sin);
                float scale=activeMuscles?joint.inertiaScale:1;
                float spring=(activeMuscles?muscle.spring():link.tuning().stiffness())*tuning.stiffness*strength*scale;
                float damping=(activeMuscles?muscle.damping():link.tuning().damping())*tuning.muscleDamping*strength*scale;
                if (activeMuscles) {
                    if (joint.group.equals("shin")) spring*=tuning.gait.knees;
                    if (joint.group.equals("foot")) spring*=tuning.gait.ankles;
                    float dt=(float)PhysicsConfig.STEP;
                    damping+=spring*dt;
                    float response=1/(1+.70f*damping*dt/joint.effectiveInertia);
                    spring*=response;
                    damping*=response;
                }
                effort.mulAdd(vector,spring).mulAdd(relative,-damping);
                float limit=activeMuscles?muscle.torque():link.tuning().maxTorque();
                effort.limit(limit*tuning.torque*Math.min(2,strength)*scale);
            } else {
                joint.error=0;
                if (relative.len2()<.035f*.035f) effort.setZero();
                effort.limit(link.tuning().maxTorque()*.16f);
            }
            if (link.tuning().limits() instanceof PhysicsJoint.Hinge) {
                vector.set(Vector3.Z).rot(joint.inParent).rot(bodies[a].transform(temp)).nor();
                effort.set(vector.scl(effort.dot(vector)));
            }
            joint.torque=effort.len();
            world.torque(id(b),effort);
            world.torque(id(a),effort.scl(-1));
        }
    }

    private float tone(Joint joint) {
        return switch (joint.group) {
            case "upper_arm","forearm","hand" -> reach?1.32f:action==ActiveAnimation.Motion.STUMBLE?1.17f:1;
            case "head" -> action==ActiveAnimation.Motion.STUMBLE?.73f:action==ActiveAnimation.Motion.FALLING?.84f:1;
            case "chest" -> switch (action) {
                case RUN,LANDING,INTERACT -> 1.15f;
                case STUMBLE -> 1.22f;
                case FALLING -> .80f;
                default -> 1;
            };
            case "thigh","shin","foot" -> switch (action) {
                case PREPARE_JUMP,JUMP -> 1.24f;
                case FALLING -> .75f;
                case LANDING -> 1.34f;
                case STUMBLE -> 1.24f;
                case WALK,RUN -> swing>=0 && joint.spec.bone().endsWith(swing==0?".L":".R")?1.10f:1.04f;
                default -> 1;
            };
            default -> 1;
        };
    }

    int id(int index) { return bodies[index].spec().id(); }

    PhysicsBody body(String name) { return bodies[rig.index.get(name)]; }

    boolean owns(int id) {
        for (var part:bodies) if (part!=null && part.spec().id()==id) return true;
        return false;
    }

    Map<String,Matrix4> renderPose(float alpha) {
        for (int i=0;i<bodies.length;i++) {
            bodies[i].interpolate(alpha,palette.get(rig.parts.get(i).bone())).mul(inverseBind[i]);
        }
        return palette;
    }

    Vector3 center(Vector3 out) {
        out.setZero();
        float total=0;
        for (int i=0;i<bodies.length;i++) {
            out.mulAdd(bodies[i].position(vector),masses[i]);
            total+=masses[i];
        }
        return out.scl(1/total);
    }

    Vector3 pivot(Joint joint,boolean child,Vector3 out) {
        var frame=child?joint.inChild:joint.inParent;
        return frame.getTranslation(out).mul(bodies[child?joint.spec.b():joint.spec.a()].transform(temp));
    }

    float anchorError() {
        float max=0;
        var a=new Vector3();
        var b=new Vector3();
        for (var joint:joints) max=Math.max(max,pivot(joint,false,a).dst(pivot(joint,true,b)));
        return max;
    }

    float motorTorque() {
        float max=0;
        for (var joint:joints) max=Math.max(max,joint.torque);
        return max;
    }

    float angleError() {
        float max=0;
        for (var joint:joints) max=Math.max(max,joint.error);
        return max;
    }

    @Override public void close() {
        if (closed) return;
        closed=true;
        for (var joint:joints) joint.constraint.close();
        for (var body:bodies) if (body!=null) world.remove(body.spec().id());
        joints.clear();
    }
}
