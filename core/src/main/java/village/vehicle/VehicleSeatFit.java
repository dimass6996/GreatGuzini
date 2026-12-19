package village.vehicle;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import village.character.VehicleAvatars.Envelope;

import java.util.function.DoubleUnaryOperator;

/** Presentation fit. The authoritative occupant and their saved appearance are independent of this fit. */
public final class VehicleSeatFit {
    private static final float CLEARANCE=.020f;

    public record Fit(Vector3 pelvis,Vector3 scale,float lean,float slide,float lift,
                      float roofGap,float doorGap,float dashGap,float minX,float maxX,float torsoDepth) {
        Fit depth(float factor,float bodyDepth) {
            return new Fit(pelvis,scale,lean,slide,lift,
                roofGap,doorGap,dashGap+bodyDepth*scale.z*(1-factor),minX,maxX,factor);
        }

        Fit reach(float forward) {
            return new Fit(pelvis.cpy().add(0,0,forward),scale,lean,slide+forward,lift,roofGap,doorGap,
                dashGap-forward,minX,maxX,torsoDepth);
        }
    }

    private VehicleSeatFit() {}

    public static Fit solve(VehicleDefinition.Seat seat,Envelope body,Envelope neighbour,boolean occupiedBehind,
                            float userSlide,float userLift,DoubleUnaryOperator headHeight) {
        float shortness=MathUtils.clamp((1.70f-body.stature())/.48f,-1,1);
        float bulk=Math.max(0,body.bellyDepth()-.46f);
        float rearLimit=occupiedBehind?Math.max(-.10f,seat.slideMin()):seat.slideMin();
        float slide=MathUtils.clamp(shortness*.18f-bulk*.55f+userSlide*.18f,rearLimit,seat.slideMax());
        float reachLean=seat.driver()?MathUtils.clamp((.346f-body.armReach())*265,0,22):0;
        float lean=seat.leanDegrees()-Math.min(bulk*32,11)+reachLean;
        float dressedHeight=(float)headHeight.applyAsDouble(lean);
        float lift=MathUtils.clamp(shortness*.081f-Math.max(0,dressedHeight-1.10f)*.39f
            +userLift*.088f,seat.liftMin(),seat.liftMax());

        float sign=seat.anchor().x()<0?-1:1;
        float home=Math.abs(seat.anchor().x());
        float outer=home+seat.halfWidth();
        // Empty adjacent space can be borrowed. In a full row, both seats compute
        // the same partition from their occupants' measured widths.
        float inner=neighbour==null?-outer:MathUtils.clamp(
            (neighbour.halfWidth()-body.halfWidth())*.33f,-.12f,.12f);
        float min=inner+CLEARANCE,max=outer-CLEARANCE;
        float width=body.halfWidth()+.015f;
        float left=min+width,right=max-width;
        float center=left<=right?MathUtils.clamp(home,left,right):(min+max)*.5f;
        center=MathUtils.clamp(center,home-seat.sideTravel(),home+seat.sideTravel());

        var pelvis=seat.anchor().vector().add(sign*center-seat.anchor().x(),lift,slide);
        float usableWidth=Math.min(center-min,max-center);
        float roofRoom=seat.roof()-pelvis.y-.029f;
        float frontRoom=seat.frontLimit()-pelvis.z-.037f;
        var scale=new Vector3(
            Math.min(1,usableWidth/Math.max(.01f,width)),
            Math.min(1,roofRoom/Math.max(.01f,dressedHeight)),
            Math.min(1,frontRoom/Math.max(.01f,body.bellyDepth())));
        return new Fit(pelvis,scale,lean,slide,lift,seat.roof()-pelvis.y-dressedHeight*scale.y,
            outer-center-body.halfWidth()*scale.x,seat.frontLimit()-pelvis.z-body.bellyDepth()*scale.z,
            sign>0?inner:-outer,sign>0?outer:-inner,1);
    }
}
