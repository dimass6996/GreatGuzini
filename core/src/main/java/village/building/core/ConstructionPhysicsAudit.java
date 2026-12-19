package village.building.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;
import static village.building.core.PlayCatalog.*;

/** Read-only snapshot and isolated commands for the region diagnostics. */
public final class ConstructionPhysicsAudit {
    public record Snapshot(Blueprint blueprint,World world) {}
    public record Check(boolean blockedBefore,boolean blockedAfterPlacement,boolean blockedAfterRemoval,
                        boolean blockedClosedDoor,boolean blockedOpenDoor,double jumpMetres,double landing,
                        double stairTop,double reachedStairTop,boolean fellFromSlab,double updateMicros) {}

    private ConstructionPhysicsAudit() {}

    public static Snapshot snapshot(Path file,Ground ground) throws IOException {
        if(!Files.exists(file)) return null;
        var standard=BuildingStandard.load();
        var plan=BlueprintIO.load(file);
        var construction=new PlayConstruction(standard,ground,plan,UNLIMITED,true);
        return new Snapshot(plan,construction.world());
    }

    public static Check exercise(Ground ground) {
        var standard=BuildingStandard.load();
        var construction=new PlayConstruction(standard,ground,PlayConstruction.empty(),UNLIMITED,true);
        double surface=ground.height(1.5,0);
        V feet=new V(1.5,surface,0);
        boolean before=!new CorePhysics(standard,construction.world()).fits(feet);
        var origin=new Grid(0,0);
        var edge=new Edge(origin,new Grid(6,0));
        Piece wall=place(construction,Part.WALL,new PlaySnaps.Snap(origin,0,Dir.NORTH,edge,"",feet));
        boolean placed=!new CorePhysics(standard,construction.world()).fits(feet);
        if(!construction.delete(wall).startsWith("Removed")) throw new IllegalStateException("Audit wall removal failed");
        boolean removed=!new CorePhysics(standard,construction.world()).fits(feet);
        var doorWall=place(construction,Part.DOOR_WALL,new PlaySnaps.Snap(origin,0,Dir.NORTH,edge,"",feet));
        String opening=doorWall.owned().getLast();
        var door=place(construction,Part.DOOR,new PlaySnaps.Snap(origin,0,Dir.NORTH,edge,"opening:"+opening,feet));
        CorePhysics doorPhysics=new CorePhysics(standard,construction.world());
        var portal=construction.world().portals().getFirst();
        double center=(portal.start()+portal.end())/2;
        V doorway=portal.point(center,portal.bottom(),0);
        boolean closed=!doorPhysics.fits(doorway);
        if(!construction.toggle(portal,new V(1.5,surface,2)).equals("Door open"))
            throw new IllegalStateException("Audit door interaction failed");
        boolean open=!new CorePhysics(standard,construction.world()).fits(doorway);
        construction.delete(door);construction.delete(doorWall);

        // A separate indoor fixture exercises the same controller with a controlled starting surface.
        var indoor=new PlayConstruction(standard,(x,z)->-.17,PlayConstruction.empty(),UNLIMITED,true);
        place(indoor,Part.FOUNDATION,new PlaySnaps.Snap(origin,0,Dir.SOUTH,null,"",feet));
        var player=new PlayPlayer(standard,new CorePhysics(standard,indoor.world()),new V(.75,0,.75));
        double apex=0;
        for(int i=0;i<120;i++) {
            player.move(0,0,1.0/120,i==0);
            apex=Math.max(apex,player.feet().y());
        }
        double landing=player.feet().y();

        var rise=new PlaySnaps.Snap(new Grid(0,6),1,Dir.SOUTH,null,"",feet,-1500);
        place(indoor,Part.SMALL_FLOOR,rise);
        var stair=place(indoor,Part.MINI_STAIR,new PlaySnaps.Snap(new Grid(0,3),0,Dir.SOUTH,null,"",feet));
        var layout=indoor.world().stairs().get(stair.owned().getFirst());
        var physics=new CorePhysics(standard,indoor.world());
        var walker=new PlayPlayer(standard,physics,layout.bottom());
        for(int i=0;i<75;i++) walker.move(0,2,1.0/60,false);
        double reached=walker.feet().y();
        var edgeWalker=new PlayPlayer(standard,physics,new V(.75,1.5,4.0));
        for(int i=0;i<120;i++) edgeWalker.move(0,2,1.0/60,false);
        boolean fell=edgeWalker.feet().y()<1.25;

        long ticks=30_000;
        for(int i=0;i<5000;i++) player.move(0,0,1.0/60,false);
        long start=System.nanoTime();
        for(int i=0;i<ticks;i++) player.move(0,0,1.0/60,false);
        return new Check(before,placed,removed,closed,open,apex,landing,layout.top().y(),reached,fell,
            (System.nanoTime()-start)/(ticks*1000.0));
    }

    private static Piece place(PlayConstruction construction,Part part,PlaySnaps.Snap point) {
        var preview=construction.preview(part,point,null);
        if(!construction.place(preview)) throw new IllegalStateException(part + " audit: " + preview.reason());
        return construction.plan().all(Piece.class).getLast();
    }
}
