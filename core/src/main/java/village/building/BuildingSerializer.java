package village.building;

import com.badlogic.gdx.utils.Json;
import com.badlogic.gdx.utils.JsonWriter;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public final class BuildingSerializer {
    private static final long FILE_LIMIT = 4L * 1024 * 1024;

    private static Json json() {
        Json codec = new Json(JsonWriter.OutputType.json);
        codec.setTypeName(null);
        codec.setUsePrototypes(false);
        codec.setElementType(BuildingBlueprint.class, "parts", BuildingPartInstance.class);
        codec.setElementType(BuildingAppearance.class, "slots", BuildingMaterialDefinition.class);
        codec.setElementType(BuildingAppearance.class, "finishes", BuildingAppearance.Finish.class);
        codec.setElementType(BuildingAppearance.Finish.class, "slots", BuildingMaterialDefinition.class);
        codec.setElementType(BuildingBlueprint.class, "fixtures", BuildingFixtureInstance.class);
        codec.setElementType(BuildingBlueprint.class, "decks", BuildingBlueprint.Deck.class);
        codec.setElementType(BuildingBlueprint.Deck.class, "holes", BuildingBlueprint.Rectangle.class);
        codec.setElementType(BuildingAppearance.class, "graphics", FacadeGraphicLayer.class);
        return codec;
    }

    public String encode(BuildingBlueprint blueprint) {
        return json().prettyPrint(blueprint);
    }

    public BuildingBlueprint decode(String text) {
        BuildingBlueprint building = json().fromJson(BuildingBlueprint.class, text);
        if (building == null || building.schema != 1) throw new IllegalArgumentException("Unsupported blueprint schema");
        return building;
    }

    BuildingBlueprint example(String name) {
        try (InputStream input = BuildingKit.resource("plans/" + name + ".json")) {
            return decode(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    public BuildingBlueprint load(Path source) throws IOException {
        if (Files.size(source) > FILE_LIMIT) throw new IOException("Blueprint exceeds 4 MiB");
        return decode(Files.readString(source));
    }

    public void save(Path path, BuildingBlueprint blueprint) throws IOException {
        Path destination = path.toAbsolutePath();
        Files.createDirectories(destination.getParent());
        Path temporary = Files.createTempFile(destination.getParent(), ".blueprint-", ".tmp");
        try {
            Files.writeString(temporary, encode(blueprint));
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
