package village.vehicle;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import village.physics.*;
import village.character.CharacterWalk;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Door access and standing-space validation shared by laboratory and gameplay clients. */
final class VehicleAccess {
    static final PhysicsShape.Capsule PERSON=CharacterWalk.CAPSULE;
    static final float HALF_HEIGHT=PERSON.radius()+PERSON.shaftHeight()*.5f;
    static final float EXIT_SPEED=1.15f;
    private static final int BLOCKERS=CollisionLayer.of(CollisionLayer.STRUCTURE,CollisionLayer.VEHICLE,
        CollisionLayer.CHARACTER,CollisionLayer.KINEMATIC,CollisionLayer.ITEM,CollisionLayer.VEGETATION);
    private static final int FLOOR=BLOCKERS|CollisionLayer.TERRAIN.bit();
    record Exit(int index,Vector3 feet) {}

    private VehicleAccess() {}

    static Exit exit(PhysicsWorld world,VehicleDynamics vehicle,List<VehicleDefinition.Seat> seats,
                     int occupiedIndex,boolean[] occupied) {
        if (vehicle.body().velocity(new Vector3()).len()>EXIT_SPEED) return null;
        var car=vehicle.physicsTransform(new Matrix4());
        var candidates=new ArrayList<Integer>();
        for (int i=0;i<seats.size();i++) if (!occupied[i] || i==occupiedIndex) candidates.add(i);
        candidates.sort(Comparator.comparingDouble(i->i==occupiedIndex?-1:
            seats.get(i).exit().vector().dst2(seats.get(occupiedIndex).exit().vector())));
        for (int index:candidates) {
            var seat=seats.get(index);
            var preferred=seat.exit().vector().mul(car);
            var supported=standingSpace(world,preferred,vehicle.id());
            if (supported==null) continue;
            var edge=seat.entry().vector().mul(car);
            edge.y=supported.y;
            var hit=world.queries().sweep(PERSON,center(edge),center(supported),
                new PhysicsQueries.Filter(BLOCKERS,vehicle.id()));
            if (hit==null) return new Exit(index,supported);
        }
        return null;
    }

    static boolean canApproach(PhysicsWorld world,Vector3 from,Vector3 door,int personId) {
        if (Math.abs(from.y-door.y)>.58f) return false;
        door.y=from.y;
        return world.queries().sweep(PERSON,center(from),center(door),new PhysicsQueries.Filter(BLOCKERS,personId))==null;
    }

    static Vector3 standingSpace(PhysicsWorld world,Vector3 preferred,int vehicleId) {
        var query=world.queries();
        var solid=new PhysicsQueries.Filter(FLOOR,vehicleId);
        var hit=query.raycast(preferred.cpy().add(0,.61f,0),preferred.cpy().sub(0,1.06f,0),solid);
        if (hit==null || hit.normal().y<.71f || hit.layer()==CollisionLayer.VEHICLE
            || hit.layer()==CollisionLayer.CHARACTER || hit.layer()==CollisionLayer.ITEM) return null;
        var feet=hit.point().cpy().add(0,.034f,0);
        // Keep the parked car in this overlap check to reject exits against its chassis.
        return query.overlap(PERSON,center(feet),PhysicsQueries.Filter.SOLIDS).isEmpty()?feet:null;
    }

    static PhysicsPose center(Vector3 feet) {
        return PhysicsPose.at(feet.x,feet.y+HALF_HEIGHT,feet.z);
    }
}
