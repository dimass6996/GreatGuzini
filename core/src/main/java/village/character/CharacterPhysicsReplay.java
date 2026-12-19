package village.character;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.math.Vector3;
import village.controls.TravelFrame;
import village.dev.FrameCapture;
import village.dev.FrameMetrics;
import village.physics.CollisionLayer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Locale;

final class CharacterPhysicsReplay implements AutoCloseable {
    private static final int SAMPLES=80,WARM=28;
    private record Stage(String name,int ticks,int stride,float forward,float right,boolean run,int load,Runnable setup) {}

    private final CharacterPhysicsLab lab;
    private final Path output;
    private final ArrayDeque<Stage> stages=new ArrayDeque<>();
    private final FrameMetrics frames=new FrameMetrics(SAMPLES);
    private final StringBuilder trace=new StringBuilder("shot,state,ticks,x,y,z,speed,anchor_max_m,wall,item,other,ground,torque_nm,error_deg,recovered\n");
    private final StringBuilder metrics=new StringBuilder("characters,renderer,width,height,samples,fps,frame_mean_ms,frame_p95_ms,physics_mean_ms,draws_min,draws_max,mean_active_bodies\n");
    private final Vector3 point=new Vector3(),velocity=new Vector3(),startFeet=new Vector3();
    private Stage stage;
    private int tick,frame,measurements,active,blocker;
    private double physics;
    private float anchor,torque,error;
    private boolean wall,item,other,ground,recovered,contactImage;

    CharacterPhysicsReplay(CharacterPhysicsLab lab,Path output) {
        this.lab=lab;this.output=output;
        add("01-overview",18,1,()->place(0,0,.04f,0,0,-38,-12));
        add("02-standing-drop",34,1,()->player().activate(new Vector3(),new Vector3(),false));
        add("03-standing-rest",110,2,()->{});
        falling("04-forward",0,0,.04f,0,0,new Vector3(0,0,1.3f),new Vector3(1,0,0));
        falling("05-backward",0,0,.04f,0,0,new Vector3(0,0,-1.3f),new Vector3(-1,0,0));
        falling("06-side",0,0,.04f,0,0,new Vector3(-1.3f,0,0),new Vector3(0,0,-1));
        motion("07-running",26,1,0,true,()->place(0,0,.04f,-.5f,0,0,-12));
        add("08-running-fall",29,1,()->{player().ragdoll();lab.camera().reset(-39,-15);});
        add("09-running-slide",95,2,()->{});
        add("10-recovery-transition",18,1,()->recovered=player().recover());
        add("11-recovered",38,1,()->{});
        falling("12-stairs",1,5,1.17f,1.03f,180,new Vector3(0,0,-1.26f),new Vector3(-.72f,0,0));
        falling("13-hill",2,-10,2.62f,5.75f,0,new Vector3(0,0,1.65f),new Vector3(1.15f,0,0));
        falling("14-wall",3,-.4f,.04f,7.0f,0,new Vector3(0,0,6.8f),new Vector3(.25f,0,0));
        falling("15-crate",4,2.72f,.04f,2.30f,0,new Vector3(0,0,6.25f),new Vector3(.92f,0,0));
        falling("16-platform-drop",5,-5,1.87f,2.65f,0,new Vector3(0,0,1.50f),new Vector3(.27f,0,0));
        add("17-first-person-fall",30,1,()->{
            place(6,-5,1.82f,2.55f,0,0,-38);lab.camera().toggle();
            player().activate(new Vector3(0,0,1.8f),new Vector3(.47f,0,.63f),false);
        });
        add("18-first-person-ground",40,1,()->{});
        add("18a-first-person-body",25,1,()->{
            place(5,0,.045f,-1,0,10,-55);
            lab.camera().toggle();
        });
        add("18b-first-person-body-fall",36,1,()->{
            player().activate(new Vector3(0,0,-.8f),new Vector3(-1.3f,0,0),false);
        });
        add("19-skeleton",43,1,()->{
            place(7,0,.15f,0,0,-40,-20);lab.debug(true,true);
            player().activate(new Vector3(-1,0,.40f),new Vector3(0,0,-.96f),false);
        });
        add("20-motors",28,1,()->{
            place(0,0,.10f,0,0,-48,-13);lab.debug(true,false);
            player().drivePose();player().raiseArm();
        });
        add("21-motor-response",12,1,()->player().impulse("forearm.L",new Vector3(2,8,18)));
        add("22-setup-panel",8,1,()->lab.panel(true));
        add("23-ragdoll-contact",54,1,()->{
            place(0,0,.04f,0,0,-37,-16);
            lab.populate(4,false);
            player().impulse(RagdollRig.CHEST,new Vector3(3,0,160));
        });
        add("24-low-ceiling-recovery",92,2,()->{
            place(0,0,.03f,0,0,-38,-14);
            player().activate(new Vector3(0,0,.35f),new Vector3(.9f,0,.64f),false);
        });
        add("24a-recovery-denied",10,1,()->{
            var at=player().ragdoll.body(RagdollRig.PELVIS).position(new Vector3());
            // A static obstruction at standing height. Leave the settled ragdoll underneath.
            var world=lab.world();
            blocker=world.nextId();
            world.add(new village.physics.PhysicsBody.Spec(blocker,village.physics.PhysicsBody.Type.STATIC,
                new village.physics.PhysicsShape.Box(1.6f,.2f,1.6f),village.physics.PhysicsPose.at(at.x,1.19f,at.z),
                0,village.physics.PhysicsMaterial.defaults().get("wood"),CollisionLayer.STRUCTURE));
            lab.debug(true,false);
            if (player().recover()) throw new IllegalStateException("Recovery intersected a ceiling");
        });
        add("25-platform",62,1,()->{
            lab.world().remove(blocker);
            place(5,9,.64f,-3.9f,0,-43,-15);
            player().activate(new Vector3(.2f,0,.21f),new Vector3(.35f,0,.74f),false);
        });
        add("26-ice",94,2,()->{
            place(1,-13.75f,.25f,.2f,0,-39,-17);
            player().activate(new Vector3(0,0,2.3f),new Vector3(.9f,0,.4f),false);
        });
        for (int i=0;i<8;i++) {
            int figure=i;
            add(String.format(Locale.ROOT,"profile-%d",figure),126,3,()->{
                place(figure,0,.54f,0,0,-37,-14);
                player().activate(new Vector3(0,0,1.42f),new Vector3(.84f,0,.52f),false);
            });
        }
        Path saved=Path.of("game/captures/character-creator-polish/after/playtest/confirmed.json");
        if (Files.isRegularFile(saved)) {
            add("loaded-appearance",90,2,()->{
                place(0,0,.27f,0,0,-34,-15);
                if (!lab.loadAppearance(saved)) throw new IllegalStateException("Creator appearance could not be loaded");
                player().activate(new Vector3(0,0,1.05f),new Vector3(.65f,0,.35f),false);
            });
        }
        direction("direction-a",0,0,-1);
        direction("direction-d",90,0,1);
        direction("direction-w",145,1,0);
        direction("direction-s",-105,-1,0);
        direction("direction-mouse-right",0,1,0,true);
        for (int count:new int[]{1,4,8,12}) {
            stages.add(new Stage("bench-"+count,WARM+SAMPLES,1,0,0,false,count,()->{
                place(0,0,.04f,0,0,-47,-19);
                lab.camera().zoom(count>=8?3:1.6f);
                lab.populate(count,true);
            }));
        }
        next();
    }

    private CharacterPhysicsActor player() { return lab.player(); }

    private void direction(String name,float yaw,float forward,float right) { direction(name,yaw,forward,right,false); }

    private void direction(String name,float yaw,float forward,float right,boolean mouse) {
        motion(name,31,forward,right,false,()->{
            place(0,0,.04f,-2,0,yaw,-13);
            if (mouse) lab.camera().look(180,0);
            player().feet(startFeet);
        });
    }

    private void place(int profile,float x,float y,float z,float heading,float yaw,float pitch) {
        lab.reset();
        lab.profile(profile);
        lab.panel(false);
        lab.debug(false,false);
        if (lab.camera().first()) lab.camera().toggle();
        lab.camera().reset(yaw,pitch);
        player().reset(new Vector3(x,y,z),heading);
    }

    private void falling(String name,int profile,float x,float y,float z,float yaw,Vector3 velocity,Vector3 angular) {
        add(name,64,1,()->{
            place(profile,x,y,z,yaw,-39,-17);
            player().activate(velocity,angular,false);
        });
    }

    private void motion(String name,int ticks,float forward,float right,boolean run,Runnable setup) {
        stages.add(new Stage(name,ticks,1,forward,right,run,0,setup));
    }

    private void add(String name,int ticks,int stride,Runnable setup) {
        stages.add(new Stage(name,ticks,stride,0,0,false,0,setup));
    }

    private void next() {
        frame=tick=measurements=active=0;
        physics=anchor=torque=error=0;
        wall=item=other=ground=recovered=contactImage=false;
        stage=stages.pollFirst();
        if (stage!=null) {
            frames.reset();
            stage.setup.run();
            return;
        }
        try {
            Files.createDirectories(output);
            Files.writeString(output.resolve("trials.csv"),trace.toString());
            Files.writeString(output.resolve("performance.csv"),metrics.toString());
            System.out.println(metrics);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Gdx.app.exit();
    }

    void advance() {
        frames.startFrame();
        if (stage==null) return;
        if (stage.load>0 && frame%18==0) lab.stir(frame/18);
        for (int i=0;i<stage.stride&&tick<stage.ticks;i++,tick++) {
            lab.proofStep(stage.forward,stage.right,stage.run,false);
            inspect();
            if (stage.load>0 && frame>=WARM) {
                physics+=lab.physicsMs();
                active+=lab.world().counts().active();
                measurements++;
            }
        }
    }

    private void inspect() {
        var doll=player().ragdoll;
        if (doll==null || stage.load>0) return;
        anchor=Math.max(anchor,doll.anchorError());
        torque=Math.max(torque,doll.motorTorque());
        error=Math.max(error,doll.angleError());
        for (var co:lab.world().queries().contacts(0,CollisionLayer.SOLID)) {
            boolean movingSide=doll.owns(co.body()),surfaceSide=doll.owns(co.surface().id());
            if (movingSide==surfaceSide) continue;
            int id=movingSide?co.surface().id():co.body();
            var layer=lab.world().body(id).spec().layer();
            wall|=id==lab.course().wall;
            item|=layer==CollisionLayer.ITEM;
            other|=layer==CollisionLayer.CHARACTER;
            ground|=layer==CollisionLayer.TERRAIN;
        }
    }

    void frame(long start) {
        if (stage==null) return;
        if (stage.load>0 && frame>=WARM) {
            Gdx.gl.glFinish();
            frames.addFrame((System.nanoTime()-start)/1e6);
        }
        frame++;
        if (!contactImage && (stage.name.equals("14-wall")&&wall || stage.name.equals("15-crate")&&item
            ||stage.name.equals("23-ragdoll-contact")&&other)) {
            FrameCapture.save(output.resolve(stage.name+"-contact.png"));
            contactImage=true;
        }
        if (tick<stage.ticks) return;
        FrameCapture.save(output.resolve(stage.name+".png"));
        var doll=player().ragdoll;
        if (doll==null) player().feet(point);else doll.center(point);
        if (stage.name.equals("10-recovery-transition") && !recovered)
            throw new IllegalStateException("Open-ground recovery did not start");
        if (stage.name.startsWith("direction-")) {
            var expected=TravelFrame.movement(stage.forward,stage.right,lab.camera().yaw,new Vector3());
            float actual=player().feet(new Vector3()).sub(startFeet).dot(expected);
            if (actual<.65f) throw new IllegalStateException(stage.name+" movement sign/distance: "+actual);
        }
        trace.append(String.format(Locale.ROOT,"%s,%s,%d,%.4f,%.4f,%.4f,%.3f,%.4f,%b,%b,%b,%b,%.2f,%.2f,%b%n",
            stage.name,player().state(),tick,point.x,point.y,point.z,player().velocity(velocity).len(),anchor,wall,item,other,
            ground,torque,Math.toDegrees(error),recovered));
        if (stage.load>0) {
            var data=frames.summary();
            metrics.append(String.format(Locale.ROOT,"%d,%s,%d,%d,%d,%.2f,%.3f,%.3f,%.4f,%d,%d,%.1f%n",
                stage.load,Gdx.graphics.getGLVersion().getRendererString(),Gdx.graphics.getBackBufferWidth(),
                Gdx.graphics.getBackBufferHeight(),SAMPLES,1000/data.meanMs(),data.meanMs(),data.p95Ms(),
                physics/measurements,data.minimumDraws(),data.maximumDraws(),(float)active/measurements));
        }
        next();
    }

    @Override public void close() { frames.close(); }
}
