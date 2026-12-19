package village.region;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.utils.MeshPartBuilder;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.math.EarClippingTriangulator;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import village.render.Daylight;

import java.util.List;

final class RegionMeshes {
    static final long COLORED = Usage.Position | Usage.Normal | Usage.ColorUnpacked;
    static final long LANDSCAPE = COLORED | Usage.TextureCoordinates;
    static final long SOLID = Usage.Position | Usage.Normal;
    private static final int TILE = 28;
    static int auditTileMetres() { return TILE * RegionGround.STEP; }
    private static final Color WATER_EDGE = RegionGround.linear("66aeb1");
    private static final Color WATER_DEEP = RegionGround.linear("377a98");
    private static final Color FOAM = RegionGround.linear("d0eced");
    private RegionMeshes() {}

    static void terrain(RegionGround ground, RegionBatch batches, boolean textured, ArtGround art) {
        Material material = Daylight.matte("ffffff");
        for (int z = 0; z < ground.rows(); z += TILE) {
            for (int x = 0; x < ground.columns(); x += TILE) {
                int endX = Math.min(x + TILE, ground.columns());
                int endZ = Math.min(z + TILE, ground.rows());
                ModelBuilder builder = new ModelBuilder();
                builder.begin();
                MeshPartBuilder part = art == null
                    ? builder.part("terrain", GL20.GL_TRIANGLES, textured ? LANDSCAPE : COLORED, material)
                    : builder.part("terrain", GL20.GL_TRIANGLES, new VertexAttributes(VertexAttribute.Position(),
                        VertexAttribute.Normal(), VertexAttribute.ColorUnpacked(), VertexAttribute.TexCoords(0),
                        VertexAttribute.TexCoords(1), VertexAttribute.TexCoords(2)), material);
                var bounds = new BoundingBox().inf();
                tile(ground, part, bounds, x, z, endX, endZ, textured, art);
                batches.model(builder.end(), bounds);
            }
        }
    }

    private static void tile(RegionGround ground, MeshPartBuilder mesh, BoundingBox bounds,
                             int x, int z, int endX, int endZ, boolean textured, ArtGround art) {
        int width = endX - x + 1;
        short[] indices = new short[width * (endZ - z + 1)];
        var vertex = new MeshPartBuilder.VertexInfo();
        var normal = new Vector3();
        var color = new Color();
        var weights = new Vector2();
        var payload = new float[16];
        int n = 0;
        for (int j = z; j <= endZ; j++) {
            for (int i = x; i <= endX; i++) {
                float wx = i * RegionGround.STEP, wz = j * RegionGround.STEP, y = ground.height(wx, wz);
                ground.normal(wx, wz, normal);
                if (art != null) {
                    payload[0] = wx; payload[1] = y; payload[2] = wz;
                    payload[3] = normal.x; payload[4] = normal.y; payload[5] = normal.z;
                    art.paint(wx, wz, normal.y, color, weights, payload);
                    indices[n++] = mesh.vertex(payload);
                } else {
                    ground.tint(wx, wz, normal.y, color);
                    vertex.setPos(wx, y, wz).setNor(normal).setCol(color);
                    if (textured) {
                        ground.materialWeights(wx, wz, normal.y, weights);
                        vertex.setUV(weights);
                    }
                    indices[n++] = mesh.vertex(vertex);
                }
                bounds.ext(wx, y, wz);
            }
        }
        for (int j = 0; j < endZ - z; j++) {
            for (int i = 0; i < width - 1; i++) {
                int a = j * width + i, b = a + 1, c = a + width, d = c + 1;
                mesh.triangle(indices[a], indices[c], indices[b]);
                mesh.triangle(indices[b], indices[c], indices[d]);
            }
        }
    }

    record RockGeometry(List<CliffMeshGenerator.Triangle> faces, Color tone) {}

    static void rockModels(List<RockGeometry> sources, RegionBatch batches, float distance) {
        if (sources.isEmpty()) return;
        var builder = new ModelBuilder();
        builder.begin();
        var part = builder.part("weathered rock modules", GL20.GL_TRIANGLES, LANDSCAPE, Daylight.matte("ffffff"));
        var bounds = new BoundingBox().inf();
        var vertex = new MeshPartBuilder.VertexInfo().setUV(1, 0);
        var tint = new Color();
        for (var source : sources) {
            for (var t : source.faces()) {
                var normal = t.normal();
                if (normal.len2() <= .001f) continue;
                float variation = TerrainGenerator.noise(29931, t.a().x / 13, (t.a().y + t.a().z) / 17);
                vertex.setNor(normal).setCol(tint.set(source.tone()).mul(1 + .11f * variation));
                short a = part.vertex(vertex.setPos(t.a())), b = part.vertex(vertex.setPos(t.b()));
                part.triangle(a, b, part.vertex(vertex.setPos(t.c())));
                bounds.ext(t.a()).ext(t.b()).ext(t.c());
            }
        }
        batches.model(builder.end(), bounds, distance);
    }

    static void transport(RegionNetwork network, RegionGround ground, RegionBatch batches, boolean art) {
        for (var road : network.roads.values()) {
            var samples = road.path().samples();
            boolean paintedTrail = art && road.design().type().equals("trail");
            Material pavement = Daylight.matte(switch (road.design().type()) {
                case "highway" -> "575a5b";
                case "collector" -> "777570";
                case "trail" -> art ? "b79b70" : "bdab81";
                default -> "a28a69";
            });
            Material marking = Daylight.matte("dfd9c7");
            Material rail = Daylight.matte("999994");
            Join entrance = join(network, road, road.design().parent(), true);
            Join exit = join(network, road, road.design().outlet(), false);
            int start = entrance == null ? 0 : entrance.sample();
            int stop = exit == null ? samples.size() - 1 : exit.sample();
            for (int first = start; first < stop; first += 52) {
                int end = Math.min(first + 52, stop);
                var builder = new ModelBuilder();
                builder.begin();
                var roadMesh = builder.part("road", GL20.GL_TRIANGLES, paintedTrail ? COLORED : SOLID, pavement);
                float half = samples.getFirst().width() * 0.5f;
                if (paintedTrail) paintedTrail(roadMesh, samples, first, end, half);
                else strip(roadMesh, samples, first, end, half, 0, 0.11f);
                if (first == start && entrance != null) attach(roadMesh, samples, entrance, half, true);
                if (end == stop && exit != null) attach(roadMesh, samples, exit, half, false);
                if (road.design().type().equals("highway")) {
                    MeshPartBuilder lines = null;
                    for (int i = first; i < end; i++) {
                        if (samples.get(i).station() % 11 >= 5) continue;
                        if (lines == null) lines = builder.part("centre-dashes", GL20.GL_TRIANGLES, SOLID, marking);
                        strip(lines, samples, i, i + 1, 0.094f, 0, 0.14f);
                    }
                }
                seal(builder.end(), batches, null);
            }
            for (var bridge : network.crossings) {
                if (bridge.design().road().equals(road.design().id())) {
                    seal(bridgeMesh(road.path(), bridge, ground, rail), batches, null);
                }
            }
        }
    }

    private record Join(int sample, Vector3 left, Vector3 right) {}

    private static Join join(RegionNetwork network, RegionNetwork.Road road, String hostId, boolean start) {
        if (hostId == null) return null;
        var host = network.roads.get(hostId).path();
        var samples = road.path().samples();
        int endpoint = start ? 0 : samples.size() - 1;
        int step = start ? 1 : -1;
        float half = road.standards().width() * 0.5f;
        Vector3 left = null, right = null;
        int count = Math.min(samples.size() / 2, 28);
        for (int n = 1; n <= count; n++) {
            int sample = endpoint + n * step;
            if (left == null) left = cutEdge(samples, host, sample - step, sample, -half);
            if (right == null) right = cutEdge(samples, host, sample - step, sample, half);
            if (left != null && right != null) return new Join(sample, left, right);
        }
        return null;
    }

    private static Vector3 cutEdge(List<RegionPath.Sample> samples, RegionPath host, int inward, int outward, float shift) {
        var a = roadEdge(samples, inward, shift);
        var b = roadEdge(samples, outward, shift);
        if (outsideRoad(host, a)) return a;
        if (!outsideRoad(host, b)) return null;
        var middle = new Vector3();
        for (int i = 0; i < 13; i++) {
            middle.set(a).lerp(b, 0.5f);
            if (outsideRoad(host, middle)) b.set(middle);
            else a.set(middle);
        }
        var at = host.nearest(a.x, a.z);
        a.y = at.y() + 0.11f;
        return a;
    }

    private static boolean outsideRoad(RegionPath host, Vector3 point) {
        var at = host.nearest(point.x, point.z);
        return at.offset() > at.width() * 0.5f - 0.04f;
    }

    private static Vector3 roadEdge(List<RegionPath.Sample> samples, int index, float shift) {
        var p = samples.get(index);
        return lateral(samples, index).scl(shift).add(p.x(), p.y() + 0.11f, p.z());
    }

    private static void attach(MeshPartBuilder m, List<RegionPath.Sample> samples, Join join, float half, boolean start) {
        var inner = new MeshPartBuilder.VertexInfo().setNor(Vector3.Y);
        short a = m.vertex(inner.setPos(join.left()));
        short b = m.vertex(inner.setPos(join.right()));
        short c = m.vertex(inner.setPos(roadEdge(samples, join.sample(), -half)));
        short d = m.vertex(inner.setPos(roadEdge(samples, join.sample(), half)));
        if (start) {
            m.triangle(a, c, b);
            m.triangle(b, c, d);
        } else {
            m.triangle(c, a, d);
            m.triangle(d, a, b);
        }
    }

    private record SpanBlock(RegionPath.Sample p, RegionPath.Sample q, float x, float y, float z, float yaw, float length) {}

    private static Model bridgeMesh(RegionPath path, RegionNetwork.Crossing span, RegionGround ground, Material railing) {
        var deckMat = Daylight.matte(span.design().kind().equals("foot") ? "946d4d" : "878b8b");
        var builder = new ModelBuilder();
        builder.begin();
        var deck = builder.part("structure", GL20.GL_TRIANGLES, SOLID, deckMat);
        boolean culvert = span.design().kind().equals("culvert");
        float width = path.samples().getFirst().width();
        int intervals = (int) Math.ceil((span.end() - span.start()) / 4.5f);
        var blocks = new java.util.ArrayList<SpanBlock>(intervals);
        for (int i = 0; i < intervals; i++) {
            float a = span.start() + (span.end() - span.start()) * i / intervals;
            float b = span.start() + (span.end() - span.start()) * (i + 1) / intervals;
            if (a < 0 || b > path.length()) continue;
            var p = path.at(a);
            var q = path.at(b);
            float yaw = (float) Math.toDegrees(Math.atan2(q.x() - p.x(), q.z() - p.z()));
            float length = (float) Math.hypot(q.x() - p.x(), q.z() - p.z());
            float x = (p.x() + q.x()) / 2, z = (p.z() + q.z()) / 2, y = (p.y() + q.y()) / 2;
            blocks.add(new SpanBlock(p, q, x, y, z, yaw, length));
            box(deck, x, y - 0.59f, z, width + 0.48f, 1.15f, length + 0.08f, yaw);
            if (!culvert && i % 5 == 2) {
                float floor = ground.height(x, z) - 0.35f;
                float height = Math.max(0.7f, y - floor);
                box(deck, x, floor + height * 0.5f, z, width * 0.63f, height, 1.55f, yaw);
            }
        }
        if (!culvert && !blocks.isEmpty()) {
            var rails = builder.part("rails", GL20.GL_TRIANGLES, SOLID, railing);
            for (var block : blocks) {
                var p = block.p();
                var q = block.q();
                float rx = (q.z() - p.z()) / block.length(), rz = (p.x() - q.x()) / block.length();
                for (int side = -1; side <= 1; side += 2) {
                    float off = side * (width * 0.5f + 0.13f);
                    box(rails, block.x() + rx * off, block.y() + 0.91f, block.z() + rz * off,
                        0.13f, 0.19f, block.length() + 0.13f, block.yaw());
                    box(rails, p.x() + rx * off, p.y() + 0.48f, p.z() + rz * off, 0.18f, 0.9f, 0.18f, block.yaw());
                }
            }
        }
        return builder.end();
    }

    private static void paintedTrail(MeshPartBuilder mesh, List<RegionPath.Sample> samples, int first, int end, float half) {
        int subdivisions = 8;
        var vertex = new MeshPartBuilder.VertexInfo().setNor(Vector3.Y);
        var tint = new Color();
        short[] previous = new short[subdivisions + 1], row = new short[previous.length];
        for (int i = first; i <= end; i++) {
            var p = samples.get(i);
            Vector3 n = lateral(samples, i);
            float drift = TerrainGenerator.noise(6403, p.station() / 14, .2f) * .17f;
            for (int j = 0; j <= subdivisions; j++) {
                float across = 2f * j / subdivisions - 1;
                float distance = across * half;
                float x = p.x() + n.x * distance, z = p.z() + n.z * distance;
                float shoulder = RegionGround.smooth(.48f, 1, Math.abs(across + drift));
                float compacted = 1 - RegionGround.smooth(.09f, .43f, Math.abs(across - drift));
                float worn = TerrainGenerator.noise(5489, x / 2.4f, z / 2.8f);
                tint.set(1 - .25f * shoulder, 1 - .15f * shoulder, 1 - .17f * shoulder, 1)
                    .mul(1 + .13f * compacted + .13f * worn);
                row[j] = mesh.vertex(vertex.setPos(x, p.y() + .11f, z).setCol(tint));
                if (i > first && j > 0) {
                    mesh.triangle(previous[j - 1], row[j - 1], previous[j]);
                    mesh.triangle(previous[j], row[j - 1], row[j]);
                }
            }
            short[] swap = previous;
            previous = row;
            row = swap;
        }
    }

    private static void strip(MeshPartBuilder m, List<RegionPath.Sample> samples, int first, int end,
                              float half, float shift, float lift) {
        short previousLeft = 0, previousRight = 0;
        var vertex = new MeshPartBuilder.VertexInfo().setNor(Vector3.Y);
        for (int i = first; i <= end; i++) {
            var p = samples.get(i);
            Vector3 n = lateral(samples, i);
            short left = m.vertex(vertex.setPos(p.x() + n.x * (shift - half), p.y() + lift, p.z() + n.z * (shift - half)));
            short right = m.vertex(vertex.setPos(p.x() + n.x * (shift + half), p.y() + lift, p.z() + n.z * (shift + half)));
            if (i > first) {
                m.triangle(previousLeft, left, previousRight);
                m.triangle(previousRight, left, right);
            }
            previousLeft = left;
            previousRight = right;
        }
    }

    static Vector3 lateral(List<RegionPath.Sample> s, int i) {
        var a = s.get(Math.max(0, i - 1));
        var b = s.get(Math.min(s.size() - 1, i + 1));
        return new Vector3(b.z() - a.z(), 0, a.x() - b.x()).nor();
    }

    static void water(RegionDesign design, RegionNetwork network, RegionBatch batches) {
        Material water = Daylight.matte("ffffff");
        for (var path : network.water.values()) {
            var samples = path.samples();
            for (int start = 0; start < samples.size() - 1; start += 65) {
                int end = Math.min(start + 65, samples.size() - 1);
                var builder = new ModelBuilder();
                builder.begin();
                var mesh = builder.part("channel", GL20.GL_TRIANGLES, COLORED, water);
                flowStrip(mesh, samples, start, end, design.bay());
                seal(builder.end(), batches, null);
            }
        }
        var builder = new ModelBuilder();
        builder.begin();
        var mesh = builder.part("bay", GL20.GL_TRIANGLES, COLORED, water);
        var points = design.bay().outline();
        float[] vertices = new float[points.size() * 2];
        short[] indices = new short[points.size()];
        var vertex = new MeshPartBuilder.VertexInfo().setNor(Vector3.Y).setCol(WATER_DEEP);
        for (int i = 0; i < points.size(); i++) {
            var p = points.get(i);
            vertices[i * 2] = p.x();
            vertices[i * 2 + 1] = p.z();
            indices[i] = mesh.vertex(vertex.setPos(p.x(), design.bay().level() + 0.07f, p.z()));
        }
        var outline = new EarClippingTriangulator().computeTriangles(vertices);
        for (int i = 0; i < outline.size; i += 3) {
            mesh.triangle(indices[outline.get(i)], indices[outline.get(i + 1)], indices[outline.get(i + 2)]);
        }
        seal(builder.end(), batches, null);
    }

    private static void flowStrip(MeshPartBuilder mesh, List<RegionPath.Sample> samples, int start, int end,
                                  RegionDesign.Basin bay) {
        var vertex = new MeshPartBuilder.VertexInfo();
        short[] prior = null;
        Color tint = new Color();
        for (int i = start; i <= end; i++) {
            var p = samples.get(i);
            var a = samples.get(Math.max(0, i - 1));
            var b = samples.get(Math.min(samples.size() - 1, i + 1));
            var side = lateral(samples, i);
            var tangent = new Vector3(b.x() - a.x(), b.y() - a.y(), b.z() - a.z());
            var normal = new Vector3(tangent).crs(side).nor();
            float grade = Math.abs(tangent.y) / (float) Math.hypot(tangent.x, tangent.z);
            short[] row = new short[7];
            for (int lane = 0; lane < row.length; lane++) {
                float across = (lane - 3) / 3f;
                float d = across * p.width() / 2;
                float stripes = 0.62f + 0.38f * (float) Math.cos(lane * 2.1 + p.station() * 0.13);
                tint.set(WATER_DEEP).lerp(WATER_EDGE, Math.abs(across) * 0.81f).lerp(FOAM,
                    RegionGround.smooth(0.31f, 1.25f, grade) * stripes * 0.87f);
                float x = p.x() + side.x * d, z = p.z() + side.z * d;
                float y = p.y() + 0.07f;
                if (y < bay.level() + 1.4f) {
                    float edge = RegionGround.polygonDistance(bay.outline(), x, z);
                    tint.lerp(WATER_DEEP, 1 - RegionGround.smooth(0, 40, edge));
                    if (edge < 0) y = Math.min(y, bay.level() - 0.18f);
                }
                row[lane] = mesh.vertex(vertex.setPos(x, y, z).setNor(normal).setCol(tint));
                if (lane > 0 && prior != null) {
                    mesh.triangle(prior[lane - 1], row[lane - 1], prior[lane]);
                    mesh.triangle(prior[lane], row[lane - 1], row[lane]);
                }
            }
            prior = row;
        }
    }

    static void seal(Model model, RegionBatch batches, BoundingBox bounds) {
        batches.model(model, bounds == null ? model.calculateBoundingBox(new BoundingBox()) : bounds);
    }

    static void box(MeshPartBuilder mesh, float x, float y, float z, float w, float h, float d, float yaw) {
        var transform = new com.badlogic.gdx.math.Matrix4().setToTranslation(x, y, z).rotate(Vector3.Y, yaw).scale(w, h, d);
        mesh.box(transform);
    }
}
