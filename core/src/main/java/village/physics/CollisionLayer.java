package village.physics;

public enum CollisionLayer {
    TERRAIN, STRUCTURE, VEGETATION, CHARACTER, VEHICLE, ITEM, KINEMATIC, TRIGGER, SENSOR, CHARACTER_REACTION;

    public int bit() { return 1 << ordinal(); }

    public int mask() {
        int movers = of(CHARACTER, VEHICLE, ITEM);
        int solid = of(TERRAIN, STRUCTURE, VEGETATION, KINEMATIC);
        return switch (this) {
            case TERRAIN, STRUCTURE, VEGETATION -> movers | CHARACTER_REACTION.bit();
            case CHARACTER, VEHICLE, ITEM -> solid | movers | of(TRIGGER, SENSOR);
            case KINEMATIC -> movers | SENSOR.bit() | CHARACTER_REACTION.bit();
            case CHARACTER_REACTION -> solid;
            case TRIGGER -> movers;
            case SENSOR -> movers | KINEMATIC.bit();
        };
    }

    public boolean detectsOnly() { return this == TRIGGER || this == SENSOR; }

    public static final int SOLID = of(TERRAIN, STRUCTURE, VEGETATION, CHARACTER, VEHICLE, ITEM, KINEMATIC);
    public static final int ALL = SOLID | of(TRIGGER, SENSOR, CHARACTER_REACTION);

    public static int of(CollisionLayer... layers) {
        int mask = 0;
        for (var layer : layers) mask |= layer.bit();
        return mask;
    }
}
