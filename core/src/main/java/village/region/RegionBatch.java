package village.region;

import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelCache;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.Renderable;
import com.badlogic.gdx.graphics.g3d.RenderableProvider;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Pool;

import java.util.ArrayList;
import java.util.List;

final class RegionBatch implements RenderableProvider, AutoCloseable {
    private record Tile(RenderableProvider contents, BoundingBox bounds, AutoCloseable cleanup, float distanceLimit, int instances) {}
    private final List<Tile> tiles = new ArrayList<>();
    private final BoundingBox shadowVolume = new BoundingBox();
    private Camera camera;
    private boolean shadow;
    private int visibleTiles;
    private int visibleInstances;

    void model(Model model, BoundingBox bounds) {
        model(model, bounds, Float.POSITIVE_INFINITY);
    }

    void model(Model model, BoundingBox bounds, float distanceLimit) {
        tiles.add(new Tile(new ModelInstance(model), bounds, model::dispose, distanceLimit, 0));
    }

    void lods(List<Model> models, BoundingBox bounds, float near, float far) {
        var lods = models.stream().map(ModelInstance::new).toList();
        RenderableProvider render = (out, pool) -> {
            float distance = ForestRenderer.distanceToChunk(bounds, camera.position);
            int level = distance < near ? 0 : distance < far ? 1 : 2;
            lods.get(level).getRenderables(out, pool);
        };
        tiles.add(new Tile(render, bounds, () -> models.forEach(Model::dispose), Float.POSITIVE_INFINITY, 0));
    }

    void cache(ModelCache cache, BoundingBox bounds) {
        cache(cache, bounds, Float.POSITIVE_INFINITY);
    }

    void cache(ModelCache cache, BoundingBox bounds, float distanceLimit) {
        cache(cache, bounds, distanceLimit, 0);
    }

    void cache(ModelCache cache, BoundingBox bounds, float distanceLimit, int instances) {
        tiles.add(new Tile(cache, bounds, cache::dispose, distanceLimit, instances));
    }

    void view(Camera camera) {
        shadow = false;
        this.camera = camera;
    }

    void shadowAt(Camera camera, float extent) {
        this.camera = camera;
        shadow = true;
        float reach = extent * 0.84f;
        shadowVolume.min.set(camera.position.x - reach, -50, camera.position.z - reach);
        shadowVolume.max.set(camera.position.x + reach, 550, camera.position.z + reach);
        shadowVolume.update();
    }

    int visibleInstances() { return visibleInstances; }
    int visibleTiles() { return visibleTiles; }
    int tileCount() { return tiles.size(); }

    void auditStaticMeshes(java.util.function.Predicate<BoundingBox> include, java.util.function.Consumer<Renderable> visitor) {
        var buffer = new Array<Renderable>();
        var pool = new Pool<Renderable>() {
            @Override protected Renderable newObject() { return new Renderable(); }
        };
        for (Tile tile : tiles) if (tile.contents() instanceof ModelInstance model && include.test(tile.bounds())) {
            model.getRenderables(buffer, pool);
            for (Renderable part : buffer) visitor.accept(part);
            pool.freeAll(buffer);
            buffer.clear();
        }
    }

    @Override public void getRenderables(Array<Renderable> out, Pool<Renderable> pool) {
        visibleTiles = 0;
        visibleInstances = 0;
        for (Tile tile : tiles) {
            if (shadow ? !shadowVolume.intersects(tile.bounds()) : !camera.frustum.boundsInFrustum(tile.bounds())) continue;
            if (Float.isFinite(tile.distanceLimit()) && ForestRenderer.distanceToChunk(tile.bounds(), camera.position)
                > tile.distanceLimit()) continue;
            tile.contents().getRenderables(out, pool);
            visibleTiles++;
            visibleInstances += tile.instances();
        }
    }

    @Override public void close() {
        for (Tile tile : tiles) {
            try {
                tile.cleanup().close();
            } catch (Exception e) {
                throw new IllegalStateException("Could not dispose of a region tile", e);
            }
        }
        tiles.clear();
    }
}
