package village.character;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonReader;

/** Speeds are in m/s, distances in metres, and acceleration in m/s². */
record HybridSettings(float walkSpeed, float runSpeed, float jumpHeight, float acceleration,
                      float braking, float airAcceleration, float stepHeight, float fallSpeed,
                      float collisionSpeed, float pushSpeed, float head, float trunk, float arms, float legs) {
    static HybridSettings read(FileHandle file) {
        var config = new JsonReader().parse(file);
        return new HybridSettings(config.getFloat("walkSpeed"), config.getFloat("runSpeed"),
            config.getFloat("jumpHeight"), config.getFloat("acceleration"), config.getFloat("braking"),
            config.getFloat("airAcceleration"), config.getFloat("stepHeight"), config.getFloat("fallSpeed"),
            config.getFloat("collisionSpeed"), config.getFloat("pushSpeed"), config.getFloat("head"),
            config.getFloat("trunk"), config.getFloat("arms"), config.getFloat("legs"));
    }

    HybridSettings {
        for (float value : new float[]{walkSpeed,runSpeed,jumpHeight,acceleration,braking,airAcceleration,
            stepHeight,fallSpeed,collisionSpeed,pushSpeed}) {
            if (!(value > 0 && Float.isFinite(value))) throw new IllegalArgumentException("Invalid hybrid movement setting");
        }
        if (runSpeed < walkSpeed) throw new IllegalArgumentException("Run speed must be at least walk speed");
        for (float value : new float[]{head,trunk,arms,legs}) {
            if (!(value >= 0 && value <= 1)) throw new IllegalArgumentException("Reaction intensity must be in [0, 1]");
        }
    }

    float reaction(String group) {
        return switch (group) {
            case "head" -> head;
            case "chest" -> trunk;
            case "thigh", "shin", "foot" -> legs;
            default -> arms;
        };
    }
}
