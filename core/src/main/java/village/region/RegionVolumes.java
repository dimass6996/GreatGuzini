package village.region;

import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.ModelCache;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.utils.MeshPartBuilder;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import village.assets.AssetCatalog;
import village.assets.ModelLibrary;
import village.render.Daylight;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

final class RegionVolumes {
    private static final int PROP_TILE = 80;
    private record Cell(int x, int z) {}
    private RegionVolumes() {}

    static void buildings(RegionDesign design, RegionGround ground, RegionBatch batches) {
        buildings(design,ground,batches,null);
    }

    static void buildings(RegionDesign design, RegionGround ground, RegionBatch batches, String emptyPlot) {
        Material house = Daylight.matte("ded4b6");
        Material roof = Daylight.matte("9b6147");
        Material window = Daylight.matte("667e8a");
        Material siteOutline = Daylight.matte("e2d592");
        Material drive = Daylight.matte("b5a680");
        for (var plot : design.plots()) {
            var area = plot.area();
            var builder = new ModelBuilder();
            builder.begin();
            outline(builder, area, ground, siteOutline);
            Vector3 center = at(area, -area.width() * 0.19f, -area.depth() * 0.23f, area.grade());
            float y = ground.height(center.x, center.z);
            center.y = y;
            if(!plot.id().equals(emptyPlot)) house(builder, center, plot.houseWidth(), plot.houseDepth(), plot.houseHeight(), area.heading(), house, roof, window);
            var yard = builder.part("yard", GL20.GL_TRIANGLES, RegionMeshes.SOLID, drive);
            var pad = at(area, -area.width() * 0.19f, 0, area.grade());
            RegionMeshes.box(yard, pad.x, ground.height(pad.x, pad.z) + 0.07f, pad.z, 7.4f, 0.18f,
                area.depth() * 0.52f, area.heading());
            RegionMeshes.seal(builder.end(), batches, null);
        }

        for (var site : design.sites()) {
            var builder = new ModelBuilder();
            builder.begin();
            outline(builder, site.area(), ground, siteOutline);
            for (var building : site.buildings()) {
                buildVolume(site.area(), building, ground, builder);
            }
            RegionMeshes.seal(builder.end(), batches, null);
        }
    }

    static void house(ModelBuilder builder, Vector3 center, float width, float depth, float height, float heading,
                      Material house, Material roof, Material window) {
        float eave = height * 0.71f;
        var walls = builder.part("house", GL20.GL_TRIANGLES, RegionMeshes.SOLID, house);
        RegionMeshes.box(walls, center.x, center.y + eave / 2, center.z, width, eave, depth, heading);
        var roofs = builder.part("roof", GL20.GL_TRIANGLES, RegionMeshes.SOLID, roof);
        gable(roofs, center, center.y + eave, width + 0.7f, depth + 0.65f, height - eave, heading);
        var detail = builder.part("doors-and-windows", GL20.GL_TRIANGLES, RegionMeshes.SOLID, window);
        for (int i = -1; i <= 1; i++) {
            var panel = new Vector3(i * width * 0.27f, 0, depth / 2 + 0.03f).rotate(Vector3.Y, heading).add(center);
            RegionMeshes.box(detail, panel.x, center.y + (i == 0 ? 1.1f : 2.17f), panel.z,
                i == 0 ? 1.13f : 1.85f, i == 0 ? 2.2f : 1.15f, 0.12f, heading);
            if (eave >= 5.2f) {
                RegionMeshes.box(detail, panel.x, center.y + 4.65f, panel.z, 1.85f, 1.15f, 0.12f, heading);
            }
        }
    }

    private static void buildVolume(RegionDesign.Area area, RegionDesign.Building b,
                                    RegionGround ground, ModelBuilder builder) {
        Vector3 p = at(area, b.x(), b.z(), area.grade());
        float y = ground.height(p.x, p.z);
        String color = switch (b.use()) {
            case "SUPERMARKET" -> "b7ad88";
            case "BUILDING SUPPLY" -> "ba8864";
            case "MARKET", "SHELTER" -> "bda376";
            case "PARKING" -> "656666";
            case "LOADING" -> "989390";
            case "GREENHOUSE" -> "9eae8d";
            case "FUEL" -> "c1b09c";
            default -> "a3a9a4";
        };
        var body = builder.part(b.use(), GL20.GL_TRIANGLES, RegionMeshes.SOLID, Daylight.matte(color));
        boolean pitched = b.use().equals("BARN") || b.use().equals("SHELTER");
        float wallHeight = b.height() < 1 ? b.height() : pitched ? b.height() * 0.83f : b.height() - 0.73f;
        RegionMeshes.box(body, p.x, y + wallHeight / 2, p.z, b.width(), wallHeight, b.depth(), area.heading());
        if (b.height() < 1) {
            if (b.use().equals("PARKING")) parkingMarks(b, area, y, builder);
            return;
        }
        var top = builder.part(b.use() + " roof", GL20.GL_TRIANGLES, RegionMeshes.SOLID, Daylight.matte("747c74"));
        if (pitched) {
            gable(top, p, y + wallHeight, b.width() + 1, b.depth() + 1, b.height() - wallHeight, area.heading());
        } else {
            RegionMeshes.box(top, p.x, y + b.height() - 0.39f, p.z, b.width() + 0.9f, 0.78f, b.depth() + 0.8f,
                area.heading());
        }
    }

    private static void parkingMarks(RegionDesign.Building b, RegionDesign.Area area, float y, ModelBuilder builder) {
        var lines = builder.part("parking bays", GL20.GL_TRIANGLES, RegionMeshes.SOLID, Daylight.matte("ddd6bf"));
        for (int x = 4; x < b.width() - 4; x += 3) {
            for (int row = -1; row <= 1; row += 2) {
                var t = at(area, b.x() - b.width() / 2 + x, b.z() + row * b.depth() * 0.27f, y);
                RegionMeshes.box(lines, t.x, y + b.height() + 0.022f, t.z, 0.13f, 0.029f, 5.3f, area.heading());
            }
        }
    }

    private static void outline(ModelBuilder builder, RegionDesign.Area area, RegionGround ground, Material material) {
        var line = builder.part("limits", GL20.GL_TRIANGLES, RegionMeshes.SOLID, material);
        for (int side = 0; side < 4; side++) {
            boolean sx = side % 2 == 0;
            float constant = (side < 2 ? -1 : 1) * (sx ? area.depth() : area.width()) / 2;
            float span = sx ? area.width() : area.depth();
            for (float d = -span / 2 + 5; d < span / 2; d += 11) {
                for (int n = -4; n < 4; n += 4) {
                    Vector3 a = stripePoint(area, ground, sx, d + n, constant - 0.39f);
                    Vector3 b = stripePoint(area, ground, sx, d + n + 4, constant - 0.39f);
                    Vector3 c = stripePoint(area, ground, sx, d + n, constant + 0.39f);
                    Vector3 e = stripePoint(area, ground, sx, d + n + 4, constant + 0.39f);
                    if (sx) { triangle(line, a, c, b); triangle(line, b, c, e); }
                    else { triangle(line, a, b, c); triangle(line, b, e, c); }
                }
            }
        }
    }

    private static Vector3 stripePoint(RegionDesign.Area area, RegionGround ground, boolean sx, float along, float side) {
        var point = at(area, sx ? along : side, sx ? side : along, 0);
        point.y = ground.height(point.x, point.z) + 0.11f;
        return point;
    }

    private static Vector3 at(RegionDesign.Area area, float u, float v, float y) {
        return new Vector3(u, 0, v).rotate(Vector3.Y, area.heading()).add(area.center().x(), y, area.center().z());
    }

    private static void gable(MeshPartBuilder m, Vector3 center, float eaves, float w, float d, float rise, float angle) {
        Vector3 a = corner(center, -w / 2, eaves, -d / 2, angle), b = corner(center, w / 2, eaves, -d / 2, angle);
        Vector3 c = corner(center, -w / 2, eaves, d / 2, angle), e = corner(center, w / 2, eaves, d / 2, angle);
        Vector3 ridgeA = corner(center, -w / 2, eaves + rise, 0, angle);
        Vector3 ridgeB = corner(center, w / 2, eaves + rise, 0, angle);
        triangle(m, a, ridgeA, ridgeB); triangle(m, a, ridgeB, b);
        triangle(m, ridgeA, c, e); triangle(m, ridgeA, e, ridgeB);
        triangle(m, a, c, ridgeA); triangle(m, b, ridgeB, e);
    }

    private static Vector3 corner(Vector3 center, float x, float y, float z, float angle) {
        return new Vector3(x, 0, z).rotate(Vector3.Y, angle).add(center.x, y, center.z);
    }

    private static void triangle(MeshPartBuilder m, Vector3 a, Vector3 b, Vector3 c) {
        var n = new Vector3(b).sub(a).crs(new Vector3(c).sub(a)).nor();
        m.triangle(new MeshPartBuilder.VertexInfo().setPos(a).setNor(n),
            new MeshPartBuilder.VertexInfo().setPos(b).setNor(n), new MeshPartBuilder.VertexInfo().setPos(c).setNor(n));
    }

    static void studyFloor(ForestPlan plan, RegionGround ground, AssetCatalog catalog,
                           ModelLibrary library, RegionBatch batches, NaturalPlacement placement, CliffAssets assets) {
        var cells = new LinkedHashMap<Cell, List<ModelInstance>>();
        var random = new Random(780344);
        var normal = new Vector3();
        for (var tree : plan.trees) {
            float cx = tree.x() - plan.study.x(), cz = tree.z() - plan.study.z();
            if (Math.abs(cx) > plan.study.size() / 2 || Math.abs(cz) > plan.study.size() / 2
                || random.nextFloat() > 0.26f) continue;
            int instances = 2 + random.nextInt(5);
            for (int i = 0; i < instances; i++) {
                float x = tree.x() + (random.nextFloat() - 0.5f) * 4;
                float z = tree.z() + (random.nextFloat() - 0.5f) * 4;
                if (ground.normal(x, z, normal).y < 0.78f) continue;
                String model = i > 0 ? "kaykit-woodland-grass" : random.nextFloat() < 0.10f ? "forest-log" : "kaykit-woodland-bush";
                var instance = library.scene(catalog.asset(model).model()).modelInstance;
                float scale = 0.47f + random.nextFloat() * 0.54f;
                instance.transform.setToTranslation(x, ground.height(x, z) - 0.04f, z)
                    .rotate(Vector3.Y, random.nextFloat() * 360).scale(scale, scale, scale);
                if (placement != null) {
                    if (plan.excludesDecoration(x, z, .45f * scale)) continue;
                    var seated = placement.ground("understory", assets.get(model), instance.transform, scale, model.equals("forest-log"));
                    if (seated == null) continue;
                    instance.transform.set(seated.transform());
                }
                add(cells, x, z, instance);
            }
        }
        bake(cells, batches);
    }

    static void cliffs(RegionDesign design, RegionGround ground, AssetCatalog catalog,
                       ModelLibrary library, RegionBatch batches) {
        cliffs(design, ground, catalog, library, batches, rock -> true);
    }

    static void cliffs(RegionDesign design, RegionGround ground, AssetCatalog catalog,
                       ModelLibrary library, RegionBatch batches, java.util.function.Predicate<RegionDesign.Rock> include) {
        var cells = new LinkedHashMap<Cell, List<ModelInstance>>();
        for (var r : design.rocks()) {
            if (!include.test(r)) continue;
            var asset = catalog.asset(r.model());
            var scene = library.scene(asset.model());
            scene.modelInstance.transform.set(rockTransform(ground, r, asset.width(), asset.height(), asset.depth()));
            add(cells, r.x(), r.z(), scene.modelInstance);
        }
        bake(cells, batches);
    }

    static Matrix4 rockTransform(RegionGround ground, RegionDesign.Rock r, float width, float height, float depth) {
        float base = ground.height(r.x(), r.z());
        float radius = Math.max(width, depth) * r.scale() * 0.28f;
        for (int k = 0; k < 8; k++) {
            base = Math.min(base, ground.height(r.x() + radius * MathUtils.cosDeg(k * 45),
                r.z() + radius * MathUtils.sinDeg(k * 45)));
        }
        float elevation = Float.isNaN(r.crest()) ? base - r.scale() * 0.67f : r.crest() - height * r.scale();
        return new Matrix4().setToTranslation(r.x(), elevation, r.z()).rotate(Vector3.Y, r.yaw())
            .scale(r.scale(), r.scale(), r.scale());
    }

    static int supportedRocks(RegionDesign design, RegionGround ground, RegionNetwork network, AssetCatalog catalog,
                              CliffAssets assets, RegionBatch batches, List<CliffStudy> cliffs, NaturalPlacement placement) {
        var collision = new CliffCollision();
        var safeguard = new CliffProtection(design, network, new CliffDefinition.Protection(0.65f, .5f, 1.2f, 2));
        int replaced = 0;
        for (var r : design.rocks()) {
            if (cliffs.stream().anyMatch(cliff -> cliff.replaces(r))) {
                replaced++;
                continue;
            }
            var asset = catalog.asset(r.model());
            var model = assets.get(r.model());
            var old = rockTransform(ground, r, asset.width(), asset.height(), asset.depth());
            var seat = placement.ground("authored-rocks", model, old, r.scale(), true,
                point -> safeguard.clearance(point.x, point.z) >= 0);
            if (seat == null) continue;
            var geometry = CliffAssets.world(model, seat.transform());
            var tone = RegionGround.linear("90928b");
            RegionMeshes.rockModels(List.of(new RegionMeshes.RockGeometry(geometry, tone)), batches, 1600);
            collision.add(geometry);
        }
        ground.cliff(collision, 0);
        ground.validatedRocks();
        return replaced;
    }

    static void shelfPlants(List<CliffStudy> cliffs, RegionGround ground, ForestPlan forest,
                            CliffAssets assets, NaturalPlacement placement, RegionBatch batches) {
        var cells = new LinkedHashMap<Cell, List<ModelInstance>>();
        for (var cliff : cliffs) {
            var definition = cliff.form.definition();
            var random = new Random(definition.seed() + 645);
            var columns = cliff.form.surface().columns();
            for (int i = 3; i < columns.size() - 3; i += 2) {
                var column = columns.get(i);
                Vector3 p = column.vertices().get(column.crestRow() + random.nextInt(4));
                if (random.nextFloat() > ground.cliffVegetation(p.x, p.z) * .85f
                    || cliff.form.protection().clearance(p.x, p.z) < 1.6f || forest.excludesDecoration(p.x, p.z, .75f)) continue;
                String id = switch (random.nextInt(4)) {
                    case 0 -> "kaykit-woodland-bush";
                    case 1 -> "fern";
                    default -> "kaykit-woodland-grass";
                };
                float scale = .8f + .7f * random.nextFloat();
                var model = assets.get(id);
                var transform = new Matrix4().setToTranslation(p.x, ground.supportHeight(p.x, p.z) - .04f, p.z)
                    .rotate(Vector3.Y, random.nextFloat() * 360).scale(scale, scale, scale);
                var seat = placement.ground("shelf-vegetation", model, transform, scale, false);
                if (seat == null) continue;
                add(cells, p.x, p.z, assets.instance(new CliffAssets.Placed(model, seat.transform(), 0, List.of(), 0)));
            }
        }
        bake(cells, batches);
    }

    private static void add(Map<Cell, List<ModelInstance>> cells, float x, float z, ModelInstance instance) {
        var cell = new Cell((int) (x / PROP_TILE), (int) (z / PROP_TILE));
        cells.computeIfAbsent(cell, key -> new ArrayList<>()).add(instance);
    }

    private static void bake(Map<Cell, List<ModelInstance>> cells, RegionBatch batches) {
        var bounds = new BoundingBox();
        for (var instances : cells.values()) {
            var cache = new ModelCache();
            cache.begin();
            var group = new BoundingBox().inf();
            for (var instance : instances) {
                group.ext(instance.calculateBoundingBox(bounds).mul(instance.transform));
                cache.add(instance);
            }
            cache.end();
            batches.cache(cache, group, Float.POSITIVE_INFINITY, instances.size());
        }
    }
}
