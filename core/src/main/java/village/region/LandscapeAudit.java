package village.region;

import java.util.ArrayList;
import java.util.Locale;

public final class LandscapeAudit {
    private LandscapeAudit() {}

    public static void main(String[] args) {
        var design = RegionDesign.load();
        var network = new RegionNetwork(design);
        var survey = new RegionGround(design, network);
        var ground = new RegionGround(design, network);
        RegionGeology.fit(design, network, ground);
        int changed = 0, sampled = 0;
        double squares = 0;
        float largest = 0, minimum = Float.POSITIVE_INFINITY, maximum = Float.NEGATIVE_INFINITY;
        for (int j = 0; j <= ground.rows(); j++) for (int i = 0; i <= ground.columns(); i++) {
            float x = i * RegionGround.STEP, z = j * RegionGround.STEP;
            float elevation = ground.height(x, z);
            if (!Float.isFinite(elevation)) throw new IllegalStateException("Nonfinite terrain at " + x + " " + z);
            float delta = Math.abs(elevation - survey.height(x, z));
            minimum = Math.min(elevation, minimum);
            maximum = Math.max(elevation, maximum);
            largest = Math.max(delta, largest);
            if (delta > .25f) changed++;
            sampled++;
            squares += delta * delta;
        }
        var sites = new ArrayList<RegionDesign.Area>();
        design.plots().forEach(p -> sites.add(p.area()));
        design.sites().forEach(s -> sites.add(s.area()));
        float parcelDelta = 0;
        for (var site : sites) {
            var c = site.center();
            parcelDelta = Math.max(parcelDelta, Math.abs(ground.height(c.x(), c.z()) - survey.height(c.x(), c.z())));
        }
        System.out.printf(Locale.ROOT,
            "Terrain | %d/%d grid vertices changed >0.25 m | %.2f m RMS elevation change | max %.2f m | range %.2f–%.2f m%n",
            changed, sampled, Math.sqrt(squares / sampled), largest, minimum, maximum);
        System.out.printf(Locale.ROOT, "Authored foundations | %d plot and commercial site centres | largest grade change %.3f m%n",
            sites.size(), parcelDelta);

        int stationCount = 0, blocked = 0, dryInner = 0;
        float narrow = Float.POSITIVE_INFINITY, wide = 0, shallow = Float.POSITIVE_INFINITY, deep = 0;
        float worst = 0, worstX = 0, worstZ = 0;
        for (var course : ground.rivers().courses()) for (var section : course) {
            if (section.x() < 5 || section.x() > design.width() - 5
                || section.z() < 5 || section.z() > design.depth() - 5
                || RegionGround.inside(ground.rivers().bay().outline(), section.x(), section.z())
                || section.station() < 12 || section.station() > course.getLast().station() - 12) continue;
            float width = section.left() + section.right();
            narrow = Math.min(width, narrow);
            wide = Math.max(width, wide);
            float depth = section.y() - ground.height(section.x(), section.z());
            shallow = Math.min(depth, shallow);
            deep = Math.max(depth, deep);
            if (depth < .05f) blocked++;
            stationCount++;
            for (float lateral : new float[]{-.6f, .6f}) {
                float offset = section.width(lateral) * lateral;
                float x = section.x() + section.nx() * offset, z = section.z() + section.nz() * offset;
                float above = ground.height(x, z) - section.y();
                if (above <= .1f) continue;
                dryInner++;
                if (above > worst) {
                    worst = above;
                    worstX = x;
                    worstZ = z;
                }
            }
        }
        System.out.printf(Locale.ROOT,
            "Water | %d stations | width %.2f–%.2f m | centre depth %.2f–%.2f m | obstructed centres %d | dry inner-bank samples %d (max %.2f m at %.1f, %.1f)%n",
            stationCount, narrow, wide, shallow, deep, blocked, dryInner, worst, worstX, worstZ);
        if (parcelDelta > .5f || blocked > 0 || dryInner > 0) {
            throw new IllegalStateException("Landscape obstructs an engineered site or the inner river channel");
        }
    }
}
