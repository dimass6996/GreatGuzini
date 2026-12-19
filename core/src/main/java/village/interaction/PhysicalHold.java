package village.interaction;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import village.physics.PhysicsBody;
import village.physics.PhysicsWorld;

import java.util.Objects;

/** A bounded force controller for one dynamic object. Call once per fixed physics tick. */
public final class PhysicalHold {
    private final PhysicsWorld world;
    private final int bodyId;
    private final float maxForce, maxTorque, breakDistance, breakDelay;
    private final Vector3 point = new Vector3(), velocity = new Vector3(), force = new Vector3();
    private final Vector3 angularVelocity = new Vector3(), axis = new Vector3(), torque = new Vector3();
    private final Matrix4 transform = new Matrix4();
    private final Quaternion current = new Quaternion(), difference = new Quaternion(), inverse = new Quaternion();
    private float overreach;
    private boolean attached = true;

    public PhysicalHold(PhysicsWorld world, int bodyId, float maxForce, float maxTorque,
                        float breakDistance, float breakDelay) {
        this.world = Objects.requireNonNull(world);
        var body = Objects.requireNonNull(world.body(bodyId));
        if (body.spec().type() != PhysicsBody.Type.DYNAMIC || !positive(maxForce) || !positive(maxTorque)
            || !positive(breakDistance) || !positive(breakDelay)) throw new IllegalArgumentException("Invalid hold");
        this.bodyId = bodyId;
        this.maxForce = maxForce;
        this.maxTorque = maxTorque;
        this.breakDistance = breakDistance;
        this.breakDelay = breakDelay;
    }

    public boolean attached() { return attached; }
    public float force() { return force.len(); }
    public void release() { attached = false; force.setZero(); }

    /** Target is the desired body centre in world space. No pose is assigned to the body. */
    public void step(Vector3 target, Quaternion orientation, Vector3 targetVelocity, float dt) {
        if (!attached) return;
        if (!(dt > 0 && Float.isFinite(dt))) throw new IllegalArgumentException("Invalid step");
        var body = world.body(bodyId);
        if (body == null) { release(); return; }
        body.position(point);
        float distance = point.dst(target);
        overreach = distance > breakDistance ? overreach + dt : Math.max(0, overreach - dt * 2);
        if (overreach >= breakDelay) { release(); return; }
        float mass = body.mass();
        body.velocity(velocity);
        float response = 1f / (1 + mass * .055f);
        force.set(target).sub(point).scl(mass * 125 * response)
            .mulAdd(velocity.sub(targetVelocity), -mass * 19 * (float)Math.sqrt(response))
            .add(0, -world.gravityY() * mass, 0).limit(maxForce);
        world.forceAt(bodyId, force, point);
        body.transform(transform).getRotation(current, true);
        difference.set(orientation).mul(inverse.set(current).conjugate()).nor();
        if (difference.w < 0) difference.mul(-1);
        float angle = difference.getAxisAngleRad(axis);
        body.angularVelocity(angularVelocity);
        torque.set(axis).scl(angle * 95 * response).mulAdd(angularVelocity, -15 * (float)Math.sqrt(response));
        inverse.transform(torque);
        Vector3 inertia = body.localInertia();
        torque.scl(inertia.x, inertia.y, inertia.z);
        current.transform(torque);
        torque.limit(maxTorque);
        world.torque(bodyId, torque);
    }

    private static boolean positive(float value) { return Float.isFinite(value) && value > 0; }
}
