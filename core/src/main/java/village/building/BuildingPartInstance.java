package village.building;

import com.badlogic.gdx.math.Vector3;

public final class BuildingPartInstance {
    public String id;
    public String part;
    public int version = 1;
    public float x, y, z;
    public int turn;
    public String finish = "";
    public String reverseFinish = "";
    /** Normalized open amount. Static parts always have zero. */
    public float open;

    public BuildingPartInstance() {}

    public Vector3 transform(float localX, float localY, float localZ) {
        return switch (turn) {
            case 0 -> new Vector3(x + localX, y + localY, z + localZ);
            case 1 -> new Vector3(x - localZ, y + localY, z + localX);
            case 2 -> new Vector3(x - localX, y + localY, z - localZ);
            case 3 -> new Vector3(x + localZ, y + localY, z - localX);
            default -> throw new IllegalArgumentException("Invalid quarter turn " + turn);
        };
    }

    public BuildingPartInstance withPart(String definition) {
        BuildingPartInstance copy = new BuildingPartInstance();
        copy.id = id;
        copy.part = definition;
        copy.version = version;
        copy.x = x;
        copy.y = y;
        copy.z = z;
        copy.turn = turn;
        copy.finish = finish;
        copy.reverseFinish = reverseFinish;
        copy.open = open;
        return copy;
    }
}
