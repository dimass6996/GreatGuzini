package village.character;

import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import org.junit.jupiter.api.Test;
import village.physics.PhysicsConfig;
import village.physics.PhysicsWorld;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

final class FirstPersonArmsTest {
    @Test void visualSwingPreservesSourceAndLimbLengthsAcrossProfiles() {
        try (var world=new PhysicsWorld(PhysicsConfig.DEFAULT)) {
            var camera=new PerspectiveCamera();
            camera.direction.set(Vector3.Z);
            var root=new Matrix4();
            for (int profile:new int[]{0,1,2,3,5}) {
                var morph=new CharacterMorph(CharacterPhysicsLab.example(profile));
                var rest=new HashMap<String,Vector3>();
                var base=new HashMap<String,Matrix4>();
                for (String side:new String[]{".L",".R"}) {
                    float sign=side.equals(".L")?1:-1;
                    rest.put("clavicle"+side,morph.point(sign*.06f,1,0,null,0,new Vector3()));
                    rest.put("upper_arm"+side,morph.point(sign*.412f,1.027f,-.082f,null,0,new Vector3()));
                    rest.put("forearm"+side,morph.point(sign*.581f,.937f,-.052f,null,0,new Vector3()));
                    rest.put("hand"+side,morph.point(sign*.735f,.826f,-.014f,null,0,new Vector3()));
                }
                rest.keySet().forEach(name->base.put(name,new Matrix4()));
                float eye=morph.point(.115f,1.456f,.154f,null,0,new Vector3()).y;
                var layer=new FirstPersonArms(world,rest::get,eye);
                for (int i=0;i<60;i++) {
                    var pose=layer.pose(base,root,camera,0,4.75f,i/30f,1,ActiveAnimation.Motion.RUN,0,1/60f);
                    for (String side:new String[]{".L",".R"}) {
                        checkLength(rest,pose,"upper_arm"+side,"forearm"+side);
                        checkLength(rest,pose,"forearm"+side,"hand"+side);
                    }
                    if (i==37) assertNotSame(base.get("hand.L"),pose.get("hand.L"));
                }
                for (var matrix:base.values()) assertArrayEquals(root.val,matrix.val);
                for (int i=0;i<60;i++) layer.pose(base,root,camera,0,0,0,0,ActiveAnimation.Motion.IDLE,0,1/60f);
                assertSame(base,layer.pose(base,root,camera,0,0,0,0,ActiveAnimation.Motion.IDLE,0,1/60f));
            }
        }
    }

    private static void checkLength(Map<String,Vector3> rest,Map<String,Matrix4> pose,String a,String b) {
        var start=rest.get(a);
        var end=rest.get(b);
        assertEquals(start.dst(end),start.cpy().mul(pose.get(a)).dst(end.cpy().mul(pose.get(b))),.0001f);
    }
}
