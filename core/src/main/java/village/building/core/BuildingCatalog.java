package village.building.core;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import static village.building.core.Construction.*;

/** Product definitions layered over the existing structural types and socket resolver. */
public final class BuildingCatalog {
    public enum Geometry { LOG, PANEL, BRICK, MODERN, CORRUGATED }

    public record Category(String name, List<StructuralType> types) {}
    public record StructuralType(String id, String label, int widthMm, int depthMm, int heightMm,
                                 String socket, String opening, List<Dir> rotations) {
        public String measure() {
            if (widthMm == 0) return "Fits host roof";
            if (heightMm == 0 && depthMm == 0) return metres(widthMm) + " wide";
            if (depthMm == 0) return metres(widthMm) + " x " + metres(heightMm);
            return metres(widthMm) + " x " + metres(depthMm)
                + (heightMm > 0 ? " × " + metres(heightMm) : "");
        }
        private static String metres(int mm) {
            return (mm % 1000 == 0 ? Integer.toString(mm/1000) : Double.toString(mm/1000.0)) + " m";
        }
    }
    public record Collection(String id, String name) {}
    public record Resource(String id, int quantity) {
        public Resource {
            if (id.isBlank() || quantity <= 0) throw new IllegalArgumentException("Invalid construction resource");
        }
    }
    public record Supply(Long costMinorUnits, Integer massGrams, int packCount, List<Resource> resources) {
        public Supply {
            if (packCount < 1 || costMinorUnits != null && costMinorUnits < 0 || massGrams != null && massGrams < 0)
                throw new IllegalArgumentException("Invalid construction supply data");
            resources = List.copyOf(resources);
        }
    }
    public record Finish(String id, String name, String material, String interior, String roof, Geometry geometry, boolean tintFittings) {}
    public record Variant(String id, StructuralType type, Collection collection, Finish finish, List<String> models, Supply supply) {}

    private final List<Category> categories;
    private final Map<String,List<Variant>> byType;
    private final Map<String,Variant> byId;
    private final Map<String,Variant> defaults;

    private BuildingCatalog(List<Category> categories, Map<String,List<Variant>> byType,
                            Map<String,Variant> byId, Map<String,Variant> defaults) {
        this.categories = List.copyOf(categories);
        this.byType = Map.copyOf(byType);
        this.byId = Map.copyOf(byId);
        this.defaults = Map.copyOf(defaults);
    }

    private static class Installed {
        static final BuildingCatalog CATALOG = load();
    }

    public static BuildingCatalog installed() { return Installed.CATALOG; }

    private static BuildingCatalog load() {
        try (var source = BuildingCatalog.class.getResourceAsStream("/building-catalog/catalog.json");
             var imported = BuildingCatalog.class.getResourceAsStream("/imported-architecture/catalog.json");
             var brick = BuildingCatalog.class.getResourceAsStream("/brick-collection/catalog.json");
             var highTech = BuildingCatalog.class.getResourceAsStream("/high-tech/catalog.json")) {
            var json = new JsonReader();
            var root = json.parse(Objects.requireNonNull(source));
            root.get("collections").addChild(json.parse(Objects.requireNonNull(imported)));
            root.get("collections").addChild(json.parse(Objects.requireNonNull(brick)));
            root.get("collections").addChild(json.parse(Objects.requireNonNull(highTech)));
            return read(root, BuildingStandard.load());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static BuildingCatalog read(JsonValue root, BuildingStandard standard) {
        var categories = new ArrayList<Category>();
        Map<String,StructuralType> types = new LinkedHashMap<>();
        for (var entry : root.get("categories")) {
            var members = new ArrayList<StructuralType>();
            for (String id : entry.get("types").asStringArray()) {
                var type = describe(PlayCatalog.Part.valueOf(id), standard);
                if (types.putIfAbsent(id,type) != null) throw new IllegalArgumentException("Repeated structural type "+id);
                members.add(type);
            }
            categories.add(new Category(entry.getString("name"),List.copyOf(members)));
        }
        if (types.size() != PlayCatalog.Part.values().length) throw new IllegalArgumentException("Incomplete structural catalog");
        Map<String,List<Variant>> byType = new LinkedHashMap<>();
        Map<String,Variant> byId = new LinkedHashMap<>(), defaults = new LinkedHashMap<>();
        for (var entry : root.get("collections")) {
            var collection = new Collection(key(entry.getString("id")),entry.getString("name"));
            Geometry geometry = Geometry.valueOf(entry.getString("geometry").toUpperCase(Locale.ROOT));
            var enabled = entry.get("types");
            var productTypes = enabled == null ? types.keySet() : List.of(enabled.asStringArray());
            for (var style : entry.get("styles")) {
                var finish = new Finish(key(style.getString("id")),style.getString("name"),style.getString("material"),
                    rgb(style.getString("interior")),rgb(style.getString("roof")),
                    Geometry.valueOf(style.getString("geometry",geometry.name()).toUpperCase(Locale.ROOT)),
                    style.getBoolean("tintFittings",entry.getBoolean("tintFittings",false)));
                var fittings = style.get("fittings") == null ? entry.get("fittings") : style.get("fittings");
                var offered = style.get("types");
                for (String typeId : offered == null ? productTypes : List.of(offered.asStringArray())) {
                    var type = Objects.requireNonNull(types.get(typeId), "Unknown structural type "+typeId);
                    var meshes = fittings == null ? null : fittings.get(typeId);
                    var supply = style.get("supply");
                    var offer = supply == null ? null : supply.get(typeId);
                    String id = collection.id()+"."+finish.id()+"."+typeId.toLowerCase(Locale.ROOT);
                    var variant = new Variant(id,type,collection,finish,meshes == null ? List.of() : List.of(meshes.asStringArray()),
                        supply(offer));
                    if (byId.putIfAbsent(id,variant) != null) throw new IllegalArgumentException("Repeated variant "+id);
                    byType.computeIfAbsent(typeId, k -> new ArrayList<>()).add(variant);
                    if (finish.id().equals(entry.getString("default"))) defaults.putIfAbsent(typeId, variant);
                }
            }
        }
        if (byType.size()!=types.size() || defaults.size()!=types.size()) throw new IllegalArgumentException("Missing default building variants");
        byType.replaceAll((id,list) -> List.copyOf(list));
        return new BuildingCatalog(categories,byType,byId,defaults);
    }

    private static Supply supply(JsonValue source) {
        if (source == null) return new Supply(null,null,1,List.of());
        var resources = new ArrayList<Resource>();
        if (source.has("resources")) for (var item : source.get("resources"))
            resources.add(new Resource(item.getString("id"), item.getInt("quantity")));
        return new Supply(source.has("costMinorUnits")?source.getLong("costMinorUnits"):null,
            source.has("massGrams")?source.getInt("massGrams"):null,source.getInt("packCount",1),resources);
    }

    private static String key(String id) {
        if (!id.matches("[a-z][a-z0-9-]{0,20}")) throw new IllegalArgumentException("Invalid catalog ID "+id);
        return id;
    }

    private static String rgb(String tint) {
        if (!tint.matches("[0-9a-fA-F]{6}")) throw new IllegalArgumentException("Invalid finish "+tint);
        return tint;
    }

    public List<Category> categories() { return categories; }
    public List<Variant> variants(String type) { return byType.getOrDefault(type,List.of()); }
    public Variant variant(String id) { return byId.get(id); }
    public Variant defaultVariant(String type) { return defaults.get(type); }

    /** Old and unavailable packs retain their original instance ID and render with the compatible default. */
    public Variant resolve(Piece piece) {
        var variant = variant(piece.variant());
        return variant != null && variant.type().id().equals(piece.definition()) ? variant : defaultVariant(piece.definition());
    }

    private static StructuralType describe(PlayCatalog.Part part, BuildingStandard s) {
        Area area = part.area(s,new Grid(0,0),Dir.SOUTH);
        int width = part.halves*PlayCatalog.HALF_MM, depth = 0, height = 0;
        switch (part.group) {
            case FOUNDATIONS, FLOORS, ROOFS -> {
                width=area.w()*s.tickMm();
                depth=area.d()*s.tickMm();
                if (part==PlayCatalog.Part.GABLE_PANEL) { width=0; depth=0; }
            }
            case WALLS -> height=part.lowWall()?PlayCatalog.HALF_MM:s.storeyMm()-s.slabMm();
            case STAIRS -> { width=area.w()*s.tickMm(); depth=area.d()*s.tickMm(); height=ModuleStairs.riseMm(s,part.bay); }
            case FITTINGS -> {
                width=(part==PlayCatalog.Part.GATE?s.garageWidthTicks():part==PlayCatalog.Part.PANORAMA?4:s.doorWidthTicks())*s.tickMm();
                height=switch(part) {
                    case GATE -> s.garageHeightMm();
                    case PANORAMA -> 2200;
                    case WINDOW -> 1790;
                    default -> s.doorHeightMm();
                };
            }
            case EXTRAS -> {
                if (part.socket==PlayCatalog.Socket.DECK_NODE) {
                    width=(int)(s.outerMm()*.8);
                    depth=width;
                    height=part==PlayCatalog.Part.HALF_COLUMN?PlayCatalog.HALF_MM:s.storeyMm()-s.slabMm();
                } else if (part==PlayCatalog.Part.RAMP || part==PlayCatalog.Part.STEPS) {
                    depth=part==PlayCatalog.Part.RAMP?PlayCatalog.MODULE_MM:PlayCatalog.HALF_MM;
                } else height=1020;
            }
        }
        return new StructuralType(part.name(),part.label,width,depth,height,part.socket.name(),
            part.aperture()==null?"":part.aperture().name(),List.of(Dir.values()));
    }
}
