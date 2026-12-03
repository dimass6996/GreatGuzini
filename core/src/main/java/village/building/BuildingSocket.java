package village.building;

import com.badlogic.gdx.math.Vector3;

/** Direction 0 = +X, 1 = +Z, 2 = -X, 3 = -Z. */
public record BuildingSocket(String kind, Vector3 point, int direction, boolean required) {
    public Vector3 placed(BuildingPartInstance instance) {
        return instance.transform(point.x, point.y, point.z);
    }

    public int placedDirection(BuildingPartInstance instance) {
        return Math.floorMod(direction + instance.turn, 4);
    }
}
