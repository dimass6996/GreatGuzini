package village.building;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class BuildingArtTest {
    private final BuildingKit kit=new BuildingKit();
    private final BuildingArt art=new BuildingArt();
    private final BuildingSerializer codec=new BuildingSerializer();
    private final BuildingAssembler assembler=new BuildingAssembler(kit);

    @Test void stylesKeepBlueprintsSlotsAndCollisionContract() {
        for (String id:List.of("estate","cottage","ribbon")) {
            var plan=codec.example(id);
            String original=codec.encode(plan);
            var baseline=assembler.assemble(plan);
            for (String style:List.of("soft","chunky","cartoon")) {
                var overlay=art.presentation(baseline,art.style(style));
                assertEquals(baseline.size(),overlay.size());
                int variants=0;
                for (int i=0;i<baseline.size();i++) {
                    var before=baseline.get(i);
                    var after=overlay.get(i);
                    assertSame(before.instance(),after.instance());
                    assertSame(before.definition().sockets(),after.definition().sockets());
                    assertSame(before.definition().collision(),after.definition().collision());
                    assertEquals(before.definition().dimensions(),after.definition().dimensions());
                    assertEquals(before.definition().pivot(),after.definition().pivot());
                    assertEquals(before.definition().version(),after.definition().version());
                    assertTrue(after.definition().slots().stream().allMatch(kit.slots::contains));
                    if (!before.definition().model().equals(after.definition().model())) {
                        variants++;
                        assertTrue(after.definition().model().startsWith("art/"+style+"/"));
                    }
                }
                assertTrue(variants>20);
                assertEquals(original,codec.encode(plan));
            }
        }
    }

    @Test void roofProfilesAndCasingGrowWithoutMovingTheirAnchors() {
        var baseline=assembler.assemble(codec.example("estate"));
        float previousRoof=0,previousSill=0;
        for (String style:List.of("soft","chunky","cartoon")) {
            var variant=art.presentation(baseline,art.style(style));
            var roof=variant.stream().filter(p->p.definition().id().equals("roof-gable-4-5")).findFirst().orElseThrow().definition();
            var frame=variant.stream().filter(p->p.definition().id().equals("frame-ext-window")).findFirst().orElseThrow().definition();
            assertTrue(roof.bounds().maxY()>previousRoof);
            assertTrue(-frame.bounds().minZ()>previousSill);
            previousRoof=roof.bounds().maxY();
            previousSill=-frame.bounds().minZ();
        }
    }
}
