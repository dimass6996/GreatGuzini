package village.building.art;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import net.mgsx.gltf.loaders.glb.GLBLoader;
import net.mgsx.gltf.scene3d.attributes.PBRFloatAttribute;
import net.mgsx.gltf.scene3d.scene.Scene;
import net.mgsx.gltf.scene3d.scene.SceneAsset;
import village.building.core.BuildingStandard;
import village.building.core.BuildingCatalog;
import village.building.core.CoreSurfaces;
import village.render.Daylight;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;
import static village.building.core.CoreSurfaces.*;

/** Optional graphical presentation of the existing gameplay blueprint. */
public final class CountrysideBuildingArt implements AutoCloseable {
    private final BuildingStandard standard;
    private final Daylight light;
    private final boolean shadows;
    private final CountrysideSkin skin = new CountrysideSkin();
    private final JoinedGlazing joinedGlazing;
    private final BuildingCatalog products = BuildingCatalog.installed();
    private final Map<String, CountrysideCatalog.Model> catalog = CountrysideCatalog.allArchitecture();
    private final Map<String, SceneAsset> assets = new LinkedHashMap<>();
    private final Map<String, Scene> fittings = new LinkedHashMap<>();
    private final Map<Tile, Chunk> chunks = new LinkedHashMap<>();
    private int visibleTriangles, visibleChunks;
    private int fittingTriangles;
    private long vertexBytes;

    private record ChunkInput(List<Face> faces, List<Face> neighboringSides, Map<String, Paint> paint,
                              Map<String,BuildingCatalog.Variant> variants, List<Bands> graphics) {}
    private record Chunk(ChunkInput input, CountrysideSkin.Mesh mesh, ModelInstance instance, BoundingBox bounds) {}

    public CountrysideBuildingArt(BuildingStandard standard, Camera camera) { this(standard,camera,true); }

    public CountrysideBuildingArt(BuildingStandard standard, Camera camera, boolean shadows) {
        this.standard = standard;
        this.shadows = shadows;
        light = new Daylight(camera, shadows?1536:128, 32);
        joinedGlazing = new JoinedGlazing(light,skin.finishes());
        light.sun().setCenter(0, 2, 0);
        light.renderer().environment.set(ColorAttribute.createAmbientLight(.69f,.68f,.65f,1));
        light.renderer().environment.set(new PBRFloatAttribute(PBRFloatAttribute.ShadowBias,.00145f));
    }

    public void rebuild(Blueprint plan, World world) { rebuild(plan,world,java.util.Set.of()); }

    public void rebuild(Blueprint plan, World world, java.util.Set<String> hidden) {
        var renderer = light.renderer();
        fittings.values().forEach(renderer::removeScene);
        fittings.clear();
        fittingTriangles = 0;
        Map<String, BuildingCatalog.Variant> variants = appearances(plan);
        var cache = new LinkedHashMap<BuildingCatalog.Variant,CountrysideSkin.Appearance>();
        java.util.function.Function<String,CountrysideSkin.Appearance> appearance =
            owner -> cache.computeIfAbsent(variants.get(owner),skin::appearance);
        joinedGlazing.rebuild(world.windowRuns(),appearance);
        for (Opening opening : plan.all(Opening.class)) {
            if (opening.leaf() && !hidden.contains(opening.id())) addFitting(opening, world, variants.get(opening.id()),appearance.apply(opening.id()).wood());
        }
        for (Column column : plan.all(Column.class))
            if(!hidden.contains(column.id())) addFitting(column, world, variants.get(column.id()),appearance.apply(column.id()).wood());
        Map<Tile,List<Face>> surfaces = CoreSurfaces.build(standard,plan,world);
        if(!hidden.isEmpty()) {
            surfaces.replaceAll((tile,faces)->faces.stream().filter(f->!hidden.contains(f.owner())).toList());
            surfaces.values().removeIf(List::isEmpty);
        }
        chunks.entrySet().removeIf(entry -> {
            if (surfaces.containsKey(entry.getKey())) return false;
            skin.discard(entry.getValue().mesh());
            return true;
        });
        var nativeOwners=new java.util.HashSet<>(hidden);
        nativeOwners.addAll(fittings.keySet());
        var sides = new LinkedHashMap<Tile,List<Face>>();
        var paintByOwner = new LinkedHashMap<String,Map<String,Paint>>();
        for (var entry : surfaces.entrySet())
            sides.put(entry.getKey(),entry.getValue().stream().filter(f -> f.slot()==Slot.EXTERIOR).toList());
        for (Paint paint : plan.paint().values())
            paintByOwner.computeIfAbsent(paint.element(),unused -> new LinkedHashMap<>()).put(paint.key(),paint);
        for (var entry : surfaces.entrySet()) {
            var tile = entry.getKey();
            var candidates = new ArrayList<Face>();
            for (int x = -1; x <= 1; x++) for (int y = -1; y <= 1; y++) for (int z = -1; z <= 1; z++)
                candidates.addAll(sides.getOrDefault(new Tile(tile.x()+x,tile.y()+y,tile.z()+z),List.of()));
            var paints = new LinkedHashMap<String,Paint>();
            var faces = entry.getValue().stream().filter(f -> !fittings.containsKey(f.owner())).toList();
            for (Face face : faces) paints.putAll(paintByOwner.getOrDefault(face.owner(),Map.of()));
            var finishes = new LinkedHashMap<String,BuildingCatalog.Variant>();
            for (Face face : faces) if (variants.containsKey(face.owner())) finishes.put(face.owner(),variants.get(face.owner()));
            for (Face face : candidates) if (variants.containsKey(face.owner())) finishes.put(face.owner(),variants.get(face.owner()));
            ChunkInput input = new ChunkInput(faces,List.copyOf(candidates),Map.copyOf(paints),Map.copyOf(finishes),plan.graphics());
            Chunk former = chunks.get(tile);
            if (former != null && former.input().equals(input)) continue;
            if (former != null) skin.discard(former.mesh());
            var mesh = skin.buildTile(standard,plan,world,faces,candidates,true,nativeOwners,appearance,tile);
            var instance = new ModelInstance(mesh.model());
            chunks.put(tile,new Chunk(input,mesh,instance,instance.calculateBoundingBox(new BoundingBox())));
        }
        vertexBytes = 0;
        for (Chunk chunk : chunks.values()) for (var mesh : chunk.mesh().model().meshes)
            vertexBytes += (long)mesh.getNumVertices()*mesh.getVertexSize();
        var providers = renderer.getRenderableProviders();
        chunks.values().forEach(chunk -> providers.add(chunk.instance()));
        renderer.update(0);
        if (shadows) renderer.renderShadows();
        chunks.values().forEach(chunk -> providers.removeValue(chunk.instance(),true));
    }

    private Map<String,BuildingCatalog.Variant> appearances(Blueprint plan) {
        var result = new LinkedHashMap<String,BuildingCatalog.Variant>();
        for (Piece piece : plan.all(Piece.class)) {
            var variant = products.resolve(piece);
            if (variant != null) for (String id : piece.owned()) result.put(id,variant);
        }
        for (Piece piece : plan.all(Piece.class)) {
            var variant = products.resolve(piece);
            if (variant != null && !piece.mount().isEmpty()) result.put(piece.mount(),variant);
        }
        return result;
    }

    private void addFitting(Element element, World world, BuildingCatalog.Variant product, CountrysideFinishes.Wood variant) {
        var candidates = product==null ? catalog.values().stream().filter(m->m.id().startsWith("countryside.")).toList()
            : product.models().stream().map(catalog::get).filter(java.util.Objects::nonNull).toList();
        for (CountrysideCatalog.Model model : candidates) {
            boolean compatibleType = element instanceof Opening opening
                ? model.target().equals(opening.kind().name().toLowerCase(java.util.Locale.ROOT))
                : model.target().equals("column");
            if (!compatibleType) continue;
            CountrysideCatalog.Placement placement;
            try {
                placement = CountrysideCatalog.mount(model,element,world);
            } catch (IllegalArgumentException mismatch) {
                continue;
            }
            var asset = assets.computeIfAbsent(model.id(),
                id -> new GLBLoader().load(Gdx.files.classpath(CountrysideCatalog.RESOURCES+model.file())));
            Scene scene = new Scene(asset.scene);
            var at = placement.origin();
            scene.modelInstance.transform.setToTranslation((float)at.x(),(float)at.y(),(float)at.z()).rotate(Vector3.Y,placement.yaw());
            var actual = scene.modelInstance.calculateBoundingBox(new BoundingBox()).mul(scene.modelInstance.transform);
            if (!CountrysideArtLab.insideEnvelope(actual,placement.allowed())) continue;
            if (product==null || product.finish().tintFittings())
                skin.finishes().woodOnNative(scene.modelInstance,variant);
            if (element instanceof Opening opening && opening.open()) {
                if (opening.motion() == Motion.LIFT) {
                    var leaf = scene.modelInstance.getNode("Lift leaf");
                    leaf.parts.clear();
                    while (leaf.hasChildren()) leaf.getChild(0).detach();
                } else {
                    var leaf = scene.modelInstance.getNode("door");
                    leaf.rotation.set(Vector3.Y,model.rightHinge() ? -90 : 90);
                }
                scene.modelInstance.calculateTransforms();
            }
            fittings.put(element.id(),scene);
            light.renderer().addScene(scene);
            for (var node : scene.modelInstance.nodes) fittingTriangles += triangleCount(node);
            return;
        }
    }

    private static int triangleCount(com.badlogic.gdx.graphics.g3d.model.Node node) {
        int count = 0;
        for (var part : node.parts) if (part.enabled) count += part.meshPart.size/3;
        for (var child : node.getChildren()) count += triangleCount(child);
        return count;
    }

    public BoundingBox bounds() {
        var result = new BoundingBox().inf();
        for (Chunk chunk : chunks.values()) if(chunk.bounds().isValid()) result.ext(chunk.bounds());
        for (Scene scene : fittings.values())
            result.ext(scene.modelInstance.calculateBoundingBox(new BoundingBox()).mul(scene.modelInstance.transform));
        return result;
    }

    public boolean drawsFitting(String id) { return fittings.containsKey(id); }
    public void drawJoinedWindows(Camera camera) { joinedGlazing.draw(camera); }
    public int triangles() { return visibleTriangles + fittingTriangles; }
    public int visibleChunks() { return visibleChunks; }
    public long vertexBytes() { return vertexBytes; }

    public void draw(Camera camera) {
        var renderer = light.renderer();
        renderer.setCamera(camera);
        var providers = renderer.getRenderableProviders();
        var visible = new ArrayList<Chunk>();
        visibleTriangles = 0;
        for (Chunk chunk : chunks.values()) {
            if (chunk.mesh().triangles() == 0 || !camera.frustum.boundsInFrustum(chunk.bounds())) continue;
            providers.add(chunk.instance());
            visible.add(chunk);
            visibleTriangles += chunk.mesh().triangles();
        }
        visibleChunks = visible.size();
        try {
            renderer.update(0);
            renderer.renderColors();
        } finally {
            for (Chunk chunk : visible) providers.removeValue(chunk.instance(),true);
        }
    }

    @Override public void close() {
        joinedGlazing.close();
        light.close();
        skin.close();
        for (SceneAsset asset : assets.values()) asset.dispose();
    }
}
