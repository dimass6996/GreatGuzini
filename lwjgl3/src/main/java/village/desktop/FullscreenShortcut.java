package village.desktop;

import com.badlogic.gdx.ApplicationListener;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;

/** Keeps the desktop shortcut independent of the scene's input processor. */
final class FullscreenShortcut implements ApplicationListener {
    private final ApplicationListener scene;
    private int windowWidth;
    private int windowHeight;

    FullscreenShortcut(ApplicationListener scene, int windowWidth, int windowHeight) {
        this.scene = scene;
        this.windowWidth = windowWidth;
        this.windowHeight = windowHeight;
    }

    @Override public void create() { scene.create(); }
    @Override public void resize(int width, int height) { scene.resize(width, height); }
    @Override public void pause() { scene.pause(); }
    @Override public void resume() { scene.resume(); }
    @Override public void dispose() { scene.dispose(); }

    @Override
    public void render() {
        if (Gdx.input.isKeyJustPressed(Input.Keys.F11)) toggleFullscreen();
        scene.render();
    }

    private void toggleFullscreen() {
        var graphics = Gdx.graphics;
        boolean cursorCaptured = Gdx.input.isCursorCatched();
        if (graphics.isFullscreen()) {
            graphics.setWindowedMode(windowWidth, windowHeight);
        } else {
            windowWidth = graphics.getWidth();
            windowHeight = graphics.getHeight();
            graphics.setFullscreenMode(graphics.getDisplayMode(graphics.getMonitor()));
        }
        if (Gdx.input.isCursorCatched() != cursorCaptured) Gdx.input.setCursorCatched(cursorCaptured);
    }
}
