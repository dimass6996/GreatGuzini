package village.building.core;

import static village.building.core.BuildingStandard.mm;
import static village.building.core.CoreGeometry.*;

final class PlayPlayer {
    static final double WALK=3.35,RUN=5.45,JUMP=5.1,GRAVITY=18.5;
    private final BuildingStandard standard;
    private CorePhysics physics;
    private V feet;
    private double verticalSpeed;
    private boolean grounded;
    private java.util.function.BiPredicate<V,V> traversal;

    PlayPlayer(BuildingStandard standard,CorePhysics physics,V feet) {
        this.standard=standard;this.physics=physics;this.feet=feet;
        grounded=Math.abs(physics.floor(feet.x(),feet.z(),feet.y())-feet.y())<.015;
    }
    void physics(CorePhysics current) {physics=current;}
    void traversal(java.util.function.BiPredicate<V,V> rule) {traversal=rule;}
    V feet() {return feet;}
    V eye() {return new V(feet.x(),feet.y()+mm(standard.eyeMm()),feet.z());}
    boolean grounded() {return grounded;}

    void move(double dx,double dz,double dt,boolean jump) {
        dt=Math.min(.05,Math.max(0,dt));
        if(jump && grounded) {verticalSpeed=JUMP;grounded=false;}
        int steps=Math.max(1,(int)Math.ceil(dt*120));
        for(int i=0;i<steps;i++) {
            double q=dt/steps;
            horizontal(dx*q,dz*q);
            if(!grounded) {
                verticalSpeed-=GRAVITY*q;
                double next=feet.y()+verticalSpeed*q;
                double support=physics.floor(feet.x(),feet.z(),feet.y()-mm(standard.stepMm())+.008);
                if(verticalSpeed<0 && next<=support && support<=feet.y()+.02) {
                    var stand=new V(feet.x(),support,feet.z());
                    if(physics.fits(stand)) {feet=stand;grounded=true;verticalSpeed=0;}
                } else {
                    V trial=new V(feet.x(),next,feet.z());
                    if(physics.fits(trial)) feet=trial;
                    else verticalSpeed=0;
                }
            }
        }
    }

    private void horizontal(double dx,double dz) {
        if(!tryMove(dx,dz)) {tryMove(dx,0);tryMove(0,dz);}
    }

    private boolean tryMove(double dx,double dz) {
        double x=feet.x()+dx,z=feet.z()+dz;
        if(traversal==null) {x=Math.clamp(x,-25.5,26);z=Math.clamp(z,-25,27);}
        double y=feet.y();
        double floor=physics.floor(x,z,y);
        if(grounded && floor>y+.244) return false;
        if(grounded && floor>=y-.25) y=floor;
        var ahead=new V(x,y,z);
        if(!physics.fits(ahead) || traversal!=null && !traversal.test(feet,ahead)) return false;
        if(grounded && floor<y-.25) grounded=false;
        feet=ahead;
        return true;
    }
}
