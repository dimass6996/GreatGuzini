package village.building;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Vector3;
import net.mgsx.gltf.loaders.glb.GLBLoader;
import net.mgsx.gltf.scene3d.scene.Scene;
import net.mgsx.gltf.scene3d.scene.SceneAsset;
import village.dev.LabHud;
import village.assets.ModelLibrary;
import village.dev.FlyCamera;
import village.dev.FrameCapture;
import village.dev.FrameMetrics;
import village.render.Daylight;
import village.render.SkyBackdrop;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.badlogic.gdx.Input.Keys.*;

public final class BuildingKitLab extends ApplicationAdapter {
    static final BuildingAssembler.Ground GROUND = (x, z) -> -.43f + .11f * (float) Math.sin(.19 * x + .24 * z)
        + .055f * (float) Math.sin(.41 * z - .25 * x);
    private static final BuildingAssembler.Ground SHOWROOM = (x, z) -> -1.05f;
    private static final Path SAVES = Path.of("build/building-lab");
    private static final int SAMPLES = 84;
    private static final int WARMUP = 38;
    private static final Vector3 CAST_LIGHT = new Vector3(BuildingRenderer.TOWARD_SUN).scl(-1);

    private record View(String name, String plan, Vector3 position, Vector3 target, float fov) {}

    private final Path models;
    private final Path capture;
    private final String requested;
    private final BuildingArt art;
    private final Map<String,BuildingArt.Style> stylesByView = new LinkedHashMap<>();
    private BuildingArt.Style style;
    private RoomLight roomLight;
    private boolean bounce = true;
    private final BuildingKit kit = new BuildingKit();
    private final BuildingAssembler assembler = new BuildingAssembler(kit);
    private final BuildingValidator validator = new BuildingValidator(kit);
    private final BuildingSerializer serializer = new BuildingSerializer();
    private final List<View> shots = new ArrayList<>();
    private final List<String> results = new ArrayList<>();
    private final Map<String, SceneAsset> props = new LinkedHashMap<>();
    private final List<Scene> decoration = new ArrayList<>();
    private List<BuildingAssembler.Placed> placed = List.of();
    private BuildingAssembler.WalkSpace walk;
    private BuildingBlueprint plan;
    private BuildingRenderer renderer;
    private BuildingRenderer.RenderBuilding building;
    private BuildingRenderer.RenderBuilding terrain;
    private BuildingRenderer.RenderBuilding backdrop;
    private ModelLibrary trees;
    private SkyBackdrop sky;
    private PerspectiveCamera camera;
    private FlyCamera fly;
    private FrameMetrics metrics;
    private Daylight stagingLight;
    private BitmapFont font;
    private SpriteBatch hud;
    private ShapeRenderer hudBackdrop;
    private LabHud hudLayout;
    private BuildingValidator.Report report;
    private View view;
    private int shotIndex;
    private int specimenIndex = -1;
    private int frames;
    private boolean shadowDirty;
    private boolean showroom;
    private float walkingFeet;
    private boolean galleryCapture;
    private String message = "";

    public BuildingKitLab(Path models, Path capture, String requested) {
        this(models,capture,requested,false);
    }

    public BuildingKitLab(Path models, Path capture, String requested, boolean artReview) {
        this.art=artReview ? new BuildingArt() : null;
        this.models = models;
        this.capture = capture;
        this.requested = requested;
    }

    @Override public void create() {
        camera = new PerspectiveCamera(54, Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        camera.near = .065f;
        camera.far = 150;
        fly = new FlyCamera(camera);
        sky = new SkyBackdrop();
        renderer = new BuildingRenderer(SAVES);
        terrain = renderer.terrain(GROUND, 7, 4, true);
        backdrop = renderer.terrain(SHOWROOM, 7, 4, false);
        stagingLight = new Daylight(camera, 512, 38);
        stagingLight.sun().setDirection(-BuildingRenderer.TOWARD_SUN.x, -BuildingRenderer.TOWARD_SUN.y,
            -BuildingRenderer.TOWARD_SUN.z);
        trees = new ModelLibrary(models);
        metrics = new FrameMetrics(SAMPLES);
        if (capture == null) {
            hud = new SpriteBatch();
            hudBackdrop = new ShapeRenderer();
            font = LabHud.font();
        }
        if (art==null) defineViews(); else defineArtViews();
        if (requested != null && !requested.equals("module-gallery")) {
            View selection = shots.stream().filter(s -> s.name.equals(requested)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown Building Kit view " + requested));
            shots.clear();
            shots.add(selection);
        }
        view = shots.getFirst();
        if (galleryCapture) specimenIndex = 0;
        loadView(view);
    }

    private void defineViews() {
        if ("module-gallery".equals(requested)) {
            galleryCapture = true;
            for (var part : kit.parts.values()) shots.add(moduleView(part));
            return;
        }
        shots.add(view("01-estate", "estate", -10, 5.2f, -18.5f, 6.3f, 3.2f, 3.8f, 51));
        shots.add(view("02-cottage", "cottage", 24, 6.05f, -18.3f, 7.8f, 3.6f, 2.5f, 50));
        shots.add(view("03-ribbon", "ribbon", -4, 4.7f, -21.2f, 7.6f, 2.8f, 2.15f, 48));
        shots.add(view("04-estate-interior", "estate", 11.6f, 1.65f, 1.1f, 6.6f, 1.28f, 7.6f, 61));
        shots.add(view("05-cottage-interior", "cottage", 1.66f, 1.66f, 1.12f, 8.19f, 1.25f, 5.04f, 61));
        shots.add(view("06-ribbon-interior", "ribbon", 12.22f, 1.66f, 1.45f, 7.13f, 1.34f, 8.52f, 64));
        shots.add(view("07-estate-upper", "estate", 11.8f, 4.67f, 8.8f, 7.4f, 3.66f, 3.3f, 64));
        shots.add(view("08-custom-before", "ribbon-wood", -4, 4.7f, -21.2f, 7.6f, 2.8f, 2.15f, 48));
        shots.add(view("09-custom-reloaded", "ribbon-custom", -4, 4.7f, -21.2f, 7.6f, 2.8f, 2.15f, 48));
        shots.add(view("10-kit-parts", "shelf", -.5f, 10.1f, -9.1f, 7.9f, .85f, 5.3f, 53));
        shots.add(view("11-garage-open", "cottage-open", 12.6f, 2.25f, -8.65f, 10.5f, 1.36f, 1.1f, 52));
        shots.add(view("12-custom-roof", "ribbon-custom", 18.9f, 17.4f, -14.8f, 7.7f, 3.08f, 3.7f, 58));
        shots.add(view("13-color-only", "ribbon-tinted", -4, 4.7f, -21.2f, 7.6f, 2.8f, 2.15f, 48));
        shots.add(view("14-estate-study", "estate", 1.65f, 1.64f, 2.0f, 5.26f, 1.3f, 6.7f, 65));
        shots.add(view("15-veranda-eye", "estate", .8f, 1.21f, -7.5f, 5.5f, 1.8f, -.8f, 62));
    }

    private void defineArtViews() {
        for (String id : List.of("soft","chunky","cartoon")) {
            styled(id,"estate","estate",-7.8f,4.55f,-13.7f,6.35f,3.22f,3.35f,49);
            styled(id,"roof","estate",-6,13.3f,19,6,6.05f,4.2f,48);
            styled(id,"veranda","estate-closed",.8f,1.21f,-7.5f,5.5f,1.8f,-.8f,62);
            styled(id,"window","estate-closed",8.82f,1.94f,-3.65f,9.95f,1.42f,0,51);
            styled(id,"entry","estate-closed",5.69f,1.65f,-3.12f,6.50f,1.18f,.03f,56);
            styled(id,"interior","estate",11.6f,1.65f,1.1f,6.6f,1.28f,7.6f,61);
        }
        styled("chunky","cottage","cottage",24,6.05f,-18.3f,7.8f,3.6f,2.5f,50);
        styled("chunky","garage","cottage-open",12.6f,2.25f,-8.65f,10.5f,1.36f,1.1f,52);
        styled("chunky","cottage-interior","cottage",1.66f,1.66f,1.12f,8.19f,1.25f,5.04f,61);
        styled("chunky","ribbon","ribbon",-4,4.7f,-21.2f,7.6f,2.8f,2.15f,48);
        styled("chunky","ribbon-interior","ribbon",12.22f,1.66f,1.45f,7.13f,1.34f,8.52f,64);
        styled("chunky","window-light","estate",10.88f,1.61f,3.55f,10.22f,1.13f,8.35f,62);
        styled("chunky","interior-direct","estate",11.6f,1.65f,1.1f,6.6f,1.28f,7.6f,61);
    }

    private void styled(String id,String suffix,String plan,float x,float y,float z,float tx,float ty,float tz,float fov) {
        String name=id+"-"+suffix;
        stylesByView.put(name,art.style(id));
        shots.add(view(name,plan,x,y,z,tx,ty,tz,fov));
    }

    private static View moduleView(BuildingPartDefinition part) {
        var bounds = part.bounds();
        Vector3 center = new Vector3(0, -1.045f + (bounds.maxY() - bounds.minY()) / 2, 0);
        float span = Math.max(bounds.maxX() - bounds.minX(),
            Math.max(bounds.maxY() - bounds.minY(), bounds.maxZ() - bounds.minZ()));
        var pos = new Vector3(-.92f, .67f, -1.30f).scl(Math.max(span, .65f) * 1.28f).add(center);
        return new View(part.id(), "part:" + part.id(), pos, center, 40);
    }

    private static View view(String name, String plan, float x,float y,float z,float tx,float ty,float tz,float fov) {
        return new View(name, plan, new Vector3(x,y,z), new Vector3(tx,ty,tz), fov);
    }

    private void loadView(View selection) {
        view = selection;
        style=stylesByView.get(view.name);
        bounce=!view.name.endsWith("-direct");
        showroom = view.plan.equals("shelf") || view.plan.startsWith("part:");
        plan = switch (view.plan) {
            case "ribbon-wood", "ribbon-tinted" -> serializer.example("ribbon");
            case "ribbon-custom" -> demonstration();
            case "estate-closed" -> {
                var closed=serializer.example("estate");
                closed.parts.stream().filter(p->p.id.equals("estate-entry-leaf")).findFirst().orElseThrow().open=0;
                yield closed;
            }
            case "cottage-open" -> {
                var opened = serializer.example("cottage");
                opened.parts.stream().filter(p -> p.id.equals("cottage-garage-leaf")).findFirst().orElseThrow().open = 1;
                yield opened;
            }
            case "shelf" -> shelf();
            default -> view.plan.startsWith("part:") ? sample(view.plan.substring(5)) : serializer.example(view.plan);
        };
        usePlan(plan);
        if (view.plan.equals("ribbon-wood")) {
            BuildingEdits.facadeMaterial(plan);
            repaint("Wood cladding");
        } else if (view.plan.equals("ribbon-tinted")) {
            BuildingEdits.facadeColor(plan);
            repaint("Facade color changed");
        }
        inspectCamera(view);
        frames = 0;
        metrics.reset();
    }

    private void usePlan(BuildingBlueprint next) {
        if (!showroom) {
            assembler.fitFoundation(next, GROUND);
            report = validator.validate(next, GROUND);
            report.requireValid();
        } else report = null;
        var fresh = assembler.assemble(next);
        var visual=art==null ? fresh : art.presentation(fresh,style);
        var replacement = renderer.build(visual, next.appearance);
        if (roomLight!=null) roomLight.close();
        roomLight=style==null ? null : new RoomLight(fresh,kit.fixtureCollisions(next));
        renderer.roomLight(bounce ? roomLight : null);
        renderer.artMaterialScale(style==null ? 0f : style.materialScale());
        if (building != null) building.close();
        plan = next;
        placed = fresh;
        building = replacement;
        walk = new BuildingAssembler.WalkSpace(placed, showroom ? SHOWROOM : GROUND,
            showroom ? List.of() : kit.fixtureCollisions(next));
        shadowDirty = true;
        dress();
    }

    private void inspectCamera(View inspect) {
        camera.fieldOfView = inspect.fov;
        fly.view(inspect.position, inspect.target, showroom ? 5 : 3.2f);
        flyingFeet();
    }

    private void flyingFeet() {
        walkingFeet = camera.position.y - 1.65f;
    }

    private BuildingBlueprint demonstration() {
        BuildingBlueprint demo = serializer.example("ribbon");
        BuildingEdits.facadeColor(demo);
        BuildingEdits.facadeMaterial(demo);
        BuildingEdits.facadeMaterial(demo);
        BuildingEdits.roof(demo);
        BuildingEdits.frames(demo);
        BuildingEdits.moveStripes(demo);
        BuildingEdits.addWindow(demo, kit);
        validator.validate(demo, null).requireValid();
        demo = BuildingEdits.extend(demo, serializer.example("ribbon-expanded"));
        assembler.fitFoundation(demo, GROUND);
        validator.validate(demo, GROUND).requireValid();
        Path location = capture == null ? SAVES : capture;
        try {
            Path output = location.resolve("ribbon-custom.blueprint.json");
            String expected = serializer.encode(demo);
            serializer.save(output, demo);
            BuildingBlueprint loaded = serializer.load(output);
            if (!expected.equals(serializer.encode(loaded))) throw new IllegalStateException("Appearance changed during round trip");
            return loaded;
        } catch (IOException error) {
            throw new java.io.UncheckedIOException(error);
        }
    }

    private BuildingBlueprint sample(String partId) {
        var prototype = serializer.example("estate");
        prototype.id = "module-" + partId;
        prototype.name = partId;
        prototype.parts.clear();
        var definition = kit.part(partId);
        var bounds = definition.bounds();
        var part = new BuildingPartInstance();
        part.id = "specimen";
        part.part = partId;
        part.x = -(bounds.minX() + bounds.maxX()) / 2;
        part.z = -(bounds.minZ() + bounds.maxZ()) / 2;
        part.y = -1.045f - bounds.minY();
        prototype.parts.add(part);
        return prototype;
    }

    private BuildingBlueprint shelf() {
        var exhibit = serializer.example("estate");
        exhibit.id = "kit-shelf";
        exhibit.name = "Component shelf";
        exhibit.parts.clear();
        String[] parts = {"wall-ext-window", "wall-ext-door", "corner-ext", "frame-ext-wide", "leaf-entry",
            "foundation-2-1", "slab-3-3", "stairs-straight", "column-porch", "leaf-garage",
            "roof-flat-3-3", "roof-shed-2-5", "roof-gable-2-4", "gable-loft-window"};
        int index = 0;
        for (String id : parts) {
            var part = new BuildingPartInstance();
            var size = kit.part(id).bounds();
            part.id = "specimen-" + index;
            part.part = id;
            part.x = (index % 5) * 3.6f - size.minX();
            part.y = -.95f - size.minY();
            part.z = (index / 5) * 5.1f - size.minZ();
            exhibit.parts.add(part);
            index++;
        }
        // Assemble real frame and leaf connections in the first two samples.
        for (int i = 0; i < 2; i++) {
            BuildingPartInstance wall = exhibit.parts.get(i);
            String frameName = i == 0 ? "frame-ext-window" : "frame-ext-door";
            var opening = kit.part(wall.part).sockets().getLast().placed(wall);
            var frame = wall.withPart(frameName);
            frame.id += "-frame";
            frame.x = opening.x; frame.y = opening.y; frame.z = opening.z;
            exhibit.parts.add(frame);
            if (i == 1) {
                var hinge = kit.part(frameName).sockets().getLast().placed(frame);
                var door = frame.withPart("leaf-entry");
                door.id += "-leaf";
                door.x = hinge.x; door.y = hinge.y; door.z = hinge.z;
                door.open = .55f;
                exhibit.parts.add(door);
            }
        }
        return exhibit;
    }

    private void dress() {
        for (Scene scene : decoration) stagingLight.renderer().removeScene(scene);
        decoration.clear();
        if (showroom) return;
        for (var fixture : plan.fixtures) {
            prop(fixture.prop, fixture.x, fixture.y, fixture.z, fixture.yaw);
        }
        prop("garden-lantern", 2.7f, GROUND.height(2.7f,-5.7f), -5.7f, 0);
        prop("yard-bench", 15.65f, GROUND.height(15.65f,5.4f), 5.4f, 77);
        tree("broadleaf-round.glb", -5.6f, -1.35f, .6f, 15);
        tree("pine-young.glb", -4.5f, 11.5f, .75f, 18);
        tree("broadleaf-round.glb", 20.25f, 11.0f, .67f, 74);
        tree("pine-young.glb", 22.8f, 9.1f, .73f, 4);
        tree("broadleaf-spread.glb", 20.9f, -1.7f, .48f, 120);
        tree("fern.glb", -2.6f, -2.4f, 1.14f, 90);
        for (int i = 0; i < 7; i++) {
            float x = 1.2f + i * 1.9f;
            if (plan.id.equals("cottage") && (x > 8.15f && x < 12.85f || x > 4f && x < 6.8f)) continue;
            if (plan.id.equals("estate") && x > 4.6f && x < 8.0f) continue;
            if (plan.id.startsWith("ribbon") && x > 5.85f && x < 9.2f) continue;
            float edge = plan.id.equals("estate") ? -4.25f : -1.18f;
            tree("flower-bush.glb", x, edge - .15f * (i%2), .73f + .12f * (i%3), 59 * i);
        }
    }

    private void prop(String id, float x, float y, float z, float turn) {
        var source = props.computeIfAbsent(id, key -> new GLBLoader().load(Gdx.files.classpath("building/props/" + key + ".glb")));
        add(new Scene(source.scene), x, y, z, turn, 1);
    }

    private void tree(String name, float x, float z, float scale, float angle) {
        if (Files.isRegularFile(models.resolve(name))) add(trees.scene(name), x, GROUND.height(x,z), z, angle, scale);
    }

    private void add(Scene scene, float x, float y, float z, float angle, float scale) {
        scene.modelInstance.transform.setToTranslation(x,y,z).rotate(Vector3.Y,angle).scale(scale,scale,scale);
        stagingLight.renderer().addScene(scene, false);
        decoration.add(scene);
    }

    @Override public void render() {
        if (capture == null) controls();
        FrameMetrics frame = metrics;
        frame.startFrame();
        var ground = showroom ? backdrop : terrain;
        if (shadowDirty) {
            float width = galleryCapture ? (building.bounds.getWidth() + building.bounds.getDepth()) * 1.35f + 4 : 46;
            Vector3 focus=style==null ? building.bounds.getCenter(new Vector3()) : new Vector3(7,4,4);
            renderer.shadows(building, ground, focus, width);
            shadowDirty = false;
        }
        Gdx.gl.glClearColor(.73f, .82f, .85f, 1);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT | GL20.GL_DEPTH_BUFFER_BIT);
        sky.render(camera, CAST_LIGHT);
        renderer.render(camera, building, ground, false);
        if (!decoration.isEmpty()) {
            stagingLight.renderer().update(Gdx.graphics.getDeltaTime());
            stagingLight.renderer().renderColors();
        }
        renderer.glass(building);
        if (capture == null) {
            if (Gdx.input.isKeyJustPressed(F12)) FrameCapture.save(SAVES.resolve(view.name + ".png"));
            drawHud();
        } else captureFrame();
    }

    private void controls() {
        Input input = Gdx.input;
        if (input.isKeyJustPressed(ESCAPE)) {
            if (input.isCursorCatched()) fly.releaseLook();
            else Gdx.app.exit();
        }
        if (art!=null) artControls(input);
        else if (!galleryCapture) {
            if (input.isKeyJustPressed(NUM_1)) {
                specimenIndex = -1;
                loadView(shots.stream().filter(s -> s.plan.equals("shelf")).findFirst().orElse(view));
            }
            if (input.isKeyJustPressed(NUM_2) && shots.size() > 2) loadView(shots.get(0));
            if (input.isKeyJustPressed(NUM_3) && shots.size() > 2) loadView(shots.get(1));
            if (input.isKeyJustPressed(NUM_4) && shots.size() > 2) loadView(shots.get(2));
            if (input.isKeyJustPressed(NUM_5) && !showroom && shots.size() > 6) inspectCamera(shots.get(switch (plan.id) {
                case "cottage" -> 4;
                case "ribbon", "ribbon-expanded" -> 5;
                default -> 3;
            }));
            if (input.isKeyJustPressed(NUM_6) && plan.id.equals("estate") && shots.size() > 6) inspectCamera(shots.get(6));
        }
        if (showroom) {
            int move = input.isKeyJustPressed(RIGHT) ? 1 : input.isKeyJustPressed(LEFT) ? -1 : 0;
            if (move != 0) {
                var modules = List.copyOf(kit.parts.values());
                specimenIndex = Math.floorMod(specimenIndex + move, modules.size());
                loadView(moduleView(modules.get(specimenIndex)));
            }
        }
        if (input.isKeyJustPressed(TAB)) {
            flyingFeet();
            fly.toggleEyeLevel(walkingFeet);
        }
        if (!showroom) editControls(input);
        fly.update(Gdx.graphics.getDeltaTime(), new FlyCamera.EyeSurface() {
            @Override public float height(float x, float z) {
                walkingFeet = walk.floor(x,z,walkingFeet);
                return walkingFeet;
            }
            @Override public boolean canEnter(float x,float z) {
                return walk.canEnter(x,z,walkingFeet);
            }
        });
    }

    private void artControls(Input input) {
        int step=input.isKeyJustPressed(RIGHT)?1:input.isKeyJustPressed(LEFT)?-1:0;
        if(step!=0) {
            shotIndex=Math.floorMod(shots.indexOf(view)+step,shots.size());
            loadView(shots.get(shotIndex));
        }
        if(input.isKeyJustPressed(NUM_1)) selectArt("soft-estate");
        if(input.isKeyJustPressed(NUM_2)) selectArt("chunky-estate");
        if(input.isKeyJustPressed(NUM_3)) selectArt("cartoon-estate");
        if(input.isKeyJustPressed(NUM_4)) selectArt("chunky-cottage");
        if(input.isKeyJustPressed(NUM_5)) selectArt("chunky-ribbon");
        if(input.isKeyJustPressed(L)) {
            bounce=!bounce;
            renderer.roomLight(bounce?roomLight:null);
        }
    }

    private void selectArt(String name) {
        for (View shot : shots) {
            if (shot.name.equals(name)) {
                loadView(shot);
                return;
            }
        }
    }

    private void editControls(Input input) {
        if (input.isKeyJustPressed(F1)) { BuildingEdits.facadeColor(plan); repaint("Facade color changed"); }
        if (input.isKeyJustPressed(F2)) { BuildingEdits.facadeMaterial(plan); repaint("Facade material changed"); }
        if (input.isKeyJustPressed(F3)) { BuildingEdits.roof(plan); repaint("Roof material changed"); }
        if (input.isKeyJustPressed(F4)) { BuildingEdits.frames(plan); repaint("Window frames changed"); }
        if (input.isKeyJustPressed(F5)) { BuildingEdits.moveStripes(plan); repaint("Facade graphics moved"); }
        if (input.isKeyJustPressed(F6) && plan.id.equals("ribbon")) {
            BuildingEdits.addWindow(plan,kit);
            usePlan(plan);
            message = "Window edit validated";
        }
        if (input.isKeyJustPressed(F7) && plan.id.equals("ribbon")) {
            usePlan(BuildingEdits.extend(plan, serializer.example("ribbon-expanded")));
            message = "Ribbon house extended by 2 m";
        }
        if (input.isKeyJustPressed(F8)) {
            var nearest = placed.stream().filter(part -> part.definition().movement() != BuildingPartDefinition.Movement.STATIC)
                .min(java.util.Comparator.comparingDouble(p -> camera.position.dst2(p.instance().x,p.instance().y,p.instance().z)));
            nearest.ifPresent(part -> {
                var door = part.instance();
                door.open = door.open > .5f ? 0 : 1;
                shadowDirty = true;
                message = "Door state changed";
            });
        }
        Path save = SAVES.resolve("blueprint.json");
        try {
            if (input.isKeyJustPressed(F9)) {
                serializer.save(save,plan);
                message = "Saved build/building-lab/blueprint.json";
            }
            if (input.isKeyJustPressed(F10)) {
                usePlan(serializer.load(save));
                message = "Reloaded and validated";
            }
        } catch (IOException | IllegalArgumentException error) {
            message = error.getMessage();
        }
    }

    private void repaint(String text) {
        validator.validate(plan, null).requireValid();
        renderer.paint(building, plan.appearance);
        message = text;
    }

    private void drawHud() {
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
        hudBackdrop.setProjectionMatrix(hud.getProjectionMatrix());
        hudBackdrop.begin(ShapeRenderer.ShapeType.Filled);
        hudBackdrop.setColor(.075f,.15f,.18f,1);
        float width = Math.min(hudLayout.width() - 16, 1050);
        hudBackdrop.rect(8, hudLayout.height() - 82, width, 76);
        hudBackdrop.rect(8, 4, width, 27);
        hudBackdrop.end();
        hud.begin();
        float top = hudLayout.height() - 13;
        font.draw(hud, "BUILDING KIT LAB  /  " + (style==null ? plan.name : style.label()+"  /  "+view.name), 14, top);
        font.draw(hud, art==null ? "1 Kit  2 A  3 B  4 C  5 Interior  6 Upstairs  |  WASD  Q/E  RMB  TAB walk"
            : "1 Soft  2 Chunky  3 Cartoon  4 Cottage  5 Ribbon  |  Left/Right views  |  C look  TAB walk  L room light", 14, top-23);
        font.draw(hud, showroom ? "Left/Right: individual modules    F12 Capture" :
            "F1 Color   F2 Cladding   F3 Roof   F4 Frames   F5 Bands   F6 Window   F7 Extend   F8 Door   F9/F10 Save/Load",
            14, top-45);
        font.draw(hud, Gdx.graphics.getFramesPerSecond() + " FPS   " + metrics.drawCalls() + " draws    "
            + plan.parts.size() + " parts    " + building.triangles + " kit tris    " + message, 14, 25);
        hud.end();
    }

    private void captureFrame() {
        frames++;
        int warmup = galleryCapture ? 2 : WARMUP;
        if (frames < warmup) return;
        if (galleryCapture) {
            FrameCapture.save(capture.resolve(view.name + ".png"));
        } else {
            if (!metrics.addFrame(Gdx.graphics.getDeltaTime()*1000.0)) return;
            var stat = metrics.summary();
            FrameCapture.save(capture.resolve(view.name + ".png"));
            long heap = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
            results.add(String.format(Locale.ROOT,
                "%s,%d,%d,%d,%d,%d,%d,%.2f,%.2f,%.2f,%d,%d,%d,%d,%d,%d,%d",
                view.name, plan.parts.size(), report == null ? 0 : report.matchedSockets(),
                report == null ? 0 : report.roofSeams(), report == null ? 0 : report.foundationSamples(),
                report == null ? 0 : report.deckSamples(), report == null ? 0 : report.problems().size(), 1000/stat.meanMs(), stat.meanMs(), stat.p95Ms(),
                stat.minimumDraws(), stat.maximumDraws(), building.triangles, renderer.submittedTriangles(),
                (metrics.submittedVertices() - 4) / 3, building.geometryBytes, heap));
        }
        if (++shotIndex < shots.size()) loadView(shots.get(shotIndex));
        else {
            if (!galleryCapture) writeReport();
            Gdx.app.exit();
        }
    }

    private void writeReport() {
        var rows = new ArrayList<String>();
        rows.add("view,parts,matched_sockets,roof_seams,foundation_samples,deck_samples,errors,fps,mean_ms,p95_ms,min_draws,max_draws,kit_triangles,kit_and_ground_submitted_triangles,total_submitted_triangles,kit_vertex_bytes,jvm_heap_bytes");
        rows.addAll(results);
        try {
            Files.write(capture.resolve("metrics.csv"), rows);
            Files.writeString(capture.resolve("hardware.txt"),
                Gdx.gl.glGetString(GL20.GL_RENDERER) + "\n" + Gdx.gl.glGetString(GL20.GL_VERSION) + "\n"
                    + Gdx.graphics.getBackBufferWidth() + " × " + Gdx.graphics.getBackBufferHeight()
                    + "\nVSync and FPS limit disabled, " + WARMUP + " warmup, " + SAMPLES + " measured frames per camera."
                    + "\nShadow buffer budget estimate " + BuildingRenderer.shadowBytesEstimate() + " bytes; cached between edits.\n");
        } catch (IOException error) {
            throw new java.io.UncheckedIOException(error);
        }
    }

    @Override public void resize(int width, int height) {
        camera.viewportWidth = width;
        camera.viewportHeight = height;
        camera.update();
        if (hud != null) {
            hudLayout = LabHud.fit(width, height);
            hud.setProjectionMatrix(hudLayout.project(hud.getProjectionMatrix()));
        }
    }

    @Override public void dispose() {
        metrics.close();
        if (hud != null) {
            hud.dispose();
            hudBackdrop.dispose();
            font.dispose();
        }
        building.close();
        terrain.close();
        backdrop.close();
        stagingLight.close();
        if(roomLight!=null) roomLight.close();
        trees.close();
        props.values().forEach(SceneAsset::dispose);
        renderer.close();
        sky.close();
    }
}
