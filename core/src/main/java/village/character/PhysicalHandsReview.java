package village.character;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import village.controls.TravelFrame;
import village.dev.FrameCapture;
import village.physics.CollisionLayer;
import village.physics.PhysicsQueries;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import com.badlogic.gdx.Input.Buttons;
import static com.badlogic.gdx.Input.Keys.*;

/** Runs the same camera and button path as the playable laboratory. */
final class PhysicalHandsReview {
    private static final int CARGO_REVIEW_START=2521;
    private static final int CARGO_REVIEW_END=2960;
    private static final int CARGO_HUD_FRAME=2757;
    private final CharacterPhysicsLab lab;
    private final PhysicalHandsCourse course;
    private final Path output;
    private final StringBuilder trace=new StringBuilder("frame,state,hands,note,foot_x,foot_y,foot_z,box_x,box_y,box_z,door\n");
    private final StringBuilder cargoTrace=new StringBuilder("frame,stage,held,x,y,z,vx,vy,vz,count,mass,cargo_x,cargo_y,cargo_z,local_x,local_y,local_z,hit_layer,hit_x,hit_y,hit_z\n");
    private final Vector3 point=new Vector3(),delta=new Vector3(),levelEye=new Vector3();
    private final Vector3 pickupStart=new Vector3(),cancelAt=new Vector3(),doorWalkStart=new Vector3(),tableFeet=new Vector3();
    private PhysicalHands.Item bottle,brick,box,ground,base,stack;
    private final Quaternion beforeTurn=new Quaternion(), actualTurn=new Quaternion();
    private final Matrix4 matrix=new Matrix4();
    private float rotationDegrees,throwSpeed,brickHeight,doorBeforeCancel;
    private boolean interruptedPickup;
    private boolean boxHitVehicle;
    private int frame;
    private final boolean cargoReview=Boolean.getBoolean("village.character.handsCargoReview");
    private final boolean traceOnly=Boolean.getBoolean("village.character.handsTraceOnly");
    private final int captureFrom=Integer.getInteger("village.character.handsFrom",0);
    private final int captureUntil=Integer.getInteger("village.character.handsUntil",Integer.MAX_VALUE);

    PhysicalHandsReview(CharacterPhysicsLab lab,PhysicalHandsCourse course,Path output) {
        this.lab=lab;
        this.course=course;
        this.output=output;
        if (cargoReview) frame=CARGO_REVIEW_START;
    }

    void advance() {
        var actor=lab.player();
        if (cargoReview) {
            advanceCargoReview(actor);
            return;
        }
        switch (frame) {
            case 0 -> {
                actor.reset(new Vector3(-.41f,.04f,-11.72f),0);
                lab.camera().reset(0,-29);
                bottle=course.spawn("review-bottle",new PhysicalHandsCourse.Spawn("bottle",-.16f,.841f,-11.26f));
                brick=course.spawn("review-brick",new PhysicalHandsCourse.Spawn("brick",-.69f,.741f,-11.26f));
            }
            case 23 -> lab.inputButton(Buttons.LEFT);
            case 61 -> lab.inputButton(Buttons.RIGHT);
            case 84 -> lab.inputKey(C);
            case 98 -> {
                brick.body().transform(matrix).getRotation(beforeTurn,true);
                lab.inputKey(R);
            }
            case 113 -> lab.releaseKey(R);
            case 117 -> {
                brick.body().transform(matrix).getRotation(actualTurn,true);
                rotationDegrees=Math.abs(actualTurn.mul(beforeTurn.conjugate()).getAngle());
                lab.inputWheel(-2);
            }
            case 129 -> { lab.camera().yaw=0; lab.camera().pitch=-14; }
            case 145 -> lab.inputButton(Buttons.RIGHT);
            case 158 -> lab.inputKey(G);
            case 184 -> {
                actor.reset(new Vector3(1.65f,.04f,-10.26f),0);
                lab.camera().reset(0,-25);
                if (!lab.camera().first()) lab.inputKey(C);
                box=course.find("large-box");
            }
            case 203 -> lab.inputButton(Buttons.LEFT);
            case 206 -> lab.inputButton(Buttons.RIGHT);
            case 250 -> lab.inputKey(C);
            case 255 -> {
                lab.camera().yaw=0;
                lab.camera().pitch=-12;
            }
            case 472 -> lab.inputKey(P);
            case 523 -> {
                start(-7.2f,-10.8f,0,1);
                ground=course.spawn("floor-short",new PhysicalHandsCourse.Spawn("brick",-7.04f,.05f,-10.37f));
            }
            case 552 -> lab.inputButton(Buttons.LEFT);
            case 593 -> {
                start(-7.2f,-8.4f,0,2);
                ground=course.spawn("floor-tall",new PhysicalHandsCourse.Spawn("bottle",-7.03f,.148f,-7.95f));
            }
            case 625 -> lab.inputButton(Buttons.LEFT);
            case 667 -> {
                start(-7.2f,-5.7f,0,3);
                ground=course.spawn("floor-full",new PhysicalHandsCourse.Spawn("bottle",-7.03f,.148f,-5.21f));
            }
            case 700 -> lab.inputButton(Buttons.LEFT);
            case 740 -> {
                brickHeight=brick.body().position(point).y;
                lab.reset();
                box=null;
                var door=lab.doorStart(new Vector3());
                door.x+=.28f;
                start(door.x,door.z,-90,0);
                ground=course.spawn("door-bottle",new PhysicalHandsCourse.Spawn("bottle",door.x-.42f,.15f,door.z+.16f));
            }
            case 772 -> lab.inputButton(Buttons.LEFT);
            case 807 -> lab.inputKey(E);
            case 901 -> {
                start(-7.50f,-12.78f,0,0);
                stack=course.spawn("stack-top",new PhysicalHandsCourse.Spawn("small-box",-7.29f,.837f,-12.21f));
                base=course.spawn("stack-base",new PhysicalHandsCourse.Spawn("small-box",-6.20f,.837f,-12.218f));
            }
            case 933 -> lab.inputButton(Buttons.LEFT);
            case 945 -> lab.inputWheel(-2);
            case 1004 -> lab.camera().pitch=24.6f;
            case 1030 -> lab.inputButton(Buttons.LEFT);
            case 1070 -> {
                start(5,-3.91f,0,0);
                ground=course.spawn("stairs-bottle",new PhysicalHandsCourse.Spawn("bottle",5.16f,.147f,-3.46f));
            }
            case 1102 -> lab.inputButton(Buttons.LEFT);
            case 1260 -> {
                start(-9,-9.6f,0,0);
                ground=course.spawn("pass-bottle",new PhysicalHandsCourse.Spawn("bottle",-8.84f,.148f,-9.12f));
            }
            case 1291 -> lab.inputButton(Buttons.LEFT);
            case 1345 -> {
                lab.camera().pitch=-14;
                lab.inputButton(Buttons.RIGHT);
            }
            case 1385 -> lab.inputButton(Buttons.LEFT);
            case 1420 -> {
                start(-.42f,-12.1f,0,0);
                lab.inputKey(C);
                lab.camera().pitch=0;
            }
            case 1450 -> lab.inputKey(C);
            case 1453,1454,1455,1456,1457,1458,1459,1460 -> lab.mouseLook(0,65);
            case 1466 -> lab.reset();
            case 1479 -> lab.inputButton(Buttons.LEFT);
            case 1500 -> {
                lab.reset();
                start(-8,-5.7f,0,0);
                actor.feet(pickupStart);
                ground=course.spawn("approach-bottle",new PhysicalHandsCourse.Spawn("bottle",-7.84f,.15f,-4.47f));
            }
            case 1534,1603 -> lab.inputButton(Buttons.LEFT);
            case 1710 -> {
                lab.reset();
                var door=lab.doorStart(new Vector3()).add(1,0,0);
                start(door.x,door.z,-90,0);
                actor.feet(doorWalkStart);
            }
            case 1740,1780 -> lab.inputKey(E);
            case 1754 -> {
                check(lab.interaction().status().equals("APPROACH") && actor.feet(cancelAt).dst(doorWalkStart)>.10f,
                    "the player walks to the selected car door");
                doorBeforeCancel=lab.interaction().doorFraction();
                lab.inputButton(Buttons.RIGHT);
            }
            case 1931 -> {
                lab.reset();
                start(-7.50f,-12.86f,0,0);
                ground=course.spawn("table-reach-bottle",new PhysicalHandsCourse.Spawn("bottle",-7.29f,.836f,-12.22f));
            }
            case 1963 -> lab.inputButton(Buttons.LEFT);
            case 1986 -> lab.inputWheel(-6);
            case 2039 -> lab.inputButton(Buttons.LEFT);
            case 2072 -> {
                actor.feet(tableFeet);
                var view=lab.camera().view;
                check(actor.hands.aim(view.position,view.direction)==ground,"placed bottle name is shown at the edge of the table");
                lab.inputButton(Buttons.LEFT);
            }
            case 2130 -> {
                lab.reset();
                start(-7.50f,-12.86f,0,0);
                ground=course.spawn("blocked-table-bottle",new PhysicalHandsCourse.Spawn("bottle",-7.34f,.836f,-11.66f));
            }
            case 2165 -> {
                var view=lab.camera().view;
                var hit=lab.world().queries().raycast(view.position,point.set(view.position).mulAdd(view.direction,8),
                    new PhysicsQueries.Filter(CollisionLayer.SOLID,actor.walkerId()));
                check(hit!=null && hit.id()==ground.id() && actor.hands.aim(view.position,view.direction)==null,
                    "no name for the visible bottle beyond reach across the table");
                lab.inputButton(Buttons.LEFT);
            }
            case 2191 -> {
                lab.reset();
                var door=lab.doorStart(new Vector3()).add(.58f,0,0);
                start(door.x,door.z,-90,0);
                box=course.spawn("throw-at-vaz",new PhysicalHandsCourse.Spawn("small-box",door.x-.52f,.14f,door.z+.16f));
            }
            case 2223 -> lab.inputButton(Buttons.LEFT);
            case 2260 -> {
                check(actor.hands.has(".L","small-box"),"hold the box before throwing it at the car");
                lab.inputKey(G);
            }
            case 2351 -> {
                lab.reset();
                start(1.65f,-10.26f,0,0);
                box=course.find("large-box");
                boxHitVehicle=false;
            }
            case 2373 -> lab.inputButton(Buttons.LEFT);
            case 2376 -> lab.inputButton(Buttons.RIGHT);
            case 2420 -> {
                check(actor.hands.has(".L","large-box") && actor.hands.has(".R","large-box"),
                    "hold the large box with both hands before throwing");
                lab.inputKey(G);
            }
            default -> { }
        }
        if (frame>=1535 && frame<1571 && !interruptedPickup && actor.hands.approaching()
            && actor.feet(cancelAt).z-pickupStart.z>.10f) {
            lab.inputKey(Q);
            interruptedPickup=true;
        }
        if (frame>=3 && frame<23) aim(bottle);
        if (frame>=42 && frame<61) aim(brick);
        if (frame>=190 && frame<206) aim(box);
        if (frame>=527 && frame<552 || frame>=598 && frame<625 || frame>=672 && frame<700
            || frame>=746 && frame<772 || frame>=1075 && frame<1102 || frame>=1264 && frame<1291
            ) aim(ground);
        if (frame>=908 && frame<933 || frame>=1034 && frame<1068) aim(stack);
        if (frame>=1503 && frame<1534 || frame>=1585 && frame<1603) aim(ground);
        if (frame>=1935 && frame<1963 || frame>=2050 && frame<2072 || frame>=2136 && frame<2165) aim(ground);
        if (frame>=2195 && frame<2223) aim(box);
        if (frame>=2240 && frame<2260) {
            lab.camera().yaw+=(-90-lab.camera().yaw)*.30f;
            lab.camera().pitch+=(2-lab.camera().pitch)*.30f;
        }
        if (frame>=2355 && frame<2376) aim(box);
        if (frame>=2392 && frame<2420) {
            lab.camera().yaw+=(35-lab.camera().yaw)*.23f;
            lab.camera().pitch+=(2-lab.camera().pitch)*.23f;
        }
        if (frame>=1986 && frame<2039) {
            lab.camera().yaw+=(0-lab.camera().yaw)*.21f;
            lab.camera().pitch+=(-33-lab.camera().pitch)*.21f;
        }
        if (frame>=939 && frame<972) {
            lab.camera().yaw+=(0-lab.camera().yaw)*.21f;
            lab.camera().pitch+=(34-lab.camera().pitch)*.34f;
        }
        if (frame>=778 && frame<807 && actor.hands.has(".L","bottle")) {
            lab.camera().yaw+=( -90-lab.camera().yaw)*.22f;
            lab.camera().pitch+=( -12-lab.camera().pitch)*.22f;
        }
        if (frame>=563 && frame<590 || frame>=639 && frame<666 || frame>=715 && frame<739)
            lab.camera().pitch+=(-16-lab.camera().pitch)*.14f;
        if (frame>=98 && frame<113) lab.mouseLook(4,1);
        if (frame>=63 && frame<86 || frame>=218 && frame<242) {
            lab.camera().pitch+=( -10-lab.camera().pitch)*.085f;
        }
        if (frame>=1304 && frame<1324 || frame>=1345 && frame<1370)
            lab.camera().pitch+=(-22-lab.camera().pitch)*.13f;
        if (frame>=1115 && frame<1140) {
            lab.camera().yaw+=(0-lab.camera().yaw)*.15f;
            lab.camera().pitch+=(-17-lab.camera().pitch)*.13f;
        }
        float forward=frame>=255 && frame<276?-.8f:frame>=1140 && frame<1247?.86f:0;
        float right=frame>=975 && frame<992?-.69f:0;
        if (frame>=276 && frame<468) {
            actor.feet(point);
            // Go around the left of the sack before lining up with the opening.
            float lane=point.z<-9.85f?3.77f:4.89f;
            float offset=point.x-lane;
            right=Math.clamp(offset*7,-.94f,.94f);
            if (Math.abs(offset)<.18f && (frame<378 || frame>=397)) forward=.94f;
        }
        for (int i=0;i<2;i++) lab.proofStep(forward,right,false,false);
    }

    private void advanceCargoReview(CharacterPhysicsActor actor) {
        float forward=0,right=0;
        switch (frame) {
            case CARGO_REVIEW_START -> {
                start(3.72f,-9.5f,0,0);
                box=course.spawn("cargo-review-box",new PhysicalHandsCourse.Spawn("small-box",3.42f,.135f,-9.78f));
                check(lab.cargoSummary().count()==0,"fixture starts outside the trunk cargo region");
            }
            case 2612 -> lab.inputKey(E);
            case 2614 -> check(lab.interaction().hint().contains("Закрыть")
                && lab.latestNotice().contains("открыт"),"E opens the trunk from the rear interaction zone; hint='"
                    +lab.interaction().hint()+"' notice='"+lab.latestNotice()+"' feet="+actor.feet(point));
            case 2630 -> lab.inputButton(Buttons.RIGHT);
            case 2655 -> {
                check(actor.hands.has(".R","small-box"),"right click picks up the small box through Physical Hands");
                lab.camera().yaw=0;
                lab.camera().pitch=25;
                lab.inputWheel(-2);
            }
            case 2690 -> lab.inputWheel(-2.0f);
            case 2710 -> {
                box.body().position(point);
                var local=lab.cargoLocal(point,new Vector3());
                var hit=lab.cargoVerticalHit(point);
                check(actor.hands.has(".R","small-box") && local.x>=-.746f && local.x<=.746f
                    && local.z>=-2.0f && local.z<=-1.62f && point.y>.95f
                    && hit!=null && hit.layer()==CollisionLayer.VEHICLE && hit.normal().y>.7f,
                    "raised held box clears the rear sill above the cargo opening: world="+point+" local="+local
                        +" verticalHit="+hit);
                lab.inputButton(Buttons.RIGHT);
            }
            case 2755 -> {
                var summary=lab.cargoSummary();
                box.body().position(point);
                box.body().velocity(delta);
                check(!actor.hands.holding() && box.body().spec().type()==village.physics.PhysicsBody.Type.DYNAMIC
                    && summary.count()==1 && Math.abs(summary.mass()-2.9f)<.05f
                    && point.y>.55f && point.y<1.2f && delta.len()<.35f,
                    "released box remains dynamic, settles on the trunk floor and stays inside the walls; pos="
                        +point+" velocity="+delta+" cargo="+summary);
            }
            case 2757 -> lab.inputKey(H);
            case 2801 -> {
                actor.feet(point);
                var overlaps=lab.world().queries().contacts(actor.walkerId(),CollisionLayer.VEHICLE.bit());
                check(actor.state()==CharacterPhysicsActor.State.HYBRID && overlaps.isEmpty()
                    && lab.interaction().hint().contains("Закрыть") && point.dst(new Vector3(3.2f,.018f,-9.45f))<.12f,
                    "physical regrab approach reaches the clear rear zone; feet="+point+" contacts="+overlaps
                        +" hint="+lab.interaction().hint());
            }
            case 2815 -> lab.inputButton(Buttons.RIGHT);
            case 2842 -> {
                check(actor.hands.has(".R","small-box"),
                    "right hand regrips the settled box before withdrawal");
                lab.camera().yaw=0;
                lab.camera().pitch=34;
                lab.inputWheel(5);
            }
            case 2890 -> {
                box.body().position(point);
                var local=lab.cargoLocal(point,new Vector3());
                check(actor.hands.has(".R","small-box") && local.y>1.10f && local.z< -2.16f,
                    "lifted box clears the rear sill before release: local="+local+" "+actor.hands.status(true));
                lab.inputButton(Buttons.RIGHT);
            }
            case 2950 -> lab.inputKey(E);
            case 2954 -> {
                var summary=lab.cargoSummary();
                box.body().position(point);
                var local=lab.cargoLocal(point,new Vector3());
                check(!actor.hands.holding() && summary.count()==0 && box.body().spec().type()==village.physics.PhysicsBody.Type.DYNAMIC
                    && local.z< -2.015f && lab.interaction().hint().contains("Открыть")
                    && lab.latestNotice().contains("закрыт"),
                    "released box is removed from the trunk and E closes the panel; pos="+point+" cargo="+summary);
            }
            default -> { }
        }

        if (frame>=2615 && frame<2630 || frame>=2802 && frame<2815) aim(box);
        if (frame>=2656 && frame<2671) forward=.35f;
        if (frame>=2758 && frame<2801) {
            actor.feet(point);
            float dx=3.2f-point.x;
            float dz=-9.45f-point.z;
            right=Math.abs(dx)<.025f?0:Math.copySign(.35f,-dx);
            forward=Math.abs(dz)<.025f?0:Math.copySign(.35f,dz);
        }
        if (frame>=2853 && frame<2890) {
            var local=lab.cargoLocal(box.body().position(point),new Vector3());
            if (local.z> -2.16f) forward=-.35f;
        }
        for (int i=0;i<2;i++) lab.proofStep(forward,right,false,false);
    }

    private void start(float x,float z,float yaw,int profile) {
        lab.profile(profile);
        lab.player().reset(new Vector3(x,.04f,z),yaw);
        if (!lab.camera().first()) lab.inputKey(C);
        lab.camera().reset(yaw,-30);
    }

    private void aim(PhysicalHands.Item item) {
        item.body().position(point);
        var camera=lab.camera();
        delta.set(point).sub(camera.view.position);
        float yaw=TravelFrame.heading(point.cpy().sub(lab.player().feet(new Vector3())));
        float dx=HybridFeet.angle(camera.yaw,yaw);
        float actual=(float)Math.toDegrees(Math.asin(camera.view.direction.y));
        float wanted=(float)Math.toDegrees(Math.atan2(delta.y,delta.dot(new Vector3(Vector3.Z).rotate(Vector3.Y,yaw))));
        lab.mouseLook(-dx*.82f/.22f,-(wanted-actual)*.30f/.18f);
    }

    private void verify(CharacterPhysicsActor actor) {
        var hands=actor.hands;
        switch (frame) {
            case 40 -> check(hands.has(".L","bottle"),"left hand picks up bottle");
            case 78 -> check(hands.has(".L","bottle") && hands.has(".R","brick"),"two independent objects");
            case 118 -> check(rotationDegrees>10,"rotate while holding");
            case 151 -> check(hands.has(".L","bottle") && !hands.has(".R","brick"),"independent release");
            case 160 -> check(throwSpeed>3 && !hands.holding(),"throw releases with impulse");
            case 230,400 -> check(hands.has(".L","large-box") && hands.has(".R","large-box"),"shared box grip");
            case 468 -> check(box.body().position(delta).z<-4.27f && hands.holdingForce(box)>260,
                "doorway stops broad box, centre "+delta);
            case 473 -> check(!hands.holding() && actor.state()==CharacterPhysicsActor.State.PASSIVE,"fall releases");
            case 575 -> check(hands.has(".L","brick"),"short actor lifts from ground");
            case 654,730 -> check(hands.has(".L","bottle"),"tall or broad actor lifts from ground");
            case 740 -> check(brickHeight>.70f && brickHeight<.81f,"brick rests on table");
            case 899 -> check(lab.interaction().doorFraction()>.96f && hands.has(".L","bottle"),"free hand opens car door");
            case 1052 -> {
                stack.body().position(point);
                base.body().position(delta);
                check(Math.abs(point.y-delta.y-.27f)<.035f && Math.abs(point.x-delta.x)<.16f
                    && Math.abs(point.z-delta.z)<.13f && !hands.holding(),"stable two-box stack");
            }
            case 1247 -> check(actor.feet(point).y>1 && hands.has(".L","bottle"),"carry upstairs");
            case 1384 -> check(hands.has(".L","bottle") && hands.has(".R","bottle"),"second hand regrips same bottle");
            case 1400 -> check(!hands.has(".L","bottle") && hands.has(".R","bottle"),"transfer between hands");
            case 1451,1455,1464 -> {
                var camera=lab.camera();
                actor.eye(point);
                if (frame==1451) levelEye.set(camera.view.position);
                float forward=camera.view.direction.dot(delta.set(Vector3.Z).rotate(Vector3.Y,camera.yaw));
                check(camera.first() && forward>.06f && camera.view.position.dst(point)<.025f
                    && camera.view.position.dst(levelEye)<.005f
                    && camera.view.fieldOfView==CharacterPhysicsCamera.DEFAULT_FOV,
                    "looking down by the table keeps the camera at the same point");
            }
            case 1477 -> {
                var view=lab.camera().view;
                var target=hands.aim(view.position,view.direction);
                check(target!=null && target.definition().id().equals("bottle"),"starter crosshair points at the bottle");
            }
            case 1496 -> check(hands.has(".L","bottle"),"starter bottle picked up");
            case 1584 -> check(interruptedPickup && !hands.approaching() && !hands.holding()
                && actor.feet(point).dst(cancelAt)<.13f,
                "another keyboard press cancels pickup and stops the walking input");
            case 1695 -> check(hands.has(".L","bottle") && !hands.approaching()
                && actor.feet(point).z-pickupStart.z>.24f && actor.feet(point).z-pickupStart.z<1.01f,
                "a fresh click walks just far enough to take the bottle");
            case 1774 -> check(!lab.interaction().busy()
                && Math.abs(lab.interaction().doorFraction()-doorBeforeCancel)<.01f
                && actor.feet(point).dst(cancelAt)<.13f,"a mouse button cancels walking before the door moves");
            case 1930 -> check(Math.abs(lab.interaction().doorFraction()-doorBeforeCancel)>.96f && !lab.interaction().busy(),
                "a fresh press completes the door action");
            case 2020 -> check(hands.has(".L","bottle"),"bottle can be placed at maximum extension");
            case 2050 -> {
                ground.body().position(point);
                check(!hands.holding() && Math.abs(point.y-.835f)<.08f && point.z>-12.13f,
                    "bottle rests farther inside the table after release "+point);
            }
            case 2105 -> check(hands.has(".L","bottle") && actor.feet(point).dst(tableFeet)<.06f,
                "pick the same bottle up again against the table without moving feet");
            case 2190 -> check(!hands.holding() && !hands.approaching(),"click honours the same distance as the name");
            case 2350 -> check(boxHitVehicle && !hands.holding(),"thrown box contacts the VAZ and the lab keeps running");
            case 2520 -> check(boxHitVehicle && !hands.holding(),"thrown large box hits the car and the lab keeps running");
            default -> { }
        }
    }

    private void check(boolean passed,String expected) {
        if (passed) return;
        writeTrace();
        throw new IllegalStateException("Frame "+frame+" expected "+expected+" ("+
            lab.player().hands.status(true)+")");
    }

    void frame() {
        var player=lab.player();
        if (cargoReview) appendCargoTrace(player);
        if ((frame>=2260 && frame<=2350 || frame>=2420) && !boxHitVehicle) boxHitVehicle=!lab.world().queries().contacts(box.id(),
            CollisionLayer.of(CollisionLayer.VEHICLE,CollisionLayer.KINEMATIC)).isEmpty();
        if (frame==160) throwSpeed=bottle.body().velocity(delta).len();
        player.feet(point);
        if (box!=null) box.body().position(delta);
        else delta.setZero();
        trace.append(String.format(Locale.ROOT,"%d,%s,\"%s\",\"%s\",%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f%n",
            frame,player.state(),player.hands.status(true),lab.latestNotice(),point.x,point.y,point.z,
            delta.x,delta.y,delta.z,lab.interaction().doorFraction()));
        verify(player);
        if (!traceOnly && frame>=captureFrom && frame<captureUntil
            && (!Boolean.getBoolean("village.character.handsHudOnly")
                || frame==(cargoReview?CARGO_HUD_FRAME:78)
                || cargoReview && frame==CARGO_HUD_FRAME+1)) {
            FrameCapture.save(output.resolve("frames").resolve(String.format(Locale.ROOT,"%04d.png",frame)));
        }
        if (++frame<(cargoReview?CARGO_REVIEW_END:2521)) return;
        writeTrace();
        Gdx.app.exit();
    }

    private void appendCargoTrace(CharacterPhysicsActor player) {
        if (box==null) return;
        var position=box.body().position(point);
        var velocity=box.body().velocity(delta);
        var summary=lab.cargoSummary();
        var local=lab.cargoLocal(position,new Vector3());
        var hit=lab.cargoVerticalHit(position);
        var hitPoint=hit==null?new Vector3():hit.point();
        cargoTrace.append(String.format(Locale.ROOT,"%d,%s,%s,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%d,%.3f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%s,%.4f,%.4f,%.4f%n",
            frame,cargoStage(),player.hands.holding(),position.x,position.y,position.z,velocity.x,velocity.y,velocity.z,
            summary.count(),summary.mass(),summary.center().x,summary.center().y,summary.center().z,
            local.x,local.y,local.z,hit==null?"none":hit.layer(),hitPoint.x,hitPoint.y,hitPoint.z));
    }

    private String cargoStage() {
        if (frame<2612) return "fixture-and-settle";
        if (frame<2630) return "open-and-aim";
        if (frame<2710) return "pickup-and-carry";
        if (frame<2757) return "drop-and-settle";
        if (frame<2801) return "approach-regrab";
        if (frame<2815) return "regrab-aim";
        if (frame<2853) return "regrab-and-lift";
        if (frame<2890) return "withdraw-over-sill";
        if (frame<2950) return "unload";
        return "close";
    }

    private void writeTrace() {
        try {
            Files.createDirectories(output);
            Files.writeString(output.resolve("hands.csv"),trace);
            if (cargoReview) Files.writeString(output.resolve("cargo.csv"),cargoTrace);
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }
}
