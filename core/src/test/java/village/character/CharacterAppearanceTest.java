package village.character;

import com.badlogic.gdx.math.Vector3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;

import static org.junit.jupiter.api.Assertions.*;
import static village.character.CharacterAppearance.*;

final class CharacterAppearanceTest {
    @TempDir Path temp;

    @Test void savesVersionedDataAndFallsBackToTheLastSavedProfile() throws IOException {
        var path=temp.resolve("profile.json");
        var first=CharacterWardrobe.appearance(1).with(Measure.EYE_RIGHT,-.83f)
                .withEyes("417891").with(Slot.HAIR,new Garment("sideburns","5a3d28","fff1dc"));
        var latest=first.with(Measure.BELLY,.99f);
        assertEquals(first,AppearanceFile.decode(AppearanceFile.encode(first)));
        AppearanceFile.write(path,first);
        AppearanceFile.write(path,latest);
        assertEquals(latest,AppearanceFile.read(path));
        Files.writeString(path,"broken");
        assertEquals(first,AppearanceFile.read(path));
    }

    @Test void rejectsUnsupportedFilesAndInvalidSliders() {
        assertThrows(IllegalArgumentException.class,()->AppearanceFile.decode("{\"version\":99}"));
        assertThrows(IllegalArgumentException.class,()->CharacterWardrobe.appearance(0).with(Measure.HEIGHT,Float.NaN));
        assertThrows(IllegalArgumentException.class,()->CharacterWardrobe.appearance(0).with(Measure.HEIGHT,1.1f));
    }

    @Test void aSliderGestureCommitsOneReversibleEdit() {
        var initial=CharacterWardrobe.appearance(0);
        var history=new CreatorHistory(initial);
        history.begin();
        history.preview(initial.with(Measure.NOSE_SIZE,.28f));
        var end=initial.with(Measure.NOSE_SIZE,.74f);
        history.preview(end);
        history.commit();
        history.undo();
        assertSame(initial,history.value());
        assertFalse(history.canUndo());
        history.redo();
        assertSame(end,history.value());
    }

    @Test void everySliderChangesActualPositionsInItsEditingSpace() {
        var defaults=CharacterWardrobe.appearance(0);
        var base=new Vector3();
        var changed=new Vector3();
        var original=new CharacterMorph(defaults);
        for (var measure:Measure.values()) {
            var morph=new CharacterMorph(defaults.with(measure,1));
            Slot slot=measure==Measure.MOUSTACHE_SIZE?Slot.FACIAL:null;
            float peak=0;
            for (float x=-.88f;x<=.89f;x+=.045f) for (float y=.025f;y<=1.74f;y+=.045f)
                for (float z=-.44f;z<=.45f;z+=.075f) {
                    original.point(x,y,z,slot,0,base);
                    morph.point(x,y,z,slot,0,changed);
                    peak=Math.max(peak,base.dst(changed));
                }
            assertTrue(peak>.005f,measure+" produced no visible change");
        }
    }

    @Test void bothExtremeEnvelopesRemainFiniteAndLeaveTheFloorAnchored() {
        var defaults=CharacterWardrobe.appearance(0);
        var out=new Vector3();
        for (float sign:new float[]{-1,1}) {
            var measurements=new EnumMap<Measure,Float>(Measure.class);
            for (var m:Measure.values()) measurements.put(m,sign);
            var warp=new CharacterMorph(new CharacterAppearance(measurements,defaults.garments(),""));
            warp.point(.26f,0,.20f,Slot.SHOES,0,out);
            assertEquals(0,out.y,1e-6);
            for (float x=-.9f;x<=.91f;x+=.09f) for (float y=.01f;y<1.78f;y+=.07f)
                for (float z=-.45f;z<.48f;z+=.1f) {
                    if (y>1.17f && Math.abs(x)>.46f) continue;
                    warp.point(x,y,z,null,0,out);
                    assertTrue(Float.isFinite(out.len2()) && out.y>=0 && out.y<3.1f
                        && Math.abs(out.x)<2f && Math.abs(out.z)<1.3f,out.toString());
                }
        }
    }

    @Test void leftEyeSizeDoesNotSkewTheOtherEye() {
        var defaults=CharacterWardrobe.appearance(0);
        var warped=new CharacterMorph(defaults.with(Measure.EYE_LEFT,1));
        var left=warped.point(.158f,1.48f,.260f,null,0,new Vector3());
        var right=warped.point(-.158f,1.48f,.260f,null,0,new Vector3());
        assertTrue(left.x>.175f);
        assertEquals(-.158f,right.x,1e-6);
    }
}
