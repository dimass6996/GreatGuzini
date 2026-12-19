package village.building.core;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.ModelBatch;
import com.badlogic.gdx.graphics.g3d.ModelCache;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.Renderable;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.attributes.BlendingAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.DepthTestAttribute;
import com.badlogic.gdx.graphics.g3d.model.Node;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.Array;
import net.mgsx.gltf.loaders.glb.GLBLoader;
import net.mgsx.gltf.scene3d.scene.SceneAsset;
import net.mgsx.gltf.scene3d.shaders.PBRShaderProvider;
import village.render.Daylight;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;

/** Experimental visual adapter. The nodes own no placement or collision rules. */
final class ImportedArchitecture implements AutoCloseable {
    static final String COLLECTION="imported-town";
    static final String BRICK_COLLECTION="brick-collection";
    private static final String KIT="imported-architecture/kit.glb";
    private static final String BRICK_KIT="brick-collection/kit.glb";
    enum Pack { TOWN, BRICK, HIGH_TECH }
    private final boolean brick, highTech;
    private final BuildingStandard standard;
    private final SceneAsset kit;
    private final Daylight light;
    private final ModelBatch ghostBatch=new ModelBatch();
    private final ModelBatch specimenBatch=new ModelBatch(PBRShaderProvider.createDefault(0));
    private final Map<String,Mesh> meshes=new LinkedHashMap<>();
    private final Map<WindowWallMesh.Cut,Model> windowWalls=new LinkedHashMap<>();
    private Map<Mount,Draw> previous=Map.of();
    private Map<Mount,Draw> rebuilding;
    private List<Draw> installed=List.of(), ghost=List.of();
    private final Map<Cell,GroupMesh> groups=new LinkedHashMap<>();
    private long bufferBytes;
    private int visibleTriangles, visibleModels;

    private record Mount(String id,Matrix4 at) {
        @Override public boolean equals(Object other) {
            return other instanceof Mount m && id.equals(m.id) && Arrays.equals(at.val,m.at.val);
        }
        @Override public int hashCode() { return 31*id.hashCode()+Arrays.hashCode(at.val); }
    }
    private record Mesh(BoundingBox bounds,int triangles) {}
    record Draw(ModelInstance model,BoundingBox bounds,int triangles) {}

    private record Cell(int x,int y,int z) {}
    private record GroupMesh(List<Draw> source,ModelCache model,BoundingBox bounds,int triangles,long bytes) {}

    static boolean supports(BuildingCatalog.Variant variant) {
        return variant!=null && variant.collection().id().equals(COLLECTION);
    }

    static boolean brickVariant(BuildingCatalog.Variant variant) {
        return variant!=null && variant.collection().id().equals(BRICK_COLLECTION);
    }

    static boolean highTechVariant(BuildingCatalog.Variant variant) {
        return variant!=null && variant.collection().id().equals("high-tech");
    }

    boolean renders(BuildingCatalog.Variant variant) {
        return highTech?highTechVariant(variant):brick?brickVariant(variant):supports(variant);
    }
    boolean isHighTech() { return highTech; }
    boolean mixesCountryside() { return brick || highTech; }
    boolean isBrick() { return brick; }
    boolean offered(BuildingCatalog.Variant variant) {
        return renders(variant) || mixesCountryside() && variant!=null && variant.collection().id().equals("countryside");
    }

    ImportedArchitecture(BuildingStandard standard,Camera camera) { this(standard,camera,false); }

    ImportedArchitecture(BuildingStandard standard,Camera camera,boolean brick) {
        this(standard,camera,brick?Pack.BRICK:Pack.TOWN);
    }

    ImportedArchitecture(BuildingStandard standard,Camera camera,Pack pack) {
        this.standard=standard;
        brick=pack==Pack.BRICK;
        highTech=pack==Pack.HIGH_TECH;
        kit=new GLBLoader().load(Gdx.files.classpath(highTech?"high-tech/kit.glb":brick?BRICK_KIT:KIT));
        light=new Daylight(camera,1024,23);
        light.sun().setCenter(mixesCountryside()?5:4,mixesCountryside()?2:1,mixesCountryside()?5:4);
        light.sun().set(Color.valueOf("ffead0"),.44f,-.79f,.50f);
        light.sun().intensity=1.70f;
        light.sun().updateColor();
        for(Node node:kit.scene.model.nodes) {
            var model=new ModelInstance(kit.scene.model,node.id);
            meshes.put(node.id,new Mesh(model.calculateBoundingBox(new BoundingBox()),triangles(node)));
        }
    }

    private static int triangles(Node node) {
        int count=0;
        for(var part:node.parts) count+=part.meshPart.size/3;
        for(var child:node.getChildren()) count+=triangles(child);
        return count;
    }

    Draw instance(String key,Matrix4 at) {
        if(rebuilding==null) return makeInstance(key,at);
        var mount=new Mount(key,at);
        var old=previous.get(mount);
        if(old!=null) {
            rebuilding.put(mount,old);
            return old;
        }
        return rebuilding.computeIfAbsent(mount,k->makeInstance(k.id(),k.at()));
    }

    private Draw makeInstance(String key,Matrix4 at) {
        Mesh mesh=meshes.get(key);
        if(mesh==null) throw new IllegalStateException("Unknown imported architecture node "+key);
        var model=new ModelInstance(kit.scene.model,at,key);
        return new Draw(model,new BoundingBox(mesh.bounds()).mul(at),mesh.triangles());
    }

    Draw original(String node,float x,float y,float z,float heading) {
        return instance(node,transform(x,y,z,heading));
    }

    void rebuild(Blueprint plan,World world) {
        rebuilding=new LinkedHashMap<>();
        try {
            installed=assemble(plan,world,null);
            if(mixesCountryside()) combineSmallMeshes();
            previous=rebuilding;
        } finally { rebuilding=null; }
    }
    private static boolean transparent(ModelInstance model) {
        for(Material m:model.materials) if(m.has(BlendingAttribute.Type)) return true;
        return false;
    }

    private void combineSmallMeshes() {
        var partitions=new LinkedHashMap<Cell,List<Draw>>();
        var singles=new ArrayList<Draw>();
        for(Draw p:installed) {
            if(p.triangles()>2000 || transparent(p.model())) {
                singles.add(p);
                continue;
            }
            Vector3 center=p.bounds().getCenter(new Vector3());
            Cell cell=new Cell((int)Math.floor(center.x/6),(int)Math.floor(center.y/3),(int)Math.floor(center.z/6));
            partitions.computeIfAbsent(cell,k->new ArrayList<>()).add(p);
        }
        groups.entrySet().removeIf(entry->{
            if(partitions.containsKey(entry.getKey()) && partitions.get(entry.getKey()).size()>1) return false;
            entry.getValue().model().dispose();return true;
        });
        partitions.forEach((cell,items)->{
            if(items.size()==1) {
                singles.add(items.getFirst());return;
            }
            var previousGroup=groups.get(cell);
            if(previousGroup!=null && previousGroup.source().equals(items)) return;
            if(previousGroup!=null) previousGroup.model().dispose();
            var model=new ModelCache(new ModelCache.Sorter(),new ModelCache.TightMeshPool());
            model.begin();
            for(Draw item:items) model.add(item.model());
            model.end();
            var parts=new Array<Renderable>();
            model.getRenderables(parts,null);
            var uniqueMeshes=new java.util.HashSet<com.badlogic.gdx.graphics.Mesh>();
            long bytes=0;
            for(Renderable part:parts) if(uniqueMeshes.add(part.meshPart.mesh)) {
                var m=part.meshPart.mesh;
                bytes+=(long)m.getVertexSize()*m.getNumVertices()+2L*m.getNumIndices();
            }
            groups.put(cell,new GroupMesh(List.copyOf(items),model,bounds(items),
                items.stream().mapToInt(Draw::triangles).sum(),bytes));
        });
        installed=List.copyOf(singles);
        bufferBytes=groups.values().stream().mapToLong(GroupMesh::bytes).sum();
    }

    List<Draw> assemble(Blueprint plan,World world,String onlyPiece) {
        var draw=new ArrayList<Draw>();
        Map<String,Portal> portals=new LinkedHashMap<>();
        Map<Wall,String> walls=new LinkedHashMap<>();
        for(Portal p:world.portals()) portals.put(p.opening().id(),p);
        var joinedWalls=new LinkedHashMap<String,Portal>();
        for(WindowRun run:world.windowRuns()) for(Portal portal:run.sections()) joinedWalls.put(portal.wall().id(),portal);
        var roofEdges=highTech?HighTechRoofEdges.from(standard,plan,world):Map.<String,List<HighTechRoofEdges.EdgeRun>>of();
        for(Piece piece:plan.all(Piece.class)) {
            if(onlyPiece!=null && !onlyPiece.equals(piece.id())) continue;
            var product=BuildingCatalog.installed().variant(piece.variant());
            if(!renders(product)) {
                if(mixesCountryside() && onlyPiece==null) for(String owned:piece.owned()) {
                    if(plan.elements().get(owned) instanceof Wall wall) walls.put(wall,"other");
                }
                continue;
            }
            var nodes=product.models();
            for(String id:piece.owned()) switch(plan.elements().get(id)) {
                case Wall wall -> {
                    Portal section=joinedWalls.get(id);
                    if(section!=null && mixesCountryside()) joinedWall(draw,plan,world,section,product);
                    else wall(draw,plan,world,wall,nodes.getFirst());
                    walls.put(wall,product.finish().id());
                }
                case Deck deck -> deck(draw,world,plan,deck,nodes.getFirst());
                case Foundation footing -> foundation(draw,plan,world,footing,nodes.get(1));
                case Roof roof -> {
                    if(highTech) flatRoof(draw,plan,world,roof,nodes,roofEdges.getOrDefault(id,List.of()));
                    else roof(draw,plan,world,roof,nodes);
                }
                case Column column -> add(draw,nodes.getFirst(),standard.m(column.at().x()),
                    level(plan,column.level()),standard.m(column.at().z()),0,1,column.height(standard),1);
                case Rail rail -> rail(draw,plan,rail,nodes.getFirst());
                case Stair stair -> stairs(draw,world,stair,nodes);
                case GablePanel panel -> gable(draw,plan,world,panel,nodes);
                case Access access -> access(draw,world,access,nodes.getFirst());
                case null, default -> {}
            }
            var portal=portals.get(piece.mount());
            if(portal!=null && !joinedWalls.containsKey(portal.wall().id())) fitting(draw,world,portal,nodes.getFirst());
        }
        if(onlyPiece==null && (!highTech || meshes.containsKey("graphite-corner"))) corners(draw,plan,world,walls);
        return List.copyOf(draw);
    }

    private void corners(List<Draw> draw,Blueprint plan,World world,Map<Wall,String> walls) {
        var list=new ArrayList<>(walls.keySet());
        for(int i=0;i<list.size();i++) for(int j=i+1;j<list.size();j++) {
            Wall a=list.get(i),b=list.get(j);
            if(!a.exterior() || !b.exterior() || a.level()!=b.level() || a.edge().alongX()==b.edge().alongX()) continue;
            Grid q=a.edge().alongX()?new Grid(b.edge().a().x(),a.edge().a().z()):new Grid(a.edge().a().x(),b.edge().a().z());
            if(!end(a.edge(),q) || !end(b.edge(),q)) continue;
            double low=Math.max(a.base(),b.base()),high=Math.min(a.top(standard),b.top(standard));
            if(high-low<.001) continue;
            if(highTech) {
                if(walls.get(a).equals("other") && walls.get(b).equals("other")) continue;
                var floor=world.floors().getOrDefault(a.level(),Map.of());
                long occupied=List.of(q,q.add(-1,0),q.add(0,-1),q.add(-1,-1)).stream().filter(floor::containsKey).count();
                if(occupied!=1) continue;
                Dir front=outside(world,a.edge().alongX()?a:b), side=outside(world,a.edge().alongX()?b:a);
                add(draw,"graphite-corner",standard.m(q.x()),level(plan,a.level())+low,standard.m(q.z()),
                    yaw(front),-front.z*side.x,high-low,1);
                continue;
            }
            if(brick) {
                if(!walls.get(a).equals("hearth") && !walls.get(b).equals("hearth")) continue;
                var floor=world.floors().getOrDefault(a.level(),Map.of());
                long occupied=List.of(q,q.add(-1,0),q.add(0,-1),q.add(-1,-1)).stream().filter(floor::containsKey).count();
                if(occupied!=1) continue;
                Dir front=outside(world,a.edge().alongX()?a:b), side=outside(world,a.edge().alongX()?b:a);
                add(draw,"hearth-corner",standard.m(q.x()),level(plan,a.level())+low,standard.m(q.z()),
                    yaw(front),-front.z*side.x,(high-low)/standard.clear(),1);
                continue;
            }
            boolean masonry=walls.get(a).equals("brick") && walls.get(b).equals("brick");
            Dir dir=outside(world,a.edge().alongX()?a:b);
            // Keep the cap entirely inside the junction volume already owned by Core.
            add(draw,masonry?"corner-stone":"corner-wood",standard.m(q.x()),
                level(plan,a.level())+low,standard.m(q.z()),yaw(dir),.985,high-low,.985);
        }
    }

    private static boolean end(Edge edge,Grid q) { return edge.a().equals(q) || edge.b().equals(q); }

    private void wall(List<Draw> draw,Blueprint plan,World world,Wall wall,String mesh) {
        Edge edge=wall.edge();
        Dir front=outside(world,wall);
        double x=middle(edge.a().x(),edge.b().x()), z=middle(edge.a().z(),edge.b().z());
        boolean shortModel=mesh.endsWith("half_wall") || mesh.endsWith("small_wall");
        add(draw,mesh,x,level(plan,wall.level())+wall.base(),z,yaw(front),1,
            wall.height(standard)/(shortModel?1.5:standard.clear()),wall.exterior()?1:1d/3);
    }

    private void joinedWall(List<Draw> draw,Blueprint plan,World world,Portal section,BuildingCatalog.Variant product) {
        Wall wall=section.wall();
        Edge edge=wall.edge();
        Dir front=outside(world,wall);
        double x=middle(edge.a().x(),edge.b().x()),z=middle(edge.a().z(),edge.b().z());
        double center=section.alongX()?x:z;
        boolean forward=front==Dir.SOUTH || front==Dir.WEST;
        double left=forward?section.start()-center:center-section.end();
        double right=forward?section.end()-center:center-section.start();
        double base=level(plan,wall.level())+wall.base();
        double scale=wall.height(standard)/standard.clear();
        String source=(brick?"hearth":product.finish().id())+"-wall";
        var cut=new WindowWallMesh.Cut(source,(int)Math.round(left*1000),(int)Math.round((section.bottom()-base)/scale*1000),
            (int)Math.round(right*1000),(int)Math.round((section.top()-base)/scale*1000));
        Model model=windowWalls.computeIfAbsent(cut,key->WindowWallMesh.build(kit.scene.model.getNode(source),key,
            (float)standard.m(edge.length())*.5f,(float)standard.halfWall(true)));
        var at=transform(x,base,z,yaw(front)).scale(1,(float)scale,wall.exterior()?1:1f/3);
        var instance=new ModelInstance(model,at);
        int triangleCount=0;
        for(var part:model.meshParts) triangleCount+=part.size/3;
        draw.add(new Draw(instance,instance.calculateBoundingBox(new BoundingBox()).mul(at),triangleCount));
    }

    private Dir outside(World world,Wall wall) {
        var edge=wall.edge();
        Grid sample=edge.at(edge.length()/2);
        var floor=world.floors().getOrDefault(wall.level(),Map.of());
        boolean positive=floor.containsKey(sample);
        return edge.alongX()?(positive?Dir.NORTH:Dir.SOUTH):(positive?Dir.WEST:Dir.EAST);
    }

    private void fitting(List<Draw> draw,World world,Portal portal,String mesh) {
        if(highTech && portal.opening().motion()==Motion.LIFT) {
            if(portal.opening().open()) return;
            V p=portal.point((portal.start()+portal.end())*.5,portal.bottom(),0);
            add(draw,mesh,p.x(),p.y(),p.z(),yaw(outside(world,portal.wall())),1,1,1);
        } else if(portal.opening().passage()) {
            double sign=portal.opening().inward();
            double at=portal.start()+.016;
            float rotation=portal.alongX()?0:-90;
            V p=portal.point(at,portal.bottom(),0);
            if(portal.opening().open()) rotation+=portal.alongX()?-90*sign:90*sign;
            add(draw,mesh,p.x(),p.y(),p.z(),rotation,1,1,1);
        } else {
            V p=portal.point((portal.start()+portal.end())*.5,portal.bottom(),0);
            float rotation=mixesCountryside()?yaw(outside(world,portal.wall())):(portal.alongX()?0:90);
            add(draw,mesh,p.x(),p.y(),p.z(),rotation,1,1,1);
        }
    }

    private void deck(List<Draw> draw,World world,Blueprint plan,Deck deck,String mesh) {
        for(Body body:world.bodies()) {
            if(body.function()!=Function.SLAB || !body.id().equals(deck.id())) continue;
            Box b=body.box();
            tiled(draw,mesh,b.x0(),b.z0(),b.x1(),b.z1(),b.y1(),1);
        }
        if(brick && deck.level()>0 && deck.offsetMm()==0) stringcourse(draw,world,plan,deck);
    }

    private void stringcourse(List<Draw> draw,World world,Blueprint plan,Deck deck) {
        Area a=deck.area();
        var upper=world.floors().getOrDefault(deck.level(),Map.of());
        double y=level(plan,deck.level())-BuildingStandard.mm(standard.slabMm());
        for(Wall w:plan.all(Wall.class)) {
            if(w.level()!=deck.level()-1 || !w.exterior()) continue;
            Edge e=w.edge();
            Dir dir=outside(world,w);
            boolean across=e.alongX();
            int axis=across?e.a().z():e.a().x();
            int lo=across?a.x():a.z(),hi=across?a.east():a.south();
            if(axis!=(across?(dir==Dir.NORTH?a.z():a.south()):(dir==Dir.WEST?a.x():a.east()))) continue;
            int first=Math.max(lo,across?e.a().x():e.a().z()),last=Math.min(hi,across?e.b().x():e.b().z());
            for(int t=first;t<last;t++) {
                Grid out=across?new Grid(t,axis+Math.min(0,dir.z)):new Grid(axis+Math.min(0,dir.x),t);
                if(upper.containsKey(out) || !deck.equals(upper.get(out.add(-dir.x,-dir.z)))) continue;
                double u=middle(t,t+1),at=standard.m(axis)+standard.halfWall(true)*(across?dir.z:dir.x);
                add(draw,"hearth-stringcourse",across?u:at,y,across?at:u,yaw(dir),standard.m(1),1,1);
            }
        }
    }

    private void foundation(List<Draw> draw,Blueprint plan,World world,Foundation footing,String mesh) {
        double top=level(plan,0)-BuildingStandard.mm(standard.slabMm())+.018;
        double x=standard.m(footing.area().x()), z=standard.m(footing.area().z());
        double X=standard.m(footing.area().east()), Z=standard.m(footing.area().south());
        double bottom=world.bodies().stream().filter(b->b.id().equals(footing.id())).mapToDouble(b->b.box().y0()).min().orElse(top);
        if(bottom<top-.03) tiled(draw,mesh,x,z,X,Z,top,top-bottom);
    }

    private void tiled(List<Draw> draw,String mesh,double x,double z,double X,double Z,double y,double sizeY) {
        int nx=Math.max(1,(int)Math.round((X-x)/1.5)), nz=Math.max(1,(int)Math.round((Z-z)/1.5));
        double w=(X-x)/nx, d=(Z-z)/nz;
        for(int i=0;i<nx;i++) for(int j=0;j<nz;j++)
            add(draw,mesh,x+(i+.5)*w,y,z+(j+.5)*d,0,w,sizeY,d);
    }

    private void flatRoof(List<Draw> draw,Blueprint plan,World world,Roof roof,List<String> models,
                          List<HighTechRoofEdges.EdgeRun> edges) {
        for(Plane p:world.planes()) {
            if(!p.id().equals(roof.id())) continue;
            for(var b:BrickRoofJunction.visible(standard,plan,roof,p))
                add(draw,models.getFirst(),(b.x0()+b.x1())*.5,p.base()+p.thickness(),(b.z0()+b.z1())*.5,0,
                    b.x1()-b.x0(),p.thickness()/.18,b.z1()-b.z0());
        }
        for(var e:edges) {
            double mid=(e.start()+e.end())*.5;
            boolean horizontal=e.normal().x==0;
            add(draw,models.get(1),horizontal?mid:e.axis(),e.top(),horizontal?e.axis():mid,
                yaw(e.normal()),e.end()-e.start(),1,1);
        }
    }

    private void access(List<Draw> draw,World world,Access access,String mesh) {
        for(Body body:world.bodies()) {
            if(!body.id().equals(access.id()) || body.function()!=Function.ACCESS) continue;
            Box b=body.box();
            add(draw,mesh,(b.x0()+b.x1())*.5,b.y1(),(b.z0()+b.z1())*.5,0,
                b.x1()-b.x0(),b.y1()-b.y0(),b.z1()-b.z0());
        }
        for(Plane p:world.planes()) {
            if(!p.id().equals(access.id()) || !p.ramp()) continue;
            double x=(p.x0()+p.x1())*.5, z=(p.z0()+p.z1())*.5;
            var at=transform(x,p.bottom(x,z)+p.thickness(),z,0).scale((float)(p.x1()-p.x0()),(float)p.thickness(),
                (float)(p.z1()-p.z0()));
            at.val[Matrix4.M10]=(float)(p.rise()*p.axis().x);
            at.val[Matrix4.M12]=(float)(p.rise()*p.axis().z);
            draw.add(instance(mesh,at));
        }
    }

    private void roof(List<Draw> draw,Blueprint plan,World world,Roof roof,List<String> models) {
        var surface=world.planes().stream().filter(p->p.id().equals(roof.id())).findFirst().orElse(null);
        if(surface==null) return;
        if(!brick) {
            roofRegion(draw,roof,surface,models);
            return;
        }
        for(var part:BrickRoofJunction.visible(standard,plan,roof,surface)) {
            var clipped=new Plane(surface.id(),part.x0(),part.z0(),part.x1(),part.z1(),surface.base(),
                surface.thickness(),surface.axis(),surface.rise(),surface.form(),false,surface.runStart(),surface.runEnd());
            roofRegion(draw,roof,clipped,models);
        }
    }

    private void roofRegion(List<Draw> draw,Roof roof,Plane surface,List<String> models) {
        double cx=(surface.x0()+surface.x1())*.5, cz=(surface.z0()+surface.z1())*.5;
        double w=surface.x1()-surface.x0(), d=surface.z1()-surface.z0();
        if(roof.form()==RoofForm.FLAT) {
            tiled(draw,models.getFirst(),surface.x0(),surface.z0(),surface.x1(),surface.z1(),surface.base()+.18,.72);
            return;
        }
        boolean alongX=surface.axis().x!=0;
        double low=alongX?surface.x0():surface.z0(), high=alongX?surface.x1():surface.z1();
        double ridge=(surface.runStart()+surface.runEnd())*.5;
        if(brick) {
            fascia(draw,roof,surface,models.get(2));
            if(roof.form()==RoofForm.GABLE && roof.liftMm()==0
                && low<=surface.runStart() && high>=surface.runEnd()) {
                if(alongX) {
                    if(surface.z0()<standard.m(roof.area().z())-.01) truss(draw,cx,surface.z0()+.145,surface,0);
                    if(surface.z1()>standard.m(roof.area().south())+.01) truss(draw,cx,surface.z1()-.145,surface,0);
                } else {
                    if(surface.x0()<standard.m(roof.area().x())-.01) truss(draw,surface.x0()+.145,cz,surface,90);
                    if(surface.x1()>standard.m(roof.area().east())+.01) truss(draw,surface.x1()-.145,cz,surface,90);
                }
            }
        }
        if(roof.form()==RoofForm.GABLE) {
            if(!brick) {
                liner(draw,surface,low,ridge,cx,cz,alongX?d:w);
                liner(draw,surface,ridge,high,cx,cz,alongX?d:w);
            }
            roofPatches(draw,models.getFirst(),surface,low,Math.min(ridge,high),cx,cz,alongX?w:d,alongX?d:w);
            roofPatches(draw,models.getFirst(),surface,Math.max(ridge,low),high,cx,cz,alongX?w:d,alongX?d:w);
            if(ridge<low || ridge>=high) return;
            double across=alongX?d:w;
            int count=Math.max(1,(int)Math.round(across));
            for(int i=0;i<count;i++) {
                double offset=across*((i+.5)/count-.5);
                add(draw,models.get(1),alongX?ridge:cx+offset,surface.base()+surface.rise()+.14,
                    alongX?cz+offset:ridge,alongX?90:0,across/count,1,1);
            }
        } else {
            if(!brick) liner(draw,surface,low,high,cx,cz,alongX?d:w);
            roofPatches(draw,models.getFirst(),surface,low,high,cx,cz,alongX?w:d,alongX?d:w);
        }
    }

    private void truss(List<Draw> draw,double x,double z,Plane surface,float rotation) {
        add(draw,"hearth-truss",x,surface.base()+.012,z,rotation,surface.runEnd()-surface.runStart(),surface.rise(),1);
    }

    private void fascia(List<Draw> draw,Roof roof,Plane surface,String mesh) {
        Area area=roof.area();
        double x=standard.m(area.x()),X=standard.m(area.east());
        double z=standard.m(area.z()),Z=standard.m(area.south());
        if(surface.x0()<x-.01) fasciaEdge(draw,mesh,surface,surface.x0()+.042,surface.z0(),surface.x0()+.042,surface.z1());
        if(surface.x1()>X+.01) fasciaEdge(draw,mesh,surface,surface.x1()-.042,surface.z0(),surface.x1()-.042,surface.z1());
        if(surface.z0()<z-.01) fasciaEdge(draw,mesh,surface,surface.x0(),surface.z0()+.042,surface.x1(),surface.z0()+.042);
        if(surface.z1()>Z+.01) fasciaEdge(draw,mesh,surface,surface.x0(),surface.z1()-.042,surface.x1(),surface.z1()-.042);
    }

    private void fasciaEdge(List<Draw> draw,String mesh,Plane surface,double x,double z,double X,double Z) {
        boolean alongX=X!=x;
        double crest=(surface.runStart()+surface.runEnd())*.5;
        if(surface.form()==RoofForm.GABLE && alongX==(surface.axis().x!=0)
            && (alongX?x:z)<crest && (alongX?X:Z)>crest) {
            fasciaEdge(draw,mesh,surface,x,z,alongX?crest:X,alongX?Z:crest);
            fasciaEdge(draw,mesh,surface,alongX?crest:x,alongX?z:crest,X,Z);
            return;
        }
        int count=Math.max(1,(int)Math.round(Math.hypot(X-x,Z-z)));
        for(int i=0;i<count;i++) {
            double u=(i+.5)/count;
            double cx=x+(X-x)*u,cz=z+(Z-z)*u;
            double dx=(X-x)/count,dz=(Z-z)/count;
            var at=transform(cx,surface.bottom(cx,cz)+.055,cz,alongX?0:-90).scale((float)Math.hypot(dx,dz),1,1);
            at.val[Matrix4.M10]=(float)(surface.bottom(cx+dx*.5,cz+dz*.5)-surface.bottom(cx-dx*.5,cz-dz*.5));
            draw.add(instance(mesh,at));
        }
    }

    private void liner(List<Draw> draw,Plane surface,double lo,double hi,double cx,double cz,double across) {
        boolean alongX=surface.axis().x!=0;
        double x=alongX?(lo+hi)*.5:cx,z=alongX?cz:(lo+hi)*.5;
        double base=surface.bottom(x,z);
        var matrix=transform(x,base+.008,z,alongX?90:0).scale((float)across,1,(float)(hi-lo));
        matrix.val[Matrix4.M12]=(float)(alongX?surface.bottom(hi,z)-surface.bottom(lo,z)
                                             :surface.bottom(x,hi)-surface.bottom(x,lo));
        draw.add(instance("roof-liner",matrix));
    }

    private void roofPatches(List<Draw> draw,String mesh,Plane surface,double lo,double hi,
                             double cx,double cz,double fullRun,double across) {
        if(hi-lo<1e-5) return;
        boolean alongX=surface.axis().x!=0;
        int stations=brick?Math.max(1,(int)Math.round((hi-lo)/1.5)):
            Math.max(1,(int)Math.round((hi-lo)/fullRun*3));
        int strips=Math.max(1,(int)Math.round(across/(brick?1.5:1)));
        double dz=(hi-lo)/stations, dx=across/strips;
        for(int i=0;i<stations;i++) for(int j=0;j<strips;j++) {
            double at=lo+(i+.5)*dz, cross=(j+.5-strips*.5)*dx;
            double x=alongX?at:cx+cross,z=alongX?cz+cross:at;
            double y=surface.bottom(x,z);
            double gradient=alongX?surface.bottom(x+dz/2,z)-surface.bottom(x-dz/2,z)
                                 :surface.bottom(x,z+dz/2)-surface.bottom(x,z-dz/2);
            // The authored roof patch is flattened offline along its donor pitch. Restore the exact
            // profile by shearing the source mesh transform, preserving the relief above its base.
            boolean down=brick && gradient>0;
            var matrix=transform(x,y,z,(alongX?90:0)+(down?180:0)).scale((float)dx,1,(float)dz);
            matrix.val[Matrix4.M12]=(float)(down?-gradient:gradient);
            draw.add(instance(mesh,matrix));
        }
    }

    private void gable(List<Draw> draw,Blueprint plan,World world,GablePanel panel,List<String> nodes) {
        Closure c=world.closures().stream().filter(p->p.id().equals(panel.id())).findFirst().orElse(null);
        Wall wall=plan.get(panel.wall(),Wall.class);
        if(c==null || wall==null) return;
        Dir front=outside(world,wall);
        List<Double> stations=c.stations();
        for(int i=1;i<stations.size();i++) {
            double a=stations.get(i-1),b=stations.get(i),u=(a+b)*.5;
            double h=c.top(a)-c.base(),H=c.top(b)-c.base(),min=Math.min(h,H),rise=Math.abs(h-H);
            double x=c.alongX()?u:c.axis(),z=c.alongX()?c.axis():u;
            float rotation=yaw(front);
            boolean flips=front==Dir.NORTH || front==Dir.EAST;
            if(min>.0001) add(draw,nodes.get(1),x,c.base(),z,rotation,b-a,min,1);
            if(rise>.0001) {
                // Reflection is confined to the adapted infill; reverse the GL winding via glTF double-sided material.
                double sign=(H>h)^flips?1:-1;
                add(draw,nodes.getFirst(),x,c.base()+min,z,rotation,sign*(b-a),rise,1);
            }
        }
    }

    private void stairs(List<Draw> draw,World world,Stair stair,List<String> nodes) {
        var layout=world.stairs().get(stair.id());
        if(layout==null) return;
        for(Step step:layout.steps()) {
            Box b=step.solid();
            boolean alongX=step.tangent().x!=0;
            double height=Math.min(.14,b.y1()-b.y0());
            add(draw,step.landing()?nodes.get(1):nodes.getFirst(),(b.x0()+b.x1())*.5,b.y1(),(b.z0()+b.z1())*.5,
                yaw(step.tangent()),alongX?b.z1()-b.z0():b.x1()-b.x0(),
                step.landing()?height/.25:height,alongX?b.x1()-b.x0():b.z1()-b.z0());
        }
        for(Body body:world.bodies()) {
            if(body.function()!=Function.RAIL || !body.id().equals(stair.id())) continue;
            Box b=body.box();
            double w=b.x1()-b.x0(),d=b.z1()-b.z0();
            add(draw,nodes.get(2),(b.x0()+b.x1())*.5,b.y0(),(b.z0()+b.z1())*.5,0,
                w/.24,b.y1()-b.y0(),d/.24);
        }
    }

    private void rail(List<Draw> draw,Blueprint plan,Rail rail,String mesh) {
        Edge edge=rail.edge();
        int copies=highTech?1:edge.length()==PlayCatalog.module(standard)?3:2;
        double len=standard.m(edge.length())/copies;
        double x=standard.m(edge.a().x()),z=standard.m(edge.a().z());
        for(int i=0;i<copies;i++) {
            double u=(i+.5)*len;
            add(draw,mesh,x+(edge.alongX()?u:0),level(plan,rail.level()),z+(edge.alongX()?0:u),
                edge.alongX()?0:90,len,1,1);
        }
    }

    void preview(Blueprint plan,World world,String piece,boolean valid) {
        var color=valid?new Color(.25f,.82f,.55f,.52f):new Color(.93f,.25f,.22f,.52f);
        ghost=assemble(plan,world,piece);
        for(Draw item:ghost) for(Material material:item.model().materials) {
            material.clear();
            material.set(ColorAttribute.createDiffuse(color),new BlendingAttribute(true,color.a),
                new DepthTestAttribute(false));
        }
    }

    void clearPreview() { ghost=List.of(); }
    boolean hasPreview() { return !ghost.isEmpty(); }

    void drawGhost(Camera camera) {
        ghostBatch.begin(camera);
        for(Draw p:ghost) ghostBatch.render(p.model());
        ghostBatch.end();
    }

    void draw(Camera camera) { draw(camera,installed,true); }

    void draw(Camera camera,List<Draw> items,boolean castShadows) {
        var scene=light.renderer();
        scene.setCamera(camera);
        if(castShadows) {
            var sun=light.sun();
            sun.begin();
            try {
                scene.getDepthBatch().begin(sun.getCamera());
                for(Draw p:items) if(sun.getCamera().frustum.boundsInFrustum(p.bounds())) scene.getDepthBatch().render(p.model());
                if(items==installed) for(GroupMesh group:groups.values())
                    if(sun.getCamera().frustum.boundsInFrustum(group.bounds())) scene.getDepthBatch().render(group.model());
                scene.getDepthBatch().end();
            } finally { sun.end(); }
            scene.environment.shadowMap=sun;
        } else {
            scene.environment.shadowMap=null;
        }
        visibleModels=0;visibleTriangles=0;
        // gdx-gltf caches shadow sampler bindings in its shader variants. Keep the two passes isolated.
        var batch=castShadows?scene.getBatch():specimenBatch;
        batch.begin(camera);
        for(Draw p:items) if(camera.frustum.boundsInFrustum(p.bounds())) {
            batch.render(p.model(),scene.environment);
            visibleModels++;
            visibleTriangles+=p.triangles();
        }
        if(items==installed) for(GroupMesh group:groups.values()) if(camera.frustum.boundsInFrustum(group.bounds())) {
            batch.render(group.model(),scene.environment);
            visibleModels++;
            visibleTriangles+=group.triangles();
        }
        batch.end();
    }

    BoundingBox bounds(List<Draw> input) {
        var bounds=new BoundingBox();
        for(Draw p:input) bounds.ext(p.bounds());
        return bounds;
    }
    int visibleTriangles(){ return visibleTriangles; }
    int visibleModels(){ return visibleModels; }
    long meshBytes() {
        long bytes=0;
        for(var mesh:kit.scene.model.meshes) bytes+=(long)mesh.getVertexSize()*mesh.getNumVertices()+2L*mesh.getNumIndices();
        return bytes+bufferBytes;
    }

    private void add(List<Draw> draw,String mesh,double x,double y,double z,float heading,double w,double h,double d) {
        draw.add(instance(mesh,transform(x,y,z,heading).scale((float)w,(float)h,(float)d)));
    }
    private double level(Blueprint p,int level) { return standard.y(p.elevationMm(),level); }
    private double middle(int a,int b) { return (standard.m(a)+standard.m(b))*.5; }
    private static float yaw(Dir dir) { return (dir.ordinal()-Dir.SOUTH.ordinal())*-90f; }
    private static Matrix4 transform(double x,double y,double z,float yaw) {
        return new Matrix4().setToTranslation((float)x,(float)y,(float)z).rotate(Vector3.Y,yaw);
    }
    @Override public void close() {
        groups.values().forEach(group -> group.model().dispose());
        windowWalls.values().forEach(Model::dispose);
        ghostBatch.dispose();
        specimenBatch.dispose();
        light.close();
        kit.dispose();
    }
}
