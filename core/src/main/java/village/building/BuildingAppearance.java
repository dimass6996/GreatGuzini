package village.building;

import java.util.LinkedHashMap;
import java.util.List;

public final class BuildingAppearance {
    public LinkedHashMap<String, BuildingMaterialDefinition> slots = new LinkedHashMap<>();
    public LinkedHashMap<String, Finish> finishes = new LinkedHashMap<>();
    public List<FacadeGraphicLayer> graphics = List.of();

    public static final class Finish {
        public LinkedHashMap<String, BuildingMaterialDefinition> slots = new LinkedHashMap<>();
    }

    public BuildingMaterialDefinition material(String finish, String slot) {
        Finish custom = finishes.get(finish);
        return custom == null ? slots.get(slot) : custom.slots.getOrDefault(slot, slots.get(slot));
    }
}
