package village.assets;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class AssetCatalog {
    public record Asset(String id, String name, String category, String source, String model,
                        float width, float height, float depth, int triangles,
                        List<String> materials, int embeddedTextures, List<String> levels,
                        List<Integer> levelTriangles) {}

    private final Map<String, Asset> assetsById = new LinkedHashMap<>();
    private final Map<String, List<Asset>> categories = new LinkedHashMap<>();

    public AssetCatalog(String json) {
        JsonValue root = new JsonReader().parse(json);
        if (root.getInt("schemaVersion") != 1) {
            throw new IllegalArgumentException("Unsupported asset catalog version");
        }
        for (JsonValue item : root.get("assets")) {
            float[] dimensions = item.get("dimensionsMeters").asFloatArray();
            List<String> materials = new ArrayList<>();
            for (JsonValue material : item.get("materials")) {
                materials.add(material.getString("name") + " [" + material.getString("alphaMode") + "]");
            }
            List<String> levels = new ArrayList<>();
            List<Integer> levelTriangles = new ArrayList<>();
            for (JsonValue level : item.get("lods")) {
                levels.add(level.getString("model"));
                levelTriangles.add(level.getInt("triangles"));
            }
            Asset asset = new Asset(item.getString("id"), item.getString("name"),
                item.getString("category"), item.get("source").getString("name"),
                item.getString("model"), dimensions[0], dimensions[1], dimensions[2],
                item.getInt("triangles"), List.copyOf(materials), item.get("textures").size,
                List.copyOf(levels), List.copyOf(levelTriangles));
            if (assetsById.putIfAbsent(asset.id(), asset) != null) {
                throw new IllegalArgumentException("Duplicate asset ID: " + asset.id());
            }
            categories.computeIfAbsent(asset.category(), key -> new ArrayList<>()).add(asset);
        }
        if (assetsById.isEmpty()) throw new IllegalArgumentException("Asset catalog is empty");
    }

    public Asset asset(String id) {
        Asset asset = assetsById.get(id);
        if (asset == null) throw new IllegalArgumentException("Unknown asset ID: " + id);
        return asset;
    }

    public List<String> categories() {
        return List.copyOf(categories.keySet());
    }

    public List<Asset> inCategory(String name) {
        var category = categories.get(name);
        if (category == null) throw new IllegalArgumentException("Unknown asset category: " + name);
        return List.copyOf(category);
    }
}
