package village.vehicle;

import village.controls.TravelFrame;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g3d.Renderable;
import com.badlogic.gdx.graphics.g3d.RenderableProvider;
import com.badlogic.gdx.graphics.g3d.model.Node;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Pool;
import net.mgsx.gltf.loaders.glb.GLBLoader;
import net.mgsx.gltf.scene3d.attributes.PBRColorAttribute;
import net.mgsx.gltf.scene3d.scene.Scene;
import net.mgsx.gltf.scene3d.scene.SceneAsset;

import java.util.HashMap;
import java.util.Map;

/** glTF assembly. State is expressed with IDs and angles, independent of the loaded LOD. */
final class VehicleVisual implements RenderableProvider,AutoCloseable {
    private static final String ROOT="vehicle-lab/";
    private final VehicleDefinition definition;
    private final Map<Integer,SceneAsset> assets=new HashMap<>();
    private final Map<String,Quaternion> rest=new HashMap<>();
    private final float[] joints,targets;
    private final Map<String,Vector3> seatOffsets=new HashMap<>();
    private final Map<String,Vector3> seatRest=new HashMap<>();
    private Scene scene;
    private int lod,paint;
    private boolean original,lights,cutaway,brakeLamp,reverseLamp;
    private VehicleDynamics driving;
    private float drivingAlpha;
    private final Matrix4 drivingPose=new Matrix4();
    private float turn,turnTarget,spin,spinTarget;
    private final Vector3 columnOffset=new Vector3(),pedalOffset=new Vector3();

    VehicleVisual(VehicleDefinition definition) {
        this.definition=definition;
        joints=new float[definition.joints().size()];
        targets=new float[joints.length];
        rebuild();
    }

    VehicleDefinition.ControlRig controlRig() { return definition.controls(); }
    int lod() { return lod; }
    int paint() { return paint; }
    boolean isOriginal() { return original; }
    boolean lights() { return lights; }
    boolean open(int index) { return targets[index]!=0; }
    float steering() { return turn; }

    void open(int index,boolean state) { targets[index]=state?definition.joints().get(index).openDegrees():0; }
    void all(boolean value) {
        for (int i=0;i<joints.length;i++) open(i,value);
    }
    void steer(float degrees) { turnTarget=MathUtils.clamp(degrees,-33,33); }
    void spin(float amount) { spinTarget+=amount; }
    void cutaway(boolean state) {
        cutaway=state;
        if (!original) {
            for (String id:new String[]{"Roof","Headliner"}) {
                var part=scene.modelInstance.getNode(id,true);
                if (part!=null) for (var mesh:part.parts) mesh.enabled=!state;
            }
        }
    }
    void lights(boolean value) { lights=value; materials(); }
    void runningLamps(boolean braking,boolean reversing) {
        if (brakeLamp==braking && reverseLamp==reversing) return;
        brakeLamp=braking;
        reverseLamp=reversing;
        materials();
    }

    void park(Matrix4 transform) { scene.modelInstance.transform.set(transform); }

    Matrix4 socket(String name,Matrix4 out) {
        return out.set(scene.modelInstance.transform).mul(node(name).globalTransform);
    }

    void panelAngle(int index,float degrees) {
        if (joints[index]==degrees) return;
        joints[index]=targets[index]=degrees;
        pose();
    }

    void driving(VehicleDynamics car,float alpha) {
        driving=car;
        drivingAlpha=alpha;
        car.transform(alpha,drivingPose);
        scene.modelInstance.transform.set(drivingPose);
        turn=car.steer(alpha);
        turnTarget=turn;
        pose();
    }
    void paint(int value) { paint=Math.floorMod(value,definition.paints().size()); materials(); }
    void original(boolean value) { if (original!=value) { original=value; rebuild(); } }
    void lod(int value) {
        value=Math.floorMod(value,definition.levels().size());
        if (lod!=value || original) {
            lod=value;
            original=false;
            rebuild();
        }
    }

    void seat(String node,float side,float slide,float lift) {
        if (node.isEmpty()) return;
        var offset=seatOffsets.computeIfAbsent(node,key->new Vector3());
        if (offset.x==side && offset.y==lift && offset.z==slide) return;
        offset.set(side,lift,slide);
        if (!original) {
            moveSeat(node);
            scene.modelInstance.calculateTransforms();
        }
    }

    void update(float elapsed) {
        float blend=1-(float)Math.exp(-9*elapsed);
        boolean changed=false;
        for (int i=0;i<joints.length;i++) {
            float next=approach(joints[i],targets[i],blend);
            changed|=next!=joints[i];
            joints[i]=next;
        }
        float nextTurn=approach(turn,turnTarget,blend);
        float nextSpin=approach(spin,spinTarget,blend);
        changed|=nextTurn!=turn || nextSpin!=spin;
        turn=nextTurn;
        spin=nextSpin;
        if (changed) pose();
    }

    private float approach(float value,float target,float blend) {
        return Math.abs(value-target)<.018f?target:MathUtils.lerp(value,target,blend);
    }

    void settle() {
        System.arraycopy(targets,0,joints,0,joints.length);
        turn=turnTarget;
        spin=spinTarget;
        pose();
    }

    float renderedFrontAxleAngle(String nodeName) {
        var axle=new Vector3(Vector3.X).rot(node(nodeName).globalTransform);
        return (float)Math.toDegrees(Math.atan2(-axle.z,axle.x));
    }

    float renderedWheelTwist() {
        var wheel=node(definition.controls().wheelNode());
        var rimUp=new Vector3(Vector3.Y).rot(wheel.globalTransform);
        return -rimUp.x;
    }

    Vector3[] handTargets() {
        return handTargets(columnOffset.x,columnOffset.y,columnOffset.z,0);
    }

    Vector3[] handTargets(float x,float y,float z,float climb) {
        return handTargets(x,y,z,climb,climb);
    }

    Vector3[] handTargets(float x,float y,float z,float climbLeft,float climbRight) {
        var center=seatRest.get(definition.controls().wheelNode());
        var rig=definition.controls();
        var axis=rig.wheelAxis().vector();
        float twist=TravelFrame.steeringWheelRotation(turn);
        var left=rig.grips().getFirst().vector().sub(center)
            .rotate(axis,MathUtils.clamp(twist+climbLeft,-72,54)).add(center).add(x,y,z);
        var right=rig.grips().getLast().vector().sub(center)
            .rotate(axis,MathUtils.clamp(twist-climbRight,-54,72)).add(center).add(x,y,z);
        return new Vector3[]{left,right};
    }

    Vector3[] steeringRim() {
        var rig=definition.controls();
        var center=seatRest.get(rig.wheelNode());
        float radius=rig.grips().getFirst().vector().dst(rig.grips().getLast().vector())*.5f;
        var up=rig.wheelAxis().vector().crs(Vector3.X).nor();
        var points=new Vector3[21];
        for (int i=0;i<20;i++) {
            float angle=18f*i;
            points[i]=new Vector3(center).mulAdd(Vector3.X,MathUtils.cosDeg(angle)*radius)
                .mulAdd(up,MathUtils.sinDeg(angle)*radius);
        }
        points[20]=center;
        return points;
    }

    void controls(Vector3 wheel,Vector3 pedals) {
        if (columnOffset.equals(wheel) && pedalOffset.equals(pedals)) return;
        columnOffset.set(wheel);
        pedalOffset.set(pedals);
        placeControls();
        scene.modelInstance.calculateTransforms();
    }

    void verifyClosedPanels() {
        if (original) return;
        for (int i=0;i<joints.length;i++) {
            var name=definition.joints().get(i).node();
            if (joints[i]!=0 || Math.abs(node(name).rotation.dot(rest.get(name)))<.99999f) {
                throw new IllegalStateException("Panel did not close: "+name);
            }
        }
    }

    private void rebuild() {
        int key=original?-1:lod;
        scene=new Scene(assets.computeIfAbsent(key,k->new GLBLoader().load(Gdx.files.classpath(
            ROOT+(k<0?"source-preview.glb":definition.levels().get(k))))).scene);
        rest.clear();
        seatRest.clear();
        if (!original) {
            for (var j:definition.joints()) keep(j.node());
            for (var w:definition.wheels()) keep(w.node());
            keep(definition.controls().wheelNode());
            seatRest.put(definition.controls().wheelNode(),new Vector3(node(definition.controls().wheelNode()).translation));
            seatRest.put(definition.controls().pedalNode(),new Vector3(node(definition.controls().pedalNode()).translation));
            for (var s:definition.seats()) if (!s.node().isEmpty()) {
                seatRest.put(s.node(),new Vector3(node(s.node()).translation));
                moveSeat(s.node());
            }
        }
        materials();
        cutaway(cutaway);
        pose();
    }

    private void moveSeat(String name) {
        node(name).translation.set(seatRest.get(name));
        var offset=seatOffsets.get(name);
        if (offset!=null) node(name).translation.add(offset);
    }

    private void keep(String name) { rest.put(name,new Quaternion(node(name).rotation)); }

    private Node node(String name) {
        var n=scene.modelInstance.getNode(name,true);
        if (n==null) throw new IllegalStateException("Missing glTF node "+name);
        return n;
    }

    private void pose() {
        if (original) return;
        for (int i=0;i<joints.length;i++) {
            var j=definition.joints().get(i);
            node(j.node()).rotation.set(rest.get(j.node())).mul(new Quaternion().setFromAxis(j.axis().vector(),joints[i]));
        }
        if (driving==null) for (var w:definition.wheels()) {
            node(w.node()).rotation.set(rest.get(w.node())).mul(new Quaternion().setFromAxis(Vector3.Y,w.steering()?turn:0))
                .mul(new Quaternion().setFromAxis(Vector3.X,spin));
        } else for (var wheel:driving.wheels()) {
            var name=wheel.definition.node();
            var node=node(name);
            node.translation.set(wheel.localMount).sub(0,MathUtils.lerp(wheel.previousLength,wheel.length,drivingAlpha),0);
            node.rotation.set(rest.get(name)).mul(new Quaternion().setFromAxis(Vector3.Y,
                MathUtils.lerp(wheel.previousSteer,wheel.steer,drivingAlpha))).mul(new Quaternion().setFromAxis(Vector3.X,
                MathUtils.lerp(wheel.previousSpin,wheel.spin,drivingAlpha)));
        }
        String wheel=definition.controls().wheelNode();
        node(wheel).rotation.set(rest.get(wheel)).mul(new Quaternion().setFromAxis(definition.controls().wheelAxis().vector(),TravelFrame.steeringWheelRotation(turn)));
        placeControls();
        scene.modelInstance.calculateTransforms();
    }

    private void placeControls() {
        var steering=node(definition.controls().wheelNode());
        steering.translation.set(seatRest.get(definition.controls().wheelNode())).add(columnOffset);
        node(definition.controls().pedalNode()).translation.set(seatRest.get(definition.controls().pedalNode())).add(pedalOffset);
        var wheelStart=steering.translation.cpy().add(0,0,.043f);
        var end=definition.controls().columnMount().vector();
        var axis=end.cpy().sub(wheelStart);
        var tube=node(definition.controls().columnNode());
        tube.translation.set(wheelStart).lerp(end,.5f);
        tube.scale.set(1,axis.len()/definition.controls().columnLength(),1);
        tube.rotation.setFromCross(Vector3.Y,axis.nor());
    }

    private void materials() {
        if (original) return;
        var paintColor=Color.valueOf(definition.paints().get(paint).rgb());
        paintColor.set(linear(paintColor.r),linear(paintColor.g),linear(paintColor.b),1);
        for (var material:scene.modelInstance.materials) {
            if (material.id.equals(definition.paintMaterial())) material.set(PBRColorAttribute.createBaseColorFactor(paintColor));
            if (material.id.equals("Headlamp")) {
                material.set(PBRColorAttribute.createEmissive(lights?new Color(.84f,.69f,.36f,1):new Color(.04f,.035f,.022f,1)));
            } else if (material.id.equals("BrakeLight")) {
                material.set(PBRColorAttribute.createEmissive(brakeLamp?new Color(2.4f,.078f,.027f,1)
                    :lights?new Color(.34f,.018f,.006f,1):new Color(.05f,.003f,.002f,1)));
            } else if (material.id.equals("Reverse")) {
                material.set(PBRColorAttribute.createEmissive(reverseLamp?new Color(1.40f,1.35f,.86f,1):Color.BLACK));
            }
        }
    }

    private static float linear(float value) {
        return value<=.04045f?value/12.92f:(float)Math.pow((value+.055f)/1.055f,2.4);
    }

    @Override public void getRenderables(Array<Renderable> out,Pool<Renderable> pool) {
        scene.modelInstance.getRenderables(out,pool);
    }

    @Override public void close() {
        assets.values().forEach(SceneAsset::dispose);
    }
}
