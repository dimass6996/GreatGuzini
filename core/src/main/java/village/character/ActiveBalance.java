package village.character;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.ConvexHull;
import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import village.physics.PhysicsBody;
import village.physics.PhysicsConfig;
import village.physics.PhysicsWorld;
import village.physics.CollisionLayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Contact-driven support and bounded virtual muscles for the dynamic articulation. */
final class ActiveBalance {
    private static final float DT=(float)PhysicsConfig.STEP;
    private static final float WALKABLE_NORMAL=.78f;

    static final class Foot {
        final PhysicsBody body;
        final Vector3 point=new Vector3(),position=new Vector3(),plant=new Vector3(),normal=new Vector3(Vector3.Y);
        private final Vector3 contactNormal=new Vector3();
        final List<Vector3> patch=new ArrayList<>(4);
        float absent=1,yaw;
        boolean grounded;
        float grip;

        Foot(Ragdoll doll,String name,float yaw) {
            body=doll.body(name);
            this.yaw=yaw;
            body.position(plant);
        }

        void read(PhysicsWorld world) {
            body.position(position);
            point.setZero();
            contactNormal.setZero();
            patch.clear();
            grip=0;
            for (var contact:world.queries().contacts(body.spec().id(),CollisionLayer.SOLID&~CollisionLayer.CHARACTER.bit())) {
                var hit=contact.surface();
                if (hit.normal().y<WALKABLE_NORMAL) continue;
                patch.add(hit.point());
                point.add(hit.point());
                contactNormal.add(hit.normal());
                grip=Math.max(grip,hit.material().friction()*body.material().friction());
            }
            grounded=!patch.isEmpty();
            if (grounded && absent>.10f) lock(yaw);
            absent=grounded?0:absent+DT;
            if (grounded) point.scl(1f/patch.size());
        }

        void lock(float heading) {
            plant.set(position);
            normal.set(contactNormal).nor();
            yaw=heading;
        }
    }

    final Foot[] feet;
    final Vector3 center=new Vector3(),support=new Vector3();
    private final ConvexHull hull=new ConvexHull();
    private final FloatArray contactPoints=new FloatArray(24);
    FloatArray supportOutline=contactPoints;
    private final Vector3 velocity=new Vector3(),pelvisPoint=new Vector3(),temp=new Vector3(),force=new Vector3();
    private final Vector3 tilt=new Vector3(),linear=new Vector3(),axis=new Vector3(),angular=new Vector3();
    private final Quaternion rotation=new Quaternion(),error=new Quaternion(),local=new Quaternion();
    private final Matrix4 matrix=new Matrix4();
    private final PhysicsWorld world;
    private final RagdollSettings tuning;
    private final Ragdoll doll;
    private final PhysicsBody pelvis,chest;
    final ActiveGait gait;
    ActiveAnimation.Motion motion=ActiveAnimation.Motion.IDLE;
    private final Vector3 middle=new Vector3(),previousVelocity=new Vector3(),captureStep=new Vector3();
    private final boolean[] loaded=new boolean[2];
    private final float standHeight,stature;
    private float floorHeight,verticalHelp,replantCompression;
    private boolean floorKnown;
    float verticalHelp() { return verticalHelp; }
    private float grace=.24f,unsupported,unstable,engagement,landing,pelvisTone=1;
    private static final float PREP_TIME=.116f, LAND_TIME=.25f;
    private float airborneTime,preparation,buffer,impactTimer,landingCompression,descent;
    private boolean airborne;

    ActiveBalance(PhysicsWorld world,Ragdoll doll,RagdollSettings tuning,float stature,float yaw) {
        this.world=world;
        this.doll=doll;
        this.tuning=tuning;
        this.stature=stature;
        pelvis=doll.body("pelvis");
        chest=doll.body("chest");
        feet=new Foot[]{new Foot(doll,"foot.L",yaw),new Foot(doll,"foot.R",yaw)};
        gait=new ActiveGait(world,doll.rig,tuning,yaw);
        standHeight=gait.standHeight();
    }

    int contacts() { return (feet[0].grounded?1:0)+(feet[1].grounded?1:0); }

    boolean step(Map<String,Matrix4> goal,float yaw,float forward,float right,float muscles,
                 ActiveAnimation animation,float viewYaw,float pitch,boolean gesture,boolean run,boolean jump,ContextAction action) {
        for (var foot:feet) foot.read(world);
        doll.center(center);
        velocity.setZero();
        for (var body:doll.bodies) velocity.mulAdd(body.velocity(temp),body.mass()/tuning.mass);
        pelvis.position(pelvisPoint);
        grace-=DT;
        engagement+=(Math.min(1.35f,tuning.strength*muscles)-engagement)*.16f;
        int contacts=contacts();
        unsupported=contacts==0?unsupported+DT:0;

        updateJump(jump,contacts);
        for (int i=0;i<feet.length;i++) {
            var foot=feet[i];
            // A collision or a low-friction surface can displace an entire
            // plant. Capture the resulting contact once it is outside this leg's reach.
            if (i!=gait.swing && foot.grounded && temp.set(foot.position).sub(foot.plant).scl(1,0,1).len()
                >Math.max(.115f,gait.legLength()*.38f)) foot.lock(foot.yaw);
        }
        middle.set(feet[0].plant).lerp(feet[1].plant,.5f);
        captureStep.setZero();
        if (!airborne && preparation==0 && unstable>.075f && contacts>0) {
            captureStep.set(center).sub(middle).mulAdd(temp.set(velocity).sub(gait.speed),.20f).y=0;
            captureStep.limit(gait.legLength()*.72f);
        }
        if (!airborne && preparation==0 && landing<=.14f)
            gait.step(feet,pelvisPoint,yaw,viewYaw,forward,right,run && forward>=0,captureStep);

        int supports=readSupport();
        float upright=Vector3.Y.dot(axis.set(Vector3.Y).rot(chest.transform(matrix)));
        float flatError=distanceToSupport();
        float steeringError=temp.set(velocity).sub(gait.speed).scl(1,0,1).len();
        float instantaneous=temp.set(velocity).sub(previousVelocity).scl(1,0,1).len();
        previousVelocity.set(velocity);
        if (!airborne && grace<=0 && landing==0 && instantaneous>2.20f*tuning.fallThreshold)
            impactTimer=.16f;
        else impactTimer=Math.max(0,impactTimer-DT);

        boolean tilted=upright<.80f;
        boolean low=supports>0 && pelvisPoint.y<support.y+standHeight*(preparation>0?.43f:.55f);
        boolean missed=flatError>stature*.24f*tuning.fallThreshold && (tilted || low || steeringError>1.43f);
        boolean collapsed=upright<.51f || supports>0 && pelvisPoint.y<support.y+standHeight*.36f;
        boolean struggling=!airborne && (missed || collapsed || impactTimer>0);
        unstable=struggling?unstable+DT:Math.max(0,unstable-DT*1.7f);
        boolean failedRecovery=unstable>.34f && (collapsed || steeringError>1.10f || tilted);
        boolean heavyImpact=impactTimer>0 && unstable>.078f && (tilted || steeringError>2.05f);
        if (grace<=0 && (heavyImpact || failedRecovery || (!airborne && unsupported>.34f) ||
            airborne && airborneTime>1.45f)) return false;

        if (impactTimer>0 || unstable>.085f) motion=ActiveAnimation.Motion.STUMBLE;
        else if (preparation>0) motion=ActiveAnimation.Motion.PREPARE_JUMP;
        else if (airborne) motion=airborneTime<=DT || velocity.y>.25f?ActiveAnimation.Motion.JUMP:ActiveAnimation.Motion.FALLING;
        else if (landing>0) motion=ActiveAnimation.Motion.LANDING;
        else if (unsupported>.10f) motion=ActiveAnimation.Motion.FALLING;
        else if (action!=null) motion=ActiveAnimation.Motion.INTERACT;
        else if (gait.speed.len2()>.018f || gait.swing>=0) motion=run && forward>=0
            ?ActiveAnimation.Motion.RUN:ActiveAnimation.Motion.WALK;
        else motion=ActiveAnimation.Motion.IDLE;

        animation.sample(motion,gesture,goal,DT);

        verticalHelp=0;
        if (supports>0 && !airborne) {
            supportPelvis(supports,yaw,run,upright,action);
        }
        if (airborne) {
            floorKnown=false;
            upright(pelvis,yaw,Vector3.Zero,.42f);
            upright(chest,yaw,Vector3.Zero,.35f);
        }
        if (gait.swing>=0 && !airborne && supports>0) swingFoot();

        if (airborne) {
            float tuck=Math.clamp((1-Math.abs(velocity.y)/3.45f)*.38f,.04f,.38f);
            gait.adapt(feet,goal,pelvisPoint,yaw,tuck,true);
        } else {
            // The authored legs contain stretches and foot rolls that cannot be
            // tracked by hinges. Resolve both ankle targets against the actual pelvis frame.
            var targetPelvis=goal.get("pelvis");
            pelvis.transform(matrix).getRotation(rotation,true);
            rotation.mulLeft(local.setFromAxis(Vector3.Y,-yaw));
            doll.rig.parts.getFirst().bind().getTranslation(axis);
            targetPelvis.set(axis,rotation).translate(-axis.x,-axis.y,-axis.z);
            gait.adapt(feet,goal,pelvisPoint,yaw,0,false);
        }
        if (supports>0 && !airborne) balanceArms(goal,yaw);
        animation.reach(doll,goal,action,pelvisPoint,yaw);
        if (action!=null && supports>0 && !airborne) reachForce(action);
        doll.activeTargets(animation.gaze(doll.rig,goal,yaw,viewYaw,pitch),motion,gait.swing,gesture || action!=null);
        doll.step(goal,true,muscles,true);
        return true;
    }

    private void supportPelvis(int supports,float yaw,boolean run,float upright,ContextAction action) {
        float stride=gait.speed.len();
        float sway=gait.sway()*tuning.gait.sway;
        float transfer=gait.swing>=0?.20f:0;
        temp.set(middle).lerp(support,transfer).mulAdd(gait.speed,.14f);
        linear.set(temp).sub(center).scl(stride>.12f?7:15)
            .mulAdd(velocity,-10.0f).mulAdd(gait.speed,11.8f).y=0;
        linear.limit(6.7f*tuning.balance);
        tilt.set(linear).scl(.006f).mulAdd(gait.speed,.036f)
            .add(temp.set(-.057f*sway,0,0).rotate(Vector3.Y,yaw)).limit(.13f);

        if (!floorKnown) floorHeight=support.y;
        else floorHeight+=(support.y-floorHeight)*.20f;
        floorKnown=true;
        float replant=gait.regainingPlant()?gait.legLength()*.14f:0;
        replantCompression+=(replant-replantCompression)*.22f;
        float crouch=Math.min(.025f,stride*.016f)+replantCompression;
        if (preparation>0) crouch+=Math.min(.075f,standHeight*.16f)*(1-preparation/PREP_TIME);
        crouch+=landingCompression*landing/LAND_TIME;
        float desiredHeight=floorHeight+standHeight*tuning.gait.pelvisHeight-crouch
            +gait.legLength()*.027f*gait.bounce()*tuning.gait.sway;
        float stability=Math.clamp((upright-.44f)/.47f,0,1)*Math.clamp(1-unstable*1.7f,0,1);
        if (impactTimer>0) stability*=.57f;
        float gravity=-world.gravityY();
        float spring=115*(desiredHeight-pelvisPoint.y);
        float damper=-pelvis.velocity(temp).y*(tuning.gait.damping+(landing>0?5:0));
        float acceleration=Math.clamp((gravity+spring+damper)*tuning.gait.support,0,gravity*tuning.gait.forceLimit);
        verticalHelp=acceleration*tuning.mass*stability*Math.min(1,engagement);

        force.set(linear).scl(tuning.mass*engagement*.37f).limit(tuning.mass*(run?2.8f:2.35f));
        force.y=verticalHelp;
        world.forceAt(pelvis.spec().id(),force,pelvisPoint);
        float posture=motion==ActiveAnimation.Motion.STUMBLE?1.12f:action!=null?1.10f:1;
        upright(pelvis,yaw,tilt,posture);
        upright(chest,yaw,tilt,.81f*posture);
        for (int i=0;i<feet.length;i++) {
            var foot=feet[i];
            if (!loaded[i]) continue;
            // Keep a share of the weight on the soles, so the ground's friction
            // and collision response can transmit the push and hold the plant.
            float pressure=gravity*.20f;
            force.set(linear).scl(.48f).limit(pressure*foot.grip*.9f);
            force.y=pressure;
            force.scl(tuning.mass*stability*engagement/supports);
            transfer(foot,force);
            force.set(foot.plant).sub(foot.position).scl(26*tuning.mass)
                .mulAdd(foot.body.velocity(temp),-2.2f*tuning.mass).scl(1,0,1);
            force.limit(tuning.mass*foot.grip*4.5f/supports).scl(stability*engagement);
            world.forceAt(foot.body.spec().id(),force,foot.position);
            stabilizeSole(foot,foot.yaw,foot.normal,1.35f);
        }
    }

    private void swingFoot() {
        var foot=feet[gait.swing];
        force.set(gait.target).sub(foot.position).scl(440)
            .mulAdd(foot.body.velocity(temp).sub(gait.targetVelocity),-23);
        if (foot.grounded && gait.phase()<.40f) force.y+=37;
        if (gait.regainingPlant()) force.y-=Math.clamp((gait.phase()-.72f)*130,0,35);
        float vertical=Math.clamp(force.y,-72,132);
        force.y=0;
        force.limit(82);
        force.y=vertical;
        force.scl(foot.body.mass()*engagement);
        world.forceAt(foot.body.spec().id(),force,foot.position);
        stabilizeSole(foot,gait.swingYaw(),gait.swingNormal(),1.15f);
    }

    private void stabilizeSole(Foot foot,float yaw,Vector3 normal,float gain) {
        tilt.set(normal).scl(1/Math.max(.78f,normal.y)).sub(Vector3.Y);
        upright(foot.body,yaw,tilt,gain*tuning.gait.ankles);
    }

    private void updateJump(boolean jump,int contacts) {
        landing=Math.max(0,landing-DT);
        if (airborne) {
            airborneTime+=DT;
            descent=Math.max(descent,-velocity.y);
            if (airborneTime>.18f && contacts>0 && velocity.y<.35f) {
                airborne=false;
                landing=LAND_TIME;
                landingCompression=Math.clamp(descent*.023f,.055f,.116f);
                for (var foot:feet) if (foot.grounded) foot.lock(foot.yaw);
            }
            return;
        }
        buffer=jump?.19f:Math.max(0,buffer-DT);
        if (preparation>0) {
            if (contacts==0) {
                if (unsupported>.08f) preparation=0;
                return;
            }
            preparation=Math.max(0,preparation-DT);
            if (preparation>0) return;
            float launch=(float)Math.sqrt(-2*world.gravityY()*tuning.jumpHeight)+.08f;
            float change=Math.max(0,launch-velocity.y);
            // Give each segment the same vertical delta-v. The total impulse
            // is the skeleton's mass times that delta-v.
            for (var body:doll.bodies)
                world.impulseAt(body.spec().id(),force.set(0,body.mass()*change,0),body.position(temp));
            airborne=true;
            airborneTime=descent=0;
            return;
        }
        if (buffer>0 && contacts>0 && grace<=0 && landing<=.035f && unstable<.13f && engagement>.3f) {
            preparation=PREP_TIME;
            buffer=0;
            gait.interrupt();
        }
    }

    private int readSupport() {
        int count=0;
        support.setZero();
        for (int i=0;i<feet.length;i++) {
            var foot=feet[i];
            loaded[i]=foot.grounded && (i!=gait.swing || !feet[1-i].grounded);
            if (!loaded[i]) continue;
            support.add(foot.plant.x,foot.point.y,foot.plant.z);
            count++;
        }
        if (count>0) support.scl(1f/count);
        return count;
    }

    private void reachForce(ContextAction action) {
        for (var target:action.goals()) {
            var limb=doll.body(target.bone());
            limb.position(axis);
            force.set(target.position(matrix,temp)).sub(axis).scl(285)
                .mulAdd(limb.velocity(temp),-18).limit(tuning.mass*1.14f);
            force.scl(action.weight*engagement*tuning.tone.get("upper_arm"));
            world.forceAt(limb.spec().id(),force,axis);
            world.forceAt(chest.spec().id(),force.scl(-1),chest.position(temp));
        }
    }

    private void balanceArms(Map<String,Matrix4> goal,float yaw) {
        temp.set(linear).rotate(Vector3.Y,-yaw);
        float counterRoll=Math.clamp(temp.x*3,-12,12);
        float counterPitch=Math.clamp(-temp.z*1.65f,-7,7);
        float swing=gait.armPhase()*Math.min(17,gait.speed.len()*14);
        for (var joint:doll.joints) {
            String name=joint.spec.bone();
            if (!name.startsWith("upper_arm")) continue;
            var arm=goal.get(name);
            var pivot=axis.set(joint.spec.pivot()).mul(arm);
            float armSwing=name.endsWith(".L")?swing:-swing;
            rotation.setFromAxis(Vector3.Z,counterRoll).mul(error.setFromAxis(Vector3.X,counterPitch+armSwing));
            matrix.set(pivot,rotation).translate(-pivot.x,-pivot.y,-pivot.z);
            String side=name.substring(name.length()-2);
            arm.mulLeft(matrix);
            goal.get("forearm"+side).mulLeft(matrix);
            goal.get("hand"+side).mulLeft(matrix);
        }
    }

    private float distanceToSupport() {
        contactPoints.clear();
        for (int i=0;i<feet.length;i++) if (loaded[i]) {
            for (var point:feet[i].patch) contactPoints.add(point.x,point.z);
        }
        if (contactPoints.size==0) {
            supportOutline=contactPoints;
            return 0;
        }
        if (contactPoints.size==2) {
            supportOutline=contactPoints;
            return temp.set(center.x-contactPoints.get(0),0,center.z-contactPoints.get(1)).len();
        }
        supportOutline=hull.computePolygon(contactPoints,false);
        float min=Float.POSITIVE_INFINITY;
        boolean positive=false,negative=false;
        for (int i=0;i<supportOutline.size-2;i+=2) {
            float x=supportOutline.get(i),z=supportOutline.get(i+1);
            axis.set(supportOutline.get(i+2)-x,0,supportOutline.get(i+3)-z);
            temp.set(center.x-x,0,center.z-z);
            float cross=axis.x*temp.z-axis.z*temp.x;
            positive|=cross>0;
            negative|=cross<0;
            float t=Math.clamp(temp.dot(axis)/Math.max(.000001f,axis.len2()),0,1);
            min=Math.min(min,temp.mulAdd(axis,-t).len2());
        }
        return supportOutline.size>6 && !(positive&&negative)?0:(float)Math.sqrt(min);
    }

    private void transfer(Foot foot,Vector3 load) {
        world.forceAt(pelvis.spec().id(),load,pelvisPoint);
        world.forceAt(foot.body.spec().id(),load.scl(-1),foot.position);
    }

    private void upright(PhysicsBody body,float yaw,Vector3 lean,float gain) {
        rotation.setFromAxis(Vector3.Y,yaw);
        local.setFromCross(Vector3.Y,axis.set(lean).add(Vector3.Y).nor());
        rotation.mulLeft(local);
        body.transform(matrix).getRotation(local,true);
        error.set(rotation).mul(local.conjugate()).nor();
        if (error.w<0) error.mul(-1);
        axis.set(error.x,error.y,error.z).scl(2);
        body.angularVelocity(angular);
        var motor=tuning.muscles.get("pelvis");
        boolean isPelvis=body==pelvis;
        boolean isFoot=body==feet[0].body || body==feet[1].body;
        float stiffness=isPelvis?motor.spring():isFoot?530:126;
        float damping=isPelvis?motor.damping():isFoot?35:21;
        axis.scl(stiffness).mulAdd(angular,-damping*tuning.muscleDamping).limit(isFoot?245:85);
        local.transform(axis).scl(body.localInertia());
        local.conjugate().transform(axis);
        axis.scl(gain*(isFoot?1:tuning.trunkSupport)*engagement);
        if (isPelvis) {
            float target=tuning.tone.get("pelvis")*(landing>0?1.18f:1);
            pelvisTone+=(target-pelvisTone)*(1-(float)Math.exp(-motor.reaction()*DT));
            axis.scl(pelvisTone).limit(motor.torque()*tuning.mass/tuning.baseMass);
        }
        world.torque(body.spec().id(),axis);
    }
}
