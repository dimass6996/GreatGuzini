package village.building;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;

/** Exchangeable furniture from the verified library, with a bottom-centered attachment. */
public final class BuildingFixtureInstance {
    public String id;
    public String prop;
    public float x, y, z, yaw;

    Matrix4 transform() {
        return new Matrix4().setToTranslation(x,y,z).rotate(Vector3.Y,yaw);
    }
}
