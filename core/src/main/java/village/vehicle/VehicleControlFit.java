package village.vehicle;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import village.character.VehicleAvatars.Person;
import static village.character.VehicleAvatars.MAX_DRIVER_ARM_STRETCH;

/** Finds reachable sockets inside the seat and control travel envelope. */
final class VehicleControlFit {
    record Controls(Vector3 wheel,Vector3 pedals,Vector3[] hands,Vector3[] feet,float wheelOverlap,float reachError) {}
    record DriverFit(VehicleSeatFit.Fit fit,Controls controls) {}

    private static final float[] GRIP_ANGLES={0,18,36,54,72,-20,-39,-58,-77};
    private VehicleControlFit() {}

    static DriverFit fitDriver(Person person,VehicleSeatFit.Fit fit,VehicleDefinition.Seat seat,VehicleVisual visual) {
        var best=new DriverFit(fit,solve(person,fit,seat,visual));
        float score=fitScore(best.controls(),1);
        for (int step=0;step<=5;step++) {
            if (best.controls().wheelOverlap()<.008f && best.controls().reachError()<.012f) break;
            float depth=1-step*.06f;
            var clear=fit.depth(depth,person.envelope().bellyDepth());
            float travel=Math.max(0,Math.min(.135f,Math.min(seat.slideMax()-clear.slide(),clear.dashGap()-.039f)));
            int begin=step==0?1:0;
            for (int reach=begin;reach<=2;reach++) {
                if (reach>0 && travel<.015f) break;
                float advance=reach*.5f*travel;
                var candidate=clear.reach(advance);
                var controls=solve(person,candidate,seat,visual);
                float cost=fitScore(controls,depth)+advance*.82f;
                if (cost<score) {
                    score=cost;
                    best=new DriverFit(candidate,controls);
                }
            }
        }
        return best;
    }

    private static float fitScore(Controls controls,float depth) {
        return controls.wheelOverlap()*19+controls.reachError()*4.6f+(1-depth)*.60f;
    }

    static Controls regrip(Person person,VehicleSeatFit.Fit fit,VehicleVisual visual,Controls mounting) {
        var scale=fit.scale();
        var left=person.shoulder(true,fit.pelvis(),scale,fit.lean(),fit.minX(),fit.maxX());
        var right=person.shoulder(false,fit.pelvis(),scale,fit.lean(),fit.minX(),fit.maxX());
        float reach=person.envelope().armReach()*MAX_DRIVER_ARM_STRETCH+.042f;
        float leftCost=Float.POSITIVE_INFINITY,rightCost=Float.POSITIVE_INFINITY;
        Vector3[] choice=mounting.hands().clone();
        var wheel=mounting.wheel();
        for (float angle:GRIP_ANGLES) {
            var pair=visual.handTargets(wheel.x,wheel.y,wheel.z,angle);
            float leftError=error(pair[0],left,scale,0,0,reach)+.00013f*Math.abs(angle);
            float rightError=error(pair[1],right,scale,0,0,reach)+.00013f*Math.abs(angle);
            if (leftError<leftCost) {
                leftCost=leftError;
                choice[0]=pair[0];
            }
            if (rightError<rightCost) {
                rightCost=rightError;
                choice[1]=pair[1];
            }
        }
        return new Controls(wheel,mounting.pedals(),choice,mounting.feet(),mounting.wheelOverlap(),Math.max(leftCost,rightCost));
    }

    static Controls solve(Person person,VehicleSeatFit.Fit fit,VehicleDefinition.Seat seat,VehicleVisual visual) {
        var feet=feet(person,fit,seat);
        if (!seat.driver()) return new Controls(Vector3.Zero,Vector3.Zero,null,feet,0,0);
        var scale=fit.scale();
        var left=person.shoulder(true,fit.pelvis(),scale,fit.lean(),fit.minX(),fit.maxX());
        var right=person.shoulder(false,fit.pelvis(),scale,fit.lean(),fit.minX(),fit.maxX());
        var torso=person.seatedTorso(fit.pelvis(),scale,fit.lean(),fit.torsoDepth());
        var head=person.dressedHead(fit.pelvis(),scale,fit.lean());
        var headCenter=head.getCenter(new Vector3());
        var headRadius=head.getDimensions(new Vector3()).scl(.50f).add(.027f,.027f,.027f);
        var rim=visual.steeringRim();
        var rig=visual.controlRig();
        var offset=new Vector3(MathUtils.clamp(fit.pelvis().x-seat.anchor().x(),-rig.sideTravel(),rig.sideTravel()),0,0);
        var grips=new Vector3[GRIP_ANGLES.length][];
        for (int i=0;i<grips.length;i++) grips[i]=visual.handTargets(offset.x,0,0,GRIP_ANGLES[i]);

        float gripLeft=0,gripRight=0,best=Float.POSITIVE_INFINITY,wheelOverlap=0,reachError=0;
        float natural=person.envelope().armReach()+.045f;
        float reach=person.envelope().armReach()*MAX_DRIVER_ARM_STRETCH+.045f;
        for (int y=0;y<=16;y++) for (int z=0;z<=24;z++) {
            float dy=MathUtils.lerp(rig.riseMin(),rig.riseMax(),y/16f);
            float dz=MathUtils.lerp(rig.reachMin(),rig.reachMax(),z/24f);
            float overlap=0;
            for (var point:rim) {
                float xAt=point.x+offset.x,yAt=point.y+dy,zAt=point.z+dz;
                float hx=(xAt-headCenter.x)/headRadius.x,hy=(yAt-headCenter.y)/headRadius.y,hz=(zAt-headCenter.z)/headRadius.z;
                float headOverlap=Math.max(0,1-(float)Math.sqrt(hx*hx+hy*hy+hz*hz))*.19f;
                overlap=Math.max(overlap,Math.max(headOverlap,torso.overlap(xAt,yAt,zAt,.026f)));
            }
            float placement=overlap*108+Math.abs(dz)*.38f+Math.abs(dy)*1.12f;
            int li=bestGrip(grips,0,left,scale,dy,dz,natural,reach);
            int ri=bestGrip(grips,1,right,scale,dy,dz,natural,reach);
            float leftScore=gripCost(grips[li][0],left,scale,dy,dz,natural,reach,GRIP_ANGLES[li]);
            float rightScore=gripCost(grips[ri][1],right,scale,dy,dz,natural,reach,GRIP_ANGLES[ri]);
            float cost=Math.max(leftScore,rightScore)+placement;
            if (cost<best) {
                best=cost;
                offset.y=dy;
                offset.z=dz;
                gripLeft=GRIP_ANGLES[li];
                gripRight=GRIP_ANGLES[ri];
                wheelOverlap=overlap;
                reachError=Math.max(error(grips[li][0],left,scale,dy,dz,reach),error(grips[ri][1],right,scale,dy,dz,reach));
            }
        }

        float soles=(person.soleDrop(true)+person.soleDrop(false))*.5f*scale.y;
        float toes=(person.toeOverhang(true)+person.toeOverhang(false))*.5f*scale.z;
        var pedals=feet[0].cpy().lerp(feet[1],.5f).add(0,.045f-soles,toes+.017f).sub(rig.pedalCenter().vector());
        pedals.x=MathUtils.clamp(pedals.x,rig.pedalMinOffset().x(),rig.pedalMaxOffset().x());
        pedals.y=MathUtils.clamp(pedals.y,rig.pedalMinOffset().y(),rig.pedalMaxOffset().y());
        pedals.z=MathUtils.clamp(pedals.z,rig.pedalMinOffset().z(),rig.pedalMaxOffset().z());
        return new Controls(offset,pedals,visual.handTargets(offset.x,offset.y,offset.z,gripLeft,gripRight),feet,wheelOverlap,reachError);
    }

    private static Vector3[] feet(Person person,VehicleSeatFit.Fit fit,VehicleDefinition.Seat seat) {
        var points=new Vector3[2];
        var scale=fit.scale();
        float length=person.envelope().legReach()*.962f;
        for (int i=0;i<points.length;i++) {
            boolean left=i==0;
            var hip=person.seatedJoint(left?"thigh.L":"thigh.R",fit.pelvis(),scale,0);
            float dx=MathUtils.clamp(seat.feet().get(i).x()-hip.x,-.039f,.039f);
            float sole=seat.floor()+person.soleDrop(left)*scale.y+.007f;
            float y=Math.max(sole,hip.y-length*.79f*scale.y);
            float dy=(hip.y-y)/scale.y;
            float x=dx/scale.x;
            float reach=(float)Math.sqrt(Math.max(0,length*length-dy*dy-x*x))*scale.z;
            float limit=seat.footFront()-person.toeOverhang(left)*scale.z-.012f;
            float target=Math.min(limit,seat.feet().get(i).z())-hip.z;
            float z=hip.z+MathUtils.clamp(target,.02f,Math.max(.02f,reach));
            points[i]=new Vector3(hip.x+dx,y,z);
        }
        return points;
    }

    private static float error(Vector3 target,Vector3 shoulder,Vector3 scale,float dy,float dz,float reach) {
        float x=(target.x-shoulder.x)/scale.x,y=(target.y+dy-shoulder.y)/scale.y,z=(target.z+dz-shoulder.z)/scale.z;
        return Math.max(0,(float)Math.sqrt(x*x+y*y+z*z)-reach);
    }

    private static int bestGrip(Vector3[][] grips,int hand,Vector3 shoulder,Vector3 scale,float y,float z,
                                float natural,float reach) {
        int index=0;
        float best=Float.POSITIVE_INFINITY;
        for (int i=0;i<grips.length;i++) {
            float cost=gripCost(grips[i][hand],shoulder,scale,y,z,natural,reach,GRIP_ANGLES[i]);
            if (cost<best) {
                best=cost;
                index=i;
            }
        }
        return index;
    }

    private static float gripCost(Vector3 target,Vector3 shoulder,Vector3 scale,float y,float z,
                                  float natural,float reach,float angle) {
        return 29*error(target,shoulder,scale,y,z,reach)+2.7f*error(target,shoulder,scale,y,z,natural)
            +.0014f*Math.abs(angle);
    }
}
