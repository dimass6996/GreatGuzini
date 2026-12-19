package village.building.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static village.building.core.BuildingStandard.mm;
import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;

/** Derived glazing for adjoining window-wall modules. Saved openings retain their own dimensions and IDs. */
final class WindowRuns {
    private WindowRuns() {}

    private record Line(boolean alongX,int coordinate,int level,double base,double top) {
        static Line of(BuildingStandard s,Wall w) {
            Edge e=w.edge();
            return new Line(e.alongX(),e.alongX()?e.a().z():e.a().x(),w.level(),w.base(),w.top(s));
        }
    }

    static List<WindowRun> find(BuildingStandard s,Blueprint plan,List<Wall> walls,Map<String,List<Opening>> openings) {
        Map<Line,List<Portal>> lines=new LinkedHashMap<>();
        for(Piece piece:plan.all(Piece.class)) {
            if(!piece.definition().equals("WINDOW_WALL") && !piece.definition().equals("PANORAMA_WALL")) continue;
            for(String id:piece.owned()) {
                Wall wall=plan.get(id,Wall.class);
                var holes=openings.getOrDefault(id,List.of());
                if(wall==null || holes.size()!=1 || holes.getFirst().passage()) continue;
                Opening o=holes.getFirst();
                var line=Line.of(s,wall);
                double start=station(s,wall.edge().a(),line.alongX())+s.m(o.along());
                double base=s.y(plan.elevationMm(),wall.level())+wall.base();
                var portal=new Portal(o,wall,start,start+s.m(o.width()),s.m(line.coordinate()),base+mm(o.sillMm()),
                    base+mm(o.sillMm()+o.heightMm()),s.halfWall(wall.exterior()));
                lines.computeIfAbsent(line,unused->new ArrayList<>()).add(portal);
            }
        }
        var runs=new ArrayList<WindowRun>();
        for(var line:lines.values()) {
            line.sort(Comparator.comparingDouble(Portal::start).thenComparing(p->p.opening().id()));
            var group=new ArrayList<Portal>();
            for(Portal current:line) {
                if(!group.isEmpty() && !joins(group.getLast(),current,walls,s)) {
                    finish(s,runs,group);
                    group.clear();
                }
                group.add(current);
            }
            finish(s,runs,group);
        }
        return List.copyOf(runs);
    }

    private static double station(BuildingStandard s,Grid point,boolean alongX) {
        return s.m(alongX?point.x():point.z());
    }

    private static boolean joins(Portal left,Portal right,List<Wall> walls,BuildingStandard s) {
        Grid seam=left.wall().edge().b();
        if(!seam.equals(right.wall().edge().a())) return false;
        return walls.stream().noneMatch(w->w.level()==left.wall().level() && w.edge().alongX()!=left.alongX()
            && w.edge().has(seam) && w.top(s)>left.wall().base() && w.base()<left.wall().top(s));
    }

    private static void finish(BuildingStandard s,List<WindowRun> runs,List<Portal> group) {
        if(group.size()<2) return;
        double low=group.stream().mapToDouble(Portal::bottom).min().orElseThrow();
        double high=group.stream().mapToDouble(Portal::top).max().orElseThrow();
        List<Portal> sections=new ArrayList<>();
        for(int i=0;i<group.size();i++) {
            Portal p=group.get(i);
            Edge edge=p.wall().edge();
            double a=i==0?p.start():station(s,edge.a(),p.alongX());
            double b=i==group.size()-1?p.end():station(s,edge.b(),p.alongX());
            sections.add(new Portal(p.opening(),p.wall(),a,b,p.plane(),low,high,p.half()));
        }
        Portal source=sections.stream().filter(p->p.opening().leaf()).findFirst().orElse(sections.getFirst());
        double depth=sections.stream().mapToDouble(Portal::half).min().orElseThrow();
        var span=new Portal(source.opening(),source.wall(),sections.getFirst().start(),sections.getLast().end(),
            source.plane(),low,high,depth);
        runs.add(new WindowRun(span,List.copyOf(sections)));
    }
}
