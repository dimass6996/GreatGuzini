package village.building.core;

import static village.building.core.Construction.*;

final class PlayCatalog {
    private PlayCatalog() {}

    static final int MODULE_MM=3000;
    static final int HALF_MM=MODULE_MM/2;
    static final int PLOT_TICKS=48;
    static final double REACH=6.5;

    enum Group { FOUNDATIONS, WALLS, FLOORS, STAIRS, ROOFS, FITTINGS, EXTRAS }
    enum Socket { GROUND, DECK_EDGE, DECK_TOP, WALL_TOP, OPENING, DECK_NODE, GABLE }
    enum Part {
        FOUNDATION("Square foundation / 3 x 3",Group.FOUNDATIONS,Socket.GROUND,2,2),
        HALF_FOUNDATION("Half foundation / 3 x 1.5",Group.FOUNDATIONS,Socket.GROUND,2,1),
        SMALL_FOUNDATION("Small foundation / 1.5 x 1.5",Group.FOUNDATIONS,Socket.GROUND,1,1),
        WALL("Full wall / 3 m",Group.WALLS,Socket.DECK_EDGE,2),
        HALF_WALL("Half-height wall / 3 m",Group.WALLS,Socket.DECK_EDGE,2),
        NARROW_WALL("Narrow wall / 1.5 m",Group.WALLS,Socket.DECK_EDGE,1),
        SMALL_WALL("Small wall / 1.5 m",Group.WALLS,Socket.DECK_EDGE,1),
        WINDOW_WALL("Window wall",Group.WALLS,Socket.DECK_EDGE,2),
        PANORAMA_WALL("Panoramic window wall",Group.WALLS,Socket.DECK_EDGE,2),
        DOOR_WALL("Doorway wall",Group.WALLS,Socket.DECK_EDGE,2),
        NARROW_DOOR_WALL("Narrow doorway wall",Group.WALLS,Socket.DECK_EDGE,1),
        GARAGE_WALL("Garage wall / 6 m",Group.WALLS,Socket.DECK_EDGE,4),
        FLOOR("Square floor / 3 x 3",Group.FLOORS,Socket.WALL_TOP,2,2),
        HALF_FLOOR("Half floor / 3 x 1.5",Group.FLOORS,Socket.WALL_TOP,2,1),
        SMALL_FLOOR("Small floor / 1.5 x 1.5",Group.FLOORS,Socket.WALL_TOP,1,1),
        STRAIGHT("Straight stair / 6 x 6 bay",StairBay.STRAIGHT),
        COMPACT("Compact turn / 3 x 3",StairBay.COMPACT),
        TURN("L stair / 6 x 6 bay",StairBay.CORNER),
        SWITCHBACK("U stair / 6 x 6 bay",StairBay.SWITCHBACK),
        MINI_STAIR("Mini stair / 1.5 m rise",StairBay.MINI),
        SHED("Sloped roof",Group.ROOFS,Socket.WALL_TOP,2,2),
        HALF_SHED("Half sloped roof",Group.ROOFS,Socket.WALL_TOP,1,2),
        FLAT("Flat roof",Group.ROOFS,Socket.WALL_TOP,2,2),
        HALF_FLAT("Half flat roof",Group.ROOFS,Socket.WALL_TOP,2,1),
        RIDGE("Ridge section",Group.ROOFS,Socket.WALL_TOP,2,2),
        GABLE_PANEL("Gable infill panel",Group.ROOFS,Socket.GABLE,0),
        WINDOW("Window frame",Group.FITTINGS,Socket.OPENING,0),
        PANORAMA("Panoramic glazing",Group.FITTINGS,Socket.OPENING,0),
        DOOR("Door leaf",Group.FITTINGS,Socket.OPENING,0),
        GATE("Garage gate",Group.FITTINGS,Socket.OPENING,0),
        COLUMN("Column",Group.EXTRAS,Socket.DECK_NODE,0),
        HALF_COLUMN("Half-height column",Group.EXTRAS,Socket.DECK_NODE,0),
        RAIL("Guard rail",Group.EXTRAS,Socket.DECK_EDGE,2),
        SHORT_RAIL("Half guard rail",Group.EXTRAS,Socket.DECK_EDGE,1),
        STEPS("Outside steps",Group.EXTRAS,Socket.DECK_EDGE,2),
        RAMP("Access ramp",Group.EXTRAS,Socket.DECK_EDGE,2);

        final String label;
        final Group group;
        final Socket socket;
        final int halves,depth;
        final StairBay bay;

        Part(String label,Group group,Socket socket,int halves) {this(label,group,socket,halves,0);}
        Part(String label,Group group,Socket socket,int halves,int depth) {
            this.label=label;this.group=group;this.socket=socket;this.halves=halves;this.depth=depth;bay=StairBay.TECHNICAL;
        }
        Part(String label,StairBay bay) {
            this.label=label;group=Group.STAIRS;socket=Socket.DECK_TOP;this.bay=bay;halves=depth=0;
        }
        Area area(BuildingStandard s,Grid origin,Dir direction) {
            if(group==Group.STAIRS) return ModuleStairs.footprint(s,origin,direction,bay);
            int h=half(s), w=Math.max(1,halves)*h,d=Math.max(1,depth)*h;
            return direction.x==0?new Area(origin.x(),origin.z(),w,d):new Area(origin.x(),origin.z(),d,w);
        }
        boolean lowWall(){return this==HALF_WALL || this==SMALL_WALL;}
        Hole aperture() {
            return switch(this) {
                case DOOR_WALL,NARROW_DOOR_WALL,DOOR->Hole.DOOR;
                case WINDOW_WALL,WINDOW->Hole.WINDOW;
                case GARAGE_WALL,GATE->Hole.GARAGE;
                case PANORAMA_WALL,PANORAMA->Hole.PANORAMA;
                default->null;
            };
        }
    }

    @FunctionalInterface interface Resources { boolean permits(Part part,BuildingCatalog.Variant variant); }
    static final Resources UNLIMITED=(part,variant)->true;

    static int module(BuildingStandard s) {return 2*half(s);}
    static int half(BuildingStandard s) {
        if(HALF_MM%s.tickMm()!=0) throw new IllegalStateException("Half module must align with inner grid");
        return HALF_MM/s.tickMm();
    }
    static boolean onGrid(BuildingStandard s,Grid p) {
        int h=half(s);
        return p.x()%h==0 && p.z()%h==0;
    }
}
