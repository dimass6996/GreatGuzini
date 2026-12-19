package village.vehicle;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import java.util.ArrayList;
import java.util.List;

/** Driving parameters use m, kg, s, Nm and RPM. The visual definition supplies wheel geometry. */
public record VehicleDriveSpec(String vehicle, Drive drive,float axleSplitZ, VehicleDefinition.Point unladenCenter,
                               float passengerMass,float passengerCenterLift,List<VehicleDefinition.Collider> chassis,
                               VehicleDefinition.Collider sweepHull,Suspension suspension,Power power, Handling handling) {
    public enum Drive { FRONT, REAR, ALL }
    public record Suspension(float rest,float compression,float droop,float nominalSag,float frontSpring,float rearSpring,
                             float bumpDamping,float reboundDamping,float bumpStop,float loadCap) {}
    public record Power(float idleRpm,float redlineRpm,float torqueNm,float idleTorqueFraction,float peakRpm,
                        List<Float> gears,float reverse,float finalDrive,float efficiency,float shiftUp,float shiftDown,
                        float shiftSeconds,float topSpeed,float reverseSpeed,float creepSpeed,float shiftRoadGate) {
        public Power { gears=List.copyOf(gears); }
    }
    public record Handling(float serviceBrakeNm,float frontBrakeShare,float handbrakeNm,float lockedLateral,float drag,
                           float airAngularDamping,float longitudinalStiffness,float lateralStiffness,float wheelInertia,
                           float maxSteer,float fastSteer,float steerFadeSpeed,float steerResponse,float gasResponse,
                           float brakeResponse,float directionSwitchSpeed,float ccdRadius,float sweepSpeed) {}

    public VehicleDriveSpec {
        chassis=List.copyOf(chassis);
        if (vehicle.isBlank() || chassis.isEmpty() || passengerMass<=0 || suspension.rest()<=suspension.compression()
            || suspension.droop()<=0 || suspension.nominalSag()<=0 || suspension.nominalSag()>=suspension.compression()
            || suspension.frontSpring()<=0 || suspension.rearSpring()<=0 || suspension.loadCap()<=0
            || power.gears().isEmpty() || power.gears().stream().anyMatch(gear->!Float.isFinite(gear) || gear<=0)
            || power.idleRpm()>=power.shiftDown() || power.shiftDown()>=power.shiftUp()
            || power.shiftUp()>=power.redlineRpm() || power.finalDrive()<=0 || power.topSpeed()<=0
            || !(power.shiftRoadGate()>0 && power.shiftRoadGate()<=1)
            || handling.steerFadeSpeed()<=0 || handling.wheelInertia()<=0
            || !(handling.lockedLateral()>0 && handling.lockedLateral()<=1)
            || handling.frontBrakeShare()<0 || handling.frontBrakeShare()>1 || handling.ccdRadius()<=0) {
            throw new IllegalArgumentException("Invalid driving configuration for "+vehicle);
        }
        if (sweepHull==null) sweepHull=chassis.getFirst();
    }

    static VehicleDriveSpec load(FileHandle path) {
        var doc=new JsonReader().parse(path);
        var boxes=new ArrayList<VehicleDefinition.Collider>();
        for (var box:doc.get("chassis")) {
            boxes.add(collider(box,"Hull "+boxes.size()));
        }
        var sweepNode=doc.get("sweepHull");
        var sweepHull=sweepNode==null?null:collider(sweepNode,"Sweep hull");
        var s=doc.get("suspension");
        var suspension=new Suspension(f(s,"rest"),f(s,"compression"),f(s,"droop"),f(s,"nominalSag"),
            f(s,"frontSpring"),f(s,"rearSpring"),f(s,"bumpDamping"),f(s,"reboundDamping"),f(s,"bumpStop"),f(s,"loadCap"));
        var p=doc.get("power");
        var ratios=new ArrayList<Float>();
        for (float ratio:p.get("gears").asFloatArray()) ratios.add(ratio);
        var power=new Power(f(p,"idleRpm"),f(p,"redlineRpm"),f(p,"torqueNm"),f(p,"idleTorqueFraction"),
            f(p,"peakRpm"),ratios,f(p,"reverse"),f(p,"finalDrive"),f(p,"efficiency"),f(p,"shiftUp"),
            f(p,"shiftDown"),f(p,"shiftSeconds"),f(p,"topSpeed"),f(p,"reverseSpeed"),f(p,"creepSpeed"),f(p,"shiftRoadGate"));
        var h=doc.get("handling");
        var handling=new Handling(f(h,"serviceBrakeNm"),f(h,"frontBrakeShare"),f(h,"handbrakeNm"),f(h,"lockedLateral"),f(h,"drag"),
            f(h,"airAngularDamping"),f(h,"longitudinalStiffness"),f(h,"lateralStiffness"),f(h,"wheelInertia"),
            f(h,"maxSteer"),f(h,"fastSteer"),f(h,"steerFadeSpeed"),f(h,"steerResponse"),f(h,"gasResponse"),
            f(h,"brakeResponse"),f(h,"directionSwitchSpeed"),f(h,"ccdRadius"),f(h,"sweepSpeed"));
        return new VehicleDriveSpec(doc.getString("vehicle"),Drive.valueOf(doc.getString("drive")),
            f(doc,"axleSplitZ"),point(doc,"unladenCenter"),f(doc,"passengerMass"),f(doc,"passengerCenterLift"),
            boxes,sweepHull,suspension,power,handling);
    }

    boolean front(VehicleDefinition.Wheel wheel) { return wheel.center().z()>axleSplitZ; }

    boolean driven(VehicleDefinition.Wheel wheel) {
        return drive==Drive.ALL || (drive==Drive.FRONT)==front(wheel);
    }

    private static VehicleDefinition.Collider collider(JsonValue node,String defaultId) {
        return new VehicleDefinition.Collider(node.getString("id",defaultId),point(node,"center"),point(node,"size"));
    }

    private static float f(JsonValue node,String key) {
        float value=node.getFloat(key);
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite "+key);
        return value;
    }

    private static VehicleDefinition.Point point(JsonValue node,String key) {
        var v=node.get(key).asFloatArray();
        if (v.length!=3) throw new IllegalArgumentException("Expected 3 coordinates for "+key);
        return new VehicleDefinition.Point(v[0],v[1],v[2]);
    }
}
