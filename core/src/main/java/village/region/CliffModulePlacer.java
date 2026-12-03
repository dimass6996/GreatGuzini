package village.region;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

final class CliffModulePlacer {
    record Layout(List<CliffAssets.Placed> modules, int tried) {}
    private record Choice(CliffAssets.Model model, float scale, float skew, float width) {}
    private record Seating(float depth, float error) {}

    private final CliffDefinition definition;
    private final CliffSpline spline;
    private final CliffSurface surface;
    private final CliffProtection protection;
    private final CliffAssets assets;
    private final CliffCollision wall;
    private final NaturalPlacement placement;

    CliffModulePlacer(CliffDefinition definition, CliffSpline spline, CliffSurface surface,
                      CliffProtection protection, CliffAssets assets, CliffCollision wall, NaturalPlacement placement) {
        this.definition = definition;
        this.spline = spline;
        this.surface = surface;
        this.protection = protection;
        this.assets = assets;
        this.wall = wall;
        this.placement = placement;
    }

    Layout place() {
        var result = new ArrayList<CliffAssets.Placed>();
        var random = new Random(definition.seed() ^ 0x64D45AAL);
        float station = 11;
        float erosion = RegionGround.smooth(.42f, 1, definition.style().terrainBlending());
        float exposureThreshold = MathUtils.lerp(-1, .52f, erosion);
        Choice previous = null;
        int tried = 0;
        if (definition.modules().isEmpty()) return new Layout(List.of(), 0);
        while (station < spline.length() - 10) {
            var model = assets.get(definition.modules().get(tried % definition.modules().size()));
            float scale = (model.id().equals("cliff-fracture") ? .90f : 1.10f) * MathUtils.lerp(.88f, 1.12f, random.nextFloat());
            float skew = (random.nextFloat() - .5f) * 9;
            scale *= definition.style().rockScale();
            var current = new Choice(model, scale, skew, CliffAssets.width(model, scale, skew));
            if (!(current.width() > .5f)) throw new IllegalArgumentException("Invalid tangent width for " + model.id());
            if (previous != null) station += spacing(previous.width(), current.width(), definition.moduleOverlap());
            if (station + current.width() * .47f > spline.length() - 1) break;
            tried++;
            var frame = spline.at(station);
            float rise = .13f + .11f * OpenSimplex2.noise2(definition.seed() - 13, station / 25, .6)
                + random.nextFloat() * .17f;
            float bed = frame.foot() + frame.height() * rise;
            float exposure = OpenSimplex2.noise2(definition.seed() + 238, station / (20 * definition.style().rockScale()), .65);
            var placed = exposure >= exposureThreshold ? seat(frame, current, bed) : null;
            if (placed != null) result.add(placed);
            previous = current;
        }
        return new Layout(List.copyOf(result), tried);
    }

    static float spacing(float a, float b, float overlap) { return (a + b) * .5f * (1 - overlap); }

    private CliffAssets.Placed seat(CliffSpline.Frame frame, Choice choice, float base) {
        float yaw = (float) Math.toDegrees(Math.atan2(-frame.tz(), frame.tx())) + choice.skew();
        var model = choice.model();
        float nominal = surface.faceDepth(frame.s(), base + model.height() * choice.scale() * .43f);
        var rotation = new Matrix4().setToRotation(Vector3.Y, yaw).scale(choice.scale(), choice.scale(), choice.scale());
        var local = CliffAssets.world(model, rotation);
        Seating best = null;
        for (float move = -4; move <= 10; move += .5f) {
            float depth = nominal + move;
            var p = CliffMeshGenerator.point(frame, depth, base);
            if (protection.clearance(p.x, p.z) < 1) continue;
            var seat = measure(p, depth, local);
            if (seat != null && (best == null || seat.error() < best.error())) best = seat;
        }
        if (best == null) {
            if (placement != null) placement.record("wall-modules", true, null, null);
            return null;
        }
        var p = CliffMeshGenerator.point(frame, best.depth(), base);
        var transform = new Matrix4(rotation).setTranslation(p);
        NaturalPlacement.Contact initial = null, contact = null;
        if (placement != null) {
            float height = choice.model().height() * choice.scale();
            float embed = height * placement.policy().wallNormalEmbed();
            initial = placement.wall(model, transform, surface, definition.side(), 0);
            if (initial.supported()) contact = initial;
            else {
                for (float lowering : new float[]{.08f, .20f, .34f}) {
                    if (contact != null) break;
                    for (float penetration : new float[]{.30f, .64f, 1, 1.4f}) {
                        float y = base - height * lowering;
                        float depth = best.depth() + embed * penetration;
                        p = CliffMeshGenerator.point(frame, depth, y);
                        var settled = new Matrix4(rotation).setTranslation(p);
                        var candidate = placement.wall(model, settled, surface, definition.side(), embed * penetration);
                        if (!candidate.supported() || measure(p, depth, local) == null) continue;
                        transform = settled;
                        contact = candidate;
                        break;
                    }
                }
            }
            if (contact == null) {
                placement.record("wall-modules", true, null, initial);
                return null;
            }
        }
        var geometry = CliffAssets.world(model, transform);
        int contacts = 0;
        for (var t : geometry) {
            if (protection.clearance(t.a().x, t.a().z) < 0 || protection.clearance(t.b().x, t.b().z) < 0
                || protection.clearance(t.c().x, t.c().z) < 0) {
                if (placement != null) placement.record("wall-modules", true, null, initial);
                return null;
            }
            if (wall.intersectsSegment(t.a(), t.b()) || wall.intersectsSegment(t.b(), t.c())
                || wall.intersectsSegment(t.c(), t.a())) contacts++;
        }
        if (placement != null) placement.record("wall-modules", !initial.supported(), contacts < 6 ? null : contact, initial);
        return contacts < 6 ? null : new CliffAssets.Placed(model, transform, frame.s(), geometry, contacts);
    }

    private Seating measure(Vector3 shift, float depth, List<CliffMeshGenerator.Triangle> local) {
        float inside = 0, total = 0;
        int contacts = 0;
        boolean lowContact = false, highContact = false;
        int stride = Math.max(1, local.size() / 120);
        float low = Float.POSITIVE_INFINITY, high = Float.NEGATIVE_INFINITY;
        for (var t : local) {
            low = Math.min(low, Math.min(t.a().y, Math.min(t.b().y, t.c().y)));
            high = Math.max(high, Math.max(t.a().y, Math.max(t.b().y, t.c().y)));
        }
        for (int i = 0; i < local.size(); i += stride) {
            var t = local.get(i);
            float a = signed(t.a(), shift), b = signed(t.b(), shift), c = signed(t.c(), shift);
            float area = new Vector3(t.b()).sub(t.a()).crs(new Vector3(t.c()).sub(t.a())).len();
            float centre = signed(new Vector3(t.a()).add(t.b()).add(t.c()).scl(1 / 3f), shift);
            float fraction = ((a >= .14f ? 1 : 0) + (b >= .14f ? 1 : 0) + (c >= .14f ? 1 : 0)
                + (centre >= .14f ? 2 : 0)) / 5f;
            inside += area * fraction;
            total += area;
            if (Math.min(a, Math.min(b, c)) < -.12f && Math.max(a, Math.max(b, c)) > .14f) {
                contacts++;
                float y = (t.a().y + t.b().y + t.c().y) / 3;
                lowContact |= y < low + (high - low) * .64f;
                highContact |= y > low + (high - low) * .35f;
            }
        }
        float fraction = inside / total;
        return contacts >= 4 && lowContact && highContact && fraction >= .34f && fraction <= .83f
            ? new Seating(depth, Math.abs(.60f - fraction)) : null;
    }

    private float signed(Vector3 v, Vector3 shift) {
        var hit = spline.project(v.x + shift.x, v.z + shift.z);
        var f = spline.at(hit.s());
        float y = v.y + shift.y;
        if (y > f.crest() || y < f.foot() - 1) return -1;
        return hit.depth() - surface.faceDepth(hit.s(), y);
    }
}
