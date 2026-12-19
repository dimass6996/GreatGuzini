package village.building.core;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;
import static village.building.core.PlayCatalog.*;

class BrickCollectionTest {
    private static final String HEARTH="brick-collection.hearth.";
    private static final Ground GROUND=(x,z)->-.33;
    private final BuildingStandard standard=BuildingStandard.load();
    private final BuildingCatalog catalog=BuildingCatalog.installed();

    @Test void offersResolveToAuthoredNodesWithIndependentGlazingAndVertexColors() throws Exception {
        JsonValue glb;
        try(var stream=getClass().getResourceAsStream("/brick-collection/kit.glb")) {
            assertNotNull(stream);
            var head=ByteBuffer.wrap(stream.readNBytes(20)).order(ByteOrder.LITTLE_ENDIAN);
            assertEquals(0x46546C67,head.getInt(0));
            glb=new JsonReader().parse(new String(stream.readNBytes(head.getInt(12)),StandardCharsets.UTF_8));
        }
        var names=new ArrayList<String>();
        for(var node:glb.get("nodes")) if(node.has("mesh")) names.add(node.getString("name"));
        assertTrue(names.containsAll(List.of("hearth-corner","hearth-truss","hearth-stringcourse")));
        int offers=0;
        for(var category:catalog.categories()) for(var type:category.types()) for(var variant:catalog.variants(type.id())) {
            if(!ImportedArchitecture.brickVariant(variant)) continue;
            assertFalse(variant.models().isEmpty(),variant.id());
            assertTrue(names.containsAll(variant.models()),variant.id());
            assertEquals(variant.id(),CatalogSamples.create(standard,variant).plan().all(Piece.class).getFirst().variant());
            offers++;
        }
        assertEquals(21,offers);
        var slots=new ArrayList<String>();
        for(var material:glb.get("materials")) {
            slots.add(material.getString("name"));
            if(material.getString("name").equals("Glass")) assertEquals("BLEND",material.getString("alphaMode"));
        }
        assertTrue(slots.containsAll(List.of("Brick","Stone","Mortar","Plaster","Wood","Metal","Glass","Roof")));
        for(var mesh:glb.get("meshes")) for(var primitive:mesh.get("primitives"))
            assertTrue(primitive.get("attributes").has("COLOR_0"));
    }

    @Test void mixedFullAndHalfWallsKeepCoreGeometryAndIndependentFittingIdentity() {
        var mixed=scene(HEARTH,"countryside.honey.");
        var timber=scene("countryside.honey.","countryside.honey.");
        assertEquals(timber.world().bodies(),mixed.world().bodies());
        assertEquals(timber.world().points(),mixed.world().points());
        assertEquals(timber.world().portals(),mixed.world().portals());
        assertEquals(mixed.plan(),BlueprintIO.decode(BlueprintIO.encode(mixed.plan())));
        assertTrue(mixed.plan().all(Piece.class).stream().anyMatch(p->p.variant().equals(HEARTH+"window")));
    }

    private PlayConstruction scene(String facade,String fitting) {
        var play=new PlayConstruction(standard,GROUND,PlayConstruction.empty(),UNLIMITED);
        var origin=new Grid(0,0);
        put(play,Part.FOUNDATION,origin,null,"", facade+"foundation");
        put(play,Part.HALF_FOUNDATION,new Grid(6,0),null,"", HEARTH+"half_foundation");
        var edge=new Edge(origin,origin.add(6,0));
        put(play,Part.WINDOW_WALL,origin,edge,"",facade+"window_wall");
        var opening=play.plan().all(Opening.class).getFirst();
        assertFalse(opening.leaf());
        put(play,Part.WINDOW,origin,edge,"opening:"+opening.id(),
            facade.startsWith(HEARTH)?HEARTH+"window":fitting+"window");
        var half=new Edge(new Grid(6,0),new Grid(9,0));
        put(play,Part.NARROW_WALL,half.a(),half,"",fitting+"narrow_wall");
        return play;
    }

    private void put(PlayConstruction construction,Part part,Grid grid,Edge edge,String host,String variant) {
        var snap=new PlaySnaps.Snap(grid,0,Dir.SOUTH,edge,host,new V(standard.m(grid.x()),0,standard.m(grid.z())));
        var preview=construction.preview(part,snap,null,variant);
        assertTrue(construction.place(preview),preview.reason());
    }
}
