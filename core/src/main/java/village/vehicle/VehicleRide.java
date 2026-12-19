package village.vehicle;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import village.character.VehicleAvatars;
import village.physics.PhysicsPose;
import village.physics.PhysicsWorld;

import java.util.ArrayList;
import java.util.Map;

/** Seats, visual rig and payload attached to one dynamic car. */
public final class VehicleRide implements AutoCloseable {
    private static final float[] CARGO_OPTIONS={0,100,300};
    final VehicleDynamics dynamics;
    final VehicleVisual visual;
    final VehicleDefinition definition;
    private final PhysicsWorld world;
    final VehicleAvatars.Person[] occupants;
    final VehicleAvatars.SeatResult[] results;
    final Matrix4 pose=new Matrix4();
    private final VehicleSeatFit.Fit[] fits;
    private VehicleControlFit.Controls driverMount;
    private final int driver;
    private int cargoOption,cargoPosition;
    private float lastSteer;
    private boolean refit=true,massDirty;
    VehicleDoors doors;
    boolean engine;
    private float lastSpeed,fore,bob,roll,headYaw,headPitch;
    private float seatLook,seatPitch,handleWeight;
    private final Vector3 insideHandle=new Vector3();

    void insideHandle(Vector3 point,float weight) {
        if (point!=null) insideHandle.set(point);
        handleWeight=weight;
    }

    public static VehicleRide interactive(PhysicsWorld world,Vector3 position,float yaw) {
        var definition=VehicleDefinition.load(com.badlogic.gdx.Gdx.files.classpath("vehicle-lab/vaz2106.json"));
        var drive=VehicleDriveSpec.load(com.badlogic.gdx.Gdx.files.classpath("vehicle-physics/vaz2106-drive.json"));
        var material=RoadSurface.load(com.badlogic.gdx.Gdx.files.classpath("vehicle-physics/road-surfaces.json"));
        return new VehicleRide(world,definition,drive,material,PhysicsPose.rotated(position.x,position.y,position.z,Vector3.Y,yaw),0,0,true);
    }

    public com.badlogic.gdx.graphics.g3d.RenderableProvider renderable() { return visual; }

    public Vector3 approach(int seat,Vector3 out) {
        var door=doors.at(seat);
        var entry=door.seat.entry();
        return out.set(door.side*1.95f,.045f,entry.z()).mul(dynamics.physicsTransform(new Matrix4()));
    }

    public float speed() { return dynamics.signedSpeed(); }
    public int collisionId() { return dynamics.id(); }

    /** Diagnostic only. Dynamic items already transmit their weight through contacts. */
    public VehicleCargo.Summary cargoSummary() {
        return VehicleCargo.measure(world,dynamics.physicsTransform(new Matrix4()),definition.cargo());
    }

    void look(float yaw,float pitch) {
        seatLook=yaw;
        seatPitch=pitch;
    }

    void tick(VehicleDynamics.Input input) {
        refreshMass();
        if (doors!=null) doors.step();
        dynamics.tick(input);
    }

    VehicleRide(PhysicsWorld world,VehicleDefinition definition,VehicleDriveSpec spec,Map<String,RoadSurface> materials,
                PhysicsPose spawn,int lod,int paint) {
        this(world,definition,spec,materials,spawn,lod,paint,false);
    }

    VehicleRide(PhysicsWorld world,VehicleDefinition definition,VehicleDriveSpec spec,Map<String,RoadSurface> materials,
                PhysicsPose spawn,int lod,int paint,boolean interaction) {
        this.world=world;
        this.definition=definition;
        dynamics=new VehicleDynamics(world,definition,spec,materials,spawn);
        visual=new VehicleVisual(definition);
        visual.lod(lod); visual.paint(paint);
        var seats=definition.seats();
        driver=seats.indexOf(seats.stream().filter(VehicleDefinition.Seat::driver).findFirst().orElseThrow());
        occupants=new VehicleAvatars.Person[seats.size()];
        results=new VehicleAvatars.SeatResult[occupants.length];
        fits=new VehicleSeatFit.Fit[occupants.length];
        if (interaction) doors=new VehicleDoors(world,this);
    }

    boolean available(int seat) { return occupants[seat]==null; }
    boolean isDriver(int seat) { return driver==seat; }
    boolean[] occupancy() {
        var occupancy=new boolean[occupants.length];
        for (int i=0;i<occupancy.length;i++) occupancy[i]=!available(i);
        return occupancy;
    }

    void door(int seat,boolean open) { panel(definition.seats().get(seat).door(),open); }

    void panel(String name,boolean open) {
        for (int i=0;i<definition.joints().size();i++) if (definition.joints().get(i).node().equals(name)) {
            visual.open(i,open);
            return;
        }
    }

    void togglePanel(String name) {
        for (int i=0;i<definition.joints().size();i++) if (definition.joints().get(i).node().equals(name)) {
            visual.open(i,!visual.open(i));
            return;
        }
    }

    boolean panelOpen(String name) {
        for (int i=0;i<definition.joints().size();i++) if (definition.joints().get(i).node().equals(name)) {
            return visual.open(i);
        }
        return false;
    }

    void occupant(int seat,VehicleAvatars.Person person) {
        occupants[seat]=person;
        results[seat]=null;
        refit=true;
    }

    void profileChanged() { refit=true; }

    void applyOccupantMass() {
        massDirty=!load(cargoOption,cargoPosition);
    }

    void refreshMass() {
        if (massDirty) massDirty=!load(cargoOption,cargoPosition);
    }
    boolean changeCargo() { return load((cargoOption+1)%CARGO_OPTIONS.length,cargoPosition); }
    boolean moveCargo() { return load(cargoOption,(cargoPosition+1)%3); }
    String cargoLabel() { return switch (cargoPosition) {case 1->"слева";case 2->"справа";default->"по центру";}; }

    private boolean load(int option,int position) {
        var occupied=new ArrayList<VehicleDefinition.Seat>();
        for (int i=0;i<occupants.length;i++) if (!available(i)) occupied.add(definition.seats().get(i));
        var cargo=definition.cargo();
        var a=cargo.min().vector();var b=cargo.max().vector();
        var location=a.cpy().lerp(b,.5f);
        if (position!=0) location.x=a.x+(b.x-a.x)*(position==1?.76f:.24f);
        if (!dynamics.load(occupied,CARGO_OPTIONS[option],location)) return false;
        cargoOption=option;
        cargoPosition=position;
        return true;
    }

    public void update(float alpha,float dt) {
        visual.update(dt);
        if (doors!=null) doors.present(alpha);
        visual.driving(dynamics,alpha);
        visual.runningLamps(dynamics.brake()>.09f || dynamics.handbrake() && Math.abs(dynamics.signedSpeed())>.4f,
            dynamics.gear()<0);
        dynamics.transform(alpha,pose);
        if (refit) {
            for (int i=0;i<occupants.length;i++) {
                if (available(i)) {
                    visual.seat(definition.seats().get(i).node(),0,0,0);
                    if (i==driver) {
                        visual.controls(Vector3.Zero,Vector3.Zero);
                        driverMount=null;
                    }
                    continue;
                }
                fit(i);
            }
            refit=false;
            lastSteer=visual.steering();
        } else if (driverMount!=null && Math.abs(lastSteer-visual.steering())>.44f) {
            var controls=VehicleControlFit.regrip(occupants[driver],fits[driver],visual,driverMount);
            pose(driver,controls);
            lastSteer=visual.steering();
        }
        if (doors!=null) animateOccupants(dt);
        for (var person:occupants) if (person!=null) person.follow(pose);
    }

    private VehicleSeatFit.Fit fit(int i, VehicleAvatars.Person person) {
        var seat=definition.seats().get(i);
        VehicleAvatars.Envelope beside=null;
        float closest=Float.POSITIVE_INFINITY;
        boolean behind=false;
        for (int j=0;j<occupants.length;j++) if (j!=i && occupants[j]!=null) {
            var other=definition.seats().get(j).anchor();
            float dx=Math.abs(seat.anchor().x()-other.x());
            if (Math.abs(seat.anchor().z()-other.z())<.35f && dx<closest) {
                beside=occupants[j].envelope();
                closest=dx;
            }
            behind|=other.z()<seat.anchor().z()-.35f && dx<.38f;
        }
        return VehicleSeatFit.solve(seat,person.envelope(),beside,behind,0,0,lean->person.headHeight((float)lean));
    }

    VehicleAvatars.SeatResult previewSeat(int index,VehicleAvatars.Person person) {
        var seat=definition.seats().get(index);
        var fit=fit(index,person);
        VehicleControlFit.Controls controls;
        if (isDriver(index)) {
            var drive=VehicleControlFit.fitDriver(person,fit,seat,visual);
            fit=drive.fit();
            controls=drive.controls();
        } else controls=VehicleControlFit.solve(person,fit,seat,visual);
        return person.sit(fit.pelvis(),fit.scale(),fit.lean(),controls.hands(),controls.feet(),seat.floor(),
            fit.minX(),fit.maxX(),fit.torsoDepth());
    }

    private void fit(int i) {
        var seat=definition.seats().get(i);
        var person=occupants[i];
        var fit=fit(i,person);
        VehicleControlFit.Controls controls;
        if (i==driver) {
            var drive=VehicleControlFit.fitDriver(person,fit,seat,visual);
            fit=drive.fit();
            controls=driverMount=drive.controls();
        } else controls=VehicleControlFit.solve(person,fit,seat,visual);
        fits[i]=fit;
        visual.seat(seat.node(),fit.pelvis().x-seat.anchor().x(),fit.slide(),fit.lift());
        pose(i,controls);
    }

    private void pose(int i,VehicleControlFit.Controls controls) {
        if (i==driver) visual.controls(controls.wheel(),controls.pedals());
        var seat=definition.seats().get(i);
        var fit=fits[i];
        results[i]=occupants[i].sit(fit.pelvis(),fit.scale(),fit.lean(),controls.hands(),controls.feet(),
            seat.floor(),fit.minX(),fit.maxX(),fit.torsoDepth(),insideHandle,handleWeight);
    }

    private void animateOccupants(float dt) {
        float speed=dynamics.signedSpeed();
        float smooth=1-(float)Math.exp(-9*Math.max(dt,.001f));
        float acceleration=(speed-lastSpeed)/Math.max(dt,.012f);
        fore+=(Math.clamp(acceleration*.006f,-.044f,.054f)-fore)*smooth;
        float steer=dynamics.steer(1);
        roll+=(Math.clamp(-steer*speed*.043f,-4,4)-roll)*smooth;
        bob+=(Math.clamp(dynamics.body().velocity(new Vector3()).y*.04f,-.025f,.02f)-bob)*smooth;
        headYaw+=(Math.clamp(seatLook,-46,46)-headYaw)*smooth;
        headPitch+=(Math.clamp(seatPitch,-20,22)-headPitch)*smooth;
        lastSpeed=speed;
        for (int i=0;i<occupants.length;i++) {
            var person=occupants[i];
            if (person==null || !person.external() || fits[i]==null) continue;
            person.seatMotion(headYaw,headPitch,roll,fore,bob);
            var fit=fits[i];
            var controls=i==driver?VehicleControlFit.regrip(person,fit,visual,driverMount)
                :VehicleControlFit.solve(person,fit,definition.seats().get(i),visual);
            if (i==driver) {
                var feet=controls.feet();
                feet[0]=feet[0].cpy().add(0,-dynamics.brake()*.026f,dynamics.brake()*.043f);
                feet[1]=feet[1].cpy().add(0,-dynamics.throttle()*.034f,dynamics.throttle()*.047f);
            }
            pose(i,controls);
        }
    }

    @Override public void close() {
        if (doors!=null) doors.close();
        visual.close();
    }
}
