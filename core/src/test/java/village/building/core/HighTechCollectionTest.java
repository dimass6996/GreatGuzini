package village.building.core;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;
import static village.building.core.PlayCatalog.*;

class HighTechCollectionTest {
    private static final Ground GROUND=(x,z)->-.17;
    private static final String GRAPHITE="high-tech.graphite.";
    private static final String GLASS="high-tech.architectural-glass.";
    private static final String TIMBER="countryside.honey.";
    private final BuildingStandard standard=BuildingStandard.load();
    private final BuildingCatalog catalog=BuildingCatalog.installed();

    @Test void allApplicableTypesHaveNativeAssetsAndUseTheExistingPlacementContract() throws Exception {
        JsonValue glb;
        try (var in=getClass().getResourceAsStream("/high-tech/kit.glb")) {
            assertNotNull(in);
            var header=ByteBuffer.wrap(in.readNBytes(20)).order(ByteOrder.LITTLE_ENDIAN);
            assertEquals(0x46546C67,header.getInt(0));
            glb=new JsonReader().parse(new String(in.readNBytes(header.getInt(12)),StandardCharsets.UTF_8));
        }
        var names=new ArrayList<String>();
        for(var node:glb.get("nodes")) if(node.has("mesh")) names.add(node.getString("name"));
        Set<Part> covered=EnumSet.noneOf(Part.class);
        int total=0;
        for(var category:catalog.categories()) for(var type:category.types()) for(var offer:catalog.variants(type.id())) {
            if(!ImportedArchitecture.highTechVariant(offer)) continue;
            assertFalse(offer.models().isEmpty(),offer.id());
            assertTrue(names.containsAll(offer.models()),offer.id());
            assertEquals(offer.id(),CatalogSamples.create(standard,offer).plan().all(Piece.class).getFirst().variant());
            covered.add(Part.valueOf(type.id()));
            total++;
        }
        var expected=EnumSet.allOf(Part.class);
        expected.removeAll(Set.of(Part.SHED,Part.HALF_SHED,Part.RIDGE,Part.GABLE_PANEL));
        assertEquals(expected,covered);
        assertEquals(87,total);
        assertEquals(108,catalog.categories().stream().flatMap(c->c.types().stream())
            .flatMap(t->catalog.variants(t.id()).stream()).filter(v->v.collection().id().equals("countryside")).count());
        for(var material:glb.get("materials")) if(material.getString("name").equals("Glass")) {
            assertEquals("BLEND",material.getString("alphaMode"));
            assertTrue(material.getBoolean("doubleSided",false));
        }
    }

    @Test void countrysideAndHighTechAreInterchangeableUnderTheSameCollisionAndSaveContract() {
        var modern=mixed(GRAPHITE,GLASS);
        var wood=mixed(TIMBER,TIMBER);
        assertEquals(wood.world().bodies(),modern.world().bodies());
        assertEquals(wood.world().points(),modern.world().points());
        assertEquals(wood.world().portals(),modern.world().portals());
        assertEquals(modern.plan(),BlueprintIO.decode(BlueprintIO.encode(modern.plan())));
        assertEquals(Set.of("high-tech","countryside"),modern.plan().all(Piece.class).stream()
            .map(p->catalog.variant(p.variant()).collection().id()).collect(java.util.stream.Collectors.toSet()));
    }

    @Test void aFullRoofJoinsTwoHalfRoofsWithoutInternalParapets() {
        Roof full=flat("full",0,new Area(0,0,6,6));
        Roof front=flat("front",0,new Area(6,0,6,3));
        Roof back=flat("back",0,new Area(6,3,6,3));
        var runs=edges(Map.of(full.id(),full,front.id(),front,back.id(),back));
        assertEquals(0,runs.get(full.id()).stream().filter(e->e.normal()==Dir.EAST).count());
        assertEquals(0,runs.get(front.id()).stream().filter(e->e.normal()==Dir.WEST || e.normal()==Dir.SOUTH).count());
        assertEquals(0,runs.get(back.id()).stream().filter(e->e.normal()==Dir.WEST || e.normal()==Dir.NORTH).count());
        assertTrue(runs.get(full.id()).stream().anyMatch(e->e.normal()==Dir.NORTH));
        assertTrue(runs.get(front.id()).stream().anyMatch(e->e.normal()==Dir.EAST));
    }

    @Test void wallAtTheUpperStoreyInterruptsTheParapetAndLeavesTheFreeEdges() {
        Roof lower=flat("lower",0,new Area(0,0,6,6));
        var upper=new Wall("upper",1,new Edge(new Grid(6,0),new Grid(6,6)),true);
        var runs=edges(Map.of(lower.id(),lower,upper.id(),upper)).get(lower.id());
        assertTrue(runs.stream().anyMatch(e->e.normal()==Dir.WEST));
        assertTrue(runs.stream().anyMatch(e->e.normal()==Dir.NORTH));
        assertTrue(runs.stream().noneMatch(e->e.normal()==Dir.EAST && e.start()<2.99 && e.end()>.01));
    }

    @Test void modularRoofCanCoverAnOpenBayOnlyWithABearingModule() {
        var elements=new java.util.LinkedHashMap<String,Element>();
        Area longPad=new Area(0,0,9,6);
        Roof roof=flat("roof",1,new Area(0,0,6,6));
        for(Element element:List.of(new Level("ground",0),new Level("upstairs",1),
            new Foundation("foundation",longPad),new Deck("floor",0,longPad,DeckUse.ROOM),
            new Deck("half-floor",1,new Area(6,0,3,6),DeckUse.ROOM),roof,
            new Piece("roof-piece","FLAT",1,new Grid(0,0),Dir.NORTH,List.of(roof.id()),"",GRAPHITE+"flat"))) {
            elements.put(element.id(),element);
        }
        var validator=new CoreValidator(standard,GROUND);
        var floating=new Blueprint("Void",0,0,elements,Map.of(),List.of());
        assertTrue(validator.inspect(floating,false).issues().stream().anyMatch(i->i.code().equals("MODULE_SUPPORT")));
        var bearing=new Wall("bearing",1,new Edge(new Grid(6,0),new Grid(6,6)),true);
        elements.put(bearing.id(),bearing);
        var supported=new Blueprint("Void",0,0,elements,Map.of(),List.of());
        assertTrue(validator.inspect(supported,false).valid(),
            ()->validator.inspect(supported,false).issues().toString());
    }

    private Map<String,List<HighTechRoofEdges.EdgeRun>> edges(Map<String,Element> elements) {
        var plan=new Blueprint("Roof",0,0,elements,Map.of(),List.of());
        return HighTechRoofEdges.from(standard,plan,new CoreGeometry(standard,GROUND).derive(plan));
    }

    private static Roof flat(String id,int level,Area area) {
        return new Roof(id,level,area,RoofForm.FLAT,Dir.EAST,0,0,180);
    }

    private PlayConstruction mixed(String wall,String glazing) {
        var play=new PlayConstruction(standard,GROUND,PlayConstruction.empty(),UNLIMITED);
        var a=new Grid(0,0);
        place(play,Part.FOUNDATION,a,null,"",wall+"foundation");
        place(play,Part.HALF_FOUNDATION,a.add(6,0),null,"",wall+"half_foundation");
        var front=new Edge(a,a.add(6,0));
        place(play,Part.PANORAMA_WALL,a,front,"",wall+"panorama_wall");
        var aperture=play.plan().all(Opening.class).getFirst();
        assertFalse(aperture.leaf());
        place(play,Part.PANORAMA,a,front,"opening:"+aperture.id(),glazing+"panorama");
        var side=new Edge(a.add(6,0),a.add(9,0));
        place(play,Part.NARROW_WALL,side.a(),side,"",TIMBER+"narrow_wall");
        return play;
    }

    private void place(PlayConstruction play,Part part,Grid at,Edge edge,String host,String variant) {
        var snap=new PlaySnaps.Snap(at,0,Dir.SOUTH,edge,host,new V(standard.m(at.x()),0,standard.m(at.z())));
        var choice=play.preview(part,snap,null,variant);
        assertTrue(play.place(choice),choice.reason());
    }
}
