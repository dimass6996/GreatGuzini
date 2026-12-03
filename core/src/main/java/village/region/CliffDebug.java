package village.region;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;

import java.util.List;
import java.util.Locale;

final class CliffDebug implements AutoCloseable {
    private final ShapeRenderer lines = new ShapeRenderer(32768);
    private final List<CliffStudy> studies;
    private final NaturalPlacement placement;
    private static final Color GUIDE = Color.valueOf("55e4f0");
    private static final Color PROFILE = Color.valueOf("ffbf53");
    private static final Color MODULE = Color.valueOf("ed9cff");
    private static final Color COLLISION = Color.valueOf("71f7a0");
    private static final Color GAP = Color.valueOf("ff7263");

    CliffDebug(List<CliffStudy> studies, NaturalPlacement placement) {
        this.studies = studies;
        this.placement = placement;
    }

    int modes() { return placement == null ? 3 : 4; }

    String supportReadout(Camera camera) {
        NaturalPlacement.Contact closest = null;
        float distance = 160 * 160;
        for (var contact : placement.debug()) {
            if (!contact.supported() || contact.probes().isEmpty()) continue;
            float at = contact.probes().getFirst().point().dst2(camera.position);
            if (at >= distance) continue;
            distance = at;
            closest = contact;
        }
        return closest == null ? "No support samples nearby" : String.format(Locale.ROOT,
            "Nearest   gap %.2f m   embed %.2f m   base %.0f%%", Math.max(0, closest.maxGap()), closest.embed(),
            closest.baseRatio() * 100);
    }

    void render(Camera camera, int mode) {
        lines.setProjectionMatrix(camera.combined);
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
        lines.begin(ShapeRenderer.ShapeType.Line);
        for (var study : studies) {
            var bounds = study.form.surface().bounds();
            if (camera.frustum.boundsInFrustum(bounds)) {
                boolean detail = mode == 2 && ForestRenderer.distanceToChunk(bounds, camera.position) < 225;
                study(study, detail);
            }
        }
        if (mode == 3 && placement != null) support(camera);
        lines.end();
        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
    }

    private void study(CliffStudy study, boolean detail) {
        var cols = study.form.surface().columns();
        lines.setColor(GUIDE);
        for (int i = 1; i < cols.size(); i++) lines.line(cols.get(i - 1).vertices().getFirst(), cols.get(i).vertices().getFirst());
        lines.setColor(PROFILE);
        for (int i = 6; i < cols.size(); i += 17) {
            var col = cols.get(i);
            for (int j = 1; j < col.vertices().size(); j++) lines.line(col.vertices().get(j - 1), col.vertices().get(j));
            var f = col.frame();
            var point = col.vertices().getFirst();
            lines.line(point, new Vector3(point.x + f.nx() * 5, point.y, point.z + f.nz() * 5));
        }
        lines.setColor(MODULE);
        for (var p : study.modules) {
            var b = new BoundingBox().inf();
            for (var t : p.triangles()) b.ext(t.a()).ext(t.b()).ext(t.c());
            lines.box(b.min.x, b.min.y, b.max.z, b.getWidth(), b.getHeight(), b.getDepth());
        }
        lines.setColor(COLLISION);
        var tris = study.collision.triangles();
        int step = detail ? 1 : 29;
        for (int i = 0; i < tris.size(); i += step) {
            var t = tris.get(i);
            lines.line(t.a(), t.b());
            lines.line(t.b(), t.c());
            lines.line(t.c(), t.a());
        }
    }

    private void support(Camera camera) {
        for (var contact : placement.debug()) {
            if (contact.probes().isEmpty()) continue;
            Vector3 center = contact.probes().getFirst().point();
            if (center.dst2(camera.position) > 160 * 160) continue;
            for (var probe : contact.probes()) {
                var p = probe.point();
                boolean gap = probe.gap() > placement.policy().contactTolerance();
                if (!contact.supported() && !gap) continue;
                lines.setColor(gap ? GAP : probe.rear() ? GUIDE : COLLISION);
                lines.line(p.x - .14f, p.y, p.z, p.x + .14f, p.y, p.z);
                lines.line(p.x, p.y, p.z - .14f, p.x, p.y, p.z + .14f);
                if (gap && !probe.rear()) lines.line(p.x, p.y, p.z, p.x, p.y - Math.min(20, probe.gap()), p.z);
            }
            if (contact.supported() && contact.embed() > 0) {
                lines.setColor(PROFILE);
                lines.line(center.x, center.y, center.z, center.x, center.y - Math.min(20, contact.embed()), center.z);
            }
        }
    }

    @Override public void close() { lines.dispose(); }
}
