package village.character;

import com.badlogic.gdx.math.Vector3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TwoBoneIkTest {
    @Test void solvesUnequalLimbsAndSupportsInPlaceTipOutput() {
        var origin=new Vector3(1,2,-1);
        var target=new Vector3(1,1.77f,-.86f);
        var joint=new Vector3();
        new TwoBoneIk().solve(origin,target,Vector3.Z,.18f,.128f,joint,target);
        assertEquals(.18f,origin.dst(joint),.0001f);
        assertEquals(.128f,joint.dst(target),.0001f);
        assertTrue(target.epsilonEquals(1,1.77f,-.86f));
    }

    @Test void clampsOutOfReachTargetsWithACollinearPole() {
        var origin=new Vector3();
        var target=new Vector3(0,0,2);
        var joint=new Vector3();
        var tip=new Vector3();
        new TwoBoneIk().solve(origin,target,Vector3.Z,.14f,.10f,joint,tip);
        assertEquals(.14f,joint.len(),.0001f);
        assertEquals(.10f,joint.dst(tip),.0001f);
        assertEquals(.236f,tip.z,.0001f);
    }
}
