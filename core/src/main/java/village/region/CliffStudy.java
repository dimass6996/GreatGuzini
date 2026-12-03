package village.region;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelCache;
import com.badlogic.gdx.graphics.g3d.utils.MeshPartBuilder;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import village.render.Daylight;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class CliffStudy {
    record Plotted(CliffDefinition definition, CliffSpline spline, CliffProtection protection, CliffSurface surface) {}

    final Plotted form;
    final CliffCollision collision = new CliffCollision();
    final List<CliffAssets.Placed> modules;
    final List<CliffAssets.Placed> scree;

    static Plotted design(RegionDesign region, RegionNetwork network, RegionGround ground) {
        return design(region, network, ground, CliffDefinition.loadStudy());
    }

    static Plotted design(RegionDesign region, RegionNetwork network, RegionGround ground, CliffDefinition definition) {
        var spline = new CliffSpline(definition);
        var protection = new CliffProtection(region, network, definition.protection());
        var surface = new CliffMeshGenerator(definition, spline, protection).generate(ground);
        return new Plotted(definition, spline, protection, surface);
    }

    CliffStudy(Plotted form, RegionGround ground, CliffAssets assets, RegionBatch batches, float lodDistance,
               NaturalPlacement placement, RegionBatch texturedSurface) {
        long start = System.nanoTime();
        this.form = form;
        var walls = form.surface();
        int last = walls.columns().size() - 1;
        var fullWall = walls.triangles(0, last, 1);
        collision.add(fullWall);
        float rounding = .69f * RegionGround.smooth(0, 4.5f, form.definition().style().edgeBevel());
        var normals = rounding > 0 ? averagedNormals(fullWall) : Map.<Vector3, Vector3>of();
        var layout = new CliffModulePlacer(form.definition(), form.spline(), form.surface(),
            form.protection(), assets, collision, placement).place();
        modules = layout.modules();
        scree = ScreeGenerator.create(form.definition(), form.spline(), form.protection(), ground, assets, placement);
        var surfaces = texturedSurface == null ? batches : texturedSurface;
        Material rock = Daylight.matte("ffffff");
        int chunk = placement == null ? 23 : Math.max(23, Math.round(135 / form.definition().step()));
        for (int first = 0; first < last; first += chunk) {
            int end = Math.min(first + chunk, last);
            var triangles = walls.triangles(first, end, 1);
            var bounds = new BoundingBox().inf();
            for (var t : triangles) bounds.ext(t.a()).ext(t.b()).ext(t.c());
            var models = new ArrayList<Model>(3);
            models.add(mesh(triangles, rock, normals, rounding, texturedSurface != null));
            for (int stride : new int[]{2, 4}) models.add(mesh(walls.triangles(first, end, stride), rock, normals, rounding, texturedSurface != null));
            surfaces.lods(List.copyOf(models), bounds, lodDistance * 1.65f, lodDistance * 3);
            placeChunk(assets, batches, texturedSurface, walls.columns().get(first).frame().s(),
                walls.columns().get(end).frame().s(), end == last,
                placement == null ? Float.POSITIVE_INFINITY : 600 + 4 * lodDistance);
        }
        ground.cliff(collision, form.definition().style().vegetationCoverage());
        int contacts = modules.stream().mapToInt(CliffAssets.Placed::contacts).min().orElse(0);
        System.out.printf(Locale.ROOT,
            "Cliff %s | %.1f m | %d modules / %d attempts | min %d triangles in contact | %d scree | %d collision triangles | %.0f ms setup%n",
            form.definition().id(), form.spline().length(), modules.size(), layout.tried(), contacts,
            scree.size(), collision.triangles().size(), (System.nanoTime() - start) / 1e6);
    }

    boolean replaces(RegionDesign.Rock rock) {
        var hit = form.spline().project(rock.x(), rock.z());
        float margin = form.definition().relief().replaceRockMargin();
        return hit.s() > 2 && hit.s() < form.spline().length() - 2 && hit.depth() > -margin
            && hit.depth() < 45 && hit.distance() < Math.max(49, margin);
    }

    List<ForestPlan.Stand> grove() {
        var ring = form.definition().grove();
        return ring.isEmpty() || form.definition().style().vegetationCoverage() == 0 ? List.of()
            : List.of(ForestPlan.stand(form.definition().id() + "-grove", "mountain", ring));
    }

    private static Map<Vector3, Vector3> averagedNormals(List<CliffMeshGenerator.Triangle> faces) {
        var normals = new HashMap<Vector3, Vector3>();
        for (var face : faces) {
            Vector3 normal = face.normal();
            normals.computeIfAbsent(face.a(), point -> new Vector3()).add(normal);
            normals.computeIfAbsent(face.b(), point -> new Vector3()).add(normal);
            normals.computeIfAbsent(face.c(), point -> new Vector3()).add(normal);
        }
        normals.values().forEach(Vector3::nor);
        return normals;
    }

    private static Vector3 roundedNormal(Map<Vector3, Vector3> normals, Vector3 point, Vector3 faceNormal, float rounding) {
        Vector3 shared = normals.get(point);
        return shared == null || shared.dot(faceNormal) < .20f ? faceNormal : new Vector3(faceNormal).lerp(shared, rounding).nor();
    }

    private Model mesh(List<CliffMeshGenerator.Triangle> faces, Material material,
                       Map<Vector3, Vector3> normals, float rounding, boolean textured) {
        var builder = new ModelBuilder();
        builder.begin();
        var part = builder.part("stratified rock", GL20.GL_TRIANGLES, textured ? RegionMeshes.LANDSCAPE : RegionMeshes.COLORED, material);
        var stone = form.definition().stone();
        Color neutral = RegionGround.linear(stone.face()), seam = RegionGround.linear(stone.seam());
        Color lit = RegionGround.linear(stone.sun()), turf = RegionGround.linear(stone.turf());
        var vertex = new MeshPartBuilder.VertexInfo();
        Color tint = new Color();
        var style = form.definition().style();
        int rowsPerShelf = style.edgeBevel() > 0 ? 8 : 6;
        int shelfRows = form.definition().shelves().size() * rowsPerShelf;
        float weathered = style.terrainBlending() * RegionGround.smooth(1.3f, 4.8f, style.edgeBevel());
        for (var triangle : faces) {
            Vector3 normal = triangle.normal();
            float x = (triangle.a().x + triangle.b().x + triangle.c().x) / 3;
            float z = (triangle.a().z + triangle.b().z + triangle.c().z) / 3;
            float station = form.spline().project(x, z).s();
            float h = (triangle.a().y + triangle.b().y + triangle.c().y) / 3 - form.spline().at(station).foot();
            float stratum = .48f + .42f * OpenSimplex2.noise2(form.definition().seed() + 63, station / 36, triangle.layer() / 4.7);
            boolean thinBed = triangle.layer() > 0 && triangle.layer() <= shelfRows && (triangle.layer() - 1) % rowsPerShelf == 3;
            float cracks = form.surface().fractured(station, h) / 2.4f;
            float brightness = textured ? .12f + (stratum * .42f) : stratum;
            tint.set(neutral).lerp(lit, Math.clamp(brightness, .04f, .85f));
            tint.lerp(seam, Math.min(.60f, (thinBed ? (textured ? .13f : .22f) : .03f) + cracks * .23f));
            float slope = (float) Math.toDegrees(Math.acos(Math.clamp(normal.y, -1, 1)));
            float cover = 1 - RegionGround.smooth(25 + 11 * weathered, 55 + 7 * weathered, slope);
            float grassNoise = OpenSimplex2.noise2(form.definition().seed() + 9, x / 25, z / 25);
            float meadow = triangle.cap() ? 1 : .72f + grassNoise * .23f;
            float patches = MathUtils.lerp(1, RegionGround.smooth(-.62f, .52f, grassNoise), style.terraceVariation());
            float growth = Math.clamp(cover * meadow * patches * style.vegetationCoverage(), 0, 1);
            tint.lerp(turf, growth);
            if (textured) {
                float base = 1 - RegionGround.smooth(1.7f, 9.5f, h);
                float moss = base * RegionGround.smooth(-.32f, .62f, grassNoise) * .30f;
                tint.lerp(turf, moss);
                float rock = 1 - Math.max(growth, moss);
                vertex.setUV(rock, (1 - rock) * .10f);
            }
            short a = part.vertex(vertex.setPos(triangle.a()).setNor(roundedNormal(normals, triangle.a(), normal, rounding)).setCol(tint));
            short b = part.vertex(vertex.setPos(triangle.b()).setNor(roundedNormal(normals, triangle.b(), normal, rounding)).setCol(tint));
            short c = part.vertex(vertex.setPos(triangle.c()).setNor(roundedNormal(normals, triangle.c(), normal, rounding)).setCol(tint));
            part.triangle(a, b, c);
        }
        return builder.end();
    }

    private void placeChunk(CliffAssets assets, RegionBatch batches, RegionBatch landscape, float from, float to,
                            boolean last, float drawDistance) {
        var all = new ArrayList<CliffAssets.Placed>(modules.size() + scree.size());
        all.addAll(modules);
        all.addAll(scree);
        var slab = Daylight.matte(form.definition().stone().face());
        var talus = Daylight.matte("8b8b7c");
        var bounds = new BoundingBox().inf();
        var selected = all.stream().filter(p -> p.station() >= from && (p.station() < to || last)).toList();
        if (selected.isEmpty()) return;
        if (landscape != null) {
            var bed = RegionGround.linear(form.definition().stone().face()).lerp(RegionGround.linear(form.definition().stone().sun()), .32f);
            var gravel = bed.cpy().lerp(RegionGround.linear("a69d86"), .27f);
            RegionMeshes.rockModels(selected.stream()
                .map(p -> new RegionMeshes.RockGeometry(p.triangles(), p.contacts() > 0 ? bed : gravel)).toList(),
                landscape, drawDistance);
            for (var p : selected) collision.add(p.triangles());
            return;
        }
        var cache = new ModelCache();
        cache.begin();
        for (var p : selected) {
            var instance = assets.instance(p);
            for (var material : instance.materials) {
                material.clear();
                material.set(p.contacts() > 0 ? slab : talus);
            }
            cache.add(instance);
            for (var t : p.triangles()) bounds.ext(t.a()).ext(t.b()).ext(t.c());
            collision.add(p.triangles());
        }
        cache.end();
        batches.cache(cache, bounds, drawDistance);
    }
}
