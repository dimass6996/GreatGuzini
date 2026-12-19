package village.character;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import village.controls.TravelFrame;
import village.physics.CollisionLayer;
import village.physics.PhysicsConfig;
import village.physics.PhysicsQueries;
import village.physics.PhysicsShape;
import village.physics.PhysicsWorld;

import java.util.Map;

/** Alternates world-space foot plants and terrain-aware swings on the physics clock. */
final class ActiveGait {
    private static final float[] PATH_SAMPLES={.25f,.50f,.75f};
    private static final float DT=(float)PhysicsConfig.STEP;
    private static final PhysicsQueries.Filter GROUND=new PhysicsQueries.Filter(
        CollisionLayer.of(CollisionLayer.TERRAIN,CollisionLayer.STRUCTURE,CollisionLayer.KINEMATIC),0);

    private static final class Leg {
        final String thigh,shin,foot;
        final Vector3 hip,knee,ankle,offset,upper,lower,ankleOffset,hinge;
        final float upperLength,lowerLength,soleHeight,shoeLength,shoeWidth;

        Leg(RagdollRig rig,String side,Vector3 pelvis) {
            thigh="thigh"+side;
            shin="shin"+side;
            foot="foot"+side;
            hip=rig.pivot(thigh);
            knee=rig.pivot(shin);
            ankle=rig.pivot(foot);
            upper=knee.cpy().sub(hip);
            lower=ankle.cpy().sub(knee);
            upperLength=upper.len();
            lowerLength=lower.len();
            var link=rig.links.stream().filter(joint->joint.bone().equals(shin)).findFirst().orElseThrow();
            hinge=link.basis().transform(new Vector3(Vector3.Z));
            var part=rig.parts.get(rig.index.get(foot));
            var center=part.bind().getTranslation(new Vector3());
            ankleOffset=ankle.cpy().sub(center);
            offset=center.cpy().sub(pelvis);
            var sole=(PhysicsShape.Hull)part.shape();
            soleHeight=-sole.vertices().getFirst().y()+sole.margin();
            float toe=0,heel=0,edge=0;
            for (var vertex:sole.vertices()) {
                toe=Math.max(toe,vertex.z());
                heel=Math.min(heel,vertex.z());
                edge=Math.max(edge,Math.abs(vertex.x()));
            }
            shoeLength=toe-heel;
            shoeWidth=edge*2;
        }

        float length() { return upperLength+lowerLength; }

        float standHeight(Vector3 pelvis) {
            float restDrop=hip.y-ankle.y;
            return pelvis.y-hip.y+length()*Math.clamp(restDrop/length(),.90f,.99f)+ankleOffset.y+soleHeight;
        }
    }

    private final Leg[] legs;
    private final PhysicsWorld world;
    private final RagdollSettings tuning;
    private final Vector3 bindPelvis=new Vector3();
    private final Vector3 start=new Vector3(),end=new Vector3(),origin=new Vector3();
    private final Vector3 hip=new Vector3(),ankle=new Vector3(),knee=new Vector3();
    private final Vector3 temp=new Vector3(),direction=new Vector3(),scratch=new Vector3(),lastPosition=new Vector3();
    private final Vector3 startNormal=new Vector3(),endNormal=new Vector3(),normal=new Vector3(Vector3.Y);
    private final Vector3 sideProbe=new Vector3();
    private final Vector3 upperAxis=new Vector3(),hingeAxis=new Vector3(),bendAxis=new Vector3(),lowerAxis=new Vector3();
    private final TwoBoneIk ik=new TwoBoneIk();
    private final Quaternion rotation=new Quaternion(),alignment=new Quaternion(),lowerRotation=new Quaternion();
    final Vector3 speed=new Vector3(),target=new Vector3(),targetVelocity=new Vector3();
    private float elapsed,duration,wait,phaseYaw,startYaw,rise,armPhase,runBlend;
    private int next,missedLandings;
    int swing=-1;
    int landings,recoveries;
    private boolean lifted,replant,raisedTread;

    ActiveGait(PhysicsWorld world,RagdollRig rig,RagdollSettings tuning,float yaw) {
        this.world=world;
        this.tuning=tuning;
        rig.parts.getFirst().bind().getTranslation(bindPelvis);
        legs=new Leg[]{new Leg(rig,".L",bindPelvis),new Leg(rig,".R",bindPelvis)};
        phaseYaw=startYaw=yaw;
    }

    float legLength() { return .5f*(legs[0].length()+legs[1].length()); }
    float standHeight() { return .5f*(legs[0].standHeight(bindPelvis)+legs[1].standHeight(bindPelvis)); }
    float armPhase() { return armPhase; }
    boolean regainingPlant() { return replant; }
    float swingYaw() { return startYaw+angleDelta(startYaw,phaseYaw)*smooth(phase()); }
    Vector3 swingNormal() { return normal; }
    float phase() { return swing<0?0:Math.clamp(elapsed/duration,0,1); }
    float sway() { return swing<0?0:(swing==0?1:-1)*(float)Math.sin(Math.PI*phase()); }
    float bounce() { return swing<0?0:(float)Math.sin(Math.PI*phase()); }

    void step(ActiveBalance.Foot[] feet,Vector3 pelvis,float yaw,float travelYaw,float inputForward,float inputRight,
              boolean run,Vector3 recovery) {
        var settings=tuning.gait;
        TravelFrame.movement(inputForward,inputRight,travelYaw,temp);
        runBlend+=((run?1:0)-runBlend)*.073f;
        float cadence=settings.cadence*(1+.46f*runBlend);
        float compactStride=1+.09f*Math.clamp((.32f-legLength())/.15f,0,1);
        float stepLength=legLength()*settings.stepLength*compactStride*(1+.23f*runBlend);
        float speedForLeg=Math.min(tuning.walkSpeed*(1+.28f*runBlend),stepLength*cadence);
        float directionScale=inputForward<0?.65f:Math.abs(inputForward)<.1f?.78f:1;
        temp.scl(speedForLeg*directionScale);
        speed.add(scratch.set(temp).sub(speed).limit((temp.isZero(.01f)?5.8f:4.7f)*DT));
        wait=Math.max(0,wait-DT);
        if (swing>=0) advanceSwing(feet);
        if (swing<0) armPhase*=.76f;

        boolean settling=!recovery.isZero(.05f);
        float leftTurn=Math.abs(angleDelta(feet[0].yaw,yaw));
        float rightTurn=Math.abs(angleDelta(feet[1].yaw,yaw));
        boolean turning=Math.max(leftTurn,rightTurn)>22;
        if (swing>=0 || wait>0 || (!feet[0].grounded && !feet[1].grounded)
            || (speed.len2()<.014f && !turning && !settling)) return;

        int side=next;
        if (!feet[0].grounded || !feet[1].grounded) side=feet[0].grounded?1:0;
        else if (settling) side=temp.set(recovery).rotate(Vector3.Y,-yaw).x>0?0:1;
        else if (speed.len2()<.014f) side=leftTurn>=rightTurn?0:1;
        var leg=legs[side];
        swing=side;
        elapsed=0;
        lifted=!feet[side].grounded;
        duration=.91f/cadence;
        if (settling) {
            duration=Math.min(.235f,duration);
            recoveries++;
        }
        startYaw=feet[side].yaw;
        phaseYaw=startYaw+Math.clamp(angleDelta(startYaw,yaw),-70,70);
        startNormal.set(feet[side].normal);
        normal.set(startNormal);
        start.set(feet[side].position);
        target.set(start);
        lastPosition.set(start);
        targetVelocity.setZero();

        temp.set(leg.offset).scl(settings.width,1,1).rotate(Vector3.Y,yaw);
        boolean retryNear=replant && missedLandings%3==2;
        float lead=retryNear?-.45f:replant?.22f:1.25f;
        end.set(pelvis).add(temp).mulAdd(speed,duration*lead);
        if (settling && !replant) end.add(recovery);
        var stance=feet[1-side];
        temp.set(end).sub(stance.position).rotate(Vector3.Y,-yaw);
        float spacing=Math.abs(leg.offset.x)*1.57f;
        float safeX=side==0?Math.max(temp.x,spacing):Math.min(temp.x,-spacing);
        float correction=Math.clamp(safeX-temp.x,-leg.length()*.38f,leg.length()*.38f);
        end.add(scratch.set(correction,0,0).rotate(Vector3.Y,yaw));
        temp.set(end).sub(start).scl(1,0,1).limit(leg.length()*(settling?1.50f:1.40f));
        end.x=start.x+temp.x;
        end.z=start.z+temp.z;
        direction.set(temp).nor();

        float base=stance.grounded?stance.point.y:start.y-leg.soleHeight;
        var hit=ground(end.x,end.z,base,leg.length());
        // When the sole would straddle a riser, place its centre onto the tread.
        float toe=leg.shoeLength*.42f;
        var ahead=ground(end.x+direction.x*toe,end.z+direction.z*toe,base,leg.length());
        if (!retryNear && ahead!=null && hit!=null && ahead.point().y>hit.point().y+.035f) {
            end.mulAdd(direction,toe);
            hit=ahead;
        }
        // Avoid repeatedly aiming the shoe's centre just outside the side
        // of a tread while the sole itself clips its raised edge.
        if (hit!=null) {
            sideProbe.set(Vector3.X).rotate(Vector3.Y,phaseYaw).scl(leg.shoeWidth*.48f);
            var positive=ground(end.x+sideProbe.x,end.z+sideProbe.z,base,leg.length());
            var negative=ground(end.x-sideProbe.x,end.z-sideProbe.z,base,leg.length());
            boolean highPositive=positive!=null && positive.point().y>hit.point().y+.038f;
            boolean highNegative=negative!=null && negative.point().y>hit.point().y+.038f;
            if (highPositive!=highNegative) end.mulAdd(sideProbe,highPositive?-1:1);
            else if (replant && missedLandings>1) {
                float search=missedLandings%2==0?.45f:-.64f;
                end.mulAdd(sideProbe,search);
            }
            hit=ground(end.x,end.z,base,leg.length());
        }
        endNormal.set(hit==null?Vector3.Y:hit.normal());
        end.y=hit==null?start.y-.065f:hit.point().y+leg.soleHeight-.008f;
        float levelDifference=end.y-start.y;
        raisedTread=hit!=null && hit.point().y>base+.055f;
        duration+=Math.min(.13f,Math.abs(levelDifference)*.38f+(raisedTread?.045f:0));
        rise=leg.length()*settings.lift*(1+.24f*runBlend);
        rise+=Math.min(.06f,Math.max(0,levelDifference)*.20f);
        float obstacle=0;
        for (float t:PATH_SAMPLES) {
            temp.set(start).lerp(end,t);
            var path=ground(temp.x+direction.x*toe*.8f,temp.z+direction.z*toe*.8f,base,leg.length());
            if (path!=null) obstacle=Math.max(obstacle,path.point().y+leg.soleHeight-Math.max(start.y,end.y));
        }
        rise+=obstacle;
    }

    private PhysicsQueries.Hit ground(float x,float z,float base,float length) {
        var hit=world.queries().raycast(temp.set(x,base+Math.max(.22f,length*.58f),z),
            scratch.set(x,base-Math.max(.28f,length*.85f),z),GROUND);
        return hit!=null && hit.normal().y>.78f?hit:null;
    }

    private void advanceSwing(ActiveBalance.Foot[] feet) {
        elapsed+=DT;
        float t=phase();
        float travel=smooth((t-.12f)/.77f);
        float lift=smooth(t/.37f)*(1-smooth((t-.48f)/.49f));
        float levelDifference=end.y-start.y;
        float height=levelDifference>.035f?smooth(t/.53f)
            :levelDifference<-.035f?smooth((t-.35f)/.65f):travel;
        target.set(start).lerp(end,travel);
        target.y=start.y+levelDifference*height+rise*lift;
        if (raisedTread) {
            // Clear the riser before translating the sole across it. Keep
            // that clearance on a retry that starts with the foot in the air.
            travel=smooth((t-.26f)/.55f);
            float peak=Math.max(start.y,end.y)+rise*.85f;
            float up=smooth(t/.34f),down=smooth((t-.79f)/.21f);
            target.set(start).lerp(end,travel);
            target.y=start.y+(peak-start.y)*up+(end.y-peak)*down;
        }
        normal.set(startNormal).lerp(endNormal,travel).nor();
        armPhase=(swing==0?1:-1)*(2*smooth(t)-1);
        targetVelocity.set(target).sub(lastPosition).scl(1/DT);
        lastPosition.set(target);

        var foot=feet[swing];
        lifted|=!foot.grounded;
        boolean landed=lifted && foot.grounded && t>.78f;
        boolean save=foot.grounded && !feet[1-swing].grounded && t>.40f;
        if (!landed && !save && elapsed<=duration+.10f) return;
        if (foot.grounded) {
            foot.lock(swingYaw());
            if (lifted) landings++;
            next=1-swing;
            replant=false;
            missedLandings=0;
        } else {
            next=swing;
            replant=true;
            missedLandings++;
        }
        swing=-1;
        wait=.11f/tuning.gait.cadence;
    }

    private static float smooth(float value) {
        float t=Math.clamp(value,0,1);
        return t*t*(3-2*t);
    }

    static float angleDelta(float from,float to) { return (float)Math.IEEEremainder(to-from,360); }

    void interrupt() {
        swing=-1;
        elapsed=0;
        wait=.09f;
        replant=false;
        missedLandings=0;
    }

    void adapt(ActiveBalance.Foot[] feet,Map<String,Matrix4> goal,Vector3 pelvis,float yaw,float tuck,boolean airborne) {
        origin.set(bindPelvis).mul(goal.get("pelvis"));
        for (int i=0;i<legs.length;i++) {
            var leg=legs[i];
            var foot=feet[i];
            float footYaw=airborne?yaw:i==swing?swingYaw():foot.yaw;
            Vector3 footNormal=airborne?Vector3.Y:i==swing?normal:foot.normal;
            rotation.setFromAxis(Vector3.Y,footYaw)
                .mulLeft(alignment.setFromCross(Vector3.Y,footNormal));
            ankle.set(leg.ankleOffset);
            if (airborne) ankle.add(leg.offset).add(origin).add(0,legLength()*tuck,legLength()*tuck*.35f);
            else rotation.transform(ankle).add(i==swing?target:foot.plant).sub(pelvis)
                .rotate(Vector3.Y,-yaw).add(origin);
            hip.set(leg.hip).mul(goal.get("pelvis"));
            direction.set(Vector3.Z).rotate(Vector3.Y,angleDelta(yaw,footYaw)*.35f);
            ik.solve(hip,ankle,direction,leg.upperLength,leg.lowerLength,knee,ankle);
            aimLeg(leg,goal);
            rotation.mulLeft(alignment.setFromAxis(Vector3.Y,-yaw));
            goal.get(leg.foot).set(ankle,rotation).translate(-leg.ankle.x,-leg.ankle.y,-leg.ankle.z);
        }
    }

    // Align the thigh's hinge with the bending plane, then express shin motion as
    // a signed rotation about that exact axis. Shortest-arc aims alone leave twist undefined.
    private void aimLeg(Leg leg,Map<String,Matrix4> goal) {
        upperAxis.set(knee).sub(hip).nor();
        lowerAxis.set(ankle).sub(knee).nor();
        bendAxis.set(upperAxis).crs(lowerAxis).nor();
        lowerRotation.setFromCross(temp.set(leg.upper).nor(),upperAxis);
        lowerRotation.transform(hingeAxis.set(leg.hinge));
        temp.set(hingeAxis).mulAdd(upperAxis,-hingeAxis.dot(upperAxis)).nor();
        lowerRotation.mulLeft(alignment.setFromAxisRad(upperAxis,signedAngle(temp,bendAxis,upperAxis)));
        lowerRotation.transform(hingeAxis.set(leg.hinge)).nor();
        lowerRotation.transform(temp.set(leg.lower).nor());
        temp.mulAdd(hingeAxis,-temp.dot(hingeAxis)).nor();
        lowerAxis.mulAdd(hingeAxis,-lowerAxis.dot(hingeAxis)).nor();
        float flex=Math.clamp(signedAngle(temp,lowerAxis,hingeAxis),0,1.98f);
        goal.get(leg.thigh).set(hip,lowerRotation).translate(-leg.hip.x,-leg.hip.y,-leg.hip.z);
        lowerRotation.mul(alignment.setFromAxisRad(leg.hinge,flex));
        goal.get(leg.shin).set(knee,lowerRotation).translate(-leg.knee.x,-leg.knee.y,-leg.knee.z);
        lowerRotation.transform(ankle.set(leg.lower)).add(knee);
    }

    private float signedAngle(Vector3 from,Vector3 to,Vector3 axis) {
        return (float)Math.atan2(scratch.set(from).crs(to).dot(axis),from.dot(to));
    }
}
