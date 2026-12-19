package village.physics;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.physics.bullet.Bullet;
import com.badlogic.gdx.physics.bullet.collision.btCollisionObject.CollisionFlags;
import com.badlogic.gdx.physics.bullet.collision.btBroadphaseAabbCallback;
import com.badlogic.gdx.physics.bullet.collision.btBroadphaseProxy;
import com.badlogic.gdx.physics.bullet.collision.btCollisionObject;
import com.badlogic.gdx.physics.bullet.collision.btCollisionDispatcher;
import com.badlogic.gdx.physics.bullet.collision.btDbvtBroadphase;
import com.badlogic.gdx.physics.bullet.collision.btDefaultCollisionConfiguration;
import com.badlogic.gdx.physics.bullet.dynamics.btDiscreteDynamicsWorld;
import com.badlogic.gdx.physics.bullet.dynamics.btRigidBody;
import com.badlogic.gdx.physics.bullet.dynamics.btSequentialImpulseConstraintSolver;
import com.badlogic.gdx.physics.bullet.linearmath.btDefaultMotionState;
import com.badlogic.gdx.utils.GdxNativesLoader;

import java.util.*;

/** Single-owner simulation. Commands and queries run on its owning thread between ticks. */
public final class PhysicsWorld implements AutoCloseable {
    public enum Action { IMPULSE, FORCE, VELOCITY }
    public sealed interface Command permits Spawn, Remove, Apply, MoveKinematic {}
    public record Spawn(PhysicsBody.Spec spec) implements Command {}
    public record Remove(int id) implements Command {}
    public record Apply(int id, Action action, PhysicsShape.Point vector) implements Command {}
    public record MoveKinematic(int id, PhysicsPose target) implements Command {}
    public record Snapshot(long tick, List<PhysicsBody.State> bodies) {}
    public record Counts(int statics, int dynamics, int kinematics, int active, int sleeping, int contactPairs, int shapes) {}

    private static final int ACTIVE_TAG = 1, DISABLE_DEACTIVATION = 4;
    private static final double EPSILON = 1e-10;
    private static final System.Logger LOG = System.getLogger(PhysicsWorld.class.getName());

    private final PhysicsConfig config;
    private final btDefaultCollisionConfiguration collisionConfig;
    final btCollisionDispatcher dispatcher;
    private final btDbvtBroadphase broadphase;
    private final btSequentialImpulseConstraintSolver solver;
    private final btBroadphaseAabbCallback wakeCallback;
    final btDiscreteDynamicsWorld nativeWorld;
    final PhysicsShapeFactory shapes = new PhysicsShapeFactory();
    private final Map<Integer, PhysicsBody> bodies = new LinkedHashMap<>();
    private final Collection<PhysicsBody> view = Collections.unmodifiableCollection(bodies.values());
    private final Map<Integer,Set<Integer>> ignoredPairs = new HashMap<>();
    private final ArrayList<PhysicsJoint> joints = new ArrayList<>();
    private final ArrayList<PhysicsBody> moving = new ArrayList<>();
    private final NavigableMap<Long, List<Command>> commands = new TreeMap<>();
    private final PhysicsQueries queries = new PhysicsQueries(this);
    private final Vector3 vector = new Vector3();
    private final Matrix4 matrix = new Matrix4();
    private final Vector3 localMin = new Vector3(), localMax = new Vector3();
    private PhysicsBody.Spec wakeSource;
    private long tick, stepNanos, droppedSteps;
    private double accumulated, timeScale = 1;
    private boolean paused, closed;
    private int nextId = 1;

    private static final class NativeRuntime {
        static { GdxNativesLoader.load(); Bullet.init(); }
        static void ensureLoaded() {}
    }

    public PhysicsWorld(PhysicsConfig config) {
        this.config = Objects.requireNonNull(config);
        NativeRuntime.ensureLoaded();
        collisionConfig = new btDefaultCollisionConfiguration();
        dispatcher = new btCollisionDispatcher(collisionConfig);
        broadphase = new btDbvtBroadphase();
        solver = new btSequentialImpulseConstraintSolver();
        nativeWorld = new btDiscreteDynamicsWorld(dispatcher, broadphase, solver, collisionConfig);
        nativeWorld.setGravity(new Vector3(0, config.gravityY(), 0));
        nativeWorld.getSolverInfo().setNumIterations(config.solverIterations());
        wakeCallback = new btBroadphaseAabbCallback() {
            @Override public boolean process(btBroadphaseProxy proxy) {
                if ((proxy.getCollisionFilterGroup() & wakeSource.collisionMask()) == 0
                    || (proxy.getCollisionFilterMask() & wakeSource.layer().bit()) == 0) return true;
                var object = btCollisionObject.getInstance(proxy.getClientObject());
                if (object != null) wake(object.getUserValue());
                return true;
            }
        };
    }

    public static int bulletVersion() {
        NativeRuntime.ensureLoaded();
        return com.badlogic.gdx.physics.bullet.linearmath.LinearMath.btGetVersion();
    }

    public int nextId() { ensureOpen(); return nextId++; }
    public PhysicsBody body(int id) { return bodies.get(id); }
    public Collection<PhysicsBody> bodies() { return view; }
    public PhysicsQueries queries() { ensureOpen(); return queries; }
    public long tick() { return tick; }
    public long stepNanos() { return stepNanos; }
    public long droppedSteps() { return droppedSteps; }
    public float gravityY() { return config.gravityY(); }
    public boolean paused() { return paused; }
    public double timeScale() { return timeScale; }
    public float alpha() { return paused ? 1 : (float) Math.clamp(accumulated / PhysicsConfig.STEP, 0, 1); }

    public void setPaused(boolean value) {
        ensureOpen();
        paused = value;
    }

    public void setTimeScale(double scale) {
        ensureOpen();
        if (!(scale > 0 && scale <= 1)) throw new IllegalArgumentException("Time scale must be in (0,1]");
        timeScale = scale;
    }

    public void schedule(long atTick, Command command) {
        ensureOpen();
        if (atTick <= tick) throw new IllegalArgumentException("Cannot schedule a completed tick");
        commands.computeIfAbsent(atTick, ignored -> new ArrayList<>()).add(Objects.requireNonNull(command));
    }

    public void enqueue(Command command) { schedule(tick + 1, command); }

    /** Applies a force in newtons for the upcoming tick at a world-space point. */
    public void forceAt(int id, Vector3 force, Vector3 position) {
        ensureOpen();
        var target = body(id);
        if (target == null || target.spec().type() != PhysicsBody.Type.DYNAMIC || force.isZero()) return;
        target.rigid.activate(true);
        target.rigid.applyForce(force, target.position(vector).scl(-1).add(position));
    }

    public void impulseAt(int id, Vector3 impulse, Vector3 position) {
        ensureOpen();
        var target = body(id);
        if (target == null || target.spec().type() != PhysicsBody.Type.DYNAMIC || impulse.isZero()) return;
        target.rigid.activate(true);
        target.rigid.applyImpulse(impulse, target.position(vector).scl(-1).add(position));
    }

    public void damping(int id,float linear,float angular) {
        ensureOpen();
        var body=body(id);
        if (body==null || body.spec().type()!=PhysicsBody.Type.DYNAMIC
            || !(linear>=0 && linear<=1 && angular>=0 && angular<=1)) throw new IllegalArgumentException("Invalid damping");
        body.rigid.setDamping(linear,angular);
    }

    public PhysicsJoint joint(int parent,int child,Matrix4 inParent,Matrix4 inChild,PhysicsJoint.Limit limit) {
        ensureOpen();
        var a=Objects.requireNonNull(body(parent),"Joint parent");
        var b=Objects.requireNonNull(body(child),"Joint child");
        if (a==b) throw new IllegalArgumentException("A joint needs two bodies");
        var joint=new PhysicsJoint(this,a,b,inParent,inChild,limit);
        nativeWorld.addConstraint(joint.constraint,false);
        ignorePair(parent,child);
        joints.add(joint);
        return joint;
    }

    void removeJoint(PhysicsJoint joint) {
        if (joints.remove(joint)) {
            nativeWorld.removeConstraint(joint.constraint);
            joint.constraint.dispose();
            allowPair(joint.parent,joint.child);
        }
    }

    boolean ignores(int a,int b) {
        var excluded=ignoredPairs.get(a);
        return excluded!=null && excluded.contains(b);
    }

    public void ignorePair(int a,int b) {
        ensureOpen();
        var first=Objects.requireNonNull(body(a)).rigid;
        var second=Objects.requireNonNull(body(b)).rigid;
        if (!ignoredPairs.computeIfAbsent(a,unused->new HashSet<>()).add(b)) return;
        ignoredPairs.computeIfAbsent(b,unused->new HashSet<>()).add(a);
        first.setIgnoreCollisionCheck(second,true);
        second.setIgnoreCollisionCheck(first,true);
        var cache=broadphase.getOverlappingPairCache();
        cache.cleanProxyFromPairs(first.getBroadphaseHandle(),dispatcher);
        cache.cleanProxyFromPairs(second.getBroadphaseHandle(),dispatcher);
    }

    /** Restores collision for a pair previously excluded with ignorePair. */
    public void allowPair(int a,int b) {
        var links=ignoredPairs.get(a);
        if (links==null || !links.remove(b)) return;
        if (links.isEmpty()) ignoredPairs.remove(a);
        var others=ignoredPairs.get(b);
        others.remove(a);
        if (others.isEmpty()) ignoredPairs.remove(b);
        var first=body(a);
        var second=body(b);
        if (first!=null && second!=null) {
            first.rigid.setIgnoreCollisionCheck(second.rigid,false);
            second.rigid.setIgnoreCollisionCheck(first.rigid,false);
        }
    }

    public void torque(int id, Vector3 torque) {
        var target=body(id);
        if (target!=null && target.spec().type()==PhysicsBody.Type.DYNAMIC && !torque.isZero(.00001f)) {
            target.rigid.activate(true);
            target.rigid.applyTorque(torque);
        }
    }

    public void velocity(int id, Vector3 linear, Vector3 angular) {
        var target=body(id);
        if (target!=null && target.spec().type()==PhysicsBody.Type.DYNAMIC) {
            target.rigid.activate(true);
            target.rigid.setLinearVelocity(linear);
            target.rigid.setAngularVelocity(angular);
        }
    }

    public void dynamics(int id,float mass,PhysicsMaterial material,float linearDamping,float angularDamping) {
        ensureOpen();
        var target=Objects.requireNonNull(body(id));
        if (target.spec().type()!=PhysicsBody.Type.DYNAMIC || !(mass>0 && Float.isFinite(mass)))
            throw new IllegalArgumentException("Invalid body mass");
        target.rigid.getCollisionShape().calculateLocalInertia(mass,vector);
        target.rigid.setMassProps(mass,vector);
        target.rigid.updateInertiaTensor();
        target.rigid.setFriction(material.friction());
        target.rigid.setRestitution(material.restitution());
        target.rigid.setRollingFriction(material.rolling());
        target.rigid.setSpinningFriction(material.spinning());
        target.updateMassAndMaterial(mass,material);
        damping(id,linearDamping,angularDamping);
        target.rigid.activate(true);
    }

    /** Explicit setup or editor operation between simulation ticks. */
    public PhysicsBody add(PhysicsBody.Spec spec) {
        ensureOpen();
        if (bodies.containsKey(spec.id())) throw new IllegalArgumentException("Duplicate body ID " + spec.id());
        nextId = Math.max(nextId, spec.id() + 1);
        var shape = shapes.acquire(spec.shape());
        btDefaultMotionState motion = null;
        btRigidBody rigid = null;
        try {
            var inertia = vector.setZero();
            if (spec.mass() > 0) shape.calculateLocalInertia(spec.mass(), inertia);
            if (spec.type() == PhysicsBody.Type.KINEMATIC) motion = new btDefaultMotionState(spec.pose().matrix(matrix));
            rigid = new btRigidBody(spec.mass(), motion, shape, inertia);
            var transform = spec.pose().matrix(matrix);
            rigid.setWorldTransform(transform);
            rigid.setInterpolationWorldTransform(transform);
            int flags = rigid.getCollisionFlags();
            if (spec.type() == PhysicsBody.Type.KINEMATIC) {
                flags = (flags & ~CollisionFlags.CF_STATIC_OBJECT) | CollisionFlags.CF_KINEMATIC_OBJECT;
                rigid.setActivationState(DISABLE_DEACTIVATION);
            }
            if (spec.layer().detectsOnly()) flags |= CollisionFlags.CF_NO_CONTACT_RESPONSE;
            rigid.setCollisionFlags(flags);
            rigid.setUserValue(spec.id());
            var material = spec.material();
            rigid.setFriction(material.friction());
            rigid.setRestitution(material.restitution());
            rigid.setRollingFriction(material.rolling());
            rigid.setSpinningFriction(material.spinning());
            if (spec.ccdRadius() > 0) {
                rigid.setCcdMotionThreshold(spec.ccdRadius());
                rigid.setCcdSweptSphereRadius(spec.ccdRadius());
            }
            var body = new PhysicsBody(spec, rigid, motion);
            nativeWorld.addRigidBody(rigid, spec.layer().bit(), spec.collisionMask());
            bodies.put(spec.id(), body);
            if (spec.type() != PhysicsBody.Type.STATIC) moving.add(body);
            if (spec.type() != PhysicsBody.Type.DYNAMIC && !spec.layer().detectsOnly() && !moving.isEmpty()) {
                rigid.getAabb(localMin, localMax);
                wakeSource = spec;
                broadphase.aabbTest(localMin, localMax, wakeCallback);
                wakeSource = null;
            }
            return body;
        } catch (RuntimeException | Error failure) {
            if (rigid != null) rigid.dispose();
            if (motion != null) motion.dispose();
            shapes.release(spec.shape());
            throw failure;
        }
    }

    public boolean remove(int id) {
        ensureOpen();
        var body = bodies.get(id);
        if (body == null) return false;
        for (int i=joints.size()-1;i>=0;i--) {
            var joint=joints.get(i);
            if (joint.parent==id || joint.child==id) removeJoint(joint);
        }
        var ignored=ignoredPairs.get(id);
        if (ignored!=null) for (int other:List.copyOf(ignored)) allowPair(other,id);
        bodies.remove(id);
        if (!body.spec().layer().detectsOnly()) wakeContacts(id);
        moving.remove(body);
        nativeWorld.removeRigidBody(body.rigid);
        body.dispose();
        shapes.release(body.spec().shape());
        return true;
    }

    private void wakeContacts(int id) {
        int count = dispatcher.getNumManifolds();
        for (int i = 0; i < count; i++) {
            var pair = dispatcher.getManifoldByIndexInternal(i);
            if (pair.getNumContacts() == 0) continue;
            int a = pair.getBody0().getUserValue();
            int b = pair.getBody1().getUserValue();
            if (a == id) wake(b);
            if (b == id) wake(a);
        }
    }

    private void wake(int id) {
        var target = body(id);
        if (target != null && target.spec().type() == PhysicsBody.Type.DYNAMIC && !target.active())
            target.rigid.activate(true);
    }

    public int advance(double realSeconds) {
        return advance(realSeconds, null);
    }

    public int advance(double realSeconds, Runnable beforeTick) {
        ensureOpen();
        if (!Double.isFinite(realSeconds) || realSeconds < 0) throw new IllegalArgumentException("Invalid elapsed time");
        if (paused) return 0;
        accumulated += realSeconds * timeScale;
        long whole = (long) ((accumulated + EPSILON) / PhysicsConfig.STEP);
        int steps = (int) Math.min(whole, config.maxStepsPerFrame());
        if (whole > steps) droppedSteps += whole - steps;
        accumulated = Math.max(0, accumulated % PhysicsConfig.STEP);
        if (accumulated + EPSILON >= PhysicsConfig.STEP) accumulated = 0;
        for (int i = 0; i < steps; i++) {
            if (beforeTick != null) beforeTick.run();
            stepOne();
        }
        return steps;
    }

    /** Executes precisely one tick independent of frame time and pause. */
    public void stepOne() {
        ensureOpen();
        long start = System.nanoTime();
        long next = tick + 1;
        if (!commands.isEmpty() && commands.firstKey() == next)
            for (var command : commands.pollFirstEntry().getValue()) apply(command);
        nativeWorld.stepSimulation((float) PhysicsConfig.STEP, 0);
        for (int i = 0; i < moving.size(); i++) {
            var body = moving.get(i);
            if (!body.advance()) restoreBody(body,next);
        }
        tick = next;
        stepNanos = System.nanoTime() - start;
    }

    /** Keep a bad solver tick out of the next simulation step and out of render interpolation. */
    private void restoreBody(PhysicsBody body,long atTick) {
        var rigid=body.rigid;
        body.transform(matrix);
        vector.setZero();
        rigid.setLinearVelocity(vector);
        rigid.setAngularVelocity(vector);
        rigid.clearForces();
        rigid.setCenterOfMassTransform(matrix);
        rigid.setInterpolationWorldTransform(matrix);
        rigid.setInterpolationLinearVelocity(vector);
        rigid.setInterpolationAngularVelocity(vector);
        rigid.setHitFraction(1);
        if (body.motion!=null) body.motion.setWorldTransform(matrix);
        rigid.forceActivationState(body.motion==null?ACTIVE_TAG:DISABLE_DEACTIVATION);
        broadphase.getOverlappingPairCache().cleanProxyFromPairs(rigid.getBroadphaseHandle(),dispatcher);
        nativeWorld.updateSingleAabb(rigid);
        LOG.log(System.Logger.Level.WARNING,"Restored non-finite Bullet body {0} ({1}) at tick {2}",
            body.spec().id(),body.spec().layer(),atTick);
    }

    private void apply(Command command) {
        switch (command) {
            case Spawn spawn -> add(spawn.spec());
            case Remove remove -> remove(remove.id());
            case MoveKinematic move -> {
                var body = body(move.id());
                if (body != null && body.spec().type() == PhysicsBody.Type.KINEMATIC)
                    body.motion.setWorldTransform(move.target().matrix(matrix));
            }
            case Apply force -> {
                var body = body(force.id());
                if (body == null || body.spec().type() != PhysicsBody.Type.DYNAMIC) return;
                body.rigid.activate(true);
                PhysicsShapeFactory.vector(force.vector(), vector);
                switch (force.action()) {
                    case IMPULSE -> body.rigid.applyCentralImpulse(vector);
                    case FORCE -> body.rigid.applyCentralForce(vector);
                    case VELOCITY -> body.rigid.setLinearVelocity(vector);
                }
            }
        }
    }

    public Snapshot snapshot() {
        ensureOpen();
        return new Snapshot(tick, bodies.values().stream().map(PhysicsBody::state).toList());
    }

    public Counts counts() {
        ensureOpen();
        int statics = 0, dynamics = 0, kinematics = 0, active = 0;
        for (var body : bodies.values()) switch (body.spec().type()) {
            case STATIC -> statics++;
            case DYNAMIC -> { dynamics++; if (body.active()) active++; }
            case KINEMATIC -> kinematics++;
        }
        return new Counts(statics, dynamics, kinematics, active, dynamics - active, queries.contactPairCount(), shapes.count());
    }

    void ensureOpen() {
        if (closed) throw new IllegalStateException("Physics world has been disposed");
    }

    @Override public void close() {
        if (closed) return;
        while (!joints.isEmpty()) removeJoint(joints.getLast());
        for (var body : bodies.values()) {
            nativeWorld.removeRigidBody(body.rigid);
            body.dispose();
            shapes.release(body.spec().shape());
        }
        bodies.clear();
        ignoredPairs.clear();
        moving.clear();
        commands.clear();
        queries.dispose();
        nativeWorld.dispose();
        wakeCallback.dispose();
        solver.dispose();
        broadphase.dispose();
        dispatcher.dispose();
        collisionConfig.dispose();
        closed = true;
    }
}
