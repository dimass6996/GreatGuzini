package village.region;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

final class ScreeGenerator {
    private record Deposit(float x, float z, float radius) {}

    static List<CliffAssets.Placed> create(CliffDefinition definition, CliffSpline spline,
                                           CliffProtection protection, RegionGround ground, CliffAssets assets,
                                           NaturalPlacement placement) {
        var settings = definition.scree();
        if (settings.attempts() == 0) return List.of();
        var rocks = new ArrayList<CliffAssets.Placed>();
        var occupied = new ArrayList<Deposit>();
        var random = new Random(definition.seed() ^ 0x54414C5553L);
        var model = assets.get(settings.model());
        for (int i = 0; i < settings.attempts(); i++) {
            float station = MathUtils.lerp(5, spline.length() - 5, random.nextFloat());
            float d = MathUtils.lerp(.6f, settings.decay() * 4.2f, random.nextFloat());
            float clusters = .63f + .37f * OpenSimplex2.noise2(definition.seed() + 142, station / 13f, d / 8f);
            if (random.nextFloat() >= probability(d, settings.chance(), settings.decay()) * clusters) continue;
            var frame = spline.at(station);
            var p = CliffMeshGenerator.point(frame, -d, 0);
            float max = MathUtils.lerp(1.63f, .34f, RegionGround.smooth(2, 20, d));
            float scale = MathUtils.lerp(.27f, max, random.nextFloat());
            float radius = model.radius() * scale;
            if (d < radius + .2f || protection.clearance(p.x, p.z) < radius) continue;
            if (occupied.stream().anyMatch(o -> Vector3.dst2(p.x, 0, p.z, o.x(), 0, o.z())
                < (radius + o.radius() + .36f) * (radius + o.radius() + .36f))) continue;
            p.y = ground.height(p.x, p.z) - .22f * scale;
            var transform = new Matrix4().setToTranslation(p).rotate(Vector3.Y,
                (float) Math.toDegrees(Math.atan2(frame.nx(), frame.nz())) + (random.nextFloat() - .5f) * 65)
                .scale(scale, scale, scale);
            if (placement != null) {
                var placed = placement.ground("scree", model, transform, scale, true);
                if (placed == null) continue;
                transform = placed.transform();
            }
            var geometry = CliffAssets.world(model, transform);
            if (placement == null && geometry.stream().noneMatch(t -> t.a().y <= ground.height(t.a().x, t.a().z) + .025f
                && t.a().y >= ground.height(t.a().x, t.a().z) - .7f)) continue;
            occupied.add(new Deposit(p.x, p.z, radius));
            rocks.add(new CliffAssets.Placed(model, transform, station, geometry, 0));
        }
        return List.copyOf(rocks);
    }

    static float probability(float d, float p0, float lambda) { return p0 * (float) Math.exp(-d / lambda); }

    private ScreeGenerator() {}
}
