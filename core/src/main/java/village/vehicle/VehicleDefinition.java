package village.vehicle;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** Units are metres and kilograms. +Y is up and +Z is forward. IDs refer to glTF nodes. */
public record VehicleDefinition(
    String id, String label, Point dimensions, float massKg, float wheelbase,
    List<String> levels, List<Joint> joints, List<Wheel> wheels, List<Seat> seats,
    ControlRig controls, List<Camera> cameras,
    Bounds cargo, List<Collider> colliders, String paintMaterial, List<Paint> paints
) {
    public record Point(float x,float y,float z) {
        public Vector3 vector() { return new Vector3(x,y,z); }
    }

    public record Joint(String node,String label,Point pivot,Point axis,float openDegrees) {}
    public record Wheel(String node,boolean steering,Point center,float radius,float width) {}
    public record Seat(String id,String label,String node,String door,Point anchor,Point entry,Point exit,
                       float slideMin,float slideMax,float liftMin,float liftMax,float leanDegrees,
                       float roof,float halfWidth,float frontLimit,float sideTravel,float floor,float footFront,
                       List<Point> feet,boolean driver) {
        public Seat { feet=List.copyOf(feet); }
    }

    public record ControlRig(String wheelNode,Point wheelAxis,List<Point> grips,String columnNode,Point columnMount,
                             float columnLength,String pedalNode,float reachMin,float reachMax,float riseMin,float riseMax,
                             float sideTravel,Point pedalCenter,Point pedalMinOffset,Point pedalMaxOffset) {
        public ControlRig { grips=List.copyOf(grips); }
    }
    public record Bounds(Point min,Point max) {
        public float volume() { return (max.x-min.x)*(max.y-min.y)*(max.z-min.z); }
    }
    public record Collider(String id,Point center,Point size) {}
    public record Paint(String label,String rgb) {}
    public record Camera(String id,Point eye,Point target,float fieldOfView,Bounds eyeSpace) {}

    public VehicleDefinition {
        if (id.isBlank() || massKg<=0 || wheelbase<=0 || levels.isEmpty() || seats.isEmpty() || paints.isEmpty()) {
            throw new IllegalArgumentException("Invalid vehicle "+id);
        }
        checkPositive(dimensions);
        if (cargo.max.x<=cargo.min.x || cargo.max.y<=cargo.min.y || cargo.max.z<=cargo.min.z) {
            throw new IllegalArgumentException("Invalid cargo area");
        }
        var unique=new HashSet<String>();
        for (var joint:joints) if (!unique.add(joint.node)) throw new IllegalArgumentException(joint.node);
        if (seats.stream().filter(Seat::driver).count()!=1) throw new IllegalArgumentException("Expected one driver seat");
        for (var seat:seats) {
            if (seat.halfWidth<=0 || seat.sideTravel<0 || seat.floor>=seat.anchor.y ||
                seat.footFront<=seat.anchor.z+seat.slideMax || seat.slideMax<seat.slideMin || seat.liftMax<seat.liftMin ||
                seat.roof<=seat.anchor.y+seat.liftMax || seat.frontLimit<=seat.anchor.z+seat.slideMax+.034f || !unique.contains(seat.door)) {
                throw new IllegalArgumentException("Invalid seat "+seat.id);
            }
        }
        for (var box:colliders) checkPositive(box.size);
        if (controls.columnLength<=0 || controls.reachMax<controls.reachMin || controls.riseMax<controls.riseMin
            || controls.sideTravel<0 || controls.pedalMinOffset.y>controls.pedalMaxOffset.y
            || controls.pedalMinOffset.z>controls.pedalMaxOffset.z) {
            throw new IllegalArgumentException("Invalid control travel");
        }
        requirePair(controls.grips);
        for (var seat:seats) requirePair(seat.feet);
        levels=List.copyOf(levels);
        joints=List.copyOf(joints);
        wheels=List.copyOf(wheels);
        seats=List.copyOf(seats);
        colliders=List.copyOf(colliders);
        paints=List.copyOf(paints);
        cameras=List.copyOf(cameras);
    }

    private static void requirePair(List<Point> targets) {
        if (targets.size()!=2) throw new IllegalArgumentException("Expected two left/right sockets");
    }

    private static void checkPositive(Point point) {
        if (!(point.x>0 && point.y>0 && point.z>0)) throw new IllegalArgumentException("Invalid dimensions "+point);
    }

    public static VehicleDefinition load(FileHandle path) {
        var root=new JsonReader().parse(path);
        if (root.getInt("version")!=1) throw new IllegalArgumentException("Unknown vehicle format");
        List<Joint> joints=new ArrayList<>();
        for (var j:root.get("joints")) joints.add(new Joint(j.getString("node"),j.getString("label"),
            point(j,"pivot"),point(j,"axis"),j.getFloat("open")));
        List<Wheel> wheels=new ArrayList<>();
        for (var w:root.get("wheels")) wheels.add(new Wheel(w.getString("node"),w.getBoolean("steering"),
            point(w,"center"),w.getFloat("radius"),w.getFloat("width")));
        List<Seat> seats=new ArrayList<>();
        for (var s:root.get("seats")) {
            var slide=s.get("slide").asFloatArray();
            var lift=s.get("lift").asFloatArray();
            seats.add(new Seat(s.getString("id"),s.getString("label"),s.getString("node",""),s.getString("door"),
                point(s,"anchor"),point(s,"entry"),point(s,"exit"),slide[0],slide[1],lift[0],lift[1],
                s.getFloat("lean"),s.getFloat("roof"),s.getFloat("halfWidth"),s.getFloat("frontLimit"),
                s.getFloat("sideTravel",0),s.getFloat("floor",point(s,"anchor").y()-.26f),
                s.getFloat("footFront",s.getFloat("frontLimit")),
                pair(s,"feet"),s.getBoolean("driver",false)));
        }
        List<Collider> colliders=new ArrayList<>();
        for (var c:root.get("colliders")) colliders.add(new Collider(c.getString("id"),point(c,"center"),point(c,"size")));
        List<Paint> paints=new ArrayList<>();
        for (var c:root.get("paints")) paints.add(new Paint(c.getString("label"),c.getString("rgb")));
        var cargo=root.get("cargo");
        var steering=root.get("steering");
        float[] reach=steering.get("reach").asFloatArray();
        float[] rise=steering.get("rise").asFloatArray();
        var rig=new ControlRig(steering.getString("node"),point(steering,"axis"),pair(steering,"grips"),
            steering.getString("column"),point(steering,"mount"),steering.getFloat("length"),steering.getString("pedals"),
            reach[0],reach[1],rise[0],rise[1],steering.getFloat("sideTravel",0),
            point(steering,"pedalCenter"),point(steering,"pedalMinOffset"),point(steering,"pedalMaxOffset"));
        List<Camera> cameras=new ArrayList<>();
        for (var c:root.get("cameras")) cameras.add(new Camera(c.getString("id"),point(c,"eye"),
            point(c,"target"),c.getFloat("fov"),c.has("eyeMin")?new Bounds(point(c,"eyeMin"),point(c,"eyeMax")):null));
        return new VehicleDefinition(root.getString("id"),root.getString("label"),point(root,"dimensions"),
            root.getFloat("massKg"),root.getFloat("wheelbase"),List.of(root.get("levels").asStringArray()),
            joints,wheels,seats,rig,
            cameras,new Bounds(point(cargo,"min"),point(cargo,"max")),colliders,
            root.getString("paintMaterial"),paints);
    }

    public Camera camera(String id) {
        return cameras.stream().filter(camera->camera.id().equals(id)).findFirst().orElseThrow();
    }

    private static List<Point> pair(JsonValue json,String key) {
        var a=json.get(key);
        if (a.size!=2) throw new IllegalArgumentException(key);
        return List.of(point(a.get(0)),point(a.get(1)));
    }

    private static Point point(JsonValue value,String field) {
        return point(value.get(field));
    }

    private static Point point(JsonValue value) {
        var v=value.asFloatArray();
        if (v.length!=3 || !Float.isFinite(v[0]) || !Float.isFinite(v[1]) || !Float.isFinite(v[2])) {
            throw new IllegalArgumentException("Invalid vehicle point "+value);
        }
        return new Point(v[0],v[1],v[2]);
    }
}
