package village.building;

/** Survey an existing height field in local blueprint metres without altering it. */
public final class BuildingSiteSurvey {
    @FunctionalInterface public interface Surface { float height(float x, float z); }

    public record Result(float groundRise, float finishedFloor, float deepestSection, int contacts, int errors) {}

    private BuildingSiteSurvey() {}

    public static Result check(Surface surface) {
        var kit = new BuildingKit();
        var assembler = new BuildingAssembler(kit);
        BuildingBlueprint trial = new BuildingSerializer().example("estate");
        float lowest = Float.POSITIVE_INFINITY;
        float highest = Float.NEGATIVE_INFINITY;
        for (float x = 0; x <= 13; x += .5f) {
            for (float z = -4; z <= 10; z += .5f) {
                float height = surface.height(x,z);
                lowest = Math.min(lowest,height);
                highest = Math.max(highest,height);
            }
        }
        float floor = (float) Math.ceil((highest + .27f) * 4) / 4;
        BuildingAssembler.Ground local = (x,z) -> surface.height(x,z) - floor;
        try {
            assembler.fitFoundation(trial, local);
        } catch (IllegalArgumentException unavailable) {
            return new Result(highest-lowest, floor, floor-lowest+.12f, 0, 1);
        }
        var result = new BuildingValidator(kit).validate(trial, local);
        float depth = 0;
        for (var instance : trial.parts) {
            var definition = kit.part(instance.part);
            if (definition.type() == BuildingPartDefinition.Type.FOUNDATION) depth = Math.max(depth, definition.dimensions().y);
        }
        return new Result(highest - lowest, floor, depth, result.foundationSamples(), result.problems().size());
    }
}
