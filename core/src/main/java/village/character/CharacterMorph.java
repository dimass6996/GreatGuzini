package village.character;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;

import static village.character.CharacterAppearance.*;

/** A rest-space deformation shared by the body, sewn wardrobe and rig attachment points. */
final class CharacterMorph {
    private final float[] values=new float[Measure.values().length];
    CharacterMorph(CharacterAppearance appearance) {
        for (var m:Measure.values()) values[m.ordinal()]=appearance.get(m);
    }

    float seamClearance(Slot slot,float x,float y) {
        if (slot==Slot.UPPER) {
            float collar=fall(1.08f,.18f,y);
            float sleeve=rise(.43f,.73f,Math.abs(x));
            return .004f+.008f*collar+.006f*sleeve;
        }
        return slot==Slot.LOWER?.004f+.006f*fall(.39f,.20f,y):0;
    }

    float value(Measure measure) { return values[measure.ordinal()]; }

    Vector3 point(float x,float y,float z,Slot accessory,float blink,Vector3 out) {
        if (accessory==Slot.FACIAL) {
            return CreatorMoustacheSurface.deform(this,x,y,z,value(Measure.MOUSTACHE_SIZE),out);
        }
        float side=x<0?-1:1, ax=Math.abs(x);
        float neck=rise(1.035f,1.225f,y);
        float belly=fall(.68f,.40f,y)*fall(0,.66f,ax)*(1-neck);
        float trunk=rise(.34f,.52f,y)*(1-neck);
        float shoulder=rise(.77f,1.03f,y)*(1-neck);
        float arm=rise(.45f,.68f,ax)*rise(.49f,.65f,y)*(1-neck);
        float hand=arm*rise(.69f,.84f,ax);
        float leg=1-rise(.29f,.49f,y);
        float foot=accessory==Slot.SHOES?1:1-rise(.055f,.225f,y);
        float nx=x,ny=y,nz=z;

        float torsoWidth=.15f*value(Measure.MASS)+.30f*value(Measure.TORSO_WIDTH);
        float bellyWidth=.10f*value(Measure.MASS)+.27f*value(Measure.BELLY);
        float carriedBelly=fall(.68f,.40f,y)*fall(0,.66f,Math.min(ax,.45f))*(1-neck);
        float expansion=Math.max(0,torsoWidth)+Math.max(0,bellyWidth)*carriedBelly;
        float contraction=Math.min(0,torsoWidth)+Math.min(0,bellyWidth)*belly;
        // Continue the widening at the armhole into the arm so the two sides of the seam stay ordered.
        float shoulderBlend=MathUtils.clamp(ax-.35f,0,.20f);
        float torsoSpan=Math.min(ax,.35f)+shoulderBlend*(1-shoulderBlend/.40f);
        nx+=side*torsoSpan*trunk*expansion+x*trunk*(1-arm)*contraction;
        nz+=z*trunk*(1-arm)*(value(Measure.TORSO_DEPTH)*.34f+value(Measure.MASS)*.17f);
        nz+=rise(.04f,.36f,z)*belly*value(Measure.BELLY)*.29f;
        nx+=side*.119f*shoulder*rise(.18f,.54f,ax)*value(Measure.SHOULDERS);
        float handSize=value(Measure.HAND_SIZE)*.60f*hand;
        float sizedHand=ax+(ax-.800f)*handSize;
        float reach=Math.max(0,sizedHand-.435f);
        float blend=Math.min(reach,.19f);
        // Integrated shoulder fade. Its slope is at most one, even at minimum length.
        float armLength=value(Measure.ARM_LENGTH);
        float armReach=(reach-blend+blend*blend/.38f)*.80f*armLength
            *rise(.49f,.65f,y)*(1-neck);
        nx+=side*(sizedHand-ax+armReach);
        // A short sleeve ends lower along the side instead of pulling the palm back toward the armpit.
        ny-=armReach*(.57f+.26f*Math.min(0,armLength));
        float armAxis=.955f-.66f*(ax-.51f);
        float armWidth=.43f*value(Measure.ARM_WIDTH)*arm;
        ny+=(y-armAxis)*armWidth;
        nz+=(z+.05f)*armWidth;
        ny+=(y-.76f)*handSize;
        nz+=(z-.01f)*handSize;

        float legShift=value(Measure.LEG_LENGTH)*.19f;
        ny+=legShift*rise(.090f,.47f,y);
        float legWidth=(1-foot)*leg*.43f*value(Measure.LEG_WIDTH);
        float legAxis=side*.224f;
        nx+=(x-legAxis)*legWidth;
        nz+=(z+.052f)*legWidth;
        float footSize=.42f*value(Measure.FOOT_SIZE)*foot*leg;
        nx+=(x-side*.248f)*footSize;
        ny+=y*footSize*.50f;
        nz+=(z+.055f)*footSize;

        if (neck>0) {
            float headSize=value(Measure.HEAD_SIZE)*.37f;
            float round=value(Measure.ROUNDNESS);
            float faceY=y-1.397f;
            nx+=neck*x*(headSize+.38f*value(Measure.HEAD_WIDTH)+round*.20f*fall(1.45f,.26f,y));
            ny+=neck*faceY*(headSize+.41f*value(Measure.HEAD_HEIGHT)-.12f*round);
            nz+=neck*(z+.010f)*(headSize+round*.19f);
            if (accessory==Slot.HAT) {
                float raisedEyes=Math.max(0,Math.max(value(Measure.EYE_LEFT),value(Measure.EYE_RIGHT)));
                ny+=neck*(.028f*raisedEyes+.041f*Math.max(0,value(Measure.EYE_HEIGHT)));
            }
            if (accessory!=Slot.HAT && accessory!=Slot.HAIR) {
                float front=rise(.135f,.218f,z);
                float cheek=front*fall(.205f,.159f,ax)*fall(1.348f,.18f,y);
                nx+=side*.094f*cheek*value(Measure.CHEEKS);
                nz+=.061f*cheek*value(Measure.CHEEKS);
                float chin=front*fall(1.223f,.126f,y)*fall(0,.221f,ax);
                nx+=x*.46f*chin*value(Measure.CHIN);
                ny-=.080f*chin*value(Measure.CHIN);
                nz+=.05f*chin*value(Measure.CHIN);
                float ear=rise(.286f,.363f,ax)*fall(1.443f,.235f,y)*(1-rise(.115f,.207f,z));
                float earScale=.92f*value(Measure.EAR_SIZE)*ear;
                nx+=(x-side*.322f)*earScale+side*.083f*ear*value(Measure.EAR_SPREAD);
                ny+=(y-1.421f)*earScale+.088f*ear*value(Measure.EAR_HEIGHT);
                nz+=(z+.01f)*earScale;

                float nose=front*rise(.215f,.344f,z)*rise(1.238f,1.281f,y)
                    *softSpot(x/.157f,(y-1.368f)/.116f);
                float noseSize=value(Measure.NOSE_SIZE)*.74f;
                nx+=x*nose*(noseSize+.68f*value(Measure.NOSE_WIDTH));
                float noseHeight=value(Measure.NOSE_HEIGHT);
                float move=noseHeight>=0?1:rise(1.270f,1.332f,y);
                ny+=nose*((y-1.278f)*noseSize*.82f+.067f*move*noseHeight);
                nz+=nose*((z-.243f)*noseSize+.089f*value(Measure.NOSE_LENGTH));
                float dx=x-side*.115f,dy=y-1.456f;
                float eye=front*rise(.008f,.061f,ax)*softSpot(dx/.116f,dy/.104f)*(1-rise(.300f,.385f,z));
                float zoom=(side>0?value(Measure.EYE_LEFT):value(Measure.EYE_RIGHT))*.68f;
                float tilt=.54f*value(Measure.EYE_TILT)*side;
                nx+=eye*(dx*zoom - tilt*dy+side*.049f*value(Measure.EYE_SPACING));
                ny+=eye*(dy*zoom+tilt*dx+.055f*value(Measure.EYE_HEIGHT)-dy*blink*.93f);
                nz+=eye*(z-.195f)*zoom*.43f;
                float pupil=front*rise(.006f,.049f,ax)*softSpot((x-side*.076f)/.061f,(y-1.476f)/.064f);
                float pupilScale=.72f*value(Measure.PUPIL)*pupil;
                nx+=(x-side*.076f)*pupilScale;
                ny+=(y-1.476f)*pupilScale;
                float brow=front*spot((x-side*.122f)/.144f,(y-1.597f)/.089f);
                nx+=(x-side*.122f)*.65f*value(Measure.BROW_SIZE)*brow;
                ny+=brow*((y-1.597f)*.60f*value(Measure.BROW_SIZE)+(x-side*.122f)*side*.66f*value(Measure.BROW_TILT));
                float mouth=front*spot(x/.189f,(y-1.245f)/.094f)*(1-rise(.330f,.377f,z));
                nx+=x*.84f*value(Measure.MOUTH_WIDTH)*mouth;
                ny+=mouth*(rise(.017f,.097f,ax)*.065f-.019f)*value(Measure.SMILE);
            }
        }
        ny*=1+.29f*value(Measure.HEIGHT);
        return out.set(nx,ny,nz);
    }

    private static float spot(float x,float y) { return 1-rise(.39f,1.16f,x*x+y*y); }
    private static float softSpot(float x,float y) {
        float distance=x*x+y*y;
        return 1/(1+distance*distance);
    }
    private static float fall(float center,float spread,float value) {
        return 1-rise(.17f,1,Math.abs(value-center)/spread);
    }
    private static float rise(float a,float b,float value) {
        float t=Math.max(0,Math.min(1,(value-a)/(b-a)));
        return t*t*(3-2*t);
    }
}
