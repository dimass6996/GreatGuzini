package village.dev;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.math.Matrix4;

/** Lab overlays use 720p coordinates and expand the canvas on wider or taller screens. */
public record LabHud(float width, float height, float scale) {
    public static LabHud current() {
        return fit(Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
    }

    public static LabHud fit(int width, int height) {
        width = Math.max(1, width);
        height = Math.max(1, height);
        float scale = Math.min(width / 1280f, height / 720f);
        return new LabHud(width / scale, height / scale, scale);
    }

    public Matrix4 project(Matrix4 matrix) {
        return matrix.setToOrtho2D(0, 0, width, height);
    }

    public static BitmapFont font() {
        var font = new BitmapFont(Gdx.files.classpath("character-creator/text.fnt"));
        font.getData().setScale(.44f);
        smooth(font);
        return font;
    }

    public static void smooth(BitmapFont font) {
        font.getRegion().getTexture().setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
    }
}
