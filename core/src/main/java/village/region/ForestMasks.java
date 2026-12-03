package village.region;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import village.assets.AssetCatalog;

import java.util.ArrayList;
import java.util.List;

final class ForestMasks {
    private record PlotMask(RegionDesign.Area area, float margin) {
        float distance(float x, float z) { return RegionGround.areaDistance(area, x, z) - margin; }
    }

    private final RegionDesign region;
    private final RegionGround ground;
    private final RegionNetwork network;
    private final List<PlotMask> construction = new ArrayList<>();
    private final List<PlotMask> buildings = new ArrayList<>();
    private final List<PlotMask> rocks = new ArrayList<>();
    private final List<RegionDesign.Biome> open;
    private final Vector3 normal = new Vector3();

    ForestMasks(RegionDesign region, RegionGround ground, RegionNetwork network, AssetCatalog catalog) {
        this.region = region;
        this.ground = ground;
        this.network = network;
        open = region.biomes().stream().filter(b -> b.type().equals("meadow") || b.type().equals("field")).toList();
        for (var plot : region.plots()) {
            var area = plot.area();
            construction.add(new PlotMask(area, 1.2f));
            buildings.add(new PlotMask(inside(area, -area.width() * 0.19f, -area.depth() * 0.23f,
                plot.houseWidth() + 0.7f, plot.houseDepth() + 0.65f), 1.2f));
        }
        for (var site : region.sites()) {
            construction.add(new PlotMask(site.area(), 2.4f));
            for (var building : site.buildings()) {
                if (building.height() >= 1) {
                    buildings.add(new PlotMask(inside(site.area(), building.x(), building.z(),
                        building.width() + 1, building.depth() + 1), 1.2f));
                }
            }
        }
        for (var rock : ground.usesValidatedRocks() ? List.<RegionDesign.Rock>of() : region.rocks()) {
            var model = catalog.asset(rock.model());
            rocks.add(new PlotMask(new RegionDesign.Area(new RegionDesign.Point(rock.x(), rock.z()), 0,
                model.width() * rock.scale(), model.depth() * rock.scale(), rock.yaw()), 0.4f));
        }
    }

    private static RegionDesign.Area inside(RegionDesign.Area area, float x, float z, float w, float d) {
        float cos = MathUtils.cosDeg(area.heading()), sin = MathUtils.sinDeg(area.heading());
        var center = new RegionDesign.Point(area.center().x() + x * cos + z * sin, area.center().z() - x * sin + z * cos);
        return new RegionDesign.Area(center, area.grade(), w, d, area.heading());
    }

    float suitability(float x, float z) {
        float boundary = Math.min(Math.min(x, z), Math.min(region.width() - x, region.depth() - z));
        float fade = RegionGround.smooth(7, 24, boundary);
        if (fade == 0) return 0;
        for (var biome : open) {
            fade *= RegionGround.smooth(0, 17, RegionGround.polygonDistance(biome.outline(), x, z));
            if (fade == 0) return 0;
        }
        float road = network.roadsAt.edgeDistance(x, z);
        float water = waterEdge(x, z);
        float built = Math.min(distance(construction, x, z), distance(buildings, x, z));
        float stone = distance(rocks, x, z);
        return fade * ground.cliffVegetation(x, z) * RegionGround.smooth(1.3f, 9.0f, road) * RegionGround.smooth(2, 13, water)
            * RegionGround.smooth(0, 9, built) * RegionGround.smooth(0, 7, stone);
    }

    boolean excludes(float x, float z, float trunkRadius) {
        return network.roadsAt.edgeDistance(x, z) < trunkRadius + 1.0f
            || waterEdge(x, z) < trunkRadius + 1.2f
            || distance(construction, x, z) < trunkRadius
            || distance(buildings, x, z) < trunkRadius
            || distance(rocks, x, z) < trunkRadius
            || slopeNormal(x, z) < 0.52f
            || !ground.cliffSupportsTree(x, z, trunkRadius)
            || ground.cliffBlocks(x, z, ground.plantHeight(x, z), trunkRadius);
    }

    float slopeNormal(float x, float z) { return ground.plantSlope(x, z, ground.normal(x, z, normal).y); }
    float waterEdge(float x, float z) {
        return ground.waterEdge(x, z);
    }

    private static float distance(List<PlotMask> masks, float x, float z) {
        float best = Float.POSITIVE_INFINITY;
        for (var mask : masks) best = Math.min(best, mask.distance(x, z));
        return best;
    }
}
