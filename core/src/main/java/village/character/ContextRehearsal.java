package village.character;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;

import java.util.ArrayList;
import java.util.List;

/** Context-pose examples played on the existing hybrid character. */
final class ContextRehearsal {
    private enum Move {
        REACH("Протянуть правую руку",.0f,9,0,false,false),
        REACH_BOTH("Протянуть обе руки",.0f,11,0,true,false),
        PICK_LOW("Наклон к предмету",.15f,25,0,false,false),
        CROUCH("Присесть",.20f,16,0,false,false),
        SIT("Сесть",.28f,4,0,false,false),
        STAND("Встать",.0f,0,0,false,false),
        HOLD("Держать одной рукой",.0f,0,0,false,true),
        CARRY("Нести двумя руками",.0f,2,0,true,true),
        PUSH("Толкнуть",.075f,21,0,true,false),
        RECOVER("Вернуть равновесие",.08f,-8,-16,true,false);

        final String label;
        final float down,lean,roll;
        final boolean both,moving;
        Move(String label,float down,float lean,float roll,boolean both,boolean moving) {
            this.label=label;this.down=down;this.lean=lean;this.roll=roll;this.both=both;this.moving=moving;
        }
    }

    private int index;
    private ContextAction action,pending;
    private String label;

    String next(CharacterPhysicsActor actor) {
        var move=Move.values()[index++%Move.values().length];
        if (action!=null) action.release();
        pending=move==Move.STAND?null:make(actor,move);
        label=move.label;
        return label;
    }

    void update(CharacterPhysicsActor actor) {
        if (pending!=null && actor.startAction(pending)) {
            action=pending;
            pending=null;
        }
    }

    private ContextAction make(CharacterPhysicsActor actor,Move move) {
        float angle=actor.yaw(), scale=actor.height()/1.72f;
        Vector3 position=actor.feet(new Vector3());
        ContextAction.Frame frame=out->out.setToTranslation(move.moving?actor.feet(new Vector3()):position)
            .rotate(Vector3.Y,move.moving?actor.yaw():angle);
        List<ContextAction.Goal> goals=new ArrayList<>(4);
        if (move==Move.SIT) {
            goals.add(new ContextAction.Goal("foot.L",frame,new Vector3(.26f,.12f,.33f).scl(scale),.25f));
            goals.add(new ContextAction.Goal("foot.R",frame,new Vector3(-.26f,.12f,.33f).scl(scale),.25f));
        }
        if (move!=Move.CROUCH && move!=Move.SIT) {
            float y=move==Move.PICK_LOW?.45f:move==Move.PUSH?1.00f:.84f;
            float z=move==Move.PICK_LOW?.54f:move.moving?.45f:move==Move.PUSH?.73f:.66f;
            float spread=move==Move.RECOVER?.72f:.40f;
            goals.add(new ContextAction.Goal("hand.R",frame,new Vector3(-spread,y,z).scl(scale),.35f));
            if (move.both) goals.add(new ContextAction.Goal("hand.L",frame,new Vector3(spread,y,z).scl(scale),.35f));
        }
        return new ContextAction(new ContextAction.Interaction() {
            @Override public List<ContextAction.Goal> goals() { return goals; }
            @Override public boolean available() { return actor.state()==CharacterPhysicsActor.State.HYBRID; }
            @Override public float facing(float fallback) { return move.moving?actor.yaw():angle; }
            @Override public ContextAction.Posture posture() { return new ContextAction.Posture(move.down*scale,move.lean,move.roll); }
            @Override public boolean allowsMovement() { return move.moving; }
            @Override public void engage() {}
            @Override public boolean complete() { return false; }
            @Override public float timeout() { return Float.POSITIVE_INFINITY; }
        });
    }
}
