package village.building.core;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static village.building.core.Construction.*;
import village.building.core.Construction.Void;

/** Compatibility for schema 1 and the original technical test houses. Editing never invokes this conversion. */
final class ExplicitOpenings {
    private ExplicitOpenings() {}

    static Blueprint fromLegacy(Blueprint source) {
        if(source.all(Stair.class).isEmpty()) return source;
        var geometry=new CoreGeometry(BuildingStandard.load(),(x,z)->0);
        Map<Integer,Map<Grid,Deck>> floors=geometry.collectFloors(source);
        Map<Deck,Set<Grid>> cuts=new LinkedHashMap<>();
        for(Stair flight:source.all(Stair.class)) {
            if(flight.bay()!=StairBay.TECHNICAL) continue;
            var upper=floors.getOrDefault(flight.from()+1,Map.of());
            for(Grid cell:geometry.stair(source,flight).supportCells()) {
                Deck d=upper.get(cell);
                if(d!=null) cuts.computeIfAbsent(d,unused->new HashSet<>()).add(cell);
            }
        }
        var elements=new LinkedHashMap<>(source.elements());
        int count=1;
        for(var item:cuts.entrySet()) for(Area a:CoreGeometry.merge(item.getValue())) {
            String id;
            do {id="legacy-void-"+count++;} while(elements.containsKey(id));
            elements.put(id,new Void(id,item.getKey().id(),a));
        }
        return new Blueprint(source.id(),source.revision(),source.elevationMm(),elements,source.paint(),source.graphics());
    }
}
