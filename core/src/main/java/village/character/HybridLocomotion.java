package village.character;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import village.physics.*;

import java.util.LinkedHashMap;
import java.util.Map;

/** Builds the locomotion pose above the capsule. Animation and local physics share one target pose. */
final class HybridLocomotion implements AutoCloseable {
    private static final float DT = (float) PhysicsConfig.STEP;
    private final PhysicsWorld world;
    private final CharacterWardrobe.Actor visual;
    private final ActiveAnimation layers;
    private final RagdollRig rig;
    private final RagdollSettings ragdollTuning;
    private final HybridSettings tuning;
    private final HybridFeet feet;
    private final Map<String, Matrix4> previous = new LinkedHashMap<>(), current = new LinkedHashMap<>();
    private final Map<String, Matrix4> presented = new LinkedHashMap<>();
    private final Matrix4 root = new Matrix4(), previousRoot = new Matrix4(), tilt = new Matrix4();
    private final Vector3 position = new Vector3(), velocity = new Vector3(), previousVelocity = new Vector3();
    private final Vector3 acceleration = new Vector3(), normal = new Vector3(), scratch = new Vector3(), pivot = new Vector3();
    private final Quaternion rotation = new Quaternion(), a = new Quaternion(), b = new Quaternion();
    private PartialRagdoll partial;
    private String clip = "";
    private float landing, landingTime, stagger, airTime, cameraImpact, lean, bank, twist, lostBalance;
    private boolean started, jumping;
    private float previousGaitPhase;
    ActiveAnimation.Motion motion = ActiveAnimation.Motion.IDLE;

    HybridLocomotion(PhysicsWorld world, CharacterWardrobe.Actor visual, ActiveAnimation layers, RagdollRig rig,
                     AvatarGeometry.FitShape fitted, RagdollSettings ragdollTuning, HybridSettings tuning) {
        this.world = world;
        this.visual = visual;
        this.layers = layers;
        this.rig = rig;
        this.ragdollTuning = ragdollTuning;
        this.tuning = tuning;
        feet = new HybridFeet(world, tuning, rig, fitted);
    }

    /** Returns the incoming velocity when this tick requires a transition to full ragdoll. */
    Vector3 step(CharacterWalk walker, float turnRate, float viewYaw, float pitch, boolean gesture,
                 ContextAction action, Map<String, Matrix4> pose, PhysicalHands hands) {
        var ground = walker.hybrid();
        walker.feet(position);
        walker.velocity(velocity);
        float speed = (float) Math.hypot(velocity.x, velocity.z);
        float yaw = walker.heading();
        float collision = ground.collisionSpeed;
        var obstacle = ground.obstruction;
        if (obstacle != null && collision >= tuning.collisionSpeed()) return previousVelocity.cpy();
        // A vehicle can strike a stationary capsule between two player ticks.
        for (var contact : world.queries().contacts(walker.id(), CollisionLayer.VEHICLE.bit())) {
            var surface = contact.surface();
            var vehicle = world.body(surface.id());
            HybridGroundMotion.velocityAt(vehicle, surface.point(), scratch);
            float closing = scratch.sub(previousVelocity).dot(surface.normal());
            if (vehicle.mass() > 0) closing += contact.normalImpulse() / vehicle.mass();
            if (closing > tuning.pushSpeed()) {
                return previousVelocity.cpy().mulAdd(surface.normal(), closing * .68f).add(0, .35f, 0);
            }
            if (closing > .8f) react(closing / tuning.pushSpeed());
        }
        // A slide on an unwalkable face can become a fall once both feet lose support.
        lostBalance = Math.max(0, lostBalance + (ground.steepContact && !jumping ? DT : -3 * DT));
        if (lostBalance > .24f && (speed > 1 || previousVelocity.len2() > 1)) {
            return velocity.cpy().mulAdd(ground.normal, .18f);
        }
        if (ground.landingSpeed > tuning.fallSpeed()) return velocity.cpy().set(velocity.x, -ground.landingSpeed, velocity.z);
        previousRoot.set(root);
        root.setToTranslation(position).rotate(Vector3.Y, yaw);
        if (collision > 1.65f && stagger < .10f) react(Math.min(.77f, collision / tuning.collisionSpeed()));
        if (ground.landingSpeed > 1.3f) {
            landingTime = .25f;
            landing = Math.clamp(ground.landingSpeed / 4.2f, .22f, 1);
            cameraImpact = Math.max(cameraImpact, landing * .47f);
        }
        if (ground.launched) {
            jumping = true;
            airTime = 0;
            landingTime = 0;
        }
        if (ground.grounded) jumping = false;
        landingTime = Math.max(0, landingTime - DT);
        landing *= .87f;
        stagger *= .925f;
        cameraImpact *= .89f;
        airTime = ground.grounded ? 0 : airTime + DT;

        previousGaitPhase=feet.phase;
        feet.update(position, yaw, velocity, ground.grounded, landing);
        boolean running = feet.runBlend > (motion == ActiveAnimation.Motion.RUN ? .26f : .45f);
        float sampleTime = -1;
        switch (selectMotion(ground, speed, running, turnRate, action, gesture)) {
            case JUMP -> sampleTime = .15f + Math.min(.38f, airTime * 1.0f);
            case FALLING -> sampleTime = .51f + Math.min(.042f, airTime * .15f);
            case LANDING -> sampleTime = .57f + (1 - landingTime / .25f) * .40f;
            default -> { }
        }
        String next = motion == ActiveAnimation.Motion.INTERACT || (gesture && motion == ActiveAnimation.Motion.IDLE)
            ? "Interact" : motion.clip;
        if (!next.equals(clip)) {
            visual.blendAnimation(next, !next.equals("Jump"), next.equals("Jump") ? .10f : .15f);
            clip = next;
        }
        float playback = motion == ActiveAnimation.Motion.WALK || motion == ActiveAnimation.Motion.RUN
            ? Math.clamp(feet.cycleRate * visual.duration(), .32f, 2.5f) : 1;
        visual.playback(sampleTime >= 0 ? 0 : playback, sampleTime);
        visual.update(DT);
        visual.poseGeometry().sampleAnimation(pose);

        acceleration.set(velocity).sub(previousVelocity).scl(1 / DT).rotate(Vector3.Y, -yaw).limit(18);
        previousVelocity.set(velocity);
        normal.set(ground.grounded ? ground.normal : Vector3.Y).rotate(Vector3.Y, -yaw);
        float targetLean = Math.clamp(-acceleration.z * .57f - normal.z * 16 + speed * 1.3f + stagger * 10, -13, 14);
        float targetBank = Math.clamp(acceleration.x * .60f + normal.x * 17 - turnRate * speed * .74f, -13, 13);
        lean += (targetLean - lean) * .14f;
        bank += (targetBank - bank) * .14f;
        twist += (Math.clamp(turnRate * 4.5f,-13,13) - twist) * .18f;
        braceBody(pose, ground.grounded, action, hands);
        feet.apply(pose, position, yaw);
        layers.gaze(rig, pose, yaw, viewYaw, pitch);
        scratch.set(pivot.setZero().mul(rig.parts.getFirst().bind())).mul(pose.get("pelvis")).mul(root);
        layers.reach(rig, pose, action, scratch, yaw);
        if (partial == null) partial = new PartialRagdoll(world, rig, ragdollTuning, tuning, root, pose, velocity);
        partial.step(root, pose, Math.max(stagger, landing));
        var mixed = partial.pose(1, pose);
        for (var entry : mixed.entrySet()) {
            String name = entry.getKey();
            var transform = current.computeIfAbsent(name, key -> new Matrix4(entry.getValue()));
            previous.computeIfAbsent(name, key -> new Matrix4()).set(transform);
            transform.set(entry.getValue());
        }
        if (hands!=null) {
            scratch.set(pivot.setZero().mul(rig.parts.getFirst().bind())).mul(current.get("pelvis")).mul(root);
            hands.pose(layers,rig,current,scratch,yaw,1,action);
        }
        if (!started) previousRoot.set(root);
        started = true;
        return null;
    }

    private ActiveAnimation.Motion selectMotion(HybridGroundMotion ground, float speed, boolean running, float turnRate,
                                                ContextAction action, boolean gesture) {
        if (!ground.grounded) motion = jumping && ground.vertical > -.8f ? ActiveAnimation.Motion.JUMP : ActiveAnimation.Motion.FALLING;
        else if (action != null && !action.interaction.allowsMovement()) motion = ActiveAnimation.Motion.INTERACT;
        else if (landingTime > 0) motion = ActiveAnimation.Motion.LANDING;
        else if (stagger > .22f) motion = ActiveAnimation.Motion.STUMBLE;
        else if (speed > .21f) motion = running ? ActiveAnimation.Motion.RUN : ActiveAnimation.Motion.WALK;
        else if (Math.abs(turnRate) > .52f) motion = ActiveAnimation.Motion.TURN;
        else motion = gesture ? ActiveAnimation.Motion.INTERACT : ActiveAnimation.Motion.IDLE;
        return motion;
    }

    private void braceBody(Map<String, Matrix4> pose, boolean grounded, ContextAction action, PhysicalHands hands) {
        var rest = rig.parts.getFirst().bind().getTranslation(pivot);
        scratch.set(rest).mul(pose.get("pelvis"));
        float shift = grounded ? rest.y + feet.pelvisOffset - scratch.y : -pose.get("root").getTranslation(normal).y;
        var posture=action==null?ContextAction.Posture.NEUTRAL:action.interaction.posture();
        float weight=action==null?0:action.weight;
        if (grounded) shift-=posture.lower()*weight+(hands==null?0:hands.lower());
        for (var transform : pose.values()) transform.trn(feet.bodySway, shift, 0);
        tilt.set(pivot.set(rig.pivot("chest")).mul(pose.get("chest")),
            rotation.setFromAxis(Vector3.Y, twist)
                .mul(a.setFromAxis(Vector3.Z, bank + feet.bodySway * 140 + posture.roll()*weight))
                .mul(a.setFromAxis(Vector3.X, lean + posture.lean()*weight+(hands==null?0:hands.lean()))));
        tilt.translate(-pivot.x, -pivot.y, -pivot.z);
        for (var entry : pose.entrySet()) {
            String name = entry.getKey();
            if (name.equals("spine") || name.equals("chest") || name.equals("neck") || name.equals("head")
                || name.startsWith("clavicle") || name.contains("arm") || name.startsWith("hand")) {
                entry.getValue().mulLeft(tilt);
            }
        }
        if (stagger > .05f || landing > .09f) {
            for (String side : new String[]{".L", ".R"}) {
                var shoulder = rig.pivot("upper_arm" + side);
                pivot.set(shoulder).mul(pose.get("upper_arm" + side));
                float outward = side.equals(".L") ? 1 : -1;
                tilt.set(pivot, rotation.setFromAxis(Vector3.Z, outward * (stagger * 33 + landing * 9)))
                    .translate(-pivot.x, -pivot.y, -pivot.z);
                for (String bone : new String[]{"upper_arm", "forearm", "hand"}) pose.get(bone + side).mulLeft(tilt);
            }
        }
    }

    private void react(float strength) {
        stagger = Math.max(stagger, strength);
        cameraImpact = Math.max(cameraImpact, strength);
    }

    void impulse(String bone, Vector3 impulse) {
        react(Math.clamp(impulse.len() / (ragdollTuning.mass * tuning.pushSpeed()), .12f, .9f));
        if (partial != null) partial.impulse(bone, impulse);
    }

    Vector3 hand(String bone, Vector3 out) {
        var part = rig.parts.get(rig.index.get(bone));
        part.bind().getTranslation(out);
        return out.mul(current.get(bone)).mul(root);
    }

    Vector3 joint(String bone,Vector3 out) {
        return out.set(rig.pivot(bone)).mul(current.get(bone)).mul(root);
    }

    float cameraImpact() { return cameraImpact; }

    float gaitPhase(float alpha) {
        float difference=feet.phase-previousGaitPhase;
        if (difference<0) difference+=1;
        return previousGaitPhase+difference*alpha;
    }

    float gaitRunBlend() { return feet.runBlend; }

    int plants() { return feet.plants(); }

    boolean planted(int index) { return feet.planted(index); }

    long contact(int index) { return feet.contact(index); }

    Map<String, Matrix4> current() { return current; }

    boolean started() { return started; }

    void transferMotion(Ragdoll next, Vector3 linear, Vector3 angular, boolean addImpact) {
        for (int i = 0; i < next.bodies.length; i++) {
            var part = rig.parts.get(i);
            String name = part.bone();
            part.bind().getTranslation(scratch).mul(previous.get(name)).mul(previousRoot);
            part.bind().getTranslation(pivot).mul(current.get(name)).mul(root);
            pivot.sub(scratch).scl(1 / DT).limit(11);
            if (addImpact) pivot.add(linear);
            else pivot.add(linear).sub(previousVelocity);
            previousRoot.getRotation(a, true).mul(previous.get(name).getRotation(b, true));
            root.getRotation(rotation, true).mul(current.get(name).getRotation(b, true)).mul(a.conjugate()).nor();
            if (rotation.w < 0) rotation.mul(-1);
            scratch.set(rotation.x, rotation.y, rotation.z).scl(2 / DT).limit(13).add(angular);
            world.velocity(next.id(i), pivot, scratch);
        }
    }

    Map<String, Matrix4> present(float alpha) {
        current.forEach((name, transform) -> {
            var prior = previous.get(name);
            var result = presented.computeIfAbsent(name, key -> new Matrix4());
            prior.getRotation(a, true);
            transform.getRotation(b, true);
            result.set(prior.getTranslation(scratch).lerp(transform.getTranslation(pivot), alpha), a.slerp(b, alpha));
        });
        return presented;
    }

    void retune() { if (partial != null) partial.retune(); }

    @Override public void close() {
        if (partial != null) {
            partial.close();
            partial = null;
        }
    }
}
