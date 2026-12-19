package village.building.core;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Vector3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static village.building.core.Construction.*;
import static village.building.core.CoreGeometry.*;
import static village.building.core.PlayCatalog.*;

final class ModuleDiagnostics {
    private ModuleDiagnostics() {}

    static void draw(ShapeRenderer lines,Camera camera,BuildingStandard s,Blueprint plan,World world,
                     PlayConstruction.Preview preview,V feet,int mode,boolean overhead,List<PlaySnaps.Snap> sockets) {
        Stair candidate=preview==null || preview.command()==null?null:preview.command().put().stream()
            .filter(Stair.class::isInstance).map(Stair.class::cast).findFirst().orElse(null);
        if(mode==0 && candidate==null) return;
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA);
        if(overhead || mode==3) Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glDepthMask(false);
        lines.setProjectionMatrix(camera.combined);
        lines.begin(ShapeRenderer.ShapeType.Line);
        if(mode!=0) grid(lines,s,plan,feet,mode>=2);
        if(mode==3) {
            for(StairLayout stair:world.stairs().values()) stair(lines,s,stair,true);
            lines.setColor(.2f,.74f,1,.36f);
            for(Body body:world.bodies()) if(body.function()!=Function.FOOTING &&
                (body.function()!=Function.SLAB || overhead)) wire(lines,body.box());
            lines.setColor(1,.82f,.28f,.8f);
            for(Point p:world.points()) mark(lines,p.at(),.06f);
            for(PlaySnaps.Snap point:sockets) mark(lines,point.at(),.07f);
            links(lines,s,plan,world);
        }
        if(candidate!=null) {
            Blueprint data=preview.proposal()==null?plan:preview.proposal().candidate();
            StairLayout shape=new CoreGeometry(s,world.ground()).stair(data,candidate);
            stair(lines,s,shape,mode==3);
            if(!preview.allowed() && preview.proposal()!=null) {
                lines.setColor(1,.31f,.29f,.95f);
                preview.proposal().report().issues().stream().filter(i->i.code().equals("STAIR_HEADROOM") && !i.other().isBlank())
                    .findFirst().ifPresent(i->world.bodies().stream().filter(b->b.id().equals(i.other()))
                        .forEach(b->wire(lines,b.box())));
            }
        }
        lines.end();
        Gdx.gl.glDepthMask(true);
    }

    private static void grid(ShapeRenderer render,BuildingStandard s,Blueprint plan,V player,boolean fine) {
        int f=Math.max(0,(int)Math.floor((player.y()+.025-s.y(plan.elevationMm(),0))/s.storey()));
        float y=(float)s.y(plan.elevationMm(),f)+.018f;
        int k=module(s),step=fine?half(s):k;
        for(int t=-PLOT_TICKS;t<=PLOT_TICKS;t+=step) {
            float at=(float)s.m(t), lim=(float)s.m(PLOT_TICKS);
            boolean major=t%k==0;
            render.setColor(.17f,.38f,.46f,major?.84f:.44f);
            render.line(at,y,-lim,at,y,lim);
            render.line(-lim,y,at,lim,y,at);
        }
    }

    private static void stair(ShapeRenderer lines,BuildingStandard s,StairLayout layout,boolean all) {
        Stair flight=layout.stair();
        if(flight.bay()==StairBay.TECHNICAL) return;
        Area a=ModuleStairs.footprint(s,flight.start(),flight.dir(),flight.bay());
        float y=(float)layout.bottom().y()+.023f;
        int h=half(s);
        lines.setColor(.98f,.77f,.28f,.91f);
        for(int x=a.x();x<=a.east();x+=h)
            lines.line((float)s.m(x),y,(float)s.m(a.z()),(float)s.m(x),y,(float)s.m(a.south()));
        for(int z=a.z();z<=a.south();z+=h)
            lines.line((float)s.m(a.x()),y,(float)s.m(z),(float)s.m(a.east()),y,(float)s.m(z));
        V entry=layout.bottom(),exit=layout.top();
        lines.setColor(.52f,1,.62f,1);mark(lines,entry,.22f);
        lines.setColor(.35f,.86f,1,1);mark(lines,exit,.22f);
        lines.setColor(1,.87f,.49f,1);
        V last=entry;
        for(V p:layout.samples()) {segment(lines,last,p,.075);last=p;}
        if(all) {
            lines.setColor(1,.67f,.23f,.54f);
            for(Claim c:layout.clear()) wire(lines,c.box());
        }
    }

    private static void links(ShapeRenderer render,BuildingStandard s,Blueprint plan,World world){
        Map<String,V> anchors=new HashMap<>();
        for(Body b:world.bodies()) {
            Box q=b.box();
            anchors.putIfAbsent(b.id(),new V((q.x0()+q.x1())/2,q.y1(),(q.z0()+q.z1())/2));
        }
        for(Portal p:world.portals()) anchors.put(p.opening().id(),p.point((p.start()+p.end())/2,(p.bottom()+p.top())/2,0));
        for(Plane p:world.planes()) anchors.putIfAbsent(p.id(),new V((p.x0()+p.x1())/2,p.base()+p.rise(),(p.z0()+p.z1())/2));
        for(Piece p:plan.all(Piece.class)) anchors.put(p.id(),new V(s.m(p.anchor().x()),s.y(plan.elevationMm(),p.level())+.09,s.m(p.anchor().z())));
        render.setColor(.8f,.55f,1,.50f);
        for(Element e:plan.elements().values()) {
            V a=anchors.get(e.id());
            if(a==null) continue;
            for(String dependency:e.depends()) {
                V b=anchors.get(dependency);
                if(b!=null) segment(render,a,b,.035);
            }
        }
    }

    private static void segment(ShapeRenderer lines,V a,V b,double up) {
        lines.line(vector(a.x(),a.y()+up,a.z()),vector(b.x(),b.y()+up,b.z()));
    }
    private static void mark(ShapeRenderer lines,V p,float r) {
        lines.line((float)p.x()-r,(float)p.y()+.025f,(float)p.z(),(float)p.x()+r,(float)p.y()+.025f,(float)p.z());
        lines.line((float)p.x(),(float)p.y()+.025f,(float)p.z()-r,(float)p.x(),(float)p.y()+.025f,(float)p.z()+r);
    }
    private static Vector3 vector(double x,double y,double z){return new Vector3((float)x,(float)y,(float)z);}
    private static void wire(ShapeRenderer lines,Box b) {
        lines.box((float)b.x0(),(float)b.y0(),(float)b.z1(),(float)(b.x1()-b.x0()),(float)(b.y1()-b.y0()),(float)(b.z1()-b.z0()));
    }
}
