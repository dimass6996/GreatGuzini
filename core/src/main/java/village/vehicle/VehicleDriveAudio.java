package village.vehicle;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.audio.Sound;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;

/** A small spatial mix owned by the lab. RPM and wheel state are read from the physics system. */
final class VehicleDriveAudio implements AutoCloseable {
    private static final String ROOT="vehicle-physics/audio/";
    private final Map<String,Sound> clips=new LinkedHashMap<>();
    private final Random variation=new Random(386);
    private final Vector3 delta=new Vector3(),right=new Vector3(),where=new Vector3();
    private long idle=-1,load=-1,skid=-1;
    private boolean running,mute;
    private int gear;
    private float gritClock,hitClock,throttle,spinMix;

    VehicleDriveAudio() {
        for (String id:new String[]{"engine-idle","engine-load","start","skid","horn","shift","collision",
                "door","dirt","gravel","leaves01","mud02","stone01"}) {
            clips.put(id,Gdx.audio.newSound(Gdx.files.classpath(ROOT+id+".ogg")));
        }
    }

    void mute() { mute=!mute; }

    void update(VehicleDynamics car,VehicleDriveSpec.Power power,Camera listener,boolean driving,float dt) {
        if (car==null) {
            stopEngine();
            return;
        }
        car.body().position(where);
        float pan=pan(listener,where),gain=volume(listener,where);
        gritClock-=dt;hitClock-=dt;
        if (driving && !running) {
            running=true;
            gear=car.gear();
            effect("start",listener,where,.49f);
            idle=clips.get("engine-idle").loop(0);
            load=clips.get("engine-load").loop(0);
            skid=clips.get("skid").loop(0);
        } else if (!driving && running) stopEngine();
        if (!running) return;

        if (gear!=car.gear()) {
            gear=car.gear();
            effect("shift",listener,where,.24f);
        }
        float blend=1-(float)Math.exp(-9*dt);
        throttle=MathUtils.lerp(throttle,car.throttle(),blend);
        float rpm=MathUtils.clamp((car.rpm()-power.idleRpm())/(power.redlineRpm()-power.idleRpm()),0,1);
        float engineLoad=MathUtils.clamp(rpm*.76f+throttle*.37f,0,1);
        loop("engine-idle",idle,gain*(.29f-.19f*engineLoad),.82f+rpm*.61f,pan);
        loop("engine-load",load,gain*.26f*engineLoad,.68f+rpm*.87f,pan);

        float slip=0;
        VehicleDynamics.Wheel loudest=null;
        float roughness=0;
        for (var wheel:car.wheels()) if (wheel.grounded && wheel.surface!=null) {
            float drift=Math.abs(wheel.sideSlip)+Math.abs(wheel.longSlip)*.44f;
            if (wheel.surface.id().equals("asphalt")) slip=Math.max(slip,drift);
            float texture=wheel.load*wheel.surface.rolling();
            if (texture>roughness) {
                loudest=wheel; roughness=texture;
            }
        }
        float speed=Math.abs(car.signedSpeed());
        spinMix=MathUtils.lerp(spinMix,MathUtils.clamp((slip-1.6f)/5.5f,0,1)*MathUtils.clamp(speed*.26f,0,1),blend);
        loop("skid",skid,gain*.29f*spinMix,.80f+.30f*spinMix,pan);
        if (loudest!=null && speed>1.8f && gritClock<=0) {
            String clip=switch(loudest.surface.sound()) {
                case "dirt" -> "dirt";
                case "gravel" -> "gravel";
                case "grass" -> "leaves01";
                case "mud" -> "mud02";
                default -> "stone01";
            };
            float strength=clip.equals("stone01")?.026f:.125f;
            effect(clip,listener,loudest.contact,strength*MathUtils.clamp(speed/13,.3f,1));
            gritClock=(.60f-.37f*MathUtils.clamp(speed/21,0,1))*(.84f+variation.nextFloat()*.37f);
        }
    }

    void impact(Camera listener,Vector3 position,float impulseSpeed) {
        if (hitClock>0) return;
        effect("collision",listener,position,MathUtils.clamp(impulseSpeed*.11f,.16f,.74f));
        hitClock=.28f;
    }

    void effect(String name,Camera listener,Vector3 position,float volume) {
        if (!mute) clips.get(name).play(volume*volume(listener,position),.94f+variation.nextFloat()*.13f,pan(listener,position));
    }

    private void loop(String name,long id,float volume,float pitch,float pan) {
        if (id<0) return;
        var sound=clips.get(name);
        sound.setPan(id,pan,mute?0:volume);
        sound.setPitch(id,pitch);
    }

    private float pan(Camera listener,Vector3 origin) {
        delta.set(origin).sub(listener.position);
        right.set(listener.direction).crs(listener.up).nor();
        return MathUtils.clamp(delta.dot(right)/Math.max(3,delta.len()),-.88f,.88f);
    }

    private float volume(Camera listener,Vector3 origin) {
        float distance=listener.position.dst(origin);
        return .72f/(1+.075f*distance+.009f*distance*distance);
    }

    private void stopEngine() {
        if (!running) return;
        for (String id:new String[]{"engine-idle","engine-load","skid"}) clips.get(id).stop();
        idle=load=skid=-1;
        running=false;
    }

    @Override public void close() {
        stopEngine();
        clips.values().forEach(Sound::dispose);
    }
}
