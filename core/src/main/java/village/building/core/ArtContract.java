package village.building.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static village.building.core.BuildingStandard.mm;
import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;

public final class ArtContract {
    public static final String WINDOW_ASSET="kenney-window";
    public static final String WINDOW_RESOURCE="building-core/kenney-window.glb";
    public static final String WINDOW_NODE="window";

    public record Asset(String id,double width,double height,double depth,List<Slot> slots,Motion motion) {}
    public record Mount(String component,V origin,V tangent,V inward,V up,double width,double height,double depth,
                        double mountingPlane,List<V> anchors,Box allowed,List<Claim> reserved,List<Slot> slots,Motion motion) {}
    static final Asset KENNEY=new Asset(WINDOW_ASSET,1.0,1.773,.0655,List.of(Slot.FRAME,Slot.GLASS),Motion.NONE);

    private ArtContract() {}

    public static boolean compatible(BuildingStandard s,Opening opening,Wall wall,String id) {
        if(wall==null || !KENNEY.id.equals(id) || opening.kind()!=Hole.WINDOW || opening.motion()!=KENNEY.motion) return false;
        return Math.abs(s.m(opening.width())-KENNEY.width)<.016
            && mm(opening.heightMm())>=KENNEY.height && mm(opening.heightMm())-KENNEY.height<.032
            && Math.abs(mm(opening.mountMm()))+KENNEY.depth/2<=s.halfWall(wall.exterior());
    }

    public static Mount opening(Portal p) {
        V origin=p.point(p.start(),p.bottom(),mm(p.opening().mountMm()));
        V tangent=p.alongX()?new V(1,0,0):new V(0,0,1);
        V inward=p.alongX()?new V(0,0,p.opening().inward()):new V(p.opening().inward(),0,0);
        V up=new V(0,1,0);
        Box b=p.hall(-.10,p.half()+.10);
        Box allowed=new Box(b.x0(),b.y0()-.06,b.z0(),b.x1(),b.y1()+.10,b.z1());
        List<Claim> forbidden=p.opening().passage()?List.of(new Claim(p.opening().id(),p.hall(.011,p.half()+.65),"door travel")):List.of();
        return new Mount(p.opening().id(),origin,tangent,inward,up,p.end()-p.start(),p.top()-p.bottom(),p.half()*2,
            mm(p.opening().mountMm()),List.of(origin,p.point(p.end(),p.bottom(),mm(p.opening().mountMm()))),
            allowed,forbidden,slots(p.opening()),p.opening().motion());
    }

    public record MountingFace(V point,V normal) {}
    public record ComponentMount(String id,String type,V origin,V tangent,V inward,V up,Box dimensions,
                                 List<MountingFace> surfaces,List<V> anchors,Box allowed,List<Claim> reserved,
                                 List<Slot> materialSlots,Motion motion) {}

    /** Read-only description for visual binders. Construction and physics never consume decorative bounds. */
    public static Optional<ComponentMount> component(Element part,World world) {
        Portal portal=world.portals().stream().filter(p->p.opening().id().equals(part.id())
            || part instanceof Insert i && i.opening().equals(p.opening().id())).findFirst().orElse(null);
        if(portal!=null) {
            var a=opening(portal);
            V opposite=new V(-a.inward.x(),0,-a.inward.z());
            return Optional.of(new ComponentMount(part.id(),part.getClass().getSimpleName(),a.origin,a.tangent,a.inward,a.up,
                portal.hall(0,portal.half()),List.of(new MountingFace(a.origin,a.inward),new MountingFace(a.origin,opposite)),
                a.anchors,a.allowed,a.reserved,slots(part),a.motion));
        }
        List<Box> solids=new ArrayList<>(world.bodies().stream().filter(b->b.id().equals(part.id())).map(Body::box).toList());
        for(Plane sheet:world.planes()) if(sheet.id().equals(part.id())) {
            solids.add(new Box(sheet.x0(),sheet.base(),sheet.z0(),sheet.x1(),sheet.base()+sheet.rise()+sheet.thickness(),sheet.z1()));
        }
        for(Closure panel:world.closures()) if(panel.id().equals(part.id())) solids.add(panel.bounds());
        if(solids.isEmpty()) return Optional.empty();
        Box b=solids.getFirst();
        for(Box q:solids) b=new Box(Math.min(b.x0(),q.x0()),Math.min(b.y0(),q.y0()),Math.min(b.z0(),q.z0()),
            Math.max(b.x1(),q.x1()),Math.max(b.y1(),q.y1()),Math.max(b.z1(),q.z1()));
        V origin=new V(b.x0(),b.y0(),b.z0()),top=new V(b.x0(),b.y1(),b.z0()),up=new V(0,1,0);
        V along=new V(1,0,0),inward=new V(0,0,1);
        if(part instanceof Wall w && !w.edge().alongX()) {along=new V(0,0,1);inward=new V(1,0,0);}
        if(part instanceof Stair stair) { along=new V(stair.dir().right().x,0,stair.dir().right().z);inward=new V(stair.dir().x,0,stair.dir().z); }
        List<V> anchors=world.points().stream().filter(p->p.id().equals(part.id())).map(Point::at).toList();
        if(anchors.isEmpty()) anchors=List.of(origin,top);
        var faces=List.of(new MountingFace(origin,new V(-1,0,0)),new MountingFace(origin,new V(0,0,-1)),
            new MountingFace(origin,new V(0,-1,0)),new MountingFace(top,up),
            new MountingFace(new V(b.x1(),b.y0(),b.z1()),new V(1,0,0)),
            new MountingFace(new V(b.x1(),b.y0(),b.z1()),new V(0,0,1)));
        Box volume=b;
        List<Claim> reserved=world.claims().stream().filter(c->c.box().overlaps(volume)).toList();
        return Optional.of(new ComponentMount(part.id(),part.getClass().getSimpleName(),origin,along,inward,up,b,
            faces,anchors,b.extendXZ(.10),reserved,slots(part),Motion.NONE));
    }

    public static List<Slot> slots(Element e) {
        return switch(e) {
            case Wall w -> List.of(Slot.EXTERIOR,Slot.INTERIOR,Slot.END,Slot.REVEAL);
            case GablePanel g -> List.of(Slot.EXTERIOR,Slot.INTERIOR,Slot.END);
            case Deck d -> List.of(Slot.FLOOR,Slot.CEILING,Slot.END);
            case Roof r -> List.of(Slot.ROOF,Slot.CEILING,Slot.END);
            case Foundation f -> List.of(Slot.FOUNDATION,Slot.END);
            case Opening o -> o.passage()?List.of(Slot.FRAME,Slot.CASING,Slot.LEAF,Slot.HARDWARE)
                :List.of(Slot.FRAME,Slot.GLASS,Slot.CASING,Slot.SILL,Slot.HARDWARE);
            case Insert i -> List.of(Slot.FRAME,Slot.GLASS,Slot.CASING,Slot.SILL,Slot.LEAF,Slot.HARDWARE);
            case Stair st -> List.of(Slot.FLOOR,Slot.STRUCTURE,Slot.END);
            case Access a -> List.of(Slot.FLOOR,Slot.STRUCTURE);
            case Column c -> List.of(Slot.STRUCTURE);
            case Rail r -> List.of(Slot.STRUCTURE);
            default -> List.of();
        };
    }
}
