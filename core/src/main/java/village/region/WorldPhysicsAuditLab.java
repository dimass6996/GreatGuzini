package village.region;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g3d.Renderable;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Intersector;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.math.collision.Ray;
import village.dev.LabHud;
import village.building.core.ConstructionPhysicsAudit;
import village.dev.FlyCamera;
import village.dev.FrameCapture;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static village.building.core.CoreGeometry.*;
import static com.badlogic.gdx.graphics.glutils.ShapeRenderer.ShapeType.*;

final class WorldPhysicsAuditLab implements AutoCloseable {
    enum Mode { WORLD, WIREFRAME, OVERLAY, SOLIDS, CONTACTS, INDEX, ROADS, SLOPE, DELTA }
    private record Site(String name,float x,float z,float dx,float dz,Mode mode) {}
    private record Sample(float x,float z,float terrain,float visual,float walking,float support,float slope,
                          float riverEdge,String surface,boolean enter,boolean rock) {}
    private record Hit(Vector3 origin,Vector3 point,Vector3 normal,String source) {}
    private record RockProbe(Vector3 point, float foot,boolean segment) {}

    private static final int WARMUP=24, MEASURED=60;
    private static final float REACH=100;
    private static final Path R2=Path.of("build/world-building/R2.json");
    private static final Color GROUND=Color.valueOf("55a8a0"), ROCK=Color.valueOf("efa25b"),
        TREE=Color.valueOf("8bc98e"), MODULE=Color.valueOf("f6dc7d"), ROAD=Color.valueOf("78c4ef");
    private final RegionDesign design;
    private final RegionGround ground;
    private final RegionNetwork network;
    private final ForestPlan forest;
    private final List<CliffCollision> rockLayers;
    private final FlyCamera fly;
    private final PerspectiveCamera camera;
    private final FlyCamera.EyeSurface walking;
    private final Path capture;
    // The following index is for measuring the visible pavement, never for character movement.
    private final CliffCollision pavement=new CliffCollision();
    private final ShapeRenderer shapes=new ShapeRenderer();
    private final SpriteBatch batch=new SpriteBatch();
    private final BitmapFont font=LabHud.font();
    private final Matrix4 screen=new Matrix4();
    private final Matrix4 localToWorld=new Matrix4(),worldToLocal;
    private final ConstructionPhysicsAudit.Snapshot saved;
    private final List<Site> sites;
    private final StringBuilder measurements=new StringBuilder("zone,x,z,terrain_m,visual_m,walk_m,rock_support_m,visual_minus_walk_m,visual_minus_playtest_ground_m,slope_deg,shore_signed_m,source,can_enter,rock_blocks,walk_dx_m,walk_dz_m,walk_dy_m,query_mean_us,query_p95_us,frame_mean_ms,frame_p95_ms,draw_calls,visible_region_tiles,heap_used_mib,rss_mib\n");
    private final double[] frameTimes=new double[MEASURED], queryTimes=new double[MEASURED];
    private Mode mode;
    private int site,frame;
    private int draws;
    private long frameStart;
    private float measuredX,measuredZ;
    private Sample probe;
    private Hit hit;
    private boolean wheel;
    private String status="";
    private List<CliffMeshGenerator.Triangle> nearbyRocks=List.of();
    private List<ForestPlan.Plant> nearbyTrees=List.of();
    private float cacheX=Float.NaN,cacheZ=Float.NaN;

    WorldPhysicsAuditLab(RegionDesign design,RegionGround ground,RegionNetwork network,ForestPlan forest,
                         RegionBatch batches,RegionBatch landscape,PerspectiveCamera camera,FlyCamera fly,FlyCamera.EyeSurface walking,Path capture) {
        this.design=design;this.ground=ground;this.network=network;this.forest=forest;
        this.camera=camera;this.fly=fly;this.walking=walking;this.capture=capture;
        rockLayers=ground.auditRockLayers();
        batches.auditStaticMeshes(bounds->true,this::indexVisualRoad);
        var plot=design.plots().stream().filter(p->p.id().equals("R2")).findFirst().orElseThrow().area();
        float origin=ground.height(plot.center().x(),plot.center().z());
        localToWorld.setToTranslation(plot.center().x(),origin,plot.center().z()).rotate(Vector3.Y,plot.heading());
        worldToLocal=new Matrix4(localToWorld).inv();
        try {
            saved=ConstructionPhysicsAudit.snapshot(R2,(x,z)->{
                Vector3 world=new Vector3((float)x,0,(float)z).mul(localToWorld);
                return ground.height(world.x,world.z)-origin;
            });
        } catch(IOException e) {throw new UncheckedIOException(e);}

        var highway=network.roads.get("valley-highway").path();
        var road=highway.at(highway.nearest(598,1235).station());
        var bridge=network.crossings.stream().filter(b->b.design().id().equals("west-road-bridge")).findFirst().orElseThrow();
        var span=highway.at((bridge.start()+bridge.end())*.5f);
        var tree=forest.trees.stream().min(java.util.Comparator.comparingDouble(t->Vector3.dst2(t.x(),0,t.z(),1017,0,701))).orElseThrow();
        var shore=nearestShore(1025,1825);
        var terrace=rockSpot(1530,950);
        var canyon=rockSpot(2460,648);
        float tile=RegionMeshes.auditTileMetres();
        sites=List.of(new Site("01-meadow",1480,1722.5f,1,0,Mode.CONTACTS),
            new Site("02-forest",tree.x(),tree.z(),1,0,Mode.OVERLAY),
            new Site("03-river-bank",shore.x,shore.z,1,0,Mode.CONTACTS),
            new Site("04-rock-terrace",terrace.x,terrace.z,1,0,Mode.OVERLAY),
            new Site("05-mountain-slope",1360,355,1,0,Mode.SLOPE),
            new Site("06-canyon",canyon.x,canyon.z,1,0,Mode.OVERLAY),
            new Site("07-r2-plot",plot.center().x()+5,plot.center().z()+1,1,0,Mode.OVERLAY),
            new Site("08-highway",road.x(),road.z(),0,1,Mode.ROADS),
            new Site("09-bridge",span.x(),span.z(),0,1,Mode.DELTA),
            new Site("10-tile-boundary",Math.round(1480/tile)*tile,1722.5f,1,0,Mode.INDEX));
        place(0);
        inventory();
        if(capture!=null) {
            var check=ConstructionPhysicsAudit.exercise((x,z)->{
                var p=new Vector3((float)x,0,(float)z).mul(localToWorld);
                return ground.height(p.x,p.z)-origin;
            });
            System.out.println("AUDIT CONSTRUCTION " + check);
            verifyTerrainMesh(landscape);
            transportSurvey();
            cliffProbe();
            shoreProbe();
        }
    }

    private Vector3 nearestShore(float x,float z) {
        Vector3 best=new Vector3(x,0,z);
        float score=Float.POSITIVE_INFINITY;
        for(int j=-50;j<=50;j++) for(int i=-50;i<=50;i++) {
            float px=x+i*2,pz=z+j*2,edge=ground.waterEdge(px,pz);
            if(edge>=0 && edge<2 && walking.canEnter(px,pz)) {
                float distance=i*i+j*j;
                if(distance<score) {score=distance;best.set(px,0,pz);}
            }
        }
        return best;
    }

    private Vector3 rockSpot(float x,float z) {
        Vector3 best=new Vector3(x,0,z);
        float score=Float.POSITIVE_INFINITY;
        for(var layer:rockLayers) for(var t:layer.triangles()) {
            float px=(t.a().x+t.b().x+t.c().x)/3,pz=(t.a().z+t.b().z+t.c().z)/3;
            float distance=Vector3.dst2(px,0,pz,x,0,z);
            if(distance<score && (t.a().y+t.b().y+t.c().y)/3>ground.height(px,pz)+.5f) {
                best.set(px,0,pz);score=distance;
            }
        }
        return best;
    }

    private void indexVisualRoad(Renderable part) {
        if(!part.meshPart.id.equals("road") && !part.meshPart.id.equals("structure")) return;
        pavement.add(meshFaces(part));
    }

    private static List<CliffMeshGenerator.Triangle> meshFaces(Renderable part) {
        var mesh=part.meshPart.mesh;
        int stride=mesh.getVertexSize()/Float.BYTES;
        int offset=mesh.getVertexAttribute(Usage.Position).offset/Float.BYTES;
        var input=mesh.getVertices(new float[mesh.getNumVertices()*stride]);
        var indices=new short[part.meshPart.size];
        mesh.getIndices(part.meshPart.offset,indices.length,indices,0);
        List<CliffMeshGenerator.Triangle> faces=new ArrayList<>(indices.length/3);
        for(int i=0;i<indices.length;i+=3) {
            faces.add(new CliffMeshGenerator.Triangle(vertex(part,input,stride,offset,indices[i]),
                vertex(part,input,stride,offset,indices[i+1]),vertex(part,input,stride,offset,indices[i+2]),0,false));
        }
        return faces;
    }

    private void verifyTerrainMesh(RegionBatch landscape) {
        var points=new ArrayList<Vector3>();
        for(var site:sites) points.add(new Vector3(site.x(),0,site.z()));
        var seam=sites.getLast();
        points.add(new Vector3(seam.x()-.001f,0,seam.z()));
        points.add(new Vector3(seam.x()+.001f,0,seam.z()));
        var heights=new float[points.size()];
        Arrays.fill(heights,Float.NEGATIVE_INFINITY);
        landscape.auditStaticMeshes(bounds->points.stream().anyMatch(p->containsXZ(bounds,p)),part->{
            if(!part.meshPart.id.equals("terrain")) return;
            var faces=meshFaces(part);
            var hit=new Vector3();
            for(int i=0;i<points.size();i++) {
                var p=points.get(i);
                var ray=new Ray(new Vector3(p.x,1000,p.z),new Vector3(0,-1,0));
                for(var t:faces) if(Intersector.intersectRayTriangle(ray,t.a(),t.b(),t.c(),hit))
                    heights[i]=Math.max(heights[i],hit.y);
            }
        });
        float max=0;
        int hits=0;
        for(int i=0;i<points.size();i++) if(Float.isFinite(heights[i])) {
            var p=points.get(i);
            max=Math.max(max,Math.abs(heights[i]-ground.height(p.x,p.z)));
            hits++;
        }
        System.out.printf(Locale.ROOT,"AUDIT TERRAIN_MESH hits=%d/%d max_abs_height_delta=%.8f m%n",hits,points.size(),max);
    }

    private static boolean containsXZ(BoundingBox b,Vector3 p) {
        return p.x>=b.min.x && p.x<=b.max.x && p.z>=b.min.z && p.z<=b.max.z;
    }

    private static Vector3 vertex(Renderable part,float[] input,int stride,int offset,short index) {
        int i=Short.toUnsignedInt(index)*stride+offset;
        return new Vector3(input[i],input[i+1],input[i+2]).mul(part.worldTransform);
    }

    private Sample sample(float x,float z) {
        float terrain=ground.height(x,z), support=ground.supportHeight(x,z);
        float visual=pavement.upper(x,z,support,1).y();
        var route=network.roadsAt.nearest(x,z);
        String surface=support>terrain+.001f?"rock":"terrain";
        if(route!=null && route.position().offset()<=route.position().width()*.5f)
            surface=network.crossing(route.id(),route.position().station())!=null?"bridge profile":"road profile";
        if(ground.waterEdge(x,z)<0 && surface.equals("terrain")) surface="submerged terrain";
        float cosine=ground.plantSlope(x,z,ground.normal(x,z,new Vector3()).y);
        float slope=(float)Math.toDegrees(Math.acos(Math.clamp(cosine,-1,1)));
        return new Sample(x,z,terrain,visual,walking.height(x,z),support,slope,ground.waterEdge(x,z),surface,
            walking.canEnter(x,z),ground.cliffBlocks(x,z,walking.height(x,z),.36f));
    }

    private void place(int index) {
        site=Math.floorMod(index,sites.size());frame=0;
        var here=sites.get(site);mode=here.mode();
        measuredX=here.x();measuredZ=here.z();probe=sample(measuredX,measuredZ);
        float y=Math.max(probe.visual(),probe.walking());
        float distance=site==6?32:site==8?32:site==5?42:19;
        float z=Math.min(design.depth()-1,measuredZ+distance);
        float eyeY=Math.max(ground.supportHeight(measuredX-8,z)+2,y+(site==6?16:site==5?18:site==1?13:9));
        fly.view(new Vector3(measuredX-8,eyeY,z),new Vector3(measuredX,y,measuredZ),18);
        hit=downProbe(measuredX,measuredZ,y+8);
        wheel=mode==Mode.CONTACTS;status="";
        refreshLocal();
    }

    boolean begin(float seconds) {
        frameStart=System.nanoTime();
        if(capture==null) {
            var input=Gdx.input;
            if(input.isKeyJustPressed(Input.Keys.ESCAPE)) Gdx.app.exit();
            if(input.isKeyJustPressed(Input.Keys.TAB)) place(site+(input.isKeyPressed(Input.Keys.SHIFT_LEFT)?-1:1));
            for(int i=0;i<Mode.values().length;i++) if(input.isKeyJustPressed(Input.Keys.NUM_1+i)) mode=Mode.values()[i];
            if(input.isKeyJustPressed(Input.Keys.G)) fly.toggleEyeLevel(ground.walkHeight(camera.position.x,camera.position.z));
            fly.update(seconds,walking);
            if(input.isKeyJustPressed(Input.Keys.R)) {
                hit=raycast(new Ray(camera.position,camera.direction));
                if(hit!=null) retarget(hit.point().x,hit.point().z);
                wheel=false;
                status=hit==null?"Ray missed within 100 m":"Read-only ray hit";
            }
            if(input.isKeyJustPressed(Input.Keys.T)) {
                hit=raycast(new Ray(camera.position,camera.direction));
                retarget(hit==null?camera.position.x:hit.point().x,hit==null?camera.position.z:hit.point().z);
                hit=downProbe(measuredX,measuredZ,Math.max(probe.visual(),probe.walking())+3);
                wheel=true;mode=Mode.CONTACTS;
                status="Wheel probe: vertical height query, suspension absent";
            }
            if(input.isKeyJustPressed(Input.Keys.B) || input.isKeyJustPressed(Input.Keys.N))
                status="Sphere / box drop unavailable: no dynamic rigid bodies in the region";
        } else if(frame>=WARMUP) {
            long start=System.nanoTime();
            var here=sites.get(site);
            walking.height(here.x(),here.z());
            walking.canTraverse(here.x(),here.z(),here.x()+.20f*here.dx(),here.z()+.20f*here.dz());
            queryTimes[frame-WARMUP]=(System.nanoTime()-start)/1000.0;
        }
        return mode!=Mode.WIREFRAME && mode!=Mode.SOLIDS;
    }

    private void retarget(float x,float z) {
        measuredX=x;measuredZ=z;probe=sample(x,z);refreshLocal();
    }

    private void refreshLocal() {
        if(Math.abs(cacheX-measuredX)<1 && Math.abs(cacheZ-measuredZ)<1) return;
        cacheX=measuredX;cacheZ=measuredZ;
        nearbyRocks=rockLayers.stream().flatMap(layer->layer.triangles().stream()).filter(t->inside(t.a(),75)
            || inside(t.b(),75) || inside(t.c(),75)).toList();
        nearbyTrees=forest.trees.stream().filter(t->Math.abs(t.x()-cacheX)<62 && Math.abs(t.z()-cacheZ)<62).toList();
    }

    private boolean inside(Vector3 p,float limit) {
        return Math.abs(p.x-cacheX)<limit && Math.abs(p.z-cacheZ)<limit;
    }

    private Hit downProbe(float x,float z,float from) {
        float y=ground.height(x,z);
        return new Hit(new Vector3(x,from,z),new Vector3(x,y,z),terrainNormal(x,z),"terrain (height API)");
    }

    private Vector3 terrainNormal(float x,float z) {
        int i=Math.clamp((int)(x/RegionGround.STEP),0,ground.columns()-1);
        int j=Math.clamp((int)(z/RegionGround.STEP),0,ground.rows()-1);
        var a=terrainVertex(i,j);var b=terrainVertex(i+1,j);var c=terrainVertex(i,j+1);var d=terrainVertex(i+1,j+1);
        return x-a.x+z-a.z<=RegionGround.STEP?new Vector3(c).sub(a).crs(new Vector3(b).sub(a)).nor()
            :new Vector3(c).sub(b).crs(new Vector3(d).sub(b)).nor();
    }

    private Vector3 terrainVertex(int i,int j) {
        float x=i*RegionGround.STEP,z=j*RegionGround.STEP;
        return new Vector3(x,ground.height(x,z),z);
    }

    private Hit raycast(Ray ray) {
        Vector3 to=new Vector3(ray.direction).scl(REACH).add(ray.origin);
        float best=REACH*REACH;
        Vector3 point=new Vector3(),normal=new Vector3(),candidate=new Vector3();
        String source="";
        int step=RegionGround.STEP;
        int minX=Math.clamp((int)(Math.min(ray.origin.x,to.x)/step),0,ground.columns()-1);
        int maxX=Math.clamp((int)(Math.max(ray.origin.x,to.x)/step),0,ground.columns()-1);
        int minZ=Math.clamp((int)(Math.min(ray.origin.z,to.z)/step),0,ground.rows()-1);
        int maxZ=Math.clamp((int)(Math.max(ray.origin.z,to.z)/step),0,ground.rows()-1);
        for(int z=minZ;z<=maxZ;z++) for(int x=minX;x<=maxX;x++) {
            var a=terrainVertex(x,z);var b=terrainVertex(x+1,z);var c=terrainVertex(x,z+1);var d=terrainVertex(x+1,z+1);
            if((Intersector.intersectRayTriangle(ray,a,c,b,candidate) || Intersector.intersectRayTriangle(ray,b,c,d,candidate))
                && candidate.dst2(ray.origin)<best) {
                best=candidate.dst2(ray.origin);point.set(candidate);normal.set(terrainNormal(point.x,point.z));source="terrain interpolant";
            }
        }
        for(var layer:rockLayers) {
            if(!layer.intersectsSegment(ray.origin,to)) continue;
            for(var t:layer.triangles()) if(Intersector.intersectRayTriangle(ray,t.a(),t.b(),t.c(),candidate)
                && candidate.dst2(ray.origin)<best) {
                best=candidate.dst2(ray.origin);point.set(candidate);normal.set(t.normal());source="rock collision triangle";
            }
        }
        if(saved!=null) {
            Ray localRay=new Ray(new Vector3(ray.origin).mul(worldToLocal),new Vector3(ray.direction).rot(worldToLocal).nor());
            for(Body body:saved.world().bodies()) {
                BoundingBox box=new BoundingBox(vector(body.box().x0(),body.box().y0(),body.box().z0()),vector(body.box().x1(),body.box().y1(),body.box().z1()));
                if(Intersector.intersectRayBounds(localRay,box,candidate)) {
                    Vector3 world=new Vector3(candidate).mul(localToWorld);
                    if(world.dst2(ray.origin)>=best) continue;
                    best=world.dst2(ray.origin);point.set(world);normal.set(faceNormal(box,candidate)).rot(localToWorld);
                    source="R2 snapshot "+body.function();
                }
            }
        }
        return source.isEmpty()?null:new Hit(new Vector3(ray.origin),point,normal,source);
    }

    private static Vector3 faceNormal(BoundingBox b,Vector3 p) {
        float[] delta={p.x-b.min.x,b.max.x-p.x,p.y-b.min.y,b.max.y-p.y,p.z-b.min.z,b.max.z-p.z};
        int axis=0;
        for(int i=1;i<delta.length;i++) if(delta[i]<delta[axis]) axis=i;
        float sign=axis%2==0?-1:1;
        return new Vector3(axis/2==0?sign:0,axis/2==1?sign:0,axis/2==2?sign:0);
    }

    void render() {
        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glDepthFunc(GL20.GL_LEQUAL);
        Gdx.gl.glDepthMask(mode==Mode.SOLIDS || mode==Mode.WIREFRAME);
        boolean heatMap=mode==Mode.SLOPE || mode==Mode.DELTA;
        if(heatMap) {
            Gdx.gl.glEnable(GL20.GL_BLEND);
            Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA);
        }
        shapes.setProjectionMatrix(camera.combined);
        shapes.begin(mode==Mode.SOLIDS || mode==Mode.SLOPE || mode==Mode.DELTA?Filled:Line);
        switch(mode) {
            case WIREFRAME, OVERLAY, SOLIDS -> {drawTerrain();drawRocks();drawTrees();drawModules();}
            case INDEX -> {drawGrid(RegionMeshes.auditTileMetres(),ROAD);drawGrid(forest.auditCellSize(),TREE);drawGrid(CliffCollision.auditCellSize(),ROCK);}
            case ROADS -> drawRoads();
            case SLOPE, DELTA -> drawHeatMap();
            default -> {}
        }
        shapes.end();
        if(heatMap) Gdx.gl.glDisable(GL20.GL_BLEND);
        if(mode!=Mode.WORLD) drawProbe();
        Gdx.gl.glDepthMask(true);
        Gdx.gl.glDepthFunc(GL20.GL_LESS);
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
        hud();
    }

    private void drawTerrain() {
        int side=9,step=RegionGround.STEP;
        int i=(int)measuredX/step,j=(int)measuredZ/step;
        shapes.setColor(GROUND);
        for(int z=Math.max(0,j-side);z<Math.min(ground.rows(),j+side);z++) for(int x=Math.max(0,i-side);x<Math.min(ground.columns(),i+side);x++) {
            var a=terrainVertex(x,z).add(0,.04f,0);var b=terrainVertex(x+1,z).add(0,.04f,0);
            var c=terrainVertex(x,z+1).add(0,.04f,0);var d=terrainVertex(x+1,z+1).add(0,.04f,0);
            triangle(a,c,b);triangle(b,c,d);
        }
    }

    private void triangle(Vector3 a,Vector3 b,Vector3 c) {
        if(shapes.getCurrentType()==Line) {
            shapes.line(a,b);shapes.line(b,c);shapes.line(c,a);
        } else {
            var renderer=shapes.getRenderer();
            if(renderer.getNumVertices()+3>renderer.getMaxVertices()) shapes.flush();
            for(Vector3 point:new Vector3[]{a,b,c}) {
                renderer.color(shapes.getColor().toFloatBits());
                renderer.vertex(point.x,point.y,point.z);
            }
        }
    }

    private void drawRocks() {
        shapes.setColor(ROCK);
        for(var t:nearbyRocks) triangle(t.a(),t.b(),t.c());
    }

    private void drawTrees() {
        shapes.setColor(TREE);
        for(var t:nearbyTrees) {
            float h=t.height(),r=t.trunkRadius();
            for(int i=0;i<10;i++) {
                double angle=i*Math.PI/5,next=(i+1)*Math.PI/5;
                float x=t.x()+(float)Math.cos(angle)*r,z=t.z()+(float)Math.sin(angle)*r;
                float X=t.x()+(float)Math.cos(next)*r,Z=t.z()+(float)Math.sin(next)*r;
                if(shapes.getCurrentType()==Line) {
                    shapes.line(x,t.y(),z,X,t.y(),Z);shapes.line(x,t.y()+h,z,X,t.y()+h,Z);shapes.line(x,t.y(),z,x,t.y()+h,z);
                } else {
                    float y=t.y(),top=y+h;
                    var a=new Vector3(x,y,z);var b=new Vector3(X,y,Z);
                    var c=new Vector3(x,top,z);var d=new Vector3(X,top,Z);
                    triangle(a,b,c);triangle(b,d,c);triangle(c,d,new Vector3(t.x(),top,t.z()));
                }
            }
        }
    }

    private void drawModules() {
        if(saved==null || !inside(new Vector3().mul(localToWorld),120)) return;
        shapes.setColor(MODULE);
        for(Body body:saved.world().bodies()) box(body.box());
        for(Portal p:saved.world().portals()) {
            if(!p.opening().passage() || !p.opening().leaf()) continue;
            Box leaf=p.leaf(p.opening().open());
            if(leaf!=null) box(leaf);
        }
        for(Plane sheet:saved.world().planes()) {
            // Split GABLE sections along the existing profile ridge instead of flattening them.
            boolean acrossX=sheet.axis().x!=0;
            double ridge=(sheet.runStart()+sheet.runEnd())*.5;
            if(sheet.form()==village.building.core.Construction.RoofForm.GABLE && acrossX) {
                plane(sheet,sheet.x0(),sheet.z0(),ridge,sheet.z1());plane(sheet,ridge,sheet.z0(),sheet.x1(),sheet.z1());
            } else if(sheet.form()==village.building.core.Construction.RoofForm.GABLE) {
                plane(sheet,sheet.x0(),sheet.z0(),sheet.x1(),ridge);plane(sheet,sheet.x0(),ridge,sheet.x1(),sheet.z1());
            } else plane(sheet,sheet.x0(),sheet.z0(),sheet.x1(),sheet.z1());
        }
        for(Closure panel:saved.world().closures()) {
            var stations=panel.stations();
            for(int i=1;i<stations.size();i++) for(double depth:new double[]{-panel.half(),panel.half()}) {
                double a=stations.get(i-1),b=stations.get(i);
                Vector3 p=local(panel.point(a,panel.base(),depth)),q=local(panel.point(b,panel.base(),depth));
                Vector3 r=local(panel.point(b,panel.top(b,depth),depth)),s=local(panel.point(a,panel.top(a,depth),depth));
                triangle(p,q,r);triangle(p,r,s);
            }
        }
    }

    private void plane(Plane p,double x,double z,double X,double Z) {
        for(double thickness:new double[]{0,p.thickness()}) {
            Vector3 a=local(new V(x,p.bottom(x,z)+thickness,z)),b=local(new V(X,p.bottom(X,z)+thickness,z));
            Vector3 c=local(new V(x,p.bottom(x,Z)+thickness,Z)),d=local(new V(X,p.bottom(X,Z)+thickness,Z));
            triangle(a,c,b);triangle(b,c,d);
        }
    }

    private void box(Box b) {
        Vector3[] corners=new Vector3[8];
        for(int i=0;i<corners.length;i++) corners[i]=local(new V((i&1)==0?b.x0():b.x1(),(i&2)==0?b.y0():b.y1(),(i&4)==0?b.z0():b.z1()));
        for(int[] face:new int[][]{{0,1,3,2},{4,5,7,6},{0,1,5,4},{2,3,7,6},{0,2,6,4},{1,3,7,5}}) {
            triangle(corners[face[0]],corners[face[1]],corners[face[2]]);
            triangle(corners[face[0]],corners[face[2]],corners[face[3]]);
        }
    }

    private Vector3 local(V p) { return vector(p.x(),p.y(),p.z()).mul(localToWorld); }
    private static Vector3 vector(double x,double y,double z) { return new Vector3((float)x,(float)y,(float)z); }

    private void drawGrid(float spacing,Color color) {
        shapes.setColor(color);
        for(int i=(int)Math.floor((measuredX-64)/spacing);i*spacing<measuredX+64;i++) {
            float x=i*spacing;
            for(float z=measuredZ-64;z<measuredZ+64;z+=2) groundLine(x,z,x,z+2);
        }
        for(int j=(int)Math.floor((measuredZ-64)/spacing);j*spacing<measuredZ+64;j++) {
            float z=j*spacing;
            for(float x=measuredX-64;x<measuredX+64;x+=2) groundLine(x,z,x+2,z);
        }
    }

    private void groundLine(float x,float z,float X,float Z) {
        shapes.line(x,ground.height(x,z)+.12f,z,X,ground.height(X,Z)+.12f,Z);
    }

    private void drawRoads() {
        for(var road:network.roads.values()) {
            var samples=road.path().samples();
            for(int i=1;i<samples.size();i++) {
                var a=samples.get(i-1);var b=samples.get(i);
                if(Vector3.dst2(a.x(),0,a.z(),measuredX,0,measuredZ)>220*220) continue;
                shapes.setColor(network.crossing(road.design().id(),a.station())==null?ROAD:MODULE);
                shapes.line(a.x(),a.y()+.24f,a.z(),b.x(),b.y()+.24f,b.z());
                var normal=RegionMeshes.lateral(samples,i);
                float half=b.width()*.5f;
                shapes.line(b.x()-normal.x*half,b.y()+.24f,b.z()-normal.z*half,
                    b.x()+normal.x*half,b.y()+.24f,b.z()+normal.z*half);
            }
        }
    }

    private void drawHeatMap() {
        float spacing=2.5f;
        for(int j=-10;j<10;j++) for(int i=-10;i<10;i++) {
            float x=measuredX+i*spacing,z=measuredZ+j*spacing;
            var sample=sample(x+spacing*.5f,z+spacing*.5f);
            float value=mode==Mode.SLOPE?sample.slope()/55:Math.abs(sample.visual()-sample.terrain())/1.5f;
            float intensity=Math.clamp(value,0,1);
            shapes.setColor(intensity,.65f*(1-intensity),.34f,.52f);
            float offset=mode==Mode.DELTA?Math.max(.18f,sample.visual()-sample.support()+.18f):.18f;
            Vector3 a=heatPoint(x,z,offset),b=heatPoint(x+spacing,z,offset);
            Vector3 c=heatPoint(x,z+spacing,offset),d=heatPoint(x+spacing,z+spacing,offset);
            triangle(a,b,c);triangle(b,d,c);
        }
    }

    private Vector3 heatPoint(float x,float z,float offset) {
        return new Vector3(x,ground.supportHeight(x,z)+offset,z);
    }

    private void drawProbe() {
        if(hit==null) return;
        shapes.begin(Line);
        shapes.setColor(MODULE);
        shapes.line(hit.origin(),hit.point());
        shapes.setColor(Color.CYAN);
        shapes.line(hit.point(),new Vector3(hit.point()).mulAdd(hit.normal(),2));
        shapes.line(hit.point().x-.35f,hit.point().y+.06f,hit.point().z,hit.point().x+.35f,hit.point().y+.06f,hit.point().z);
        shapes.line(hit.point().x,hit.point().y+.06f,hit.point().z-.35f,hit.point().x,hit.point().y+.06f,hit.point().z+.35f);
        if(wheel || mode==Mode.DELTA) {
            shapes.setColor(ROAD);
            shapes.line(measuredX,probe.terrain(),measuredZ,measuredX,probe.visual()+.18f,measuredZ);
            shapes.setColor(TREE);
            shapes.line(measuredX-.6f,probe.walking()+.06f,measuredZ,measuredX+.6f,probe.walking()+.06f,measuredZ);
        }
        shapes.end();
    }

    private void hud() {
        var layout = LabHud.current();
        float w = layout.width(), h = layout.height();
        layout.project(screen);
        shapes.setProjectionMatrix(screen);
        shapes.begin(Filled);shapes.setColor(Color.valueOf("101c23"));shapes.rect(12,h-176,Math.min(w-24,1060),164);
        shapes.end();
        batch.setProjectionMatrix(screen);
        batch.begin();
        font.setColor(Color.WHITE);
        font.draw(batch,"WORLD PHYSICS AUDIT  /  "+sites.get(site).name()+"   /   "+mode,24,h-23);
        font.draw(batch,String.format(Locale.ROOT,"X %.2f   Z %.2f   terrain %.3f m   visual %.3f m   region walk %.3f m   rock support %.3f m",
            measuredX,measuredZ,probe.terrain(),probe.visual(),probe.walking(),probe.support()),24,h-45);
        font.draw(batch,String.format(Locale.ROOT,"%s   /   slope %.1f deg   /   visual - ground %+.3f m   /   visual - walk %+.3f m   /   entry mask %s",
            probe.surface(),probe.slope(),probe.visual()-probe.terrain(),probe.visual()-probe.walking(),probe.enter()?"passes":"blocked"),24,h-65);
        String focus=hit==null?"Ray: no hit":String.format(Locale.ROOT,"Probe: %s   Y %.3f   normal %.2f / %.2f / %.2f",
            hit.source(),hit.point().y,hit.normal().x,hit.normal().y,hit.normal().z);
        font.draw(batch,focus+"   /   "+(fly.eyeLevel()?"region walk":"fly camera"),24,h-85);
        font.draw(batch,"1 World   2 Wire   3 Overlay   4 Solids   5 Contacts   6 Cells   7 Routes   8 Slope   9 Delta",24,h-105);
        font.draw(batch,"WASD / Q E move   RMB look   G walk   Tab site   R ray   T wheel probe   B sphere   N box   F12 capture",24,h-125);
        String note=mode==Mode.INDEX?"Blue: visual terrain tiles 140 m   Green: forest query cells 12 m   Amber: rock query cells 7 m"
            :mode==Mode.DELTA?"Heat: visible static surface minus Playtest ground     Green 0 m   Red >= 1.5 m"
            :mode==Mode.SLOPE?"Heat: region slope input     Green 0 deg   Red >= 55 deg"
            :site==6?"Gold: read-only R2 construction snapshot; regional placeholder has no collision"
            :"Terrain has a height query. Sphere, box and suspension simulation: unavailable.";
        font.draw(batch,status.isBlank()?note:status,24,h-148);
        batch.end();
    }

    void end(int drawCalls,int visibleTiles,int totalTiles) {
        if(capture==null) {
            if(Gdx.input.isKeyJustPressed(Input.Keys.F12))
                FrameCapture.save(Path.of("game/captures/world-physics-audit",sites.get(site).name()+"-"+mode.name().toLowerCase(Locale.ROOT)+".png"));
            return;
        }
        Gdx.gl.glFinish();
        String extra=site==3?"04-rock-wire":site==6?"07-r2-solids":site==8?"09-bridge-world":null;
        if(extra!=null && frame==4) mode=site==3?Mode.WIREFRAME:site==6?Mode.SOLIDS:Mode.WORLD;
        if(extra!=null && frame==5) {
            FrameCapture.save(capture.resolve(extra+".png"));
            mode=sites.get(site).mode();
        }
        if(frame>=WARMUP) {
            frameTimes[frame-WARMUP]=(System.nanoTime()-frameStart)/1_000_000.0;
            draws=drawCalls;
        }
        if(++frame<WARMUP+MEASURED) return;
        var here=sites.get(site);
        record(here,visibleTiles,totalTiles);
        FrameCapture.save(capture.resolve(here.name()+".png"));
        if(site+1<sites.size()) {place(site+1);return;}
        try {Files.writeString(capture.resolve("measurements.csv"),measurements);}
        catch(IOException e) {throw new UncheckedIOException(e);}
        Gdx.app.exit();
    }

    private void record(Site here,int visibleTiles,int totalTiles) {
        var testCamera=new PerspectiveCamera();
        float startX=here.x()-here.dx()*4,startZ=here.z()-here.dz()*4;
        testCamera.position.set(startX,walking.height(startX,startZ)+1.65f,startZ);
        new FlyCamera(testCamera).walkBy(here.dx()*8,here.dz()*8,walking);
        float y=walking.height(testCamera.position.x,testCamera.position.z);
        double heap=(Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory())/1048576.0;
        double rss=rss();
        String row=String.format(Locale.ROOT,"%s,%.3f,%.3f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.2f,%.3f,%s,%b,%b,%.3f,%.3f,%.4f,%.3f,%.3f,%.3f,%.3f,%d,%d,%.2f,%.2f%n",
            here.name(),here.x(),here.z(),probe.terrain(),probe.visual(),probe.walking(),probe.support(),
            probe.visual()-probe.walking(),probe.visual()-probe.terrain(),probe.slope(),probe.riverEdge(),probe.surface(),
            probe.enter(),probe.rock(),testCamera.position.x-startX,testCamera.position.z-startZ,y-(testCamera.position.y-1.65f),
            mean(queryTimes),p95(queryTimes),mean(frameTimes),p95(frameTimes),draws,visibleTiles,heap,rss);
        measurements.append(row);
        System.out.print("AUDIT "+row);
        if(here.mode()==Mode.INDEX) {
            float left=ground.height(here.x()-.001f,here.z()),right=ground.height(here.x()+.001f,here.z());
            System.out.printf(Locale.ROOT,"AUDIT BOUNDARY x=%.1f, 2 mm span dy=%.8f m, visible=%d of %d region tiles%n",
                here.x(),right-left,visibleTiles,totalTiles);
        }
    }

    private void inventory() {
        int triangles=rockLayers.stream().mapToInt(r->r.triangles().size()).sum();
        int cells=rockLayers.stream().mapToInt(CliffCollision::auditBuckets).sum();
        System.out.printf(Locale.ROOT,"AUDIT INVENTORY terrain_nodes=%d rock_layers=%d rock_triangles=%d rock_buckets_sum=%d trees=%d forest_buckets=%d visual_pavement_triangles=%d dynamic_bodies=0%n",
            (ground.columns()+1)*(ground.rows()+1),rockLayers.size(),triangles,cells,
            forest.trees.size(),forest.auditBuckets(),pavement.triangles().size());
        if(saved!=null) {
            var world=saved.world();
            long doors=world.portals().stream().filter(p->p.opening().passage() && p.opening().leaf() && p.leaf(p.opening().open())!=null).count();
            System.out.printf(Locale.ROOT,"AUDIT R2 revision=%d boxes=%d roof_or_ramp_planes=%d gables=%d leaf_boxes=%d pieces=%d%n",
                saved.blueprint().revision(),world.bodies().size(),world.planes().size(),world.closures().size(),doors,
                saved.blueprint().all(village.building.core.Construction.Piece.class).size());
        }
    }

    private void transportSurvey() {
        System.out.printf(Locale.ROOT,"AUDIT NETWORK roads=%d auto_connected=%d bridges=%d%n",
            network.roads.size(),network.connectedAutomotiveRoads().size(),network.crossings.size());
        for(var road:network.roads.values()) {
            float maxEdge=0,maxGap=0,grade=road.path().maxGrade();
            int blocked=0,points=0,bridgePoints=0,bridgeBlocked=0;
            for(float s=4;s<road.path().length()-4;s+=4) {
                var p=road.path().at(s);var a=road.path().at(s-1);var b=road.path().at(s+1);
                Vector3 normal=new Vector3(b.z()-a.z(),0,a.x()-b.x()).nor();
                float half=p.width()*.5f;
                for(int sign:new int[]{-1,1}) {
                    float d=sign*(half-.06f),e=sign*(half+.06f);
                    maxEdge=Math.max(maxEdge,Math.abs(walking.height(p.x()+normal.x*d,p.z()+normal.z*d)
                        -walking.height(p.x()+normal.x*e,p.z()+normal.z*e)));
                }
                maxGap=Math.max(maxGap,pavement.upper(p.x(),p.z(),ground.height(p.x(),p.z()),1).y()-ground.height(p.x(),p.z()));
                boolean canEnter=walking.canEnter(p.x(),p.z());
                if(!canEnter) blocked++;
                if(network.crossing(road.design().id(),s)!=null) {bridgePoints++;if(!canEnter) bridgeBlocked++;}
                points++;
            }
            System.out.printf(Locale.ROOT,"AUDIT ROAD %s length=%.1f width=%.2f max_grade=%.4f min_radius=%.2f center_blocked=%d/%d bridge_blocked=%d/%d edge_delta=%.3f mesh_minus_ground=%.3f%n",
                road.design().id(),road.path().length(),road.standards().width(),grade,road.path().minRadius(),blocked,points,
                bridgeBlocked,bridgePoints,maxEdge,maxGap);
        }
    }

    private void cliffProbe() {
        var here=sites.get(3);
        RockProbe result=null;
        for(int z=-8;z<=8 && result==null;z++) for(int x=-8;x<=8;x++) {
            float px=here.x()+x*.5f,pz=here.z()+z*.5f,feet=ground.height(px,pz);
            if(!ground.cliffBlocks(px,pz,feet,.36f)) continue;
            var top=new Vector3(px,ground.supportHeight(px,pz)+5,pz);
            var bottom=new Vector3(px,feet-1,pz);
            result=new RockProbe(bottom,feet,rockLayers.stream().anyMatch(r->r.intersectsSegment(top,bottom)));
            System.out.println("AUDIT RAY " + raycast(new Ray(top,new Vector3(0,-1,0))));
            break;
        }
        System.out.println("AUDIT ROCK " + result);
    }

    private void shoreProbe() {
        var here=sites.get(2);
        Sample wet=null;
        float distance=Float.POSITIVE_INFINITY;
        for(int z=-20;z<=20;z++) for(int x=-20;x<=20;x++) {
            float px=here.x()+x*.5f,pz=here.z()+z*.5f;
            if(x*x+z*z>=distance || ground.waterEdge(px,pz)>=0) continue;
            distance=x*x+z*z;
            wet=sample(px,pz);
        }
        System.out.println("AUDIT BANK dry=" + sample(here.x(),here.z()) + " wet=" + wet);
    }

    private static double rss() {
        try {
            for(String line:Files.readAllLines(Path.of("/proc/self/status"))) if(line.startsWith("VmRSS:"))
                return Long.parseLong(line.split("\\s+")[1])/1024.0;
        } catch(IOException ignored) {return Double.NaN;}
        return Double.NaN;
    }

    private static double mean(double[] values) {return Arrays.stream(values).average().orElseThrow();}
    private static double p95(double[] values) {
        var sorted=values.clone();Arrays.sort(sorted);return sorted[(int)Math.ceil(sorted.length*.95)-1];
    }

    @Override public void close() {
        font.dispose();batch.dispose();shapes.dispose();
    }
}
