package village.character;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/** Transportable appearance. All sliders use a signed, bounded offset from the approved asset. */
public record CharacterAppearance(Map<Measure, Float> measures, Map<Slot, Garment> garments, String eyes) {
    public enum Category {
        BODY("Body"), HEAD("Head"), FACE("Face"), HAIR("Hair"), WEAR("Wardrobe");
        public final String title;
        Category(String title) { this.title = title; }
    }

    public enum Slot {
        FACIAL("Moustaches"), HAIR("Hair"), HAT("Hats"), UPPER("Tops"), LOWER("Bottoms"), SHOES("Shoes");
        public final String label;
        Slot(String label) { this.label = label; }
        Category category() { return this == FACIAL || this == HAIR ? Category.HAIR : Category.WEAR; }
    }

    public enum Measure {
        HEIGHT(Category.BODY,"Height"), MASS(Category.BODY,"Fullness"),
        TORSO_WIDTH(Category.BODY,"Torso width"), TORSO_DEPTH(Category.BODY,"Torso depth"),
        BELLY(Category.BODY,"Belly"), SHOULDERS(Category.BODY,"Shoulder width"),
        ARM_LENGTH(Category.BODY,"Arm length"), ARM_WIDTH(Category.BODY,"Arm thickness"),
        HAND_SIZE(Category.BODY,"Hand size"), LEG_LENGTH(Category.BODY,"Leg length"),
        LEG_WIDTH(Category.BODY,"Leg thickness"), FOOT_SIZE(Category.BODY,"Foot size"),

        HEAD_SIZE(Category.HEAD,"Head size"), HEAD_WIDTH(Category.HEAD,"Head width"),
        HEAD_HEIGHT(Category.HEAD,"Head height"), ROUNDNESS(Category.HEAD,"Roundness"),
        CHEEKS(Category.HEAD,"Cheeks"), CHIN(Category.HEAD,"Chin"),
        EAR_SIZE(Category.HEAD,"Ear size"), EAR_HEIGHT(Category.HEAD,"Ear height"),
        EAR_SPREAD(Category.HEAD,"Ear spread"),

        NOSE_SIZE(Category.FACE,"Nose size"), NOSE_WIDTH(Category.FACE,"Nose width"),
        NOSE_LENGTH(Category.FACE,"Nose length"), NOSE_HEIGHT(Category.FACE,"Nose height"),
        EYE_LEFT(Category.FACE,"Left eye size"), EYE_RIGHT(Category.FACE,"Right eye size"),
        EYE_SPACING(Category.FACE,"Eye spacing"), EYE_HEIGHT(Category.FACE,"Eye height"),
        EYE_TILT(Category.FACE,"Eye tilt"), PUPIL(Category.FACE,"Pupil size"),
        BROW_SIZE(Category.FACE,"Brow size"), BROW_TILT(Category.FACE,"Brow tilt"),
        MOUTH_WIDTH(Category.FACE,"Mouth width"), SMILE(Category.FACE,"Smile"),
        MOUSTACHE_SIZE(Category.HAIR,"Moustache size");

        public final Category category;
        public final String label;
        Measure(Category category, String label) { this.category = category; this.label = label; }
    }

    public record Garment(String id, String color, String trim) {
        public Garment {
            Objects.requireNonNull(id);
            if (!id.matches("[a-z0-9-]{0,64}")) throw new IllegalArgumentException("Invalid item ID");
            color = checkColor(color, false);
            trim = checkColor(trim, false);
        }
    }

    public CharacterAppearance {
        EnumMap<Measure,Float> clean = new EnumMap<>(Measure.class);
        measures.forEach((key,value) -> {
            if (!Float.isFinite(value) || Math.abs(value) > 1) throw new IllegalArgumentException(key.name());
            if (value != 0) clean.put(key,value);
        });
        measures = Map.copyOf(clean);
        var slots = new EnumMap<Slot,Garment>(Slot.class);
        for (var slot:Slot.values()) slots.put(slot,new Garment("","ffffff","ffffff"));
        slots.putAll(garments);
        garments=Map.copyOf(slots);
        eyes = checkColor(eyes,true);
    }

    public float get(Measure measure) { return measures.getOrDefault(measure,0f); }
    public Garment get(Slot slot) { return garments.getOrDefault(slot,new Garment("","ffffff","ffffff")); }

    public CharacterAppearance with(Measure key, float value) {
        var next = new EnumMap<Measure,Float>(Measure.class);
        next.putAll(measures);
        next.put(key,value);
        return new CharacterAppearance(next,garments,eyes);
    }

    public CharacterAppearance with(Slot slot, Garment item) {
        var next = new EnumMap<Slot,Garment>(Slot.class);
        next.putAll(garments);
        next.put(slot,item);
        return new CharacterAppearance(measures,next,eyes);
    }

    public CharacterAppearance withEyes(String value) {
        return new CharacterAppearance(measures,garments,value);
    }

    public CharacterAppearance reset(Category category, CharacterAppearance defaults) {
        var sliders=new EnumMap<Measure,Float>(Measure.class);
        sliders.putAll(measures);
        sliders.keySet().removeIf(m -> m.category==category);
        var items=new EnumMap<Slot,Garment>(Slot.class);
        items.putAll(garments);
        for (Slot slot: Slot.values()) if (slot.category()==category) items.put(slot, defaults.get(slot));
        return new CharacterAppearance(sliders,items,category==Category.FACE?defaults.eyes:eyes);
    }

    private static String checkColor(String color,boolean original) {
        Objects.requireNonNull(color);
        if (original && color.isEmpty()) return color;
        if (!color.matches("[0-9a-fA-F]{6}")) throw new IllegalArgumentException("Invalid color");
        return color.toLowerCase(java.util.Locale.ROOT);
    }
}
