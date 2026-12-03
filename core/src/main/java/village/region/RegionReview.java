package village.region;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.ScreenUtils;
import net.mgsx.gltf.scene3d.attributes.FogAttribute;
import village.assets.AssetCatalog;
import village.assets.ModelLibrary;
import village.dev.FlyCamera;
import village.dev.FrameCapture;
import village.dev.FrameMetrics;
import village.nature.NatureQuality;
import village.render.Daylight;
import village.render.SkyBackdrop;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

public final class RegionReview extends ApplicationAdapter {
    private static final int WARMUP = 60;
    private static final int SAMPLES = 180;
    private static final float SHADOW_SIZE = 430;
    private final Path models;
    private final Path capture;
    private final String initialView;
    private final NatureQuality quality;
    private final boolean tourCapture;
    private final boolean forestStudy;
    private final String cliffPreset;
    private final boolean cliffBaseline;
    private final boolean geologyReview;
    private final boolean geologyBaseline;
    private final boolean terrainReview;
    private final String artMode;
    private boolean vegetationVisible;
    private RegionBatch groundSurfaces;
    private RegionBatch undergrowth;
    private LandscapeRender terrainRenderer;
    private GrassRenderer grass;
    private RegionBatch artProps;
    private RegionWater waterRenderer;
    private float waterTime;
    private final Vector3 position = new Vector3();
    private final Vector3 target = new Vector3();
    private final Vector3 shadowCenter = new Vector3();
    private PerspectiveCamera perspective;
    private OrthographicCamera overhead;
    private Camera camera;
    private FlyCamera fly;
    private RegionOverlay overlay;
    private Daylight light;
    private SkyBackdrop sky;
    private ModelLibrary library;
    private RegionBatch batches;
    private RegionBatch scaleLineup;
    private ForestRenderer forest;
    private RegionDesign design;
    private RegionGround ground;
    private ForestPlan forestPlan;
    private List<CliffStudy> cliffs = List.of();
    private CliffDebug cliffDebug;
    private int cliffDebugMode;
    private FlyCamera.EyeSurface eyeSurface;
    private FrameMetrics frames;
    private List<RegionTour> tours;
    private List<RegionDesign.View> views;
    private List<RegionDesign.Point> walk = List.of();
    private int walkStep;
    private int view, tour = -1, frame;
    private boolean shadowDirty = true;
    private boolean showOverlay = true;
    private float tourDistance;

    public RegionReview(Path models, Path capture, String initialView, NatureQuality quality, boolean tourCapture,
                        boolean forestStudy, String cliffPreset, boolean cliffBaseline, boolean debugCliff,
                        boolean geologyReview, boolean geologyBaseline, boolean geologyDebug,
                        boolean terrainReview, boolean bareTerrain, String artMode) {
        this.models = models;
        this.capture = capture;
        this.initialView = initialView;
        this.quality = quality;
        this.tourCapture = tourCapture;
        this.forestStudy = forestStudy;
        this.cliffPreset = cliffPreset;
        this.cliffBaseline = cliffBaseline;
        this.geologyReview = geologyReview;
        this.geologyBaseline = geologyBaseline;
        this.terrainReview = terrainReview;
        this.artMode = artMode;
        vegetationVisible = !bareTerrain;
        cliffDebugMode = geologyDebug ? 3 : debugCliff ? 1 : 0;
    }

    @Override public void create() {
        design = RegionDesign.load();
        var network = new RegionNetwork(design);
        var artStudy = artMode == null ? null : EnvironmentArtDesign.load();
        var art = "art".equals(artMode) ? artStudy : null;
        ground = new RegionGround(design, network);
        perspective = new PerspectiveCamera(58, Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        perspective.near = 0.25f;
        perspective.far = 6200;
        overhead = new OrthographicCamera();
        overhead.near = 0.2f;
        overhead.far = 6200;
        camera = perspective;
        fly = new FlyCamera(perspective);
        batches = new RegionBatch();
        library = new ModelLibrary(models);
        var catalog = new AssetCatalog(Gdx.files.classpath("ASSET_CATALOG.json").readString("UTF-8"));
        var assets = new CliffAssets(catalog, library);
        boolean integrate = cliffPreset == null && !forestStudy && !geologyBaseline;
        var placement = integrate ? new NaturalPlacement(ground, CliffDefinition.placementPolicy()) : null;
        var existingTrees = integrate ? new ForestPlan(design, ground, network, catalog, false).trees : null;
        var cliffDefinition = cliffPreset == null ? null : CliffDefinition.loadStudy(cliffPreset);
        if (cliffDefinition != null && !cliffBaseline) {
            var form = CliffStudy.design(design, network, ground, cliffDefinition);
            ground.fitCliffTerrain(form.surface());
            cliffs = List.of(new CliffStudy(form, ground, assets, batches, quality.treeLodDistance(), null, null));
        }
        if (integrate) {
            groundSurfaces = new RegionBatch();
            cliffs = RegionGeology.build(design, network, ground, assets, batches, groundSurfaces, quality.treeLodDistance(), placement);
            terrainRenderer = new LandscapeRender(art);
            waterRenderer = new RegionWater(ground);
        }
        if (!cliffs.isEmpty()) cliffDebug = new CliffDebug(cliffs, placement);
        RegionMeshes.terrain(ground, integrate ? groundSurfaces : batches, integrate,
            art == null ? null : new ArtGround(art, design, ground));
        if (!integrate) RegionMeshes.water(design, network, batches);
        RegionMeshes.transport(network, ground, batches, art != null);
        RegionVolumes.buildings(design, ground, batches);
        if (integrate) {
            int replaced = RegionVolumes.supportedRocks(design, ground, network, catalog, assets, groundSurfaces, cliffs, placement);
            System.out.printf("Geology | %d authored rock placements replaced by continuous cliff mass%n", replaced);
        } else {
            RegionVolumes.cliffs(design, ground, catalog, library, batches, rock -> cliffs.stream().noneMatch(cliff -> cliff.replaces(rock)));
        }
        scaleLineup = new RegionBatch();
        ForestScale.build(ground, catalog, library, scaleLineup);
        var plan = new ForestPlan(design, ground, network, catalog, forestStudy,
            cliffs.stream().flatMap(cliff -> cliff.grove().stream()).toList(), existingTrees);
        if (integrate && (terrainReview || geologyReview) && capture != null) plan.auditSupport();
        forestPlan = plan;
        eyeSurface = new FlyCamera.EyeSurface() {
            @Override public float height(float x, float z) { return ground.walkHeight(x, z); }
            @Override public boolean canEnter(float x, float z) { return plan.walkable(x, z); }
            @Override public boolean canTraverse(float x, float z, float toX, float toZ) {
                return canEnter(toX, toZ) && ground.canTraverseRock(x, z, toX, toZ);
            }
        };
        undergrowth = new RegionBatch();
        RegionVolumes.studyFloor(plan, ground, catalog, library, undergrowth, placement, assets);
        if (placement != null) {
            RegionVolumes.shelfPlants(cliffs, ground, plan, assets, placement, undergrowth);
        }
        if (art != null) {
            var habitat = new ArtHabitat(design, ground, network, plan);
            var dressing = new NatureDressing(habitat, ground, placement, assets).grow(art);
            artProps = dressing.batches();
            waterRenderer.dress(dressing.wakeRocks());
            grass = new GrassRenderer(GrassGenerator.grow(art, habitat), art, catalog, quality.treeLodDistance());
        }
        if (placement != null) placement.print();
        light = new Daylight(camera, quality.shadowResolution(), SHADOW_SIZE);
        light.renderer().getRenderableProviders().add(batches);
        if (art != null) {
            light.environmentArt();
            if (vegetationVisible) light.renderer().getRenderableProviders().add(artProps);
        }
        if (vegetationVisible) light.renderer().getRenderableProviders().add(undergrowth);
        sky = new SkyBackdrop();
        forest = new ForestRenderer(plan, catalog, library, quality.treeLodDistance(), art != null);
        overlay = new RegionOverlay();
        frames = new FrameMetrics(SAMPLES);
        tours = design.tours().stream().map(t -> new RegionTour(t, network)).toList();
        views = artStudy != null ? artStudy.views() : terrainReview ? TerrainGenerator.views() : geologyReview ? CliffDefinition.regionViews() : cliffDefinition != null ? cliffDefinition.views()
            : forestStudy ? design.views().stream().filter(v -> v.id().startsWith("forest-study-")).toList() : design.views();
        resize(Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        if (tourCapture && forestStudy) startWalk();
        else if (tourCapture) startTour(0);
        else if (initialView != null) goTo(findView(initialView));
        else if (capture == null && geologyReview) goTo(findView("geology-valley"));
        else goTo(capture == null && artMode == null && !terrainReview && !forestStudy && cliffDefinition == null ? 1 : 0);
        System.out.printf("Region review | %s | %.0f × %.0f m | %d trees | %d tiles | %dx%d | MSAA %d%n",
            Gdx.graphics.getGLVersion().getRendererString(), design.width(), design.depth(), plan.trees.size(),
            batches.tileCount() + undergrowth.tileCount() + (groundSurfaces == null ? 0 : groundSurfaces.tileCount()), Gdx.graphics.getBackBufferWidth(), Gdx.graphics.getBackBufferHeight(),
            Gdx.graphics.getBufferFormat().samples);
        System.out.printf(Locale.ROOT, "Forest | %d chunks | sample core crown footprint %.1f%% | height %.1f–%.1f m%n", forest.chunks(),
            plan.studyCanopy(0).covered() * 100, plan.trees.stream().mapToDouble(ForestPlan.Plant::height).min().orElse(0),
            plan.trees.stream().mapToDouble(ForestPlan.Plant::height).max().orElse(0));
    }

    private int findView(String name) {
        for (int i = 0; i < views.size(); i++) if (views.get(i).id().equals(name)) return i;
        throw new IllegalArgumentException("Unknown region view " + name);
    }

    @Override public void resize(int w, int h) {
        if (w <= 0 || h <= 0 || perspective == null) return;
        perspective.viewportWidth = w;
        perspective.viewportHeight = h;
        perspective.update();
        float aspect = (float) w / h;
        overhead.viewportHeight = Math.max(design.depth() * 1.18f, (design.width() + 160) / aspect);
        overhead.viewportWidth = overhead.viewportHeight * aspect;
        overhead.update();
        overlay.resize(w, h);
    }

    private void goTo(int index) {
        view = Math.floorMod(index, views.size());
        tour = -1;
        var shot = views.get(view);
        var p = shot.position();
        var a = shot.target();
        if (shot.mode().equals("map")) {
            fly.releaseLook();
            overhead.position.set(p.x(), p.y(), p.z());
            overhead.direction.set(0, -1, 0);
            overhead.up.set(0, 0, -1);
            overhead.update();
            camera = overhead;
        } else {
            boolean eye = shot.mode().equals("eye");
            perspective.near = eye ? 0.25f : 4.5f;
            if (eye) placeEye(p.x(), p.z());
            else {
                position.set(p.x(), p.y(), p.z());
                while (!forestPlan.cameraClear(position.x, position.y, position.z, 0.32f)) position.y += 1;
            }
            fly.view(position, target.set(a.x(), a.y(), a.z()), eye ? 6f : 38f);
            if (eye) fly.toggleEyeLevel(position.y - 1.65f);
            camera = perspective;
        }
        resetShot();
    }

    private void placeEye(float x, float z) {
        var clear = ForestWalk.nearby(forestPlan, x, z, 12, 0.45f);
        if (clear == null) throw new IllegalStateException("No walkable eye position near " + x + ", " + z);
        position.set(clear.x(), ground.walkHeight(clear.x(), clear.z()) + 1.65f, clear.z());
    }

    private void startTour(int index) {
        fly.releaseLook();
        tour = index;
        tourDistance = tours.get(tour).design.water() ? 4 : 0;
        camera = perspective;
        perspective.near = tours.get(tour).design.water() ? 1f : 0.25f;
        routeFrame();
        resetShot();
    }

    private void startWalk() {
        walk = ForestWalk.path(forestPlan);
        if (walk.size() < 2) throw new IllegalStateException("The forest walk could not be routed");
        var first = walk.getFirst();
        position.set(first.x(), ground.walkHeight(first.x(), first.z()) + 1.65f, first.z());
        perspective.near = 0.25f;
        walkFrame(0);
        resetShot();
    }

    private void walkFrame(int step) {
        while (walkStep < step) {
            var next = walk.get(++walkStep);
            fly.walkBy(next.x() - perspective.position.x, next.z() - perspective.position.z, eyeSurface);
            if (Math.abs(perspective.position.x - next.x()) > .03f || Math.abs(perspective.position.z - next.z()) > .03f) {
                throw new IllegalStateException("Eye controller could not reach forest walk point " + next);
            }
        }
        if (walkStep > 0) {
            var p = perspective.position;
            position.set(p.x, ground.walkHeight(p.x, p.z) + 1.65f, p.z);
        }
        var look = walk.get(Math.min(walk.size() - 1, walkStep + 7));
        if (walkStep < walk.size() - 1) target.set(look.x(), ground.walkHeight(look.x(), look.z()) + 1.65f, look.z());
        else target.set(position).add(perspective.direction);
        fly.view(position, target, 4);
        fly.toggleEyeLevel(position.y - 1.65f);
    }

    private void resetShot() {
        frame = 0;
        waterTime = 0;
        frames.reset();
        shadowDirty = true;
        light.renderer().setCamera(camera);
        light.renderer().getRenderableProviders().removeValue(scaleLineup, true);
        if (tour < 0 && views.get(view).id().equals("forest-study-scale")) {
            light.renderer().getRenderableProviders().add(scaleLineup);
        }
        if (camera == overhead) {
            light.renderer().environment.remove(ColorAttribute.Fog | FogAttribute.FogEquation);
        } else {
            light.renderer().environment.set(new ColorAttribute(ColorAttribute.Fog, Color.valueOf("c8dde0")));
            light.renderer().environment.set(FogAttribute.createFog(1040, 4280, 1.12f));
        }
    }

    private void routeFrame() {
        tours.get(tour).frame(tourDistance, position, target);
        fly.view(position, target, 11);
    }

    private void input(float seconds) {
        Input input = Gdx.input;
        if (input.isKeyJustPressed(Input.Keys.ESCAPE)) Gdx.app.exit();
        if (input.isKeyJustPressed(Input.Keys.V)) {
            vegetationVisible = !vegetationVisible;
            var providers = light.renderer().getRenderableProviders();
            if (vegetationVisible) {
                providers.add(undergrowth);
                if (artProps != null) providers.add(artProps);
            } else {
                providers.removeValue(undergrowth, true);
                if (artProps != null) providers.removeValue(artProps, true);
            }
            shadowDirty = true;
        }
        if (input.isKeyJustPressed(Input.Keys.F3)) showOverlay = !showOverlay;
        if (cliffDebug != null && input.isKeyJustPressed(Input.Keys.F4)) cliffDebugMode = (cliffDebugMode + 1) % cliffDebug.modes();
        if (input.isKeyJustPressed(Input.Keys.TAB)) goTo(view + (input.isKeyPressed(Input.Keys.SHIFT_LEFT) ? -1 : 1));
        if (artMode == null && input.isKeyJustPressed(Input.Keys.M)) {
            goTo(terrainReview ? findView(camera == overhead ? "terrain-river-valley" : "terrain-map")
                : geologyReview ? findView(camera == overhead ? "geology-valley" : "regional-cliffs-map")
                : camera == overhead ? 1 : 0);
        }
        for (int i = 0; i < tours.size(); i++) {
            if (input.isKeyJustPressed(Input.Keys.NUM_1 + i)) startTour(i);
        }
        if (input.isKeyJustPressed(Input.Keys.G)) {
            if (camera == overhead) goTo(1);
            tour = -1;
            if (!fly.eyeLevel()) {
                var clear = ForestWalk.nearby(forestPlan, camera.position.x, camera.position.z, 12, 0.45f);
                if (clear == null) return;
                camera.position.set(clear.x(), ground.walkHeight(clear.x(), clear.z()) + 1.65f, clear.z());
            }
            fly.toggleEyeLevel(ground.walkHeight(camera.position.x, camera.position.z));
            perspective.near = fly.eyeLevel() ? 0.25f : 0.85f;
        }
        if (tour >= 0) {
            var route = tours.get(tour);
            if (input.isKeyJustPressed(Input.Keys.SPACE) || input.isKeyPressed(Input.Keys.W)) tour = -1;
            else tourDistance = Math.min(tourDistance + seconds * route.design.speed(), route.length());
            if (tour >= 0) routeFrame();
        } else if (camera == perspective) {
            fly.update(seconds, eyeSurface);
        }
    }

    @Override public void render() {
        frames.startFrame();
        forest.startFrame();
        float seconds = Gdx.graphics.getDeltaTime();
        if (capture == null) input(Math.min(seconds, 0.05f));
        waterTime += capture == null ? seconds : 1f / 60;
        if (!walk.isEmpty() && frame > WARMUP) {
            walkFrame(Math.min(walk.size() - 1, (frame - WARMUP) * (walk.size() - 1) / (SAMPLES - 1)));
        } else if (tourCapture && frame > WARMUP) {
            tourDistance = tours.get(tour).length() * Math.min(0.998f, (float) (frame - WARMUP) / SAMPLES);
            routeFrame();
        }
        light.renderer().update(seconds);
        if (camera == overhead) {
            if (shadowDirty) {
                var sun = light.sun();
                sun.begin();
                sun.end();
                // Keep the PBR shadow sampler bound to a cleared map in the top-down view.
                // A constant coordinate avoids projecting the edges of a local shadow map onto the region.
                sun.getProjViewTrans().setToScaling(0, 0, 0);
                light.renderer().environment.shadowMap = sun;
                shadowDirty = false;
            }
        } else {
            updateShadows();
        }
        ScreenUtils.clear(0.78f, 0.85f, 0.86f, 1, true);
        if (camera != overhead) sky.render(camera, light.sun().direction);
        batches.view(camera);
        scaleLineup.view(camera);
        undergrowth.view(camera);
        if (artProps != null) artProps.view(camera);
        if (groundSurfaces != null) terrainRenderer.render(groundSurfaces, camera, light.sun(), camera != overhead);
        light.renderer().renderColors();
        if (vegetationVisible) forest.render(camera, light.sun(), camera != overhead);
        if (vegetationVisible && grass != null) grass.render(camera, light.sun(), waterTime);
        if (waterRenderer != null) waterRenderer.render(camera, light.sun(), waterTime, camera != overhead);
        if (cliffDebugMode > 0) cliffDebug.render(camera, cliffDebugMode);
        if (showOverlay) {
            String name = !walk.isEmpty() ? "forest walk" : tour >= 0 ? tours.get(tour).design.id() + " route" : views.get(view).id();
            String mode = camera == overhead ? "NORTH-UP" : fly.eyeLevel() ? "EYE LEVEL" : tour >= 0 ? "ROUTE" : "FREE CAMERA";
            overlay.render(design, ground, camera, camera == overhead, name, mode,
                tour >= 0 ? tourDistance / tours.get(tour).length() : -1f,
                frames.drawCalls(), batches.visibleTiles() + (groundSurfaces == null ? 0 : groundSurfaces.visibleTiles()), capture != null, cliffPreset, cliffDebugMode, geologyReview,
                geologyBaseline, terrainReview, vegetationVisible, artMode, cliffDebugMode == 3 ? cliffDebug.supportReadout(camera) : null);
        }
        if (capture != null && ++frame > WARMUP) {
            boolean done = frames.addFrame(seconds * 1000d);
            if (tourCapture && (frame - WARMUP) == SAMPLES / 2) {
                FrameCapture.save(capture.resolve(walk.isEmpty() ? "route-" + tours.get(tour).design.id() + ".png"
                    : "route-forest-walk.png"));
            }
            if (done) finishCapture();
        }
        if (capture == null && Gdx.input.isKeyJustPressed(Input.Keys.F12)) {
            FrameCapture.save(Path.of("game/captures/region", "region-" + Instant.now().toEpochMilli() + ".png"));
        }
    }

    private void updateShadows() {
        if (!shadowDirty && Vector3.dst2(shadowCenter.x, 0, shadowCenter.z, camera.position.x, 0, camera.position.z) < 12100) return;
        light.sun().setCenter(camera.position.x, ground.height(camera.position.x, camera.position.z) + 20, camera.position.z);
        batches.shadowAt(camera, SHADOW_SIZE);
        scaleLineup.shadowAt(camera, SHADOW_SIZE);
        undergrowth.shadowAt(camera, SHADOW_SIZE);
        if (artProps != null) artProps.shadowAt(camera, SHADOW_SIZE);
        var providers = light.renderer().getRenderableProviders();
        if (groundSurfaces != null) {
            groundSurfaces.shadowAt(camera, SHADOW_SIZE);
            providers.add(groundSurfaces);
        }
        try {
            light.renderer().renderShadows();
        } finally {
            if (groundSurfaces != null) providers.removeValue(groundSurfaces, true);
        }
        if (vegetationVisible) forest.shadows(light.sun());
        shadowCenter.set(camera.position);
        shadowDirty = false;
    }

    private void finishCapture() {
        if (!walk.isEmpty()) {
            var stats = frames.summary();
            System.out.printf(Locale.ROOT, "route-forest-walk | %d/%d steps | mean %.2f ms | p95 %.2f ms | %d–%d GL draws%n",
                walkStep, walk.size() - 1, stats.meanMs(), stats.p95Ms(), stats.minimumDraws(), stats.maximumDraws());
            Gdx.app.exit();
            return;
        }
        String name = tourCapture ? "route-" + tours.get(tour).design.id() : "region-" + views.get(view).id();
        if (!tourCapture) FrameCapture.save(capture.resolve(name + ".png"));
        var summary = frames.summary();
        System.out.printf(Locale.ROOT, "%s | mean %.2f ms | p95 %.2f ms | %d–%d GL draws%n", name,
            summary.meanMs(), summary.p95Ms(), summary.minimumDraws(), summary.maximumDraws());
        if (artMode != null) {
            int plants = vegetationVisible ? forest.visibleTrees() + undergrowth.visibleInstances()
                + (artProps == null ? 0 : artProps.visibleInstances()) + (grass == null ? 0 : grass.visible()) : 0;
            long vertices = frames.submittedVertices() + forest.extraIndices()
                + (vegetationVisible && grass != null ? grass.extraIndices() : 0);
            long triangles = camera == overhead ? vertices / 3 : (vertices - 4) / 3 + 2;
            System.out.printf(Locale.ROOT, "Art metrics %s | %.1f FPS | %d visible instances | %d submitted triangles%n",
                name, 1000 / summary.meanMs(), plants, triangles);
        }
        if (tourCapture) {
            if (tour + 1 >= tours.size()) Gdx.app.exit(); else startTour(tour + 1);
        } else if (initialView != null || view + 1 >= views.size()) {
            Gdx.app.exit();
        } else {
            goTo(view + 1);
        }
    }

    @Override public void pause() {
        fly.releaseLook();
    }

    @Override public void dispose() {
        frames.close();
        sky.close();
        light.close();
        overlay.close();
        forest.close();
        if (cliffDebug != null) cliffDebug.close();
        scaleLineup.close();
        batches.close();
        undergrowth.close();
        if (grass != null) grass.close();
        if (artProps != null) artProps.close();
        if (groundSurfaces != null) {
            groundSurfaces.close();
            terrainRenderer.close();
            waterRenderer.close();
        }
        library.close();
    }
}
