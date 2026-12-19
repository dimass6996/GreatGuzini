package village.physics.lab;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g3d.Environment;
import com.badlogic.gdx.graphics.g3d.ModelBatch;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.graphics.g3d.environment.DirectionalLight;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.ScreenUtils;
import village.dev.LabHud;
import village.dev.FlyCamera;
import village.dev.FrameCapture;
import village.physics.*;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.badlogic.gdx.Input.Keys.*;
import static village.physics.PhysicsBody.Type.*;
import static village.physics.PhysicsShape.*;
import static village.physics.PhysicsWorld.*;

public final class PhysicsCoreLab extends ApplicationAdapter {
    private enum View { NORMAL, WIREFRAME, PHYSICS_ONLY, AABB, CONTACTS, PATHS, RAYS }
    private static final String[] ZONE_FILES = {"a-gravity", "b-friction", "c-slopes", "d-items", "e-structures", "f-landscape", "g-load"};
    private static final PhysicsShape[] SPAWN = {new Box(.65f, .65f, .65f), new Sphere(.34f), new Cylinder(.36f, .75f),
        new Capsule(.26f, .54f), PhysicsFixtures.ROCK};
    private static final String[] FORM_NAMES = {"Box", "Sphere", "Cylinder", "Capsule", "Rock hull"};
    private static final int CAP_FRAMES = 180, CAP_WARMUP = 60;
    private static final Color BG = Color.valueOf("182737"), ERROR = Color.valueOf("f4ac81"), ACCENT = Color.valueOf("83daf1");
    private final Path capture;
    private final Matrix4 screen = new Matrix4();
    private final Map<Integer, ModelInstance> instances = new HashMap<>();
    private final ArrayDeque<Vector3> trail = new ArrayDeque<>();
    private final Vector3 scratch = new Vector3(), velocity = new Vector3(), aimEnd = new Vector3();
    private final long[] frameTimes = new long[CAP_FRAMES - CAP_WARMUP];
    private final StringBuilder measurements = new StringBuilder("zone,samples,frame_mean_ms,frame_p95_ms,frame_p99_ms,fps,dynamics,active,sleeping,rss_mib\n");
    private final StringBuilder observations = new StringBuilder();
    private final List<String> materials = List.copyOf(PhysicsMaterial.defaults().keySet());

    private PhysicsWorld world;
    private PhysicsFixtures fixture;
    private PhysicsDebugRenderer debug;
    private PhysicsFixtures.Zone zone;
    private View view = View.NORMAL;
    private LabModels models;
    private ModelBatch modelBatch;
    private SpriteBatch batch;
    private BitmapFont font;
    private ShapeRenderer lines;
    private Environment lighting;
    private PerspectiveCamera camera;
    private FlyCamera fly;
    private PhysicsQueries.Hit aim;
    private int load = 100, kind, material = 6, steps, selected, held, frame, traceId, measuredFrames, loadProfileIndex = -1;
    private float mass = 8, holdDistance = 5, previousFrameMs;
    private boolean openMechanisms;
    private double rss = 0;
    private String status = "";

    public PhysicsCoreLab(Path capture) { this.capture = capture; }

    @Override public void create() {
        camera = new PerspectiveCamera(58, Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        camera.near = .08f;
        camera.far = 150;
        fly = new FlyCamera(camera);
        modelBatch = new ModelBatch();
        batch = new SpriteBatch();
        font = LabHud.font();
        lines = new ShapeRenderer();
        lighting = new Environment();
        lighting.set(new ColorAttribute(ColorAttribute.AmbientLight, .54f, .58f, .62f, 1));
        lighting.add(new DirectionalLight().set(.84f, .82f, .76f, -.7f, -1, -.4f));
        changeZone(PhysicsFixtures.Zone.GRAVITY);
        System.out.printf("Physics Core Lab | Bullet %d | %s | %dx%d%n", bulletVersion(),
            Gdx.graphics.getGLVersion().getRendererString(), Gdx.graphics.getBackBufferWidth(), Gdx.graphics.getBackBufferHeight());
    }

    private void changeZone(PhysicsFixtures.Zone next) {
        closeZone();
        zone = next;
        world = new PhysicsWorld(PhysicsConfig.DEFAULT);
        fixture = new PhysicsFixtures(world, zone, load);
        debug = new PhysicsDebugRenderer(world);
        models = new LabModels();
        selected = fixture.seamProbe;
        held = frame = traceId = measuredFrames = 0;
        openMechanisms = false;
        view = View.NORMAL;
        aim = null;
        trail.clear();
        status = "Scene reset";
        float distance = switch (zone) {
            case FRICTION, SLOPES -> 18;
            case STRUCTURES -> 15;
            default -> 13;
        };
        var cameraFrom = zone == PhysicsFixtures.Zone.FRICTION ? new Vector3(8, 13, -16) : new Vector3(-distance * .72f, distance * .69f, distance);
        fly.view(cameraFrom, new Vector3(0, zone == PhysicsFixtures.Zone.GRAVITY ? 1.8f : .65f, 0), 9);
        if (zone == PhysicsFixtures.Zone.LOAD) LabBenchmark.energize(world);
    }

    private void closeZone() {
        if (world == null) return;
        debug.close();
        world.close();
        models.close();
        instances.clear();
    }

    @Override public void resize(int width, int height) {
        if (camera == null || width <= 0 || height <= 0) return;
        camera.viewportWidth = width;
        camera.viewportHeight = height;
        camera.update();
    }

    @Override public void render() {
        long start = System.nanoTime();
        float seconds = Gdx.graphics.getDeltaTime();
        if (capture == null) input(seconds);
        else replay();
        steps = world.advance(capture == null ? seconds : PhysicsConfig.STEP, this::beforeTick);
        trace();
        aimEnd.set(camera.position).mulAdd(camera.direction, 60);
        aim = world.queries().raycast(camera.position, aimEnd, PhysicsQueries.Filter.SOLIDS);
        ScreenUtils.clear(BG, true);
        if (view != View.PHYSICS_ONLY) drawWorld();
        drawDebug();
        hud();
        if (capture != null) {
            Gdx.gl.glFinish();
            previousFrameMs = (System.nanoTime() - start) / 1e6f;
            captureFrame(start);
        } else {
            previousFrameMs = seconds * 1000;
            frame++;
        }
    }

    private void input(float seconds) {
        var in = Gdx.input;
        if (in.isKeyJustPressed(ESCAPE)) { Gdx.app.exit(); return; }
        fly.update(seconds);
        if (in.isKeyJustPressed(BACKSPACE)) changeZone(zone);
        for (int i = 0; i < PhysicsFixtures.Zone.values().length; i++)
            if (in.isKeyJustPressed(NUM_1 + i)) changeZone(PhysicsFixtures.Zone.values()[i]);
        for (int i = 0; i < PhysicsFixtures.LOADS.length; i++) if (in.isKeyJustPressed(F1 + i)) {
            load = PhysicsFixtures.LOADS[i];
            changeZone(PhysicsFixtures.Zone.LOAD);
        }
        if (in.isKeyJustPressed(V)) view = View.values()[(view.ordinal() + 1) % View.values().length];
        if (in.isKeyJustPressed(P)) world.setPaused(!world.paused());
        if (in.isKeyJustPressed(N)) {
            world.setPaused(true);
            beforeTick();
            world.stepOne();
            status = "Single tick advanced";
        }
        if (in.isKeyJustPressed(T)) world.setTimeScale(world.timeScale() == 1 ? .25 : 1);
        if (in.isKeyJustPressed(B)) kind = (kind + 1) % SPAWN.length;
        if (in.isKeyJustPressed(M)) material = (material + 1) % materials.size();
        if (in.isKeyJustPressed(PAGE_UP)) mass = Math.min(256, mass * 2);
        if (in.isKeyJustPressed(PAGE_DOWN)) mass = Math.max(.25f, mass / 2);
        if (in.isKeyJustPressed(SPACE)) spawn(false);
        if (in.isKeyJustPressed(H)) spawn(true);
        if (in.isKeyJustPressed(G)) openMechanisms = !openMechanisms;
        if (in.isKeyJustPressed(R)) restartTest();
        if (in.isKeyJustPressed(ENTER)) LabBenchmark.energize(world);
        if (in.isKeyJustPressed(F12))
            FrameCapture.save(Path.of("game/captures/physics-core/manual-" + ZONE_FILES[zone.ordinal()] + "-" + view + ".png"));
        if (in.isKeyJustPressed(F)) {
            held = held == 0 ? targetDynamic() : 0;
            if (held != 0) {
                selected = held;
                holdDistance = Math.clamp(camera.position.dst(world.body(held).position(scratch)), 2, 9);
                status = "Holding #" + held;
            } else status = "Diagnostic hold released";
        }
        if (in.isKeyJustPressed(I)) {
            int id = targetDynamic();
            if (id > 0) impulse(id);
        }
        if (in.isKeyJustPressed(X)) {
            int id = aim != null ? aim.id() : selected;
            var body = world.body(id);
            if (body != null && body.spec().layer() != CollisionLayer.TERRAIN) {
                world.remove(id);
                status = "Removed #" + id;
            }
        }
    }

    private void beforeTick() {
        fixture.moveMechanisms(openMechanisms);
        if (held == 0) return;
        var body = world.body(held);
        if (body == null) { held = 0; return; }
        var p = body.position(scratch);
        body.velocity(velocity);
        float dx = camera.position.x + camera.direction.x * holdDistance - p.x;
        float dy = camera.position.y + camera.direction.y * holdDistance - p.y;
        float dz = camera.position.z + camera.direction.z * holdDistance - p.z;
        var force = new Point(Math.clamp(dx * 24 - velocity.x * 8, -110, 110) * body.spec().mass(),
            Math.clamp(dy * 24 - velocity.y * 8 + 9.81f, -110, 110) * body.spec().mass(),
            Math.clamp(dz * 24 - velocity.z * 8, -110, 110) * body.spec().mass());
        world.enqueue(new Apply(held, Action.FORCE, force));
    }

    private int targetDynamic() {
        var body = world.body(aim == null ? selected : aim.id());
        return body != null && body.spec().type() == DYNAMIC ? body.spec().id() : 0;
    }

    private void impulse(int id) {
        float magnitude = world.body(id).spec().mass() * 5.2f;
        world.enqueue(new Apply(id, Action.IMPULSE, new Point(camera.direction.x * magnitude,
            (camera.direction.y + .28f) * magnitude, camera.direction.z * magnitude)));
        status = "Impulse queued on #" + id;
    }

    private void spawn(boolean anchored) {
        var p = aim != null ? scratch.set(aim.point()).mulAdd(aim.normal(), anchored ? .62f : 1.9f)
            : scratch.set(camera.position).mulAdd(camera.direction, 6);
        var spec = fixture.spec(anchored ? STATIC : DYNAMIC, anchored ? new Box(1.15f, 1.15f, 1.15f) : SPAWN[kind],
            PhysicsPose.at(p.x, p.y, p.z), anchored ? 0 : mass, materials.get(material),
            anchored ? CollisionLayer.STRUCTURE : CollisionLayer.ITEM);
        selected = world.add(spec).spec().id();
        status = "Created #" + selected;
    }

    private void restartTest() {
        if (zone == PhysicsFixtures.Zone.FRICTION) fixture.launchSliders();
        else if (zone == PhysicsFixtures.Zone.SLOPES) fixture.launchSlopes();
        else changeZone(zone);
    }

    private void trace() {
        int tracked = held != 0 ? held : selected;
        if (world.body(tracked) == null) {
            for (var body : world.bodies()) if (body.spec().type() == DYNAMIC) {
                tracked = body.spec().id();
                break;
            }
        }
        var body = world.body(tracked);
        if (body == null) return;
        if (traceId != tracked) { traceId = tracked; trail.clear(); }
        if (steps == 0) return;
        if (trail.size() >= 96) trail.removeFirst();
        trail.addLast(body.position(new Vector3()));
    }

    private void drawWorld() {
        instances.keySet().removeIf(id -> world.body(id) == null);
        modelBatch.begin(camera);
        for (var body : world.bodies()) {
            var model = instances.get(body.spec().id());
            if (model == null) {
                model = models.instance(body.spec());
                instances.put(body.spec().id(), model);
            }
            body.interpolate(world.alpha(), model.transform);
            modelBatch.render(model, lighting);
        }
        modelBatch.end();
    }

    private void drawDebug() {
        if (view == View.WIREFRAME || view == View.PHYSICS_ONLY || view == View.AABB) {
            Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
            debug.draw(camera, view == View.AABB);
            Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
        }
        if (view != View.CONTACTS && view != View.PATHS && view != View.RAYS) return;
        lines.setProjectionMatrix(camera.combined);
        lines.begin(ShapeRenderer.ShapeType.Line);
        if (view == View.CONTACTS) {
            for (var contact : world.queries().contacts(0, CollisionLayer.ALL)) mark(contact.surface());
        } else if (view == View.RAYS) {
            lines.setColor(Color.YELLOW);
            // Offset the line origin so that a first-person ray remains visible from the same camera.
            var start = new Vector3(camera.position).mulAdd(camera.direction, 1).mulAdd(camera.up, -.35f);
            lines.line(start, aim == null ? aimEnd : aim.point());
            if (aim != null) mark(aim);
            if (zone == PhysicsFixtures.Zone.STRUCTURES && world.body(fixture.bridgeProbe) != null) {
                var p = world.body(fixture.bridgeProbe).position(new Vector3());
                var support = world.queries().surfaceBelow(fixture.bridgeProbe, 12, CollisionLayer.SOLID);
                if (support != null) {
                    lines.setColor(Color.YELLOW);
                    lines.line(p, support.point());
                    mark(support);
                }
            }
        } else {
            lines.setColor(ACCENT);
            Vector3 previous = null;
            for (var p : trail) {
                if (previous != null) lines.line(previous, p);
                previous = p;
            }
        }
        lines.end();
    }

    private void mark(PhysicsQueries.Hit hit) {
        var point = hit.point();
        lines.setColor(ACCENT);
        lines.line(point, new Vector3(point).mulAdd(hit.normal(), .55f));
        lines.setColor(Color.YELLOW);
        lines.line(point.x - .10f, point.y, point.z, point.x + .10f, point.y, point.z);
        lines.line(point.x, point.y, point.z - .10f, point.x, point.y, point.z + .10f);
    }

    private void hud() {
        var layout = LabHud.current();
        float w = layout.width(), h = layout.height();
        var counts = world.counts();
        if (frame % 30 == 0) rss = LabBenchmark.rss();
        String selectedText = inspect();
        layout.project(screen);
        lines.setProjectionMatrix(screen);
        lines.begin(ShapeRenderer.ShapeType.Filled);
        lines.setColor(.06f, .10f, .15f, 1);
        lines.rect(12, h - 128, Math.min(1005, w - 24), 116);
        lines.rect(12, 12, Math.min(1005, w - 24), 72);
        lines.setColor(ACCENT);
        lines.rect(12, h - 128, 3, 116);
        lines.end();
        lines.begin(ShapeRenderer.ShapeType.Line);
        lines.setColor(Color.WHITE);
        lines.line(w * .5f - 6, h * .5f, w * .5f + 6, h * .5f);
        lines.line(w * .5f, h * .5f - 6, w * .5f, h * .5f + 6);
        lines.end();
        batch.setProjectionMatrix(screen);
        batch.begin();
        font.setColor(ACCENT);
        font.draw(batch, "VILLAGE / PHYSICS CORE LAB     " + zone.title + "    " + view, 25, h - 23);
        font.setColor(Color.WHITE);
        font.draw(batch, format("%d FPS   Frame %.2f ms   Tick %.3f ms   60 Hz x %.2f   Steps/frame %d   Tick #%d%s",
            Gdx.graphics.getFramesPerSecond(), previousFrameMs, world.stepNanos() / 1e6, world.timeScale(), steps, world.tick(),
            world.paused() ? "   PAUSED" : ""), 25, h - 43);
        font.draw(batch, format("Static %d   Dynamic %d (%d awake / %d sleeping)   Kinematic %d   Pairs %d   RSS %.0f MiB",
            counts.statics(), counts.dynamics(), counts.active(), counts.sleeping(), counts.kinematics(), counts.contactPairs(), rss), 25, h - 63);
        font.draw(batch, selectedText, 25, h - 83);
        font.setColor(ERROR);
        font.draw(batch, zoneReadout(), 25, h - 104);
        font.setColor(Color.WHITE);
        font.draw(batch, "1-7 Zones   WASD/QE Fly   RMB Look   V View   P Pause   N Tick   T Slow   Backspace Reset   F12 Capture", 25, 70);
        font.draw(batch, "Space Drop   H Static   B Shape   M Material   PgUp/Dn Mass   I Impulse   F Hold   X Remove   R Repeat   G Gate", 25, 51);
        font.draw(batch, format("F1-F5 Loads 10/50/100/250/500   Enter Wake    Spawn %s / %s / %.2f kg    %s",
            FORM_NAMES[kind], materials.get(material), mass, status), 25, 32);
        batch.end();
    }

    private String inspect() {
        var body = world.body(aim == null ? selected : aim.id());
        if (body == null) return "Aim at a body to inspect mass, shape and contact surface";
        var s = body.spec();
        float speed = body.velocity(velocity).len();
        var p = body.position(scratch);
        return format("#%d %s %s  %.1f kg  %s  %.2f m/s  (%.2f, %.2f, %.2f)%s", s.id(),
            s.type(), s.shape().getClass().getSimpleName(), s.mass(), s.material().id(), speed, p.x, p.y, p.z,
            aim == null ? "" : format("  Ray %.2f m", aim.distance()));
    }

    private String zoneReadout() {
        if (zone == PhysicsFixtures.Zone.FRICTION) {
            var text = new StringBuilder();
            for (int i = 0; i < PhysicsFixtures.LANES.length; i++) {
                var body = world.body(fixture.laneBodies.get(i));
                if (body != null) text.append(format("%s %.2f m / %.2f m/s    ", PhysicsFixtures.LANES[i],
                    fixture.sliderDistance(i, scratch), body.velocity(velocity).len()));
            }
            return text.toString();
        }
        if (zone == PhysicsFixtures.Zone.SLOPES) return "Left to right   5 / 15 / 30 / 45 / 60 degrees   R drops the same sphere and box on each";
        if (zone == PhysicsFixtures.Zone.STRUCTURES) {
            var hit = world.queries().surfaceBelow(fixture.bridgeProbe, 12, CollisionLayer.SOLID);
            return hit == null ? "Bridge support probe unavailable" : format("Bridge probe  %s #%d  surface Y %.2f m   Deck Y %.2f m",
                hit.material().id(), hit.id(), hit.point().y, PhysicsFixtures.DECK_Y);
        }
        if (zone == PhysicsFixtures.Zone.LANDSCAPE) return "Grass heightfield to gravel triangle mesh   Seam at X = 0 m";
        if (zone == PhysicsFixtures.Zone.LOAD) return "Enter applies equal wake impulses. Pause removes simulation cost from the frame.";
        if (zone == PhysicsFixtures.Zone.GRAVITY) return "Pairs fall from the same height. Left 2 kg, right 42 kg.";
        return "Wood crates, kiln blocks, barrels, boards, logs and a 120 kg load";
    }

    private void replay() {
        if (zone == PhysicsFixtures.Zone.STRUCTURES && frame == 105) openMechanisms = true;
        if (zone == PhysicsFixtures.Zone.LOAD && frame % 48 == 0) LabBenchmark.energize(world);
        view = switch (frame) {
            case 42 -> View.PHYSICS_ONLY;
            case 101 -> zone == PhysicsFixtures.Zone.STRUCTURES ? View.CONTACTS : View.NORMAL;
            case 102 -> zone == PhysicsFixtures.Zone.STRUCTURES ? View.RAYS : View.NORMAL;
            case 103 -> zone == PhysicsFixtures.Zone.STRUCTURES ? View.AABB : View.NORMAL;
            case 135 -> zone == PhysicsFixtures.Zone.LANDSCAPE ? View.PATHS : View.NORMAL;
            default -> View.NORMAL;
        };
    }

    private void captureFrame(long start) {
        int index = zone.ordinal();
        if (zone == PhysicsFixtures.Zone.GRAVITY && frame == 22) {
            var boxes = world.bodies().stream().filter(b -> b.spec().type() == DYNAMIC && b.spec().material().id().equals("rubber"))
                .toList();
            float delta = 0;
            for (int i = 0; i < boxes.size(); i += 2)
                delta = Math.max(delta, Math.abs(boxes.get(i).position(scratch).y - boxes.get(i + 1).position(velocity).y));
            observations.append(format("Equal fall A, tick %d: max Y difference %.8f m (2 vs 42 kg)%n", world.tick(), delta));
        }
        if (loadProfileIndex < 0 || load == 500) {
            String name = loadProfileIndex < 0 ? ZONE_FILES[index] : "g-load-500";
            if (frame == 41) FrameCapture.save(capture.resolve(name + ".png"));
            if (frame == 42) FrameCapture.save(capture.resolve(name + "-wire.png"));
        }
        if (zone == PhysicsFixtures.Zone.STRUCTURES && frame >= 101 && frame <= 103)
            FrameCapture.save(capture.resolve("e-structures-" + view.name().toLowerCase(Locale.ROOT) + ".png"));
        if (zone == PhysicsFixtures.Zone.LANDSCAPE && view == View.PATHS)
            FrameCapture.save(capture.resolve("f-landscape-trace.png"));
        if (frame >= CAP_WARMUP && view == View.NORMAL) frameTimes[measuredFrames++] = System.nanoTime() - start;
        frame++;
        if (measuredFrames < frameTimes.length) return;
        if (zone == PhysicsFixtures.Zone.FRICTION) FrameCapture.save(capture.resolve("b-friction-outcome.png"));
        var counts = world.counts();
        double mean = LabBenchmark.mean(frameTimes);
        String measuredZone = zone == PhysicsFixtures.Zone.LOAD ? ZONE_FILES[index] + "-" + load : ZONE_FILES[index];
        measurements.append(format("%s,%d,%.5f,%.5f,%.5f,%.2f,%d,%d,%d,%.2f%n", measuredZone, frameTimes.length,
            mean, LabBenchmark.percentile(frameTimes, .95), LabBenchmark.percentile(frameTimes, .99), 1000 / mean,
            counts.dynamics(), counts.active(), counts.sleeping(), rss));
        if (loadProfileIndex < 0) {
            observations.append(zone.title).append(" | ").append(zoneReadout()).append('\n');
            collectOutcome();
        }
        if (index + 1 < ZONE_FILES.length) {
            changeZone(PhysicsFixtures.Zone.values()[index + 1]);
            return;
        }
        do {
            loadProfileIndex++;
        } while (loadProfileIndex < PhysicsFixtures.LOADS.length && PhysicsFixtures.LOADS[loadProfileIndex] == 100);
        if (loadProfileIndex < PhysicsFixtures.LOADS.length) {
            load = PhysicsFixtures.LOADS[loadProfileIndex];
            changeZone(PhysicsFixtures.Zone.LOAD);
        } else {
            try {
                Files.writeString(capture.resolve("frames.csv"), measurements);
                Files.writeString(capture.resolve("observations.txt"), observations);
                LabBenchmark.run(capture);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            Gdx.app.exit();
        }
    }

    private void collectOutcome() {
        switch (zone) {
            case SLOPES -> {
                for (int i = 0; i < PhysicsFixtures.ANGLES.length; i++) {
                    var sphere = world.body(fixture.slopeBodies.get(i * 2));
                    var box = world.body(fixture.slopeBodies.get(i * 2 + 1));
                    observations.append(format("Slope %d deg: sphere Z %.3f, %.3f m/s; box Z %.3f, %.3f m/s%n",
                        PhysicsFixtures.ANGLES[i], sphere.position(scratch).z, sphere.velocity(velocity).len(),
                        box.position(scratch).z, box.velocity(velocity).len()));
                }
            }
            case ITEMS -> observations.append(format("5th crate center Y %.3f m, %d of %d dynamic bodies sleeping%n",
                world.body(fixture.crates.getLast()).position(scratch).y, world.counts().sleeping(), world.counts().dynamics()));
            case STRUCTURES -> {
                var contacts = world.queries().contacts(fixture.bridgeProbe, CollisionLayer.STRUCTURE.bit());
                observations.append(format("Bridge ball center Y %.3f m; actual deck contact %s%n",
                    world.body(fixture.bridgeProbe).position(scratch).y,
                    contacts.stream().anyMatch(c -> c.surface().id() == fixture.bridge)));
            }
            case LANDSCAPE -> {
                var p = world.body(fixture.seamProbe).position(scratch);
                var surface = world.queries().surfaceBelow(fixture.seamProbe, 8, CollisionLayer.TERRAIN.bit());
                observations.append(format("Seam probe X -1.350 to %.3f m; Y %.3f m; support %s%n", p.x, p.y,
                    surface == null ? "absent" : surface.material().id()));
            }
            default -> { }
        }
    }

    private static String format(String pattern, Object... args) { return String.format(Locale.ROOT, pattern, args); }

    @Override public void dispose() {
        if (fly != null) fly.releaseLook();
        closeZone();
        if (font != null) font.dispose();
        if (batch != null) batch.dispose();
        if (modelBatch != null) modelBatch.dispose();
        if (lines != null) lines.dispose();
    }
}
