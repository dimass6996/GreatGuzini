package village.character;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import village.physics.*;
import village.controls.TravelFrame;

/** Capsule controller shared by the vehicle and character physics labs. */
public final class CharacterWalk {
    public static final PhysicsShape.Capsule CAPSULE=new PhysicsShape.Capsule(.26f,1.05f);
    private static final int BLOCKERS=CollisionLayer.SOLID&~CollisionLayer.TERRAIN.bit();
    private final PhysicsWorld world;
    private final Vector3 feet=new Vector3(),previous=new Vector3(),wish=new Vector3();
    private PhysicsBody body;
    private HybridGroundMotion hybrid;
    private float vertical,heading;
    private boolean grounded;
    private boolean moving;

    public CharacterWalk(PhysicsWorld world,Vector3 spawn) {
        this.world=world;
        place(spawn);
    }

    public int id() { return body==null?0:body.spec().id(); }
    public boolean moving() { return moving; }
    public float heading() { return heading; }
    public Vector3 feet(Vector3 out) { return out.set(feet); }

    public Vector3 interpolate(float alpha,Vector3 out) { return out.set(previous).lerp(feet,alpha); }

    public void place(Vector3 position) {
        place(position, CAPSULE, null);
    }

    void place(Vector3 position, PhysicsShape.Capsule capsule, HybridSettings settings) {
        leaveGround();
        feet.set(position); previous.set(position);
        vertical=0;
        grounded=false;
        int id = world.nextId();
        hybrid = settings == null ? null : new HybridGroundMotion(world, settings, capsule, id);
        body=world.add(new PhysicsBody.Spec(id,PhysicsBody.Type.KINEMATIC,capsule,
            hybrid == null ? center(feet) : hybrid.center(feet),0,PhysicsMaterial.defaults().get("rubber"),CollisionLayer.CHARACTER));
    }

    public void leaveGround() {
        if (body!=null) world.remove(id());
        body=null;
        hybrid=null;
        grounded=false;
        moving=false;
    }

    public void tick(float forward,float strafe,float yaw,boolean run) {
        tick(forward,strafe,yaw,run,false);
    }

    public boolean grounded() { return grounded; }

    HybridGroundMotion hybrid() { return hybrid; }

    void tickHybrid(float forward, float right, float yaw, boolean run, boolean jump) {
        previous.set(feet);
        hybrid.step(feet, forward, right, yaw, run, jump);
        grounded = hybrid.grounded;
        moving = Math.abs(feet.x - previous.x) + Math.abs(feet.z - previous.z) > .001f;
        world.enqueue(new PhysicsWorld.MoveKinematic(id(), hybrid.center(feet)));
    }

    public void heading(float yaw) { heading=yaw; }

    public Vector3 velocity(Vector3 out) {
        return out.set(feet).sub(previous).scl((float)(1 / PhysicsConfig.STEP));
    }

    public static PhysicsPose center(Vector3 feet) {
        return PhysicsPose.at(feet.x,feet.y+CAPSULE.radius()+CAPSULE.shaftHeight()*.5f,feet.z);
    }

    public void tick(float forward,float strafe,float yaw,boolean run,boolean jump) {
        if (body==null) return;
        if (jump && grounded) vertical=4.8f;
        previous.set(feet);
        float dt=(float) PhysicsConfig.STEP;
        var blockers=new PhysicsQueries.Filter(BLOCKERS,id());
        TravelFrame.movement(forward,strafe,yaw,wish).scl((run?5.3f:3.3f)*dt);
        if (!wish.isZero()) {
            var goal=feet.cpy().add(wish);
            var hit=world.queries().sweep(CAPSULE,center(feet),center(goal),blockers);
            if (hit!=null) {
                wish.mulAdd(hit.normal(),-Math.min(0,wish.dot(hit.normal())));
                wish.y=0;
                goal.set(feet).add(wish);
                if (world.queries().sweep(CAPSULE,center(feet),center(goal),blockers)!=null) {
                    goal.set(feet);
                }
            }
            var floor=floor(goal,id());
            if ((floor==null || floor.point().y<=feet.y+.29f)
                && world.queries().overlap(CAPSULE,center(goal.cpy()
                    .set(goal.x,floor==null?feet.y:Math.max(feet.y,floor.point().y+.030f),goal.z)),blockers).isEmpty()) {
                feet.x=goal.x;
                feet.z=goal.z;
                if (grounded && floor!=null && floor.normal().y>.61f && floor.point().y>=feet.y-.27f && vertical<=0) feet.y=floor.point().y+.030f;
            }
        }
        var support=floor(feet,id());
        vertical+=world.gravityY()*dt;
        float nextY=feet.y+vertical*dt;
        grounded=false;
        if (vertical<=0 && support!=null && support.normal().y>.61f && support.point().y<=feet.y+.29f
            && nextY<=support.point().y+.030f) {
            nextY=support.point().y+.030f;
            vertical=0;
            grounded=true;
        }
        if (vertical>0) {
            var raised=feet.cpy().set(feet.x,nextY,feet.z);
            if (world.queries().sweep(CAPSULE,center(feet),center(raised),blockers)!=null) {
                nextY=feet.y;
                vertical=0;
            }
        }
        feet.y=nextY;
        moving=Math.abs(feet.x-previous.x)+Math.abs(feet.z-previous.z)>.001f;
        if (moving) {
            float desired=MathUtils.atan2(feet.x-previous.x,feet.z-previous.z)*MathUtils.radiansToDegrees;
            heading=MathUtils.lerpAngleDeg(heading,desired,.25f);
        }
        world.enqueue(new PhysicsWorld.MoveKinematic(id(),center(feet)));
    }

    private PhysicsQueries.Hit floor(Vector3 p,int exclude) {
        return world.queries().raycast(p.cpy().add(0,.32f,0),p.cpy().sub(0,1.55f,0),
            new PhysicsQueries.Filter(CollisionLayer.of(CollisionLayer.TERRAIN,CollisionLayer.STRUCTURE,CollisionLayer.KINEMATIC),exclude));
    }
}
