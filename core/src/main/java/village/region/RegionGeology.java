package village.region;

import java.util.ArrayList;
import java.util.List;

final class RegionGeology {
    static List<CliffStudy> build(RegionDesign design, RegionNetwork network, RegionGround ground,
                                  CliffAssets assets, RegionBatch batches, RegionBatch landscape,
                                  float lodDistance, NaturalPlacement placement) {
        var result = new ArrayList<CliffStudy>();
        for (var form : fit(design, network, ground)) {
            result.add(new CliffStudy(form, ground, assets, batches, lodDistance, placement, landscape));
        }
        return List.copyOf(result);
    }

    static List<CliffStudy.Plotted> fit(RegionDesign design, RegionNetwork network, RegionGround ground) {
        ground.generateLandscape();
        ground.shapeExposedBedrock(CliffDefinition.regionalBedrock(), CliffDefinition.loadStudy().protection());
        ground.fitCascadeBed(CliffDefinition.cascadeBed());
        var forms = new ArrayList<CliffStudy.Plotted>();
        var definitions = CliffDefinition.regionCliffs();
        int landforms = CliffDefinition.verifyRegionCoverage(design, definitions);
        for (var definition : definitions) {
            forms.add(CliffStudy.design(design, network, ground, definition));
        }
        for (var form : forms) {
            ground.fitCliffTerrain(form.surface());
            ground.dressCliffGround(form.surface(), form.definition().stone());
        }
        for (var form : forms) {
            for (var column : form.surface().columns()) {
                var base = column.vertices().getFirst();
                // The adjoining terrain collars all have to settle before the buried skirt is seated.
                base.y = Math.min(base.y, ground.height(base.x, base.z) - .65f);
            }
        }
        System.out.printf("Regional geology | %d mapped rock formations | %d cliff sections%n", landforms, forms.size());
        return List.copyOf(forms);
    }

    private RegionGeology() {}
}
