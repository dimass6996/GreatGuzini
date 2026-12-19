package village.controls;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;

/** +Z forward, +Y up, camera right = forward × up. Input is positive toward screen right. */
public final class TravelFrame {
    private TravelFrame() {}

    public static Vector3 movement(float forward, float right, float yaw, Vector3 out) {
        return out.set(-right, 0, forward).limit(1).rotate(Vector3.Y, yaw);
    }

    public static float yawAfterMouse(float yaw, float mouseDx, float sensitivity) {
        return yaw - mouseDx * sensitivity;
    }

    public static float vehicleYaw(float right) { return -right; }

    /** Rotation about the steering shaft pointing away from the driver. */
    public static float steeringWheelRotation(float vehicleYaw) { return -vehicleYaw * 5.25f; }

    public static float heading(Vector3 direction) {
        return MathUtils.atan2(direction.x, direction.z) * MathUtils.radiansToDegrees;
    }
}
