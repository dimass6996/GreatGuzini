package village.physics;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.physics.bullet.dynamics.btConeTwistConstraint;
import com.badlogic.gdx.physics.bullet.dynamics.btHingeConstraint;
import com.badlogic.gdx.physics.bullet.dynamics.btTypedConstraint;

/** Owned by PhysicsWorld. Removing an attached body also removes the joint. */
public final class PhysicsJoint implements AutoCloseable {
    public sealed interface Limit permits Hinge, Cone {}
    /** Angles in radians. The frame's Z axis is the hinge axis. */
    public record Hinge(float low, float high) implements Limit {}
    /** Angles in radians. The frame's X axis is the twist axis. */
    public record Cone(float swingY,float swingZ,float twist) implements Limit {}

    final PhysicsWorld world;
    final int parent,child;
    final btTypedConstraint constraint;

    PhysicsJoint(PhysicsWorld world, PhysicsBody a, PhysicsBody b, Matrix4 inA, Matrix4 inB, Limit limit) {
        this.world=world;
        parent=a.spec().id();
        child=b.spec().id();
        if (limit instanceof Hinge angles) {
            var hinge=new btHingeConstraint(a.rigid,b.rigid,inA,inB,true);
            hinge.setLimit(angles.low,angles.high,.92f,.27f,.90f);
            constraint=hinge;
        } else {
            var angles=(Cone)limit;
            var cone=new btConeTwistConstraint(a.rigid,b.rigid,inA,inB);
            configureCone(cone,angles);
            cone.setDamping(.12f);
            constraint=cone;
        }
        constraint.setOverrideNumSolverIterations(26);
    }

    public void coneLimits(Cone limits) {
        if (constraint instanceof btConeTwistConstraint cone) configureCone(cone,limits);
        else throw new IllegalStateException("A hinge has no cone limits");
    }

    private static void configureCone(btConeTwistConstraint cone,Cone limits) {
        cone.setLimit(limits.swingZ,limits.swingY,limits.twist,.92f,.28f,.86f);
    }

    public float hingeAngle() {
        return constraint instanceof btHingeConstraint hinge ? hinge.getHingeAngle() : 0;
    }

    @Override public void close() { world.removeJoint(this); }
}
