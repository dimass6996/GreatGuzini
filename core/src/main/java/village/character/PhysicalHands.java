package village.character;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import village.interaction.PhysicalHold;
import village.interaction.PhysicalItemDefinition;
import village.physics.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Owns grip reservations and one force controller per dynamic item. */
final class PhysicalHands {
    enum Phase { FREE, REACH, HOLD, INTERACT, RELEASE }
    static final float DT=(float)PhysicsConfig.STEP;
    static final float TOTAL_LIMIT=22, SINGLE_LIMIT=8;
    private static final float CONTACT=.125f;
    private static final float PICKUP_RANGE=1.63f;
    private static final float APPROACH_GRACE=.32f;
    private static final float NORMAL_SHOULDER_TRAVEL=.17f;
    private static final float MAX_CARRY_EXTENSION=.31f;
    private static final float PLACEMENT_MARGIN=.035f;

    record Item(PhysicalItemDefinition definition, PhysicsBody body) {
        int id() { return body.spec().id(); }
        Vector3 grip(PhysicalItemDefinition.Grip grip, Matrix4 pose, Vector3 out) {
            return out.set(grip.position()).sub(definition.centerOfMass()).mul(pose);
        }
    }

    private static final class Carry {
        final Item item;
        final PhysicalHold hold;
        final Quaternion rotation=new Quaternion();
        final Vector3 initial=new Vector3();
        float outOfReach;
        final int walker;
        float age,centered;
        Carry(Item item, PhysicsWorld world, int walker) {
            this.item=item;
            this.walker=walker;
            var def=item.definition;
            hold=new PhysicalHold(world,item.id(),def.holdingForce(),def.holdingForce()*.3f,.62f,.34f);
            item.body.position(initial);
            if (walker!=0) world.ignorePair(item.id(),walker);
        }
    }

    private static final class Hand {
        final String key, side;
        final float sign;
        final Vector3 worldGoal=new Vector3();
        final ContextAction reach;
        Item item;
        PhysicalItemDefinition.Grip grip;
        Phase phase=Phase.FREE;
        float age, weight, error, throwFollow, shoulderTravel, shoulderLimit;
        boolean clear, approached;
        Hand(boolean left) {
            key=left?"left":"right";
            side=left?".L":".R";
            sign=left?1:-1;
            var goal=new ContextAction.Goal("hand"+side,Matrix4::idt,worldGoal,CONTACT);
            reach=new ContextAction(new ContextAction.Interaction() {
                public List<ContextAction.Goal> goals() { return List.of(goal); }
                public boolean available() { return true; }
                public float facing(float fallback) { return fallback; }
                public void engage() {}
                public boolean complete() { return false; }
                public float shoulderTravel() { return shoulderTravel; }
            });
        }
    }

    private final PhysicsWorld world;
    private final CharacterPhysicsActor actor;
    private final Consumer<String> message;
    private Predicate<Vector3> cargoReach=position->false;
    private final Map<Integer,Item> items=new LinkedHashMap<>();
    private final Map<Item,Carry> carries=new LinkedHashMap<>();
    private final List<Hand> hands=List.of(new Hand(true),new Hand(false));
    private final Matrix4 matrix=new Matrix4();
    private final Vector3 feet=new Vector3(),palm=new Vector3(),goal=new Vector3(),velocity=new Vector3();
    private final Vector3 approachStart=new Vector3(),approachProgress=new Vector3();
    private final Vector3 extentAxis=new Vector3();
    private final Quaternion facing=new Quaternion(),rotation=new Quaternion();
    private final Quaternion inverseExtent=new Quaternion();
    private float distance,lower,lean;
    private Item selected;
    private Hand approaching;
    private float approachTime, approachStall;
    private boolean releasedMovement;

    PhysicalHands(PhysicsWorld world, CharacterPhysicsActor actor, Consumer<String> message) {
        this.world=world;
        this.actor=actor;
        this.message=message;
    }

    void add(Item item) { items.put(item.id(),item); }
    void cargoReach(Predicate<Vector3> predicate) { cargoReach=predicate; }
    void remove(Item item) { release(item); items.remove(item.id()); }
    boolean holding() { return !carries.isEmpty(); }
    float speedFactor() { return 1-Math.min(.25f, mass()*.011f); }
    float lower() { return lower; }
    float lean() { return lean; }
    private float mass() {
        float total=0;
        for (var item:carries.keySet()) total+=item.definition.mass();
        return total;
    }

    boolean occupied(String side) {
        for (var h:hands) if (h.side.equals(side)) return h.weight>.001f || h.phase==Phase.REACH;
        return false;
    }

    boolean reserves(String side) {
        for (var h:hands) if (h.side.equals(side)) return h.phase==Phase.HOLD || h.phase==Phase.REACH;
        return false;
    }

    private boolean contextual(Hand hand) {
        return actor.action!=null && actor.action.goals().stream().anyMatch(g->g.bone().equals("hand"+hand.side));
    }

    Item aim(Vector3 origin, Vector3 direction) {
        var item=aimedItem(origin,direction);
        return item!=null && pickupInRange(item)?item:null;
    }

    private Item aimedItem(Vector3 origin, Vector3 direction) {
        var hit=world.queries().raycast(origin,goal.set(origin).mulAdd(direction,8),
            new PhysicsQueries.Filter(CollisionLayer.SOLID,actor.walkerId()));
        return hit==null?null:items.get(hit.id());
    }

    private boolean pickupInRange(Item item) {
        actor.feet(feet);
        var center=item.body.position(new Vector3());
        if (center.dst2(feet.cpy().add(0,actor.height()*.48f,0))>PICKUP_RANGE*PICKUP_RANGE) return false;
        float needed=horizontalDistance(feet,center)-placementRange(item);
        if (needed<=0) return true;
        var obstacle=approachObstacle(item,center,needed);
        return obstacle==null || obstacle.distance()+.035f>=needed;
    }

    void click(boolean left, Vector3 origin, Vector3 direction) {
        var hand=hands.get(left?0:1);
        var other=hands.get(left?1:0);
        if (actor.state()!=CharacterPhysicsActor.State.HYBRID || contextual(hand)) return;
        if (hand.phase==Phase.HOLD || hand.phase==Phase.REACH) {
            selected=hand.item;
            free(hand);
            return;
        }
        var item=aimedItem(origin,direction);
        // A click without another target can take the free socket on the item
        // already in the other hand. The shoulder-to-grip ray still gates contact.
        if (item==null && (other.phase==Phase.HOLD || other.phase==Phase.REACH
            && other.item.definition.requiredHands()==2)) item=other.item;
        if (item==null) return;
        var def=item.definition;
        if (!pickupInRange(item)) {
            message.accept("Подойдите ближе к предмету");
            return;
        }
        if (def.mass()>TOTAL_LIMIT || def.requiredHands()==1 && def.mass()>SINGLE_LIMIT && other.item!=item
            || !carries.containsKey(item) && mass()+def.mass()>TOTAL_LIMIT) {
            message.accept("Слишком тяжело");
            return;
        }
        var grip=choose(hand,other,item);
        if (grip==null) {
            message.accept("Для этой руки нет свободной точки");
            return;
        }
        hand.item=item;
        hand.grip=grip;
        hand.phase=Phase.REACH;
        hand.age=0;
        hand.clear=false;
        hand.approached=false;
        hand.weight=0;
        hand.shoulderTravel=hand.shoulderLimit=NORMAL_SHOULDER_TRAVEL;
        selected=item;
        message.accept(def.requiredHands()==2 && other.item!=item
            ?"Наведитесь на предмет и нажмите вторую кнопку мыши":"");
    }

    private PhysicalItemDefinition.Grip choose(Hand hand, Hand other, Item item) {
        item.body.transform(matrix);
        actor.handPosition(hand.side,palm);
        PhysicalItemDefinition.Grip best=null;
        float score=Float.POSITIVE_INFINITY;
        for (var grip:item.definition.grips()) {
            if (!grip.hand().equals("either") && !grip.hand().equals(hand.key)) continue;
            if (other.item==item && grip.equals(other.grip)) continue;
            item.grip(grip,matrix,goal);
            float cost=goal.dst2(palm);
            if (cost<score) { best=grip; score=cost; }
        }
        return best;
    }

    void step(float pitch,boolean allowApproach) {
        if (actor.state()!=CharacterPhysicsActor.State.HYBRID) {
            dropAll();
            return;
        }
        actor.feet(feet);
        float crouch=0;
        for (var hand:hands) {
            hand.shoulderTravel=Math.min(hand.shoulderLimit,hand.shoulderTravel+DT*2.7f);
            if (hand.phase==Phase.REACH) {
                reach(hand,allowApproach);
                if (hand.phase==Phase.REACH && !cargoReach.test(hand.item.body.position(new Vector3())))
                    crouch=Math.max(crouch,Math.clamp(actor.height()*.61f-(hand.worldGoal.y-feet.y),0,actor.height()*.43f));
            } else if (hand.phase==Phase.HOLD) {
                hand.weight=Math.min(1,hand.weight+DT*7);
            } else {
                hand.weight=Math.max(0,hand.weight-DT*(hand.throwFollow>0?4:6));
                hand.throwFollow=Math.max(0,hand.throwFollow-DT);
                if (hand.weight==0) hand.phase=contextual(hand)?Phase.INTERACT:Phase.FREE;
            }
        }
        float weight=mass();
        if (weight>0) crouch=Math.max(crouch,HybridFeet.smooth((-pitch-29)/46)*actor.height()*.28f);
        lower+=(Math.max(crouch,weight*.002f)-lower)*.2f;
        lean+=(crouch*30+weight*.24f-lean)*.18f;
        for (var carry:List.copyOf(carries.values())) {
            update(carry,pitch);
            if (!carry.hold.attached()) {
                release(carry.item);
                message.accept("Предмет выскользнул");
            }
        }
    }

    private void reach(Hand hand,boolean allowApproach) {
        hand.item.grip(hand.grip,hand.item.body.transform(matrix),hand.worldGoal);
        actor.handPosition(hand.side,palm);
        hand.error=palm.dst(hand.worldGoal);
        hand.weight=Math.min(1,hand.weight+DT*6);
        hand.age+=DT;
        // Test a straight path from the shoulder to the grip against surrounding geometry.
        actor.shoulderPosition(hand.side,palm);
        var obstruction=world.queries().raycast(palm,hand.worldGoal,
            new PhysicsQueries.Filter(CollisionLayer.SOLID,actor.walkerId(),hand.item.id()));
        hand.clear=obstruction==null;
        if (approaching==hand && hand.clear && hand.error<CONTACT) approaching=null;
        if (allowApproach && approaching==null && !hand.approached && hand.age>=APPROACH_GRACE
            && hand.clear && hand.error>CONTACT && actor.grounded() && !carries.containsKey(hand.item)) {
            extendReach(hand);
            boolean waitedForStretch=hand.shoulderLimit==NORMAL_SHOULDER_TRAVEL || hand.age>=.60f;
            boolean roomToWalk=waitedForStretch && horizontalDistance(feet,hand.worldGoal)>actor.capsule().radius()+.055f
                && approachObstacle(hand.item,hand.worldGoal,.11f)==null;
            if (roomToWalk) {
                approaching=hand;
                hand.approached=true;
                approachStart.set(feet);
                approachProgress.set(feet);
                approachTime=approachStall=0;
                releasedMovement=false;
            }
        }
        int ready=0;
        for (var candidate:hands) {
            if (candidate.item!=hand.item || candidate.weight<.92f || !candidate.clear) continue;
            if (candidate.phase==Phase.HOLD || candidate.error<CONTACT) ready++;
        }
        if (approaching==null && obstruction==null && hand.weight>=.92f && hand.error<CONTACT
            && ready>=hand.item.definition.requiredHands()) {
            var item=hand.item;
            if (!carries.containsKey(item) && mass()+item.definition.mass()>TOTAL_LIMIT) {
                free(hand);
                message.accept("Слишком тяжело");
                return;
            }
            carries.computeIfAbsent(item,next->new Carry(next,world,actor.walkerId()));
            hand.phase=Phase.HOLD;
        } else if (approaching!=hand && (hand.age>2.65f || obstruction!=null && hand.age>.45f)) {
            free(hand);
            message.accept(obstruction==null?"Кисть не достаёт до точки захвата":"Предмет перекрыт препятствием");
        }
    }

    boolean approaching() { return approaching!=null; }

    boolean cancelApproach() {
        if (approaching==null) return false;
        var item=approaching.item;
        approaching=null;
        for (var hand:hands) if (hand.item==item && hand.phase==Phase.REACH) free(hand);
        if (selected==item) selected=carries.keySet().stream().findFirst().orElse(null);
        return true;
    }

    Vector3 approachInput(float yaw,float forward,float right,boolean jump,Vector3 out) {
        var hand=approaching;
        if (hand==null) return null;
        boolean moving=Math.abs(forward)+Math.abs(right)>.1f;
        if (!moving) releasedMovement=true;
        if (jump || releasedMovement && moving || actor.action!=null) {
            cancelApproach();
            return null;
        }
        actor.feet(feet);
        if (horizontalDistance(feet,approachProgress)>.025f) {
            approachProgress.set(feet);
            approachStall=0;
        }
        approachTime+=DT;
        approachStall+=DT;
        out.set(hand.worldGoal).sub(feet);
        out.y=0;
        if (actor.grounded() && (out.len()<actor.capsule().radius()+.025f || approachStall>.29f)
            && extendReach(hand)) {
            approaching=null;
            return null;
        }
        if (!actor.grounded() || out.len()<actor.capsule().radius()+.025f
            || approachStall>.45f || approachTime>2.15f
            || horizontalDistance(feet,approachStart)>PICKUP_RANGE || out.len()>PICKUP_RANGE+.2f) {
            cancelApproach();
            message.accept("К предмету нет свободного подхода");
            return null;
        }
        // Feed the ordinary controller in its normal input frame and stop as soon
        // as the actual hand IK reaches the grip during the physics update.
        return out.setLength(Math.clamp((hand.error-CONTACT)*2.5f,.14f,.58f)).rotate(Vector3.Y,-yaw);
    }

    private static float horizontalDistance(Vector3 a,Vector3 b) {
        return (float)Math.hypot(a.x-b.x,a.z-b.z);
    }

    private boolean extendReach(Hand hand) {
        if (!hand.clear || hand.shoulderLimit>NORMAL_SHOULDER_TRAVEL
            || horizontalDistance(feet,hand.item.body.position(new Vector3()))>placementRange(hand.item)) return false;
        hand.shoulderLimit=Math.clamp(actor.height()*.28f,.29f,.52f);
        return true;
    }

    private PhysicsQueries.Hit approachObstacle(Item item,Vector3 target,float distance) {
        var capsule=actor.capsule();
        var start=feet.cpy().add(0,capsule.radius()+capsule.shaftHeight()*.5f,0);
        var direction=target.cpy().sub(feet);
        direction.y=0;
        if (direction.isZero(.001f)) return null;
        var end=start.cpy().mulAdd(direction.nor(),distance);
        int solids=CollisionLayer.SOLID&~CollisionLayer.TERRAIN.bit();
        return world.queries().sweep(capsule,at(start),at(end),
            new PhysicsQueries.Filter(solids,actor.walkerId(),item.id(),true));
    }

    private static PhysicsPose at(Vector3 p) { return PhysicsPose.at(p.x,p.y,p.z); }

    private float placementRange(Item item) {
        var half=item.definition.dimensions().scl(.5f);
        var itemFacing=item.body.transform(matrix).getRotation(facing,true);
        rotation.setFromAxis(Vector3.Y,-actor.yaw()).mul(itemFacing);
        boolean oneHand=item.definition.requiredHands()==1;
        float front=carryFront(oneHand,halfExtent(rotation,half,Vector3.Z),MAX_CARRY_EXTENSION);
        float side=oneHand?carrySide(half.x,halfExtent(rotation,half,Vector3.X)):0;
        return (float)Math.hypot(front,side)+PLACEMENT_MARGIN;
    }

    private float halfExtent(Quaternion orientation,Vector3 half,Vector3 axis) {
        inverseExtent.set(orientation).conjugate().transform(extentAxis.set(axis));
        return Math.abs(extentAxis.x)*half.x+Math.abs(extentAxis.y)*half.y+Math.abs(extentAxis.z)*half.z;
    }

    private float carryFront(boolean oneHand,float halfDepth,float extension) {
        float reach=actor.armReach();
        return oneHand?Math.max(.26f,reach*.91f+.10f+extension)
            :Math.max(actor.bodyFront()+halfDepth+.035f,reach*.9f+.21f+extension);
    }

    private float carrySide(float halfWidth,float sideExtent) {
        float radius=actor.bodyWidth()*.49f;
        float defaultWidth=actor.bodyWidth()*.50f+Math.min(.13f,halfWidth*.52f);
        return Math.max(defaultWidth,radius+Math.max(.025f,sideExtent*.54f));
    }

    private void update(Carry carry, float pitch) {
        var item=carry.item;
        var dimensions=item.definition.dimensions();
        int count=0;
        float sign=0, maximumError=0;
        Vector3 gripCenter=new Vector3();
        for (var hand:hands) if (hand.item==item && hand.phase==Phase.HOLD) {
            count++;
            sign+=hand.sign;
            gripCenter.add(hand.grip.position());
            item.grip(hand.grip,item.body.transform(matrix),hand.worldGoal);
            hand.error=actor.handPosition(hand.side,palm).dst(hand.worldGoal);
            maximumError=Math.max(maximumError,hand.error);
        }
        if (count==0) return;
        boolean joining=hands.stream().anyMatch(hand->hand.item==item && hand.phase==Phase.REACH);
        carry.centered+=( ((count==2 || joining)?1f:0f)-carry.centered)*.17f;
        carry.age+=DT;
        carry.outOfReach=maximumError>.27f?carry.outOfReach+DT:Math.max(0,carry.outOfReach-DT);
        if (carry.outOfReach>.43f && carry.age>.6f) { carry.hold.release(); return; }
        gripCenter.scl(1f/count).sub(item.definition.centerOfMass());
        facing.setFromAxis(Vector3.Y,actor.yaw()).mul(carry.rotation);
        facing.transform(gripCenter);
        var half=dimensions.scl(.5f);
        float halfDepth=halfExtent(carry.rotation,half,Vector3.Z);
        // Looking at the set-down area should not immediately lower the held item.
        float placement=Math.copySign(Math.clamp((Math.abs(pitch)-19)/52,0,1),pitch);
        float front=carryFront(count==1,halfDepth,distance);
        float height=actor.height()*(.61f+.49f*placement);
        float width=sign/count*(actor.bodyWidth()*.50f+Math.min(.13f,half.x*.52f));
        if (count==1) {
            // The arm carries small items beside the belly and can bring them forward with the wheel.
            float sideExtent=halfExtent(carry.rotation,half,Vector3.X);
            width=Math.copySign(carrySide(half.x,sideExtent),sign)*(1-carry.centered);
        }
        if (item.definition.requiredHands()==1 && carry.centered>0) {
            float exchangeHeight=actor.height()*.72f;
            float upperChest=actor.bodyFrontAt(exchangeHeight-half.y);
            float central=Math.max(.31f,upperChest+halfDepth+.023f);
            height+=(exchangeHeight-height)*carry.centered;
            front+=(central-front)*carry.centered;
        }
        goal.set(width,height,front).rotate(Vector3.Y,actor.yaw()).add(feet);
        // Keep the intended grip depth relative to the item when it rotates.
        goal.add(0,-gripCenter.y,0);
        float extentY=halfExtent(carry.rotation,half,Vector3.Y);
        goal.y=Math.max(goal.y,feet.y+extentY+.008f);
        goal.add(facing.transform(item.definition.centerOfMass()));
        goal.lerp(carry.initial,1-HybridFeet.smooth(carry.age/.32f));
        actor.velocity(velocity);
        velocity.limit(5);
        carry.hold.step(goal,facing,velocity,DT);
    }

    void pose(ActiveAnimation animation, RagdollRig rig, Map<String, Matrix4> palette,
              Vector3 pelvis, float yaw, float alpha, ContextAction context) {
        for (var hand:hands) {
            if (hand.weight<=.001f || context!=null && contextual(hand)) continue;
            if (hand.item!=null) {
                var body=hand.item.body;
                hand.item.grip(hand.grip,body.interpolate(alpha,matrix),hand.worldGoal);
            }
            hand.reach.weight=hand.weight;
            animation.reach(rig,palette,hand.reach,pelvis,yaw);
        }
    }

    void wheel(float amount) { distance=Math.clamp(distance-amount*.055f,-.21f,MAX_CARRY_EXTENSION); }

    void rotate(float dx,float dy) {
        var carry=carries.get(selected);
        if (carry==null) return;
        carry.rotation.mulLeft(rotation.setFromAxis(Vector3.Y,-dx*.32f));
        carry.rotation.mul(rotation.setFromAxis(Vector3.X,dy*.32f)).nor();
    }

    boolean toss(Vector3 direction) {
        var carry=carries.get(selected);
        if (carry==null) carry=carries.values().stream().findFirst().orElse(null);
        if (carry==null) return false;
        var item=carry.item;
        float mass=item.definition.mass();
        var impulse=direction.cpy().nor().scl(Math.min(25,mass*5.2f)).add(0,mass*.38f,0);
        for (var hand:hands) if (hand.item==item) {
            hand.worldGoal.mulAdd(direction,.17f);
            hand.throwFollow=.15f;
        }
        release(item);
        world.impulseAt(item.id(),impulse,item.body.position(palm));
        return true;
    }

    private void free(Hand hand) {
        if (approaching==hand) approaching=null;
        var item=hand.item;
        hand.item=null;
        hand.grip=null;
        hand.phase=Phase.RELEASE;
        if (item==null) return;
        long remaining=hands.stream().filter(h->h.item==item && h.phase==Phase.HOLD).count();
        if (remaining<item.definition.requiredHands() && carries.containsKey(item)) release(item);
    }

    private void release(Item item) {
        var carry=carries.remove(item);
        if (carry!=null) {
            carry.hold.release();
            if (carry.walker!=0) world.allowPair(item.id(),carry.walker);
        }
        for (var hand:hands) if (hand.item==item) {
            if (approaching==hand) approaching=null;
            hand.item=null;
            hand.grip=null;
            hand.phase=Phase.RELEASE;
        }
        if (selected==item) selected=carries.keySet().stream().findFirst().orElse(null);
    }

    void dropAll() {
        approaching=null;
        for (var item:new ArrayList<>(carries.keySet())) release(item);
        for (var hand:hands) {
            hand.item=null;
            hand.grip=null;
            hand.phase=Phase.FREE;
            hand.weight=hand.throwFollow=0;
        }
        lower=lean=distance=0;
    }

    String status(boolean debug) {
        return label(hands.get(0),debug)+"   ·   "+label(hands.get(1),debug);
    }

    private String label(Hand hand, boolean debug) {
        String prefix=hand.sign>0?"Левая ":"Правая ";
        String phase=approaching==hand?"подход":switch (hand.phase) {
            case FREE -> "свободна";
            case REACH -> "тянется";
            case HOLD -> "держит";
            case INTERACT -> "действует";
            case RELEASE -> "отпускает";
        };
        if (hand.item==null) return prefix+phase;
        var carry=carries.get(hand.item);
        var def=hand.item.definition;
        return String.format(Locale.ROOT,"%s%s · %s %.1f кг%s",prefix,phase,def.name(),def.mass(),
            debug?String.format(Locale.ROOT," · %.0f Н · %.0f мм",carry==null?0:carry.hold.force(),hand.error*1000):"");
    }

    void draw(com.badlogic.gdx.graphics.glutils.ShapeRenderer lines,Matrix4 combined) {
        lines.setProjectionMatrix(combined);
        lines.begin(com.badlogic.gdx.graphics.glutils.ShapeRenderer.ShapeType.Line);
        for (var item:items.values()) {
            item.body.transform(matrix);
            for (var grip:item.definition.grips()) {
                item.grip(grip,matrix,goal);
                lines.setColor(com.badlogic.gdx.graphics.Color.GOLD);
                for (var axis:List.of(Vector3.X,Vector3.Y,Vector3.Z))
                    lines.line(goal.cpy().mulAdd(axis,-.037f),goal.cpy().mulAdd(axis,.037f));
            }
        }
        lines.setColor(com.badlogic.gdx.graphics.Color.CYAN);
        for (var hand:hands) if (hand.item!=null) lines.line(actor.handPosition(hand.side,palm),hand.worldGoal);
        lines.end();
    }

    float holdingForce(Item item) {
        var carry=carries.get(item);
        return carry==null?0:carry.hold.force();
    }

    boolean has(String side, String id) {
        return hands.stream().anyMatch(h->h.side.equals(side) && h.phase==Phase.HOLD && h.item.definition.id().equals(id));
    }
}
