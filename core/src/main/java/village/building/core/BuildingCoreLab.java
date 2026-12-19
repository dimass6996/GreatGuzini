package village.building.core;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Intersector;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import village.dev.LabHud;
import village.dev.FlyCamera;
import village.dev.FrameCapture;
import village.dev.FrameMetrics;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static com.badlogic.gdx.Input.Keys.*;
import static village.building.core.BuildingStandard.mm;
import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;

public final class BuildingCoreLab extends ApplicationAdapter {
    private static final int WARMUP=24, SAMPLES=100;
    private static final Path SAVE=Path.of("build/building-core/blueprint.json");
    private static final Color GREEN=new Color(.30f,.93f,.64f,1), RED=new Color(1,.36f,.42f,1);
    private static final Color[] FINISHES={Color.valueOf("2d4653"),Color.valueOf("b07d5a"),Color.valueOf("b8bcc1"),Color.valueOf("272b31"),Color.valueOf("f7f5eb")};

    private record Gesture(long revision,CoreEditor.Tool tool,int variant,int level,Dir direction,Grid start,Grid end) {}
    private record Shot(String id,int sample,Vector3 position,Vector3 target,boolean debug) {}

    private final Path capture;
    private final String view;
    private final BuildingStandard standard=BuildingStandard.load();
    private final CoreEditor editor=new CoreEditor(standard);
    private final List<CoreExamples.Example> examples=CoreExamples.all(standard);
    private PerspectiveCamera camera;
    private FlyCamera fly;
    private final List<String> report=new ArrayList<>();
    private CoreSession session;
    private CorePhysics physics;
    private CoreLabRenderer renderer;
    private ShapeRenderer shapes;
    private final Matrix4 screen=new Matrix4();
    private SpriteBatch batch;
    private BitmapFont font;
    private FrameMetrics metrics;
    private int level,example,variant,finish,shotIndex,sampleFrames;
    private List<Shot> shots;
    private CoreEditor.Tool tool=CoreEditor.Tool.SELECT;
    private Grid start;
    private CoreEditor.Candidate ghost;
    private Gesture gesture;
    private CoreSession.Proposal proposal;
    private Dir direction=Dir.SOUTH;
    private boolean grid=true,debug,walking,cutaway;
    private V feet;
    private String selected,status="";
    private boolean statusError;

    public BuildingCoreLab(Path capture,String view) { this.capture=capture;this.view=view; }

    @Override public void create() {
        camera=new PerspectiveCamera(55,1280,720);
        fly=new FlyCamera(camera);
        camera.near=.04f;camera.far=115;
        shapes=new ShapeRenderer();
        batch=new SpriteBatch();
        font=LabHud.font();
        metrics=new FrameMetrics(SAMPLES);
        renderer=new CoreLabRenderer(standard,camera);
        resize(Gdx.graphics.getWidth(),Gdx.graphics.getHeight());
        Gdx.input.setInputProcessor(new InputAdapter() {
            @Override public boolean touchDown(int x,int y,int pointer,int button) {
                if(button!=Input.Buttons.LEFT || pointer!=0) return false;
                return pointerDown(x,y);
            }
            @Override public boolean touchUp(int x,int y,int pointer,int button) {
                if(button!=Input.Buttons.LEFT || pointer!=0) return false;
                return pointerUp(x,y);
            }
        });
        shots=shots();
        if(view!=null) {
            shots=shots.stream().filter(s->s.id.equals(view)).toList();
            if(shots.isEmpty()) throw new IllegalArgumentException("Unknown Building Core Lab view: "+view);
        }
        if(capture!=null || view!=null) shot(shots.getFirst());
        else load(0,false);
    }

    private void load(int number,boolean empty) {
        example=number;
        var val=examples.get(number);
        Blueprint b=empty?new Blueprint("New construction",0,0,java.util.Map.of("level-0",new Level("level-0",0)),
            java.util.Map.of(),List.of()):val.plan();
        session=new CoreSession(new CoreValidator(standard,val.ground()),b);
        level=0;selected=null;start=null;ghost=null;proposal=null;walking=false;direction=Dir.SOUTH;physics=null;
        fly.releaseLook();
        fly.view(new Vector3((float)val.x()+10,11,(float)val.z()-15),new Vector3((float)val.x(),1.5f,(float)val.z()),6);
        updateGeometry();
        say(empty?"Empty site / use Floor, then Wall":"Blueprint "+val.name(),false);
    }

    private void updateGeometry() {
        var world=session.state().world();
        CorePhysics old=physics;
        physics=new CorePhysics(standard,world);
        if(old!=null) for(Portal p:world.portals()) if(old.open(p.opening().id())) physics.toggle(p.opening().id());
        renderer.rebuild(session.plan(),world);
    }

    private void say(String text,boolean error) {status=text;statusError=error;}
    private void say(CoreValidator.Result result,String success) {
        if(result.valid()) say(success,false);
        else {
            var issue=result.issues().getFirst();
            String ids=issue.other().isBlank()?issue.element():issue.element()+" / "+issue.other();
            say(issue.code()+"  "+issue.message()+"  ["+ids+"]",true);
        }
    }

    private void mode(CoreEditor.Tool action) {tool=action;variant=0;start=null;ghost=null;proposal=null;}
    private void command(Command operation,String label) {
        var result=session.apply(operation);
        say(result.report(),label);
        if(result.valid()) updateGeometry();
    }

    private void controls() {
        var input=Gdx.input;
        if(input.isKeyJustPressed(ESCAPE)) {fly.releaseLook();start=null;mode(CoreEditor.Tool.SELECT);}
        if(input.isKeyJustPressed(LEFT)) load(Math.floorMod(example-1,examples.size()),false);
        if(input.isKeyJustPressed(RIGHT)) load((example+1)%examples.size(),false);
        if(input.isKeyJustPressed(N)) {load(example,true);mode(CoreEditor.Tool.FLOOR);}
        if(input.isKeyJustPressed(TAB)) switchWalk();
        if(input.isKeyJustPressed(G)) grid=!grid;
        if(input.isKeyJustPressed(H)) debug=!debug;
        if(input.isKeyJustPressed(K)) cutaway=!cutaway;
        if(input.isKeyJustPressed(F8)) toggleDoor();
        if(input.isKeyJustPressed(F9)) disk(true);
        if(input.isKeyJustPressed(F10)) disk(false);
        if(input.isKeyJustPressed(V)) say(session.ready(),"Rooms and connected levels are reachable");
        if(walking) {
            fly.update(Gdx.graphics.getDeltaTime(),walkSurface());
            return;
        }
        if(input.isKeyJustPressed(LEFT_BRACKET) && level>0) { level--;start=null; }
        if(input.isKeyJustPressed(RIGHT_BRACKET) && level<standard.maxLevel()) {
            int target=level+1;
            if(session.plan().all(Level.class).stream().anyMatch(l->l.number()==target)) level=target;
            else {
                command(editor.level(session.plan(),target),"Level "+target+" created");
                if(!statusError) level=target;
            }
            start=null;
        }
        if(input.isKeyJustPressed(U) || input.isKeyPressed(CONTROL_LEFT) && input.isKeyJustPressed(Z))
            history(false);
        if(input.isKeyJustPressed(Y)) history(true);
        if(input.isKeyJustPressed(R)) direction=direction.right();
        if(input.isKeyJustPressed(F)) variant=(variant+1)%variants();
        if(input.isKeyJustPressed(X) && selected!=null) command(Command.delete(session.plan(),selected),"Removed "+selected);
        if(input.isKeyJustPressed(P)) paint();
        if(input.isKeyJustPressed(J)) bands();
        if(input.isKeyJustPressed(M)) nativeFrame();
        int[] keys={NUM_1,NUM_2,NUM_3,NUM_4,NUM_5,NUM_6,NUM_7,NUM_8,NUM_9,NUM_0,B};
        for(int i=0;i<keys.length;i++) if(input.isKeyJustPressed(keys[i])) mode(CoreEditor.Tool.values()[i]);
        fly.update(Gdx.graphics.getDeltaTime());
        if(input.isCursorCatched()) {start=null;ghost=null;proposal=null;return;}
        updatePreview(input.getX(),input.getY());
    }

    private boolean pointerDown(int x,int y) {
        if(walking || Gdx.input.isCursorCatched()) return false;
        if(y<58) {
            if(y>=32) {
                int i=(int)(x/(Gdx.graphics.getWidth()/(float)CoreEditor.Tool.values().length));
                if(i>=0 && i<CoreEditor.Tool.values().length) mode(CoreEditor.Tool.values()[i]);
            }
            return true;
        }
        if(tool==CoreEditor.Tool.SELECT) {select(x,y);return true;}
        if(!singleClick()) start=cursor(x,y);
        updatePreview(x,y);
        if(singleClick()) commitPreview();
        return true;
    }

    private boolean pointerUp(int x,int y) {
        if(walking || Gdx.input.isCursorCatched() || start==null) return false;
        updatePreview(x,y);
        commitPreview();
        start=null;ghost=null;proposal=null;
        return true;
    }

    private boolean singleClick() {return tool==CoreEditor.Tool.OPENING || tool==CoreEditor.Tool.STAIR;}
    private void updatePreview(int x,int y) {
        if(y<58 || y>=Gdx.graphics.getHeight()-64 || tool==CoreEditor.Tool.SELECT) {
            ghost=null;proposal=null;return;
        }
        Grid hover=tool==CoreEditor.Tool.OPENING?wallCursor(x,y):cursor(x,y);
        if(hover==null) {ghost=null;proposal=null;return;}
        Grid a=start==null?hover:start;
        Grid b=start==null && !singleClick()?hover.add(tool==CoreEditor.Tool.WALL?2:1,tool==CoreEditor.Tool.WALL?0:1):hover;
        var current=new Gesture(session.plan().revision(),tool,variant,level,direction,a,b);
        if(ghost==null || !current.equals(gesture)) {
            gesture=current;
            ghost=editor.gesture(session,tool,variant,level,direction,a,b);
            proposal=ghost.command()==null?null:session.preview(ghost.command());
        }
    }

    private void commitPreview() {
        if(ghost==null) return;
        if(ghost.command()==null) say(ghost.description(),true);
        else command(ghost.command(),ghost.description()+" placed");
    }

    private int variants() {
        return switch(tool) {
            case OPENING->4;case FLOOR,ROOF,ANNEX->3;case WALL,STAIR,ACCESS->2;default->1;
        };
    }

    private Grid wallCursor(int screenX,int screenY) {
        var ray=camera.getPickRay(screenX,screenY);
        Grid result=null;
        double distance=camera.far;
        double base=standard.y(session.plan().elevationMm(),level);
        for(Wall wall:session.plan().all(Wall.class)) {
            if(wall.level()!=level) continue;
            boolean x=wall.edge().alongX();
            double component=x?ray.direction.z:ray.direction.x;
            if(Math.abs(component)<.00001) continue;
            double coord=standard.m(x?wall.edge().a().z():wall.edge().a().x());
            double t=(coord-(x?ray.origin.z:ray.origin.x))/component;
            if(t<0 || t>=distance) continue;
            double y=ray.origin.y+t*ray.direction.y;
            if(y<base-.03 || y>base+standard.clear()+.03) continue;
            double along=x?ray.origin.x+t*ray.direction.x:ray.origin.z+t*ray.direction.z;
            Grid g=x?new Grid(standard.tick(along),wall.edge().a().z()):new Grid(wall.edge().a().x(),standard.tick(along));
            if(wall.edge().has(g)) {result=g;distance=t;}
        }
        return result==null?cursor(screenX,screenY):result;
    }

    private Grid cursor(int screenX,int screenY) {
        var ray=camera.getPickRay(screenX,screenY);
        if(Math.abs(ray.direction.y)<.00001) return null;
        double distance=(standard.y(session.plan().elevationMm(),level)-ray.origin.y)/ray.direction.y;
        if(distance<0 || distance>camera.far) return null;
        return new Grid(standard.tick(ray.origin.x+distance*ray.direction.x),standard.tick(ray.origin.z+distance*ray.direction.z));
    }

    private void select(int x,int y) {
        var ray=camera.getPickRay(x,y);
        var at=new Vector3();
        double nearest=Double.POSITIVE_INFINITY;
        selected=null;
        for(var body:session.state().world().bodies()) {
            if(body.box().y0()>clipHeight() || !Intersector.intersectRayBounds(ray,bounds(body.box()),at)) continue;
            double distance=at.dst2(ray.origin);
            if(distance<nearest) {nearest=distance;selected=body.id();}
        }
        for(var p:session.state().world().portals()) {
            if(!Intersector.intersectRayBounds(ray,bounds(p.hall(0,p.half())),at)) continue;
            double distance=at.dst2(ray.origin);
            if(distance<nearest) {nearest=distance;selected=p.opening().id();}
        }
        for(var sheet:session.state().world().planes()) {
            Box box=new Box(sheet.x0(),sheet.base(),sheet.z0(),sheet.x1(),sheet.base()+sheet.rise()+sheet.thickness(),sheet.z1());
            if(box.y0()>clipHeight() || !Intersector.intersectRayBounds(ray,bounds(box),at)) continue;
            double distance=at.dst2(ray.origin);
            if(distance<nearest) {nearest=distance;selected=sheet.id();}
        }
        say(selected==null?"Select a visible component":"Selected "+selected+" / X delete / P paint",false);
    }

    private static BoundingBox bounds(Box b) {
        return new BoundingBox(vector(b.x0(),b.y0(),b.z0()),vector(b.x1(),b.y1(),b.z1()));
    }
    private static Vector3 vector(double x,double y,double z) { return new Vector3((float)x,(float)y,(float)z); }

    private void paint() {
        var p=session.plan(); var e=p.elements().get(selected);
        if(e==null) return;
        var slots=ArtContract.slots(e);
        if(slots.isEmpty()) return;
        Slot slot=slots.getFirst();
        if(Gdx.input.isKeyPressed(SHIFT_LEFT) && slots.size()>1) slot=slots.get(1);
        String rgb=String.format("%06x",Color.rgba8888(FINISHES[finish++%FINISHES.length])>>>8);
        command(new Command(p.revision(),List.of(),Set.of(),List.of(new Paint(e.id(),slot,rgb)),null),"Changed "+e.id()+" / "+slot);
    }

    private void bands() {
        Blueprint p=session.plan();
        Wall wall=p.get(selected,Wall.class);
        if(wall==null || !wall.exterior()) {say("Select an exterior wall for facade bands",true);return;}
        boolean x=wall.edge().alongX();
        int plane=x?wall.edge().a().z():wall.edge().a().x();
        Grid a=wall.edge().at(Math.min(1,wall.edge().length()-1)),b=x?a.add(0,-1):a.add(-1,0);
        int side=session.state().world().floors().getOrDefault(wall.level(),java.util.Map.of()).containsKey(b)?1:-1;
        var layers=new ArrayList<>(p.graphics());
        int shift=500+standard.tickMm()*(x?wall.edge().a().x():wall.edge().a().z())/2;
        for(var existing:p.graphics()) if(existing.xAxis()==x && existing.planeTick()==plane && existing.side()==side) {
            layers.remove(existing);shift=existing.phaseMm()+250;break;
        }
        layers.add(new Bands(x,plane,side,3,48,shift,710,270,"f7f5ef"));
        command(new Command(p.revision(),List.of(),Set.of(),List.of(new Paint(wall.id(),Slot.EXTERIOR,"272b31")),layers),
            "Facade graphics positioned in building coordinates");
    }

    private void nativeFrame() {
        Blueprint p=session.plan();
        var o=p.get(selected,Opening.class);
        if(o==null) {say("Select a window opening first",true);return;}
        for(Insert i:p.all(Insert.class)) if(i.opening().equals(o.id())) {
            command(Command.delete(p,i.id()),"Native frame removed; aperture unchanged");return;
        }
        command(Command.place(p,new Insert(o.id()+"-frame",o.id(),ArtContract.WINDOW_ASSET)),"Native frame installed");
    }

    private void history(boolean redo) {
        if(redo?session.redo():session.undo()) {
            updateGeometry();selected=null;
            level=Math.min(level,session.plan().all(Level.class).stream().mapToInt(Level::number).max().orElse(0));
            say(redo?"Redo":"Undo",false);
        }
    }

    private void disk(boolean save) {
        try {
            if(save) {
                BlueprintIO.save(SAVE,session.plan(),example==4?"slope":"flat");
                say("Saved "+SAVE,false);
            } else {
                var saved=BlueprintIO.loadWithSite(SAVE);
                int site="slope".equals(saved.site())?4:0;
                var candidate=new CoreValidator(standard,examples.get(site).ground()).inspect(saved.plan(),false);
                if(!candidate.valid()) {say(candidate,"");return;}
                load(site,false);
                var result=session.replace(saved.plan());
                say(result,"Restored "+saved.plan().id());updateGeometry();
            }
        } catch(IOException | RuntimeException error) {say("File error: "+error.getMessage(),true);}
    }

    private void switchWalk() {
        start=null;ghost=null;proposal=null;
        if(walking) {
            fly.toggleEyeLevel((float)feet.y());walking=false;return;
        }
        double x=camera.position.x,z=camera.position.z;
        double y=physics.floor(x,z,camera.position.y-mm(standard.eyeMm()));
        V at=new V(x,y,z);
        if(!physics.fits(at)) {say("Move the camera over a clear floor or outdoors",true);return;}
        feet=at;walking=true;fly.toggleEyeLevel((float)y);fly.ground((float)y);
        say("Walk / right mouse or C to look / F8 door",false);
    }

    private FlyCamera.EyeSurface walkSurface() {
        return new FlyCamera.EyeSurface() {
            @Override public float height(float x,float z) {return (float)feet.y();}
            @Override public boolean canTraverse(float x,float z,float tx,float tz) {
                var there=physics.move(new V(x,feet.y(),z),tx-x,tz-z);
                if(Math.hypot(there.x()-tx,there.z()-tz)>.002) return false;
                feet=there;return true;
            }
        };
    }

    private void toggleDoor() {
        var opened=session.state().world().portals().stream().filter(p->p.opening().passage())
            .min(java.util.Comparator.comparingDouble(p->distanceTo(p.point((p.start()+p.end())/2,p.bottom()+1,0))));
        if(opened.isEmpty() || distanceTo(opened.get().point((opened.get().start()+opened.get().end())/2,opened.get().bottom()+1,0))>16) {
            say("Move within 4 m of a door",true);return;
        }
        Portal portal=opened.get();
        physics.toggle(portal.opening().id());
        say(physics.open(portal.opening().id())?"Door opened":"Door closed",false);
    }

    private double distanceTo(V a) { return camera.position.dst2((float)a.x(),(float)a.y(),(float)a.z()); }

    @Override public void render() {
        if(capture==null) controls();
        metrics.startFrame();
        Gdx.gl.glClearColor(.73f,.80f,.85f,1);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT|GL20.GL_DEPTH_BUFFER_BIT);
        renderer.draw(camera,(float)clipHeight());
        overlay();
        hud();
        if(capture!=null) {Gdx.gl.glFinish();capture();}
    }

    private void overlay() {
        var world=session.state().world();
        shapes.setProjectionMatrix(camera.combined);
        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA);
        Gdx.gl.glDepthMask(false);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        for(Portal p:world.portals()) if(p.opening().passage()) {
            Box leaf=p.leaf(physics.open(p.opening().id()));
            if(leaf==null || leaf.y0()>clipHeight()) continue;
            shapes.setColor(.39f,.49f,.55f,.87f);
            drawBox(leaf);
        }
        if(ghost!=null) {
            Color c=isGhostValid()?GREEN:RED;
            shapes.setColor(c.r,c.g,c.b,.26f);
            ghost.bounds().forEach(this::drawBox);
        }
        shapes.end();
        shapes.begin(ShapeRenderer.ShapeType.Line);
        if(grid && !walking) drawGrid();
        if(debug) {
            shapes.setColor(.36f,.93f,1,.46f);
            for(Body body:world.bodies()) if(body.function()!=Function.FOOTING) drawBox(body.box());
            for(Portal p:world.portals()) drawBox(p.hall(0,p.half()+.015));
            shapes.setColor(1,.72f,.28f,.8f);
            for(Claim claim:world.claims()) drawBox(claim.box());
            for(Point point:world.points()) {
                V q=point.at();
                drawBox(new Box(q.x()-.045,q.y()-.045,q.z()-.045,q.x()+.045,q.y()+.045,q.z()+.045));
            }
        }
        if(selected!=null) {
            shapes.setColor(.96f,.80f,.31f,1);
            world.bodies().stream().filter(b->b.id().equals(selected)).forEach(b->drawBox(b.box().extendXZ(.012)));
        }
        if(ghost!=null) {shapes.setColor(isGhostValid()?GREEN:RED);ghost.bounds().forEach(this::drawBox);}
        shapes.end();
        Gdx.gl.glDepthMask(true);
    }

    private double clipHeight() {
        return cutaway && !walking?standard.y(session.plan().elevationMm(),level)+standard.clear()-.015:10000;
    }

    private boolean isGhostValid() {return proposal!=null && proposal.valid();}
    private void drawGrid() {
        var center=examples.get(example);
        double y=standard.y(session.plan().elevationMm(),level)+.012;
        int fromX=standard.tick(center.x())-34,fromZ=standard.tick(center.z())-32;
        for(int i=0;i<=68;i++) {
            boolean major=(fromX+i)%standard.majorTicks()==0;
            shapes.setColor(.22f,.38f,.46f,major?.43f:.17f);
            float x=(float)standard.m(fromX+i);
            shapes.line(x,(float)y,(float)standard.m(fromZ),x,(float)y,(float)standard.m(fromZ+64));
        }
        for(int i=0;i<=64;i++) {
            boolean major=(fromZ+i)%standard.majorTicks()==0;
            shapes.setColor(.22f,.38f,.46f,major?.43f:.17f);
            float z=(float)standard.m(fromZ+i);
            shapes.line((float)standard.m(fromX),(float)y,z,(float)standard.m(fromX+68),(float)y,z);
        }
    }

    private void drawBox(Box b) {
        shapes.box((float)b.x0(),(float)b.y0(),(float)b.z1(),(float)(b.x1()-b.x0()),(float)(b.y1()-b.y0()),(float)(b.z1()-b.z0()));
    }

    private void hud() {
        var layout = LabHud.current();
        float w = layout.width(), h = layout.height();
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
        shapes.setProjectionMatrix(layout.project(screen));
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(.065f,.12f,.16f,.94f);shapes.rect(0,h-58,w,58);shapes.rect(0,0,w,64);
        float tab=w/(float)CoreEditor.Tool.values().length;
        if(!walking) {
            shapes.setColor(.16f,.37f,.42f,1);shapes.rect(tool.ordinal()*tab,h-54,tab-3,23);
        }
        shapes.end();
        batch.setProjectionMatrix(screen);
        batch.begin();
        font.setColor(Color.WHITE);
        font.draw(batch,"VILLAGE / BUILDING CORE     "+session.plan().id()+"     ["+level+"]    "+(walking?"WALK":"EDIT")
            +"    "+Gdx.graphics.getFramesPerSecond()+" FPS   "+metrics.drawCalls()+" draws",13,h-8);
        String[] tools={"1 Select","2 Wall","3 Floor","4 Opening","5 Stair","6 Roof","7 Annex","8 Void","9 Guard","0 Access","B Resize"};
        if(!walking) for(int i=0;i<tools.length;i++) font.draw(batch,tools[i],i*tab+8,h-35);
        if(ghost!=null) {
            font.setColor(isGhostValid()?GREEN:RED);
            String hint=proposal!=null && !proposal.valid()?proposal.report().issues().getFirst().code()+" / "
                +proposal.report().issues().getFirst().message():ghost.description();
            font.draw(batch,hint,13,57);
        } else {
            font.setColor(statusError?RED:GREEN);
            font.draw(batch,status,13,57);
        }
        font.setColor(.79f,.86f,.91f,1);
        font.draw(batch,walking?"WASD walk   RMB or C look   F8 toggle nearby door   Tab fly":
            "Drag or click   F variant   R "+direction+"   [ ] levels   X delete   U/Y undo/redo   V verify   Tab walk",13,35);
        font.draw(batch,"Arrows samples   N new   G grid   H diagnostics   K cutaway   P/Shift-P paint   J bands   M native window   F9/F10 save/load",13,17);
        batch.end();
    }

    @Override public void resize(int width,int height) {
        camera.viewportWidth=width;camera.viewportHeight=height;camera.update();
    }

    @Override public void dispose() {
        renderer.close();
        shapes.dispose();batch.dispose();font.dispose();metrics.close();
    }

    private List<Shot> shots() {
        return List.of(
            shot("a-cottage",0,15,8,-11,5,1.7,4,false),
            shot("b-two-storeys",1,16,10,-13,6,2.4,4,false),
            shot("c-l-plan",2,17,14,18,4,0,5,false),
            shot("d-modern",3,6.8,5.6,-14,6.2,2,2,false),
            shot("e-estate-slope",4,19,10,-14,6,1.8,3,false),
            shot("b-stair-interior",1,7.2,1.65,.85,6.7,2.5,6.4,false),
            shot("d-landing-diagnostics",3,7.0,2.55,1.2,5.1,2.6,4.7,true),
            shot("a-native-window",0,5.32,1.9,-2.45,5.42,1.68,0,false),
            shot("resize-valid",0,15,8,-11,6,1.8,4,false),
            shot("new-editor-build",0,12,8,-9,3.8,1.4,3,true),
            shot("partition-rejected",0,12,8,-10,5,1.5,3,true),
            shot("b-upper-walk",1,6.7,4.65,7,5.1,4.48,1.5,false));
    }
    private static Shot shot(String id,int sample,double x,double y,double z,double X,double Y,double Z,boolean debug) {
        return new Shot(id,sample,vector(x,y,z),vector(X,Y,Z),debug);
    }

    private void shot(Shot shot) {
        load(shot.sample,false);
        mode(CoreEditor.Tool.SELECT);
        fly.view(shot.position,shot.target,6);debug=shot.debug;grid=debug;
        if(shot.id.equals("resize-valid")) {
            var action=editor.gesture(session,CoreEditor.Tool.RESIZE,0,0,Dir.SOUTH,new Grid(8,7),new Grid(23,16));
            command(action.command(),"Live resize accepted: +1.5 m, walls and roof updated");
            if(statusError) throw new IllegalStateException(status);
        } else if(shot.id.equals("new-editor-build")) {
            Grid a=new Grid(0,0),b=new Grid(14,12),east=new Grid(14,0),west=new Grid(0,12);
            load(0,true);
            fly.view(shot.position,shot.target,6);debug=true;grid=true;
            runGesture(CoreEditor.Tool.FLOOR,0,a,b);
            runGesture(CoreEditor.Tool.WALL,0,a,east);
            runGesture(CoreEditor.Tool.WALL,0,east,b);
            runGesture(CoreEditor.Tool.WALL,0,west,b);
            runGesture(CoreEditor.Tool.WALL,0,a,west);
            runGesture(CoreEditor.Tool.OPENING,2,new Grid(4,0),new Grid(4,0));
            runGesture(CoreEditor.Tool.ROOF,1,a,b);
            session.ready().requireValid();
            if(!session.undo() || !session.redo()) throw new IllegalStateException("Editor history did not restore roof");
            Blueprint built=session.plan();
            try {
                Path proof=Path.of("build/building-core/verified-editor-example.json");
                BlueprintIO.save(proof,built,"flat");
                var original=BlueprintIO.load(proof);
                if(!built.equals(original)) throw new IllegalStateException("Saved editor blueprint changed");
                session.replace(original).requireValid();
                updateGeometry();
            } catch(IOException error) {
                throw new java.io.UncheckedIOException(error);
            }
            say("Built from empty site, checked rooms, undo / redo and saved / reloaded",false);
        } else if(shot.id.equals("partition-rejected")) {
            var wall=new Wall("bad-partition",0,new Edge(new Grid(11,0),new Grid(11,5)),false);
            ghost=CoreEditor.build(session.plan(),wall,new Box(5.43,0,0,5.57,2.75,2.5),"Partition intersects a real window");
            proposal=session.preview(ghost.command());
            if(proposal.valid()) throw new IllegalStateException("Expected invalid partition");
            say(proposal.report(),"");
        } else if(shot.id.equals("b-upper-walk")) {
            var stair=session.state().world().stairs().get("main-stair");
            V arrived=walkStair(physics,stair);
            if(Math.abs(arrived.y()-stair.top().y())>.001) throw new IllegalStateException("Stair walk stopped at "+arrived);
            fly.view(vector(arrived.x(),arrived.y()+mm(standard.eyeMm()),arrived.z()),shot.target,4);
            say("Character walked from ground floor to upper landing along real collision",false);
        }
        sampleFrames=0;metrics.reset();
    }

    private void runGesture(CoreEditor.Tool tool,int variant,Grid a,Grid b) {
        mode(tool);
        this.variant=variant;
        double height=tool==CoreEditor.Tool.OPENING?1:0;
        var start=screenPoint(a,height);
        var end=screenPoint(b,height);
        long revision=session.plan().revision();
        var input=Gdx.input.getInputProcessor();
        input.touchDown((int)start.x,(int)start.y,0,Input.Buttons.LEFT);
        input.touchUp((int)end.x,(int)end.y,0,Input.Buttons.LEFT);
        if(revision==session.plan().revision()) throw new IllegalStateException(tool+": "+status);
    }

    private Vector3 screenPoint(Grid a,double height) {
        Vector3 p=camera.project(vector(standard.m(a.x()),height,standard.m(a.z())));
        return p.set(Math.round(p.x),Gdx.graphics.getHeight()-Math.round(p.y),p.z);
    }

    static V walkStair(CorePhysics physics,StairLayout layout) {
        V position=layout.bottom();
        for(V goal:layout.samples()) position=physics.move(position,goal.x()-position.x(),goal.z()-position.z());
        return position;
    }

    private void capture() {
        if(sampleFrames++<WARMUP) return;
        if(!metrics.addFrame(Gdx.graphics.getDeltaTime()*1000.0)) return;
        Shot current=shots.get(shotIndex);
        FrameCapture.save(capture.resolve(current.id+".png"));
        var result=metrics.summary();
        report.add(String.format(Locale.ROOT,"%s,%d,%.1f,%.3f,%.3f,%d,%d,%d,%d,%d,%d",current.id,session.plan().elements().size(),
            1000/result.meanMs(),result.meanMs(),result.p95Ms(),result.minimumDraws(),result.maximumDraws(),
            renderer.triangles(),renderer.visible(),renderer.vertexBytes(),renderer.uploads()));
        if(++shotIndex<shots.size()) {shot(shots.get(shotIndex));return;}
        try {
            var rows=new ArrayList<String>();
            rows.add("view,elements,fps,mean_ms,p95_ms,min_draws,max_draws,constructive_triangles,visible_chunks,vertex_bytes,uploaded_chunks_on_edit");
            rows.addAll(report);
            Files.write(capture.resolve("metrics.csv"),rows);
            Files.writeString(capture.resolve("hardware.txt"),Gdx.gl.glGetString(GL20.GL_RENDERER)+"\n"+Gdx.gl.glGetString(GL20.GL_VERSION)
                +"\n"+Gdx.graphics.getBackBufferWidth()+" x "+Gdx.graphics.getBackBufferHeight()+"\n"
                +WARMUP+" warmup, "+SAMPLES+" measured frames per camera; glFinish per frame, VSync and frame limit disabled.\n");
        } catch(IOException error) {throw new java.io.UncheckedIOException(error);}
        Gdx.app.exit();
    }
}
