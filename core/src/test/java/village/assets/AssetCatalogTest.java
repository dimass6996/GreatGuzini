package village.assets;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;

class AssetCatalogTest {
    @Test
    void preparedAssetsAreDiscoverableWithUniqueFilesAndReducingLods() throws IOException {
        AssetCatalog catalog;
        try (InputStream input = getClass().getResourceAsStream("/ASSET_CATALOG.json")) {
            assertNotNull(input);
            catalog = new AssetCatalog(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
        var files = new HashSet<String>();
        for (String category : catalog.categories()) {
            for (var asset : catalog.inCategory(category)) {
                assertSame(asset, catalog.asset(asset.id()));
                assertTrue(asset.width() > 0 && asset.height() > 0 && asset.depth() > 0, asset.id());
                assertEquals(asset.model(), asset.levels().getFirst());
                assertEquals(asset.triangles(), asset.levelTriangles().getFirst());
                int previous = Integer.MAX_VALUE;
                for (int level = 0; level < asset.levels().size(); level++) {
                    var path = asset.levels().get(level);
                    int triangles = asset.levelTriangles().get(level);
                    assertTrue(path.matches("[a-z0-9-]+\\.glb") && files.add(path), path);
                    assertTrue(triangles > 0 && triangles < previous, path);
                    previous = triangles;
                }
            }
        }
        assertTrue(catalog.asset("pine-tall").levels().size() > 1);
        assertTrue(catalog.asset("pine-spreading").levels().size() > 1);
        assertTrue(catalog.asset("footbridge").width() > catalog.asset("footbridge").depth());
    }
}
