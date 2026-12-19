package village.character;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import village.physics.PhysicsJoint;
import village.physics.PhysicsShape;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static village.character.CharacterAppearance.Measure.*;

/** Immutable bind geometry. The authoring axes are those of display-body.glb (metres, +Y up, +Z forward). */
final class RagdollRig {
    record Part(String bone,String group,PhysicsShape shape,Matrix4 bind,float size) {}
    record Link(String bone,int a,int b,Vector3 pivot,Quaternion basis,RagdollSettings.Joint tuning) {}
    private record Ring(float y,float rx,float back,float front) {}

    static final String PELVIS="pelvis",CHEST="chest",HEAD="head";
    private static final String[] CHAINS={"upper_arm","forearm","hand","thigh","shin","foot"};
    private static final Ring[] HIPS={
        new Ring(.315f,.19f,-.21f,.14f),new Ring(.39f,.35f,-.36f,.28f),
        new Ring(.51f,.454f,-.419f,.402f),new Ring(.585f,.41f,-.36f,.34f)
    };
    private static final Ring[] BODY={
        new Ring(.475f,.295f,-.26f,.26f),new Ring(.56f,.456f,-.429f,.427f),
        new Ring(.69f,.495f,-.444f,.455f),new Ring(.83f,.48f,-.443f,.425f),
        new Ring(.96f,.423f,-.399f,.348f),new Ring(1.075f,.315f,-.31f,.204f),
        new Ring(1.136f,.16f,-.18f,.12f)
    };
    final List<Part> parts=new ArrayList<>(15);
    final List<Link> links=new ArrayList<>(14);
    final Map<String,Integer> index=new LinkedHashMap<>();
    final Map<String,String> followers=Map.of("root",PELVIS,"spine",CHEST,"neck",CHEST,
        "clavicle.L",CHEST,"clavicle.R",CHEST,"toe.L","foot.L","toe.R","foot.R");

    private final Function<String,Vector3> rest;
    private final CharacterMorph morph;
    private final RagdollSettings settings;

    RagdollRig(CharacterAppearance appearance,Function<String,Vector3> rest,AvatarGeometry.FitShape fitted,
               RagdollSettings settings) {
        this.rest=rest;
        this.settings=settings;
        morph=new CharacterMorph(appearance);
        trunk(PELVIS,HIPS);
        trunk(CHEST,BODY);
        ellipsoid(HEAD,point(0,1.428f,-.053f),ellipseSize(0,1.428f,-.053f,.32f,.268f,.303f));
        connect(PELVIS,CHEST,rest.apply("spine"),Vector3.Y);
        connect(CHEST,HEAD,rest.apply(HEAD),Vector3.Y);
        for (String side:List.of(".L",".R")) {
            for (String group:CHAINS) {
                String name=group+side;
                switch (group) {
                    case "upper_arm" -> tube(name,rest.apply("forearm"+side),.103f,ARM_WIDTH);
                    case "forearm" -> tube(name,rest.apply("hand"+side),.091f,ARM_WIDTH);
                    case "hand" -> {
                        float sign=side.equals(".L")?1:-1;
                        var end=point(sign*.839f,.784f,.012f);
                        var center=rest.apply(name).lerp(end,.68f);
                        ellipsoid(name,center,ellipseSize(sign*.803f,.799f,.007f,.092f,.085f,.096f));
                    }
                    case "thigh" -> tube(name,rest.apply("shin"+side),.128f,LEG_WIDTH);
                    case "shin" -> tube(name,rest.apply("foot"+side),.102f,LEG_WIDTH);
                    case "foot" -> foot(name,side,fitted);
                    default -> throw new IllegalStateException(group);
                }
            }
            connect(CHEST,"upper_arm"+side,rest.apply("upper_arm"+side),boneAxis("upper_arm","forearm",side));
            connect("upper_arm"+side,"forearm"+side,rest.apply("forearm"+side),boneAxis("forearm","hand",side));
            connect("forearm"+side,"hand"+side,rest.apply("hand"+side),boneAxis("forearm","hand",side));
            connect(PELVIS,"thigh"+side,rest.apply("thigh"+side),boneAxis("thigh","shin",side));
            connect("thigh"+side,"shin"+side,rest.apply("shin"+side),boneAxis("shin","foot",side));
            connect("shin"+side,"foot"+side,rest.apply("foot"+side),Vector3.Z);
        }
    }

    private Vector3 point(float x,float y,float z) { return morph.point(x,y,z,null,0,new Vector3()); }

    private Vector3 ellipseSize(float x,float y,float z,float rx,float ry,float rz) {
        return new Vector3(Math.max(.04f,Math.abs(point(x+rx,y,z).x-point(x-rx,y,z).x)*.5f),
            Math.max(.038f,Math.abs(point(x,y+ry,z).y-point(x,y-ry,z).y)*.5f),
            Math.max(.04f,Math.abs(point(x,y,z+rz).z-point(x,y,z-rz).z)*.5f));
    }

    private void trunk(String name,Ring[] rings) {
        var local=new ArrayList<PhysicsShape.Point>();
        var center=point(0,name.equals(PELVIS)?.456f:.774f,0);
        // Follow the forward belly displacement when finding the rigid centre of mass.
        center.z=(point(0,.66f,.44f).z+point(0,.66f,-.44f).z)*(name.equals(PELVIS)?.15f:.27f);
        for (var ring:rings) {
            float mid=(ring.front+ring.back)*.5f,depth=(ring.front-ring.back)*.5f;
            for (int i=0;i<12;i++) {
                double angle=i*Math.PI/6;
                var vertex=point(ring.rx*(float)Math.cos(angle),ring.y,mid+depth*(float)Math.sin(angle)).sub(center);
                local.add(vertex(vertex));
            }
        }
        part(name,new PhysicsShape.Hull(local,.012f),center,new Quaternion(),.43f);
    }

    private void tube(String name,Vector3 end,float radius,CharacterAppearance.Measure thickness) {
        var start=rest.apply(name);
        var axis=end.cpy().sub(start);
        float length=Math.max(.045f,axis.len());
        radius*=1+.34f*morph.value(thickness);
        radius=Math.min(radius,length*.54f);
        var shape=new PhysicsShape.Capsule(radius,Math.max(.025f,length-radius*.92f));
        part(name,shape,start.lerp(end,.53f),new Quaternion().setFromCross(Vector3.Y,axis.nor()),
            length*radius*radius);
    }

    private void foot(String name,String side,AvatarGeometry.FitShape fitted) {
        BoundingBox bounds=fitted==null?null:side.equals(".L")?fitted.leftFoot():fitted.rightFoot();
        if (bounds==null || !bounds.isValid()) {
            float sign=side.equals(".L")?1:-1;
            sole(name,point(sign*.251f,.082f,.025f),ellipseSize(sign*.251f,.095f,.028f,.155f,.091f,.213f));
            return;
        }
        var center=bounds.getCenter(new Vector3());
        var radii=bounds.getDimensions(new Vector3()).scl(.46f);
        sole(name,center,radii);
    }

    private void sole(String name,Vector3 center,Vector3 r) {
        var vertices=new ArrayList<PhysicsShape.Point>(16);
        // Flat contact patch under the shoe, with narrower heel and rounded toe.
        for (int i=0;i<8;i++) {
            double angle=i*Math.PI/4+Math.PI/8;
            float x=(float)Math.cos(angle)*r.x,z=(float)Math.sin(angle)*r.z;
            vertices.add(new PhysicsShape.Point(x*.81f,-r.y,z*.89f));
            vertices.add(new PhysicsShape.Point(x,r.y*.78f,z));
        }
        part(name,new PhysicsShape.Hull(vertices,.009f),center,new Quaternion(),r.x*r.y*r.z);
    }

    private void ellipsoid(String name,Vector3 center,Vector3 r) {
        var vertices=new ArrayList<PhysicsShape.Point>(30);
        vertices.add(new PhysicsShape.Point(0,r.y,0));
        vertices.add(new PhysicsShape.Point(0,-r.y,0));
        for (int band=-1;band<=1;band++) {
            double latitude=.63*band;
            for (int i=0;i<10;i++) {
                double angle=2*Math.PI*i/10;
                vertices.add(new PhysicsShape.Point((float)(r.x*Math.cos(latitude)*Math.cos(angle)),
                    (float)(r.y*Math.sin(latitude)),(float)(r.z*Math.cos(latitude)*Math.sin(angle))));
            }
        }
        part(name,new PhysicsShape.Hull(vertices,.009f),center,new Quaternion(),r.x*r.y*r.z);
    }

    private void part(String name,PhysicsShape shape,Vector3 center,Quaternion rotation,float size) {
        index.put(name,parts.size());
        parts.add(new Part(name,group(name),shape,new Matrix4(center,rotation,new Vector3(1,1,1)),size));
    }

    private void connect(String parent,String child,Vector3 pivot,Vector3 direction) {
        var tuning=settings.joints.get(group(child));
        Quaternion basis;
        if (tuning.limits() instanceof PhysicsJoint.Hinge) {
            // Forearms flex toward +Z. Knees flex toward -Z.
            var bend=child.startsWith("shin")?new Vector3(0,0,-1):Vector3.Z;
            var hinge=direction.cpy().crs(bend).nor();
            basis=new Quaternion().setFromCross(Vector3.Z,hinge);
        } else {
            basis=new Quaternion().setFromCross(Vector3.X,direction.cpy().nor());
        }
        links.add(new Link(child,index.get(parent),index.get(child),pivot,basis,tuning));
    }

    private Vector3 boneAxis(String from,String to,String side) { return rest.apply(to+side).sub(rest.apply(from+side)); }
    Vector3 pivot(String bone) {
        for (var link:links) if (link.bone().equals(bone)) return link.pivot();
        throw new IllegalArgumentException(bone);
    }

    static String group(String name) { int side=name.indexOf('.');return side<0?name:name.substring(0,side); }
    private static PhysicsShape.Point vertex(Vector3 v) { return new PhysicsShape.Point(v.x,v.y,v.z); }
}
