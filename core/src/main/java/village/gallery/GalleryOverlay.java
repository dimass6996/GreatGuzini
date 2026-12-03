package village.gallery;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.math.Matrix4;
import village.assets.AssetCatalog.Asset;

import java.util.List;
import java.util.Locale;

final class GalleryOverlay implements AutoCloseable {
    private static final Color PAPER = Color.valueOf("f4f0e2");
    private static final Color INK = Color.valueOf("222a25");
    private static final Color QUIET = Color.valueOf("545d51");
    private static final Color RULE = Color.valueOf("d5d4c3");
    private static final Color ACTIVE = Color.valueOf("334d3c");
    private final SpriteBatch batch = new SpriteBatch();
    private final BitmapFont font = new BitmapFont(Gdx.files.classpath("fonts/red-hat-text.fnt"));
    private final Texture pixel;
    private final GlyphLayout measure = new GlyphLayout();
    private final Matrix4 projection = new Matrix4();
    private float scale;
    private float width;
    private float height;

    GalleryOverlay() {
        Pixmap white = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        white.setColor(Color.WHITE);
        white.fill();
        pixel = new Texture(white);
        white.dispose();
        font.getRegion().getTexture().setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
    }

    void resize(int actualWidth, int actualHeight) {
        scale = Math.min(actualWidth / 1040f, actualHeight / 650f);
        width = actualWidth / scale;
        height = actualHeight / scale;
        batch.setProjectionMatrix(projection.setToOrtho2D(0, 0, width, height));
    }

    int clickedCategory(int x, int y, List<String> categories) {
        if (y / scale < 59 || y / scale > 90) return -1;
        float left = 26;
        for (int i = 0; i < categories.size(); i++) {
            float tab = tabWidth(categories.get(i));
            if (x / scale >= left && x / scale < left + tab) return i;
            left += tab + 6;
        }
        return -1;
    }

    void render(List<String> categories, int category, List<Asset> assets, int current, int lod,
                boolean cool, int visible, int draws, boolean fixed, boolean eye) {
        batch.begin();
        rect(0, height - 101, width, 101, PAPER);
        rect(0, height - 102, width, 1, RULE);
        label("VILLAGE", 26, height - 22, 1.55f, INK);
        label("Asset Gallery", 26 + textWidth("VILLAGE", 1.55f) + 15, height - 27, 1.06f, QUIET);
        String stats = fixed ? "CONTROL VIEW  /  1 UNIT = 1 M" : String.format(Locale.ROOT,
            "%d FPS   /   %.2f ms   /   %d 3D draws   /   %d visible",
            Gdx.graphics.getFramesPerSecond(), Gdx.graphics.getDeltaTime() * 1000, draws, visible);
        labelRight(stats, width - 26, height - 28, 0.94f, QUIET);
        float left = 26;
        for (int i = 0; i < categories.size(); i++) {
            String name = categories.get(i);
            boolean active = i == category;
            float tab = tabWidth(name);
            rect(left, height - 88, tab, 29, active ? ACTIVE : Color.valueOf("e8e5d6"));
            label((i + 1) + "  " + name, left + 10, height - 67, 1f, active ? PAPER : INK);
            left += tab + 6;
        }
        labelRight(cool ? "COOL LIGHT" : "WARM SUN", width - 26, height - 68, 0.92f, QUIET);

        rect(0, 0, width, 121, PAPER);
        rect(0, 121, width, 1, RULE);
        Asset asset = assets.get(current);
        label(asset.name(), 26, 105, 1.39f, INK);
        label(asset.source().replace(" · ", " / "), 26, 78, 0.92f, QUIET);
        String size = String.format(Locale.ROOT, "%.2f x %.2f x %.2f m  /  %,d tris  /  LOD %d of %d",
            asset.width(), asset.height(), asset.depth(), asset.levelTriangles().get(lod), lod, asset.levels().size() - 1);
        labelRight(size, width - 26, 104, 0.98f, INK);
        int materialCount = asset.materials().size(), textures = asset.embeddedTextures();
        String materials = materialCount + (materialCount == 1 ? " material" : " materials")
            + "  /  " + textures + (textures == 1 ? " embedded texture" : " embedded textures");
        labelRight(materials, width - 26, 78, 0.89f, QUIET);

        rect(26, 58, width - 52, 1, RULE);
        label(String.join("   /   ", asset.materials()), 26, 49, 0.88f, ACTIVE);
        if (assets.size() > 1) {
            labelRight("[" + (current + 1) + " / " + assets.size() + "]", width - 26, 49, 0.91f, QUIET);
        }
        String actions = "WASD move   C toggle look   Q/E fly   +/- speed   G " + (eye ? "fly" : "eye level")
            + "   Tab select   Enter inspect   Home compare   L light   O LOD   F12 capture";
        label(actions, 26, 24, 0.87f, QUIET);
        batch.end();
    }

    private float tabWidth(String name) {
        return textWidth("0  " + name, 1f) + 22;
    }

    private void labelRight(String value, float x, float y, float size, Color color) {
        label(value, x - textWidth(value, size), y, size, color);
    }

    private float textWidth(String value, float size) {
        font.getData().setScale(size * 0.65f);
        measure.setText(font, value);
        return measure.width;
    }

    private void label(String value, float x, float y, float size, Color color) {
        font.getData().setScale(size * 0.65f);
        font.setColor(color);
        font.draw(batch, value, x, y);
    }

    private void rect(float x, float y, float w, float h, Color fill) {
        batch.setColor(fill);
        batch.draw(pixel, x, y, w, h);
        batch.setColor(Color.WHITE);
    }

    @Override
    public void close() {
        pixel.dispose();
        font.dispose();
        batch.dispose();
    }
}
