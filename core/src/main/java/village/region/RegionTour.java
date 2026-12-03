package village.region;

import com.badlogic.gdx.math.Vector3;

import java.util.ArrayList;
import java.util.List;

final class RegionTour {
    private record Leg(RegionPath path, float start, float end) {}
    final RegionDesign.Tour design;
    private final List<Leg> legs = new ArrayList<>();
    private float length;

    RegionTour(RegionDesign.Tour design, RegionNetwork network) {
        this.design = design;
        for (int i = 0; i < design.paths().size(); i++) {
            var id = design.paths().get(i);
            RegionPath path = design.water() ? network.water.get(id) : network.roads.get(id).path();
            float end = design.turnAt() != null && i < design.paths().size() - 1
                ? path.nearest(design.turnAt().x(), design.turnAt().z()).station() : path.length();
            legs.add(new Leg(path, 0, end));
            length += end;
        }
    }

    float length() { return length; }

    private RegionPath.Sample at(float metres) {
        float remaining = Math.max(0, Math.min(metres, length));
        for (Leg leg : legs) {
            float span = leg.end() - leg.start();
            if (remaining <= span) return leg.path().at(leg.start() + remaining);
            remaining -= span;
        }
        return legs.getLast().path().at(legs.getLast().end());
    }

    void frame(float metres, Vector3 position, Vector3 target) {
        var eye = at(Math.min(metres, length - 1));
        var ahead = at(Math.min(metres + (design.water() ? 32 : 24), length));
        if (design.water()) {
            position.set(eye.x() + 8, eye.y() + 28, eye.z() + 1.5f);
            target.set(ahead.x(), ahead.y() + 3, ahead.z());
        } else {
            position.set(eye.x(), eye.y() + 1.76f, eye.z());
            target.set(ahead.x(), ahead.y() + 1.76f, ahead.z());
        }
    }
}
