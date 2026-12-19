package village.character;

import com.badlogic.gdx.graphics.g3d.Renderable;
import com.badlogic.gdx.graphics.g3d.RenderableProvider;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Pool;

import java.util.LinkedHashMap;
import java.util.Map;

import static village.character.CharacterAppearance.Measure;

/** Shares the existing character assets and deformation without depending on the vehicle scene or UI. */
public final class VehicleAvatars implements AutoCloseable {
    public static final float MAX_DRIVER_ARM_STRETCH=1.27f;
    private final CharacterWardrobe wardrobe=new CharacterWardrobe(true);
    private final Array<Person> people=new Array<>();

    public record Envelope(float stature,float abovePelvis,float halfWidth,float bellyDepth,float armReach,float legReach) {}
    public record SeatResult(float handGap,float footGap,float soleGap,Vector3 eye,
                             BoundingBox torso,BoundingBox head,float armOverlap,float armStretch) {}

    /** Cross sections of the dressed torso in the same frame used to skin it. */
    public static final class SeatedTorso {
        private final float[][] slices;
        private final Matrix4 toRest;
        private final Vector3 local=new Vector3();
        private final float widthScale,depthScale;

        private SeatedTorso(float[][] slices,Vector3 pelvis,Vector3 anchor,Vector3 scale,float lean,float depth) {
            this.slices=slices;
            toRest=new Matrix4().translate(anchor).scale(scale.x,scale.y,scale.z*depth)
                .rotate(Vector3.X,lean).translate(-pelvis.x,-pelvis.y,-pelvis.z).inv();
            widthScale=scale.x;
            depthScale=scale.z*depth;
        }

        public float overlap(float x,float y,float z,float padding) {
            local.set(x,y,z).mul(toRest);
            if (local.y<slices[0][0] || local.y>=slices[slices.length-1][0]) return 0;
            int i=0;
            while (local.y>slices[i+1][0]) i++;
            var low=slices[i];
            var high=slices[i+1];
            float t=MathUtils.norm(low[0],high[0],local.y);
            float width=MathUtils.lerp(low[1],high[1],t)+padding/widthScale;
            float side=local.x/width;
            if (Math.abs(side)>=1) return 0;
            float back=MathUtils.lerp(low[2],high[2],t);
            float front=MathUtils.lerp(low[3],high[3],t);
            float depth=(front-back)*.5f+padding/depthScale;
            float longitudinal=(local.z-(front+back)*.5f)/depth;
            float distance=(float)Math.sqrt(side*side+longitudinal*longitudinal);
            return Math.max(0,(1-distance)*Math.min(width*widthScale,depth*depthScale));
        }
    }

    public static CharacterAppearance preset(int index) { return CharacterWardrobe.appearance(index); }

    public Person create(CharacterAppearance appearance) {
        var person=new Person(wardrobe.actor(0,0),appearance,false);
        people.add(person);
        return person;
    }

    public static final class Person implements RenderableProvider,AutoCloseable {
        private final CharacterWardrobe.Actor actor;
        private CharacterAppearance appearance;
        private CreatorEyes eyes;
        private Envelope envelope;
        private float[][] torso;
        private AvatarGeometry.FitShape shape;
        private final Matrix4 seatLocal=new Matrix4(), mounted=new Matrix4();
        private final Vector3 eyeCenter=new Vector3();
        private boolean walking;
        final boolean external;
        private Map<String,Matrix4> seatPose=Map.of();
        private float seatLook,seatPitch,seatRoll,seatFore,seatBob;

        public boolean external() { return external; }

        public Map<String,Matrix4> seatedPalette() {
            var result=new LinkedHashMap<String,Matrix4>();
            seatPose.forEach((name,transform)->result.put(name,seatLocal.cpy().mul(transform)));
            return result;
        }

        /** In vehicle coordinates. The neck carries the seat motion without the head's look rotation. */
        public Vector3 seatedEye(Vector3 out) {
            return out.set(eyeCenter).mul(seatPose.get("neck")).mul(seatLocal);
        }

        public void seatMotion(float look,float pitch,float roll,float fore,float bob) {
            seatLook=look;
            seatPitch=pitch;
            seatRoll=roll;
            seatFore=fore;
            seatBob=bob;
        }

        Person(CharacterWardrobe.Actor actor,CharacterAppearance appearance,boolean external) {
            this.actor=actor;
            this.external=external;
            appearance(appearance);
        }

        public CharacterAppearance appearance() { return appearance; }

        public void appearance(CharacterAppearance next) {
            actor.edit(next);
            appearance=next;
            if (!external && eyes==null && !next.eyes().isEmpty()) eyes=new CreatorEyes(actor.editableBody());
            if (eyes!=null) eyes.color(next.eyes());
            var morph=new CharacterMorph(next);
            // The eye surface of the current body mesh lies near z=.278 m in bind space.
            morph.point(.115f,1.456f,.278f,null,0,eyeCenter);
            eyeCenter.lerp(morph.point(-.115f,1.456f,.278f,null,0,new Vector3()),.5f);
            shape=actor.poseGeometry().fitShape();
            torso=shape.slices().length>1?shape.slices():ArmClearance.torso(morph);
            var p=actor.poseGeometry().restJoint("pelvis");
            float above=shape.head().max.y-p.y;
            float half=Math.max(halfWidth(shape.torso()),halfWidth(shape.head()));
            float front=shape.torso().max.z-p.z;
            envelope=new Envelope(actor.stature(),above,half,front,limb("upper_arm.L","forearm.L","hand.L"),
                limb("thigh.L","shin.L","foot.L"));
        }

        public Envelope envelope() { return envelope; }

        public float soleDrop(boolean left) {
            return Math.max(.035f,footJoint(left).y-footBounds(left).min.y);
        }

        public float toeOverhang(boolean left) {
            return Math.max(.05f,footBounds(left).max.z-footJoint(left).z);
        }

        private BoundingBox footBounds(boolean left) { return left?shape.leftFoot():shape.rightFoot(); }
        private Vector3 footJoint(boolean left) { return actor.poseGeometry().restJoint(left?"foot.L":"foot.R"); }

        private float halfWidth(BoundingBox box) { return Math.max(-box.min.x,box.max.x); }

        public float headHeight(float lean) {
            var origin=actor.poseGeometry().restJoint("pelvis");
            var box=new BoundingBox(shape.head()).mul(new Matrix4()
                .rotate(Vector3.X,lean).translate(-origin.x,-origin.y,-origin.z));
            return box.max.y;
        }

        public BoundingBox dressedHead(Vector3 anchor,Vector3 scale,float lean) {
            var origin=actor.poseGeometry().restJoint("pelvis");
            return new BoundingBox(shape.head()).mul(new Matrix4().translate(anchor).scale(scale.x,scale.y,scale.z)
                .rotate(Vector3.X,lean).translate(-origin.x,-origin.y,-origin.z));
        }

        public SeatedTorso seatedTorso(Vector3 anchor,Vector3 scale,float lean,float depth) {
            return new SeatedTorso(torso,actor.poseGeometry().restJoint("pelvis"),anchor,scale,lean,depth);
        }

        public Vector3 seatedJoint(String name,Vector3 anchor,Vector3 scale,float lean) {
            var geometry=actor.poseGeometry();
            return geometry.restJoint(name).sub(geometry.restJoint("pelvis"))
                .rotate(Vector3.X,lean).scl(scale).add(anchor);
        }

        public Vector3 shoulder(boolean left,Vector3 anchor,Vector3 scale,float lean,float minX,float maxX) {
            float sign=left?1:-1;
            var center=seatedJoint(left?"upper_arm.L":"upper_arm.R",anchor,scale,lean);
            float spread=MathUtils.clamp((envelope.halfWidth()-.48f)*.38f,.017f,.098f)*scale.x;
            center.x=MathUtils.clamp(center.x+sign*spread,minX+.078f,maxX-.078f);
            // A short driver reaches with the shoulder girdle before the elbows extend.
            center.z+=.053f+MathUtils.clamp((.433f-envelope.armReach())*1.14f,0,.148f);
            return center;
        }

        public SeatResult sit(Vector3 anchor,Vector3 scale,float lean,Vector3[] hands,Vector3[] feet,
                              float floor,float minX,float maxX,float torsoDepth) {
            return sit(anchor,scale,lean,hands,feet,floor,minX,maxX,torsoDepth,null,0);
        }

        public SeatResult sit(Vector3 anchor,Vector3 scale,float lean,Vector3[] hands,Vector3[] feet,
                              float floor,float minX,float maxX,float torsoDepth,Vector3 socket,float socketWeight) {
            var geometry=actor.poseGeometry();
            var pose=new LinkedHashMap<String,Matrix4>();
            var pelvis=geometry.restJoint("pelvis");
            var chest=new Matrix4().rotate(Vector3.X,lean).translate(-pelvis.x,-pelvis.y,-pelvis.z);
            var dressedChest=new Matrix4().scl(1,1,torsoDepth).mul(chest);
            for (String id:new String[]{"root","pelvis","spine","chest"}) pose.put(id,dressedChest);
            for (String id:new String[]{"neck","head","clavicle.L","clavicle.R"}) pose.put(id,chest);

            var placement=new Matrix4().translate(anchor).scale(scale.x,scale.y,scale.z);
            seatLocal.set(placement);
            var seatedTorso=seatedTorso(anchor,scale,lean,torsoDepth);
            float handGap=0,footGap=0,armOverlap=0,armStretch=1,soleGap=Float.POSITIVE_INFINITY;
            for (int i=0;i<2;i++) {
                String s=i==0?".L":".R";
                float sign=i==0?1:-1;
                Vector3 hip=geometry.restJoint("thigh"+s);
                var hipPosition=hip.cpy().sub(pelvis);
                var footTarget=relative(feet[i],anchor,scale);
                var legs=chain(geometry,pose,"thigh"+s,"shin"+s,"foot"+s,hipPosition,footTarget,
                    new Vector3(sign*.19f,.86f,.69f),null,null,1);
                pose.put("toe"+s,pose.get("foot"+s));
                Vector3 ankle=legs.end.cpy().mul(placement);
                footGap=Math.max(footGap,ankle.dst(feet[i]));
                soleGap=Math.min(soleGap,ankle.y-soleDrop(i==0)*scale.y-floor);

                var shoulderRest=geometry.restJoint("upper_arm"+s).mul(chest);
                Vector3 shoulder=hands==null?shoulderRest.cpy():
                    relative(shoulder(i==0,anchor,scale,lean,minX,maxX),anchor,scale);
                var grip=hands==null?legs.bend.cpy().lerp(hipPosition,.47f).add(sign*.075f,.119f,.012f)
                    :relative(hands[i],anchor,scale);
                if (hands==null) {
                    // Settle the hands toward the thigh within reach, with the elbows outside the torso.
                    grip.sub(shoulder).limit(limb("upper_arm"+s,"forearm"+s,"hand"+s)+.030f).add(shoulder);
                }
                if (i==1 && external && socketWeight>.001f)
                    grip.lerp(relative(socket,anchor,scale),socketWeight);
                if (hands!=null) {
                    if (external && socketWeight<.01f) {
                        var reach=grip.cpy().sub(shoulder);
                        float surplus=reach.len()-limb("upper_arm"+s,"forearm"+s,"hand"+s)*MAX_DRIVER_ARM_STRETCH-.035f;
                        if (surplus>0) shoulder.add(reach.setLength(Math.min(.145f,surplus)));
                    }
                    var girdle=shoulder.cpy().sub(shoulderRest).scl(.68f);
                    pose.put("clavicle"+s,new Matrix4().translate(girdle).mul(chest));
                }
                // The wrist sits just behind the grip so the mitten contacts the rim.
                var wrist=grip.cpy().mulAdd(grip.cpy().sub(shoulder).nor(),-.047f);
                var clearance=new ElbowFit(placement,seatedTorso,minX,maxX);
                var arms=chain(geometry,pose,"upper_arm"+s,"forearm"+s,"hand"+s,shoulder,wrist,
                    new Vector3(sign*.42f,-1,.42f),grip,clearance,hands==null?1:MAX_DRIVER_ARM_STRETCH);
                armStretch=Math.max(armStretch,arms.extension);
                armOverlap=Math.max(armOverlap,clearance.overlap(shoulder,arms.bend,arms.end));
                handGap=Math.max(handGap,arms.end.cpy().mulAdd(grip.cpy().sub(arms.end).nor(),.047f)
                    .mul(placement).dst(hands==null?grip.cpy().mul(placement):hands[i]));
            }
            if (external) {
                var pivot=geometry.restJoint("head");
                var neck=pivot.cpy().mul(chest);
                pose.put("head",new Matrix4().translate(neck).rotate(Vector3.Y,seatLook).rotate(Vector3.X,seatPitch)
                    .translate(-neck.x,-neck.y,-neck.z).mul(chest));
                for (String id:new String[]{"chest","spine","neck","head","clavicle.L","clavicle.R"}) {
                    var matrix=pose.get(id);
                    pose.put(id,new Matrix4().translate(0,seatBob,seatFore).rotate(Vector3.Z,seatRoll).mul(matrix));
                }
                seatPose=pose;
            } else actor.place(placement,pose);
            var eye=new CharacterMorph(appearance).point(0,1.465f,.207f,null,0,new Vector3()).mul(chest).mul(placement);
            var chestWorld=placement.cpy().mul(chest);
            return new SeatResult(handGap,footGap,soleGap,eye,new BoundingBox(shape.torso()).mul(placement.cpy().mul(dressedChest)),
                new BoundingBox(shape.head()).mul(chestWorld),armOverlap,armStretch);
        }

        public void stand(Vector3 at,float yaw) {
            actor.place(new Matrix4().translate(at).rotate(Vector3.Y,yaw),null);
        }

        public void follow(Matrix4 vehicleWorld) {
            if (!external) actor.renderOrigin(mounted.set(vehicleWorld).mul(seatLocal));
        }

        public void walk(Vector3 position,float yaw,boolean moving,float elapsed) {
            if (walking!=moving) {
                actor.animation(moving?"Walk":"Idle",true);
                walking=moving;
            }
            stand(position,yaw);
            actor.update(elapsed);
        }

        public void firstPerson(boolean value) { actor.firstPerson(value); }
        public void enterGesture() { actor.animation("Interact",false); }
        public void idle() {
            walking=false;
            actor.animation("Idle",true);
        }

        public void update(float elapsed) { actor.update(elapsed); }

        private float limb(String a,String b,String c) {
            var g=actor.poseGeometry();
            return g.restJoint(a).dst(g.restJoint(b))+g.restJoint(b).dst(g.restJoint(c));
        }

        @Override public void getRenderables(Array<Renderable> out,Pool<Renderable> pool) {
            actor.getRenderables(out,pool);
        }

        @Override public void close() {
            if (eyes!=null) eyes.close();
            if (!external) actor.close();
        }
    }

    private record Limb(Vector3 bend,Vector3 end,float extension) {}

    private record ElbowFit(Matrix4 placement,SeatedTorso torso,float minX,float maxX) {
        float score(Vector3 shoulder,Vector3 elbow,Vector3 wrist) {
            var point=elbow.cpy().mul(placement);
            float edge=Math.max(0,Math.max(minX+.056f-point.x,point.x-maxX+.056f));
            return overlap(shoulder,elbow,wrist)+edge*1.9f;
        }

        float overlap(Vector3 shoulder,Vector3 elbow,Vector3 wrist) {
            return Math.max(penetration(shoulder.cpy().lerp(elbow,.72f),.055f),
                Math.max(penetration(elbow.cpy(),.068f),penetration(elbow.cpy().lerp(wrist,.54f),.045f)));
        }

        private float penetration(Vector3 local,float margin) {
            var p=local.mul(placement);
            return torso.overlap(p.x,p.y,p.z,margin);
        }
    }

    private static Limb chain(AvatarGeometry geometry,Map<String,Matrix4> pose,String root,String mid,String end,
                              Vector3 start,Vector3 target,Vector3 pole,Vector3 grip,ElbowFit clearance,float maxStretch) {
        var a=geometry.restJoint(root);
        var b=geometry.restJoint(mid);
        var c=geometry.restJoint(end);
        float upper=a.dst(b),lower=b.dst(c);
        var direction=target.cpy().sub(start);
        float extension=MathUtils.clamp((direction.len()+.003f)/(upper+lower),1,maxStretch);
        upper*=extension;
        lower*=extension;
        float distance=MathUtils.clamp(direction.len(),Math.abs(upper-lower)+.002f,upper+lower-.002f);
        direction.nor();
        pole.mulAdd(direction,-pole.dot(direction)).nor();
        float along=(upper*upper-lower*lower+distance*distance)/(2*distance);
        float elevation=(float)Math.sqrt(Math.max(0,upper*upper-along*along));
        var bendCenter=start.cpy().mulAdd(direction,along);
        var knee=bendCenter.cpy().mulAdd(pole,elevation);
        var ankle=start.cpy().mulAdd(direction,distance);
        if (clearance!=null) {
            var rotated=new Vector3();
            float best=clearance.score(start,knee,ankle);
            for (float angle:new float[]{-72,-48,-24,24,48,72}) {
                var candidate=bendCenter.cpy().mulAdd(rotated.set(pole).rotate(direction,angle),elevation);
                float cost=clearance.score(start,candidate,ankle)+Math.abs(angle)*.00022f;
                if (cost<best) {
                    best=cost;
                    knee.set(candidate);
                }
            }
        }
        pose.put(root,segment(a,b,start,knee,extension));
        pose.put(mid,segment(b,c,knee,ankle,extension));
        var extremity=grip==null?new Quaternion():
            turn(new Vector3(end.endsWith(".L")?.82f:-.82f,-.53f,.18f),grip.cpy().sub(ankle));
        pose.put(end,at(c,ankle,extremity));
        return new Limb(knee,ankle,extension);
    }

    private static Quaternion turn(Vector3 from,Vector3 to) {
        return new Quaternion().setFromCross(from.nor(),to.nor());
    }

    private static Matrix4 at(Vector3 from,Vector3 to,Quaternion turn) {
        return new Matrix4().translate(to).rotate(turn).translate(-from.x,-from.y,-from.z);
    }

    private static Matrix4 segment(Vector3 a,Vector3 b,Vector3 start,Vector3 end,float stretch) {
        var rest=b.cpy().sub(a);
        var basis=turn(Vector3.X.cpy(),rest.cpy());
        var aim=turn(rest,end.cpy().sub(start));
        return new Matrix4().translate(start).rotate(aim).rotate(basis).scale(stretch,1,1)
            .rotate(basis.conjugate()).translate(-a.x,-a.y,-a.z);
    }

    private static Vector3 relative(Vector3 target,Vector3 origin,Vector3 scale) {
        return target.cpy().sub(origin).scl(1/scale.x,1/scale.y,1/scale.z);
    }

    @Override public void close() {
        for (var person:people) person.close();
        wardrobe.close();
    }
}
