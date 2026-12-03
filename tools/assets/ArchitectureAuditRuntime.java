import com.badlogic.gdx.*;
import com.badlogic.gdx.backends.lwjgl3.*;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.environment.DirectionalLight;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.Disposable;
import net.mgsx.gltf.loaders.glb.GLBLoader;
import net.mgsx.gltf.loaders.gltf.GLTFLoader;
import net.mgsx.gltf.scene3d.attributes.PBRColorAttribute;
import net.mgsx.gltf.scene3d.scene.Scene;
import net.mgsx.gltf.scene3d.scene.SceneManager;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;

public class ArchitectureAuditRuntime extends ApplicationAdapter {
    static Path folder = Path.of("build/architecture-audit/runtime");

    public static void main(String[] args) {
        if (args.length > 0) folder = Path.of(args[0]);
        var config = new Lwjgl3ApplicationConfiguration();
        config.setTitle("VILLAGE architecture asset audit");
        config.setWindowedMode(320, 240);
        config.setInitialVisible(false);
        config.disableAudio(true);
        config.useVsync(false);
        new Lwjgl3Application(new ArchitectureAuditRuntime(), config);
    }

    @Override public void create() {
        var manager = new SceneManager();
        var camera = new PerspectiveCamera(45, 320, 240);
        var results = new ArrayList<String>();
        manager.setCamera(camera);
        manager.setAmbientLight(0.65f);
        manager.environment.add(new DirectionalLight().set(.8f, .8f, .8f, -1, -2, -1));
        System.out.println("GPU " + Gdx.gl.glGetString(GL20.GL_RENDERER));
        try {
            for (String line : Files.readAllLines(folder.resolve("runtime-input.tsv"))) {
                String[] input = line.split("\t", 2);
                String id = input[0], path = input[1];
                var file = Gdx.files.absolute(Path.of(path).toAbsolutePath().toString());
                Disposable asset = null;
                Scene scene = null;
                String phase = "load";
                try {
                    var model = path.endsWith(".gltf") ? new GLTFLoader().load(file) : new GLBLoader().load(file);
                    asset = model;
                    scene = new Scene(model.scene);
                    phase = "draw";
                    var box = scene.modelInstance.calculateBoundingBox(new BoundingBox());
                    var center = box.getCenter(new Vector3());
                    float radius = Math.max(.001f, box.getDimensions(new Vector3()).len());
                    if (scene.modelInstance.model.meshParts.isEmpty()) throw new IllegalStateException("Empty mesh");
                    camera.position.set(1, .7f, 1).nor().scl(radius * 1.5f).add(center);
                    camera.lookAt(center);
                    camera.near = radius * .005f;
                    camera.far = radius * 10;
                    camera.update();
                    manager.addScene(scene, false);
                    Gdx.gl.glViewport(0, 0, 320, 240);
                    Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT | GL20.GL_DEPTH_BUFFER_BIT);
                    manager.update(0f);
                    manager.renderColors();
                    int error = Gdx.gl.glGetError();
                    if (error != GL20.GL_NO_ERROR) throw new IllegalStateException("OpenGL error " + error);
                    String note = "";
                    if (id.equals("a0925")) {
                        var leaf = scene.modelInstance.getNode("door");
                        var original = leaf.parts.first().material;
                        var copy = new Material(original);
                        leaf.parts.first().material = copy;
                        var originalColor = original.get(PBRColorAttribute.class, PBRColorAttribute.BaseColorFactor);
                        Color before = originalColor == null ? null : new Color(originalColor.color);
                        copy.set(PBRColorAttribute.createBaseColorFactor(Color.RED));
                        if (originalColor != null && !originalColor.color.equals(before))
                            throw new IllegalStateException("Shared material was modified");
                        manager.update(0f);
                        manager.renderColors();
                        note = "isolated leaf RGB material override verified";
                    }
                    results.add(id + "\tdrawn\t" + scene.modelInstance.model.meshParts.size + "\t" + note);
                } catch (RuntimeException exception) {
                    results.add(id + "\t" + phase + "-error\t0\t" + exception.toString().replaceAll("[\\r\\n\\t]", " "));
                } finally {
                    if (scene != null) manager.removeScene(scene);
                    if (asset != null) asset.dispose();
                }
            }
            Files.write(folder.resolve("results.tsv"), results);
        } catch (Exception exception) {
            throw new RuntimeException(exception);
        } finally {
            manager.dispose();
        }
        Gdx.app.exit();
    }
}
