package village.character;

import com.badlogic.gdx.math.Vector3;
import village.controls.TravelFrame;
import village.physics.*;

/** Fixed-step capsule travel, stair clearance and grounded/airborne transitions. */
final class HybridGroundMotion {
    private static final float DT = (float) PhysicsConfig.STEP;
    static final float SKIN = .018f;
    static final float MIN_NORMAL = .65f;
    static final int SURFACES = CollisionLayer.of(CollisionLayer.TERRAIN, CollisionLayer.STRUCTURE,
        CollisionLayer.KINEMATIC, CollisionLayer.VEGETATION);
    private final PhysicsWorld world;
    private final HybridSettings tuning;
    private final PhysicsShape.Capsule capsule;
    private final PhysicsQueries.Filter solid, surfaces;
    private final Vector3 horizontal = new Vector3(), input = new Vector3(), delta = new Vector3();
    private final Vector3 target = new Vector3(), raised = new Vector3();
    private final Vector3 platformVelocity = new Vector3(), supportPoint = new Vector3();
    final Vector3 normal = new Vector3(Vector3.Y);
    private final Vector3 impactVelocity = new Vector3();
    PhysicsQueries.Hit obstruction;
    boolean grounded, launched, steepContact;
    float vertical, landingSpeed, collisionSpeed;
    private float coyote, jumpBuffer;
    private PhysicsBody support;

    HybridGroundMotion(PhysicsWorld world, HybridSettings tuning, PhysicsShape.Capsule capsule, int id) {
        this.world = world;
        this.tuning = tuning;
        this.capsule = capsule;
        solid = new PhysicsQueries.Filter(CollisionLayer.SOLID,id,0,true);
        surfaces = new PhysicsQueries.Filter(SURFACES, id);
    }

    void step(Vector3 feet, float forward, float right, float yaw, boolean run, boolean jump) {
        launched = steepContact = false;
        landingSpeed = collisionSpeed = 0;
        obstruction = null;
        impactVelocity.setZero();
        jumpBuffer = jump ? .12f : Math.max(0, jumpBuffer - DT);
        coyote = grounded ? .09f : Math.max(0, coyote - DT);
        if (jumpBuffer > 0 && coyote > 0) {
            vertical = (float) Math.sqrt(-2 * world.gravityY() * tuning.jumpHeight());
            grounded = false;
            coyote = jumpBuffer = 0;
            launched = true;
        }

        TravelFrame.movement(forward, right, yaw, input).scl(run ? tuning.runSpeed() : tuning.walkSpeed());
        float acceleration = grounded ? (input.dot(horizontal) <= 0 ? tuning.braking() : tuning.acceleration())
            : tuning.airAcceleration();
        horizontal.add(delta.set(input).sub(horizontal).limit(acceleration * DT));
        delta.set(horizontal).scl(DT);
        if (grounded && support != null && support.spec().type() == PhysicsBody.Type.KINEMATIC
            && world.body(support.spec().id()) == support) {
            velocityAt(support, supportPoint, platformVelocity);
            delta.add(platformVelocity.x * DT, 0, platformVelocity.z * DT);
        }
        if (!delta.isZero(.00001f)) moveHorizontal(feet);

        float gravity = world.gravityY();
        float rise = vertical * DT + .5f * gravity * DT * DT;
        vertical += gravity * DT;
        float snap = grounded ? tuning.stepHeight() : 0;
        target.set(feet).add(0, rise - snap, 0);
        var hit = rise <= 0 ? supportCast(feet, target, solid) : cast(feet, target, solid);
        if (hit != null && rise <= 0) {
            if (!grounded) landingSpeed = -vertical;
            feet.y -= Math.max(0, hit.distance() - SKIN);
            setSupport(hit);
            vertical = 0;
        } else {
            grounded = false;
            support = null;
            var barrier = rise <= 0 ? cast(feet, target.set(feet).add(0, rise, 0), solid) : hit;
            if (barrier == null) feet.y += rise;
            else {
                feet.y += Math.copySign(Math.max(0, barrier.distance() - SKIN), rise);
                if (rise < 0 && barrier.normal().y > .12f) {
                    steepContact = true;
                    delta.set(0, rise, 0).mulAdd(barrier.normal(), -rise * barrier.normal().y);
                    target.set(feet).add(delta);
                    if (cast(feet, target, solid) == null) feet.set(target);
                }
                vertical = 0;
            }
        }
        if (obstruction == null) return;
        float inward = horizontal.dot(obstruction.normal());
        if (inward < 0) {
            horizontal.mulAdd(obstruction.normal(), -inward);
            horizontal.y = 0;
        }
    }

    private void moveHorizontal(Vector3 feet) {
        target.set(feet).add(delta);
        if (grounded && normal.y < .999f) {
            target.y -= (delta.x * normal.x + delta.z * normal.z) / normal.y;
        }
        var hit = cast(feet, target, solid);
        if (hit == null) {
            feet.set(target);
            return;
        }
        if (grounded && tryStep(feet)) return;

        obstruction = hit;
        var body = world.body(hit.id());
        velocityAt(body, hit.point(), platformVelocity);
        impactVelocity.set(horizontal).add(0, vertical, 0).sub(platformVelocity);
        collisionSpeed = Math.max(0, -impactVelocity.dot(hit.normal()));
        float remaining = 1 - Math.clamp((hit.distance() - SKIN) / feet.dst(target), 0, 1);
        feet.lerp(target, 1 - remaining);
        var n = hit.normal();
        delta.mulAdd(n, -Math.min(0, delta.dot(n))).scl(remaining);
        if (n.y < MIN_NORMAL) delta.y = 0;
        target.set(feet).add(delta);
        if (!delta.isZero(.00001f) && cast(feet, target, solid) == null) feet.set(target);
    }

    private boolean tryStep(Vector3 feet) {
        raised.set(feet).add(0, tuning.stepHeight() + SKIN, 0);
        if (cast(feet, raised, solid) != null) return false;
        target.set(raised).add(delta);
        if (cast(raised, target, solid) != null) return false;
        raised.set(target.x, feet.y - SKIN, target.z);
        var top = supportCast(target, raised, surfaces);
        if (top != null && top.distance() < tuning.stepHeight()) {
            target.y -= Math.max(0, top.distance() - SKIN);
        } else {
            // The rounded capsule reaches a riser before its centre crosses the edge.
            // Look under the leading edge and make sure the raised capsule can enter.
            raised.set(delta).nor().scl(capsule.radius() * .94f).add(target);
            var tread = world.queries().raycast(raised, raised.cpy().set(raised.x, feet.y, raised.z), surfaces);
            if (tread == null || tread.normal().y < MIN_NORMAL || tread.point().y <= feet.y + .001f) return false;
            target.y = tread.point().y + SKIN;
            top = tread;
        }
        if (target.y <= feet.y + .001f || target.y > feet.y + tuning.stepHeight() + SKIN) return false;
        for (var overlap : world.queries().overlap(capsule, center(target), solid)) {
            if (overlap.distance() < -.008f) return false;
        }
        feet.set(target);
        setSupport(top);
        return true;
    }

    private void setSupport(PhysicsQueries.Hit hit) {
        grounded = true;
        normal.set(hit.normal());
        support = world.body(hit.id());
        supportPoint.set(hit.point());
    }

    PhysicsPose center(Vector3 feet) {
        return PhysicsPose.at(feet.x, feet.y + capsule.radius() + capsule.shaftHeight() * .5f, feet.z);
    }

    private PhysicsQueries.Hit cast(Vector3 from, Vector3 to, PhysicsQueries.Filter filter) {
        if (from.epsilonEquals(to, .00001f)) return null;
        return world.queries().sweep(capsule, center(from), center(to), filter);
    }

    private PhysicsQueries.Hit supportCast(Vector3 from, Vector3 to, PhysicsQueries.Filter filter) {
        if (from.epsilonEquals(to, .00001f)) return null;
        return world.queries().sweepSupport(capsule, center(from), center(to), filter, MIN_NORMAL);
    }

    static void velocityAt(PhysicsBody body, Vector3 point, Vector3 out) {
        out.setZero();
        if (body != null && body.spec().type() != PhysicsBody.Type.STATIC) {
            var lever = point.cpy().sub(body.position(new Vector3()));
            body.angularVelocity(out).crs(lever).add(body.velocity(lever));
        }
    }
}
