package village.region;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Seats static assets from measured GLB footprints. Support is always rooted in the terrain or an authored wall. */
final class NaturalPlacement {
    record Policy(float smallEmbed, float mediumEmbed, float largeEmbed, float wallNormalEmbed, float contactTolerance,
                  float minGroundContact, float minWallContact, float maxGap, float maxBoulderTilt) {
        Policy {
            if (!(smallEmbed >= 0 && mediumEmbed >= smallEmbed && largeEmbed >= mediumEmbed && largeEmbed < .5f
                && wallNormalEmbed >= 0 && wallNormalEmbed < .5f && contactTolerance > 0 && maxGap >= contactTolerance
                && minWallContact > .5f && minWallContact <= 1 && minGroundContact >= minWallContact && minGroundContact <= 1
                && maxBoulderTilt >= 0 && maxBoulderTilt <= 25)) {
                throw new IllegalArgumentException("Invalid placement policy");
            }
        }

        float depth(float height) {
            return height * (height < 1 ? smallEmbed : height < 4 ? mediumEmbed : largeEmbed);
        }
    }

    record Probe(Vector3 point, float gap, boolean rear) {}
    record Contact(List<Probe> probes, float baseRatio, float rearRatio, float maxGap, float embed, boolean supported) {}
    record Seating(Matrix4 transform, Contact contact) {}

    private static final class Counts {
        int proposals, problems, corrected, rejected;
        float maxGap;
    }

    private final RegionGround ground;
    private final Policy policy;
    private final Map<String, Counts> counts = new LinkedHashMap<>();
    private final List<Contact> debug = new ArrayList<>();

    NaturalPlacement(RegionGround ground, Policy policy) {
        this.ground = ground;
        this.policy = policy;
    }

    Policy policy() { return policy; }
    List<Contact> debug() { return debug; }

    Seating ground(String kind, CliffAssets.Model model, Matrix4 initial, float scale, boolean alignRock) {
        return ground(kind, model, initial, scale, alignRock, null);
    }

    Seating ground(String kind, CliffAssets.Model model, Matrix4 initial, float scale, boolean alignRock,
                   Predicate<Vector3> allowed) {
        float height = model.height() * scale;
        Contact proposal = inspect(model, initial, null, 1, 0, !alignRock);
        Matrix4 transform = initial;
        Contact best = proposal;
        float embed = policy.depth(height);
        if (!proposal.supported() || proposal.embed() < embed) {
            transform = new Matrix4(initial);
            Vector3 position = transform.getTranslation(new Vector3());
            if (alignRock) {
                Vector3 up = ground.surfaceNormal(position.x, position.z, new Vector3());
                Vector3 axis = new Vector3(Vector3.Y).crs(up);
                if (axis.len2() > .00001f) {
                    float angle = (float) Math.toDegrees(Math.acos(Math.clamp(up.y, -1, 1)));
                    transform.mulLeft(new Matrix4().setToRotation(axis.nor(), Math.min(policy.maxBoulderTilt(), angle * .42f)));
                    transform.setTranslation(position);
                }
            }
            Contact trial = inspect(model, transform, null, 1, 0, !alignRock);
            float seating = Math.max(0, trial.maxGap() + embed);
            transform.setTranslation(position.x, position.y - seating, position.z);
            best = inspect(model, transform, null, 1, 0, !alignRock);
            float roof = position.y - seating + height;
            if (roof < ground.supportHeight(position.x, position.z) + height * .14f) best = null;
        }
        if (best != null && (!best.supported() || allowed != null && !allowedMesh(model, transform, allowed))) best = null;
        record(kind, !proposal.supported(), best, proposal);
        return best == null ? null : new Seating(transform, best);
    }

    private static boolean allowedMesh(CliffAssets.Model model, Matrix4 transform, Predicate<Vector3> allowed) {
        var point = new Vector3();
        for (var face : model.triangles()) {
            if (!allowed.test(point.set(face.a()).mul(transform)) || !allowed.test(point.set(face.b()).mul(transform))
                || !allowed.test(point.set(face.c()).mul(transform))) return false;
        }
        return true;
    }

    Contact wall(CliffAssets.Model model, Matrix4 transform, CliffSurface surface, int side, float depth) {
        return inspect(model, transform, surface, side, depth, false);
    }

    private Contact inspect(CliffAssets.Model model, Matrix4 transform, CliffSurface surface, int side, float depth, boolean rootsOnly) {
        var probes = new ArrayList<Probe>();
        float maxGap = -Float.MAX_VALUE, maxEmbed = 0;
        int feet = 0, back = 0;
        float bottom = Float.POSITIVE_INFINITY;
        if (rootsOnly) for (var point : model.footing()) bottom = Math.min(bottom, point.y);
        for (var local : model.footing()) {
            if (rootsOnly && local.y > bottom + model.height() * .18f) continue;
            var point = new Vector3(local).mul(transform);
            float gap = point.y - ground.supportHeight(point.x, point.z);
            if (surface != null && surface.backSupport(point.x, point.y, point.z) >= .15f) gap = Math.min(gap, 0);
            if (gap <= policy.contactTolerance()) feet++;
            maxGap = Math.max(maxGap, gap);
            maxEmbed = Math.max(maxEmbed, -gap);
            probes.add(new Probe(point, gap, false));
        }
        int totalFeet = probes.size();
        var rear = surface == null ? List.<Vector3>of() : side == 1 ? model.leftBack() : model.rightBack();
        for (var local : rear) {
            var point = new Vector3(local).mul(transform);
            float gap = -surface.backSupport(point.x, point.y, point.z);
            if (gap <= -policy.contactTolerance()) back++;
            probes.add(new Probe(point, gap, true));
        }
        float baseRatio = totalFeet == 0 ? 0 : (float) feet / totalFeet;
        float rearRatio = rear.isEmpty() ? 1 : (float) back / rear.size();
        float allowedGap = Math.min(policy.maxGap(), .035f + model.height() * transform.getScaleY() * .025f);
        boolean supported = baseRatio >= policy.minGroundContact() && maxGap <= allowedGap
            && (surface == null || !rear.isEmpty() && rearRatio >= policy.minWallContact());
        return new Contact(probes, baseRatio, rearRatio, maxGap, Math.max(maxEmbed, depth), supported);
    }

    void record(String kind, boolean problem, Contact result, Contact failed) {
        Counts count = counts.computeIfAbsent(kind, key -> new Counts());
        count.proposals++;
        if (problem || result == null) count.problems++;
        if (result == null) count.rejected++;
        else {
            if (problem) count.corrected++;
            count.maxGap = Math.max(count.maxGap, result.maxGap());
            debug.add(result);
        }
        if ((problem || result == null) && failed != null && debug.size() < 500) debug.add(failed);
    }

    void print() {
        counts.forEach((kind, count) -> System.out.printf(java.util.Locale.ROOT,
            "Placement %s | proposals %d | initial problems %d | corrected %d | rejected %d | retained base gap max %.3f m%n",
            kind, count.proposals, count.problems, count.corrected, count.rejected, count.maxGap));
    }
}
