package village.vehicle;

import com.badlogic.gdx.files.FileHandle;
import org.junit.jupiter.api.Test;
import village.character.VehicleAvatars.Envelope;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class VehicleDefinitionTest {
    private static final VehicleDefinition CAR=VehicleDefinition.load(new FileHandle(Path.of(
        VehicleDefinitionTest.class.getResource("/vehicle-lab/vaz2106.json").getPath()).toFile()));

    @Test void declaredWheelbaseAndDoorPivotsAgreeWithAssembly() {
        assertEquals(4,CAR.wheels().size());
        var front=CAR.wheels().stream().filter(VehicleDefinition.Wheel::steering).toList();
        assertEquals(2,front.size());
        var rear=CAR.wheels().stream().filter(wheel->!wheel.steering()).toList();
        assertEquals(CAR.wheelbase(),front.getFirst().center().z()-rear.getFirst().center().z(),.001f);
        assertEquals(4,CAR.seats().stream().map(VehicleDefinition.Seat::door).distinct().count());
        assertEquals(3,CAR.levels().size());
        assertEquals(6,CAR.paints().size());
        assertEquals(.275f,CAR.cargo().volume(),.002f);
    }

    @Test void extremeBodyUsesLocalFitAndReservesSpaceForPassengers() {
        var driver=CAR.seats().stream().filter(VehicleDefinition.Seat::driver).findFirst().orElseThrow();
        var extreme=new Envelope(2.22f,1.63f,.83f,.77f,.39f,.49f);
        var alone=VehicleSeatFit.solve(driver,extreme,null,false,-1,1,ignored->extreme.abovePelvis());
        var crowded=VehicleSeatFit.solve(driver,extreme,extreme,true,-1,1,ignored->extreme.abovePelvis());
        assertTrue(crowded.scale().x<alone.scale().x);
        assertTrue(crowded.slide()>alone.slide());
        assertTrue(crowded.roofGap()>.027f);
        assertTrue(crowded.doorGap()>.019f);
        assertTrue(crowded.dashGap()>.033f);
        assertTrue(crowded.scale().x>0 && crowded.scale().y>0 && crowded.scale().z>0);
        assertEquals(2.22f,extreme.stature());
    }

    @Test void smallBodyFitsWithoutCompressionAndSeatControlsStayInTravel() {
        var seat=CAR.seats().getFirst();
        var small=new Envelope(1.22f,.80f,.283f,.30f,.39f,.40f);
        var forward=VehicleSeatFit.solve(seat,small,null,false,1,1,ignored->small.abovePelvis());
        var backward=VehicleSeatFit.solve(seat,small,null,false,-1,-1,ignored->small.abovePelvis());
        assertEquals(1,forward.scale().x);
        assertEquals(1,forward.scale().y);
        assertEquals(1,forward.scale().z);
        assertTrue(forward.slide()>backward.slide());
        assertTrue(forward.lift()>backward.lift());
        assertTrue(forward.slide()<=seat.slideMax() && backward.slide()>=seat.slideMin());
    }

    @Test void rowSharesTheSamePartitionAndFitsDifferentWidths() {
        var left=CAR.seats().get(0);
        var right=CAR.seats().get(1);
        var wide=new Envelope(2.22f,1.56f,.76f,.64f,.42f,.5f);
        var narrow=new Envelope(1.22f,.80f,.29f,.30f,.39f,.40f);
        var a=VehicleSeatFit.solve(left,wide,narrow,false,0,0,x->wide.abovePelvis());
        var b=VehicleSeatFit.solve(right,narrow,wide,false,0,0,x->narrow.abovePelvis());
        assertEquals(a.minX(),b.maxX(),.00001f);
        assertTrue(a.pelvis().x-wide.halfWidth()*a.scale().x>b.pelvis().x+narrow.halfWidth()*b.scale().x);
        assertTrue(a.pelvis().x<left.anchor().x());
        assertEquals(1,b.scale().x);
    }
}
