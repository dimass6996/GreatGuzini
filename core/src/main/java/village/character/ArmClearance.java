package village.character;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;

import static village.character.CharacterAppearance.Measure;

/** A small torso proxy in the animated chest frame. The arm is opened as one chain around its shoulder. */
final class ArmClearance {
    // Slices of the approved torso in rest space: height, half width, back, front.
    // The top tapers at the armhole, where the shoulder is intentionally joined to the torso.
    private static final float[][] REST={
        {.34f,.33f,-.27f,.28f}, {.46f,.46f,-.41f,.42f}, {.60f,.517f,-.465f,.466f},
        {.72f,.522f,-.469f,.468f}, {.84f,.493f,-.46f,.438f}, {.94f,.475f,-.437f,.386f},
        {1.03f,.42f,-.407f,.297f}, {1.12f,.29f,-.35f,.17f}
    };
    private static final float[] SAMPLE_RADII={.098f,.088f,.080f,.074f,.113f};
    private static final float MARGIN=.023f;
    private static final float MAX_SWING=31;
    private static final int PASSES=5;
    private final float[][] slices=new float[REST.length][4];
    private final Vector3[] samples={new Vector3(),new Vector3(),new Vector3(),new Vector3(),new Vector3()};
    private final Vector3 probe=new Vector3(), offset=new Vector3(), target=new Vector3(), reach=new Vector3();
    private final Quaternion rotation=new Quaternion(), adjust=new Quaternion(), neutral=new Quaternion();
    private float strength, armScale, handScale, shoulderSpread, shortArm;

    void reshape(CharacterMorph morph) {
        float pressure=.48f*morph.value(Measure.MASS)+.64f*morph.value(Measure.TORSO_WIDTH)
            +.33f*morph.value(Measure.TORSO_DEPTH)+.69f*morph.value(Measure.BELLY);
        float t=MathUtils.clamp((pressure-.15f)/.60f,0,1);
        strength=t*t*(3-2*t);
        if (!active()) return;

        armScale=1+.38f*morph.value(Measure.ARM_WIDTH);
        handScale=1+.55f*morph.value(Measure.HAND_SIZE);
        sampleTorso(morph,slices,probe);
        float sideGrowth=Math.max(slices[2][1]-REST[2][1],slices[3][1]-REST[3][1]);
        shortArm=Math.max(0,-morph.value(Measure.ARM_LENGTH));
        shoulderSpread=strength*MathUtils.clamp(.024f+.36f*sideGrowth+.082f*shortArm,.020f,.135f);
    }

    static float[][] torso(CharacterMorph morph) {
        var result=new float[REST.length][4];
        sampleTorso(morph,result,new Vector3());
        return result;
    }

    private static void sampleTorso(CharacterMorph morph,float[][] slices,Vector3 probe) {
        for (int i=0;i<REST.length;i++) {
            var rest=REST[i];
            var slice=slices[i];
            float mid=(rest[2]+rest[3])*.5f;
            float y=rest[0];
            slice[0]=morph.point(0,y,mid,null,0,probe).y;
            slice[1]=Math.abs(morph.point(rest[1],y,mid,null,0,probe).x);
            slice[2]=morph.point(0,y,rest[2],null,0,probe).z;
            slice[3]=morph.point(0,y,rest[3],null,0,probe).z;
        }
    }

    boolean active() { return strength>0; }

    Matrix4 solve(float side,Vector3 shoulder,Vector3 elbow,Vector3 wrist,Matrix4 out) {
        out.idt();
        if (!active()) return out;
        samples[0].set(shoulder).lerp(elbow,.70f);
        samples[1].set(elbow);
        samples[2].set(elbow).lerp(wrist,.60f);
        samples[3].set(wrist);
        samples[4].set(wrist).mulAdd(reach.set(wrist).sub(elbow).nor(),.086f*handScale*(1-.46f*shortArm));

        // Move the girdle first so a short arm can clear the belly without raising its elbow sharply.
        offset.set(side*shoulderSpread,-.043f*shortArm*strength,(.028f+.024f*shortArm)*strength);
        rotation.idt();
        for (int pass=0;pass<PASSES;pass++) {
            float worst=0;
            int blocked=-1;
            for (int i=0;i<samples.length;i++) {
                float overlap=overlap(i,side,shoulder);
                if (overlap>worst) {
                    worst=overlap;
                    blocked=i;
                }
            }
            if (blocked<0 || worst<.002f) break;
            reach.set(samples[blocked]).sub(shoulder).mul(rotation);
            float length=reach.len();
            if (length<.001f) break;
            float x=MathUtils.clamp(reach.x*side+worst*strength,-length*.985f,length*.985f);
            float free=(float)Math.sqrt(Math.max(0,length*length-x*x));
            target.set(0,reach.y,reach.z+worst*.12f*strength).nor().scl(free);
            target.x=x*side;
            adjust.setFromCross(reach.scl(1/length),target.nor());
            rotation.mulLeft(adjust).nor();
            // The dominant motion comes from the source clip. Keep the extra shoulder swing bounded.
            if (rotation.w<MathUtils.cosDeg(MAX_SWING*.5f)) {
                rotation.slerp(neutral,1-MAX_SWING/rotation.getAngle()).nor();
            }
        }
        float remaining=0;
        for (int i=0;i<samples.length;i++) remaining=Math.max(remaining,overlap(i,side,shoulder));
        float reserve=(.063f+.040f*shortArm)*strength;
        offset.x+=side*Math.min(remaining*strength,reserve);
        return out.translate(offset).translate(shoulder).rotate(rotation)
            .translate(-shoulder.x,-shoulder.y,-shoulder.z);
    }

    private float overlap(int sample,float side,Vector3 shoulder) {
        probe.set(samples[sample]).sub(shoulder).mul(rotation).add(shoulder).add(offset);
        float radius=SAMPLE_RADII[sample]*(sample==4?handScale:armScale);
        return boundary(probe,radius)-probe.x*side;
    }

    private float boundary(Vector3 point,float radius) {
        if (point.y<slices[0][0] || point.y>=slices[slices.length-1][0]) return Float.NEGATIVE_INFINITY;
        int i=0;
        while (point.y>slices[i+1][0]) i++;
        var low=slices[i];
        var high=slices[i+1];
        float f=MathUtils.norm(low[0],high[0],point.y);
        float width=MathUtils.lerp(low[1],high[1],f)+radius+MARGIN;
        float back=MathUtils.lerp(low[2],high[2],f)-radius-MARGIN;
        float front=MathUtils.lerp(low[3],high[3],f)+radius+MARGIN;
        float depth=(front-back)*.5f;
        float z=(point.z-(front+back)*.5f)/depth;
        if (Math.abs(z)>=1) return Float.NEGATIVE_INFINITY;
        return width*(float)Math.sqrt(1-z*z);
    }
}
