package village.building.core;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import net.mgsx.gltf.loaders.glb.GLBLoader;
import net.mgsx.gltf.scene3d.scene.SceneAsset;

import java.util.ArrayList;
import java.util.List;

import static village.building.core.CoreGeometry.V;

final class ArchitectureAssetStudy implements AutoCloseable {
    private static final String LOWPOLY_COTTAGE="game/assets/unpacked/architecture-packs/LowPolyMedievalVillage_v1.0/LowPolyMedievalVillage/GLB/SM_House_Cottage.glb";
    private final ImportedArchitecture art;
    private final List<Exhibit> exhibits=new ArrayList<>();
    private SceneAsset localSpecimen;
    private int index,angle;
    private static final List<String> ANGLES=List.of("front","rear","side");

    record Exhibit(String label,V feet,V focus,List<ImportedArchitecture.Draw> specimens) {}

    ArchitectureAssetStudy(ImportedArchitecture art, BuildingStandard standard) {
        this.art=art;
        if(art.isHighTech()) {
            highTechExhibits(standard);
            return;
        }
        if(art.isBrick()) {
            brickExhibits(standard);
            return;
        }
        exhibits.add(new Exhibit("Seahill Timber / walk in through the entrance",new V(-3,-.17,-5),new V(3,1.5,2.7),List.of()));
        exhibits.add(new Exhibit("Seahill Brick / two floors and half-deck landing",new V(9,-.17,-7),new V(15,2.4,3),List.of()));
        exhibits.add(new Exhibit("Brick interior / staircase and landing",new V(17.2,0,3.8),new V(17.2,2.6,7.2),List.of()));
        exhibits.add(new Exhibit("Seahill Timber / original (left), adapted window wall (right)",
            new V(-10,-.17,-4.5),new V(-10,1.25,0),List.of(
                art.original("original-timber",-8.7f,0,0,180),art.original("timber-window_wall",-11,0,0,180))));
        exhibits.add(new Exhibit("Seahill Brick / original doorway (left), adapted arch and wall (right)",
            new V(-10,-.17,-4.5),new V(-10,1.3,0),List.of(
                art.original("original-brick",-8.7f,0,0,180),art.original("brick-door_wall",-11,0,0,180))));
        exhibits.add(new Exhibit("Seahill roof / source pitch and normalized slate, clay and ridge tiles",
            new V(-10,-.17,-4.5),new V(-10,.82,0),List.of(art.original("original-seahill-roof",-11.7f,.85f,0,0),
                art.original("clay",-9.5f,.14f,0,0),art.original("clay-cap",-9.5f,.19f,0,0),
                art.original("slate",-8.5f,.14f,0,0))));
        exhibits.add(new Exhibit("Quaternius plaster window (left) and Kenney window strip (right)",
            new V(-10,-.17,-5),new V(-10,1.28,0),List.of(
                art.original("original-quaternius",-8.5f,0,0,180),art.original("original-kenney",-11.5f,0,0,90))));
        exhibits.add(new Exhibit("Quaternius / original timber staircase (left), extracted tread (right)",
            new V(-10,-.17,-5),new V(-10,1.3,0),List.of(
                art.original("original-quaternius-stair",-8.5f,0,0,180),art.original("stair-tread",-11.5f,.75f,0,0))));
        exhibits.add(new Exhibit("Quaternius / plaster, timber floor and original roof tiles",
            new V(-14,-.17,-6),new V(-10,1.55,0),quaternius()));
        exhibits.add(new Exhibit("Kenney / flat roof, doorway and window on the donor's 2 m grid",
            new V(-13,-.17,-5.2),new V(-10,1.15,0),kenney()));
        var local=Gdx.files.local(LOWPOLY_COTTAGE);
        if(local.exists()) {
            localSpecimen=new GLBLoader().load(local);
            var model=new ModelInstance(localSpecimen.scene.model,new Matrix4().setToTranslation(-10,0,0)
                .rotate(Vector3.Y,180));
            BoundingBox box=model.calculateBoundingBox(new BoundingBox()).mul(model.transform);
            int triangles=0;
            for(var key:localSpecimen.scene.model.meshParts) triangles+=key.size/3;
            exhibits.add(new Exhibit("LowPolyMedievalVillage / source cottage inspected from the local archive",
                new V(-13,-.17,-7),new V(-10,1.3,0),List.of(new ImportedArchitecture.Draw(model,box,triangles))));
        }
    }

    private List<ImportedArchitecture.Draw> quaternius() {
        return List.of(
            art.original("quaternius-floor",-10,0,0,0),
            art.original("quaternius-doorway",-10,0,-1,180),
            art.original("original-quaternius",-11,0,0,-90),
            art.original("quaternius-wall",-9,0,0,90),
            art.original("quaternius-wall",-10,0,1,0),
            art.original("quaternius-clay",-10,3.05f,.3f,180));
    }

    private List<ImportedArchitecture.Draw> kenney() {
        return List.of(
            art.original("kenney-floor",-10,-.1f,0,0),
            art.original("kenney-doorway",-10,0,-1,90),
            art.original("original-kenney",-11,0,0,180),
            art.original("kenney-wall",-9,0,0,0),
            art.original("kenney-wall",-10,0,1,-90),
            art.original("kenney-roof",-10,2.4f,0,0));
    }

    private void highTechExhibits(BuildingStandard standard) {
        for(var category:BuildingCatalog.installed().categories()) for(var type:category.types()) {
            for(var variant:BuildingCatalog.installed().variants(type.id())) {
                if(!art.renders(variant)) continue;
                var sample=CatalogSamples.create(standard,variant);
                var visible=art.assemble(sample.plan(),sample.world(),null);
                exhibits.add(new Exhibit(type.label()+" / "+variant.finish().name(),
                    new V(0,0,0),new V(0,0,0),visible));
            }
        }
        index=-1;
    }

    int index() {return index;}
    void showBuilding() {index=-1;}

    private static final List<String> BRICK_VIEWS=List.of("estate","interior","stair","straight-mixed",
        "corner-in","corner-out","roof","solid-wall","narrow-wall","window-wall","door-wall",
        "window","door","quoin","foundation","deck","roof-slope","gable","ridge","wide-window-wall","wide-window");

    private void brickExhibits(BuildingStandard standard) {
        exhibits.add(new Exhibit("Hearth Terracotta / front porch and two full floors",
            new V(-6,1.1,-13),new V(4.4,2.4,4.2),List.of()));
        exhibits.add(new Exhibit("Hearth / window reveals, plaster and independent door",
            new V(2.4,0,2.85),new V(2.3,1.4,-.5),List.of()));
        exhibits.add(new Exhibit("Hearth / exposed timber deck and straight stair",
            new V(5.1,0,4.5),new V(5.3,2.75,8),List.of()));
        exhibits.add(new Exhibit("Hearth and Countryside / full wall, narrow wall and wooden bay",
            new V(-11.8,-.17,-9.6),new V(-9.5,1.4,-5.7),List.of()));
        exhibits.add(new Exhibit("Hearth and Countryside / concave corner viewed from the room",
            new V(-10.6,0,-4.55),new V(-8.95,1.35,-3.02),List.of()));
        exhibits.add(new Exhibit("Hearth / one stone quoin per exterior corner",
            new V(-16,-.17,-8.2),new V(-11,1.4,-5),List.of()));
        exhibits.add(new Exhibit("Hearth / timber eaves and continuous roof courses",
            new V(12.4,9,-7.2),new V(4.4,5.75,4.4),List.of()));
        sample(standard,"Solid 3 m wall",PlayCatalog.Part.WALL);
        sample(standard,"Narrow 1.5 m wall",PlayCatalog.Part.NARROW_WALL);
        sample(standard,"Wall with separate window seat",PlayCatalog.Part.WINDOW_WALL);
        sample(standard,"Wall with separate door seat",PlayCatalog.Part.DOOR_WALL);
        sample(standard,"Glazed wooden sash",PlayCatalog.Part.WINDOW);
        sample(standard,"Hinged panelled door",PlayCatalog.Part.DOOR);
        exhibits.add(new Exhibit("Alternating corner quoins",new V(0,0,-2),new V(0,1.4,0),
            List.of(art.original("hearth-corner",0,0,0,180))));
        sample(standard,"Ashlar foundation and oak deck",PlayCatalog.Part.FOUNDATION);
        sample(standard,"Deck with joists",PlayCatalog.Part.FLOOR);
        sample(standard,"Crowned ceramic tiles and eave profile",PlayCatalog.Part.SHED);
        sample(standard,"Separately installed gable infill",PlayCatalog.Part.GABLE_PANEL);
        sample(standard,"Ridge and end cap",PlayCatalog.Part.RIDGE);
        sample(standard,"Wall with 2 m glazing seat",PlayCatalog.Part.PANORAMA_WALL);
        sample(standard,"Three-bay glazing with independent wooden sash",PlayCatalog.Part.PANORAMA);
    }

    private void sample(BuildingStandard standard,String label,PlayCatalog.Part part) {
        var product=BuildingCatalog.installed().variants(part.name()).stream()
            .filter(ImportedArchitecture::brickVariant).findFirst().orElseThrow();
        var sample=CatalogSamples.create(standard,product);
        var visible=art.assemble(sample.plan(),sample.world(),null);
        exhibits.add(new Exhibit(label,new V(0,0,0),new V(0,0,0),visible));
    }

    Exhibit view(int next) {
        index=next;angle=0;
        return hasAngles()?orbit(0):exhibits.get(index);
    }
    boolean hasAngles() {return (art.isBrick() || art.isHighTech()) && isSpecimen();}
    int nextAngle() {return (angle+1)%ANGLES.size();}
    Exhibit orbit(int next) {
        angle=next;
        var exhibit=exhibits.get(index);
        if(!hasAngles()) return exhibit;
        var bounds=art.bounds(exhibit.specimens());
        Vector3 c=bounds.getCenter(new Vector3());
        double d=bounds.getDimensions(new Vector3()).len()*.85+1.6;
        boolean horizontal=bounds.getHeight()<bounds.getDepth()*.7;
        V focus=new V(c.x,c.y,c.z);
        double height=c.y-1.65+(horizontal?d*.66:.18);
        V feet=switch(next) {
            case 1->new V(c.x+d*.16,height,c.z+d);
            case 2->new V(c.x+d,height,c.z-d*.24);
            default->new V(c.x-d*.27,height,c.z-d);
        };
        return new Exhibit(exhibit.label()+" / "+ANGLES.get(next),feet,focus,exhibit.specimens());
    }
    String name() {
        return BRICK_VIEWS.get(index)+(hasAngles()?"-"+ANGLES.get(angle):"");
    }
    int next() {return (index+1)%exhibits.size();}
    int size() {return exhibits.size();}
    boolean isSpecimen() {return index>=0 && !exhibits.get(index).specimens().isEmpty();}

    void draw(Camera camera) {art.draw(camera,exhibits.get(index).specimens(),false);}
    @Override public void close() {
        if(localSpecimen!=null) localSpecimen.dispose();
    }
}
