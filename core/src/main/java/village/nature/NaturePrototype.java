package village.nature;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.ScreenUtils;
import net.mgsx.gltf.scene3d.attributes.FogAttribute;
import net.mgsx.gltf.scene3d.scene.Scene;
import village.assets.AssetCatalog;
import village.assets.ModelLibrary;
import village.dev.FlyCamera;
import village.dev.FrameCapture;
import village.dev.FrameMetrics;
import village.render.Daylight;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

public final class NaturePrototype extends ApplicationAdapter {
    private static final int WARMUP = 60;
    private static final int SAMPLES = 180;
    private final Path models;
    private final Path captures;
    private final String startView;
    private final NatureQuality quality;
    private PerspectiveCamera camera;
    private FlyCamera fly;
    private ModelLibrary library;
    private Daylight light;
    private FrameMetrics frames;
    private ValleyEffects effects;
    private ValleyVegetation vegetation;
    private GroundSurface ground;
    private Model landscape;
    private Model horizon;
    private List<ValleyDesign.View> views;
    private int view;
    private boolean singleView;
    private int frame;
    private boolean shadowsDirty = true;
    private boolean coolLight;
    private boolean showRiver = true;
    private boolean showPlants = true;
    private float elapsed;
    private float updateTitle;

    public NaturePrototype(Path models, Path captures, String startView, NatureQuality quality) {
        this.models = models;
        this.captures = captures;
        this.startView = startView;
        this.quality = quality;
    }

    @Override
    public void create() {
        camera = new PerspectiveCamera(55, Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        camera.near = 0.15f;
        camera.far = 1100;
        fly = new FlyCamera(camera);
        library = new ModelLibrary(models);
        light = new Daylight(camera, quality.shadowResolution(), quality.shadowExtent());
        light.sun().setCenter(-4, 15, -12);
        light.renderer().environment.set(new ColorAttribute(ColorAttribute.Fog, Color.valueOf("b8d1d4")));
        light.renderer().environment.set(FogAttribute.createFog(140, 850, 1.05f));
        var catalog = new AssetCatalog(Gdx.files.classpath("ASSET_CATALOG.json").readString("UTF-8"));
        var design = ValleyDesign.parse(Gdx.files.classpath("nature/valley.json").readString("UTF-8"));
        ground = new GroundSurface(design);
        landscape = LandscapeMesh.ground(ground);
        horizon = LandscapeMesh.horizon(design);
        light.renderer().addScene(new Scene(landscape));
        light.renderer().addScene(new Scene(horizon));
        for (ValleyDesign.Placement placement : design.placements()) {
            var asset = catalog.asset(placement.asset());
            var scene = library.scene(asset.model());
            float base = ground.height(placement.x(), placement.z());
            var transform = scene.modelInstance.transform;
            if (placement.asset().startsWith("cliff")) {
                base = cliffBase(placement, asset);
            } else if (placement.asset().equals("footbridge")) {
                base = design.river().sample(placement.x(), placement.z()).height() + 0.92f;
            }
            transform.setToTranslation(placement.x(), base + placement.yOffset(), placement.z())
                .rotate(Vector3.Y, placement.yaw()).scale(placement.sx(), placement.sy(), placement.sz());
            light.renderer().addScene(scene);
        }
        vegetation = new ValleyVegetation(design, ground, catalog, library, camera, quality.treeLodDistance());
        light.renderer().getRenderableProviders().add(vegetation);
        effects = new ValleyEffects(design.river(), ground);
        frames = new FrameMetrics(SAMPLES);
        views = design.views();
        int start = 0;
        if (startView != null) {
            singleView = true;
            while (start < views.size() && !views.get(start).name().equals(startView)) start++;
            if (start == views.size()) throw new IllegalArgumentException("Unknown Nature view " + startView);
        }
        goTo(start);
        System.out.printf("Nature Prototype | %s | %dx%d | %d plant chunks | MSAA %d%n",
            Gdx.graphics.getGLVersion().getRendererString(), Gdx.graphics.getBackBufferWidth(),
            Gdx.graphics.getBackBufferHeight(), vegetation.clusters(), quality.msaa());
    }

    private float cliffBase(ValleyDesign.Placement placement, AssetCatalog.Asset asset) {
        float base = ground.height(placement.x(), placement.z());
        var point = new Vector3();
        for (int direction = 0; direction < 12; direction++) {
            double angle = direction * Math.PI / 6;
            point.set((float) Math.cos(angle) * asset.width() * placement.sx() * 0.41f, 0,
                (float) Math.sin(angle) * asset.depth() * placement.sz() * 0.41f)
                .rotate(Vector3.Y, placement.yaw());
            base = Math.min(base, ground.height(placement.x() + point.x, placement.z() + point.z));
        }
        return base;
    }

    private void goTo(int index) {
        view = Math.floorMod(index, views.size());
        var shot = views.get(view);
        Vector3 position = new Vector3(shot.position());
        if (shot.eye()) position.y = ground.height(position.x, position.z) + 1.65f;
        fly.view(position, shot.target(), shot.eye() ? 4.5f : 20f);
        if (shot.eye()) fly.toggleEyeLevel(ground.height(position.x, position.z));
        frame = 0;
        frames.reset();
    }

    @Override
    public void resize(int width, int height) {
        if (width <= 0 || height <= 0) return;
        camera.viewportWidth = width;
        camera.viewportHeight = height;
        camera.update();
    }

    private void input(float seconds) {
        Input input = Gdx.input;
        if (input.isKeyJustPressed(Input.Keys.TAB)) goTo(view + (input.isKeyPressed(Input.Keys.SHIFT_LEFT) ? -1 : 1));
        if (input.isKeyJustPressed(Input.Keys.HOME)) goTo(0);
        if (input.isKeyJustPressed(Input.Keys.G)) fly.toggleEyeLevel(ground.height(camera.position.x, camera.position.z));
        if (input.isKeyJustPressed(Input.Keys.L)) {
            coolLight = !coolLight;
            light.preset(coolLight);
            shadowsDirty = true;
        }
        if (input.isKeyJustPressed(Input.Keys.V)) {
            showPlants = !showPlants;
            var providers = light.renderer().getRenderableProviders();
            if (showPlants) providers.add(vegetation);
            else providers.removeValue(vegetation, true);
            shadowsDirty = true;
        }
        if (input.isKeyJustPressed(Input.Keys.R)) showRiver = !showRiver;
        if (input.isKeyJustPressed(Input.Keys.ESCAPE)) Gdx.app.exit();
        fly.update(seconds);
        if (fly.eyeLevel()) {
            fly.ground(ground.height(camera.position.x, camera.position.z));
        }
    }

    @Override
    public void render() {
        frames.startFrame();
        float seconds = Gdx.graphics.getDeltaTime();
        elapsed += Math.min(seconds, 0.05f);
        if (captures == null) input(seconds);
        light.renderer().update(seconds);
        if (shadowsDirty) {
            vegetation.cull(false);
            light.renderer().renderShadows();
            vegetation.cull(true);
            shadowsDirty = false;
        }
        ScreenUtils.clear(0.7f, 0.8f, 0.84f, 1, true);
        effects.sky(camera, light.sun().direction);
        light.renderer().renderColors();
        if (showRiver) effects.river(camera, light.sun().direction, captures == null ? elapsed : 4.25f);

        if (captures != null && ++frame > WARMUP && frames.addFrame(seconds * 1000d)) {
            var file = captures.resolve("nature-" + views.get(view).name() + ".png");
            FrameCapture.save(file);
            FrameMetrics.Sample sample = frames.summary();
            System.out.printf(Locale.ROOT, "%s | mean %.2f ms | p95 %.2f ms | %d–%d GL draws | %d visible plant chunks%n",
                file, sample.meanMs(), sample.p95Ms(), sample.minimumDraws(), sample.maximumDraws(),
                vegetation.visibleClusters());
            if (singleView || view + 1 == views.size()) Gdx.app.exit();
            else goTo(view + 1);
        }
        if (captures == null) {
            updateTitle += seconds;
            if (updateTitle > 0.75f) {
                Gdx.graphics.setTitle(String.format(Locale.ROOT,
                    "VILLAGE | Nature Prototype / %s / C toggle look / %d FPS / %.1f ms / %d draws / %d plants in %d chunks",
                    views.get(view).name(), Gdx.graphics.getFramesPerSecond(), seconds * 1000,
                    frames.drawCalls(), showPlants ? vegetation.visiblePlants() : 0,
                    showPlants ? vegetation.visibleClusters() : 0));
                updateTitle = 0;
            }
            if (Gdx.input.isKeyJustPressed(Input.Keys.F12)) {
                FrameCapture.save(Path.of("game/captures/nature-" + Instant.now().toEpochMilli() + ".png"));
            }
        }
    }

    @Override
    public void pause() {
        fly.releaseLook();
    }

    @Override
    public void dispose() {
        frames.close();
        light.close();
        vegetation.close();
        effects.close();
        landscape.dispose();
        horizon.dispose();
        library.close();
    }
}
