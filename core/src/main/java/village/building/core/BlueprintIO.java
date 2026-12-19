package village.building.core;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.badlogic.gdx.utils.JsonWriter;

import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static village.building.core.Construction.*;
import village.building.core.Construction.Void;

public final class BlueprintIO {
    public static final int SCHEMA=6;

    private BlueprintIO() {}

    public record Saved(Blueprint plan,String site) {}

    public static String encode(Blueprint plan) { return encode(plan,null); }

    private static String encode(Blueprint plan,String site) {
        var root=new LinkedHashMap<String,Object>();
        root.put("schema",SCHEMA); root.put("id",plan.id()); root.put("revision",plan.revision());
        root.put("elevationMm",plan.elevationMm());
        if(site!=null) root.put("labSite",site);
        root.put("elements",plan.elements().values().stream().map(BlueprintIO::encode).toList());
        root.put("paint",plan.paint().values().stream().map(p->List.of(p.element(),p.slot().name(),p.rgb())).toList());
        root.put("graphics",plan.graphics().stream().map(b->List.of(b.xAxis(),b.planeTick(),b.side(),b.count(),
            b.angleDegrees(),b.phaseMm(),b.periodMm(),b.widthMm(),b.rgb())).toList());
        var target=new StringWriter();
        try(var writer=new JsonWriter(target)) {
            writer.setOutputType(JsonWriter.OutputType.json);
            write(writer,root);
        } catch(IOException error) {
            throw new UncheckedIOException(error);
        }
        return new JsonReader().parse(target.toString()).prettyPrint(JsonWriter.OutputType.json,120);
    }

    private static void write(JsonWriter writer,Object value) throws IOException {
        if(value instanceof Map<?,?> object) {
            writer.object();
            for(var item:object.entrySet()) {
                writer.name((String)item.getKey());
                write(writer,item.getValue());
            }
            writer.pop();
        } else if(value instanceof List<?> array) {
            writer.array();
            for(Object item:array) write(writer,item);
            writer.pop();
        } else writer.value(value);
    }

    private static List<?> grid(Grid a) { return List.of(a.x(),a.z()); }
    private static List<?> area(Area a) { return List.of(a.x(),a.z(),a.w(),a.d()); }
    private static List<?> edge(Edge e) { return List.of(grid(e.a()),grid(e.b())); }

    private static List<?> encode(Element e) {
        return switch(e) {
            case Level q -> List.of("level",q.id(),q.number());
            case Wall q -> List.of("wall",q.id(),q.level(),edge(q.edge()),q.exterior(),q.heightMm(),q.baseMm());
            case Opening q -> List.of("opening",q.id(),q.wall(),q.along(),q.width(),q.sillMm(),q.heightMm(),q.mountMm(),
                q.kind().name(),q.motion().name(),q.inward(),q.leaf(),q.open());
            case Insert q -> List.of("insert",q.id(),q.opening(),q.asset());
            case Deck q -> List.of("deck",q.id(),q.level(),area(q.area()),q.use().name(),q.offsetMm());
            case Void q -> List.of("void",q.id(),q.deck(),area(q.area()));
            case Foundation q -> List.of("foundation",q.id(),area(q.area()));
            case Stair q -> List.of("stair",q.id(),q.from(),grid(q.start()),q.dir().name(),q.widthTicks(),q.risers(),
                q.treadMm(),q.layout().name(),q.firstRisers(),q.rails(),q.bay().name(),q.offsetMm());
            case Column q -> List.of("column",q.id(),q.level(),grid(q.at()),q.support(),q.heightMm());
            case Rail q -> List.of("rail",q.id(),q.level(),edge(q.edge()),q.support());
            case Roof q -> List.of("roof",q.id(),q.level(),area(q.area()),q.form().name(),q.uphill().name(),
                q.riseMm(),q.overhangMm(),q.thicknessMm(),q.liftMm());
            case GablePanel q -> List.of("gable-panel",q.id(),q.wall(),q.roof(),edge(q.edge()));
            case Access q -> List.of("access",q.id(),q.deck(),grid(q.start()),q.up().name(),q.widthTicks(),q.lengthTicks(),q.ramp());
            case Piece q -> List.of("piece",q.id(),q.definition(),q.level(),grid(q.anchor()),q.direction().name(),q.owned(),q.mount(),q.variant());
            case Addition q -> List.of("addition",q.id(),q.type().name(),q.structure());
        };
    }

    public static Blueprint decode(String data) {
        return decode(new JsonReader().parse(data));
    }

    private static Blueprint decode(JsonValue d) {
        int schema=d.getInt("schema");
        if(schema<1 || schema>SCHEMA) throw new IllegalArgumentException("Unsupported construction format");
        Map<String,Element> elements=new LinkedHashMap<>();
        for(JsonValue a:d.get("elements")) {
            Element part=decodeElement(a);
            if(elements.putIfAbsent(part.id(),part)!=null) throw new IllegalArgumentException("Duplicate id "+part.id());
        }
        Map<String,Paint> paint=new LinkedHashMap<>();
        for(JsonValue a:d.get("paint")) {
            var p=new Paint(a.getString(0),Slot.valueOf(a.getString(1)),a.getString(2));
            if(paint.putIfAbsent(p.key(),p)!=null) throw new IllegalArgumentException("Duplicate finish "+p.key());
        }
        List<Bands> graphics=new ArrayList<>();
        for(JsonValue a:d.get("graphics")) graphics.add(new Bands(a.getBoolean(0),a.getInt(1),a.getInt(2),a.getInt(3),
            a.getInt(4),a.getInt(5),a.getInt(6),a.getInt(7),a.getString(8)));
        var blueprint=new Blueprint(d.getString("id"),d.getLong("revision"),d.getInt("elevationMm"),elements,paint,graphics);
        return schema==1?ExplicitOpenings.fromLegacy(blueprint):blueprint;
    }

    private static Grid readGrid(JsonValue v) { return new Grid(v.getInt(0),v.getInt(1)); }
    private static Area readArea(JsonValue v) { return new Area(v.getInt(0),v.getInt(1),v.getInt(2),v.getInt(3)); }
    private static Edge readEdge(JsonValue v) { return new Edge(readGrid(v.get(0)),readGrid(v.get(1))); }

    private static Element decodeElement(JsonValue a) {
        String id=a.getString(1);
        return switch(a.getString(0)) {
            case "level" -> new Level(id,a.getInt(2));
            case "wall" -> new Wall(id,a.getInt(2),readEdge(a.get(3)),a.getBoolean(4),a.size>5?a.getInt(5):0,a.size>6?a.getInt(6):0);
            case "opening" -> new Opening(id,a.getString(2),a.getInt(3),a.getInt(4),a.getInt(5),a.getInt(6),a.getInt(7),
                Hole.valueOf(a.getString(8)),Motion.valueOf(a.getString(9)),a.getInt(10),a.size<=11 || a.getBoolean(11),a.size>12 && a.getBoolean(12));
            case "insert" -> new Insert(id,a.getString(2),a.getString(3));
            case "deck" -> new Deck(id,a.getInt(2),readArea(a.get(3)),DeckUse.valueOf(a.getString(4)),a.size>5?a.getInt(5):0);
            case "void" -> new Void(id,a.getString(2),readArea(a.get(3)));
            case "foundation" -> new Foundation(id,readArea(a.get(2)));
            case "stair" -> new Stair(id,a.getInt(2),readGrid(a.get(3)),Dir.valueOf(a.getString(4)),a.getInt(5),
                a.getInt(6),a.getInt(7),Flight.valueOf(a.getString(8)),a.getInt(9),a.getBoolean(10),
                a.size>11?StairBay.valueOf(a.getString(11)):StairBay.TECHNICAL,a.size>12?a.getInt(12):0);
            case "column" -> new Column(id,a.getInt(2),readGrid(a.get(3)),a.getString(4),a.size>5?a.getInt(5):0);
            case "rail" -> new Rail(id,a.getInt(2),readEdge(a.get(3)),a.getString(4));
            case "roof" -> new Roof(id,a.getInt(2),readArea(a.get(3)),RoofForm.valueOf(a.getString(4)),Dir.valueOf(a.getString(5)),
                a.getInt(6),a.getInt(7),a.getInt(8),a.size>9?a.getInt(9):0);
            case "gable-panel" -> new GablePanel(id,a.getString(2),a.getString(3),readEdge(a.get(4)));
            case "access" -> new Access(id,a.getString(2),readGrid(a.get(3)),Dir.valueOf(a.getString(4)),a.getInt(5),a.getInt(6),a.getBoolean(7));
            case "piece" -> new Piece(id,a.getString(2),a.getInt(3),readGrid(a.get(4)),Dir.valueOf(a.getString(5)),List.of(a.get(6).asStringArray()),a.getString(7),a.size>8?a.getString(8):"");
            case "addition" -> new Addition(id,Annex.valueOf(a.getString(2)),List.of(a.get(3).asStringArray()));
            default -> throw new IllegalArgumentException("Unknown construction element "+a.getString(0));
        };
    }

    public static Blueprint load(Path path) throws IOException { return loadWithSite(path).plan(); }

    public static Saved loadWithSite(Path path) throws IOException {
        if(Files.size(path)>4*1024*1024) throw new IOException("Construction file exceeds 4 MiB");
        var data=new JsonReader().parse(Files.readString(path));
        return new Saved(decode(data),data.getString("labSite","flat"));
    }

    public static void save(Path path,Blueprint plan) throws IOException { save(path,plan,null); }

    public static void save(Path path,Blueprint plan,String site) throws IOException {
        Path full=path.toAbsolutePath();
        Files.createDirectories(full.getParent());
        Path temporary=Files.createTempFile(full.getParent(),".construction-", ".tmp");
        try {
            Files.writeString(temporary,encode(plan,site));
            Files.move(temporary,full,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
