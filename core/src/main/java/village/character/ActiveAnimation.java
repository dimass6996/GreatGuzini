package village.character;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;

import java.util.Map;

/** Authored clip selection and procedural layers. Produces targets for the physical motors. */
final class ActiveAnimation {
    enum Motion {
        IDLE("Idle"), TURN("Idle"), WALK("Walk"), RUN("Run"), PREPARE_JUMP("Idle"), JUMP("Jump"), FALLING("Jump"),
        LANDING("Jump"), INTERACT("Idle"), STUMBLE("Idle"), RAGDOLL("Idle"), RECOVERY("Idle");

        final String clip;
        Motion(String clip) { this.clip=clip; }
    }

    private final Quaternion look=new Quaternion(),localLook=new Quaternion(),bodyBasis=new Quaternion();
    private final Vector3 neck=new Vector3(),origin=new Vector3(),tip=new Vector3(),joint=new Vector3();
    private final Vector3 shoulder=new Vector3(),pole=new Vector3(),upper=new Vector3(),lower=new Vector3();
    private final Matrix4 frame=new Matrix4();
    private final TwoBoneIk ik=new TwoBoneIk();
    private final CharacterWardrobe.Actor visual;
    private String clip;

    ActiveAnimation(CharacterWardrobe.Actor visual) { this.visual=visual; }

    void reset() { clip=null; }

    void sample(Motion motion,boolean gesture,Map<String,Matrix4> goal,float dt) {
        String next=gesture && motion==Motion.IDLE?"Interact":motion==Motion.LANDING?"Idle":motion.clip;
        if (!next.equals(clip)) {
            visual.blendAnimation(next,!next.equals("Jump"),motion==Motion.LANDING?.08f:.16f);
            clip=next;
        }
        visual.update(dt);
        visual.poseGeometry().sampleAnimation(goal);
    }

    void reach(Ragdoll doll,Map<String,Matrix4> goal,ContextAction action,Vector3 pelvis,float yaw) {
        if (action==null || action.weight<=0) return;
        reach(doll.rig,goal,action,pelvis,yaw,false);
    }

    void reach(RagdollRig rig,Map<String,Matrix4> goal,ContextAction action,Vector3 pelvis,float yaw) {
        reach(rig,goal,action,pelvis,yaw,true);
    }

    private void reach(RagdollRig rig,Map<String,Matrix4> goal,ContextAction action,Vector3 pelvis,float yaw,
                       boolean direct) {
        if (action==null || action.weight<=0) return;
        rig.parts.getFirst().bind().getTranslation(origin).mul(goal.get("pelvis"));
        for (var socket:action.goals()) {
            String hand=socket.bone();
            boolean leg=hand.startsWith("foot.");
            if (!hand.startsWith("hand.") && !leg) continue;
            String side=hand.substring(hand.length()-2);
            String arm=(leg?"thigh":"upper_arm")+side, forearm=(leg?"shin":"forearm")+side;
            Vector3 a=rig.pivot(arm),b=rig.pivot(forearm),c=rig.pivot(hand);
            shoulder.set(a).mul(goal.get(leg?"pelvis":arm));
            upper.set(b).sub(a);
            lower.set(c).sub(b);
            socket.position(frame,tip).sub(pelvis).rotate(Vector3.Y,-yaw).add(origin);
            var handBind=rig.parts.get(rig.index.get(hand)).bind();
            handBind.getTranslation(neck).sub(c);
            // Put the palm, which sits past the wrist, on the interaction socket.
            if (!leg) tip.mulAdd(pole.set(tip).sub(shoulder).nor(),-neck.len()*.72f);
            neck.set(c).mul(goal.get(hand));
            // The legacy motors keep their authored wrist position as the reference.
            if (direct) tip.lerp(neck,1-action.weight);
            else tip.set(neck);
            if (direct && !leg && action.interaction.shoulderTravel()>0) {
                neck.set(tip).sub(shoulder);
                float excess=Math.max(0,neck.len()-upper.len()-lower.len()+.017f);
                neck.setLength(Math.min(action.interaction.shoulderTravel()*action.weight,excess));
                shoulder.add(neck);
                goal.get("clavicle"+side).trn(neck.scl(.65f));
            }
            if (leg) pole.set(0,.42f,1);
            else pole.set(side.equals(".L")?.70f:-.70f,-1,.19f);
            ik.solve(shoulder,tip,pole,upper.len(),lower.len(),joint,tip);
            ik.aim(goal.get(arm),a,shoulder,upper,joint,action.weight);
            ik.aim(goal.get(forearm),b,joint,lower,tip,action.weight);
            if (leg) localLook.idt();
            else localLook.setFromCross(lower.nor(),neck.set(tip).sub(joint).nor());
            goal.get(hand).set(tip,localLook).translate(-c.x,-c.y,-c.z);
        }
    }

    Quaternion gaze(RagdollRig rig,Map<String,Matrix4> goal,float heading,float viewYaw,float pitch) {
        float relativeYaw=Math.clamp((float)Math.IEEEremainder(viewYaw-heading,360),-36,36);
        float neckPitch=Math.clamp(pitch*.65f,-31,22);
        localLook.setFromAxis(Vector3.Y,relativeYaw).mul(bodyBasis.setFromAxis(Vector3.X,-neckPitch));
        var head=rig.parts.get(rig.index.get("head"));
        var pivot=rig.links.get(1).pivot();
        neck.set(pivot).mul(goal.get("head"));
        goal.get("head").set(neck,localLook).translate(-pivot.x,-pivot.y,-pivot.z);
        head.bind().getRotation(bodyBasis,true);
        return look.setFromAxis(Vector3.Y,heading).mul(localLook).mul(bodyBasis);
    }
}
