package village.character;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/** Blends a contextual pose in the object's frame using each joint's anatomical pivot. */
public final class ContextPoseTrack {
    @FunctionalInterface public interface Timing { float weight(String joint, float progress); }
    @FunctionalInterface public interface Path { void offset(String joint, float progress, Vector3 position); }

    private record Joint(String name, Vector3 pivot, Vector3 start, Vector3 end, Quaternion turnFrom,
                         Quaternion turnTo, Vector3 scaleFrom, Vector3 scaleTo) {}
    private final Map<String, Matrix4> palette=new LinkedHashMap<>();
    private final Joint[] joints;
    private final Vector3 point=new Vector3(), scale=new Vector3();
    private final Quaternion rotation=new Quaternion();
    private final Timing timing;
    private final Path path;

    public ContextPoseTrack(Map<String, Matrix4> from, Map<String, Matrix4> to, Function<String, Vector3> pivot,
                            Timing timing, Path path) {
        this.timing=timing;
        this.path=path;
        joints=to.entrySet().stream().map(entry->{
            String name=entry.getKey();
            var a=from.getOrDefault(name,entry.getValue());
            var b=entry.getValue();
            var center=pivot.apply(name);
            palette.put(name,new Matrix4());
            return new Joint(name,center,center.cpy().mul(a),center.cpy().mul(b),a.getRotation(new Quaternion(),true),
                b.getRotation(new Quaternion(),true),a.getScale(new Vector3()),b.getScale(new Vector3()));
        }).toArray(Joint[]::new);
    }

    public Map<String,Matrix4> sample(float progress, Matrix4 object) {
        for (var joint:joints) {
            float weight=timing.weight(joint.name,progress);
            point.set(joint.start).lerp(joint.end,weight);
            path.offset(joint.name,progress,point);
            rotation.set(joint.turnFrom).slerp(joint.turnTo,weight);
            scale.set(joint.scaleFrom).lerp(joint.scaleTo,weight);
            palette.get(joint.name).set(point,rotation,scale).translate(-joint.pivot.x,-joint.pivot.y,-joint.pivot.z)
                .mulLeft(object);
        }
        return palette;
    }

    public static float ease(float value) {
        float t=Math.clamp(value,0,1);
        return t*t*(3-2*t);
    }
}
