package village.dev;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;

import java.nio.file.Path;

public final class FrameCapture {
    private FrameCapture() {}

    public static void save(Path path) {
        var target = Gdx.files.absolute(path.toAbsolutePath().toString());
        target.parent().mkdirs();
        Pixmap buffer = Pixmap.createFromFrameBuffer(0, 0,
            Gdx.graphics.getBackBufferWidth(), Gdx.graphics.getBackBufferHeight());
        try {
            PixmapIO.writePNG(target, buffer, 6, true);
        } finally {
            buffer.dispose();
        }
    }
}
