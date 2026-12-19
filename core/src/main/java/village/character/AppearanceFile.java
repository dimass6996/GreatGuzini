package village.character;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonWriter;
import com.badlogic.gdx.utils.SerializationException;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.EnumMap;

import static village.character.CharacterAppearance.*;

/** Versioned, local snapshot used by the creator and future profile consumers. */
public final class AppearanceFile {
    private static final int VERSION=1;
    private AppearanceFile() {}

    public static String encode(CharacterAppearance value) {
        var buffer=new StringWriter();
        try (var json=new JsonWriter(buffer)) {
            json.object().set("version",VERSION).set("eyes",value.eyes()).object("measures");
            for (var key:Measure.values()) json.set(key.name(),value.get(key));
            json.pop().object("garments");
            for (var slot:Slot.values()) {
                var item=value.get(slot);
                json.object(slot.name()).set("id",item.id()).set("color",item.color()).set("trim",item.trim()).pop();
            }
            json.pop().pop();
        } catch (IOException impossible) { throw new IllegalStateException(impossible); }
        return new JsonReader().parse(buffer.toString()).prettyPrint(JsonWriter.OutputType.json,90)+"\n";
    }

    public static CharacterAppearance decode(String text) {
        var root=new JsonReader().parse(text);
        if (!root.isObject() || root.getInt("version",0)!=VERSION) throw new IllegalArgumentException("Unsupported appearance version");
        var sliders=new EnumMap<Measure,Float>(Measure.class);
        var items=new EnumMap<Slot,Garment>(Slot.class);
        var savedMeasures=root.get("measures");
        var savedGarments=root.get("garments");
        if (savedMeasures==null || !savedMeasures.isObject() || savedGarments==null || !savedGarments.isObject()) {
            throw new IllegalArgumentException("Incomplete appearance");
        }
        for (var key:Measure.values()) sliders.put(key,savedMeasures.getFloat(key.name(),0));
        for (var slot:Slot.values()) {
            var value=savedGarments.get(slot.name());
            if (value!=null) items.put(slot,new Garment(value.getString("id"),value.getString("color"),value.getString("trim")));
        }
        return new CharacterAppearance(sliders,items,root.getString("eyes",""));
    }

    public static CharacterAppearance read(Path path) throws IOException {
        try {
            return readOne(path);
        } catch (IOException primary) {
            try { return readOne(backup(path)); }
            catch (IOException recovery) {
                primary.addSuppressed(recovery);
                throw primary;
            }
        }
    }

    public static void write(Path path,CharacterAppearance value) throws IOException {
        var target=path.toAbsolutePath();
        Files.createDirectories(target.getParent());
        if (Files.isRegularFile(target)) {
            boolean valid=true;
            try { readOne(target); }
            catch(IOException invalid) { valid=false; }
            if (valid) store(backup(target),Files.readString(target));
        }
        store(target,encode(value));
    }

    private static CharacterAppearance readOne(Path path) throws IOException {
        if (Files.size(path)>65_536) throw new IOException("Appearance file is too large");
        try { return decode(Files.readString(path)); }
        catch (IllegalArgumentException | SerializationException e) { throw new IOException("Invalid appearance",e); }
    }

    private static Path backup(Path path) { return path.resolveSibling(path.getFileName()+".bak"); }

    static void store(Path path,String text) throws IOException {
        var tmp=Files.createTempFile(path.toAbsolutePath().getParent(),"appearance-", ".tmp");
        try {
            Files.writeString(tmp,text, StandardCharsets.UTF_8);
            try (var file=FileChannel.open(tmp,StandardOpenOption.WRITE)) { file.force(true); }
            try { Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) { Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(tmp); }
    }
}
