package village.vehicle;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import village.physics.CollisionLayer;
import village.physics.PhysicsBody;
import village.physics.PhysicsWorld;

/** Reports dynamic items whose centres are inside a vehicle-local cargo region. */
public final class VehicleCargo {
    public record Summary(int count,float mass,Vector3 center) {
        public Summary { center=center.cpy(); }
        @Override public Vector3 center() { return center.cpy(); }
    }

    private VehicleCargo() {}

    public static Summary measure(PhysicsWorld world,Matrix4 vehiclePose,VehicleDefinition.Bounds bounds) {
        var inverse=new Matrix4(vehiclePose).inv();
        var point=new Vector3();
        var weighted=new Vector3();
        int count=0;
        float mass=0;
        for (PhysicsBody body:world.bodies()) {
            if (body.spec().type()!=PhysicsBody.Type.DYNAMIC || body.spec().layer()!=CollisionLayer.ITEM) continue;
            body.position(point).mul(inverse);
            var min=bounds.min();
            var max=bounds.max();
            if (point.x<min.x() || point.x>max.x() || point.y<min.y() || point.y>max.y()
                || point.z<min.z() || point.z>max.z()) continue;
            count++;
            mass+=body.mass();
            weighted.mulAdd(point,body.mass());
        }
        if (mass>0) weighted.scl(1/mass);
        return new Summary(count,mass,weighted);
    }
}
