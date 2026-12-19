package village.physics;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.physics.bullet.dynamics.btRigidBody;
import com.badlogic.gdx.physics.bullet.linearmath.btDefaultMotionState;

import java.util.Objects;

public final class PhysicsBody {
    public enum Type { STATIC, DYNAMIC, KINEMATIC }

    public record Spec(int id, Type type, PhysicsShape shape, PhysicsPose pose, float mass, PhysicsMaterial material,
                       CollisionLayer layer, int collisionMask, float ccdRadius) {
        public Spec {
            Objects.requireNonNull(type);
            Objects.requireNonNull(shape);
            Objects.requireNonNull(pose);
            Objects.requireNonNull(material);
            Objects.requireNonNull(layer);
            if (id <= 0 || !Float.isFinite(mass) || (type == Type.DYNAMIC ? mass <= 0 : mass != 0)
                || (type != Type.STATIC && shape.staticOnly()) || (layer.detectsOnly() && type == Type.DYNAMIC)
                || (collisionMask & ~CollisionLayer.ALL) != 0 || !Float.isFinite(ccdRadius) || ccdRadius < 0
                || (ccdRadius > 0 && type != Type.DYNAMIC))
                throw new IllegalArgumentException("Invalid body specification " + id);
        }

        public Spec(int id, Type type, PhysicsShape shape, PhysicsPose pose, float mass, PhysicsMaterial material,
                    CollisionLayer layer) {
            this(id, type, shape, pose, mass, material, layer, layer.mask(), 0);
        }
    }

    public record State(int id, PhysicsPose pose, PhysicsShape.Point velocity, PhysicsShape.Point angularVelocity, boolean active) {}

    final btRigidBody rigid;
    final btDefaultMotionState motion;
    private final Spec spec;
    private float mass;
    private PhysicsMaterial material;
    private final Matrix4 current = new Matrix4(), previous = new Matrix4();
    private final Quaternion before = new Quaternion(), after = new Quaternion();
    private final Vector3 position = new Vector3(), target = new Vector3();
    private boolean closed;

    PhysicsBody(Spec spec, btRigidBody rigid, btDefaultMotionState motion) {
        this.spec = spec;
        this.mass=spec.mass();
        this.material=spec.material();
        this.rigid = rigid;
        this.motion = motion;
        spec.pose().matrix(current);
        previous.set(current);
    }

    public Spec spec() { return spec; }
    public float mass() { return mass; }

    public Vector3 localInertia() {
        checkOpen();
        return rigid.getLocalInertia();
    }
    public PhysicsMaterial material() { return material; }

    void updateMassAndMaterial(float mass,PhysicsMaterial material) {
        this.mass=mass;
        this.material=material;
    }

    boolean advance() {
        previous.set(current);
        rigid.getWorldTransform(current);
        if (validState()) return true;
        current.set(previous);
        return false;
    }

    private boolean validState() {
        for (float value:current.val) if (!Float.isFinite(value)) return false;
        current.getRotation(after,true);
        float orientation=after.len2();
        return Float.isFinite(orientation) && orientation>1e-12f
            && Float.isFinite(rigid.getLinearVelocity().len2()) && Float.isFinite(rigid.getAngularVelocity().len2());
    }

    public Matrix4 interpolate(float alpha, Matrix4 out) {
        checkOpen();
        previous.getTranslation(position);
        current.getTranslation(target);
        previous.getRotation(before);
        current.getRotation(after);
        return out.set(position.lerp(target, alpha), before.slerp(after, alpha));
    }

    public Vector3 position(Vector3 out) {
        checkOpen();
        return current.getTranslation(out);
    }

    public Vector3 velocity(Vector3 out) {
        checkOpen();
        out.set(rigid.getLinearVelocity());
        return out;
    }

    public Vector3 angularVelocity(Vector3 out) {
        checkOpen();
        return out.set(rigid.getAngularVelocity());
    }

    /** Latest fixed-tick pose, for simulation systems that need chassis-local coordinates. */
    public Matrix4 transform(Matrix4 out) {
        checkOpen();
        return out.set(current);
    }

    public boolean active() {
        checkOpen();
        return rigid.isActive();
    }

    public State state() {
        current.getTranslation(position);
        current.getRotation(after);
        var pose = new PhysicsPose(position.x, position.y, position.z, after.x, after.y, after.z, after.w);
        var linear = velocity(target);
        var velocity = new PhysicsShape.Point(linear.x, linear.y, linear.z);
        target.set(rigid.getAngularVelocity());
        return new State(spec.id(), pose, velocity, new PhysicsShape.Point(target.x, target.y, target.z), active());
    }

    void dispose() {
        closed = true;
        rigid.dispose();
        if (motion != null) motion.dispose();
    }

    private void checkOpen() {
        if (closed) throw new IllegalStateException("Body has been removed");
    }
}
