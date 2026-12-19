package village.building.art;

import com.badlogic.gdx.utils.JsonReader;
import village.building.core.ArtContract;
import village.building.core.Construction;
import village.building.core.CoreGeometry.Box;
import village.building.core.CoreGeometry.Portal;
import village.building.core.CoreGeometry.V;
import village.building.core.CoreGeometry.World;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class CountrysideCatalog {
    static final String RESOURCES = "countryside/";
    private static final double FIT_TOLERANCE = .002;

    record Model(String id, String target, String file, double width, double height, double depth,
                 int triangles, List<String> slots, boolean rightHinge) {}

    /** Local GLB +Z points outward, Y points up. The aperture origin is centered on its lower mounting edge. */
    record Placement(Model model, V origin, int yaw, Box allowed) {}

    static Map<String, Model> load() { return load(false); }

    static Map<String, Model> load(boolean detailed) { return loadFolder(detailed ? "detail/" : ""); }

    static Map<String, Model> allArchitecture() {
        var entries=new LinkedHashMap<>(load(true));
        loadFolder("architecture/").forEach((id,model)->{
            if (entries.putIfAbsent(id,model)!=null) throw new IllegalStateException("Duplicate model "+id);
        });
        return Map.copyOf(entries);
    }

    private static Map<String,Model> loadFolder(String folder) {
        var entries = new LinkedHashMap<String, Model>();
        try (var source = CountrysideCatalog.class.getResourceAsStream("/" + RESOURCES + folder + "models.json")) {
            for (var entry : new JsonReader().parse(source)) {
                var fit = entry.get("fit");
                var variant = new Model(entry.getString("id"), entry.getString("target"), folder + entry.getString("model"),
                    fit.getDouble(0), fit.getDouble(1), fit.getDouble(2), entry.getInt("triangles"),
                    List.of(entry.get("slots").asStringArray()), entry.getString("hinge","left").equals("right"));
                if (entries.putIfAbsent(variant.id(), variant) != null)
                    throw new IllegalStateException("Duplicate variant " + variant.id());
            }
        } catch (IOException failure) {
            throw new IllegalStateException("Unable to load Countryside art variants", failure);
        }
        return Map.copyOf(entries);
    }

    static Placement mount(Model model, Construction.Element element, World world) {
        if (element instanceof Construction.Opening opening) {
            Portal portal = world.portals().stream().filter(p -> p.opening().id().equals(opening.id())).findFirst().orElseThrow();
            var socket = ArtContract.opening(portal);
            String type = opening.kind().name().toLowerCase(java.util.Locale.ROOT);
            boolean hingeAtHighStation = portal.alongX() == (opening.inward() == 1);
            var expectedHinge = hingeAtHighStation != model.rightHinge()
                ? Construction.Motion.HINGE_RIGHT : Construction.Motion.HINGE_LEFT;
            boolean compatibleOpening = (opening.kind() == Construction.Hole.WINDOW || opening.kind() == Construction.Hole.PANORAMA)
                && opening.motion() == Construction.Motion.NONE
                || opening.kind() == Construction.Hole.DOOR && opening.motion() == expectedHinge
                || opening.kind() == Construction.Hole.GARAGE && opening.motion() == Construction.Motion.LIFT;
            if (opening.leaf() && compatibleOpening && model.target().equals(type) && fits(model, socket.width(), socket.height(), socket.depth())) {
                int yaw = portal.alongX() ? (opening.inward() == 1 ? 180 : 0) : (opening.inward() == 1 ? -90 : 90);
                V center = portal.point((portal.start() + portal.end()) / 2, portal.bottom(), socket.mountingPlane());
                return new Placement(model, center, yaw, socket.allowed());
            }
        }
        if (element instanceof Construction.Column && model.target().equals("column")) {
            var socket = ArtContract.component(element, world).orElseThrow();
            Box b = socket.dimensions();
            if (fits(model, b.x1() - b.x0(), b.y1() - b.y0(), b.z1() - b.z0())) {
                return new Placement(model, new V((b.x0()+b.x1())/2, b.y0(), (b.z0()+b.z1())/2), 0, socket.allowed());
            }
        }
        throw new IllegalArgumentException(model.id() + " does not fit " + element.id());
    }

    private static boolean fits(Model model, double width, double height, double depth) {
        return matches(model.width(), width) && matches(model.height(), height) && matches(model.depth(), depth);
    }

    private static boolean matches(double size, double opening) {
        return Math.abs(size - opening) <= FIT_TOLERANCE;
    }

    private CountrysideCatalog() {}
}
