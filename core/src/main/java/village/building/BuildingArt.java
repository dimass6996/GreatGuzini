package village.building;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Presentation overlays share part IDs and all structural data with the construction kit. */
final class BuildingArt {
    record Style(String id,String label,float materialScale) {}
    record Variant(String model,BuildingPartDefinition.Bounds bounds,List<String> slots,int triangles) {}

    private final Map<String,Style> styles=new LinkedHashMap<>();
    private final Map<Style,Map<String,Variant>> versions=new LinkedHashMap<>();

    BuildingArt() {
        try(var stream=BuildingKit.resource("art/presets.json")) {
            for(JsonValue profile:new JsonReader().parse(stream).get("styles")) {
                var style=new Style(profile.getString("id"),profile.getString("label"),profile.getFloat("materialScale"));
                styles.put(style.id,style);
            }
        } catch(IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    Style style(String id) {
        Style value=styles.get(id);
        if(value==null) throw new IllegalArgumentException("Unknown architectural style "+id);
        return value;
    }

    List<BuildingAssembler.Placed> presentation(List<BuildingAssembler.Placed> structural,Style style) {
        if(style==null) return structural;
        var set=versions.computeIfAbsent(style,this::load);
        return structural.stream().map(placed->{
            var b=placed.definition();
            var variant=set.get(b.id());
            if(variant==null) return placed;
            var visual=new BuildingPartDefinition(b.id(),b.version(),b.type(),variant.model,b.dimensions(),b.pivot(),
                variant.bounds,b.orientations(),b.sockets(),b.collision(),variant.slots,b.movement(),b.opening(),b.support(),
                b.placement(),variant.triangles);
            return new BuildingAssembler.Placed(placed.instance(),visual);
        }).toList();
    }

    private Map<String,Variant> load(Style style) {
        try(var stream=BuildingKit.resource("art/"+style.id+"/variants.json")) {
            var json=new JsonReader().parse(stream);
            if(json.getInt("schema")!=1 || !style.id.equals(json.getString("id")))
                throw new IllegalArgumentException("Invalid presentation package for "+style.id);
            var variants=new LinkedHashMap<String,Variant>();
            for(JsonValue p:json.get("variants")) {
                variants.put(p.getString("id"),new Variant(p.getString("model"),BuildingKit.bounds(p),
                    List.of(p.get("slots").asStringArray()),p.getInt("triangles")));
            }
            return Map.copyOf(variants);
        } catch(IOException error) {
            throw new UncheckedIOException(error);
        }
    }
}
