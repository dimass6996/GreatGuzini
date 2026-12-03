package village.assets;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import net.mgsx.gltf.loaders.glb.GLBLoader;
import net.mgsx.gltf.scene3d.scene.Scene;
import net.mgsx.gltf.scene3d.scene.SceneAsset;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

public final class ModelLibrary implements AutoCloseable {
    private final Path directory;
    private final Map<String, SceneAsset> loaded = new LinkedHashMap<>();

    public ModelLibrary(Path directory) {
        this.directory = directory.toAbsolutePath().normalize();
    }

    public Scene scene(String model) {
        return new Scene(loaded.computeIfAbsent(model, this::load).scene);
    }

    private SceneAsset load(String model) {
        Path path = directory.resolve(model).normalize();
        if (!directory.equals(path.getParent())) {
            throw new IllegalArgumentException("Expected a model filename: " + model);
        }
        FileHandle file = Gdx.files.absolute(path.toString());
        if (!file.exists()) {
            throw new IllegalStateException("Missing " + path + ". Run python3 tools/assets/pipeline.py prepare.");
        }
        return new GLBLoader().load(file);
    }

    @Override
    public void close() {
        loaded.values().forEach(SceneAsset::dispose);
        loaded.clear();
    }
}
