package village.physics;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;

public record PhysicsPose(float x, float y, float z, float qx, float qy, float qz, float qw) {
    public PhysicsPose {
        float length = Quaternion.len(qx, qy, qz, qw);
        if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z) || !Float.isFinite(length) || length < 1e-6f)
            throw new IllegalArgumentException("Invalid body transform");
        qx /= length;
        qy /= length;
        qz /= length;
        qw /= length;
    }

    public static PhysicsPose at(float x, float y, float z) {
        return new PhysicsPose(x, y, z, 0, 0, 0, 1);
    }

    public static PhysicsPose rotated(float x, float y, float z, Vector3 axis, float degrees) {
        var rotation = new Quaternion(axis, degrees);
        return new PhysicsPose(x, y, z, rotation.x, rotation.y, rotation.z, rotation.w);
    }

    public Matrix4 matrix(Matrix4 out) {
        return out.set(x, y, z, qx, qy, qz, qw);
    }

    public Vector3 position() {
        return new Vector3(x, y, z);
    }
}
