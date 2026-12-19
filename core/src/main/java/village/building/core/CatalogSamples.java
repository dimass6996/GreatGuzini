package village.building.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;
import static village.building.core.PlayCatalog.*;

/** Isolate the same modules produced by the placement command for the catalog camera. */
final class CatalogSamples {
    private static final Ground GROUND = (x,z) -> -.18;
    private static final Grid ORIGIN = new Grid(0,0);

    record Sample(Blueprint plan, World world) {}

    static Sample create(BuildingStandard standard, BuildingCatalog.Variant variant) {
        Part part = Part.valueOf(variant.type().id());
        var base = new LinkedHashMap<String,Element>();
        base.put("level-0",new Level("level-0",0));
        if(part.group != Group.FOUNDATIONS) {
            var pad = new Area(0,0,24,24);
            base.put("pad",new Deck("pad",0,pad,DeckUse.ROOM));
            base.put("footing",new Foundation("footing",pad));
        }
        Edge line = part.socket==Socket.DECK_EDGE ? new Edge(ORIGIN,ORIGIN.add(part.halves*half(standard),0)) : null;
        Dir direction=Dir.SOUTH;
        Grid anchor=ORIGIN;
        int level=part.group==Group.FLOORS?1:0;
        String host=base.containsKey("pad")?"pad":"";
        Blueprint seed = new Blueprint("Catalog specimen",0,0,base,Map.of(),List.of());
        Ground ground=GROUND;
        if(part.group==Group.FITTINGS) {
            Hole kind=part.aperture();
            int width=switch(kind) {
                case GARAGE -> standard.garageWidthTicks();
                case PANORAMA -> 4;
                default -> standard.doorWidthTicks();
            };
            int height=variant.type().heightMm();
            var wall=new Wall("seat-wall",0,new Edge(ORIGIN,new Grid(width+4,0)),true);
            Motion motion=switch(kind) {
                case DOOR -> Motion.HINGE_LEFT;
                case GARAGE -> Motion.LIFT;
                default -> Motion.NONE;
            };
            var opening=new Opening("seat",wall.id(),2,width,kind==Hole.WINDOW?780:kind==Hole.PANORAMA?260:0,
                height,0,kind,motion,1,false,false);
            base.put(wall.id(),wall);
            base.put(opening.id(),opening);
            host="opening:seat";
            seed = new Blueprint(seed.id(),0,0,base,Map.of(),List.of());
        } else if(part==Part.GABLE_PANEL) {
            int k=module(standard);
            base.put("west",new Wall("west",0,new Edge(ORIGIN,new Grid(0,k)),true));
            base.put("east",new Wall("east",0,new Edge(new Grid(k,0),new Grid(k,k)),true));
            base.put("gable-wall",new Wall("gable-wall",0,new Edge(ORIGIN,new Grid(k,0)),true));
            base.put("gable-roof",new Roof("gable-roof",0,new Area(0,0,k,k),RoofForm.GABLE,Dir.EAST,1100,0,180));
            seed=new Blueprint(seed.id(),0,0,base,Map.of(),List.of());
            var seat=RoofProfiles.panelSeats(standard,seed).stream().filter(q -> q.wall().id().equals("gable-wall"))
                .findFirst().orElseThrow();
            anchor=seat.edge().a();
            line=seat.edge();
            host=seat.key();
            level=seat.wall().level();
        }
        var play=new PlayConstruction(standard,ground,seed,UNLIMITED);
        var snap=new PlaySnaps.Snap(anchor,level,direction,line,host,new V(standard.m(anchor.x()),0,standard.m(anchor.z())));
        var choice=play.preview(part,snap,null,variant.id());
        if(choice.command()==null) throw new IllegalStateException(part+" thumbnail: "+choice.reason());
        Blueprint draft=choice.proposal().candidate();
        Piece piece=choice.command().put().stream().filter(Piece.class::isInstance)
            .map(Piece.class::cast).findFirst().orElseThrow();
        var objects=new LinkedHashMap<String,Element>();
        objects.put(piece.id(),piece);
        for(String id:piece.owned()) objects.put(id,draft.elements().get(id));
        if(!piece.mount().isEmpty()) objects.put(piece.mount(),draft.get(piece.mount(),Opening.class));
        for(var closure:choice.panels()) objects.put(closure.wall(),draft.get(closure.wall(),Wall.class));
        var display=new Blueprint(draft.id(),draft.revision(),draft.elevationMm(),objects,Map.of(),List.of());
        World layout=new CoreGeometry(standard,ground).derive(draft);
        var portals=layout.portals().stream().filter(p -> p.opening().id().equals(piece.mount())
            || piece.owned().contains(p.opening().id())).toList();
        var world=new World(choice.bodies(),choice.planes(),choice.panels(),portals,List.of(),List.of(),
            layout.floors(),layout.stairs(),ground);
        return new Sample(display,world);
    }

    private CatalogSamples() {}
}
