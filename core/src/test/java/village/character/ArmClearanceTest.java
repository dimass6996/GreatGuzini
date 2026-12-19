package village.character;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.GdxNativesLoader;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static village.character.CharacterAppearance.Measure;

final class ArmClearanceTest {
    @BeforeAll static void loadGdxMath() { GdxNativesLoader.load(); }

    @Test void neutralAndSlimActorsUseTheOriginalPose() {
        var defaultAppearance=CharacterWardrobe.appearance(0);
        var solver=new ArmClearance();
        for (var appearance:new CharacterAppearance[]{defaultAppearance,
            defaultAppearance.with(Measure.BELLY,-.7f).with(Measure.MASS,-.8f)}) {
            solver.reshape(new CharacterMorph(appearance));
            assertFalse(solver.active());
            var result=solver.solve(1,new Vector3(.42f,1.02f,0),new Vector3(.46f,.83f,0),
                new Vector3(.48f,.68f,0),new Matrix4().translate(1,2,3));
            assertArrayEquals(new Matrix4().val,result.val,0);
        }
    }

    @Test void pullsAnOverlappingShortArmOutWithoutStretchingItsSegments() {
        var solver=new ArmClearance();
        solver.reshape(new CharacterMorph(CharacterWardrobe.appearance(0)
            .with(Measure.BELLY,1).with(Measure.MASS,.82f).with(Measure.ARM_LENGTH,-1)));
        assertTrue(solver.active());

        var shoulder=new Vector3(.43f,1.01f,-.08f);
        var elbow=new Vector3(.47f,.87f,-.04f);
        var wrist=new Vector3(.48f,.74f,.015f);
        var result=solver.solve(1,shoulder,elbow,wrist,new Matrix4());
        var shiftedShoulder=shoulder.cpy().mul(result);
        var shiftedElbow=elbow.cpy().mul(result);
        var shiftedWrist=wrist.cpy().mul(result);

        assertTrue(shiftedElbow.x>elbow.x+.10f);
        assertTrue(shiftedWrist.x>wrist.x+.15f);
        assertTrue(shiftedShoulder.z>shoulder.z);
        assertTrue(shiftedWrist.y<shiftedElbow.y);
        assertEquals(shoulder.dst(elbow),shiftedShoulder.dst(shiftedElbow),1e-5f);
        assertEquals(elbow.dst(wrist),shiftedElbow.dst(shiftedWrist),1e-5f);
    }

    @Test void oppositeArmsGetMirroredCorrectionsDuringAForwardSwing() {
        var solver=new ArmClearance();
        solver.reshape(new CharacterMorph(CharacterWardrobe.appearance(0)
            .with(Measure.MASS,1).with(Measure.TORSO_WIDTH,.8f).with(Measure.ARM_WIDTH,1)));
        var shoulder=new Vector3(.43f,1.01f,-.08f);
        var elbow=new Vector3(.49f,.81f,.14f);
        var wrist=new Vector3(.50f,.73f,.32f);
        var positive=solver.solve(1,shoulder,elbow,wrist,new Matrix4());
        shoulder.x*=-1;
        elbow.x*=-1;
        wrist.x*=-1;
        var negative=solver.solve(-1,shoulder,elbow,wrist,new Matrix4());
        var right=wrist.cpy().mul(negative);
        wrist.x*=-1;
        var left=wrist.cpy().mul(positive);
        assertEquals(left.x,-right.x,1e-5f);
        assertEquals(left.y,right.y,1e-5f);
        assertEquals(left.z,right.z,1e-5f);
    }

    @Test void shorteningTheSleeveDoesNotFoldTheShoulderTransitionBackIntoTheBody() {
        var morph=new CharacterMorph(CharacterWardrobe.appearance(0).with(Measure.BELLY,1)
            .with(Measure.MASS,.82f).with(Measure.ARM_LENGTH,-1));
        var point=new Vector3();
        for (float height:new float[]{.70f,.85f,.97f}) {
            float previous=Float.NEGATIVE_INFINITY;
            for (float x=.43f;x<=.90f;x+=.005f) {
                morph.point(x,height,-.04f,null,0,point);
                assertTrue(point.x>previous,"Fold at rest x="+x+", y="+height);
                previous=point.x;
            }
        }
    }
}
