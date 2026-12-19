package village.building.art;

import village.building.core.BuildingStandard;
import village.building.core.CoreGeometry;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static village.building.core.Construction.*;

/** Open test assembly. Every constructive surface comes from the same blueprint as its collision. */
final class CountrysideStudy {
    static final CoreGeometry.Ground GROUND = (x, z) -> -.51;
    static final Map<String, String> MODELS = Map.of(
        "window", "countryside.window", "door", "countryside.door",
        "west-post", "countryside.post", "center-post", "countryside.post", "east-post", "countryside.post");

    static Blueprint plan(BuildingStandard standard) {
        Area left = new Area(0, 0, 6, 6);
        Area right = new Area(6, 0, 6, 6);
        Area half = new Area(6, 6, 6, 3);
        Edge rightEdge = edge(12, 0, 12, 6);
        var parts = new LinkedHashMap<String, Element>();
        for (Element part : List.of(
            new Level("ground", 0),
            new Foundation("left-footing", left), new Foundation("right-footing", right),
            new Foundation("half-footing", half),
            new Deck("left-floor", 0, left, DeckUse.ROOM), new Deck("right-floor", 0, right, DeckUse.ROOM),
            new Deck("half-floor", 0, half, DeckUse.VERANDA),
            new Wall("window-wall", 0, edge(0, 0, 6, 0), true),
            new Wall("entry-wall", 0, edge(6, 0, 12, 0), true),
            new Wall("solid-wall", 0, rightEdge, true),
            new Wall("half-wall", 0, edge(12, 6, 12, 9), true, 1500),
            new Opening("window", "window-wall", 2, 2, 760, 1790, 0, Hole.WINDOW, Motion.NONE, 1),
            new Opening("door", "entry-wall", 2, standard.doorWidthTicks(), 0, standard.doorHeightMm(),
                0, Hole.DOOR, Motion.HINGE_RIGHT, 1),
            new Access("entry-steps", "right-floor", new Grid(11, -3), Dir.SOUTH, 4, 3, false),
            new Column("west-post", 0, new Grid(0, 6), "left-floor"),
            new Column("center-post", 0, new Grid(6, 6), "right-floor"),
            new Column("east-post", 0, new Grid(12, 6), "right-floor"),
            new Roof("west-roof", 0, left, RoofForm.GABLE, Dir.SOUTH, 1140, 260, 185),
            new Roof("east-roof", 0, right, RoofForm.GABLE, Dir.SOUTH, 1140, 260, 185),
            new GablePanel("end-panel", "solid-wall", "east-roof", rightEdge))) {
            parts.put(part.id(), part);
        }
        Paint gable = new Paint("end-panel", Slot.EXTERIOR, "936B49");
        return new Blueprint("countryside-art-study", 0, 0, parts, Map.of(gable.key(), gable), List.of());
    }

    private static Edge edge(int x, int z, int endX, int endZ) {
        return new Edge(new Grid(x, z), new Grid(endX, endZ));
    }

    private CountrysideStudy() {}
}
