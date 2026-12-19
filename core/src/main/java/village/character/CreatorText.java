package village.character;

import com.badlogic.gdx.Gdx;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Properties;

final class CreatorText {
    private static final Properties RUSSIAN = new Properties();

    static {
        try (var source = Gdx.files.classpath("character-creator/ru.properties").reader("UTF-8")) {
            RUSSIAN.load(source);
        } catch (IOException problem) {
            throw new UncheckedIOException(problem);
        }
    }

    private CreatorText() {}

    static String tr(String key) {
        var value = RUSSIAN.getProperty(key);
        if (value == null) throw new IllegalArgumentException("Missing creator translation " + key);
        return value;
    }
}
