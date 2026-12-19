package village.building.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static village.building.core.Construction.*;

final class PlaySupport {
    private PlaySupport() {}

    static boolean isModularRoof(Blueprint plan,String id) {
        return plan.all(Piece.class).stream().anyMatch(p->group(p)==PlayCatalog.Group.ROOFS && p.owned().contains(id));
    }

    private static PlayCatalog.Group group(Piece p) {
        try {return PlayCatalog.Part.valueOf(p.definition()).group;}
        catch(IllegalArgumentException unknown) {return null;}
    }

    private record Span(Piece piece,Area area,int bearingLevel) {}

    static void verify(BuildingStandard s,Blueprint plan,List<CoreValidator.Issue> out) {
        List<Span> slabs=new ArrayList<>(),roofs=new ArrayList<>();
        Set<String> claimed=new HashSet<>();
        for(Piece p:plan.all(Piece.class)) {
            for(String owned:p.owned()) {
                if(!claimed.add(owned))
                    out.add(new CoreValidator.Issue("PIECE_OWNED",p.id(),owned,"Core component already belongs to a module"));
                Element part=plan.elements().get(owned);
                if(group(p)==PlayCatalog.Group.FLOORS && part instanceof Deck d)
                    slabs.add(new Span(p,d.area(),d.level()-1));
                if(group(p)==PlayCatalog.Group.ROOFS && part instanceof Roof r && r.liftMm()==0)
                    roofs.add(new Span(p,r.area(),r.level()));
            }
        }
        check(s,plan,slabs,out);
        check(s,plan,roofs,out);
    }

    private static void check(BuildingStandard s,Blueprint p,List<Span> spans,List<CoreValidator.Issue> out) {
        Set<Span> supported=new HashSet<>();
        List<Wall> walls=p.all(Wall.class);
        List<Column> columns=p.all(Column.class);
        for(Span span:spans) {
            Area a=span.area;
            for(Wall w:walls) if(w.level()==span.bearingLevel && w.top(s)>=s.clear()-1e-6 && sharesEdge(w.edge(),a)) {
                supported.add(span);break;
            }
            if(!supported.contains(span)) for(Column c:columns)
                if(c.level()==span.bearingLevel && c.height(s)>=s.clear()-1e-6 && a.encloses(c.at())) {
                    supported.add(span);break;
                }
        }
        for(Span span:spans) {
            if(supported.contains(span)) continue;
            boolean nearby=supported.stream().anyMatch(other->other.bearingLevel==span.bearingLevel && adjacent(span.area,other.area));
            if(!nearby) out.add(new CoreValidator.Issue("MODULE_SUPPORT",span.piece.id(),"","Needs a wall, column or adjacent supported module"));
        }
    }

    private static boolean adjacent(Area a,Area b) {
        return (a.east()==b.x() || a.x()==b.east()) && Math.min(a.south(),b.south())-Math.max(a.z(),b.z())>0
            || (a.south()==b.z() || a.z()==b.south()) && Math.min(a.east(),b.east())-Math.max(a.x(),b.x())>0;
    }

    private static boolean sharesEdge(Edge w,Area a) {
        if(w.alongX()) return (w.a().z()==a.z() || w.a().z()==a.south())
            && Math.min(w.b().x(),a.east())-Math.max(w.a().x(),a.x())>=2;
        return (w.a().x()==a.x() || w.a().x()==a.east())
            && Math.min(w.b().z(),a.south())-Math.max(w.a().z(),a.z())>=2;
    }
}
