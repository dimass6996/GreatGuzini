package village.region;

import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g3d.ModelCache;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import village.assets.AssetCatalog;
import village.assets.ModelLibrary;
import village.render.Daylight;

/** One measurement lineup, visible only from its developer review camera. */
final class ForestScale {
    private static final float LINE_Z = 790;

    private ForestScale() {}

    static void build(RegionGround ground, AssetCatalog catalog, ModelLibrary library, RegionBatch batches) {
        var builder = new ModelBuilder();
        builder.begin();
        mannequin(ground, builder);
        float houseX = 1034;
        RegionVolumes.house(builder, new Vector3(houseX, ground.height(houseX, LINE_Z), LINE_Z), 18, 14, 8.5f, 0,
            Daylight.matte("ded4b6"), Daylight.matte("9b6147"), Daylight.matte("667e8a"));
        RegionMeshes.seal(builder.end(), batches, null);

        var cache = new ModelCache();
        var bounds = new BoundingBox().inf();
        cache.begin();
        place(ground, catalog, library, cache, bounds, "scale-car", 1019, 1.48f, 77);
        place(ground, catalog, library, cache, bounds, "kaykit-tree-4-a", 1049, 6, 28);
        place(ground, catalog, library, cache, bounds, "kaykit-tree-4-b", 1062, 26, 13);
        place(ground, catalog, library, cache, bounds, "kaykit-tree-4-c", 1080, 35, -21);
        cache.end();
        batches.cache(cache, bounds);
    }

    private static void place(RegionGround ground, AssetCatalog catalog, ModelLibrary library, ModelCache cache,
                              BoundingBox bounds, String model, float x, float height, float yaw) {
        var asset = catalog.asset(model);
        var instance = library.scene(asset.model()).modelInstance;
        float scale = height / asset.height();
        instance.transform.setToTranslation(x, ground.height(x, LINE_Z), LINE_Z)
            .rotate(Vector3.Y, yaw).scale(scale, scale, scale);
        bounds.ext(instance.calculateBoundingBox(new BoundingBox()).mul(instance.transform));
        cache.add(instance);
    }

    private static void mannequin(RegionGround ground, ModelBuilder builder) {
        float x = 1013;
        float y = ground.height(x, LINE_Z);
        var clothing = builder.part("scale mannequin", GL20.GL_TRIANGLES, RegionMeshes.SOLID, Daylight.matte("bd734e"));
        var transform = new Matrix4();
        clothing.sphere(transform.setToTranslation(x, y + 1.13f, LINE_Z), 0.47f, 0.69f, 0.29f, 12, 8);
        for (int side : new int[]{-1, 1}) {
            clothing.sphere(transform.setToTranslation(x + side * 0.29f, y + 1.12f, LINE_Z), 0.18f, 0.54f, 0.18f, 10, 8);
            clothing.sphere(transform.setToTranslation(x + side * 0.10f, y + 0.43f, LINE_Z), 0.18f, 0.86f, 0.20f, 10, 8);
        }
        var head = builder.part("scale mannequin head", GL20.GL_TRIANGLES, RegionMeshes.SOLID, Daylight.matte("f0c887"));
        head.sphere(transform.setToTranslation(x, y + 1.60f, LINE_Z), 0.26f, 0.34f, 0.27f, 12, 8);
    }
}
