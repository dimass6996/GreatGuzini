package village.character;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;

import java.util.List;

/** A target is resolved in its object's current frame on each physical tick. */
public final class ContextAction {
    enum Phase { REACH, ENGAGE, RELEASE, COMPLETE, CANCELLED }

    @FunctionalInterface
    public interface Frame {
        Matrix4 resolve(Matrix4 out);
    }

    public record Goal(String bone,Frame frame,Vector3 localPoint,float tolerance) {
        public Vector3 position(Matrix4 matrix,Vector3 out) {
            return out.set(localPoint).mul(frame.resolve(matrix));
        }
    }

    public record Posture(float lower,float lean,float roll) {
        public static final Posture NEUTRAL=new Posture(0,0,0);
    }

    public interface Interaction {
        List<Goal> goals();
        boolean available();
        float facing(float fallback);
        void engage();
        boolean complete();
        default Posture posture() { return Posture.NEUTRAL; }
        default boolean releaseOnEngage() { return false; }
        default float reachWeight() { return 1; }
        default float shoulderTravel() { return 0; }
        default boolean allowsMovement() { return false; }
        default boolean interruptible() { return true; }
        default float timeout() { return 4; }
        default void cancel() {}
    }

    final Interaction interaction;
    private final Matrix4 matrix=new Matrix4();
    private final Vector3 position=new Vector3(),physical=new Vector3();
    Phase phase=Phase.REACH;
    float weight;
    private float elapsed,hold;
    float closest=Float.POSITIVE_INFINITY;

    public ContextAction(Interaction interaction) { this.interaction=interaction; }

    public boolean finished() { return phase==Phase.COMPLETE || phase==Phase.CANCELLED; }

    public boolean completed() { return phase==Phase.COMPLETE; }

    public void release() {
        if (!finished() && interaction.interruptible()) phase=Phase.RELEASE;
    }

    public void cancel() {
        if (!finished() && interaction.interruptible()) {
            phase=Phase.CANCELLED;
            interaction.cancel();
        }
    }

    List<Goal> goals() { return interaction.goals(); }

    @FunctionalInterface
    interface BodyPoint {
        public Vector3 position(String bone, Vector3 out);
    }

    void step(Ragdoll doll,float dt) {
        step((bone,out) -> doll.body(bone).position(out),dt);
    }

    void step(BodyPoint body,float dt) {
        elapsed+=dt;
        if (phase==Phase.COMPLETE || phase==Phase.CANCELLED) return;
        if (phase==Phase.RELEASE) {
            weight=Math.max(0,weight-dt*5);
            if (weight==0) phase=Phase.COMPLETE;
            return;
        }
        if (phase==Phase.ENGAGE) {
            if (interaction.releaseOnEngage()) weight=Math.max(0,weight-dt*7);
            else {
                float target=Math.clamp(interaction.reachWeight(),0,1);
                weight+=Math.clamp(target-weight,-dt*5,dt*5);
            }
            if (interaction.complete()) phase=Phase.RELEASE;
            else if (elapsed>interaction.timeout() || !interaction.available()) cancel();
            return;
        }
        weight=Math.min(1,weight+dt*5);
        boolean near=true;
        for (var goal:goals()) {
            float distance=goal.position(matrix,position).dst(body.position(goal.bone(),physical));
            closest=Math.min(closest,distance);
            near&=distance<=goal.tolerance();
        }
        hold=near && weight>.85f?hold+dt:0;
        if (hold>.065f && interaction.available()) {
            interaction.engage();
            phase=Phase.ENGAGE;
        } else if (elapsed>2.6f || !interaction.available()) cancel();
    }
}
