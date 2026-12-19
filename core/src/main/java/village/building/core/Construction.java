package village.building.core;


import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class Construction {
    private Construction() {}

    public record Grid(int x, int z) {
        public Grid add(int dx, int dz) { return new Grid(x + dx, z + dz); }
    }

    /** Half-metre cells and nodes use the same integer lattice. A cell denotes its southwest corner. */
    public record Area(int x, int z, int w, int d) {
        public int east() { return x + w; }
        public int south() { return z + d; }
        public boolean contains(Grid p) { return p.x >= x && p.x < east() && p.z >= z && p.z < south(); }
        public boolean encloses(Grid p) { return p.x >= x && p.x <= east() && p.z >= z && p.z <= south(); }
        public List<Grid> cells() {
            List<Grid> values = new ArrayList<>();
            for (int j = z; j < south(); j++) for (int i = x; i < east(); i++) values.add(new Grid(i,j));
            return values;
        }
    }

    public record Edge(Grid a, Grid b) {
        public Edge {
            if (a.x > b.x || a.x == b.x && a.z > b.z) {
                Grid t = a; a = b; b = t;
            }
        }
        public boolean alongX() { return a.z == b.z; }
        public boolean orthogonal() { return !a.equals(b) && (alongX() || a.x == b.x); }
        public int length() { return alongX() ? b.x - a.x : b.z - a.z; }
        public Grid at(int station) { return alongX() ? a.add(station,0) : a.add(0,station); }
        public int station(Grid p) { return alongX() ? p.x - a.x : p.z - a.z; }
        public boolean has(Grid p) {
            return (alongX() ? p.z == a.z : p.x == a.x) && station(p) >= 0 && station(p) <= length();
        }
    }

    public enum Dir {
        NORTH(0,-1), EAST(1,0), SOUTH(0,1), WEST(-1,0);
        public final int x,z;
        Dir(int x,int z) { this.x=x;this.z=z; }
        public Dir right() { return values()[(ordinal()+1)%4]; }
    }
    public enum DeckUse { ROOM, BALCONY, VERANDA, TERRACE }
    public enum Hole { WINDOW, PANORAMA, DOOR, GARAGE }
    public enum Motion { NONE, HINGE_LEFT, HINGE_RIGHT, LIFT }
    public enum Flight { STRAIGHT, TURN_RIGHT }
    public enum StairBay { TECHNICAL, STRAIGHT, COMPACT, CORNER, SWITCHBACK, MINI }
    public enum RoofForm { FLAT, GABLE, SHED }
    public enum Annex { GARAGE, VERANDA, EXTENSION }
    public enum Slot {
        EXTERIOR, INTERIOR, END, REVEAL, FLOOR, CEILING, FOUNDATION, ROOF, STRUCTURE,
        FRAME, GLASS, CASING, SILL, HARDWARE, LEAF
    }

    public sealed interface Element permits Level, Wall, Opening, Insert, Deck, Void, Foundation, Stair, Column, Rail, Roof, GablePanel, Access, Addition, Piece {
        String id();
        default List<String> depends() { return List.of(); }
    }
    public record Level(String id,int number) implements Element {}
    public record Wall(String id,int level,Edge edge,boolean exterior,int heightMm,int baseMm) implements Element {
        public Wall(String id,int level,Edge edge,boolean exterior) { this(id,level,edge,exterior,0,0); }
        public Wall(String id,int level,Edge edge,boolean exterior,int heightMm) {this(id,level,edge,exterior,heightMm,0);}
        public double base() {return BuildingStandard.mm(baseMm);}
        public double top(BuildingStandard s) {return heightMm==0?s.clear():base()+BuildingStandard.mm(heightMm);}
        public double height(BuildingStandard s) {return top(s)-base();}

    }
    public record Opening(String id,String wall,int along,int width,int sillMm,int heightMm,int mountMm,
                          Hole kind,Motion motion,int inward,boolean leaf,boolean open) implements Element {
        public Opening(String id,String wall,int along,int width,int sillMm,int heightMm,int mountMm,Hole kind,Motion motion,int inward) {
            this(id,wall,along,width,sillMm,heightMm,mountMm,kind,motion,inward,true,false);
        }
        public Opening withLeaf(boolean fitted,boolean opened) {
            return new Opening(id,wall,along,width,sillMm,heightMm,mountMm,kind,motion,inward,fitted,opened);
        }
        @Override public List<String> depends() { return List.of(wall); }
        public boolean passage() { return kind == Hole.DOOR || kind == Hole.GARAGE; }
    }
    public record Insert(String id,String opening,String asset) implements Element {
        @Override public List<String> depends() { return List.of(opening); }
    }
    public record Deck(String id,int level,Area area,DeckUse use,int offsetMm) implements Element {
        public Deck(String id,int level,Area area,DeckUse use) {this(id,level,area,use,0);}
    }
    public record Void(String id,String deck,Area area) implements Element {
        @Override public List<String> depends() { return List.of(deck); }
    }
    public record Foundation(String id,Area area) implements Element {}
    public record Stair(String id,int from,Grid start,Dir dir,int widthTicks,int risers,int treadMm,
                        Flight layout,int firstRisers,boolean rails,StairBay bay,int offsetMm) implements Element {
        public Stair(String id,int from,Grid start,Dir dir,int widthTicks,int risers,int treadMm,
                     Flight layout,int firstRisers,boolean rails,StairBay bay) {
            this(id,from,start,dir,widthTicks,risers,treadMm,layout,firstRisers,rails,bay,0);
        }
        public Stair(String id,int from,Grid start,Dir dir,int widthTicks,int risers,int treadMm,
                     Flight layout,int firstRisers,boolean rails) {
            this(id,from,start,dir,widthTicks,risers,treadMm,layout,firstRisers,rails,StairBay.TECHNICAL);
        }
    }
    public record Column(String id,int level,Grid at,String support,int heightMm) implements Element {
        public Column(String id,int level,Grid at,String support){this(id,level,at,support,0);}
        public double height(BuildingStandard s) {return heightMm==0?s.clear():BuildingStandard.mm(heightMm);}
        @Override public List<String> depends() { return List.of(support); }
    }
    public record Rail(String id,int level,Edge edge,String support) implements Element {
        @Override public List<String> depends() { return List.of(support); }
    }
    public record Roof(String id,int level,Area area,RoofForm form,Dir uphill,int riseMm,int overhangMm,
                       int thicknessMm,int liftMm) implements Element {
        public Roof(String id,int level,Area area,RoofForm form,Dir uphill,int riseMm,int overhangMm,int thicknessMm) {
            this(id,level,area,form,uphill,riseMm,overhangMm,thicknessMm,0);
        }
    }
    public record GablePanel(String id,String wall,String roof,Edge edge) implements Element {
        @Override public List<String> depends() {return List.of(wall,roof);}
    }
    public record Access(String id,String deck,Grid start,Dir up,int widthTicks,int lengthTicks,boolean ramp) implements Element {
        @Override public List<String> depends() { return List.of(deck); }
    }
    public record Addition(String id,Annex type,List<String> structure) implements Element {
        public Addition { structure=List.copyOf(structure); }
        @Override public List<String> depends() { return structure; }
    }

    /** Gameplay identity and installation data attached to the same authoritative blueprint. */
    public record Piece(String id,String definition,int level,Grid anchor,Dir direction,List<String> owned,String mount,
                        String variant) implements Element {
        public Piece(String id,String definition,int level,Grid anchor,Dir direction,List<String> owned,String mount) {
            this(id,definition,level,anchor,direction,owned,mount,"");
        }
        public Piece {
            owned=List.copyOf(owned);
            if(variant==null || !variant.matches("[a-zA-Z0-9._-]{0,96}"))
                throw new IllegalArgumentException("Invalid building variant ID");
        }
        @Override public List<String> depends() {
            if(mount==null || mount.isEmpty()) return owned;
            var ids=new ArrayList<>(owned);ids.add(mount);return List.copyOf(ids);
        }
    }

    public record Paint(String element,Slot slot,String rgb) {
        public Paint {
            if (rgb == null || !rgb.matches("[0-9a-fA-F]{6}")) throw new IllegalArgumentException("Expected six RGB digits");
        }
        public String key() { return element+":"+slot; }
        public int argb() { return (Integer.parseInt(rgb,16)<<8)|255; }
    }

    /** Facade axes are building axes. Negative and positive sides share a continuous metre origin per plane. */
    public record Bands(boolean xAxis,int planeTick,int side,int count,int angleDegrees,int phaseMm,int periodMm,int widthMm,String rgb) {
        public Bands {
            if (side!=1 && side!=-1 || count<1 || count>12 || periodMm<100 || widthMm<1 || widthMm>=periodMm
                || rgb==null || !rgb.matches("[0-9a-fA-F]{6}")) throw new IllegalArgumentException("Invalid facade bands");
        }
    }

    public record Blueprint(String id, long revision,int elevationMm,Map<String,Element> elements,
                            Map<String,Paint> paint,List<Bands> graphics) {
        public Blueprint {
            if (id==null || id.isBlank() || revision<0) throw new IllegalArgumentException("Invalid blueprint header");
            elements=Collections.unmodifiableMap(new LinkedHashMap<>(elements));
            paint=Collections.unmodifiableMap(new LinkedHashMap<>(paint));
            graphics=List.copyOf(graphics);
        }
        public static Blueprint empty(String name) { return new Blueprint(name,0,0,Map.of(),Map.of(),List.of()); }
        public <T extends Element> List<T> all(Class<T> type) {
            return elements.values().stream().filter(type::isInstance).map(type::cast).toList();
        }
        public <T extends Element> T get(String id,Class<T> type) {
            Element value=elements.get(id);
            return type.isInstance(value)?type.cast(value):null;
        }
    }

    /** One atomic edit. Servers can verify an expected revision before applying the same payload. */
    public record Command(long expectedRevision,List<Element> put,Set<String> remove,List<Paint> paint,List<Bands> graphics) {
        public Command {
            put=List.copyOf(put);remove=Set.copyOf(remove);paint=List.copyOf(paint);
            if (graphics!=null) graphics=List.copyOf(graphics);
        }
        public static Command place(Blueprint b,Element... items) {
            return new Command(b.revision,List.of(items),Set.of(),List.of(),null);
        }
        public static Command delete(Blueprint b,String id) {
            return new Command(b.revision,List.of(),Set.of(id),List.of(),null);
        }
    }
}
