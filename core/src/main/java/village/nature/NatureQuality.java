package village.nature;

import com.badlogic.gdx.utils.JsonReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public record NatureQuality(int shadowResolution, float shadowExtent, float treeLodDistance, int msaa) {
    public static NatureQuality load(String name) {
        try (InputStream input = NatureQuality.class.getResourceAsStream("/nature/quality.json")) {
            if (input == null) throw new IllegalStateException("Missing nature/quality.json");
            var profiles = new JsonReader().parse(new String(input.readAllBytes(), StandardCharsets.UTF_8));
            var profile = profiles.get(name);
            if (profile == null) throw new IllegalArgumentException("Expected --quality=low, medium or high");
            return new NatureQuality(profile.getInt("shadowResolution"), profile.getFloat("shadowExtent"),
                profile.getFloat("treeLodDistance"), profile.getInt("msaa"));
        } catch (IOException error) {
            throw new IllegalStateException("Could not read Nature quality profiles", error);
        }
    }
}
