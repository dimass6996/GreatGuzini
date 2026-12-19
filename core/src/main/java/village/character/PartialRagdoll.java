package village.character;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import village.physics.*;

import java.util.LinkedHashMap;
import java.util.Map;

/** Dynamic limbs follow the animation, with the pelvis rooted to the capsule's pose. */
final class PartialRagdoll implements AutoCloseable {
    private static final float DT = (float) PhysicsConfig.STEP;
    private final PhysicsWorld world;
    private final HybridSettings tuning;
    private final Ragdoll doll;
    private final Matrix4 target = new Matrix4(), inverse = new Matrix4(), local = new Matrix4();
    private final Matrix4 correction = new Matrix4(), frame = new Matrix4();
    private final Quaternion motor = new Quaternion(), current = new Quaternion(), delta = new Quaternion();
    private final Vector3 point = new Vector3(), velocity = new Vector3(), effort = new Vector3(), pivot = new Vector3();
    private final Vector3[] targets;
    private final float[] reaction;
    private final Map<String, Matrix4> mixed = new LinkedHashMap<>();

    PartialRagdoll(PhysicsWorld world, RagdollRig rig, RagdollSettings settings, HybridSettings tuning,
                   Matrix4 root, Map<String, Matrix4> animation, Vector3 movement) {
        this.world = world;
        this.tuning = tuning;
        doll = new Ragdoll(world, rig, settings, root, animation, movement, Vector3.Zero, true);
        targets = new Vector3[rig.parts.size()];
        reaction = new float[rig.parts.size()];
        for (int i = 0; i < targets.length; i++) targets[i] = doll.bodies[i].position(new Vector3());
        animation.forEach((name, transform) -> mixed.put(name, new Matrix4(transform)));
    }

    void step(Matrix4 root, Map<String, Matrix4> pose, float impact) {
        for (int i = 0; i < targets.length; i++) {
            var part = doll.rig.parts.get(i);
            var body = doll.bodies[i];
            int id = doll.id(i);
            target.set(root).mul(pose.get(part.bone())).mul(part.bind());
            target.getTranslation(point);
            if (i == 0) {
                world.enqueue(new PhysicsWorld.MoveKinematic(id, Ragdoll.physicsPose(target)));
                continue;
            }

            var group = part.group();
            boolean leg = group.equals("foot") || group.equals("shin") || group.equals("thigh");
            float settle = leg ? 32 : 26;
            float intensity = tuning.reaction(group);
            boolean contact = !leg && !world.queries().contacts(id, HybridGroundMotion.SURFACES).isEmpty();
            float response = Math.max(impact * (leg ? 1 : .65f), contact ? 1 : 0);
            reaction[i] += (response - reaction[i]) * (response > reaction[i] ? .32f : .07f);

            velocity.set(point).sub(targets[i]).scl(1 / DT).limit(9);
            targets[i].set(point);
            effort.set(point).sub(body.position(pivot)).scl(settle * settle)
                .mulAdd(velocity.sub(body.velocity(pivot)), settle * 1.65f);
            effort.y -= world.gravityY();
            world.forceAt(id, effort.limit(105).scl(body.mass()), body.position(point));

            target.getRotation(motor, true);
            body.transform(frame).getRotation(current, true);
            delta.set(motor).mul(current.conjugate()).nor();
            if (delta.w < 0) delta.mul(-1);
            effort.set(delta.x, delta.y, delta.z).scl(2);
            var link = doll.joints.get(i - 1);
            float strength = 1 - reaction[i] * intensity * .41f;
            effort.scl(540 * strength).mulAdd(body.angularVelocity(velocity), -33)
                .scl(link.effectiveInertia).limit(link.spec.tuning().maxTorque());
            world.torque(id, effort);
        }
    }

    Map<String, Matrix4> pose(float alpha, Map<String, Matrix4> animation) {
        var physical = doll.renderPose(alpha);
        // Keep each joint attached to its parent. Mix relative rotations about the
        // authored joint centres so the arms and legs stay connected during contact.
        animation.forEach((name, transform) -> mixed.get(name).set(transform));
        for (var link : doll.rig.links) {
            var parent = doll.rig.parts.get(link.a()).bone();
            var child = link.bone();
            correction.set(mixed.get(parent)).mul(inverse.set(animation.get(parent)).inv());
            local.set(animation.get(child));
            pivot.set(link.pivot()).mul(local).mul(correction);
            local.mulLeft(correction).getRotation(motor, true);
            physical.get(parent).getRotation(delta, true).conjugate();
            physical.get(child).getRotation(current, true);
            delta.mul(current);
            mixed.get(parent).getRotation(current, true).mul(delta);
            float weight = tuning.reaction(doll.rig.parts.get(link.b()).group()) * reaction[link.b()];
            // Keep a support sole stationary during landing compression.
            if (child.startsWith("foot")) weight *= .25f;
            motor.slerp(current, weight);
            mixed.get(child).set(pivot, motor).translate(-link.pivot().x, -link.pivot().y, -link.pivot().z);
        }
        for (var entry : doll.rig.followers.entrySet()) {
            var name = entry.getKey();
            var parent = entry.getValue();
            mixed.get(name).set(mixed.get(parent)).mul(inverse.set(animation.get(parent)).inv()).mul(animation.get(name));
        }
        return mixed;
    }

    Vector3 position(String bone, Vector3 out) { return doll.body(bone).position(out); }

    void impulse(String bone, Vector3 impulse) {
        var body = doll.body(bone);
        if (body.spec().type() == PhysicsBody.Type.KINEMATIC) body = doll.body(RagdollRig.CHEST);
        world.impulseAt(body.spec().id(), impulse, body.position(point));
        reaction[doll.rig.index.get(bone)] = 1;
    }

    void retune() { doll.retune(); }

    @Override public void close() { doll.close(); }
}
