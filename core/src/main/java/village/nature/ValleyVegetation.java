package village.nature;

import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.g3d.ModelCache;
import com.badlogic.gdx.graphics.g3d.Renderable;
import com.badlogic.gdx.graphics.g3d.RenderableProvider;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Pool;
import village.assets.AssetCatalog;
import village.assets.ModelLibrary;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

final class ValleyVegetation implements RenderableProvider, AutoCloseable {
    private static final int CELL_SIZE = 30;
    private record Cell(int x, int z) {}
    private record Plant(AssetCatalog.Asset asset, Vector3 position, float angle, float scale) {}
    private record Cluster(BoundingBox bounds, ModelCache near, ModelCache far, int count) {}

    private final List<Cluster> clusters = new ArrayList<>();
    private final Camera camera;
    private final float lodDistance;
    private boolean cull;
    private int visibleClusters;
    private int visiblePlants;

    ValleyVegetation(ValleyDesign design, GroundSurface surface, AssetCatalog catalog,
                     ModelLibrary library, Camera camera, float lodDistance) {
        this.camera = camera;
        this.lodDistance = lodDistance;
        Map<Cell, List<Plant>> cells = new LinkedHashMap<>();
        List<Plant> trees = new ArrayList<>();
        Random random = new Random(design.seed());
        Vector3 normal = new Vector3();

        for (ValleyDesign.Grove grove : design.groves()) {
            AssetCatalog.Asset asset = catalog.asset(grove.asset());
            boolean tree = asset.height() > 5;
            List<Plant> group = new ArrayList<>();
            for (int attempt = 0; group.size() < grove.count() && attempt < grove.count() * 14; attempt++) {
                double angle = random.nextDouble() * Math.PI * 2;
                float radius = (float) Math.sqrt(random.nextDouble());
                float x = grove.x() + (float) Math.cos(angle) * radius * grove.radiusX();
                float z = grove.z() + (float) Math.sin(angle) * radius * grove.radiusZ();
                Watercourse.Sample water = design.river().sample(x, z);
                Watercourse.Sample road = design.road().sample(x, z);
                float padding = tree ? 2 : 0.8f;
                if (Math.abs(x) > 176 || Math.abs(z) > 172 || water.offset() < water.width() / 2 + padding
                    || road.offset() < road.width() / 2 + padding || surface.normal(x, z, normal).y < 0.72f) continue;
                List<Plant> nearby = tree ? trees : group;
                if (nearby.stream().anyMatch(plant -> Vector3.dst2(x, 0, z, plant.position().x, 0,
                        plant.position().z) < grove.spacing() * grove.spacing())) continue;
                if (design.placements().stream().anyMatch(place -> place.asset().startsWith("cliff")
                        && Vector3.dst2(x, 0, z, place.x(), 0, place.z()) < 50f)) continue;
                var position = new Vector3(x, surface.height(x, z) - (tree ? 0.13f : 0.03f), z);
                var plant = new Plant(asset, position, random.nextFloat() * 360,
                    grove.minSize() + random.nextFloat() * (grove.maxSize() - grove.minSize()));
                group.add(plant);
                if (tree) trees.add(plant);
                Cell cell = new Cell((int) Math.floor(x / CELL_SIZE), (int) Math.floor(z / CELL_SIZE));
                cells.computeIfAbsent(cell, key -> new ArrayList<>()).add(plant);
            }
        }

        for (List<Plant> plants : cells.values()) {
            BoundingBox bounds = new BoundingBox().inf();
            boolean extraLevel = plants.stream().anyMatch(p -> p.asset().levels().size() > 1);
            for (Plant plant : plants) {
                Vector3 p = plant.position();
                float r = Math.max(plant.asset().width(), plant.asset().depth()) * plant.scale() * 0.71f;
                bounds.ext(p.x - r, p.y, p.z - r);
                bounds.ext(p.x + r, p.y + plant.asset().height() * plant.scale(), p.z + r);
            }
            ModelCache near = bake(library, plants, false);
            ModelCache far = extraLevel ? bake(library, plants, true) : near;
            clusters.add(new Cluster(bounds, near, far, plants.size()));
        }
    }

    private static ModelCache bake(ModelLibrary library, List<Plant> plants, boolean far) {
        ModelCache batch = new ModelCache();
        batch.begin();
        for (Plant plant : plants) {
            var asset = plant.asset();
            String model = far ? asset.levels().getLast() : asset.model();
            var instance = library.scene(model).modelInstance;
            instance.transform.setToTranslation(plant.position()).rotate(Vector3.Y, plant.angle())
                .scale(plant.scale(), plant.scale(), plant.scale());
            batch.add(instance);
        }
        batch.end();
        return batch;
    }

    void cull(boolean active) { cull = active; }
    int visibleClusters() { return visibleClusters; }
    int visiblePlants() { return visiblePlants; }
    int clusters() { return clusters.size(); }

    @Override
    public void getRenderables(Array<Renderable> output, Pool<Renderable> pool) {
        visibleClusters = 0;
        visiblePlants = 0;
        for (Cluster cluster : clusters) {
            if (cull && !camera.frustum.boundsInFrustum(cluster.bounds())) continue;
            BoundingBox box = cluster.bounds();
            float distance2 = Vector3.dst2(camera.position.x, 0, camera.position.z, box.getCenterX(), 0, box.getCenterZ());
            ModelCache batch = cull && distance2 <= lodDistance * lodDistance ? cluster.near() : cluster.far();
            batch.getRenderables(output, pool);
            visibleClusters++;
            visiblePlants += cluster.count();
        }
    }

    @Override
    public void close() {
        for (Cluster cluster : clusters) {
            cluster.near().dispose();
            if (cluster.far() != cluster.near()) cluster.far().dispose();
        }
    }
}
