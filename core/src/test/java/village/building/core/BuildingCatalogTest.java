package village.building.core;

import com.badlogic.gdx.utils.JsonReader;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;
import static village.building.core.PlayCatalog.*;

class BuildingCatalogTest {
    private final BuildingStandard standard=BuildingStandard.load();
    private final BuildingCatalog catalog=BuildingCatalog.installed();
    private static final Ground GROUND=(x,z)->-.18;

    @Test void everyVariantUsesItsExistingStructuralTypeAndHasAThumbnailSpecimen() {
        assertEquals(11,catalog.categories().size());
        int countryside=0, imported=0;
        for(var group:catalog.categories()) for(var type:group.types()) {
            var variants=catalog.variants(type.id());
            assertEquals(3,variants.stream().filter(v->v.collection().id().equals("countryside")).count(),type.id());
            for(var variant:variants) {
                assertSame(type,variant.type());
                var sample=CatalogSamples.create(standard,variant);
                assertEquals(variant.id(),sample.plan().all(Piece.class).getFirst().variant());
                var world=sample.world();
                assertTrue(!world.bodies().isEmpty() || !world.planes().isEmpty() || !world.closures().isEmpty()
                    || world.portals().stream().anyMatch(portal->portal.opening().leaf()),variant.id());
                if(variant.collection().id().equals("countryside")) countryside++;
                if(ImportedArchitecture.supports(variant)) imported++;
            }
        }
        assertEquals(Part.values().length*3,countryside);
        assertEquals(58,imported);
    }

    @Test void mixedInstancesKeepIndependentIdsThroughSaveAndOpeningUsesTheOwnProduct() {
        var play=construction(UNLIMITED,PlayConstruction.empty());
        place(play,Part.FOUNDATION,0,"natural");
        place(play,Part.FOUNDATION,6,"dark");
        var edge=new Edge(new Grid(0,0),new Grid(6,0));
        var wall=play.preview(Part.WINDOW_WALL,snap(0,edge,""),null,product(Part.WINDOW_WALL,"honey").id());
        assertTrue(play.place(wall),wall.reason());
        var opening=play.plan().all(Opening.class).getFirst();
        var fitting=play.preview(Part.WINDOW,snap(0,edge,"opening:"+opening.id()),null,product(Part.WINDOW,"dark").id());
        assertTrue(play.place(fitting),fitting.reason());
        var restored=BlueprintIO.decode(BlueprintIO.encode(play.plan()));
        assertEquals(play.plan(),restored);
        var pieces=restored.all(Piece.class);
        assertEquals(List.of("natural","dark","honey","dark"),pieces.stream().map(p->catalog.resolve(p).finish().id()).toList());
        assertEquals(opening.id(),pieces.getLast().mount());
        assertEquals(play.world().bodies(),construction(UNLIMITED,restored).world().bodies());
    }

    @Test void variantKeepsGeometryAndCanBeDeniedByResourceProvider() {
        var left=construction(UNLIMITED,PlayConstruction.empty());
        var right=construction(UNLIMITED,PlayConstruction.empty());
        place(left,Part.FOUNDATION,0,"natural");
        place(right,Part.FOUNDATION,0,"dark");
        assertEquals(left.world().bodies(),right.world().bodies());
        assertEquals(left.world().points(),right.world().points());
        assertFalse(right.preview(Part.FOUNDATION,snap(6,null,""),null,product(Part.WALL,"dark").id()).allowed());
        var requests=new ArrayList<String>();
        var deny=construction((type,variant)->{requests.add(variant.id());return false;},PlayConstruction.empty());
        var refusal=deny.preview(Part.FOUNDATION,snap(0,null,""),null,product(Part.FOUNDATION,"dark").id());
        assertEquals(List.of("countryside.dark.foundation"),requests);
        assertFalse(deny.place(refusal));
    }

    @Test void reloadDoesNotReuseRemovedInstanceIdAndSchemaThreeGetsDefaultAppearance() {
        var play=construction(UNLIMITED,PlayConstruction.empty());
        place(play,Part.FOUNDATION,0,"natural");
        Piece removed=play.plan().all(Piece.class).getFirst();
        assertTrue(play.delete(removed).startsWith("Removed"));
        var next=construction(UNLIMITED,BlueprintIO.decode(BlueprintIO.encode(play.plan())));
        place(next,Part.FOUNDATION,0,"dark");
        assertNotEquals(removed.id(),next.plan().all(Piece.class).getFirst().id());

        var old=new JsonReader().parse(BlueprintIO.encode(next.plan()));
        old.get("schema").set(3L,"3");
        for(var element:old.get("elements")) if(element.getString(0).equals("piece")) element.remove(8);
        var legacy=BlueprintIO.decode(old.toJson(com.badlogic.gdx.utils.JsonWriter.OutputType.json)).all(Piece.class).getFirst();
        assertEquals("",legacy.variant());
        assertEquals("honey",catalog.resolve(legacy).finish().id());
    }

    @Test void addingACollectionOnlyRequiresProductData() throws Exception {
        try(var stream=getClass().getResourceAsStream("/building-catalog/catalog.json")) {
            var parser=new JsonReader();
            var root=parser.parse(stream);
            root.get("collections").addChild(parser.parse("""
                {"id":"test-pack","name":"Panel test","default":"light","geometry":"panel","types":["WALL"],
                 "styles":[{"id":"light","name":"Light panels","interior":"ffffff","roof":"663333",
                   "material":"countryside.wood.natural","supply":{"WALL":{"packCount":3,
                   "massGrams":456,"costMinorUnits":1000,"resources":[{"id":"test-plank","quantity":2}]}}}]}
                """));
            var loaded=BuildingCatalog.read(root,standard);
            var custom=loaded.variant("test-pack.light.wall");
            assertEquals(catalog.defaultVariant("WALL").type(),custom.type());
            assertEquals(BuildingCatalog.Geometry.PANEL,custom.finish().geometry());
            assertEquals(3,custom.supply().packCount());
            assertEquals(List.of(new BuildingCatalog.Resource("test-plank",2)),custom.supply().resources());
        }
    }

    private static PlaySnaps.Snap snap(int x,Edge edge,String host) {
        return new PlaySnaps.Snap(new Grid(x,0),0,Dir.SOUTH,edge,host,new V(x*.5,0,0));
    }

    private void place(PlayConstruction construction,Part type,int x,String style) {
        var picked=product(type,style);
        var ghost=construction.preview(type,snap(x,null,""),null,picked.id());
        assertTrue(construction.place(ghost),ghost.reason());
    }

    private BuildingCatalog.Variant product(Part part,String style) {
        return catalog.variants(part.name()).stream().filter(v->v.finish().id().equals(style)).findFirst().orElseThrow();
    }

    private PlayConstruction construction(Resources resources, Blueprint initial) {
        return new PlayConstruction(standard,GROUND,initial,resources);
    }
}
