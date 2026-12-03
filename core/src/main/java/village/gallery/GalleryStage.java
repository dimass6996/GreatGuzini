package village.gallery;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import net.mgsx.gltf.scene3d.scene.Scene;
import village.assets.AssetCatalog.Asset;
import village.assets.ModelLibrary;
import village.dev.FlyCamera;
import village.render.Daylight;

import java.util.ArrayList;
import java.util.List;

final class GalleryStage implements AutoCloseable {
    private final Daylight light;
    private final FlyCamera flyCamera;
    private final ModelLibrary library;
    private final List<Scene> models = new ArrayList<>();
    private final List<Scene> pedestals = new ArrayList<>();
    private final List<Vector3> roots = new ArrayList<>();
    private final Model pedestal;
    private final Model selectedPedestal;
    private final Scene floor;
    private List<Asset> assets = List.of();
    private float span;
    private float height;
    private float depth;
    private float stageScale;
    private int selected;

    GalleryStage(Daylight light, FlyCamera flyCamera, ModelLibrary library) {
        this.light = light;
        this.flyCamera = flyCamera;
        this.library = library;
        ModelBuilder builder = new ModelBuilder();
        long attributes = Usage.Position | Usage.Normal;
        Model ground = builder.createBox(1, 1, 1, Daylight.matte("bdb7a1"), attributes);
        floor = new Scene(ground);
        pedestal = builder.createCylinder(1, 1, 1, 64, Daylight.matte("d9d4bf"), attributes);
        selectedPedestal = builder.createCylinder(1, 1, 1, 64, Daylight.matte("a8a980"), attributes);
        light.renderer().addScene(floor);
    }

    void display(List<Asset> nextAssets) {
        models.forEach(light.renderer()::removeScene);
        pedestals.forEach(light.renderer()::removeScene);
        models.clear();
        pedestals.clear();
        roots.clear();
        assets = nextAssets;
        height = 0;
        depth = 0;
        for (Asset asset : assets) {
            height = Math.max(height, asset.height());
            depth = Math.max(depth, asset.depth());
        }
        stageScale = Math.max(height * 0.6f, depth);
        float gap = stageScale * 0.28f;
        span = -gap;
        for (Asset asset : assets) {
            span += columnWidth(asset) + gap;
        }
        float x = -span / 2f;
        for (Asset asset : assets) {
            Scene scene = library.scene(asset.model());
            float width = columnWidth(asset);
            // Pedestals sink into the floor so that their upper surface is exactly Y=0.
            Vector3 position = new Vector3(x + width / 2f, 0, 0);
            roots.add(position);
            scene.modelInstance.transform.setToTranslation(position);
            models.add(scene);
            light.renderer().addScene(scene);
            x += width + gap;
        }

        float floorExtent = Math.max(span, stageScale) * 12;
        floor.modelInstance.transform.setToTranslation(0, -stageScale * 0.27f, 0)
            .scale(floorExtent, stageScale * 0.18f, floorExtent);
        float shadowExtent = Math.max(span + depth, height * 2.4f);
        light.sun().setViewport(shadowExtent, shadowExtent, 0.1f, 3 * shadowExtent);
        light.sun().setCenter(0, height * 0.35f, 0);
        select(0);
        overview();
    }

    private float columnWidth(Asset asset) {
        return Math.max(asset.width() * 1.25f, stageScale * 0.45f);
    }

    void select(int index) {
        selected = Math.floorMod(index, assets.size());
        pedestals.forEach(light.renderer()::removeScene);
        pedestals.clear();
        for (int i = 0; i < roots.size(); i++) {
            Vector3 root = roots.get(i);
            Asset asset = assets.get(i);
            Scene support = new Scene(i == selected ? selectedPedestal : pedestal);
            float slabHeight = stageScale * 0.18f;
            float slabDepth = Math.max(asset.depth() * 1.22f, stageScale * 0.44f);
            support.modelInstance.transform.setToTranslation(root.x, -slabHeight * 0.5f, root.z)
                .scale(columnWidth(asset), slabHeight, slabDepth);
            pedestals.add(support);
            light.renderer().addScene(support);
        }
    }

    void overview() {
        float distance = Math.max(span * 0.8f, height * 1.42f) + depth * 0.51f;
        float aspect = (float) Gdx.graphics.getWidth() / Math.max(1, Gdx.graphics.getHeight());
        distance *= 1.10f * Math.max(1f, 1.55f / aspect);
        flyCamera.view(new Vector3(span * 0.16f, height * 0.55f + distance * 0.23f, distance),
            new Vector3(0, height * 0.41f, 0), Math.max(1.3f, stageScale * 0.8f));
    }

    void focus() {
        Asset asset = assets.get(selected);
        Vector3 position = roots.get(selected);
        float scale = Math.max(asset.height(), Math.max(asset.depth(), asset.width()));
        flyCamera.view(new Vector3(position).add(scale * 0.93f, asset.height() * 0.58f + scale * 0.17f, scale * 1.30f),
            new Vector3(position).add(0, asset.height() * 0.44f, 0), Math.max(1, scale * 0.42f));
    }

    void frameDetail(Camera camera) {
        Asset asset = inspectedAsset();
        float distance = Math.max(asset.height() * 1.65f, Math.max(asset.width(), asset.depth()) * 1.30f);
        Vector3 target = new Vector3(0, asset.height() * 0.47f, 0);
        Vector3 eyeOffset = new Vector3(0.52f, 0.36f, 1f);
        Vector3 screenPoint = new Vector3();
        for (int attempt = 0; attempt < 4; attempt++) {
            flyCamera.view(new Vector3(target).mulAdd(eyeOffset, distance), target, Math.max(1, distance * 0.4f));
            float coverage = 0;
            for (int signs = 0; signs < 8; signs++) {
                camera.project(screenPoint.set(
                    (signs & 1) == 0 ? -asset.width() / 2 : asset.width() / 2,
                    (signs & 2) == 0 ? 0 : asset.height(),
                    (signs & 4) == 0 ? -asset.depth() / 2 : asset.depth() / 2));
                coverage = Math.max(coverage, Math.abs(screenPoint.x / camera.viewportWidth - 0.5f) / 0.45f);
                coverage = Math.max(coverage, Math.abs(screenPoint.y / camera.viewportHeight - 0.5f) / 0.295f);
            }
            if (coverage <= 1.0f) return;
            distance *= coverage * 1.025f;
        }
    }

    void verifyGeometry(int level) {
        Asset asset = inspectedAsset();
        var instance = models.get(selected).modelInstance;
        BoundingBox bounds = instance.calculateBoundingBox(new BoundingBox());
        int triangles = 0;
        for (var part : instance.model.meshParts) triangles += part.size / 3;
        if (!bounds.isValid() || triangles != asset.levelTriangles().get(level)) {
            throw new IllegalStateException("GLB geometry disagrees with catalog for " + asset.levels().get(level));
        }
        if (level == 0 && (Math.abs(bounds.min.y) > 0.002f
                || Math.abs(bounds.getWidth() - asset.width()) > 0.002f
                || Math.abs(bounds.getHeight() - asset.height()) > 0.002f
                || Math.abs(bounds.getDepth() - asset.depth()) > 0.002f)) {
            throw new IllegalStateException("GLB metre bounds disagree with catalog for " + asset.id());
        }
    }

    void lod(int level) {
        Asset asset = inspectedAsset();
        Scene scene = library.scene(asset.levels().get(level));
        scene.modelInstance.transform.setToTranslation(roots.get(selected));
        light.renderer().removeScene(models.set(selected, scene));
        light.renderer().addScene(scene);
    }

    int visibleModels(Camera camera) {
        int visible = 0;
        var dimensions = new Vector3();
        var center = new Vector3();
        for (int i = 0; i < models.size(); i++) {
            Asset asset = assets.get(i);
            Vector3 root = roots.get(i);
            dimensions.set(asset.width() / 2, asset.height() / 2, asset.depth() / 2);
            center.set(root.x, dimensions.y, root.z);
            if (camera.frustum.boundsInFrustum(center.x, center.y, center.z, dimensions.x, dimensions.y, dimensions.z)) visible++;
        }
        return visible;
    }

    int selected() { return selected; }
    Asset inspectedAsset() { return assets.get(selected); }

    @Override
    public void close() {
        floor.modelInstance.model.dispose();
        pedestal.dispose();
        selectedPedestal.dispose();
    }
}
