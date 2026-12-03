package village.region;

import village.building.BuildingSiteSurvey;

import java.util.Locale;

/** Read-only fit test at the existing plot centers and bearings. */
public final class BuildingGroundProbe {
    private BuildingGroundProbe() {}

    public static void main(String[] args) {
        Locale.setDefault(Locale.ROOT);
        var design = RegionDesign.load();
        var ground = new RegionGround(design, new RegionNetwork(design));
        ground.generateLandscape();
        System.out.println("plot,terrain_rise_m,finished_floor_m,deepest_kit_section_m,foundation_samples,errors");
        for (var plot : design.plots()) {
            var area = plot.area();
            double heading = Math.toRadians(area.heading());
            float cos = (float) Math.cos(heading), sin = (float) Math.sin(heading);
            var fit = BuildingSiteSurvey.check((localX, localZ) -> {
                float x = localX - 6.5f;
                float z = localZ - 5;
                return ground.height(area.center().x() + x*cos - z*sin, area.center().z() + x*sin + z*cos);
            });
            System.out.printf("%s,%.3f,%.2f,%.3f,%d,%d%n",plot.id(),fit.groundRise(),fit.finishedFloor(),
                fit.deepestSection(),fit.contacts(),fit.errors());
        }
    }
}
