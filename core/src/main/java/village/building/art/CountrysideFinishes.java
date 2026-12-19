package village.building.art;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import net.mgsx.gltf.scene3d.attributes.PBRColorAttribute;
import com.badlogic.gdx.utils.JsonReader;
import net.mgsx.gltf.scene3d.attributes.PBRFloatAttribute;
import net.mgsx.gltf.scene3d.attributes.PBRTextureAttribute;
import village.render.Daylight;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class CountrysideFinishes implements AutoCloseable {
    enum Surface {
        TIMBER("timber", "timber-normal", "timber-mr", 1, 0),
        BOARDS("boards", "boards-normal", null, .73f, 0),
        STONE("stone", "stone-normal", null, .92f, 0),
        PLASTER("plaster", null, null, .95f, 0),
        METAL("metal", null, "metal-mr", 1, .53f),
        BRICK("architecture/brick", "architecture/brick-normal", null, .93f, 0),
        CONCRETE("architecture/concrete", "architecture/concrete-normal", null, .88f, 0),
        CLAY("architecture/clay", "architecture/clay-normal", null, .68f, .02f),
        STEEL("architecture/industrial-metal", null, "architecture/industrial-roughness", 1, .77f),
        PORCELAIN("architecture/porcelain-floor", "architecture/porcelain-normal", null, .68f, .05f),
        PLAIN(null, null, null, .85f, 0);

        final String color, normal, packed;
        final float roughness, metallic;

        Surface(String color, String normal, String packed, float roughness, float metallic) {
            this.color = color;
            this.normal = normal;
            this.packed = packed;
            this.roughness = roughness;
            this.metallic = metallic;
        }
    }

    record Wood(String id, String label, String timber, String frame, String trim, String deck, String ceiling, String end,
                String mortar, String foundation) {}
    record Library(List<Wood> woods, Map<String,Wood> palettes, String stone, String roof, String plaster) {
        Wood defaultWood() { return woods.get(1); }
    }

    static Library load() {
        try (var source = CountrysideFinishes.class.getResourceAsStream("/"+CountrysideCatalog.RESOURCES+"detail/materials.json")) {
            var config = new JsonReader().parse(source);
            var variants = new ArrayList<Wood>();
            var palettes = new LinkedHashMap<String,Wood>();
            for (var entry : config.get("woodVariants")) {
                var palette = readPalette(entry,config.get("stone").getString("tint"));
                variants.add(palette);
                palettes.put(palette.id(),palette);
            }
            try (var architecture = CountrysideFinishes.class.getResourceAsStream("/"+CountrysideCatalog.RESOURCES+"architecture/finishes.json")) {
                for (var entry : new JsonReader().parse(architecture)) {
                    var palette=readPalette(entry,config.get("stone").getString("tint"));
                    palettes.put(palette.id(),palette);
                }
            }
            return new Library(List.copyOf(variants), Map.copyOf(palettes), config.get("stone").getString("tint"),
                config.get("roof").getString("tint"), config.get("plaster").getString("tint"));
        } catch (java.io.IOException failure) {
            throw new java.io.UncheckedIOException(failure);
        }
    }

    private static Wood readPalette(com.badlogic.gdx.utils.JsonValue data,String stone) {
        return new Wood(data.getString("id"),data.getString("label"),data.getString("timber"),data.getString("frame"),
            data.getString("trim"),data.getString("deck"),data.getString("ceiling"),data.getString("end"),
            data.getString("mortar",data.getString("end")),data.getString("foundation",stone));
    }

    private record Key(String tint, Surface surface) {}
    private final Map<Key, Material> materials = new LinkedHashMap<>();
    private final Map<String, Texture> textures = new LinkedHashMap<>();

    Material get(String tint, Surface surface) {
        return materials.computeIfAbsent(new Key(tint, surface), key -> {
            Material material = Daylight.matte(tint);
            material.set(PBRFloatAttribute.createRoughness(surface.roughness), PBRFloatAttribute.createMetallic(surface.metallic));
            if (surface.color != null)
                material.set(PBRTextureAttribute.createBaseColorTexture(texture(surface.color)));
            if (surface.normal != null)
                material.set(PBRTextureAttribute.createNormalTexture(texture(surface.normal)));
            if (surface.packed != null)
                material.set(PBRTextureAttribute.createMetallicRoughnessTexture(texture(surface.packed)));
            return material;
        });
    }

    void recolor(ModelInstance instance, Wood original, Wood selected) {
        for (Material slot : instance.materials) {
            for (var entry : materials.entrySet()) {
                if (!slot.id.equals(entry.getValue().id)) continue;
                String tint = entry.getKey().tint();
                if (tint.equals(original.timber())) tint = selected.timber();
                else if (tint.equals(original.trim())) tint = selected.trim();
                else if (tint.equals(original.frame())) tint = selected.frame();
                else if (tint.equals(original.deck())) tint = selected.deck();
                else if (tint.equals(original.ceiling())) tint = selected.ceiling();
                else if (tint.equals(original.end())) tint = selected.end();
                slot.set(Daylight.matte(tint).get(PBRColorAttribute.BaseColorFactor));
                break;
            }
        }
    }

    void woodOnNative(ModelInstance instance, Wood variant) {
        for (Material slot : instance.materials) {
            String tint = switch (slot.id) {
                case "frame" -> variant.frame();
                case "leaf", "structure" -> variant.end();
                case "casing", "interior-trim" -> variant.trim();
                case "sill", "interior-stool", "molding-bead", "interior-bead" -> variant.timber();
                default -> null;
            };
            if (tint != null) {
                slot.set(Daylight.matte(tint).get(PBRColorAttribute.BaseColorFactor));
                slot.set(PBRTextureAttribute.createBaseColorTexture(texture("timber")));
            }
        }
    }

    private Texture texture(String file) {
        return textures.computeIfAbsent(file, name -> {
            Texture texture = new Texture(Gdx.files.classpath(CountrysideCatalog.RESOURCES+(name.contains("/")?name:"detail/"+name)+".png"), true);
            texture.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear);
            texture.setWrap(Texture.TextureWrap.Repeat, Texture.TextureWrap.Repeat);
            texture.setAnisotropicFilter(4);
            return texture;
        });
    }

    @Override public void close() {
        for (Texture texture : textures.values()) texture.dispose();
    }
}
