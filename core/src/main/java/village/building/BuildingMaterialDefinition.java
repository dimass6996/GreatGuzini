package village.building;

public final class BuildingMaterialDefinition {
    public enum Pattern { MATTE, SIDING, BRICK, STONE, STANDING_SEAM, BOARDS, SHINGLE, PAVING }

    public Pattern pattern = Pattern.MATTE;
    public String color = "ffffff";

    public BuildingMaterialDefinition() {}

    public BuildingMaterialDefinition(Pattern pattern, String color) {
        this.pattern = pattern;
        this.color = color;
    }
}
