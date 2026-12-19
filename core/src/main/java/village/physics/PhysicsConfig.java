package village.physics;

public record PhysicsConfig(float gravityY, int maxStepsPerFrame, int solverIterations) {
    public static final int HZ = 60;
    public static final double STEP = 1.0 / HZ;
    public static final PhysicsConfig DEFAULT = new PhysicsConfig(-9.81f, 5, 12);

    public PhysicsConfig {
        if (!Float.isFinite(gravityY) || maxStepsPerFrame < 1 || solverIterations < 1)
            throw new IllegalArgumentException("Invalid physics configuration");
    }
}
