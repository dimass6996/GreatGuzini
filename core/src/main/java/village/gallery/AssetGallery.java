package village.gallery;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.utils.ScreenUtils;
import village.assets.AssetCatalog;
import village.assets.ModelLibrary;
import village.dev.FlyCamera;
import village.dev.FrameCapture;
import village.dev.FrameMetrics;
import village.render.Daylight;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class AssetGallery extends ApplicationAdapter {
    private static final int WARMUP_FRAMES = 60;
    private static final int MEASURED_FRAMES = 180;
    private final Path models;
    private final Path captures;
    private final String startCategory;
    private final boolean detailCaptures;
    private PerspectiveCamera camera;
    private FlyCamera fly;
    private ModelLibrary library;
    private Daylight light;
    private GalleryStage stage;
    private GalleryOverlay overlay;
    private FrameMetrics frames;
    private AssetCatalog catalog;
    private List<String> categories;
    private List<Detail> details = List.of();
    private int detailIndex;
    private int category;
    private int lod;
    private int frame;
    private boolean coolLight;
    private boolean showOverlay = true;

    private record Detail(int category, AssetCatalog.Asset asset, int level) {}

    public AssetGallery(Path models, Path captures, String startCategory, boolean detailCaptures) {
        this.models = models;
        this.captures = captures;
        this.startCategory = startCategory;
        this.detailCaptures = detailCaptures;
    }

    @Override
    public void create() {
        catalog = new AssetCatalog(Gdx.files.classpath("ASSET_CATALOG.json").readString("UTF-8"));
        categories = catalog.categories();
        camera = new PerspectiveCamera(45, Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        camera.near = 0.03f;
        camera.far = 400;
        fly = new FlyCamera(camera);
        library = new ModelLibrary(models);
        light = new Daylight(camera, 2048, 50);
        stage = new GalleryStage(light, fly, library);
        overlay = new GalleryOverlay();
        overlay.resize(Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        frames = new FrameMetrics(MEASURED_FRAMES);
        int start = startCategory == null ? 0 : categories.indexOf(startCategory);
        if (start < 0) throw new IllegalArgumentException("Expected gallery category from " + categories);
        if (detailCaptures) {
            details = detailViews(start);
            showDetail();
        } else {
            category(start);
        }
        System.out.printf("Asset Gallery | %s | %s | %dx%d%n", Gdx.graphics.getGLVersion().getRendererString(),
            Gdx.graphics.getGLVersion().getDebugVersionString().replace('\n', ' '),
            Gdx.graphics.getBackBufferWidth(), Gdx.graphics.getBackBufferHeight());
    }

    private void category(int index) {
        category = Math.floorMod(index, categories.size());
        stage.display(catalog.inCategory(categories.get(category)));
        lod = 0;
        frame = 0;
        frames.reset();
    }

    private List<Detail> detailViews(int start) {
        List<Detail> shots = new ArrayList<>();
        int end = startCategory == null ? categories.size() : start + 1;
        for (int i = start; i < end; i++) {
            for (var asset : catalog.inCategory(categories.get(i))) {
                for (int level = 0; level < asset.levels().size(); level++) {
                    shots.add(new Detail(i, asset, level));
                }
            }
        }
        return List.copyOf(shots);
    }

    private void showDetail() {
        Detail detail = details.get(detailIndex);
        category = detail.category();
        stage.display(List.of(detail.asset()));
        lod = detail.level();
        if (lod != 0) stage.lod(lod);
        stage.verifyGeometry(lod);
        stage.frameDetail(camera);
        frame = 0;
        frames.reset();
    }

    @Override
    public void resize(int width, int height) {
        if (width <= 0 || height <= 0) return;
        camera.viewportWidth = width;
        camera.viewportHeight = height;
        camera.update();
        overlay.resize(width, height);
    }

    private void input() {
        Input input = Gdx.input;
        for (int i = 0; i < categories.size(); i++) {
            if (i < 9 && input.isKeyJustPressed(Input.Keys.NUM_1 + i)) category(i);
        }
        if (showOverlay && input.isButtonJustPressed(Input.Buttons.LEFT) && !input.isCursorCatched()) {
            int tab = overlay.clickedCategory(input.getX(), input.getY(), categories);
            if (tab >= 0) category(tab);
        }
        if (input.isKeyJustPressed(Input.Keys.TAB)) {
            stage.lod(0);
            lod = 0;
            int direction = input.isKeyPressed(Input.Keys.SHIFT_LEFT) ? -1 : 1;
            stage.select(stage.selected() + direction);
        }
        if (input.isKeyJustPressed(Input.Keys.ENTER)) stage.focus();
        if (input.isKeyJustPressed(Input.Keys.HOME)) stage.overview();
        if (input.isKeyJustPressed(Input.Keys.G)) fly.toggleEyeLevel(0);
        if (input.isKeyJustPressed(Input.Keys.L)) {
            coolLight = !coolLight;
            light.preset(coolLight);
        }
        if (input.isKeyJustPressed(Input.Keys.O)) {
            lod = (lod + 1) % stage.inspectedAsset().levels().size();
            stage.lod(lod);
        }
        if (input.isKeyJustPressed(Input.Keys.F3)) showOverlay = !showOverlay;
        if (input.isKeyJustPressed(Input.Keys.ESCAPE)) Gdx.app.exit();
        fly.update(Gdx.graphics.getDeltaTime());
    }

    @Override
    public void render() {
        frames.startFrame();
        if (captures == null) input();
        if (coolLight) ScreenUtils.clear(0.52f, 0.62f, 0.66f, 1, true);
        else ScreenUtils.clear(0.66f, 0.77f, 0.73f, 1, true);
        light.renderer().update(Gdx.graphics.getDeltaTime());
        light.renderer().render();
        int calls = frames.drawCalls();
        if (showOverlay) {
            String name = categories.get(category);
            var displayed = detailCaptures ? List.of(stage.inspectedAsset()) : catalog.inCategory(name);
            overlay.render(categories, category, displayed, stage.selected(), lod, coolLight,
                stage.visibleModels(camera), calls, captures != null, fly.eyeLevel());
        }

        if (captures != null && ++frame > WARMUP_FRAMES && frames.addFrame(Gdx.graphics.getDeltaTime() * 1000d)) {
            saveControlView();
        }
        if (captures == null && Gdx.input.isKeyJustPressed(Input.Keys.F12)) {
            FrameCapture.save(Path.of("game/captures/gallery-" + Instant.now().toEpochMilli() + ".png"));
        }
    }

    private void saveControlView() {
        String categorySlug = categories.get(category).toLowerCase(Locale.ROOT);
        String name = detailCaptures ? stage.inspectedAsset().id() + "-lod" + lod : "gallery-" + categorySlug;
        Path file = captures.resolve(name + ".png");
        FrameCapture.save(file);
        FrameMetrics.Sample sample = frames.summary();
        System.out.printf(Locale.ROOT, "%s | mean %.2f ms | p95 %.2f ms | %d–%d GL draws%n",
            file, sample.meanMs(), sample.p95Ms(), sample.minimumDraws(), sample.maximumDraws());
        if (detailCaptures) {
            if (++detailIndex == details.size()) Gdx.app.exit();
            else showDetail();
        } else if (category + 1 == categories.size()) {
            Gdx.app.exit();
        } else {
            category(category + 1);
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
        stage.close();
        overlay.close();
        library.close();
    }
}
