package village.building.core;

import com.badlogic.gdx.utils.JsonReader;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;
import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;
import static village.building.core.PlayCatalog.*;

class ImportedArchitectureTest {
    private final BuildingStandard standard=BuildingStandard.load();
    private final BuildingCatalog catalog=BuildingCatalog.installed();

    @Test void eachOfferPointsToAnExportedPackMeshWithExactOriginMetadata() throws Exception {
        try(var stream=getClass().getResourceAsStream("/imported-architecture/kit.glb");
            var manifest=getClass().getResourceAsStream("/imported-architecture/provenance.json")) {
            assertNotNull(stream);
            assertNotNull(manifest);
            var head=ByteBuffer.wrap(stream.readNBytes(20)).order(ByteOrder.LITTLE_ENDIAN);
            assertEquals(0x46546C67,head.getInt(0));
            assertEquals(2,head.getInt(4));
            var json=new JsonReader();
            var model=json.parse(new String(stream.readNBytes(head.getInt(12)),StandardCharsets.UTF_8));
            var donor=json.parse(manifest);
            var nodes=new HashSet<String>();
            for(var node:model.get("nodes")) if(node.has("mesh")) nodes.add(node.getString("name"));
            for(Part part:Part.values()) for(var variant:catalog.variants(part.name())) {
                if(!ImportedArchitecture.supports(variant)) continue;
                assertFalse(variant.models().isEmpty(),variant.id());
                for(String id:variant.models()) {
                    assertTrue(nodes.contains(id),id);
                    var info=donor.get(id);
                    assertNotNull(info,id);
                    assertTrue(info.getInt("triangles")>0,id);
                    assertTrue(info.get("sources").size>0,id);
                }
            }
        }
    }

    @Test void swappingOnlyTheArtKeepsTheSameOpeningsSnapGeometryAndCollisions() {
        var timber=house("imported-town.timber.");
        var brick=house("imported-town.brick.");
        assertEquals(timber.world().bodies(),brick.world().bodies());
        assertEquals(timber.world().points(),brick.world().points());
        assertEquals(timber.world().portals(),brick.world().portals());
        assertEquals(brick.plan(),BlueprintIO.decode(BlueprintIO.encode(brick.plan())));
        assertNotEquals(brick.plan().all(Piece.class).getFirst().variant(),timber.plan().all(Piece.class).getFirst().variant());
    }

    private PlayConstruction house(String prefix) {
        var play=new PlayConstruction(standard,(x,z)->-.17,PlayConstruction.empty(),UNLIMITED);
        var origin=new Grid(0,0);
        put(play,Part.FOUNDATION,new PlaySnaps.Snap(origin,0,Dir.SOUTH,null,"",new V(0,0,0)),prefix+"foundation");
        var edge=new Edge(origin,origin.add(6,0));
        put(play,Part.WINDOW_WALL,new PlaySnaps.Snap(origin,0,Dir.SOUTH,edge,"",new V(1.5,0,0)),prefix+"window_wall");
        var opening=play.plan().all(Opening.class).getFirst();
        put(play,Part.WINDOW,new PlaySnaps.Snap(origin,0,Dir.SOUTH,edge,"opening:"+opening.id(),new V(1.5,1.6,0)),prefix+"window");
        return play;
    }

    private static void put(PlayConstruction construction,Part part,PlaySnaps.Snap snap,String variant) {
        var preview=construction.preview(part,snap,null,variant);
        assertTrue(construction.place(preview),preview.reason());
    }
}
