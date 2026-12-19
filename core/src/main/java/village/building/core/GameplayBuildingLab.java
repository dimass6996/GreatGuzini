package village.building.core;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Matrix4;
import village.building.art.CountrysideBuildingArt;
import village.dev.LabHud;
import village.dev.FrameCapture;
import village.dev.FrameMetrics;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.badlogic.gdx.Input.Keys.*;
import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;
import static village.building.core.PlayCatalog.*;

public final class GameplayBuildingLab extends ApplicationAdapter {
    public enum Review { STANDARD, CATALOG_BUILD, CATALOG_RESTORE, COLLECTION_STUDY, COLLECTION_BUILD, COLLECTION_RESTORE, IMPORT_BUILD, IMPORT_RESTORE, IMPORT_LAB, IMPORT_BASELINE, BRICK_LAB, BRICK_BUILD, HIGH_TECH_LAB, HIGH_TECH_BUILD, HIGH_TECH_BASELINE, WORLD_BUILD }
    static final Ground MEADOW=(x,z)->-.164+.024*Math.sin(x*.63)*Math.cos(z*.44);
    static final Ground HILLSIDE=(x,z)->-.67+.041*Math.clamp(x,-12,9)+.013*Math.clamp(z,-12,9)+.04*Math.sin(z*.7);
    private static final Ground BRICK_MEADOW=(x,z)->-.33+.019*Math.sin(x*.43)*Math.cos(z*.44);
    private static final Color PAPER=Color.valueOf("bde3ec"), INK=Color.valueOf("3b6373");
    private static final Color GREEN=Color.valueOf("85efcb"), RED=Color.valueOf("ffaaa1");
    private static final Path SAVE=Path.of("build/gameplay-building/blueprint.json");
    private static final Path COUNTRYSIDE_SAVE=Path.of("build/countryside-building/blueprint.json");
    private static final Path HIGH_TECH_SAVE=Path.of("build/high-tech/blueprint.json");
    private static final Path BRICK_SAVE=Path.of("build/brick-collection/blueprint.json");
    private static final Path IMPORT_SAVE=Path.of("build/imported-architecture/blueprint.json");
    private static final Path GALLERY_SAVE=Path.of("build/gameplay-building/gallery.json");
    private static final int WARMUP=16,SAMPLES=60,MENU_HEIGHT=398;

    private record Choice(long revision,Part part,String variant,PlaySnaps.Snap snap,boolean occupied) {}
    private final Path capture;
    private final boolean gallery;
    private final boolean countryside;
    private final Review review;
    private WorldSite worldSite;
    private boolean worldOverlay;
    private final BuildingStandard s=BuildingStandard.load();
    final PlaySnaps snaps;
    private PlayConstruction construction;
    private PlayPlayer player;
    private PerspectiveCamera camera;
    private OrthographicCamera planCamera;
    private CoreLabRenderer renderer;
    private CountrysideBuildingArt buildingArt;
    private CatalogMenu catalogMenu;
    private ImportedArchitecture importedArt;
    private ImportedArchitecture brickImportedArt;
    private ArchitectureAssetStudy assetStudy;
    private BuildingCatalog.Variant equippedVariant;
    private ShapeRenderer shapes;
    private SpriteBatch batch;
    private BitmapFont font;
    private FrameMetrics frames;
    private final Matrix4 screen=new Matrix4();
    private Part selected=Part.FOUNDATION;
    private Group group=Group.FOUNDATIONS;
    private Dir rotation=Dir.SOUTH;
    private PlayConstruction.Preview pending;
    private List<PlaySnaps.Snap> choices=List.of();
    private Choice lastChoice;
    private PlayConstruction.Preview geometryPreview;
    private boolean slope,menu,equipped=true,awaitFocus=true,jump;
    private int cycle,elapsed,stage,debug,galleryIndex,highTechHouse;
    private Area overhead;
    private double yaw,pitch;
    private String notice="";
    private GameplayReplays replays;
    private List<String> timings=new ArrayList<>();

    public record WorldSite(java.util.function.ToDoubleBiFunction<Double,Double> height,
                            double originX,double originY,double originZ,double headingDegrees,
                            double spawnX,double spawnZ,WorldTraversal traversal) {}
    @FunctionalInterface public interface WorldTraversal {
        boolean canTraverse(double fromX,double fromZ,double toX,double toZ);
    }
    public record WorldPose(double x,double y,double z,double dx,double dy,double dz) {}

    public GameplayBuildingLab(Path capture,WorldSite site) {
        this(capture,false,false,Review.WORLD_BUILD);
        this.worldSite=java.util.Objects.requireNonNull(site);
        this.worldOverlay=true;
    }

    public WorldPose worldPose() {
        if(!worldOverlay || player==null) throw new IllegalStateException("World overlay is not initialized");
        V p=player.eye();
        double a=Math.toRadians(worldSite.headingDegrees()),c=Math.cos(a),s=Math.sin(a);
        double dx=Math.sin(yaw)*Math.cos(pitch),dy=Math.sin(pitch),dz=Math.cos(yaw)*Math.cos(pitch);
        return new WorldPose(worldSite.originX()+p.x()*c+p.z()*s,p.y()+worldSite.originY(),worldSite.originZ()-p.x()*s+p.z()*c,
            dx*c+dz*s,dy,-dx*s+dz*c);
    }

    public void advanceWorldInput() {
        if(!worldOverlay) throw new IllegalStateException("World overlay is not enabled");
        movement();refreshPreview();
    }

    public Camera worldLocalCamera() { return camera; }

    public void renderWorldOverlay() {
        if(!worldOverlay) throw new IllegalStateException("World overlay is not enabled");
        Camera view=camera;
        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);Gdx.gl.glDepthMask(true);Gdx.gl.glDepthFunc(GL20.GL_LEQUAL);
        renderer.draw(view,10000,buildingArt==null && importedArt==null && brickImportedArt==null,false);
        if(buildingArt!=null) buildingArt.draw(view);
        if(!nativeArts().isEmpty()) nativeArts().forEach(a->a.draw(view)); else doors(view);
        if(buildingArt!=null) buildingArt.drawJoinedWindows(view);
        if(equipped && !menu) {
            var previewArt=artForVariant(equippedVariant);
            if(previewArt!=null && previewArt.hasPreview()) previewArt.drawGhost(view);
            else renderer.drawPreview(view);
        }
        ModuleDiagnostics.draw(shapes,view,s,construction.plan(),construction.world(),pending,player.feet(),debug,false,choices);
        if(menu && catalogMenu!=null) catalogMenu.draw(shapes,batch,screen); else hud();
        Gdx.gl.glDepthFunc(GL20.GL_LESS);
    }

    public GameplayBuildingLab(Path capture) {this(capture,false);}
    public GameplayBuildingLab(Path capture,boolean gallery) {this(capture,gallery,false);}
    public GameplayBuildingLab(Path capture,boolean gallery,boolean countryside) {this(capture,gallery,countryside,Review.STANDARD);}
    public GameplayBuildingLab(Path capture,boolean gallery,boolean countryside,Review review) {
        this.capture=capture;this.gallery=gallery;this.countryside=countryside;this.review=review;
        this.snaps=new PlaySnaps(s,review==Review.WORLD_BUILD);
    }

    @Override public void create() {
        camera=new PerspectiveCamera(66,Gdx.graphics.getWidth(),Gdx.graphics.getHeight());
        camera.near=.04f;camera.far=88;
        planCamera=new OrthographicCamera();
        planCamera.near=.04f;planCamera.far=60;
        shapes=new ShapeRenderer();font=LabHud.font();batch=new SpriteBatch();
        renderer=new CoreLabRenderer(s,camera,true);frames=new FrameMetrics(captureSamples());
        if(countryside) {
            buildingArt=new CountrysideBuildingArt(s,camera);
            catalogMenu=new CatalogMenu(s);
        }
        if(review==Review.IMPORT_BUILD || review==Review.IMPORT_RESTORE || review==Review.IMPORT_LAB) {
            importedArt=new ImportedArchitecture(s,camera);
            catalogMenu=new CatalogMenu(s,importedArt);
        }
        if(brickMode()) {
            importedArt=new ImportedArchitecture(s,camera,true);
            buildingArt=new CountrysideBuildingArt(s,camera,false);
            catalogMenu=new CatalogMenu(s,importedArt);
        }
        if(highTechMode()) {
            importedArt=new ImportedArchitecture(s,camera,ImportedArchitecture.Pack.HIGH_TECH);
            buildingArt=new CountrysideBuildingArt(s,camera,false);
            catalogMenu=new CatalogMenu(s,importedArt);
        }
        if(review==Review.IMPORT_LAB || review==Review.BRICK_LAB || highTechMode() && review!=Review.HIGH_TECH_BUILD)
            assetStudy=new ArchitectureAssetStudy(importedArt,s);
        resize(Gdx.graphics.getWidth(),Gdx.graphics.getHeight());
        Gdx.input.setInputProcessor(new InputAdapter() {
            @Override public boolean keyDown(int key) {return keyboard(key);}
            @Override public boolean touchDown(int x,int y,int pointer,int button) {
                if(pointer!=0 || button!=Input.Buttons.LEFT) return false;
                return click(x,y);
            }
            @Override public boolean scrolled(float x,float y) {
                if(menu || choices.isEmpty() || y==0) return false;
                cycle+=y>0?1:-1;refreshPreview();return true;
            }
        });
        if(worldOverlay) {
            camera.fieldOfView=66;camera.near=.04f;camera.far=620;
            resetWorld();
        } else reset(false);
        lock(!automated() && !gallery);
        if(gallery && !automated()) gallerySample();
        if(review==Review.HIGH_TECH_LAB && !automated()) showHighTechHouse(0);
        if(assetStudy!=null && !highTechMode()) {
            var fixture=Gdx.files.classpath(brickMode()?"brick-collection/laboratory.json":"imported-architecture/laboratory.json");
            if(fixture.exists()) {
                construction=new PlayConstruction(s,site(false),BlueprintIO.decode(fixture.readString("UTF-8")),UNLIMITED);
                rebuild();
            }
            studyView(0);
        }
        if(automated()) {
            replays=new GameplayReplays(this,s,capture,review);
            replays.prepare(0);
        }
    }

    private boolean brickMode() {return review==Review.BRICK_LAB || review==Review.BRICK_BUILD;}
    private boolean highTechMode() {
        return review==Review.HIGH_TECH_LAB || review==Review.HIGH_TECH_BUILD;
    }
    private boolean layeredArt() {return importedArt!=null && importedArt.mixesCountryside();}
    private List<ImportedArchitecture> nativeArts() {
        var result=new ArrayList<ImportedArchitecture>();
        if(importedArt!=null) result.add(importedArt);
        if(brickImportedArt!=null) result.add(brickImportedArt);
        return result;
    }
    private ImportedArchitecture artForVariant(BuildingCatalog.Variant variant) {
        return nativeArts().stream().filter(a->a.renders(variant)).findFirst().orElse(null);
    }
    private boolean automated() {return capture!=null;}
    boolean countrysideArt() {return countryside;}
    void reset(boolean hillside) {
        slope=hillside;
        construction=new PlayConstruction(s,site(hillside),PlayConstruction.empty(),UNLIMITED);
        selected=Part.FOUNDATION;group=selected.group;rotation=Dir.SOUTH;
        equippedVariant=importedArt!=null?catalogMenu.variants(selected.name()).getFirst():
            catalogMenu==null?null:BuildingCatalog.installed().defaultVariant(selected.name());
        geometryPreview=null;
        menu=false;equipped=true;cycle=0;lastChoice=null;pending=null;snaps.clear();overhead=null;debug=0;
        placePlayer(new V(1.5,ground().height(1.5,-4.5),-4.5),new V(1.5,0,1.5));
        rebuild();
        notice=hillside?"Hillside plot":"Empty plot";
    }

    private Ground site(boolean hillside) {return hillside?HILLSIDE:brickMode()?BRICK_MEADOW:MEADOW;}
    private Ground worldGround() {
        if(worldSite==null) return MEADOW;
        double angle=Math.toRadians(worldSite.headingDegrees()),c=Math.cos(angle),s=Math.sin(angle);
        return (x,z)->worldSite.height().applyAsDouble(worldSite.originX()+x*c+z*s,worldSite.originZ()-x*s+z*c)-worldSite.originY();
    }
    private V localToWorld(double x,double z) {
        double angle=Math.toRadians(worldSite.headingDegrees()),c=Math.cos(angle),s=Math.sin(angle);
        return new V(worldSite.originX()+x*c+z*s,0,worldSite.originZ()-x*s+z*c);
    }
    private boolean worldTraversal(V from,V to) {
        if(worldSite==null || worldSite.traversal()==null) return true;
        V a=localToWorld(from.x(),from.z()),b=localToWorld(to.x(),to.z());
        return worldSite.traversal().canTraverse(a.x(),a.z(),b.x(),b.z());
    }
    private void resetWorld() { resetWorld(true); }
    private void resetWorld(boolean restore) {
        if(catalogMenu!=null) catalogMenu.close();
        if(importedArt!=null) importedArt.close();
        if(brickImportedArt!=null) brickImportedArt.close();
        if(buildingArt!=null) buildingArt.close();
        slope=false;
        selected=Part.FOUNDATION;group=selected.group;rotation=Dir.SOUTH;
        importedArt=new ImportedArchitecture(s,camera,ImportedArchitecture.Pack.HIGH_TECH);
        brickImportedArt=new ImportedArchitecture(s,camera,ImportedArchitecture.Pack.BRICK);
        catalogMenu=new CatalogMenu(s,nativeArts());
        buildingArt=new CountrysideBuildingArt(s,camera,false);
        Blueprint initial=PlayConstruction.empty();
        Path save=Path.of("build/world-building/R2.json");
        if(restore && Files.exists(save)) {
            BlueprintIO.Saved stored;
            try {stored=BlueprintIO.loadWithSite(save);} catch(IOException error) {throw new java.io.UncheckedIOException(error);}
            boolean supported=stored.plan().all(Piece.class).stream().allMatch(p->nativeArts().stream()
                .anyMatch(a->a.offered(BuildingCatalog.installed().variant(p.variant())))
                || BuildingCatalog.installed().variant(p.variant()).collection().id().equals("countryside"));
            if(!supported) throw new IllegalStateException("Saved R2 building uses a collection missing from the catalog");
            initial=stored.plan();
        }
        construction=new PlayConstruction(s,worldGround(),initial,UNLIMITED,true);
        equippedVariant=catalogMenu.variants(selected.name()).getFirst();
        geometryPreview=null;menu=false;equipped=true;cycle=0;lastChoice=null;pending=null;snaps.clear();overhead=null;debug=0;
        double y=worldGround().height(worldSite.spawnX(),worldSite.spawnZ());
        placePlayer(new V(worldSite.spawnX(),y,worldSite.spawnZ()),new V(worldSite.spawnX(),y,worldSite.spawnZ()+5));
        rebuild();notice=restore&&Files.exists(save)?"R2 East Bay · saved construction restored":"R2 East Bay · empty test plot";
        if(!restore) persistWorld();
    }
    private Ground ground() {return construction.world().ground();}
    PlayConstruction construction() {return construction;}
    PlayPlayer player() {return player;}
    Part selected() {return selected;}
    Dir rotation() {return rotation;}
    List<PlaySnaps.Snap> choices() {return choices;}
    PlayConstruction.Preview pending() {return pending;}
    String notice() {return notice;}

    void placePlayer(V feet,V focus) {
        player=new PlayPlayer(s,new CorePhysics(s,construction.world()),feet);
        if(worldOverlay) player.traversal(this::worldTraversal);
        lookAt(focus);
    }

    void lookAt(V focus) {
        V e=player.eye();
        yaw=Math.atan2(focus.x()-e.x(),focus.z()-e.z());
        pitch=Math.atan2(focus.y()-e.y(),Math.hypot(focus.x()-e.x(),focus.z()-e.z()));
        syncCamera();refreshPreview();
    }

    private void rebuild() {
        player.physics(new CorePhysics(s,construction.world()));
        renderer.rebuild(construction.plan(),construction.world(),buildingArt==null && importedArt==null && brickImportedArt==null);
        if(buildingArt!=null) {
            var hidden=new java.util.HashSet<String>();
            if(layeredArt()) for(Piece p:construction.plan().all(Piece.class)) {
                if(artForVariant(BuildingCatalog.installed().variant(p.variant()))==null) continue;
                hidden.addAll(p.owned());
                if(!p.mount().isEmpty()) hidden.add(p.mount());
            }
            for(WindowRun run:construction.world().windowRuns()) for(Portal portal:run.sections()) {
                hidden.add(portal.opening().id());
            }
            buildingArt.rebuild(construction.plan(),construction.world(),hidden);
        }
        if(importedArt!=null) importedArt.rebuild(construction.plan(),construction.world());
        if(brickImportedArt!=null) brickImportedArt.rebuild(construction.plan(),construction.world());
        lastChoice=null;refreshPreview();
    }

    private boolean keyboard(int key) {
        if(key==F3 && review==Review.HIGH_TECH_LAB) {
            showHighTechHouse((highTechHouse+1)%4);
            return true;
        }
        if(key==F4 && review==Review.HIGH_TECH_LAB) {studyView((assetStudy.index()+1)%assetStudy.size());return true;}
        if(key==F3 && assetStudy!=null) {studyView(assetStudy.next());return true;}
        if(key==F6 && assetStudy!=null && (brickMode() || highTechMode())) {studyAngle(assetStudy.nextAngle());return true;}
        if(key==H) {debug=(debug+1)%4;return true;}
        if(key==F2 && worldOverlay) {notice="Use H to inspect the shared-world building grid";return true;}
        if(key==F3 && gallery) {galleryIndex=(galleryIndex+1)%4;gallerySample();return true;}
        if(key==F2) {
            if(overhead!=null) {overhead=null;syncCamera();lock(!automated());return true;}
            var last=construction.plan().all(Stair.class).stream().filter(t->t.bay()!=StairBay.TECHNICAL).reduce((a,b)->b);
            if(last.isPresent()) {
                var t=last.get();inspectFromAbove(ModuleStairs.footprint(s,t.start(),t.dir(),t.bay()));
            } else notice="Place a modular stair to inspect its footprint";
            return true;
        }
        if(overhead!=null && key==ESCAPE) {overhead=null;syncCamera();lock(!automated());return true;}
        if(overhead!=null) return false;
        if(key==Q) {
            if(assetStudy!=null && assetStudy.isSpecimen()) return true;
            menu=!menu;equipped=true;
            if(menu && catalogMenu!=null) catalogMenu.open(equippedVariant);
            lock(!menu && !automated());return true;
        }
        if(key==ESCAPE) {
            if(menu) {menu=false;lock(!automated());}
            else {equipped=false;lock(worldOverlay || !automated());}
            return true;
        }
        if(menu && catalogMenu!=null) {
            var choice=catalogMenu.key(key);
            if(choice!=null) equipVariant(choice);
            return true;
        }
        if(key==R && !menu) {
            rotation=rotation.right();snaps.clear();cycle=0;refreshPreview();return true;
        }
        if(key==SPACE && !menu) {jump=true;return true;}
        if(key==X && !menu) {remove();return true;}
        if(key==P && !menu && importedArt==null) {
            var hit=snaps.aim(construction.world(),ray(),false);
            long rev=construction.plan().revision();
            notice=construction.repaintGable(hit==null?"":hit.id());
            if(rev!=construction.plan().revision()) rebuild();
            return true;
        }
        if(key==F && !menu) {interact();return true;}
        if(key==K && countryside && !menu) {
            var hit=snaps.aim(construction.world(),ray(),false);
            long rev=construction.plan().revision();
            notice=construction.toggleBands(hit==null?"":hit.id(),player.eye());
            if(rev!=construction.plan().revision()) rebuild();
            return true;
        }
        if(key==F9) {file(true);return true;}
        if(key==F10) {file(false);return true;}
        if(key==F4) {
            if(construction.plan().all(Piece.class).isEmpty()) {if(worldOverlay) resetWorld(false);else reset(!slope);}
            else notice="Save or start a new plot before changing site";
            return true;
        }
        if(key==F5 && Gdx.input.isKeyPressed(SHIFT_LEFT)) {if(worldOverlay) resetWorld(false);else reset(slope);return true;}
        if(menu && key>=NUM_1 && key<=NUM_7) {group=Group.values()[key-NUM_1];return true;}
        return false;
    }

    private void lock(boolean value) {
        if(Gdx.input.isCursorCatched()!=value) Gdx.input.setCursorCatched(value);
        awaitFocus=true;
    }

    private boolean click(int x,int y) {
        if(overhead!=null || assetStudy!=null && assetStudy.isSpecimen()) return false;
        if(menu && catalogMenu!=null) {
            var choice=catalogMenu.click(x,y);
            if(choice!=null) equipVariant(choice);
            return true;
        }
        if(menu) {
            var layout = LabHud.current();
            x = (int)(x / layout.scale());
            y = (int)(y / layout.scale());
            int left = menuLeft(layout), top = menuTop(layout);
            int row=(y-top-52)/33;
            if(y>=top+52 && x>=left+14 && x<left+184 && row<Group.values().length) {
                group=Group.values()[row];return true;
            }
            List<Part> offered=category(group);
            if(y>=top+52 && x>=left+190 && x<left+430 && row<offered.size()) {
                selected=offered.get(row);menu=false;equipped=true;cycle=0;snaps.clear();
                lock(!automated());refreshPreview();
            }
            return true;
        }
        if(!equipped || !automated() && !Gdx.input.isCursorCatched()) {equipped=true;lock(!automated());return true;}
        refreshPreview();
        if(pending!=null && construction.place(pending)) {
            notice="Placed "+selected.label;
            cycle=0;snaps.clear();rebuild();persistWorld();
        } else notice=pending==null?"No socket in reach":pending.reason();
        return true;
    }

    private void equipVariant(BuildingCatalog.Variant choice) {
        equippedVariant=choice;
        selected=Part.valueOf(choice.type().id());
        menu=false;equipped=true;cycle=0;snaps.clear();geometryPreview=null;
        lock(!automated());
        refreshPreview();
    }

    private void interact() {
        var hit=snaps.aim(construction.world(),ray(),true);
        if(hit==null || hit.distance()>3.25) {notice="Aim at a nearby door";return;}
        for(Portal p:construction.world().portals()) if(p.opening().id().equals(hit.id()) && p.opening().passage()) {
            long rev=construction.plan().revision();
            notice=construction.toggle(p,player.feet());
            if(rev!=construction.plan().revision()) {rebuild();persistWorld();}
            return;
        }
        notice="Aim at a fitted door";
    }

    private void remove() {
        var target=snaps.aim(construction.world(),ray(),true);
        if(target==null) {notice="Aim at a placed module";return;}
        var p=construction.owner(target.id());
        var run=construction.world().windowRun(target.id());
        String mount=run==null?target.id():run.span().opening().id();
        for(Piece fit:construction.plan().all(Piece.class)) if(fit.mount().equals(mount) && !mount.isEmpty()) {
            p=fit;break;
        }
        long rev=construction.plan().revision();
        notice=construction.delete(p);
        if(rev!=construction.plan().revision()) {rebuild();persistWorld();}
    }

    void file(boolean save,Path path) throws IOException {
        if(save) {
            BlueprintIO.save(path,construction.plan(),worldOverlay?"R2":slope?"hillside":"meadow");
            notice="Blueprint saved";
        } else {
            var stored=BlueprintIO.loadWithSite(path);
            boolean sloped=stored.site().equals("hillside");
            if(!nativeArts().isEmpty() && stored.plan().all(Piece.class).stream()
                .anyMatch(p -> nativeArts().stream().noneMatch(a->a.offered(BuildingCatalog.installed().variant(p.variant()))))) {
                throw new IllegalArgumentException("This lab only opens blueprints made with its imported variants");
            }
            var loaded=new PlayConstruction(s,worldOverlay?worldGround():site(sloped),stored.plan(),UNLIMITED,worldOverlay);
            construction=loaded;slope=sloped;
            placePlayer(new V(1.5,ground().height(1.5,-7.5),-7.5),new V(1.5,0,1.5));
            rebuild();
            notice="Blueprint restored";
        }
    }

    private void file(boolean save) {
        try {file(save,worldOverlay?Path.of("build/world-building/R2.json"):highTechMode()?HIGH_TECH_SAVE:brickMode()?BRICK_SAVE:importedArt!=null?IMPORT_SAVE:countryside?COUNTRYSIDE_SAVE:gallery?GALLERY_SAVE:SAVE);} catch(IOException | RuntimeException error) {notice="File: "+error.getMessage();}
    }

    private void persistWorld() {
        if(!worldOverlay) return;
        try {BlueprintIO.save(Path.of("build/world-building/R2.json"),construction.plan(),"R2");}
        catch(IOException error) {notice="Save failed: "+error.getMessage();}
    }

    private void movement() {
        if(overhead!=null || menu) return;
        boolean captured=Gdx.input.isCursorCatched();
        if(worldOverlay && !captured) {
            // Some window managers release the pointer when the catalog closes; retry here
            // so FPS look returns without needing a fullscreen toggle or another click.
            Gdx.input.setCursorCatched(true);
            captured=Gdx.input.isCursorCatched();
        }
        // FPS look uses captured relative motion, keeping the OS pointer hidden at center.
        if(captured && !awaitFocus) {
            yaw-=Gdx.input.getDeltaX()*.0028;
            pitch=Math.clamp(pitch-Gdx.input.getDeltaY()*.0028,-1.52,1.52);
            awaitFocus=false;
        } else {
            awaitFocus=!captured;
        }
        var in=Gdx.input;
        int f=(in.isKeyPressed(W)?1:0)-(in.isKeyPressed(S)?1:0);
        int r=(in.isKeyPressed(D)?1:0)-(in.isKeyPressed(A)?1:0);
        double speed=in.isKeyPressed(SHIFT_LEFT)?PlayPlayer.RUN:PlayPlayer.WALK;
        double scale=speed/Math.max(1,Math.hypot(f,r));
        player.move((Math.sin(yaw)*f-Math.cos(yaw)*r)*scale,(Math.cos(yaw)*f+Math.sin(yaw)*r)*scale,
            Gdx.graphics.getDeltaTime(),jump);
        jump=false;
        syncCamera();
    }

    void syncCamera() {
        V eye=player.eye();
        camera.position.set((float)eye.x(),(float)eye.y(),(float)eye.z());
        double cos=Math.cos(pitch);
        camera.direction.set((float)(Math.sin(yaw)*cos),(float)Math.sin(pitch),(float)(Math.cos(yaw)*cos));
        camera.up.set(0,1,0);camera.normalizeUp();camera.update();
    }

    void inspectFromAbove(Area area) {
        overhead=area;debug=3;
        float x=(float)((s.m(area.x())+s.m(area.east()))/2),z=(float)((s.m(area.z())+s.m(area.south()))/2);
        planCamera.position.set(x,(float)player.feet().y()+12,z);
        planCamera.direction.set(0,-1,0);planCamera.up.set(0,0,-1);
        resizePlanCamera(Gdx.graphics.getWidth(),Gdx.graphics.getHeight());
        lock(false);
        refreshPreview();
    }

    private void gallerySample() {
        var type=List.of(Part.STRAIGHT,Part.COMPACT,Part.TURN,Part.SWITCHBACK).get(galleryIndex);
        var sample=StairGallery.sample(s,type,Dir.SOUTH);
        diagnostics(sample.plan(),sample.bay());
    }

    void diagnostics(Blueprint plan,Area stairBay) {
        reset(false);
        construction=new PlayConstruction(s,MEADOW,plan,UNLIMITED);
        rebuild();
        inspectFromAbove(stairBay);
    }

    PlaySnaps.Ray ray() {
        return new PlaySnaps.Ray(player.eye(),new V(camera.direction.x,camera.direction.y,camera.direction.z));
    }

    void showHighTechHouse(int next) {
        var fixture=Gdx.files.classpath("high-tech/house-"+(next+1)+".json");
        if(!fixture.exists()) throw new IllegalStateException("Missing High-Tech exhibit "+(next+1));
        highTechHouse=next;
        assetStudy.showBuilding();
        construction=new PlayConstruction(s,site(false),BlueprintIO.decode(fixture.readString("UTF-8")),UNLIMITED);
        equipped=false;menu=false;
        placePlayer(new V(-4,ground().height(-4,-7.5),-7.5),new V(4.5,2,4.5));
        rebuild();
        notice=List.of("Terrace pavilion","Courtyard house","Garage residence","Material study estate").get(next);
        lock(!automated());
    }

    int studySize() {return assetStudy.size();}
    void studyView(int index) { inspect(assetStudy.view(index)); }
    void studyAngle(int index) { inspect(assetStudy.orbit(index)); }
    String studyName() {return assetStudy.name();}
    private void inspect(ArchitectureAssetStudy.Exhibit study) {
        equipped=false;menu=false;
        placePlayer(study.feet(),study.focus());
        notice=study.label();
        lock(!automated());
    }

    void refreshPreview() {
        if(construction==null || player==null) return;
        if(overhead!=null || menu || !equipped) {
            pending=null;lastChoice=null;renderer.markPreview(null,construction.plan(),construction.world());
            nativeArts().forEach(ImportedArchitecture::clearPreview);
            return;
        }
        choices=snaps.find(construction.plan(),construction.world(),selected,ray(),rotation);
        var snap=snaps.choose(choices,cycle);
        long revision=construction.plan().revision();
        // Keep the solid test in sync with motion, but keep the GPU mesh when its colour and shape do not change.
        if(geometryPreview==null || geometryPreview.part()!=selected || !java.util.Objects.equals(geometryPreview.snap(),snap)
            || geometryPreview.command()!=null && geometryPreview.command().expectedRevision()!=revision
            || lastChoice==null) geometryPreview=construction.preview(selected,snap,null,
                equippedVariant==null?"":equippedVariant.id());
        var fresh=construction.withActor(geometryPreview,player.feet());
        var next=new Choice(revision,selected,equippedVariant==null?"":equippedVariant.id(),snap,fresh.allowed());
        if(!next.equals(lastChoice)) {
            renderer.markPreview(fresh,construction.plan(),construction.world());
            if(!nativeArts().isEmpty()) {
                nativeArts().forEach(ImportedArchitecture::clearPreview);
                if(fresh.proposal()!=null && fresh.proposal().report().world()!=null) {
                    var piece=fresh.command().put().stream().filter(Piece.class::isInstance)
                        .map(Piece.class::cast).findFirst().orElse(null);
                    var target=piece==null?null:artForVariant(BuildingCatalog.installed().variant(piece.variant()));
                    if(target!=null) target.preview(fresh.proposal().candidate(),fresh.proposal().report().world(),piece.id(),fresh.allowed());
                }
            }
        }
        pending=fresh;
        lastChoice=next;
    }

    @Override public void render() {
        if(!automated()) movement();
        refreshPreview();
        frames.startFrame();
        boolean specimen=assetStudy!=null && assetStudy.isSpecimen();
        if(highTechMode() && specimen) Gdx.gl.glClearColor(.23f,.25f,.25f,1);
        else Gdx.gl.glClearColor(.69f,.83f,.90f,1);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT|GL20.GL_DEPTH_BUFFER_BIT);
        Camera view=overhead==null?camera:planCamera;
        if(!highTechMode() || !specimen) renderer.draw(view,10000,buildingArt==null && importedArt==null && brickImportedArt==null);
        if(buildingArt!=null && (assetStudy==null || !assetStudy.isSpecimen())) buildingArt.draw(view);
        if(!nativeArts().isEmpty()) {
            if(assetStudy!=null && assetStudy.isSpecimen()) assetStudy.draw(view);
            else nativeArts().forEach(a->a.draw(view));
        } else doors(view);
        if(equipped && !menu && overhead==null) {
            var previewArt=artForVariant(equippedVariant);
            if(previewArt!=null && previewArt.hasPreview()) previewArt.drawGhost(view);
            else renderer.drawPreview(view);
        }
        ModuleDiagnostics.draw(shapes,view,s,construction.plan(),construction.world(),pending,player.feet(),
            debug,overhead!=null,choices);
        if(menu && catalogMenu!=null) {
            screen.setToOrtho2D(0,0,Gdx.graphics.getWidth(),Gdx.graphics.getHeight());
            catalogMenu.draw(shapes,batch,screen);
        } else hud();
        if(automated()) {Gdx.gl.glFinish();captureFrame();}
    }

    private void doors(Camera view) {
        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glDepthMask(true);
        shapes.setProjectionMatrix(view.combined);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        for(Portal portal:construction.world().portals()) if(portal.opening().passage()) {
            if(buildingArt!=null && buildingArt.drawsFitting(portal.opening().id())) continue;
            var b=portal.leaf(portal.opening().open());
            if(b==null) continue;
            shapes.setColor(.39f,.48f,.50f,1);
            shapes.box((float)b.x0(),(float)b.y0(),(float)b.z1(),(float)(b.x1()-b.x0()),(float)(b.y1()-b.y0()),(float)(b.z1()-b.z0()));
        }
        shapes.end();
    }

    private void hud() {
        var layout = LabHud.current();
        float w = layout.width(), h = layout.height();
        float panelWidth = Math.min(w - 34, 960);
        layout.project(screen);
        batch.setProjectionMatrix(screen);
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA);
        shapes.setProjectionMatrix(screen);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(.075f,.15f,.18f,.94f);shapes.rect(18,h-58,330,40);
        shapes.rect(17,17,panelWidth,96);
        if(!menu && overhead==null) {
            shapes.setColor(equipped?Color.WHITE:Color.LIGHT_GRAY);
            shapes.rect(w*.5f-7,h*.5f-1,14,2);shapes.rect(w*.5f-1,h*.5f-7,2,14);
            if(equipped) tablet(w);
        } else if(menu) {
            float x=menuLeft(layout),y=h-menuTop(layout)-MENU_HEIGHT;
            shapes.setColor(.075f,.14f,.18f,.97f);shapes.rect(x,y,448,MENU_HEIGHT);
            shapes.setColor(.16f,.34f,.38f,1);shapes.rect(x+12,y+MENU_HEIGHT-84-group.ordinal()*33,168,32);
        }
        shapes.end();
        batch.begin();
        font.setColor(Color.WHITE);
        font.draw(batch,worldOverlay?"WORLD BUILD PLAYTEST     /     R2 EAST BAY":highTechMode()?"HIGH-TECH COLLECTION":brickMode()?"BRICK COLLECTION LAB":assetStudy!=null?"ARCHITECTURE ASSET LAB":importedArt!=null?"IMPORTED ARCHITECTURE     /     "+(slope?"HILLSIDE":"MEADOW"):
            "VILLAGE / BUILDING     "+(slope?"HILLSIDE":"MEADOW"),30,h-32);
        font.draw(batch,overhead!=null?construction.plan().id()+" / modular footprint":equipped?selected.label+"    "+rotation+"    "+notice:assetStudy!=null?notice:"Click or Q to take out the blueprint",30,99);
        String preview=pending==null?"":pending.allowed()?"Ready to place":pending.reason();
        font.setColor(pending!=null && pending.allowed()?GREEN:pending!=null&&pending.snap()!=null?RED:Color.LIGHT_GRAY);
        if(!menu && equipped) font.draw(batch,equippedVariant==null || overhead!=null ? preview
            : equippedVariant.finish().name()+"  ·  "+preview,30,78);
        font.setColor(Color.WHITE);
        font.draw(batch,overhead!=null?(gallery?"H grid / diagnostics  |  F2 first person  |  F3 next stair":
            "H grid / diagnostics  |  F2 or Esc return to first person"):
            review==Review.HIGH_TECH_LAB?"WASD walk   |   F3 next house   |   F4 next piece   |   F6 orbit   |   F door":
            assetStudy!=null?(brickMode()?"WASD walk   |   F3 next exhibit   |   F6 orbit piece   |   F door":
                "WASD walk   |   F3 next exhibit   |   F door"):
            worldOverlay?"WASD walk  |  Shift run  |  Space jump  |  Q catalog  |  LMB build  |  R rotate  |  Wheel socket  |  X remove  |  F door  |  F9/F10 save/load  |  F11 fullscreen  |  H debug  |  Shift+F5 reset":
            importedArt!=null?"WASD move  |  Q catalog  |  LMB build  |  R rotate  |  Wheel socket  |  F use  |  F9 save  |  F10 load":
                "WASD move | Space jump | Q menu | LMB build | R rotate | Wheel socket | F use | P panel finish | H grid | F2 top",30,54,panelWidth-26,com.badlogic.gdx.utils.Align.left,true);
        if(menu) menuLabels(layout);
        batch.end();
    }

    private void tablet(float w) {
        float x=w-270,y=12;
        shapes.setColor(Color.valueOf("436476"));
        shapes.triangle(x-25,y-14,x,y+152,w-8,y+137);
        shapes.triangle(x-25,y-14,w-8,y+137,w-8,y-14);
        shapes.setColor(PAPER);
        shapes.triangle(x-13,y-8,x+10,y+143,w-21,y+129);
        shapes.triangle(x-13,y-8,w-21,y+129,w-21,y-8);
        shapes.setColor(INK);
        for(int i=0;i<5;i++) {
            shapes.rect(x+21,y+27+i*18,192,1.3f);
            shapes.rect(x+38+i*39,y+24,1.3f,98);
        }
        shapes.setColor(Color.valueOf("ba967b"));
        shapes.circle(w-30,20,19,18);
    }

    private static int menuLeft(LabHud layout) {return (int)((layout.width()-448)/2);}
    private static int menuTop(LabHud layout) {return (int)((layout.height()-MENU_HEIGHT)/2);}
    private static List<Part> category(Group g) {return java.util.Arrays.stream(Part.values()).filter(p->p.group==g).toList();}
    private void menuLabels(LabHud layout) {
        float x=menuLeft(layout),y=layout.height()-menuTop(layout);
        font.draw(batch,"Building blueprint",x+14,y-16);
        for(Group g:Group.values()) font.draw(batch,(g.ordinal()+1)+"   "+g.name(),x+23,y-62-g.ordinal()*33);
        List<Part> items=category(group);
        for(int i=0;i<items.size();i++) font.draw(batch,items.get(i).label,x+202,y-62-i*33);
    }
    void selectByInput(Part part) {
        if(catalogMenu!=null) {
            String finish=equippedVariant==null?"honey":equippedVariant.finish().id();
            selectByInput(part,finish);
            return;
        }
        if(selected==part && !menu) return;
        var input=Gdx.input.getInputProcessor();
        if(!menu) input.keyDown(Q);
        input.keyDown(NUM_1+part.group.ordinal());
        int item=category(part.group).indexOf(part);
        var layout = LabHud.current();
        input.touchDown(Math.round((menuLeft(layout)+225)*layout.scale()),
            Math.round((menuTop(layout)+62+33*item)*layout.scale()),0,Input.Buttons.LEFT);
        if(selected!=part || menu) throw new IllegalStateException("Build menu did not equip "+part);
    }
    void selectByInput(Part part,String finish) {
        var catalog=BuildingCatalog.installed();
        var offers=catalogMenu.variants(part.name());
        var chosen=offers.stream().filter(v -> v.finish().id().equals(finish)).findFirst()
            .orElseGet(() -> importedArt!=null?offers.getFirst():catalog.defaultVariant(part.name()));
        if(chosen.equals(equippedVariant) && !menu) return;
        focusCatalogProduct(chosen);
        var input=Gdx.input.getInputProcessor();
        input.touchDown(catalogMenu.variantX(chosen),catalogMenu.variantY(chosen),0,Input.Buttons.LEFT);
        if(!chosen.equals(equippedVariant) || menu) throw new IllegalStateException("Catalog did not equip "+chosen.id());
    }

    void focusCatalogProduct(Part part,String finish) {
        focusCatalogProduct(catalogMenu.variants(part.name()).stream()
            .filter(variant->variant.finish().id().equals(finish)).findFirst().orElseThrow());
    }

    private void focusCatalogProduct(BuildingCatalog.Variant chosen) {
        focusCatalogType(chosen.type());
        var input=Gdx.input.getInputProcessor();
        for(int remaining=8;remaining>0 && !catalogMenu.isOnPage(chosen);remaining--)
            input.touchDown(catalogMenu.nextPageX(),catalogMenu.nextPageY(),0,Input.Buttons.LEFT);
    }

    void verifyCatalogThumbnails() { catalogMenu.verifyThumbnails(); }

    void focusCatalogType(BuildingCatalog.StructuralType type) {
        var input=Gdx.input.getInputProcessor();
        if(!menu) input.keyDown(Q);
        input.touchDown(catalogMenu.categoryX(),catalogMenu.categoryY(type),0,Input.Buttons.LEFT);
        input.touchDown(catalogMenu.typeX(),catalogMenu.typeY(type),0,Input.Buttons.LEFT);
    }

    void nextView() {elapsed=0;frames.reset();}
    private int captureSamples() {return review==Review.HIGH_TECH_LAB?12:SAMPLES;}
    private int captureWarmup() {return review==Review.HIGH_TECH_LAB?4:WARMUP;}

    private void captureFrame() {
        if(elapsed++<captureWarmup() || !frames.addFrame(Gdx.graphics.getDeltaTime()*1000.0)) return;
        FrameCapture.save(capture.resolve(replays.name()+".png"));
        var m=frames.summary();
        timings.add(String.format(Locale.ROOT,"%s,%d,%.2f,%.3f,%.3f,%d,%d,%d,%d,%d",replays.name(),
            construction.plan().all(Piece.class).size(),1000/m.meanMs(),m.meanMs(),m.p95Ms(),m.minimumDraws(),m.maximumDraws(),
            importedArt!=null?importedArt.visibleTriangles()+(layeredArt() && (assetStudy==null || !assetStudy.isSpecimen())?buildingArt.triangles():0):
                buildingArt==null?renderer.triangles():buildingArt.triangles(),
            importedArt!=null?importedArt.visibleModels():buildingArt==null?renderer.visible():buildingArt.visibleChunks(),
            importedArt!=null?importedArt.meshBytes()+(layeredArt()?buildingArt.vertexBytes():0):
                buildingArt==null?renderer.vertexBytes():buildingArt.vertexBytes()));
        if(replays.prepare(++stage)) {nextView();return;}
        try {
            var rows=new ArrayList<String>();
            rows.add("view,pieces,fps,mean_ms,p95_ms,min_draws,max_draws,construction_triangles,visible_chunks,vertex_bytes");
            rows.addAll(timings);Files.write(capture.resolve((review==Review.CATALOG_RESTORE || review==Review.COLLECTION_RESTORE || review==Review.IMPORT_RESTORE)?"restore-metrics.csv":"metrics.csv"),rows);
            Files.writeString(capture.resolve("hardware.txt"),
                Gdx.gl.glGetString(GL20.GL_RENDERER)+"\n"+Gdx.gl.glGetString(GL20.GL_VERSION)+"\n"
                    +Gdx.graphics.getBackBufferWidth()+" x "+Gdx.graphics.getBackBufferHeight()+". "+captureWarmup()+" warmup, "+captureSamples()+" timed frames per view; glFinish, VSync off.\n");
        } catch(IOException e) {throw new java.io.UncheckedIOException(e);}
        Gdx.app.exit();
    }

    @Override public void resize(int width,int height) {
        camera.viewportWidth=width;camera.viewportHeight=height;camera.update();
        if(overhead!=null) resizePlanCamera(width,height);
        if(catalogMenu!=null) catalogMenu.resize(width,height);
        screen.setToOrtho2D(0,0,width,height);batch.setProjectionMatrix(screen);
    }
    private void resizePlanCamera(int width,int height) {
        float size=(float)s.m(Math.max(overhead.w(),overhead.d()))+3.5f;
        planCamera.viewportHeight=Math.max(7.5f,size);
        planCamera.viewportWidth=planCamera.viewportHeight*width/Math.max(1,height);
        planCamera.update();
    }
    @Override public void dispose() {
        lock(false);frames.close();renderer.close();shapes.dispose();font.dispose();batch.dispose();
        if(buildingArt!=null) buildingArt.close();
        if(catalogMenu!=null) catalogMenu.close();
        if(assetStudy!=null) assetStudy.close();
        if(importedArt!=null) importedArt.close();
        if(brickImportedArt!=null) brickImportedArt.close();
    }
}
