package village.building.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;
import static village.building.core.PlayCatalog.*;

final class StairGallery {
    private StairGallery() {}
    record Sample(Blueprint plan,Area bay) {}

    static Sample sample(BuildingStandard s,Part part,Dir direction) {
        Grid origin=new Grid(0,0);
        Area bay=part.area(s,origin,direction);
        int h=half(s);
        Area pad=new Area(bay.x()-h,bay.z()-h,bay.w()+h*2,bay.d()+h*2);
        var stair=ModuleStairs.definition(s,"bay-stair",0,origin,direction,part.bay);
        Map<String,Element> areas=new LinkedHashMap<>();
        areas.put("lower",new Level("lower",0));areas.put("upper",new Level("upper",1));
        areas.put("site-footing",new Foundation("site-footing",pad));
        areas.put("site-floor",new Deck("site-floor",0,pad,DeckUse.ROOM));
        areas.put(stair.id(),stair);
        var bare=new Blueprint(part.label,0,0,areas,Map.of(),List.of());
        var shape=ModuleStairs.layout(s,bare,stair);
        Box b=shape.upperPad();
        int x=Math.floorDiv(s.cell(b.x0()+.025),h)*h,z=Math.floorDiv(s.cell(b.z0()+.025),h)*h;
        areas.put("landing",new Deck("landing",1,new Area(x,z,h,h),DeckUse.ROOM));
        return new Sample(new Blueprint(part.label,0,0,areas,Map.of(),List.of()),bay);
    }
}
