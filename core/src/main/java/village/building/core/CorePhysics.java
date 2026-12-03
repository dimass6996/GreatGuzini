package village.building.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static village.building.core.BuildingStandard.mm;
import static village.building.core.CoreGeometry.*;

/** Local metre-space collision queries. Visuals and asset bounds never participate. */
public final class CorePhysics {
    private static final double BUCKET=4;
    private static final double CONTACT=.004;
    private final BuildingStandard standard;
    private final World world;
    private final Map<Long,List<Body>> index=new LinkedHashMap<>();
    private final List<Portal> doors;
    private final java.util.Set<String> opened=new java.util.HashSet<>();

    public CorePhysics(BuildingStandard standard,World world) {
        this.standard=standard;
        this.world=world;
        for(Body body:world.bodies()) {
            var b=body.box();
            for(int x=bucket(b.x0());x<=bucket(b.x1());x++) for(int z=bucket(b.z0());z<=bucket(b.z1());z++)
                index.computeIfAbsent(key(x,z),ignored->new ArrayList<>()).add(body);
        }
        doors=world.portals().stream().filter(p->p.opening().passage()).toList();
    }

    private static int bucket(double x) { return (int)Math.floor(x/BUCKET); }
    private static long key(int x,int z) { return (long)x<<32 | (z & 0xFFFFFFFFL); }

    public void toggle(String opening) {
        if(!opened.remove(opening)) opened.add(opening);
    }
    public boolean open(String opening) { return opened.contains(opening); }

    public double floor(double x,double z,double previous) {
        double base=world.ground().height(x,z);
        double limit=previous+mm(standard.stepMm())+CONTACT;
        for(Body body:index.getOrDefault(key(bucket(x),bucket(z)),List.of())) {
            var b=body.box();
            if(body.walkable() && b.y1()<=limit && b.covers(x,z)) base=Math.max(base,b.y1());
        }
        for(Plane sheet:world.planes()) if(sheet.ramp() && sheet.covers(x,z)) {
            double top=sheet.bottom(x,z)+sheet.thickness();
            if(top<=limit) base=Math.max(base,top);
        }
        return base;
    }

    public boolean fits(V feet) { return fits(feet,null,true); }

    boolean fits(V feet,String ignore,boolean doors) {
        double r=standard.radius(), x=feet.x(), y=feet.y(), z=feet.z(), step=mm(standard.stepMm());
        Box actor=new Box(x-r,y+CONTACT,z-r,x+r,y+mm(standard.bodyHeightMm()),z+r);
        for(int i=bucket(actor.x0());i<=bucket(actor.x1());i++) for(int j=bucket(actor.z0());j<=bucket(actor.z1());j++) {
            for(Body b:index.getOrDefault(key(i,j),List.of())) {
                if(b.id().equals(ignore)) continue;
                if(b.walkable() && b.box().y1()<=y+step+CONTACT) continue;
                if(b.box().overlaps(actor)) return false;
            }
        }
        for(Plane sheet:world.planes()) if(!sheet.ramp() && !sheet.id().equals(ignore)) {
            double ax=Math.max(sheet.x0(),actor.x0()), az=Math.max(sheet.z0(),actor.z0());
            double bx=Math.min(sheet.x1(),actor.x1()), bz=Math.min(sheet.z1(),actor.z1());
            if(bx-ax<=EPS || bz-az<=EPS) continue;
            double low=Double.POSITIVE_INFINITY, high=Double.NEGATIVE_INFINITY;
            for(double u:new double[]{ax,(ax+bx)/2,bx}) for(double v:new double[]{az,(az+bz)/2,bz}) {
                double h=sheet.bottom(u,v);
                low=Math.min(low,h);high=Math.max(high,h+sheet.thickness());
            }
            if(low<actor.y1()-EPS && high>actor.y0()+EPS) return false;
        }
        for(Closure panel:world.closures()) {
            double lo=panel.alongX()?actor.z0():actor.x0(),hi=panel.alongX()?actor.z1():actor.x1();
            if(lo>=panel.axis()+panel.half() || hi<=panel.axis()-panel.half()) continue;
            double a=Math.max(panel.start(),panel.alongX()?actor.x0():actor.z0());
            double b=Math.min(panel.end(),panel.alongX()?actor.x1():actor.z1());
            double ridge=(panel.roof().runStart()+panel.roof().runEnd())/2;
            if(b>a && actor.y1()>panel.roof().base() && actor.y0()<Math.max(panel.top(a),Math.max(panel.top(b),
               panel.top(Math.max(a,Math.min(b,ridge)))))) return false;
        }
        if(doors) for(Portal portal:this.doors) {
            Box leaf=portal.leaf(open(portal.opening().id()));
            if(leaf!=null && leaf.overlaps(actor)) return false;
        }
        return true;
    }

    public V move(V feet,double dx,double dz) {
        int n=Math.max(1,(int)Math.ceil(Math.hypot(dx,dz)/.09));
        for(int k=0;k<n;k++) {
            V next=attempt(feet,dx/n,dz/n);
            if(next.equals(feet)) {
                feet=attempt(feet,dx/n,0);
                feet=attempt(feet,0,dz/n);
            } else feet=next;
        }
        return feet;
    }

    private V attempt(V at,double dx,double dz) {
        double x=at.x()+dx,z=at.z()+dz,y=floor(x,z,at.y());
        if(y>at.y()+mm(standard.stepMm())+CONTACT || y<at.y()-.46) return at;
        V there=new V(x,y,z);
        return fits(there)?there:at;
    }
}
