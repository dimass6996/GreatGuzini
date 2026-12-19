package village.character;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;

/** Analytic two-segment IK in the rig's target space. The pole specifies the bend side. */
final class TwoBoneIk {
    private final Vector3 direction=new Vector3(),bend=new Vector3(),restAxis=new Vector3(),targetAxis=new Vector3();
    private final Quaternion rotation=new Quaternion(),source=new Quaternion();

    void solve(Vector3 origin,Vector3 target,Vector3 pole,float upper,float lower,Vector3 joint,Vector3 tip) {
        direction.set(target).sub(origin);
        float distance=Math.clamp(direction.len(),Math.abs(upper-lower)+.006f,upper+lower-.004f);
        if (direction.isZero(.00001f)) direction.set(Vector3.Y);
        direction.nor();
        bend.set(pole).mulAdd(direction,-pole.dot(direction));
        if (bend.isZero(.00001f)) {
            bend.set(Math.abs(direction.y)<.8f?Vector3.Y:Vector3.X);
            bend.mulAdd(direction,-bend.dot(direction));
        }
        bend.nor();
        float projection=(distance*distance+upper*upper-lower*lower)/(2*distance);
        float rise=(float)Math.sqrt(Math.max(0,upper*upper-projection*projection));
        joint.set(origin).mulAdd(direction,projection).mulAdd(bend,rise);
        tip.set(origin).mulAdd(direction,distance);
    }

    void aim(Matrix4 bone,Vector3 bind,Vector3 joint,Vector3 rest,Vector3 distal,float weight) {
        rotation.setFromCross(restAxis.set(rest).nor(),targetAxis.set(distal).sub(joint).nor());
        bone.getRotation(source,true);
        bone.set(joint,source.slerp(rotation,weight)).translate(-bind.x,-bind.y,-bind.z);
    }
}
