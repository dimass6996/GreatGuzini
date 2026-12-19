package village.building.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static village.building.core.Construction.*;

/** Technical blueprints exercising the same geometry and rules as editable player plans. */
public final class CoreExamples {
    public record Example(String name,Blueprint plan,CoreGeometry.Ground ground,double x,double z) {}
    private static final CoreGeometry.Ground FLAT=(x,z)->-.18;
    private static final CoreGeometry.Ground SLOPE=(x,z)->-.56+.026*x+.020*z;
    private final BuildingStandard s;
    private final Map<String,Element> parts=new LinkedHashMap<>();
    private final Map<String,Paint> finishes=new LinkedHashMap<>();
    private int next;

    private CoreExamples(BuildingStandard s) { this.s=s; }

    public static List<Example> all(BuildingStandard s) {
        return List.of(new CoreExamples(s).cottage(),new CoreExamples(s).twoStoreys(),new CoreExamples(s).corner(),
            new CoreExamples(s).modern(),new CoreExamples(s).estate());
    }

    private Example cottage() {
        put(new Level("ground",0));
        Area footprint=new Area(0,0,20,16);
        deck("floor",0,footprint,DeckUse.ROOM);
        var shell=rectangle(0,footprint);
        door(shell.getFirst(),4,1);
        String mount=hole("fit-window",shell.getFirst(),10,2,780,1790,Hole.WINDOW,1);
        put(new Insert("native-frame",mount,ArtContract.WINDOW_ASSET));
        hole(id(),shell.get(2),11,3,900,1180,Hole.WINDOW,-1);
        door(wall(0,0,8,20,8,false),8,1);
        roof(0,footprint,RoofForm.GABLE,Dir.SOUTH,2100,260);
        return done("A - Cottage",FLAT,5,4,List.of());
    }

    private Example twoStoreys() {
        Area footprint=new Area(0,0,24,20);
        for(int l=0;l<=1;l++) {
            put(new Level("level-"+l,l));
            deck("floor-"+l,l,footprint,DeckUse.ROOM);
            var border=rectangle(l,footprint);
            if(l==0) door(border.getFirst(),3,1);
            else hole(id(),border.getFirst(),5,4,850,1320,Hole.WINDOW,1);
            door(wall(l,0,15,24,15,false),17,1);
        }
        put(new Stair("main-stair",0,new Grid(15,4),Dir.SOUTH,3,17,250,Flight.STRAIGHT,8,true));
        roof(1,footprint,RoofForm.GABLE,Dir.SOUTH,2350,260);
        return done("B - Two storeys",FLAT,6,5,List.of());
    }

    private Example corner() {
        put(new Level("ground",0));
        Area first=new Area(0,0,20,14), second=new Area(0,14,10,10);
        deck("main-floor",0,first,DeckUse.ROOM);
        deck("wing-floor",0,second,DeckUse.ROOM);
        String front=wall(0,0,0,20,0,true);
        wall(0,20,0,20,14,true);
        wall(0,10,14,20,14,true);
        wall(0,10,14,10,24,true);
        wall(0,0,24,10,24,true);
        wall(0,0,0,0,24,true);
        door(front,3,1);
        hole(id(),front,10,5,840,1390,Hole.WINDOW,1);
        roof(0,first,RoofForm.GABLE,Dir.SOUTH,1800,0);
        roof(0,second,RoofForm.SHED,Dir.SOUTH,950,0);
        return done("C - L plan",FLAT,5,5,List.of());
    }

    private Example modern() {
        put(new Level("ground",0));put(new Level("upper",1));
        Area all=new Area(0,0,26,20), upper=new Area(0,0,18,16);
        deck("main-floor",0,all,DeckUse.ROOM);
        deck("upper-floor",1,upper,DeckUse.ROOM);
        deck("balcony",1,new Area(0,-2,18,2),DeckUse.BALCONY);
        String a=wall(0,0,0,12,0,true),b=wall(0,12,0,26,0,true);
        wall(0,0,0,0,20,true);wall(0,26,0,26,20,true);wall(0,0,20,26,20,true);
        door(a,3,1);
        hole(id(),b,7,6,230,2100,Hole.PANORAMA,1);
        var high=rectangle(1,upper);
        door(high.getFirst(),5,1);
        hole(id(),high.getFirst(),9,7,210,2120,Hole.PANORAMA,1);
        put(new Rail("balcony-guard",1,new Edge(new Grid(0,-2),new Grid(18,-2)),"balcony"));
        put(new Rail("balcony-east",1,new Edge(new Grid(18,-2),new Grid(18,0)),"balcony"));
        put(new Rail("balcony-west",1,new Edge(new Grid(0,-2),new Grid(0,0)),"balcony"));
        put(new Stair("turning-stair",0,new Grid(15,4),Dir.SOUTH,3,17,250,Flight.TURN_RIGHT,8,true));
        wall(0,18,0,18,20,false);
        door("wall-"+next,4,1);
        wall(0,0,16,18,16,false);
        door("wall-"+next,4,1);
        roof(1,upper,RoofForm.FLAT,Dir.EAST,0,0);
        roof(0,new Area(18,0,8,20),RoofForm.FLAT,Dir.EAST,0,0);
        roof(0,new Area(0,16,18,4),RoofForm.FLAT,Dir.SOUTH,0,0);
        for(String wall:List.of(a,b,high.getFirst())) {
            Paint paint=new Paint(wall,Slot.EXTERIOR,"272b31");
            finishes.put(paint.key(),paint);
        }
        return done("D - Modern",FLAT,6.5,4.7,List.of(new Bands(true,0,-1,3,48,3550,770,295,"f4f4f2")));
    }

    private Example estate() {
        put(new Level("ground",0));
        Area host=new Area(0,0,22,18), garage=new Area(22,0,11,14), porch=new Area(0,-5,17,5), wing=new Area(-8,8,8,10);
        deck("estate-floor",0,host,DeckUse.ROOM);
        deck("garage-floor",0,garage,DeckUse.ROOM);
        deck("porch-floor",0,porch,DeckUse.VERANDA);
        deck("annex-floor",0,wing,DeckUse.ROOM);
        String front=wall(0,0,0,22,0,true), garageDoor=wall(0,22,0,33,0,true);
        wall(0,33,0,33,14,true);wall(0,22,14,33,14,true);
        wall(0,22,14,22,18,true);wall(0,-8,18,22,18,true);
        wall(0,0,0,0,8,true);wall(0,-8,8,0,8,true);wall(0,-8,8,-8,18,true);
        String garagePartition=wall(0,22,0,22,14,false);
        door(garagePartition,10,-1);
        door(front,9,1);
        hole("vehicle-gate",garageDoor,2,s.garageWidthTicks(),0,s.garageHeightMm(),Hole.GARAGE,1);
        put(new Access("porch-stair","porch-floor",new Grid(12,-10),Dir.SOUTH,4,5,false));
        put(new Access("garage-ramp","garage-floor",new Grid(31,-6),Dir.SOUTH,8,6,true));
        for(Grid g:List.of(new Grid(0,-5),new Grid(17,-5))) put(new Column(id(),0,g,"porch-floor"));
        roof(0,host,RoofForm.FLAT,Dir.SOUTH,0,0);
        roof(0,garage,RoofForm.FLAT,Dir.SOUTH,0,0);
        roof(0,wing,RoofForm.FLAT,Dir.EAST,0,0);
        roof(0,porch,RoofForm.FLAT,Dir.SOUTH,0,0);
        put(new Addition("garage",Annex.GARAGE,List.of("garage-floor")));
        put(new Addition("veranda",Annex.VERANDA,List.of("porch-floor")));
        put(new Addition("extension",Annex.EXTENSION,List.of("annex-floor")));
        return done("E - Estate on slope",SLOPE,6,3,List.of());
    }

    private Example done(String name,CoreGeometry.Ground ground,double x,double z,List<Bands> graphics) {
        return new Example(name,ExplicitOpenings.fromLegacy(new Blueprint(name,0,0,parts,finishes,graphics)),ground,x,z);
    }

    private void deck(String name,int level,Area area,DeckUse use) {
        if(level==0) put(new Foundation(name+"-footing",area));
        put(new Deck(name,level,area,use));
    }
    private List<String> rectangle(int level,Area a) {
        return List.of(wall(level,a.x(),a.z(),a.east(),a.z(),true),wall(level,a.east(),a.z(),a.east(),a.south(),true),
            wall(level,a.x(),a.south(),a.east(),a.south(),true),wall(level,a.x(),a.z(),a.x(),a.south(),true));
    }
    private String wall(int l,int x,int z,int X,int Z,boolean outside) {
        String id="wall-"+(++next);
        put(new Wall(id,l,new Edge(new Grid(x,z),new Grid(X,Z)),outside));
        return id;
    }
    private void door(String wall,int at,int inside) {
        hole(id(),wall,at,s.doorWidthTicks(),0,s.doorHeightMm(),Hole.DOOR,inside);
    }
    private String hole(String id,String wall,int at,int w,int sill,int height,Hole kind,int inside) {
        var motion=switch(kind) {case DOOR -> Motion.HINGE_LEFT;case GARAGE -> Motion.LIFT;default -> Motion.NONE;};
        put(new Opening(id,wall,at,w,sill,height,0,kind,motion,inside));return id;
    }
    private void roof(int l,Area area,RoofForm form,Dir rise,int height,int eaves) {
        put(new Roof(id(),l,area,form,rise,height,eaves,180));
    }
    private String id() { return "part-"+(++next); }
    private void put(Element value) { parts.put(value.id(),value); }
}
