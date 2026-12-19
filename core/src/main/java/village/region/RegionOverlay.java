package village.region;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;

import village.dev.LabHud;

import java.util.Locale;

final class RegionOverlay implements AutoCloseable {
    private static final Color PAPER = Color.valueOf("eeeadb");
    private static final Color INK = Color.valueOf("28352c");
    private static final Color GREEN = Color.valueOf("415c4a");
    private final BitmapFont font = new BitmapFont(Gdx.files.classpath("fonts/red-hat-text.fnt"));
    private final SpriteBatch batch = new SpriteBatch();
    private final Texture pixel;
    private final Matrix4 projection = new Matrix4();
    private final GlyphLayout measure = new GlyphLayout();
    private final Vector3 point = new Vector3();
    private float width, height;

    RegionOverlay() {
        var pixmap = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        pixmap.setColor(Color.WHITE);
        pixmap.fill();
        pixel = new Texture(pixmap);
        pixmap.dispose();
        font.getRegion().getTexture().setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
    }

    void resize(int w, int h) {
        var layout = LabHud.fit(w, h);
        width = layout.width();
        height = layout.height();
        batch.setProjectionMatrix(layout.project(projection));
    }

    void render(RegionDesign design, RegionGround ground, Camera camera, boolean map,
                String view, String cameraMode, float progress, int draws, int tiles, boolean fixed,
                String cliffPreset, int cliffDebug, boolean geologyReview, boolean geologyBaseline,
                boolean terrainReview, boolean vegetationVisible, String artMode, String supportReadout) {
        boolean cliffStudy = cliffPreset != null;
        batch.begin();
        bar(0, height - 46, width, 46, PAPER);
        label("VILLAGE", 22, height - 13, 0.94f, INK);
        String scene = !cliffStudy ? geologyReview ? (geologyBaseline ? "Geology / before" : "Geology review") : "Region review 1"
            : switch (cliffPreset) {
            case "original" -> "Cliff study";
            default -> "Cliff study / " + cliffPreset.replace('-', ' ');
        };
        if (terrainReview) scene = vegetationVisible ? "Landscape / vegetation" : "Landscape / bare terrain";
        if (artMode != null) scene = artMode.equals("art") ? "Environment Art" : "Environment Art / baseline";
        label(scene, 133, height - 15, 0.71f, GREEN);
        String mode = view.replace('-', ' ') + "   /   " + cameraMode;
        if (progress >= 0) mode += String.format(Locale.ROOT, "   %d%%", Math.round(progress * 100));
        right(mode, width - 22, height - 15, 0.70f, INK);
        String controls = geologyReview ? "Tab views   M map   G eye / fly   F4 geometry   C toggle look   F12 capture"
            : cliffStudy ? "Tab views   G eye / fly   F4 geometry   C toggle look   F12 capture"
                : "Tab views   M map   G eye / fly   1–3 route   C toggle look   F12 capture";
        if (terrainReview) controls = "Tab views   M map   G eye / fly   V vegetation   C toggle look   F12 capture";
        if (artMode != null) controls = "Tab views   G eye / fly   V vegetation   C toggle look   F12 capture";
        if (cliffDebug > 0) controls = "Cyan curve   Orange profiles   Purple module bounds   Green collision triangles";
        if (cliffDebug == 3) controls = "Green ground support   Cyan rear support   Red gap   Orange embed depth";
        String status = supportReadout != null ? supportReadout : fixed ? "2,920 × 2,720 m   /   NORTH = -Z" : String.format(Locale.ROOT,
            "%d FPS   %.1f ms   %d draws   %d tiles", Gdx.graphics.getFramesPerSecond(),
            Gdx.graphics.getDeltaTime() * 1000, draws, tiles);
        final float hintScale = .66f;
        boolean twoRows = textWidth(controls, hintScale) + textWidth(status, hintScale) + 60 > width;
        bar(0, 0, width, twoRows ? 50 : 33, PAPER);
        label(controls, 21, twoRows ? 42 : 22, hintScale, INK);
        right(status, width - 22, 22, hintScale, GREEN);
        if (map) labels(design, ground, camera);
        batch.end();
    }

    private void labels(RegionDesign design, RegionGround ground, Camera camera) {
        for (var lot : design.plots()) {
            var a = lot.area().center();
            tag(camera, a.x(), ground.height(a.x(), a.z()), a.z(), lot.id());
        }
        for (var site : design.sites()) {
            var a = site.area().center();
            tag(camera, a.x(), ground.height(a.x(), a.z()), a.z(), site.id());
        }
        for (var place : design.landmarks()) {
            var p = place.location();
            float markerShift = place.id().equals("PANORAMA") ? 62 : 0;
            tag(camera, p.x() + markerShift, p.y(), p.z() + markerShift, place.id());
        }
        point.set(0, 0, 0);
        camera.project(point, 0, 0, width, height);
        float x = Math.max(25, point.x - 55);
        label("N", x, height - 77, 0.74f, INK);
        float metres = 500 * width / camera.viewportWidth;
        bar(x, 58, metres, 3, INK);
        bar(x, 54, 2, 10, INK);
        bar(x + metres, 54, 2, 10, INK);
        label("500 m", x + 3, 79, 0.63f, INK);
    }

    private void tag(Camera camera, float x, float y, float z, String text) {
        point.set(x, y, z);
        camera.project(point, 0, 0, width, height);
        font.getData().setScale(0.55f);
        measure.setText(font, text);
        float left = point.x - (measure.width + 10) / 2;
        bar(left, point.y - 7, measure.width + 10, 17, PAPER);
        label(text, left + 5, point.y + 6, 0.55f, INK);
    }

    private void label(String value, float x, float y, float scale, Color color) {
        font.getData().setScale(scale);
        font.setColor(color);
        font.draw(batch, value, x, y);
    }

    private void right(String value, float x, float y, float scale, Color color) {
        label(value, x - textWidth(value, scale), y, scale, color);
    }

    private float textWidth(String value, float scale) {
        font.getData().setScale(scale);
        measure.setText(font, value);
        return measure.width;
    }

    private void bar(float x, float y, float w, float h, Color fill) {
        batch.setColor(fill);
        batch.draw(pixel, x, y, w, h);
        batch.setColor(Color.WHITE);
    }

    @Override public void close() {
        pixel.dispose();
        font.dispose();
        batch.dispose();
    }
}
