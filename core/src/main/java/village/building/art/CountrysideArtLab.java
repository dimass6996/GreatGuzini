package village.building.art;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Cubemap;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import net.mgsx.gltf.loaders.glb.GLBLoader;
import net.mgsx.gltf.scene3d.attributes.PBRCubemapAttribute;
import net.mgsx.gltf.scene3d.attributes.PBRFloatAttribute;
import net.mgsx.gltf.scene3d.scene.Scene;
import net.mgsx.gltf.scene3d.scene.SceneAsset;
import net.mgsx.gltf.scene3d.utils.IBLBuilder;
import village.building.core.BuildingStandard;
import village.building.core.CoreValidator;
import village.dev.FrameCapture;
import village.dev.FrameMetrics;
import village.render.Daylight;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class CountrysideArtLab extends ApplicationAdapter {
    private static final Color SKY = Color.valueOf("C9D8D5");
    private static final int WARMUP = 45;
    private static final int SAMPLES = 180;
    private static final List<Shot> SHOTS = List.of(
        new Shot("01-assembly",    8.6f, 3.9f, -6.5f, 3.25f, 1.65f, .9f),
        new Shot("02-window",      2.7f, 1.75f,-3.1f, 1.5f,1.58f, -.13f),
        new Shot("03-door",        5.9f, 1.65f,-3.8f, 4.5f,1.10f, -.03f),
        new Shot("04-inside",      1.05f, 1.66f, 4.65f, 3.25f,1.45f, .05f),
        new Shot("05-roof",        9.6f, 6.4f, -2.7f, 4.4f, 3.18f,1.36f),
        new Shot("06-half-joint",   3.4f, 1.25f, 6.6f, 5.0f, .18f,2.50f));
    private static final List<Shot> CLOSEUPS = List.of(
        new Shot("07-corner", 8.15f, 1.65f, -2.55f, 6.05f, 1.42f, -.06f),
        new Shot("08-ridge", 7.8f, 5.2f, -.75f, 4.37f, 3.78f, 1.38f),
        new Shot("09-floor", 1.05f, 1.47f, 2.95f, 2.10f, .22f, 1.05f));
    private final Path captures;
    private final boolean detailed;
    private final List<Shot> shots;
    private final Map<String, SceneAsset> assets = new LinkedHashMap<>();
    private final List<Scene> inserts = new ArrayList<>();
    private PerspectiveCamera camera;
    private Daylight light;
    private Model ground;
    private Cubemap skyReflection;
    private CountrysideSkin skin;
    private CountrysideSkin.Mesh artisticMesh;
    private CountrysideSkin.Mesh technicalMesh;
    private ModelInstance artisticInstance;
    private ModelInstance technicalInstance;
    private FrameMetrics frames;
    private int shotIndex;
    private int warmup;
    private int nativeTriangles;
    private int woodChoice = 1;
    private boolean art;

    private record Shot(String name, float x, float y, float z, float tx, float ty, float tz) {}

    public CountrysideArtLab(Path captures, boolean detailed) {
        this.captures = captures;
        this.detailed = detailed;
        var cameras = new ArrayList<>(SHOTS);
        if (detailed) {
            cameras.addAll(CLOSEUPS);
            cameras.add(SHOTS.getFirst());
            cameras.add(SHOTS.getFirst());
            cameras.add(SHOTS.getFirst());
        }
        shots = List.copyOf(cameras);
    }

    @Override public void create() {
        var standard = BuildingStandard.load();
        var plan = CountrysideStudy.plan(standard);
        var validation = new CoreValidator(standard, CountrysideStudy.GROUND).inspect(plan, false);
        validation.requireValid();

        camera = new PerspectiveCamera(49, Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        camera.near = .06f;
        camera.far = 85;
        aim();
        light = new Daylight(camera, 1536, 13);
        light.sun().set(new Color(1f, .90f, .75f, 1), -.42f, -.75f, .48f);
        light.sun().intensity = 1.95f;
        light.sun().updateColor();
        light.sun().setCenter(3, 1.5f, 1.4f);
        var environment = light.renderer().environment;
        environment.set(ColorAttribute.createAmbientLight(.69f, .68f, .65f, 1));
        if (detailed) environment.set(new PBRFloatAttribute(PBRFloatAttribute.ShadowBias,.00145f));
        IBLBuilder sky = IBLBuilder.createOutdoor(light.sun());
        sky.lights.clear();
        sky.renderSun = false;
        sky.nearSkyColor.set(Color.valueOf("C9D8D5"));
        sky.farSkyColor.set(Color.valueOf("AABCCA"));
        sky.nearGroundColor.set(Color.valueOf("A0957E"));
        sky.farGroundColor.set(Color.valueOf("797562"));
        try {
            skyReflection = sky.buildRadianceMap(6);
        } finally {
            sky.dispose();
        }
        environment.set(PBRCubemapAttribute.createSpecularEnv(skyReflection));
        frames = new FrameMetrics(SAMPLES);
        ground = new ModelBuilder().createBox(92, .1f, 92, Daylight.matte("9BA88F"), Usage.Position | Usage.Normal);
        var groundInstance = new ModelInstance(ground);
        groundInstance.transform.setTranslation(3, (float)CountrysideStudy.GROUND.height(0,0)-.05f, 1.5f);
        light.renderer().getRenderableProviders().add(groundInstance);

        skin = new CountrysideSkin();
        var wood = detailed ? skin.library().defaultWood() : null;
        artisticMesh = skin.build(standard, plan, validation.world(), true, CountrysideStudy.MODELS.keySet(), wood);
        technicalMesh = skin.build(standard, plan, validation.world(), false, Set.of());
        artisticInstance = new ModelInstance(artisticMesh.model());
        technicalInstance = new ModelInstance(technicalMesh.model());
        var catalog = CountrysideCatalog.load(detailed);
        for (var entry : CountrysideStudy.MODELS.entrySet()) {
            var model = catalog.get(entry.getValue());
            var mount = CountrysideCatalog.mount(model, plan.elements().get(entry.getKey()), validation.world());
            var asset = assets.computeIfAbsent(model.id(),
                key -> new GLBLoader().load(Gdx.files.classpath(CountrysideCatalog.RESOURCES + model.file())));
            Scene scene = new Scene(asset.scene);
            var position = mount.origin();
            scene.modelInstance.transform.setToTranslation((float)position.x(), (float)position.y(), (float)position.z())
                .rotate(Vector3.Y, mount.yaw());
            var bounds = scene.modelInstance.calculateBoundingBox(new BoundingBox()).mul(scene.modelInstance.transform);
            verifyEnvelope(entry.getKey(), bounds, mount.allowed());
            inserts.add(scene);
            nativeTriangles += model.triangles();
        }
        if (detailed) refreshWood();
        applyArt(true);
        System.out.printf("Countryside | %s | %s | %d x %d%n", Gdx.gl.glGetString(GL20.GL_RENDERER),
            Gdx.gl.glGetString(GL20.GL_VERSION), Gdx.graphics.getBackBufferWidth(), Gdx.graphics.getBackBufferHeight());
        System.out.printf("Countryside | timber assembly %d triangles in %d material groups, native inserts %d triangles, technical %d triangles%n",
            artisticMesh.triangles(), artisticMesh.model().meshParts.size, nativeTriangles, technicalMesh.triangles());
    }

    static void verifyEnvelope(String id, BoundingBox actual, village.building.core.CoreGeometry.Box allowed) {
        if (!insideEnvelope(actual,allowed))
            throw new IllegalStateException(id + " art outside the mount: " + actual + " vs " + allowed);
    }

    static boolean insideEnvelope(BoundingBox actual, village.building.core.CoreGeometry.Box allowed) {
        double tolerance = .001;
        return actual.min.x >= allowed.x0()-tolerance && actual.min.y >= allowed.y0()-tolerance
            && actual.min.z >= allowed.z0()-tolerance && actual.max.x <= allowed.x1()+tolerance
            && actual.max.y <= allowed.y1()+tolerance && actual.max.z <= allowed.z1()+tolerance;
    }

    private void applyArt(boolean enabled) {
        var renderer = light.renderer();
        var providers = renderer.getRenderableProviders();
        providers.removeValue(artisticInstance, true);
        providers.removeValue(technicalInstance, true);
        if (art) for (Scene scene : inserts) renderer.removeScene(scene);
        art = enabled;
        providers.add(art ? artisticInstance : technicalInstance);
        if (art) for (Scene scene : inserts) renderer.addScene(scene);
        renderer.update(0);
        renderer.renderShadows();
    }

    private void refreshWood() {
        var library = skin.library();
        var timber = library.woods().get(woodChoice);
        skin.finishes().recolor(artisticInstance, library.defaultWood(), timber);
        for (Scene scene : inserts) skin.finishes().woodOnNative(scene.modelInstance, timber);
    }

    @Override public void resize(int width, int height) {
        camera.viewportWidth = width;
        camera.viewportHeight = height;
        camera.update();
    }

    private void aim() {
        Shot shot = shots.get(shotIndex);
        camera.up.set(Vector3.Y);
        camera.position.set(shot.x(), shot.y(), shot.z());
        camera.lookAt(shot.tx(), shot.ty(), shot.tz());
        camera.update();
        String label = detailed && skin != null ? " / "+skin.library().woods().get(woodChoice).label() : "";
        Gdx.graphics.setTitle("VILLAGE | Countryside | " + shot.name() + label
            + (detailed ? " | 1-9 views / F1 surfaces / F2 wood" : " | 1-6 views / F1 surfaces"));
    }

    @Override public void render() {
        if (captures == null) {
            if (Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) Gdx.app.exit();
            if (Gdx.input.isKeyJustPressed(Input.Keys.F1)) applyArt(!art);
            if (detailed && Gdx.input.isKeyJustPressed(Input.Keys.F2)) {
                woodChoice = (woodChoice+1)%skin.library().woods().size();
                refreshWood();
                aim();
            }
            for (int i = 0; i < (detailed ? 9 : 6); i++) {
                if (Gdx.input.isKeyJustPressed(Input.Keys.NUM_1+i)) {
                    shotIndex = i;
                    aim();
                }
            }
        }
        frames.startFrame();
        Gdx.gl.glViewport(0, 0, Gdx.graphics.getBackBufferWidth(), Gdx.graphics.getBackBufferHeight());
        Gdx.gl.glClearColor(SKY.r, SKY.g, SKY.b, 1);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT | GL20.GL_DEPTH_BUFFER_BIT);
        light.renderer().update(0);
        light.renderer().renderColors();
        if (captures != null) capture();
    }

    private void capture() {
        if (++warmup <= WARMUP) return;
        if (!frames.addFrame(Gdx.graphics.getDeltaTime()*1000.0)) return;
        var stats = frames.summary();
        String name = art ? shots.get(shotIndex).name() : detailed ? "13-technical" : "07-technical";
        if (art && detailed && shotIndex >= SHOTS.size()+CLOSEUPS.size()) {
            name = (shotIndex+1)+"-"+skin.library().woods().get(woodChoice).id().replace("countryside.wood.","");
        }
        System.out.printf(Locale.ROOT, "%s | %.1f FPS | mean %.2f ms | p95 %.2f ms | %d–%d GL draws | %d submitted indices%n",
            name, 1000/stats.meanMs(), stats.meanMs(), stats.p95Ms(), stats.minimumDraws(), stats.maximumDraws(),
            frames.submittedVertices());
        FrameCapture.save(captures.resolve(name + ".png"));
        if (!art) { Gdx.app.exit(); return; }
        shotIndex++;
        if (shotIndex == shots.size()) {
            shotIndex = 0;
            applyArt(false);
        } else if (detailed && shotIndex >= SHOTS.size()+CLOSEUPS.size()) {
            woodChoice = shotIndex-SHOTS.size()-CLOSEUPS.size();
            refreshWood();
        }
        aim();
        warmup = 0;
        frames.reset();
    }

    @Override public void dispose() {
        if (frames != null) frames.close();
        if (light != null) light.close();
        if (skin != null) skin.close();
        if (ground != null) ground.dispose();
        if (skyReflection != null) skyReflection.dispose();
        for (SceneAsset asset : assets.values()) asset.dispose();
    }
}
