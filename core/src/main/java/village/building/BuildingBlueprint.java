package village.building;

import java.util.ArrayList;
import java.util.List;

public final class BuildingBlueprint {
    public int schema = 1;
    public String id;
    public String name;
    public List<BuildingPartInstance> parts = new ArrayList<>();
    public List<BuildingFixtureInstance> fixtures = new ArrayList<>();
    public List<Deck> decks = new ArrayList<>();
    public BuildingAppearance appearance = new BuildingAppearance();

    public static class Rectangle {
        public float x, z, width, depth;

        boolean contains(float px, float pz) {
            return px >= x && pz >= z && px < x + width && pz < z + depth;
        }
    }

    /** The intended cover of a level and its deliberate voids. */
    public static final class Deck extends Rectangle {
        public float y;
        public List<Rectangle> holes = new ArrayList<>();
    }
}
