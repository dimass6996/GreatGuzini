package village.region;

import com.badlogic.gdx.utils.JsonReader;

import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.Map;

record TreeGeometry(float stemX, float stemZ, float trunkRadius, float crownRadius, float crownBase,
                    float renderRadius, float minX, float minZ, float maxX, float maxZ, long[] silhouette) {
    static Map<String, TreeGeometry> load() {
        try (var stream = TreeGeometry.class.getResourceAsStream("/region/tree-geometry.json")) {
            if (stream == null) throw new IllegalStateException("Missing the measured forest geometry");
            Map<String, TreeGeometry> models = new LinkedHashMap<>();
            for (var entry : new JsonReader().parse(stream)) {
                var axis = entry.get("stemOrigin");
                var b = entry.get("crownBounds");
                var pattern = entry.get("silhouette").asStringArray();
                long[] rows = new long[pattern.length];
                for (int i = 0; i < rows.length; i++) rows[i] = Long.parseUnsignedLong(pattern[i], 16);
                models.put(entry.name, new TreeGeometry(axis.getFloat(0), axis.getFloat(1), entry.getFloat("trunkRadius"),
                    entry.getFloat("crownRadius"), entry.getFloat("crownBase"), entry.getFloat("renderRadius"),
                    b.getFloat(0), b.getFloat(1), b.getFloat(2), b.getFloat(3), rows));
            }
            return Map.copyOf(models);
        } catch (java.io.IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    boolean underCrown(float x, float z) {
        if (x < minX || x >= maxX || z < minZ || z >= maxZ) return false;
        int side = silhouette.length;
        int column = Math.min(side - 1, (int) ((x - minX) / (maxX - minX) * side));
        int row = Math.min(side - 1, (int) ((z - minZ) / (maxZ - minZ) * side));
        return (silhouette[row] & 1L << column) != 0;
    }
}
