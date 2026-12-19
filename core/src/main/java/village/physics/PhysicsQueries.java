package village.physics;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.physics.bullet.collision.*;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

public final class PhysicsQueries {
    public record Filter(int mask, int excludeId, int secondExcludeId, boolean respectIgnoredPairs) {
        public Filter(int mask,int excludeId) { this(mask,excludeId,0); }
        public Filter(int mask,int excludeId,int secondExcludeId) { this(mask,excludeId,secondExcludeId,false); }
        public static final Filter SOLIDS = new Filter(CollisionLayer.SOLID, 0);
    }

    /** Distance is measured from ray/sweep origin, or is signed separation for contact queries. */
    public record Hit(int id, Vector3 point, Vector3 normal, float distance, PhysicsMaterial material, CollisionLayer layer) {}
    public record Contact(int body, Hit surface, float normalImpulse) {}

    private final PhysicsWorld world;
    private final HashSet<Long> pairs = new HashSet<>();
    private ClosestRayResultCallback nearest;
    private long exclude,secondExclude;
    private int rayMask;

    PhysicsQueries(PhysicsWorld world) { this.world = world; }

    public Hit raycast(Vector3 from, Vector3 to, Filter filter) {
        world.ensureOpen();
        float length = from.dst(to);
        if (length == 0) return null;
        if (nearest == null) nearest = new ClosestRayResultCallback(from, to) {
            @Override public boolean needsCollision(btBroadphaseProxy proxy) {
                return matches(proxy, rayMask, exclude, secondExclude);
            }
        };
        exclude = address(filter.excludeId());
        secondExclude = address(filter.secondExcludeId());
        rayMask = filter.mask();
        nearest.setRayFromWorld(from);
        nearest.setRayToWorld(to);
        nearest.setCollisionObject(null);
        nearest.setClosestHitFraction(1);
        world.nativeWorld.rayTest(from, to, nearest);
        if (!nearest.hasHit()) return null;
        var point = new Vector3();
        var normal = new Vector3();
        nearest.getHitPointWorld(point);
        nearest.getHitNormalWorld(normal);
        return hit(nearest.getCollisionObject(), point, normal, nearest.getClosestHitFraction() * length);
    }

    public List<Hit> raycastAll(Vector3 from, Vector3 to, Filter filter) {
        world.ensureOpen();
        float length = from.dst(to);
        if (length == 0) return List.of();
        long excluded = address(filter.excludeId());
        long second = address(filter.secondExcludeId());
        var callback = new AllHitsRayResultCallback(from, to) {
            @Override public boolean needsCollision(btBroadphaseProxy proxy) {
                return matches(proxy, filter.mask(), excluded, second);
            }
        };
        try {
            world.nativeWorld.rayTest(from, to, callback);
            var results = new ArrayList<Hit>();
            var objects = callback.getCollisionObjects();
            var points = callback.getHitPointWorld();
            var normals = callback.getHitNormalWorld();
            var fractions = callback.getHitFractions();
            for (int i = 0; i < objects.size(); i++)
                results.add(hit(objects.atConst(i), points.atConst(i), normals.atConst(i), fractions.atConst(i) * length));
            results.sort(Comparator.comparingDouble(Hit::distance));
            return List.copyOf(results);
        } finally {
            callback.dispose();
        }
    }

    public Hit sweep(PhysicsShape shape, PhysicsPose from, PhysicsPose to, Filter filter) {
        return sweep(shape, from, to, filter, -1);
    }

    /** Sweeps for a support surface while ignoring walls and steep faces. */
    public Hit sweepSupport(PhysicsShape shape, PhysicsPose from, PhysicsPose to, Filter filter, float minimumY) {
        return sweep(shape, from, to, filter, minimumY);
    }

    private Hit sweep(PhysicsShape shape, PhysicsPose from, PhysicsPose to, Filter filter, float minimumY) {
        world.ensureOpen();
        var nativeShape = world.shapes.acquire(shape);
        try {
            if (!(nativeShape instanceof btConvexShape convex)) throw new IllegalArgumentException("Sweep needs a convex shape");
            var start = from.position();
            var end = to.position();
            long excluded = address(filter.excludeId());
            long second = address(filter.secondExcludeId());
            var callback = new ClosestConvexResultCallback(start, end) {
                @Override public boolean needsCollision(btBroadphaseProxy proxy) {
                    if (!matches(proxy,filter.mask(),excluded,second)) return false;
                    if (!filter.respectIgnoredPairs()) return true;
                    var object=btCollisionObject.getInstance(proxy.getClientObject());
                    return object==null || !world.ignores(filter.excludeId(),object.getUserValue());
                }

                @Override public float addSingleResult(LocalConvexResult result, boolean normalInWorldSpace) {
                    if (minimumY > -1) {
                        var normal = new Vector3();
                        result.getHitNormalLocal(normal);
                        if (!normalInWorldSpace) normal.rot(result.getHitCollisionObject().getWorldTransform());
                        if (normal.y < minimumY) return getClosestHitFraction();
                    }
                    return super.addSingleResult(result, normalInWorldSpace);
                }
            };
            try {
                world.nativeWorld.convexSweepTest(convex, from.matrix(new Matrix4()), to.matrix(new Matrix4()), callback, 0);
                if (!callback.hasHit()) return null;
                var point = new Vector3();
                var normal = new Vector3();
                callback.getHitPointWorld(point);
                callback.getHitNormalWorld(normal);
                return hit(callback.getHitCollisionObject(), point, normal, callback.getClosestHitFraction() * start.dst(end));
            } finally {
                callback.dispose();
            }
        } finally {
            world.shapes.release(shape);
        }
    }

    public List<Hit> overlap(PhysicsShape shape, PhysicsPose pose, Filter filter) {
        world.ensureOpen();
        if (shape.staticOnly()) throw new IllegalArgumentException("Overlap probe needs a convex or compound shape");
        var nativeShape = world.shapes.acquire(shape);
        var probe = new btCollisionObject();
        var results = new ArrayList<Hit>();
        long excluded = address(filter.excludeId());
        long second = address(filter.secondExcludeId());
        var callback = new ContactResultCallback() {
            @Override public boolean needsCollision(btBroadphaseProxy proxy) {
                return matches(proxy, filter.mask(), excluded, second);
            }

            @Override public float addSingleResult(btManifoldPoint point, btCollisionObjectWrapper a, int partA, int indexA,
                                                  btCollisionObjectWrapper b, int partB, int indexB) {
                var other = b.getCollisionObject();
                boolean onB = other.getUserValue() > 0;
                if (!onB) other = a.getCollisionObject();
                if (point.getDistance() <= 0) results.add(contactHit(other, point, onB));
                return 0;
            }
        };
        try {
            probe.setCollisionShape(nativeShape);
            probe.setWorldTransform(pose.matrix(new Matrix4()));
            world.nativeWorld.contactTest(probe, callback);
            return List.copyOf(results);
        } finally {
            callback.dispose();
            probe.dispose();
            world.shapes.release(shape);
        }
    }

    public Hit surfaceBelow(int id, float length, int mask) {
        world.ensureOpen();
        var body = world.body(id);
        if (body == null || !(length > 0) || !Float.isFinite(length)) return null;
        var p = body.position(new Vector3());
        return raycast(p, new Vector3(p).sub(0, length, 0), new Filter(mask, id));
    }

    /** Passing zero for id returns contact points for all pairs. Normals point out of the reported surface. */
    public List<Contact> contacts(int id, int mask) {
        world.ensureOpen();
        var results = new ArrayList<Contact>();
        int count = world.dispatcher.getNumManifolds();
        for (int i = 0; i < count; i++) {
            var manifold = world.dispatcher.getManifoldByIndexInternal(i);
            var a = manifold.getBody0();
            var b = manifold.getBody1();
            boolean onB = id == 0 || a.getUserValue() == id;
            if (!onB && b.getUserValue() != id) continue;
            var surface = onB ? b : a;
            var body = world.body(surface.getUserValue());
            if (body == null || (body.spec().layer().bit() & mask) == 0) continue;
            int actor = onB ? a.getUserValue() : b.getUserValue();
            for (int j = 0; j < manifold.getNumContacts(); j++) {
                var point = manifold.getContactPoint(j);
                if (point.getDistance() <= .001f) results.add(new Contact(actor, contactHit(surface, point, onB), point.getAppliedImpulse()));
            }
        }
        return List.copyOf(results);
    }

    int contactPairCount() {
        pairs.clear();
        int count = world.dispatcher.getNumManifolds();
        for (int i = 0; i < count; i++) {
            var manifold = world.dispatcher.getManifoldByIndexInternal(i);
            for (int j = 0; j < manifold.getNumContacts(); j++) if (manifold.getContactPoint(j).getDistance() <= .001f) {
                int a = manifold.getBody0().getUserValue();
                int b = manifold.getBody1().getUserValue();
                pairs.add(((long) Math.min(a, b) << 32) | (Math.max(a, b) & 0xFFFFFFFFL));
                break;
            }
        }
        return pairs.size();
    }

    private Hit contactHit(btCollisionObject surface, btManifoldPoint point, boolean onB) {
        var location = new Vector3();
        var normal = new Vector3();
        point.getNormalWorldOnB(normal);
        if (onB) point.getPositionWorldOnB(location);
        else {
            point.getPositionWorldOnA(location);
            normal.scl(-1);
        }
        return hit(surface, location, normal, point.getDistance());
    }

    private Hit hit(btCollisionObject object, Vector3 point, Vector3 normal, float distance) {
        var body = world.body(object.getUserValue());
        return new Hit(body.spec().id(), point, normal, distance, body.material(), body.spec().layer());
    }

    private long address(int id) {
        var body = world.body(id);
        return body == null ? 0 : btCollisionObject.getCPtr(body.rigid);
    }

    private static boolean matches(btBroadphaseProxy proxy, int mask, long exclude, long second) {
        long object=proxy.getClientObject();
        return (proxy.getCollisionFilterGroup() & mask) != 0 && object != exclude && object != second;
    }

    void dispose() {
        if (nearest != null) nearest.dispose();
    }
}
