package village.physics;

import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.physics.bullet.DebugDrawer;

import static com.badlogic.gdx.physics.bullet.linearmath.btIDebugDraw.DebugDrawModes.*;

/** Owns GPU debug resources. Detach before disposing its world. */
public final class PhysicsDebugRenderer implements AutoCloseable {
    private final PhysicsWorld world;
    private final DebugDrawer drawer;

    public PhysicsDebugRenderer(PhysicsWorld world) {
        this.world = world;
        drawer = new DebugDrawer();
        world.nativeWorld.setDebugDrawer(drawer);
    }

    public void draw(Camera camera, boolean bounds) {
        draw(camera,DBG_DrawWireframe | (bounds ? DBG_DrawAabb : 0));
    }

    public void draw(Camera camera,int modes) {
        drawer.setDebugMode(modes);
        drawer.begin(camera);
        world.nativeWorld.debugDrawWorld();
        drawer.end();
    }

    @Override public void close() {
        world.nativeWorld.setDebugDrawer(null);
        drawer.dispose();
    }
}
