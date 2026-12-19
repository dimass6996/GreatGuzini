package village.character;

import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.MathUtils;

/** Keeps the yard composition still while the character spins on the porch. */
final class CreatorCamera {
    final PerspectiveCamera view=new PerspectiveCamera(36,780,700);
    private float yaw=13, desiredYaw=13, elevation=9, viewElevation=9, distance=3.64f, height=.88f, zoom=1;

    CreatorCamera() { view.near=.035f; view.far=70; }

    void turn(float horizontal,float vertical) {
        desiredYaw+=horizontal*.53f;
        elevation=MathUtils.clamp(elevation+vertical*.14f,-6,25);
    }

    void zoom(float ticks) { zoom=MathUtils.clamp(zoom*(1+ticks*.11f),.65f,1.68f); }
    void resetZoom() { zoom=1; }
    float yaw() { return yaw; }

    void update(float dt,float stature,boolean face) {
        float blend=1-(float)Math.exp(-9*dt);
        yaw=MathUtils.lerp(yaw,desiredYaw,blend);
        float desiredHeight=face?stature-.300f:stature*.50f;
        float desiredDistance=(face?1.94f+.30f*(stature-1.72f):stature*2.15f)*zoom;
        height=MathUtils.lerp(height,desiredHeight,blend);
        distance=MathUtils.lerp(distance,desiredDistance,blend);
        viewElevation=MathUtils.lerp(viewElevation,elevation-(face?8.5f:0),blend);
        view.position.set(.13f,height+distance*MathUtils.sinDeg(viewElevation),distance*MathUtils.cosDeg(viewElevation));
        view.up.set(0,1,0);
        view.lookAt(0,height,0);
        view.update();
    }
}
