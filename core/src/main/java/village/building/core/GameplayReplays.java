package village.building.core;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

import static com.badlogic.gdx.Input.Keys.*;
import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;
import static village.building.core.PlayCatalog.*;

final class GameplayReplays {
    private final GameplayBuildingLab lab;
    private final BuildingStandard s;
    private final Path output;
    private final int k;
    private final GameplayBuildingLab.Review review;
    @FunctionalInterface interface Finishes { String choose(Part part,int level,int x,int z); }
    private Finishes finishes;
    private boolean mixed;
    private final List<String> log=new ArrayList<>();
    private String name;
    private int accepted,denied;

    GameplayReplays(GameplayBuildingLab lab,BuildingStandard s,Path output,GameplayBuildingLab.Review review) {
        this.lab=lab;this.s=s;this.output=output;this.review=review;k=module(s);
    }

    String name() {return name;}
    boolean prepare(int index) {
        if(review==GameplayBuildingLab.Review.HIGH_TECH_LAB) {
            if(index<4) {
                lab.showHighTechHouse(index);
                name="restored-house-"+(index+1);
            } else {
                int specimen=index-4;
                if(specimen>=lab.studySize()) return false;
                lab.studyView(specimen);
                name=String.format(Locale.ROOT,"piece-%02d",specimen+1);
            }
            return true;
        }
        if(review==GameplayBuildingLab.Review.HIGH_TECH_BUILD || review==GameplayBuildingLab.Review.HIGH_TECH_BASELINE)
            return highTech(index);
        if(review==GameplayBuildingLab.Review.BRICK_BUILD) return hearth(index);
        if(review==GameplayBuildingLab.Review.BRICK_LAB) {
            int directionsStart=7;
            int exhibit=index<directionsStart?index:directionsStart+(index-directionsStart)/3;
            if(exhibit>=lab.studySize()) return false;
            lab.studyView(exhibit);
            if(index>=directionsStart) lab.studyAngle((index-directionsStart)%3);
            name=lab.studyName();
            return true;
        }
        if(review==GameplayBuildingLab.Review.IMPORT_BUILD || review==GameplayBuildingLab.Review.IMPORT_BASELINE)
            return imported(index);
        if(review==GameplayBuildingLab.Review.IMPORT_RESTORE) return importedRestore(index);
        if(review==GameplayBuildingLab.Review.IMPORT_LAB) {
            if(index>=lab.studySize()) return false;
            name=String.format(Locale.ROOT,"exhibit-%02d",index+1);
            lab.studyView(index);
            return true;
        }
        if(review==GameplayBuildingLab.Review.CATALOG_BUILD) return catalog(index);
        if(review==GameplayBuildingLab.Review.CATALOG_RESTORE) return restored(index);
        if(review==GameplayBuildingLab.Review.COLLECTION_BUILD) return collections(index);
        if(review==GameplayBuildingLab.Review.COLLECTION_RESTORE) return restored(index);
        if(review==GameplayBuildingLab.Review.COLLECTION_STUDY) return collectionStudy(index);
        switch(index) {
            case 0 -> {name="00-empty";lab.lookAt(new V(35,0,85));}
            case 1 -> {name="01-foundation-preview";target(Part.FOUNDATION,0,0,0,null,null,true);}
            case 2 -> {name="02-catalog";input().keyDown(Q);}
            case 3 -> {
                name="03-house-a";
                input().keyDown(Q);
                a(0,0,true,true);
            }
            case 4 -> {
                name="04-window-rejected";
                Edge e=edge(9,0,9,6);
                blocked(Part.WALL,0,e,null,"Wall junction occupies an opening");
            }
            case 5 -> {
                name="05-annex";
                removeWall(edge(0,0,0,6));
                foundation(-k,0);
                boundary(Part.WALL,0,-k,0,0,0);
                boundary(Part.WALL,0,-k,0,-k,k);
                boundary(Part.WINDOW_WALL,0,-k,k,0,k);
                roof(-k,0,0);
                view(new V(-1.1,0,1.5),new V(1,1.2,1.5));
                walkTo(new V(1.0,0,1.5));
                if(lab.player().feet().x()<.8) throw new IllegalStateException("Annex connection is impassable");
                mark("C annex assembled; walked through the opened shared edge");
                view(new V(-4.8,ground(-4.8,-3.6),-3.6),new V(-1.3,1.3,1.3));
            }
            case 6 -> {
                name="06-upper-stair";
                b(24,0);
            }
            case 7 -> {
                name="07-two-houses-performance";
                lab.selectByInput(Part.FOUNDATION);
                view(new V(9,ground(9,-14),-14),new V(7.6,1.65,4.0));
                mark("A/C + B coexist in the same blueprint");
            }
            case 8 -> {
                name="08-slope";
                saveRestore();
                lab.reset(true);
                foundation(0,0);foundation(k,0);foundation(0,k);foundation(k,k);
                put(Part.RAMP,0,0,0,edge(0,0,k,0),null);
                boundary(Part.DOOR_WALL,0,0,0,k,0);
                if(lab.construction().world().bodies().stream().filter(b->b.function()==Function.FOOTING).count()<80)
                    throw new IllegalStateException("Slope plot needs supported footings beneath adjacent modules");
                view(new V(1.5,ground(1.5,-3.17),-3.17),new V(1.5,.9,1.3));
                walkTo(new V(1.5,0,.7));
                if(lab.player().feet().z()<.5 || Math.abs(lab.player().feet().y())>.02)
                    throw new IllegalStateException("Slope access is impassable: "+lab.player().feet());
                mark("D linked slope footings and walked up the ramp");
                lab.selectByInput(Part.WINDOW);
                view(new V(-2.2,ground(-2.2,-4.5),-4.5),new V(1,1,1.3));
            }
            case 9 -> {
                name="09-no-bearing";
                lab.reset(false);
                foundation(0,0);
                blocked(Part.FLAT,0,null,new Grid(0,0),"Needs a wall, column or adjacent supported module");
                foundation(-k,0);
                boundary(Part.WALL,0,-k,0,0,0);
                view(new V(-1.5,0,1.9),new V(-1.5,0,1.3));
                long revision=lab.construction().plan().revision();
                input().keyDown(X);
                if(revision!=lab.construction().plan().revision() || !lab.notice().contains("floor"))
                    throw new IllegalStateException("Expected denial of load-bearing foundation removal: "+lab.notice());
                denied++;mark("E rejected supporting foundation removal: "+lab.notice());
                blocked(Part.FLAT,0,null,new Grid(0,0),"Needs a wall, column or adjacent supported module");
                view(new V(1.5,ground(1.5,-2.8),-2.8),new V(1.5,2.77,1.5));
            }
            case 10,11,12,13 -> {
                var layout=List.of(Part.STRAIGHT,Part.COMPACT,Part.TURN,Part.SWITCHBACK).get(index-10);
                var sample=StairGallery.sample(s,layout,Dir.SOUTH);
                name="top-"+layout.name().toLowerCase(Locale.ROOT);
                lab.diagnostics(sample.plan(),sample.bay());
            }
            case 14 -> {
                name="10-slab-rejected-at-stair";
                lab.reset(false);
                try {lab.file(false,output.resolve("verified-blueprint.json"));}
                catch(IOException ex) {throw new java.io.UncheckedIOException(ex);}
                Grid tile=new Grid(24+k+half(s),k);
                blocked(Part.SMALL_FLOOR,1,null,tile,"Stair clearance blocked by a slab");
                StairLayout stair=lab.construction().world().stairs().values().iterator().next();
                view(stair.top(),new V(s.m(tile.x())+.75,2.93,s.m(tile.z())+.75));
                boolean framed=false;
                for(int i=0;i<lab.choices().size();i++) {
                    var q=lab.pending();
                    if(q!=null && q.snap()!=null && q.snap().anchor().equals(tile) && q.snap().level()==1
                        && q.reason().contains("Stair clearance blocked")) {framed=true;break;}
                    input().scrolled(0,1);
                }
                if(!framed) throw new IllegalStateException("Upper landing camera cannot see the blocked slab socket");
            }
            case 15 -> {
                name="roof-three-bays-open";
                lab.reset(false);
                bases(0,0,3,2);
                shell(0,0,3,2,0,false);
                for(int row=0;row<2;row++) {
                    put(Part.SHED,0,0,row*k,null,Dir.EAST);
                    put(Part.SHED,0,2*k,row*k,null,Dir.WEST);
                    put(Part.RIDGE,0,k,row*k,null,Dir.EAST);
                }
                var resulting=lab.construction().plan().all(Roof.class);
                if(resulting.stream().filter(r->r.liftMm()==1100 && r.riseMm()==550).count()!=2
                    || !lab.construction().world().closures().isEmpty())
                    throw new IllegalStateException("Expected continuous elevated ridge with open gable ends");
                lab.selectByInput(Part.GATE);
                roofView();
                mark("Three-bay roof across two rows: slopes and raised ridge joined, the ends remained open");
            }
            case 16 -> {
                name="roof-three-bays-finished";
                var before=lab.construction().plan().all(Roof.class);
                for(int i=0;i<3;i++) {
                    Edge e=edge(i*k,0,(i+1)*k,0);
                    put(Part.GABLE_PANEL,0,i*k,0,e,null);
                }
                view(new V(4.5,ground(4.5,-2.8),-2.8),new V(4.5,3.55,0));
                input().keyDown(P);
                if(!lab.notice().equals("Gable panel finish changed") || !before.equals(lab.construction().plan().all(Roof.class))
                    || lab.construction().world().closures().size()!=3)
                    throw new IllegalStateException("Gable must be independently placed and finished: "+lab.notice());
                lab.selectByInput(Part.GATE);
                roofView();
                mark("Placed three independent gable panels and changed the center panel finish without editing the roof");
            }
            case 17 -> {
                if(!lab.countrysideArt()) {writeLog();return false;}
                name="17-joinery-wall";
                lab.reset(false);
                bases(0,0,2,1);
                Edge door=edge(0,0,2*k,0);
                boundary(Part.GARAGE_WALL,0,0,0,2*k,0);
                boundary(Part.PANORAMA_WALL,0,2*k,0,2*k,k);
                put(Part.GATE,0,0,0,door,null);
                put(Part.PANORAMA,0,2*k,0,edge(2*k,0,2*k,k),null);
                view(new V(8.7,ground(8.7,-5.7),-5.7),new V(3.1,1.08,1.1));
                mark("Countryside wide glazing and garage leaf mounted via the normal build menu");
            }
            case 18 -> {
                name="18-joinery-open";
                view(new V(3,ground(3,-2.5),-2.5),new V(3,1.1,0));
                input().keyDown(F);
                if(!lab.notice().equals("Door open")) throw new IllegalStateException("Garage did not open: "+lab.notice());
                walkTo(new V(3,0,.8));
                if(lab.player().feet().z()<.5) throw new IllegalStateException("Garage entry blocked");
                view(new V(8.7,ground(8.7,-5.7),-5.7),new V(3.1,1.08,1.1));
            }
            case 19 -> {
                name="19-half-module-patio";
                lab.reset(false);
                int h=half(s);
                put(Part.HALF_FOUNDATION,0,0,0,null,Dir.SOUTH);
                put(Part.SMALL_FOUNDATION,0,k,0,null,Dir.SOUTH);
                boundary(Part.HALF_WALL,0,0,h,k,h);
                boundary(Part.SMALL_WALL,0,0,0,0,h);
                boundary(Part.SHORT_RAIL,0,k,h,k+h,h);
                boundary(Part.NARROW_DOOR_WALL,0,k,0,k+h,0);
                put(Part.DOOR,0,k,0,edge(k,0,k+h,0),null);
                put(Part.STEPS,0,0,0,edge(0,0,k,0),null);
                lab.selectByInput(Part.GABLE_PANEL);
                view(new V(6.7,ground(6.7,-5.4),-5.4),new V(2.4,.85,.85));
            }
            default -> {writeLog();return false;}
        }
        return true;
    }

    private boolean collectionStudy(int step) {
        if(step>=3) {writeLog();return false;}
        lab.reset(false);
        String style=List.of("terracotta","graphite","teal").get(step);
        name=List.of("classic-fragment","modern-fragment","industrial-fragment").get(step);
        finishes=(part,level,x,z)->style;
        bases(0,0,2,1);
        boundary(Part.WINDOW_WALL,0,0,0,k,0);
        boundary(Part.DOOR_WALL,0,k,0,2*k,0);
        boundary(Part.WALL,0,0,0,0,k);
        if(step==1) {roof(0,0,0);roof(k,0,0);}
        else put(Part.SHED,0,0,0,null,Dir.EAST);
        opening(Part.WINDOW,0,0);
        opening(Part.DOOR,k,0);
        lab.selectByInput(Part.GABLE_PANEL);
        view(new V(-2.6,1.35,-5.4),new V(3,1.6,1.1));
        return true;
    }

    private static final String COLLECTION_BLUEPRINT="collection-blueprint.json";

    private boolean collections(int step) {
        try {
            switch(step) {
                case 0 -> {name="00-empty";lab.lookAt(new V(35,0,85));}
                case 1 -> {
                    name="01-classic-cottage";
                    classic(-36,-24);
                }
                case 2 -> {
                    name="02-classic-interior";
                    view(new V(-17.05,3,-8.4),new V(-12,3.8,-12));
                }
                case 3 -> {
                    name="03-modern-terrace";
                    modern(6,-24);
                }
                case 4 -> {
                    name="04-modern-interior";
                    view(new V(7.5,0,-8.2),new V(7.55,1.55,-12));
                }
                case 5 -> {
                    name="05-industrial-workshop";
                    workshop(-36,9);
                }
                case 6 -> {
                    name="06-industrial-interior";
                    view(new V(-15.65,0,8.85),new V(-14.65,1.38,4.55));
                }
                case 7 -> {
                    name="07-mixed-house";
                    mixedCollection(6,9);
                    collectionsView();
                }
                case 8 -> {
                    name="08-mixed-interior";
                    view(new V(7.5,0,8.7),new V(7.5,1.25,4.55));
                }
                case 9 -> {
                    name="09-performance-overview";
                    view(new V(23,11,-20),new V(-4,1.9,-1.7));
                }
                case 10 -> {
                    name="10-before-restart";
                    var blueprint=lab.construction().plan();
                    lab.file(true,output.resolve(COLLECTION_BLUEPRINT));
                    Files.writeString(output.resolve("saved-fingerprint.txt"),fingerprint(blueprint)+"\n");
                    collectionsView();
                    mark("Saved "+blueprint.all(Piece.class).size()+" parts from four collections");
                }
                case 11 -> {
                    name="11-catalog-classic";
                    lab.focusCatalogProduct(Part.WALL,"terracotta");
                }
                case 12 -> {
                    name="12-catalog-modern-industrial";
                    lab.focusCatalogProduct(Part.PANORAMA,"graphite");
                    lab.verifyCatalogThumbnails();
                    mark("Rendered one thumbnail for each available structural type and collection finish");
                }
                default -> {writeLog();return false;}
            }
        } catch(IOException ex) {throw new java.io.UncheckedIOException(ex);}
        return true;
    }

    private void classic(int x,int z) {
        finishes=(part,level,px,pz)->switch(part) {
            case FOUNDATION,STEPS -> "limestone";
            default -> "terracotta";
        };
        bases(x,z,3,4);
        shell(x,z,3,4,0,true);
        opening(Part.DOOR,x,z);
        opening(Part.WINDOW,x+k,z);
        for(int row=0;row<4;row++) {
            int rz=z+row*k;
            put(Part.FLOOR,1,x,rz,null,null);
            put(Part.FLOOR,1,x+2*k,rz,null,null);
            if(row==0 || row==3) put(Part.FLOOR,1,x+k,rz,null,null);
            else put(Part.HALF_FLOOR,1,x+k,rz,null,Dir.EAST);
        }
        put(Part.STRAIGHT,0,x+k,z+k,null,Dir.SOUTH);
        var stair=lab.construction().world().stairs().values().iterator().next();
        view(stair.bottom(),stair.top());
        for(V at:stair.samples()) walkTo(at);
        if(Math.abs(lab.player().feet().y()-stair.top().y())>.02) throw new IllegalStateException("Classic stair ascent stopped");
        var descent=new ArrayList<>(stair.samples());
        java.util.Collections.reverse(descent);
        for(V at:descent) walkTo(at);
        if(Math.abs(lab.player().feet().y()-stair.bottom().y())>.02) throw new IllegalStateException("Classic stair descent stopped");

        shell(x,z,3,4,1,false);
        // Keep the upper front readable: replace the middle span with a compatible aperture wall.
        Edge first=edge(x+k,z,x+2*k,z);
        var viewOfWall=new V(s.m(x+k)+1.5,2.994,s.m(z)+.88);
        view(viewOfWall,new V(s.m(x+k)+1.5,4.05,s.m(z)));
        input().keyDown(X);
        if(!lab.notice().startsWith("Removed")) throw new IllegalStateException("Could not replace the upper facade wall: "+lab.notice());
        put(Part.WINDOW_WALL,1,x+k,z,first,null);
        put(Part.WINDOW,1,x+k,z,first,null);
        for(int row=0;row<4;row++) {
            int rz=z+row*k;
            put(Part.SHED,1,x,rz,null,Dir.EAST);
            put(Part.SHED,1,x+2*k,rz,null,Dir.WEST);
            put(Part.RIDGE,1,x+k,rz,null,Dir.EAST);
        }
        for(int tx=x;tx<x+3*k;tx+=k) for(int tz:new int[]{z,z+4*k})
            put(Part.GABLE_PANEL,1,tx,tz,edge(tx,tz,tx+k,tz),null);

        mark("Classic has two walkable levels, explicit half floors and six individually mounted gable panels");
        lab.selectByInput(Part.PANORAMA);
        view(new V(-21.8,1.05,-22.6),new V(-13.7,3.28,-7.3));
    }

    private void modern(int x,int z) {
        finishes=(part,level,px,pz)->switch(part) {
            case PANORAMA,DOOR,DOOR_WALL,RAIL,SHORT_RAIL -> "graphite";
            case PANORAMA_WALL -> px==x?"ivory":"graphite";
            case WALL -> pz==z?"graphite":"ivory";
            default -> "ivory";
        };
        bases(x,z,3,2);
        boundary(Part.PANORAMA_WALL,0,x,z,x+k,z);
        boundary(Part.DOOR_WALL,0,x+k,z,x+2*k,z);
        boundary(Part.PANORAMA_WALL,0,x+2*k,z,x+3*k,z);
        for(int slot=0;slot<3;slot++) boundary(Part.WALL,0,x+slot*k,z+2*k,x+(slot+1)*k,z+2*k);
        for(int row=0;row<2;row++) {
            int begin=z+row*k;
            boundary(Part.WALL,0,x,begin,x,begin+k);
            boundary(Part.WALL,0,x+3*k,begin,x+3*k,begin+k);
        }
        cover(x,z,3,2,0);
        opening(Part.PANORAMA,x,z);
        opening(Part.DOOR,x+k,z);
        opening(Part.PANORAMA,x+2*k,z);
        int half=half(s);
        put(Part.HALF_FOUNDATION,0,x+k,z-half,null,Dir.SOUTH);
        boundary(Part.SHORT_RAIL,0,x+k,z-half,x+k,z);
        boundary(Part.SHORT_RAIL,0,x+2*k,z-half,x+2*k,z);
        var center=s.m(x+k)+.47;
        view(new V(center,ground(center,s.m(z)-3.4),s.m(z)-3.4),new V(center,2.37,s.m(z)));
        var rooms=lab.construction().world().bodies();
        input().keyDown(K);
        if(!lab.notice().equals("Facade bands installed") || !rooms.equals(lab.construction().world().bodies()))
            throw new IllegalStateException("Facade bands changed a physical part: "+lab.notice());
        double door=s.m(x+k)+1.5;
        view(new V(door,0,s.m(z)-1.0),new V(door,1.34,s.m(z)));
        input().keyDown(F);
        if(!lab.notice().equals("Door open")) throw new IllegalStateException("Modern door did not open: "+lab.notice());
        walkTo(new V(door,0,s.m(z)+1));
        if(lab.player().feet().z()<s.m(z)+.5) throw new IllegalStateException("The terrace entrance is blocked");
        view(new V(door,0,s.m(z)+1.5),new V(door,1.28,s.m(z)));
        input().keyDown(F);
        if(!lab.notice().equals("Door closed")) throw new IllegalStateException("Modern door did not close: "+lab.notice());
        lab.selectByInput(Part.GABLE_PANEL);
        view(new V(s.m(x)+12.2,1.35,s.m(z)-8.8),new V(s.m(x)+4.65,1.30,s.m(z)+.55));
        mark("Modern terrace, panoramic fittings and continuous facade bands installed");
    }

    private void workshop(int x,int z) {
        finishes=(part,level,px,pz)->switch(part) {
            case SHED,GATE,WINDOW,COLUMN,FOUNDATION -> "zinc";
            default -> "teal";
        };
        bases(x,z,2,2);
        Edge garage=edge(x,z,x+2*k,z);
        put(Part.GARAGE_WALL,0,x,z,garage,null);
        for(int i=0;i<2;i++) {
            boundary(Part.WALL,0,x+i*k,z+2*k,x+(i+1)*k,z+2*k);
            boundary(i==0?Part.DOOR_WALL:Part.WALL,0,x,z+i*k,x,z+(i+1)*k);
            boundary(Part.WINDOW_WALL,0,x+2*k,z+i*k,x+2*k,z+(i+1)*k);
        }
        put(Part.GATE,0,x,z,garage,null);
        put(Part.DOOR,0,x,z,edge(x,z,x,z+k),null);
        for(int i=0;i<2;i++) {
            put(Part.WINDOW,0,x+2*k,z+i*k,edge(x+2*k,z+i*k,x+2*k,z+(i+1)*k),null);
            put(Part.SHED,0,x+i*k,z,null,Dir.SOUTH);
            put(Part.SHED,0,x+i*k,z+k,null,Dir.NORTH);
        }
        for(int i=0;i<2;i++) for(int tx:new int[]{x,x+2*k})
            put(Part.GABLE_PANEL,0,tx,z+i*k,edge(tx,z+i*k,tx,z+(i+1)*k),null);
        put(Part.COLUMN,0,x+k,z+k,null,null);
        double center=s.m(x)+3;
        view(new V(center,ground(center,s.m(z)-2.4),s.m(z)-2.4),new V(center,1.35,s.m(z)));
        input().keyDown(F);
        if(!lab.notice().equals("Door open")) throw new IllegalStateException("Industrial lift gate did not open");
        walkTo(new V(center,0,s.m(z)+1.1));
        if(lab.player().feet().z()<s.m(z)+.5) throw new IllegalStateException("Garage entrance is blocked");
        view(new V(center,0,s.m(z)+1.75),new V(center,1.35,s.m(z)));
        input().keyDown(F);
        if(!lab.notice().equals("Door closed")) throw new IllegalStateException("Industrial lift gate did not close");
        lab.selectByInput(Part.GABLE_PANEL);
        view(new V(s.m(x)+9.6,1.3,s.m(z)-7.2),new V(s.m(x)+3.0,1.45,s.m(z)+.8));
        mark("Industrial roll-up gate and personnel door retained their Core apertures and metal roof seams");
    }

    private void mixedCollection(int x,int z) {
        finishes=(part,level,px,pz)->switch(part) {
            case FOUNDATION -> "ivory";
            case WINDOW_WALL -> "limestone";
            case PANORAMA_WALL -> "graphite";
            case DOOR_WALL -> "honey";
            case WINDOW -> "graphite";
            case DOOR,RAIL,COLUMN -> "teal";
            case PANORAMA -> "zinc";
            case FLAT -> pz==z?"ivory":"zinc";
            case WALL -> px==x?"honey":(pz==z?"terracotta":"teal");
            default -> "honey";
        };
        bases(x,z,3,2);
        boundary(Part.WINDOW_WALL,0,x,z,x+k,z);
        boundary(Part.DOOR_WALL,0,x+k,z,x+2*k,z);
        boundary(Part.PANORAMA_WALL,0,x+2*k,z,x+3*k,z);
        for(int q=0;q<3;q++) boundary(Part.WALL,0,x+q*k,z+2*k,x+(q+1)*k,z+2*k);
        for(int q=0;q<2;q++) {
            int rz=z+q*k;
            boundary(Part.WALL,0,x,rz,x,rz+k);
            boundary(Part.WALL,0,x+3*k,rz,x+3*k,rz+k);
        }
        cover(x,z,3,2,0);
        opening(Part.WINDOW,x,z);
        opening(Part.DOOR,x+k,z);
        opening(Part.PANORAMA,x+2*k,z);
        double center=s.m(x+k)+1.5;
        view(new V(center,ground(center,s.m(z)-2.4),s.m(z)-2.4),new V(center,1.2,s.m(z)));
        input().keyDown(F);
        if(!lab.notice().equals("Door open")) throw new IllegalStateException("Mixed envelope door did not open");
        walkTo(new V(center,0,s.m(z)+.95));
        if(lab.player().feet().z()<s.m(z)+.5) throw new IllegalStateException("Mixed envelope entry collision");
        mark("Mixed house walk-through passed with a Classic wall, Modern frame, Countryside doorway and Industrial leaf");
    }

    private void collectionsView() {
        lab.selectByInput(Part.GABLE_PANEL);
        view(new V(15.7,1.24,-3.95),new V(7.3,1.22,5.55));
    }

    private boolean catalog(int step) {
        try {
            switch(step) {
                case 0 -> {name="00-empty";lab.lookAt(new V(35,0,85));}
                case 1 -> {
                    name="01-menu-walls";
                    lab.focusCatalogType(BuildingCatalog.installed().defaultVariant("WALL").type());
                }
                case 2 -> {
                    name="02-menu-windows";
                    lab.focusCatalogType(BuildingCatalog.installed().defaultVariant("WINDOW").type());
                }
                case 3 -> {
                    name="03-natural-home";
                    input().keyDown(ESCAPE);
                    finishes=(p,level,x,z)->"natural";
                    a(0,0,true,true);
                    requireAllNew(0,"natural",null);
                    lab.selectByInput(Part.GABLE_PANEL);
                }
                case 4 -> {
                    name="04-two-tone-two-storey";
                    int before=lab.construction().plan().all(Piece.class).size();
                    finishes=(p,level,x,z)->level==0?"honey":"dark";
                    b(24,0);
                    requireAllNew(before,"honey","dark");
                    view(new V(9,ground(9,-7),-7),new V(14,2.1,3));
                }
                case 5 -> {
                    name="05-annex-and-stair";
                    finishes=(p,level,x,z)->level==0?"natural":"honey";
                    int x=-30,z=12;
                    b(x,z);
                    foundation(x,z-k);
                    boundary(Part.WALL,0,x,z-k,x,z);
                    boundary(Part.DOOR_WALL,0,x,z-k,x+k,z-k);
                    boundary(Part.WINDOW_WALL,0,x+k,z-k,x+k,z);
                    put(Part.WINDOW,0,x+k,z-k,edge(x+k,z-k,x+k,z),null);
                    roof(x,z-k,0);
                    double center=s.m(x)+1.5;
                    view(new V(center,0,s.m(z)-1.5),new V(center,0,s.m(z)+.9));
                    walkTo(new V(center,0,s.m(z)+.9));
                    if(lab.player().feet().z()<s.m(z)+.5) throw new IllegalStateException("Annex connection is impassable");
                    view(new V(s.m(x)-3.4,ground(s.m(x)-3.4,s.m(z)-6),s.m(z)-6),new V(s.m(x)+2.5,2.25,s.m(z)+2.5));
                    lab.selectByInput(Part.GABLE_PANEL);
                    mark("Walked from the annex into the stair house with explicit half floors");
                }
                case 6 -> {
                    name="06-mixed-house";
                    mixed=true;
                    finishes=(p,l,x,z)->switch(p) {
                        case WALL, WINDOW, FLAT -> Math.floorMod(x+z,2*k)<k?"dark":"honey";
                        case DOOR_WALL, WINDOW_WALL, FLOOR -> "natural";
                        case DOOR -> z==27?"honey":"dark";
                        default -> "honey";
                    };
                    a(0,27,true,true);
                    mixed=false;
                    // The rest of the front can be inspected with the fitted entrance closed.
                    view(new V(1.5,ground(1.5,11.8),11.8),new V(1.5,1.1,13.5));
                    input().keyDown(F);
                    if(!lab.notice().equals("Door closed")) throw new IllegalStateException("Mixed house door did not close");
                    mixedView();
                }
                case 7 -> {
                    name="07-multi-house-performance";
                    view(new V(22,7.4,-12),new V(2,2,10));
                }
                case 8 -> {
                    name="08-before-restart";
                    var blueprint=lab.construction().plan();
                    lab.file(true,output.resolve("catalog-blueprint.json"));
                    Files.writeString(output.resolve("saved-fingerprint.txt"),fingerprint(blueprint)+"\n");
                    mixedView();
                    mark("Saved "+blueprint.all(Piece.class).size()+" independent product IDs to catalog-blueprint.json");
                }
                case 9 -> {
                    name="09-menu-roofs";
                    lab.focusCatalogType(BuildingCatalog.installed().defaultVariant("RIDGE").type());
                    lab.verifyCatalogThumbnails();
                    mark("Rendered one real thumbnail for each available structural type and finish");
                }
                default -> {writeLog();return false;}
            }
        } catch(IOException ex) {throw new java.io.UncheckedIOException(ex);}
        return true;
    }

    private boolean restored(int step) {
        if(step>0) {writeLog();return false;}
        name="00-after-restart";
        try {
            boolean architecture=review==GameplayBuildingLab.Review.COLLECTION_RESTORE;
            lab.file(false,output.resolve(architecture?COLLECTION_BLUEPRINT:"catalog-blueprint.json"));
            String actual=fingerprint(lab.construction().plan());
            String expected=Files.readString(output.resolve("saved-fingerprint.txt")).trim();
            if(!actual.equals(expected)) throw new IllegalStateException("Blueprint changed across application restart");
            Files.writeString(output.resolve("restore-proof.txt"),"Verified after restarting libGDX: "+actual+"\n"
                +lab.construction().plan().all(Piece.class).size()+" restored instances\n");
            if(architecture) collectionsView(); else mixedView();
            return true;
        } catch(IOException ex) {throw new java.io.UncheckedIOException(ex);}
    }

    private static String fingerprint(Blueprint plan) {
        try {
            var bytes=BlueprintIO.encode(plan).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch(java.security.NoSuchAlgorithmException cause) {throw new IllegalStateException(cause);}
    }

    private void mixedView() {
        view(new V(-4.3,ground(-4.3,9.3),9.3),new V(4.3,1.55,16.9));
        lab.selectByInput(Part.GABLE_PANEL);
    }

    private void requireAllNew(int begin,String ground,String upper) {
        var pieces=lab.construction().plan().all(Piece.class);
        for(Piece piece:pieces.subList(begin,pieces.size())) {
            var chosen=BuildingCatalog.installed().variant(piece.variant());
            String expected=piece.level()>0 && upper!=null?upper:ground;
            if(chosen==null || !chosen.finish().id().equals(expected))
                throw new IllegalStateException("Wrong finish on "+piece.id()+": "+piece.variant());
        }
    }

    private boolean hearth(int index) {
        try {
            switch(index) {
                case 0 -> {name="00-empty";view(new V(-6,1.1,-13),new V(4.4,2.4,4.2));}
                case 1 -> {
                    name="01-catalog";lab.focusCatalogProduct(Part.WINDOW_WALL,"hearth");
                    lab.verifyCatalogThumbnails();
                }
                case 2 -> {
                    name="02-preview";finishes=(part,level,x,z)->hearthFinish(part);
                    target(Part.FOUNDATION,0,0,0,null,null,true);
                    foundation(0,0);
                    target(Part.WINDOW_WALL,0,0,0,edge(0,0,k,0),null,true);
                }
                case 3 -> {
                    name="03-house-from-ground";
                    lab.reset(false);
                    buildHearthHouse();
                    input().keyDown(ESCAPE);
                    view(new V(-4.2,ground(-4.2,-8.7),-8.7),new V(4,2.64,3.65));
                }
                case 4 -> {
                    name="04-roof-and-annex";
                    view(new V(16,6.6,-7.3),new V(4.3,3.8,4.5));
                }
                case 5 -> {
                    name="05-open-door-and-window";
                    view(new V(1.5,0,-1.7),new V(1.5,1.10,0));
                    input().keyDown(F);
                    if(!lab.notice().equals("Door open")) throw new IllegalStateException(lab.notice());
                    walkTo(new V(1.5,0,2.8));
                    if(lab.player().feet().z()<2.4) throw new IllegalStateException("Door obstructs the masonry opening");
                    view(new V(2.4,0,2.85),new V(2.3,1.4,-.5));
                    mark("Opened the separate Hearth leaf and walked into the house through the 1 m Core opening");
                }
                case 6 -> {
                    name="06-stair-and-landing";
                    var stair=lab.construction().world().stairs().values().iterator().next();
                    view(stair.bottom(),stair.top());
                    for(V at:stair.samples()) walkTo(at);
                    if(Math.abs(lab.player().feet().y()-stair.top().y())>.02) throw new IllegalStateException("Hearth stair ascent stopped");
                    var descent=new ArrayList<>(stair.samples());
                    java.util.Collections.reverse(descent);
                    for(V at:descent) walkTo(at);
                    if(Math.abs(lab.player().feet().y()-stair.bottom().y())>.02) throw new IllegalStateException("Hearth stair descent stopped");
                    mark("Climbed up and down the explicitly open stair lane");
                    view(new V(5.1,0,4.5),new V(5.3,2.75,8));
                }
                case 7 -> {
                    name="07-mixed-seams";
                    buildHearthSeam();
                    input().keyDown(ESCAPE);
                    view(new V(-11.8,-.17,-9.6),new V(-9.5,1.4,-5.7));
                }
                case 8 -> {
                    name="08-restored-house";
                    saveRestore();
                    var plan=lab.construction().plan();
                    Files.writeString(output.resolve("laboratory.json"),BlueprintIO.encode(plan));
                    view(new V(-6,1.1,-13),new V(4.4,2.4,4.2));
                }
                case 9 -> {
                    name="09-window-reveal-close";
                    view(new V(.64,3,1.7),new V(1.43,4.35,.03));
                }
                case 10 -> {
                    name="10-porch-roof-from-inside";
                    view(new V(3.35,3,2.6),new V(2.12,4.16,0));
                }
                case 11 -> {
                    name="11-annex-roof-from-inside";
                    view(new V(7.05,3,3.8),new V(9,4.2,5.5));
                }
                default -> {writeLog();return false;}
            }
        } catch(IOException ex) {throw new java.io.UncheckedIOException(ex);}
        return true;
    }

    private static String hearthFinish(Part part) {
        return switch(part) {
            case STRAIGHT, COMPACT, TURN, SWITCHBACK, COLUMN, HALF_COLUMN, RAIL, SHORT_RAIL, STEPS, RAMP -> "honey";
            default -> "hearth";
        };
    }

    private void hearthWindow(int level,Edge e) {hearthWindow(level,e,false);}

    private void hearthWindow(int level,Edge e,boolean wide) {
        boundary(wide?Part.PANORAMA_WALL:Part.WINDOW_WALL,level,e.a().x(),e.a().z(),e.b().x(),e.b().z());
        put(wide?Part.PANORAMA:Part.WINDOW,level,e.a().x(),e.a().z(),e,null);
    }

    private void buildHearthHouse() {
        bases(0,0,3,4);
        for(int z=k;z<3*k;z+=k) foundation(3*k,z);
        foundation(0,-k);
        put(Part.HALF_FOUNDATION,0,k,-half(s),null,Dir.SOUTH);
        for(int j=0;j<3;j++) {
            int x=j*k;
            if(j==0) {
                opening(Part.DOOR_WALL,x,0);
                opening(Part.DOOR,x,0);
            } else hearthWindow(0,edge(x,0,x+k,0));
            boundary(Part.WALL,0,x,4*k,x+k,4*k);
        }
        for(int j=0;j<4;j++) {
            int z=j*k;
            if(j==0 || j==2) hearthWindow(0,edge(0,z,0,z+k));
            else boundary(Part.WALL,0,0,z,0,z+k);
            if(j==1) boundary(Part.DOOR_WALL,0,3*k,z,3*k,z+k);
            else boundary(Part.WALL,0,3*k,z,3*k,z+k);
        }
        hearthWindow(0,edge(3*k,k,4*k,k));
        hearthWindow(0,edge(4*k,k,4*k,2*k),true);
        boundary(Part.WALL,0,4*k,2*k,4*k,3*k);
        boundary(Part.WALL,0,3*k,3*k,4*k,3*k);
        put(Part.HALF_SHED,0,3*k,k,null,Dir.WEST);
        put(Part.HALF_SHED,0,3*k,k+half(s),null,Dir.WEST);
        put(Part.SHED,0,3*k,2*k,null,Dir.WEST);
        for(int z:new int[]{k,3*k}) put(Part.GABLE_PANEL,0,3*k,z,edge(3*k,z,4*k,z),null);
        put(Part.COLUMN,0,0,-k,null,null);
        put(Part.COLUMN,0,k,-k,null,null);
        put(Part.RIDGE,0,0,-k,null,Dir.EAST);
        put(Part.STEPS,0,0,-k,edge(0,-k,k,-k),null);

        for(int row=0;row<4;row++) {
            int z=row*k;
            put(Part.FLOOR,1,0,z,null,null);
            put(Part.FLOOR,1,2*k,z,null,null);
            put(row==1 || row==2?Part.HALF_FLOOR:Part.FLOOR,1,k,z,null,Dir.EAST);
        }
        var slabMap=lab.construction().world().floors();
        put(Part.STRAIGHT,0,k,k,null,Dir.SOUTH);
        if(!slabMap.equals(lab.construction().world().floors())) throw new IllegalStateException("Stair changed an existing deck");
        blocked(Part.SMALL_FLOOR,1,null,new Grid(k+half(s),2*k),"Stair clearance blocked");
        for(int j=0;j<3;j++) {
            int x=j*k;
            hearthWindow(1,edge(x,0,x+k,0),j==1);
            if(j!=1) hearthWindow(1,edge(x,4*k,x+k,4*k));
            else boundary(Part.WALL,1,x,4*k,x+k,4*k);
        }
        for(int j=0;j<4;j++) for(int x:new int[]{0,3*k}) {
            int z=j*k;
            if(j==1 || j==2) hearthWindow(1,edge(x,z,x,z+k));
            else boundary(Part.WALL,1,x,z,x,z+k);
        }
        for(int row=0;row<4;row++) {
            int z=row*k;
            put(Part.SHED,1,0,z,null,Dir.EAST);
            put(Part.SHED,1,2*k,z,null,Dir.WEST);
            put(Part.RIDGE,1,k,z,null,Dir.EAST);
        }
        if(lab.construction().world().closures().size()!=2) throw new IllegalStateException("The roof changed independent annex infill");
        for(int x=0;x<3*k;x+=k) for(int z:new int[]{0,4*k})
            put(Part.GABLE_PANEL,1,x,z,edge(x,z,x+k,z),null);
        mark("Built a 12 x 15 m bounding footprint with two 9 x 12 m storeys, an annex and a column-supported front porch");
    }

    private void buildHearthSeam() {
        int x=-4*k,z=-2*k;
        foundation(x,z);
        foundation(x+k,z);
        foundation(x,z+k);
        // Long wall, half-width wall and wood module share the same exterior baseline.
        boundary(Part.WALL,0,x,z,x+k,z);
        boundary(Part.NARROW_WALL,0,x+k,z,x+k+half(s),z);
        finishes=(part,level,px,pz)->"honey";
        boundary(Part.NARROW_WALL,0,x+k+half(s),z,x+2*k,z);
        finishes=(part,level,px,pz)->hearthFinish(part);
        boundary(Part.WALL,0,x,z,x,z+k);
        boundary(Part.WALL,0,x,z+k,x,z+2*k);
        boundary(Part.NARROW_WALL,0,x+k,z+k,x+k+half(s),z+k);
        boundary(Part.WALL,0,x+k,z+k,x+k,z+2*k);
        mark("Played a straight Hearth/Countryside seam, convex quoin and concave turn on the same grid");
    }

    private static final List<String> HIGH_TECH_VIEWS=List.of("45-degrees","eye-level","rear","material","wall-joint",
        "roof-edge","through-glass","interior");

    private boolean highTech(int index) {
        boolean baseline=review==GameplayBuildingLab.Review.HIGH_TECH_BASELINE;
        try {
            if(index==0) {
                name="00-empty";
                view(new V(-6,1,-9),new V(4.5,2.4,4.2));
                return true;
            }
            if(index==1) {
                name="01-catalog";
                lab.focusCatalogProduct(Part.WALL,baseline?"honey":"graphite");
                if(!baseline) lab.verifyCatalogThumbnails();
                return true;
            }
            if(index==2) {
                name="02-preview";
                finishes=(part,level,x,z)->baseline?"honey":"graphite";
                target(Part.FOUNDATION,0,0,0,null,null,true);
                return true;
            }
            int house=baseline?index-3:(index-3)/HIGH_TECH_VIEWS.size();
            int shot=baseline?0:(index-3)%HIGH_TECH_VIEWS.size();
            if(house>=4) {writeLog();return false;}
            if(shot==0) {
                lab.reset(false);
                finishes=(part,level,x,z)->baseline?"honey":highTechFinish(house,part,level,x,z);
                int start=accepted;
                switch(house) {
                    case 0 -> techPavilion();
                    case 1 -> techCourtyard();
                    case 2 -> techResidence(false);
                    case 3 -> techResidence(true);
                    default -> throw new IllegalStateException();
                }
                input().keyDown(ESCAPE);
                var plan=lab.construction().plan();
                Path path=output.resolve("house-"+(house+1)+".json");
                lab.file(true,path);lab.file(false,path);
                if(!lab.construction().plan().equals(plan)) throw new IllegalStateException("High-Tech save changed");
                Files.writeString(output.resolve("house-"+(house+1)+"-fixture.json"),BlueprintIO.encode(plan));
                mark("House "+(house+1)+" confirmed "+(accepted-start)+" placements and saved all IDs, fittings and finishes");
            }
            name="house-"+(house+1)+"-"+HIGH_TECH_VIEWS.get(shot);
            highTechCamera(house,shot);
            return true;
        } catch(IOException e) {throw new java.io.UncheckedIOException(e);}
    }

    private String highTechFinish(int house,Part part,int level,int x,int z) {
        return switch(part) {
            case PANORAMA, WINDOW, RAIL, SHORT_RAIL -> "architectural-glass";
            case DOOR -> house==1?"architectural-glass":"graphite";
            case FOUNDATION, HALF_FOUNDATION, SMALL_FOUNDATION -> "architectural-stone";
            case FLOOR, HALF_FLOOR, SMALL_FLOOR -> level==1 && z<0?"ivory-concrete":"warm-timber";
            case COLUMN, HALF_COLUMN -> house>=2?"architectural-stone":"graphite";
            case FLAT, HALF_FLAT -> house>=2 && level==1?"ivory-concrete":"graphite";
            case GARAGE_WALL -> "architectural-stone";
            case WALL, NARROW_WALL, HALF_WALL, SMALL_WALL, DOOR_WALL, NARROW_DOOR_WALL, WINDOW_WALL, PANORAMA_WALL -> {
                if(house==3 && x==0 && z==4*k) yield "honey";
                if(house==3 && level==0 && x>=3*k && z>=k) yield "architectural-stone";
                if(part==Part.DOOR_WALL || part==Part.NARROW_DOOR_WALL) yield "warm-timber";
                if(house==1 && x==0) yield "architectural-stone";
                if(house==0 && x==0 && z==0) yield "graphite";
                if(house>=2 && level==1) yield part==Part.PANORAMA_WALL && x==0?"warm-timber":"ivory-concrete";
                yield (part==Part.PANORAMA_WALL || part==Part.WINDOW_WALL || house==1)?"graphite":"ivory-concrete";
            }
            default -> "graphite";
        };
    }

    private void techOpening(int level,Edge e,Part host,Part insert) {
        boundary(host,level,e.a().x(),e.a().z(),e.b().x(),e.b().z());
        put(insert,level,e.a().x(),e.a().z(),e,null);
    }

    private void techPavilion() {
        bases(0,0,4,2);
        for(int i=0;i<4;i++) {
            Edge front=edge(i*k,0,(i+1)*k,0);
            if(i==1) techOpening(0,front,Part.DOOR_WALL,Part.DOOR);
            else techOpening(0,front,Part.PANORAMA_WALL,Part.PANORAMA);
            if(i==0 || i==3) techOpening(0,edge(i*k,2*k,(i+1)*k,2*k),Part.WINDOW_WALL,Part.WINDOW);
            else boundary(Part.WALL,0,i*k,2*k,(i+1)*k,2*k);
        }
        for(int x:new int[]{0,4*k}) {
            if(x==0) boundary(Part.WALL,0,x,0,x,k);
            else techOpening(0,edge(x,0,x,k),Part.PANORAMA_WALL,Part.PANORAMA);
            boundary(Part.WALL,0,x,k,x,2*k);
        }
        for(int i=0;i<4;i++) {
            roof(i*k,0,0);
            if(i==3) {
                put(Part.HALF_FLAT,0,i*k,k,null,Dir.SOUTH);
                put(Part.HALF_FLAT,0,i*k,k+half(s),null,Dir.SOUTH);
            } else roof(i*k,k,0);
        }
        foundation(0,-k);
        foundation(k,-k);
        put(Part.HALF_FOUNDATION,0,2*k,-half(s),null,Dir.SOUTH);
        put(Part.STEPS,0,k,-k,edge(k,-k,2*k,-k),null);
        put(Part.COLUMN,0,0,-k,null,null);
        put(Part.COLUMN,0,k,-k,null,null);
        roof(0,-k,0);
        verifyTechDoor(4.5,0);
    }

    private void techCourtyard() {
        List<Grid> pads=List.of(new Grid(0,0),new Grid(k,0),new Grid(2*k,0),
            new Grid(0,k),new Grid(k,k),new Grid(2*k,k),new Grid(0,2*k),new Grid(0,3*k));
        for(Grid tile:pads) foundation(tile.x(),tile.z());
        for(Grid tile:pads) for(Dir outward:Dir.values()) {
            int x=tile.x(),z=tile.z();
            if(pads.contains(tile.add(outward.x*k,outward.z*k))) continue;
            Edge line=switch(outward) {
                case NORTH->edge(x,z,x+k,z);
                case SOUTH->edge(x,z+k,x+k,z+k);
                case WEST->edge(x,z,x,z+k);
                case EAST->edge(x+k,z,x+k,z+k);
            };
            if(outward==Dir.NORTH && x==k) techOpening(0,line,Part.DOOR_WALL,Part.DOOR);
            else if(outward==Dir.EAST && x==0 || outward==Dir.SOUTH && z==k
                    || outward==Dir.NORTH && x==2*k) techOpening(0,line,Part.PANORAMA_WALL,Part.PANORAMA);
            else if(outward==Dir.WEST && z>=k) techOpening(0,line,Part.WINDOW_WALL,Part.WINDOW);
            else boundary(Part.WALL,0,line.a().x(),line.a().z(),line.b().x(),line.b().z());
        }
        for(Grid tile:pads) roof(tile.x(),tile.z(),0);
        for(int x:new int[]{k,2*k}) put(Part.HALF_FOUNDATION,0,x,2*k,null,Dir.SOUTH);
        foundation(k,2*k+half(s));
        put(Part.SMALL_FOUNDATION,0,2*k,2*k+half(s),null,Dir.SOUTH);
        put(Part.RAMP,0,k,3*k+half(s),edge(k,3*k+half(s),2*k,3*k+half(s)),null);
    }

    private void techResidence(boolean estate) {
        bases(0,0,3,4);
        bases(3*k,k,estate?1:2,2);
        for(int row=0;row<4;row++) {
            int z=row*k;
            if(row%2==0) techOpening(0,edge(0,z,0,z+k),Part.PANORAMA_WALL,Part.PANORAMA);
            else boundary(Part.WALL,0,0,z,0,z+k);
            Part inside=row==1?Part.DOOR_WALL:Part.WALL;
            boundary(inside,0,3*k,z,3*k,z+k);
            if(inside==Part.DOOR_WALL) put(Part.DOOR,0,3*k,z,edge(3*k,z,3*k,z+k),null);
        }
        for(int i=0;i<3;i++) {
            int x=i*k;
            if(i==1) techOpening(0,edge(x,0,x+k,0),Part.DOOR_WALL,Part.DOOR);
            else techOpening(0,edge(x,0,x+k,0),Part.PANORAMA_WALL,Part.PANORAMA);
            if(i==1) techOpening(0,edge(x,4*k,x+k,4*k),Part.WINDOW_WALL,Part.WINDOW);
            else boundary(Part.WALL,0,x,4*k,x+k,4*k);
        }
        int wing=estate?4:5;
        if(estate) techOpening(0,edge(3*k,k,4*k,k),Part.PANORAMA_WALL,Part.PANORAMA);
        else techOpening(0,edge(3*k,k,5*k,k),Part.GARAGE_WALL,Part.GATE);
        for(int z=k;z<3*k;z+=k) boundary(Part.WALL,0,wing*k,z,wing*k,z+k);
        for(int x=3*k;x<wing*k;x+=k) boundary(Part.WALL,0,x,3*k,x+k,3*k);
        for(int x=3*k;x<wing*k;x+=k) for(int z=k;z<3*k;z+=k) roof(x,z,0);

        for(int row=0;row<4;row++) {
            int z=row*k;
            put(Part.FLOOR,1,0,z,null,null);
            put(Part.FLOOR,1,2*k,z,null,null);
            put(row==1 || row==2?Part.HALF_FLOOR:Part.FLOOR,1,k,z,null,Dir.EAST);
        }
        var originalDecks=lab.construction().plan().all(Deck.class);
        put(Part.STRAIGHT,0,k,k,null,Dir.SOUTH);
        if(!originalDecks.equals(lab.construction().plan().all(Deck.class)))
            throw new IllegalStateException("Stair changed an existing deck");
        for(int i=estate?0:1;i<3;i++) put(Part.HALF_FOUNDATION,0,i*k,-half(s),null,Dir.SOUTH);
        put(Part.COLUMN,0,k,-half(s),null,null);
        put(Part.COLUMN,0,3*k,-half(s),null,null);
        put(Part.HALF_FLOOR,1,k,-half(s),null,Dir.SOUTH);
        put(Part.HALF_FLOOR,1,2*k,-half(s),null,Dir.SOUTH);
        for(int i=0;i<3;i++) {
            int x=i*k;
            if(i==1) techOpening(1,edge(x,0,x+k,0),Part.DOOR_WALL,Part.DOOR);
            else techOpening(1,edge(x,0,x+k,0),Part.PANORAMA_WALL,Part.PANORAMA);
            if(estate && i==2) continue;
            if(i!=0) techOpening(1,edge(x,4*k,x+k,4*k),Part.WINDOW_WALL,Part.WINDOW);
            else boundary(Part.WALL,1,x,4*k,x+k,4*k);
        }
        for(int row=0;row<4;row++) for(int x:new int[]{0,3*k}) {
            int z=row*k;
            if(estate && x==3*k && row==3) continue;
            if(row==1 || row==2) techOpening(1,edge(x,z,x,z+k),Part.PANORAMA_WALL,Part.PANORAMA);
            else boundary(Part.WALL,1,x,z,x,z+k);
        }
        if(estate) {
            boundary(Part.WALL,1,2*k,3*k,3*k,3*k);
            techOpening(1,edge(2*k,3*k,2*k,4*k),Part.DOOR_WALL,Part.DOOR);
            boundary(Part.RAIL,1,2*k,4*k,3*k,4*k);
            boundary(Part.RAIL,1,3*k,3*k,3*k,4*k);
            cover(0,0,3,3,1);
            cover(0,3*k,2,1,1);
        } else cover(0,0,3,4,1);
        boundary(Part.RAIL,1,k,-half(s),2*k,-half(s));
        boundary(Part.RAIL,1,2*k,-half(s),3*k,-half(s));
        boundary(Part.SHORT_RAIL,1,k,-half(s),k,0);
        boundary(Part.SHORT_RAIL,1,3*k,-half(s),3*k,0);
        verifyTechDoor(4.5,0);
        var stair=lab.construction().world().stairs().values().iterator().next();
        view(stair.bottom(),stair.top());
        for(V at:stair.samples()) walkTo(at);
        if(Math.abs(lab.player().feet().y()-stair.top().y())>.02) throw new IllegalStateException("High-Tech stair ascent stopped");
        var descent=new ArrayList<>(stair.samples());
        java.util.Collections.reverse(descent);
        for(V at:descent) walkTo(at);
        if(Math.abs(lab.player().feet().y()-stair.bottom().y())>.02) throw new IllegalStateException("High-Tech stair descent stopped");
        if(!estate) {
            view(new V(12,ground(12,1.3),1.3),new V(12,1.1,3));
            input().keyDown(F);
            if(!lab.notice().equals("Door open")) throw new IllegalStateException("Gate interaction: "+lab.notice());
            walkTo(new V(12,0,4.7));
            if(lab.player().feet().z()<4.4) throw new IllegalStateException("Garage gate blocked passage");
            view(new V(12,0,4.5),new V(12,1.1,3));
            input().keyDown(F);
            if(!lab.notice().equals("Door closed")) throw new IllegalStateException("Gate could not close");
        }
        mark("Stair ascent and descent passed without changing the half-decks");
    }

    private void verifyTechDoor(double x,double z) {
        view(new V(x,0,z-1.22),new V(x,1.1,z));
        input().keyDown(F);
        if(!lab.notice().equals("Door open")) throw new IllegalStateException("Entry interaction: "+lab.notice());
        walkTo(new V(x,0,z+1.5));
        if(lab.player().feet().z()<z+1.2) throw new IllegalStateException("Entry door blocked passage");
    }

    private void highTechCamera(int house,int shot) {
        double top=house<2?2.93:5.93;
        double length=house==0?6:12;
        switch(shot) {
            case 0 -> view(new V(house==1?12:house==0?-4.5:-6.6,house==0?3.0:house==1?4.7:5.0,house==1?12.8:house==0?-7.15:-8.5),
                new V(house==0?5.9:house==2?6.6:4.7,top*.49,house==0?1.85:4.9));
            case 1 -> view(new V(house==2?16.8:10.3,ground(10.3,-7.2),-7.2),new V(4.2,top*.5,1.35));
            case 2 -> view(new V(13,house==3?4.7:2.05,length+6.9),new V(3.6,top*.48,length-2.2));
            case 3 -> view(new V(4.72,-.03,-1.7),new V(4.2,1.3,0));
            case 4 -> {
                if(house==1) view(new V(4.95,0,7.56),new V(3.05,1.64,6.03));
                else view(new V(-1.32,-.29,-1.12),new V(.02,1.55,0));
            }
            case 5 -> view(new V(-1.3,top-.69,-2.76),new V(.98,top-.06,-.12));
            case 6 -> {
                if(house==3) view(new V(10.47,0,4.92),new V(10.76,1.44,2.10));
                else if(house==1) view(new V(1.48,0,7.44),new V(3.15,1.24,7.5));
                else if(house<2) view(new V(8.13,0,2.45),new V(7.43,1.3,-.74));
                else view(new V(1.46,3,2.47),new V(1.54,4.02,-.58));
            }
            case 7 -> {
                if(house<2) view(new V(.67,0,1.46),new V(7.45,1.37,2.4));
                else view(new V(1.03,0,8.9),new V(5.96,2.45,5.08));
            }
            default -> throw new IllegalStateException();
        }
    }

    private boolean imported(int index) {
        boolean baseline=review==GameplayBuildingLab.Review.IMPORT_BASELINE;
        try {
            switch(index) {
                case 0 -> {name="00-empty";view(new V(-4,-.17,-7),new V(4.5,1.8,2.7));}
                case 1 -> {
                    name="01-catalog";lab.focusCatalogProduct(Part.WINDOW_WALL,baseline?"honey":"timber");
                    if(!baseline) lab.verifyCatalogThumbnails();
                }
                case 2 -> {
                    finishes=(part,level,x,z)->baseline?"honey":"timber";
                    name="02-native-preview";target(Part.FOUNDATION,0,0,0,null,null,true);
                }
                case 3 -> {
                    name="03-timber-front";
                    bases(0,0,3,2);
                    shell(0,0,3,2,0,true);
                    opening(Part.WINDOW,k,0);
                    opening(Part.DOOR,0,0);
                    for(int row=0;row<2;row++) {
                        put(Part.SHED,0,0,row*k,null,Dir.EAST);
                        put(Part.SHED,0,2*k,row*k,null,Dir.WEST);
                        put(Part.RIDGE,0,k,row*k,null,Dir.EAST);
                    }
                    if(!lab.construction().world().closures().isEmpty())
                        throw new IllegalStateException("Roof added an automatic panel");
                    for(int x=0;x<3*k;x+=k) for(int z:new int[]{0,2*k})
                        put(Part.GABLE_PANEL,0,x,z,edge(x,z,x+k,z),null);
                    input().keyDown(ESCAPE);
                    view(new V(-3,-.17,-7),new V(4.4,1.62,2.6));
                    mark("Timber: three full roof bays and six independent end panels");
                }
                case 4 -> {
                    name="04-timber-interior";
                    view(new V(1.5,ground(1.5,-1.7),-1.7),new V(1.5,1.1,0));
                    input().keyDown(F);
                    if(!lab.notice().equals("Door open")) throw new IllegalStateException(lab.notice());
                    walkTo(new V(1.5,0,2.1));
                    if(lab.player().feet().z()<1.8) throw new IllegalStateException("Passage blocked");
                    view(lab.player().feet(),new V(4.8,1.6,-.3));
                    mark("Opened the separate archived door with F and walked inside through the Core opening");
                }
                case 5 -> {
                    name="05-mixed-half-module";
                    finishes=(part,level,x,z)->baseline?"honey":part==Part.HALF_FOUNDATION?"brick":"timber";
                    put(Part.HALF_FOUNDATION,0,0,-half(s),null,Dir.SOUTH);
                    put(Part.HALF_FOUNDATION,0,k,-half(s),null,Dir.SOUTH);
                    put(Part.RAIL,0,k,-half(s),edge(k,-half(s),2*k,-half(s)),null);
                    input().keyDown(ESCAPE);
                    view(new V(1,-.17,-5.7),new V(4.6,.7,1));
                }
                case 6 -> {
                    name="06-brick-stair";
                    finishes=(part,level,x,z)->baseline?"honey":"brick";
                    brickLabHouse(24,0);
                    var stair=lab.construction().world().stairs().values().iterator().next();
                    input().keyDown(ESCAPE);
                    view(new V(stair.bottom().x(),stair.bottom().y(),stair.bottom().z()+.45),stair.top());
                }
                case 7 -> {
                    name="07-two-houses";
                    view(new V(9,-.17,-11),new V(9,1.85,3));
                    saveRestore();
                    view(new V(9,-.17,-15),new V(9,1.85,3));
                    Files.writeString(output.resolve("laboratory.json"),BlueprintIO.encode(lab.construction().plan()));
                    Files.writeString(output.resolve("saved-fingerprint.txt"),fingerprint(lab.construction().plan())+"\n");
                }
                case 8 -> {
                    name="08-brick-front";
                    view(new V(9,-.17,-7),new V(15,2.4,3));
                }
                case 9 -> {
                    name="09-roof-detail";
                    view(new V(8.8,6.2,-4.8),new V(5.15,2.8,2.8));
                }
                default -> {writeLog();return false;}
            }
        } catch(IOException ex) {throw new java.io.UncheckedIOException(ex);}
        return true;
    }

    private void brickLabHouse(int x,int z) {
        bases(x,z,3,4);
        shell(x,z,3,4,0,true);
        opening(Part.WINDOW,x+k,z);
        opening(Part.DOOR,x,z);
        for(int row=0;row<4;row++) {
            int rz=z+row*k;
            put(Part.FLOOR,1,x,rz,null,null);
            put(Part.FLOOR,1,x+2*k,rz,null,null);
            if(row==1 || row==2) put(Part.HALF_FLOOR,1,x+k,rz,null,Dir.EAST);
            else put(Part.FLOOR,1,x+k,rz,null,null);
        }
        var original=lab.construction().world().floors();
        put(Part.STRAIGHT,0,x+k,z+k,null,Dir.SOUTH);
        if(!original.equals(lab.construction().world().floors())) throw new IllegalStateException("Stair modified an existing slab");
        var stair=lab.construction().world().stairs().values().iterator().next();
        view(stair.bottom(),stair.top());
        for(V at:stair.samples()) walkTo(at);
        if(Math.abs(lab.player().feet().y()-stair.top().y())>.02) throw new IllegalStateException("Imported stair ascent stopped");
        var descent=new ArrayList<>(stair.samples());
        java.util.Collections.reverse(descent);
        for(V at:descent) walkTo(at);
        if(Math.abs(lab.player().feet().y()-stair.bottom().y())>.02) throw new IllegalStateException("Imported stair descent stopped");
        blocked(Part.SMALL_FLOOR,1,null,new Grid(x+k+half(s),z+2*k),"Stair clearance blocked");
        for(int j=0;j<3;j++) {
            int gx=x+k*j;
            Part front=j==1?Part.WALL:Part.WINDOW_WALL;
            boundary(front,1,gx,z,gx+k,z);
            if(front==Part.WINDOW_WALL) put(Part.WINDOW,1,gx,z,edge(gx,z,gx+k,z),null);
            boundary(Part.WALL,1,gx,z+4*k,gx+k,z+4*k);
        }
        for(int j=0;j<4;j++) {
            int gz=z+k*j;
            boundary(Part.WALL,1,x,gz,x,gz+k);
            boundary(Part.WALL,1,x+3*k,gz,x+3*k,gz+k);
        }
        for(int row=0;row<4;row++) {
            int rz=z+row*k;
            put(Part.SHED,1,x,rz,null,Dir.EAST);
            put(Part.SHED,1,x+2*k,rz,null,Dir.WEST);
            put(Part.RIDGE,1,x+k,rz,null,Dir.EAST);
        }
        for(int gx=x;gx<x+3*k;gx+=k) for(int gz:new int[]{z,z+4*k})
            put(Part.GABLE_PANEL,1,gx,gz,edge(gx,gz,gx+k,gz),null);
        mark("Brick: two full stories, mixed slabs surrounding an explicit stair opening, ascent and descent passed");
    }

    private boolean importedRestore(int index) {
        if(index>0) return false;
        name="10-restarted";
        try {
            lab.file(false,output.resolve("verified-blueprint.json"));
            String actual=fingerprint(lab.construction().plan());
            String expected=Files.readString(output.resolve("saved-fingerprint.txt")).strip();
            if(!actual.equals(expected)) throw new IllegalStateException("Imported asset IDs changed across restart");
            Files.writeString(output.resolve("restore-proof.txt"),"Verified after restarting libGDX: "+actual+"\n");
            input().keyDown(ESCAPE);
            view(new V(9,-.17,-15),new V(9,1.85,3));
        } catch(IOException ex) {throw new java.io.UncheckedIOException(ex);}
        return true;
    }

    private void a(int x,int z,boolean walls,boolean roof) {
        bases(x,z,3,3);
        shell(x,z,3,3,0,walls);
        if(walls) {
            boundary(Part.DOOR_WALL,0,x,z+k,x+k,z+k);
            boundary(Part.WALL,0,x+2*k,z+k,x+3*k,z+k);
        }
        if(roof) cover(x,z,3,3,0);
        if(walls) {
            opening(Part.WINDOW,x+k,z);
            if(mixed) {
                opening(Part.WINDOW,x+2*k,z);
                opening(Part.DOOR,x,z+k);
            }
            opening(Part.DOOR,x,z);
            var door=lab.construction().world().portals().stream().filter(p->p.opening().leaf() && p.opening().passage()).findFirst().orElseThrow();
            V start=new V(s.m(x)+1.5,ground(s.m(x)+1.5,s.m(z)-1.8),s.m(z)-1.8);
            view(start,new V(s.m(x)+1.5,.9,s.m(z)));
            input().keyDown(F);
            if(!lab.notice().equals("Door open")) throw new IllegalStateException("F did not open fitted entrance: "+lab.notice()+" "+door);
            walkTo(new V(s.m(x)+1.5,0,s.m(z)+.9));
            if(lab.player().feet().z()<s.m(z)+.5) throw new IllegalStateException("Entry collision after door opens");
            mark("A 9 foundations, complete shell and interior partition; entered open door using character collision");
        }
        lab.selectByInput(Part.FOUNDATION);
        view(new V(s.m(x)-3.4,ground(s.m(x)-3.4,s.m(z)-5),s.m(z)-5),new V(s.m(x)+3,1.1,s.m(z)+4));
    }

    private void shell(int x,int z,int w,int d,int n,boolean openings) {
        for(int i=0;i<w;i++) {
            int v=x+i*k;
            Part front=openings && i==0?Part.DOOR_WALL:openings && (i==1 || mixed && i==2)?Part.WINDOW_WALL:Part.WALL;
            boundary(front,n,v,z,v+k,z);
            boundary(Part.WALL,n,v,z+d*k,v+k,z+d*k);
        }
        for(int i=0;i<d;i++) {
            int v=z+i*k;
            boundary(Part.WALL,n,x,v,x,v+k);
            boundary(Part.WALL,n,x+w*k,v,x+w*k,v+k);
        }
    }

    private void b(int x,int z) {
        bases(x,z,2,3);
        shell(x,z,2,3,0,true);
        for(int j=0;j<3;j++) put(Part.FLOOR,1,x,z+j*k,null,null);
        for(int j=0;j<2;j++) put(Part.HALF_FLOOR,1,x+k,z+j*k,null,Dir.EAST);
        put(Part.FLOOR,1,x+k,z+2*k,null,null);
        // Keep the entire open lane clear; the landing is the explicitly placed square beyond it.
        var before=lab.construction().world().floors();
        put(Part.STRAIGHT,0,x+k,z,null,Dir.SOUTH);
        if(!before.equals(lab.construction().world().floors())) throw new IllegalStateException("Stair changed an existing deck");
        var stair=lab.construction().world().stairs().values().stream()
            .filter(st -> st.stair().start().equals(new Grid(x+k,z))).findFirst().orElseThrow();
        V start=stair.bottom();
        view(start,stair.top());
        for(V q:stair.samples()) walkTo(q);
        if(Math.abs(lab.player().feet().y()-stair.top().y())>.02) throw new IllegalStateException("Ascent stopped "+lab.player().feet());
        var descending=new ArrayList<>(stair.samples());
        java.util.Collections.reverse(descending);
        for(V q:descending) walkTo(q);
        if(Math.abs(lab.player().feet().y()-start.y())>.02) throw new IllegalStateException("Descent stopped "+lab.player().feet());
        blockedEither(Part.WALL,0,edge(x+2*k,z,x+2*k,z+k),null);
        blockedEither(Part.SMALL_FLOOR,1,null,new Grid(x+k+half(s),z+k));
        boundary(Part.WALL,1,x,z,x+k,z);
        boundary(Part.NARROW_WALL,1,x+k,z,x+k+half(s),z);
        for(int row=0;row<3;row++) boundary(Part.WALL,1,x,z+row*k,x,z+(row+1)*k);
        for(int row=0;row<2;row++) boundary(Part.WALL,1,x+k+half(s),z+row*k,x+k+half(s),z+(row+1)*k);
        boundary(Part.WALL,1,x+2*k,z+2*k,x+2*k,z+3*k);
        boundary(Part.WALL,1,x,z+3*k,x+k,z+3*k);
        boundary(Part.WALL,1,x+k,z+3*k,x+2*k,z+3*k);
        for(int j=0;j<3;j++) roof(x,z+j*k,1);
        for(int j=0;j<2;j++) put(Part.HALF_FLAT,1,x+k,z+j*k,null,Dir.EAST);
        roof(x+k,z+2*k,1);
        V landing=stair.top();
        view(landing,new V(landing.x(),landing.y()-.4,landing.z()-4));
        lab.selectByInput(Part.STRAIGHT);
        mark("B full and half slabs installed around an explicit opening; stair preserved all slabs; ascent and descent passed");
    }

    private void walkTo(V goal) {
        for(int i=0;i<240;i++) {
            var feet=lab.player().feet();
            double dx=goal.x()-feet.x(),dz=goal.z()-feet.z(),r=Math.hypot(dx,dz);
            if(r<.012) return;
            double v=Math.min(2.5,r*120);
            lab.player().move(dx/r*v,dz/r*v,1.0/120,false);
        }
    }

    private void bases(int x,int z,int w,int d) {
        for(int j=0;j<d;j++) for(int i=0;i<w;i++) foundation(x+i*k,z+j*k);
    }
    private void foundation(int x,int z) {put(Part.FOUNDATION,0,x,z,null,null);}
    private void boundary(Part p,int l,int x,int z,int X,int Z) {put(p,l,x,z,edge(x,z,X,Z),null);}
    private void cover(int x,int z,int w,int d,int level) {
        for(int j=0;j<d;j++) for(int i=0;i<w;i++) roof(x+i*k,z+j*k,level);
    }
    private void roof(int x,int z,int l) {put(Part.FLAT,l,x,z,null,null);}
    private void opening(Part p,int x,int z) {put(p,0,x,z,edge(x,z,x+k,z),null);}
    private static Edge edge(int x,int z,int X,int Z) {return new Edge(new Grid(x,z),new Grid(X,Z));}

    private void put(Part p,int n,int x,int z,Edge e,Dir orient) {
        var before=lab.construction().plan().revision();
        target(p,n,x,z,e,orient,true);
        input().touchDown(Gdx.graphics.getWidth()/2,Gdx.graphics.getHeight()/2,0,Input.Buttons.LEFT);
        if(before==lab.construction().plan().revision()) throw new IllegalStateException(p+" was refused: "+lab.notice());
        if(finishes!=null) {
            Piece placed=lab.construction().plan().all(Piece.class).getLast();
            var variant=BuildingCatalog.installed().variant(placed.variant());
            if(variant==null || !variant.finish().id().equals(finishes.choose(p,n,x,z)))
                throw new IllegalStateException("Placed a different catalog product: "+placed.variant());
        }
        accepted++;
    }

    private void blocked(Part p,int n,Edge e,Grid a,String why) {
        blockedEither(p,n,e,a);
        if(!lab.notice().contains(why)) throw new IllegalStateException("Expected "+why+" but got "+lab.notice());
    }

    private void blockedEither(Part p,int n,Edge e,Grid a) {
        int x=a==null?e.a().x():a.x(),z=a==null?e.a().z():a.z();
        target(p,n,x,z,e,null,false);
        var before=lab.construction().plan().revision();
        String expected=lab.pending().reason();
        input().touchDown(Gdx.graphics.getWidth()/2,Gdx.graphics.getHeight()/2,0,Input.Buttons.LEFT);
        if(before!=lab.construction().plan().revision()) throw new IllegalStateException("Invalid placement was applied");
        denied++;mark("E rejected "+p+": "+expected);
    }

    private void target(Part p,int level,int x,int z,Edge edge,Dir orient,boolean allowed) {
        if(finishes==null) lab.selectByInput(p);
        else lab.selectByInput(p,finishes.choose(p,level,x,z));
        if(orient!=null) while(lab.rotation()!=orient) input().keyDown(R);
        Predicate<PlaySnaps.Snap> matches=q->q.level()==level && (edge!=null?edge.equals(q.edge()):
            q.anchor().equals(new Grid(x,z)));
        double cx=edge==null?s.m(x)+1.5:(s.m(edge.a().x())+s.m(edge.b().x()))*.5;
        double cz=edge==null?s.m(z)+1.5:(s.m(edge.a().z())+s.m(edge.b().z()))*.5;
        if(edge==null && p.depth>0 || p.group==Group.STAIRS) {
            var a=p.area(s,new Grid(x,z),lab.rotation());
            cx=(s.m(a.x())+s.m(a.east()))/2;
            cz=(s.m(a.z())+s.m(a.south()))/2;
        }
        double y=s.y(lab.construction().plan().elevationMm(),level);
        double preferred=switch(p.socket) {
            case WALL_TOP->p==Part.FLOOR?y-.04:y+s.clear()-.04;
            case OPENING->y+1.45;
            case GABLE->y+s.clear()+.55;
            case DECK_EDGE->p.group==Group.WALLS?y+.75:y+.035;
            default->y;
        };
        var world=lab.construction().world();
        var physics=new CorePhysics(s,world);
        String last="No matching socket";
        for(double dist:new double[]{2.1,3.8,1.05,5.0}) for(int azimuth=0;azimuth<8;azimuth++) {
            double angle=azimuth*Math.PI*.25;
            double fx=cx+Math.sin(angle)*dist,fz=cz-Math.cos(angle)*dist;
            if(fx<-25 || fx>25 || fz<-25 || fz>25) continue;
            for(int stance:new int[]{level,Math.max(0,level-1),0}) {
                double fy=physics.floor(fx,fz,s.y(lab.construction().plan().elevationMm(),stance));
                var feet=new V(fx,fy,fz);
                if(!physics.fits(feet)) continue;
                for(double focus:new double[]{preferred,y+.12,y-.1,y+1.6}) {
                    view(feet,new V(cx,focus,cz));
                    int count=lab.choices().size();
                    for(int i=0;i<count && i<42;i++) {
                        var q=lab.pending();
                        if(q!=null && q.snap()!=null && matches.test(q.snap())) {
                            last=q.reason().isBlank()?"valid":q.reason();
                            if(q.allowed()==allowed) return;
                        }
                        input().scrolled(0,1);
                    }
                }
            }
        }
        throw new IllegalStateException("No "+(allowed?"valid":"blocked")+" "+p+" snap "+x+","+z+" L"+level+": "+last);
    }

    private void removeWall(Edge edge) {
        double x=(s.m(edge.a().x())+s.m(edge.b().x()))/2,z=(s.m(edge.a().z())+s.m(edge.b().z()))/2;
        var physics=new CorePhysics(s,lab.construction().world());
        V feet=new V(x-2,ground(x-2,z),z);
        if(!physics.fits(feet)) throw new IllegalStateException("Removal viewpoint occupied");
        view(feet,new V(x,1.1,z));
        input().keyDown(X);
        if(!lab.notice().startsWith("Removed")) throw new IllegalStateException("Annex could not open existing wall: "+lab.notice());
    }

    private void saveRestore() {
        var before=lab.construction().plan();
        try {
            Path proof=output.resolve("verified-blueprint.json");
            lab.file(true,proof);lab.file(false,proof);
        } catch(IOException e) {throw new java.io.UncheckedIOException(e);}
        if(!before.equals(lab.construction().plan())) throw new IllegalStateException("Save/load changed game pieces");
        mark("Preserved IDs, geometry, attachment IDs and open door state across file round trip");
    }

    private void roofView() {
        view(new V(4.5,ground(4.5,-7),-7),new V(4.5,2.85,1.0));
    }

    private double ground(double x,double z) {return lab.construction().world().ground().height(x,z);}
    private void view(V feet,V focus) {lab.placePlayer(feet,focus);}
    private static com.badlogic.gdx.InputProcessor input() {return Gdx.input.getInputProcessor();}
    private void mark(String message) {log.add(message);Gdx.app.log("building-replay",message);}
    private void writeLog() {
        mark("Placed "+accepted+" modules; rejected "+denied+" attempts");
        try {Files.write(output.resolve((review==GameplayBuildingLab.Review.CATALOG_RESTORE || review==GameplayBuildingLab.Review.COLLECTION_RESTORE)
            ?"restore-scenarios.txt":"scenarios.txt"),log);} catch(IOException ex) {throw new java.io.UncheckedIOException(ex);}
    }
}
