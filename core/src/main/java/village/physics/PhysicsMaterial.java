package village.physics;

import com.badlogic.gdx.utils.JsonReader;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public record PhysicsMaterial(String id, float friction, float restitution, float rolling, float spinning) {
    public PhysicsMaterial {
        if (id == null || id.isBlank() || !nonNegative(friction) || !nonNegative(restitution) || restitution > 1
            || !nonNegative(rolling) || !nonNegative(spinning))
            throw new IllegalArgumentException("Invalid physics material " + id);
    }

    private static boolean nonNegative(float value) {
        return Float.isFinite(value) && value >= 0;
    }

    public static Map<String, PhysicsMaterial> defaults() {
        return Defaults.MATERIALS;
    }

    public static Map<String, PhysicsMaterial> load(InputStreamReader reader) {
        Map<String, PhysicsMaterial> out = new LinkedHashMap<>();
        for (var entry : new JsonReader().parse(reader)) {
            var material = new PhysicsMaterial(entry.name, entry.getFloat("friction"), entry.getFloat("restitution"),
                entry.getFloat("rolling"), entry.getFloat("spinning"));
            if (out.putIfAbsent(material.id(), material) != null)
                throw new IllegalArgumentException("Duplicate material " + material.id());
        }
        return Collections.unmodifiableMap(out);
    }

    private static final class Defaults {
        static final Map<String, PhysicsMaterial> MATERIALS = read();

        private static Map<String, PhysicsMaterial> read() {
            try (var stream = Objects.requireNonNull(PhysicsMaterial.class.getResourceAsStream("/physics/materials.json"));
                 var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return load(reader);
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }
    }
}
