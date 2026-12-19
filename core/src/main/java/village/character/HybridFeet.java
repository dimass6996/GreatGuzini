package village.character;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import village.physics.*;

import java.util.Map;

/** Distance-driven steps over the authored body clips. Contacts are stored in the support's frame. */
final class HybridFeet {
    private static final float DT = (float) PhysicsConfig.STEP;
    private static final PhysicsQueries.Filter GROUND = new PhysicsQueries.Filter(HybridGroundMotion.SURFACES, 0);

    private static final class Foot {
        final String thigh, shin, name, toe;
        final Vector3 hip, knee, ankle, upper, lower, sole;
        final float length, upperLength, lowerLength, halfShoe;
        final Vector3 plant = new Vector3(), position = new Vector3(), start = new Vector3(), end = new Vector3();
        final Vector3 normal = new Vector3(Vector3.Y), endNormal = new Vector3(Vector3.Y);
        final Vector3 localPlant = new Vector3(), localNormal = new Vector3();
        PhysicsBody support;
        float plantYaw, yaw, startYaw, swingTime, plantedFor;
        boolean planted, swinging, scheduled;
        long contact;

        Foot(String side, RagdollRig rig, BoundingBox shoe) {
            thigh = "thigh" + side;
            shin = "shin" + side;
            name = "foot" + side;
            toe = "toe" + side;
            hip = rig.pivot(thigh);
            knee = rig.pivot(shin);
            ankle = rig.pivot(name);
            upper = knee.cpy().sub(hip);
            lower = ankle.cpy().sub(knee);
            upperLength = upper.len();
            lowerLength = lower.len();
            length = upperLength + lowerLength;
            sole = shoe.getCenter(new Vector3());
            sole.y = shoe.min.y;
            halfShoe = shoe.getDepth() * .43f;
        }
    }

    private final PhysicsWorld world;
    private final HybridSettings tuning;
    private final Foot[] feet;
    private final TwoBoneIk ik = new TwoBoneIk();
    private final Vector3 from = new Vector3(), to = new Vector3(), target = new Vector3(), offset = new Vector3();
    private final Vector3 hip = new Vector3(), knee = new Vector3(), ankle = new Vector3();
    private final Vector3 normalOffset = new Vector3();
    private final Vector3 planDirection = new Vector3(), plannedAdvance = new Vector3(), pole = new Vector3();
    private final Matrix4 frame = new Matrix4(), toeCorrection = new Matrix4();
    private final Quaternion rotation = new Quaternion(), align = new Quaternion(), authored = new Quaternion();
    final float legLength;
    float phase = .07f, runBlend, cycleRate, pelvisOffset, bodySway, weight;
    private float idleStep;
    private int nextIdleFoot;

    HybridFeet(PhysicsWorld world, HybridSettings tuning, RagdollRig rig, AvatarGeometry.FitShape fitted) {
        this.world = world;
        this.tuning = tuning;
        feet = new Foot[]{new Foot(".L", rig, fitted.leftFoot()), new Foot(".R", rig, fitted.rightFoot())};
        legLength = (feet[0].length + feet[1].length) * .5f;
    }

    void update(Vector3 root, float yaw, Vector3 velocity, boolean grounded, float compression) {
        planDirection.set(velocity.x, 0, velocity.z);
        float speed = planDirection.len();
        planDirection.nor();
        runBlend += (Math.clamp((speed - tuning.walkSpeed()) /
            Math.max(.1f, tuning.runSpeed() - tuning.walkSpeed()), 0, 1) - runBlend) * .12f;
        float stride = legLength * (2.10f + 1.64f * runBlend);
        cycleRate = speed / stride;
        float stance = .58f - .20f * runBlend;
        boolean moving = speed > .18f;
        if (grounded && moving) phase = (phase + cycleRate * DT) % 1;
        weight += ((grounded ? 1 : 0) - weight) * (grounded ? .34f : .45f);
        if (!grounded) {
            feet[0].planted = feet[1].planted = false;
            feet[0].swinging = feet[1].swinging = false;
            feet[0].scheduled = feet[1].scheduled = false;
            idleStep = 0;
            pelvisOffset *= .74f;
            bodySway *= .82f;
            return;
        }

        for (int i = 0; i < feet.length; i++) {
            var foot = feet[i];
            if (foot.planted) {
                followSupport(foot);
                foot.plantedFor += DT;
            }
            float legPhase = (phase + .5f * i) % 1;
            float leadTime = stride * stance * .43f / Math.max(speed, .22f);
            float desiredYaw = yaw + Math.clamp(planDirection.isZero() ? 0
                : angle(yaw, village.controls.TravelFrame.heading(planDirection)), -31, 31) * .7f;
            if (foot.name.endsWith(".L")) desiredYaw += 6;
            else desiredYaw -= 6;
            nominal(foot, root, yaw, target);
            if (!foot.planted && !foot.swinging) {
                var hit = surface(target.x, target.z, root.y);
                plant(foot, target, desiredYaw, hit);
            }
            boolean scheduled = moving && legPhase >= stance;
            boolean overextended = moving && foot.planted && foot.plantedFor > .048f
                && (reachHeight(foot, root, yaw, foot.position, foot.yaw, foot.normal) < -foot.length * .29f
                    || Math.abs(angle(foot.plantYaw, desiredYaw)) > 52);
            boolean takeStep = foot.swinging || (scheduled && !foot.scheduled) || overextended;
            foot.scheduled = scheduled;
            if (!moving && idleStep == 0 && i == nextIdleFoot && foot.planted
                && (horizontalDistance(foot.plant, target) > .070f || Math.abs(angle(foot.plantYaw, desiredYaw)) > 19)) {
                idleStep = .001f;
                takeStep = true;
            }
            if (takeStep) {
                if (!foot.swinging) {
                    foot.start.set(foot.position);
                    foot.startYaw = foot.yaw;
                    foot.swingTime = scheduled && !overextended ? Math.clamp((legPhase - stance) / (1 - stance),0,.21f) : 0;
                    foot.swinging = true;
                    foot.planted = false;
                }
                float timeLeft = moving ? (1 - foot.swingTime) * (1 - stance) / Math.max(.35f, cycleRate) : .08f;
                plannedAdvance.set(planDirection).scl(moving ? speed * (timeLeft + leadTime) : 0);
                target.add(plannedAdvance);
                // Keep each shoe on its own side at touchdown during a strafe.
                target.sub(root).rotate(Vector3.Y, -yaw);
                target.x = Math.copySign(Math.max(foot.sole.x * Math.signum(foot.sole.x) * .50f,
                    target.x * Math.signum(foot.sole.x)), foot.sole.x);
                target.rotate(Vector3.Y, yaw).add(root);
                plan(foot, root, target, desiredYaw, speed * timeLeft);
                float rate = moving ? cycleRate / (1 - stance) : 5.2f;
                foot.swingTime = Math.min(1, foot.swingTime + DT * rate);
                swing(foot, root, desiredYaw);
                if (foot.swingTime >= 1) {
                    plant(foot, foot.position, foot.yaw, surface(foot.position.x, foot.position.z, root.y));
                    if (!moving) idleStep = 0;
                }
            } else if (foot.planted) {
                foot.position.set(foot.plant);
                foot.yaw = foot.plantYaw;
            }
        }
        if (!moving && idleStep == 0) nextIdleFoot = 1 - nextIdleFoot;

        float allowed = .035f;
        for (var foot : feet) {
            if (foot.planted) {
                allowed = Math.min(allowed, reachHeight(foot, root, yaw, foot.position, foot.yaw, foot.normal));
            } else if (foot.swinging && foot.swingTime > .71f) {
                // Start lowering the pelvis before landing an already extended downhill step.
                float reach = reachHeight(foot, root, yaw, foot.end, foot.yaw, foot.endNormal);
                allowed = Math.min(allowed, reach + (1 - foot.swingTime) * .18f);
            }
        }
        float bob = moving ? (float) Math.cos(phase * 4 * Math.PI) * .017f * (1 + runBlend) : 0;
        float height = Math.clamp(allowed - .035f + bob - compression * .105f, -legLength * .44f, .04f);
        pelvisOffset += (height - pelvisOffset) * (height < pelvisOffset ? .53f : .23f);
        float sway = moving ? (float) Math.sin(phase * 2 * Math.PI) * (.030f + .012f * runBlend) : 0;
        bodySway += (sway - bodySway) * .24f;
    }

    private float reachHeight(Foot foot, Vector3 root, float yaw, Vector3 contact, float direction, Vector3 up) {
        rotation.setFromAxis(Vector3.Y, direction).mulLeft(align.setFromCross(Vector3.Y, up));
        normalOffset.set(foot.ankle).sub(foot.sole).mul(rotation).add(contact).sub(root).rotate(Vector3.Y, -yaw)
            .sub(foot.hip).sub(bodySway, 0, 0);
        float flat = normalOffset.x * normalOffset.x + normalOffset.z * normalOffset.z;
        float reach = foot.length * .972f;
        return normalOffset.y + (float) Math.sqrt(Math.max(.01f, reach * reach - flat));
    }

    void apply(Map<String, Matrix4> pose, Vector3 root, float yaw) {
        for (var foot : feet) {
            Matrix4 thigh = pose.get(foot.thigh), shin = pose.get(foot.shin), shoe = pose.get(foot.name);
            if (weight < .002f) continue;
            hip.set(foot.hip).mul(pose.get("pelvis"));
            rotation.setFromAxis(Vector3.Y, foot.yaw).mulLeft(align.setFromCross(Vector3.Y, foot.normal));
            ankle.set(foot.ankle).sub(foot.sole).mul(rotation).add(foot.position).sub(root).rotate(Vector3.Y, -yaw);
            ankle.set(offset.set(foot.ankle).mul(shoe).lerp(ankle, weight));
            pole.set(Vector3.Z).rotate(Vector3.Y, angle(yaw, foot.yaw) * .4f);
            ik.solve(hip, ankle, pole, foot.upperLength, foot.lowerLength, knee, ankle);
            ik.aim(thigh, foot.hip, hip, foot.upper, knee, weight);
            ik.aim(shin, foot.knee, knee, foot.lower, ankle, weight);
            rotation.mulLeft(align.setFromAxis(Vector3.Y, -yaw));
            shoe.getRotation(authored, true);
            toeCorrection.set(shoe).inv();
            shoe.set(ankle, authored.slerp(rotation, weight)).translate(-foot.ankle.x, -foot.ankle.y, -foot.ankle.z);
            pose.get(foot.toe).mulLeft(toeCorrection.mulLeft(shoe));
        }
    }

    private void plan(Foot foot, Vector3 root, Vector3 candidate, float desiredYaw, float travelToContact) {
        var hit = surface(candidate.x, candidate.z, root.y);
        offset.set(Vector3.Z).rotate(Vector3.Y, desiredYaw).scl(foot.halfShoe);
        if (hit != null) {
            var toe = surface(candidate.x + offset.x, candidate.z + offset.z, root.y);
            var heel = surface(candidate.x - offset.x, candidate.z - offset.z, root.y);
            if (toe != null && toe.point().y - hit.point().y > .065f && toe.normal().y > .93f) {
                candidate.add(offset);
                hit = toe;
            } else if (heel != null && heel.point().y - hit.point().y > .065f && heel.normal().y > .93f) {
                candidate.sub(offset);
                hit = heel;
            }
        }
        offset.set(candidate).sub(root);
        float lead = offset.dot(planDirection) - travelToContact;
        float maxLead = foot.length * (.56f + .12f * runBlend);
        if (lead > maxLead) {
            candidate.mulAdd(planDirection, maxLead - lead);
            hit = surface(candidate.x, candidate.z, root.y);
        }
        float elevation = hit == null ? root.y - .055f : hit.point().y + .012f;
        candidate.y = elevation;
        if (foot.swingTime <= .28f) foot.end.set(candidate);
        else foot.end.lerp(candidate, foot.swingTime < .8f ? .34f : .15f);
        foot.endNormal.set(hit == null ? Vector3.Y : hit.normal());
    }

    private void swing(Foot foot, Vector3 root, float desiredYaw) {
        float t = foot.swingTime;
        float rise = foot.end.y - foot.start.y;
        float early = rise > .06f ? .19f : .025f;
        float travel = smooth((t - early) / (1 - early));
        foot.position.set(foot.start).lerp(foot.end, travel);
        float y = foot.start.y + rise * (rise > 0 ? smooth(t / .70f) : smooth((t - .27f) / .73f));
        float lift = (float) Math.sin(Math.PI * t) * (foot.length * (.23f + .20f * runBlend));
        var terrain = surface(foot.position.x, foot.position.z, root.y);
        if (terrain != null) y = Math.max(y, terrain.point().y + .012f);
        foot.position.y = y + lift;
        foot.yaw = foot.startYaw + angle(foot.startYaw, desiredYaw) * travel;
        foot.normal.lerp(foot.endNormal, .28f).nor();
    }

    private void plant(Foot foot, Vector3 contact, float yaw, PhysicsQueries.Hit hit) {
        foot.plant.set(contact);
        if (hit != null) foot.plant.y = hit.point().y + .012f;
        foot.position.set(foot.plant);
        foot.normal.set(hit == null ? Vector3.Y : hit.normal());
        foot.yaw = foot.plantYaw = yaw;
        foot.support = hit == null ? null : world.body(hit.id());
        if (foot.support != null && foot.support.spec().type() == PhysicsBody.Type.KINEMATIC) {
            frame.set(foot.support.transform(frame)).inv();
            foot.localPlant.set(foot.plant).mul(frame);
            foot.localNormal.set(foot.normal).rot(frame);
        }
        if (hit != null) foot.contact=world.tick();
        foot.planted = hit != null;
        foot.plantedFor = 0;
        foot.swinging = false;
    }

    private void followSupport(Foot foot) {
        if (foot.support == null || world.body(foot.support.spec().id()) != foot.support) {
            foot.planted = false;
        } else if (foot.support.spec().type() == PhysicsBody.Type.KINEMATIC) {
            foot.support.transform(frame);
            foot.plant.set(foot.localPlant).mul(frame);
            foot.normal.set(foot.localNormal).rot(frame).nor();
        }
    }

    private PhysicsQueries.Hit surface(float x, float z, float y) {
        var hit = world.queries().raycast(from.set(x, y + tuning.stepHeight() + .09f, z),
            to.set(x, y - legLength - .18f, z), GROUND);
        return hit != null && hit.normal().y >= HybridGroundMotion.MIN_NORMAL ? hit : null;
    }

    private static void nominal(Foot foot, Vector3 root, float yaw, Vector3 out) {
        out.set(foot.sole).rotate(Vector3.Y, yaw).add(root);
    }

    static float angle(float from, float to) { return (float) Math.IEEEremainder(to - from, 360); }

    static float smooth(float input) {
        float t = Math.clamp(input, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private static float horizontalDistance(Vector3 a, Vector3 b) {
        return (float) Math.hypot(a.x - b.x, a.z - b.z);
    }

    int plants() { return (feet[0].planted ? 1 : 0) + (feet[1].planted ? 1 : 0); }

    boolean planted(int index) { return feet[index].planted && weight > .96f; }

    long contact(int index) { return feet[index].contact; }
}
