package village.dev;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;

public final class FlyCamera {
    @FunctionalInterface
    public interface EyeSurface {
        float height(float x, float z);
        default boolean canEnter(float x, float z) { return true; }
        default boolean canTraverse(float x, float z, float toX, float toZ) { return canEnter(toX, toZ); }
    }

    private final PerspectiveCamera camera;
    private final Vector3 forward = new Vector3();
    private final Vector3 side = new Vector3();
    private final Vector3 movement = new Vector3();
    private float speed = 5f;
    private float pitch;
    private float yaw;
    private boolean lookToggled;
    private int lookX;
    private int lookY;
    private boolean eyeLevel;
    private float eyeY = 1.65f;

    public FlyCamera(PerspectiveCamera camera) {
        this.camera = camera;
    }

    public void view(Vector3 position, Vector3 target, float metresPerSecond) {
        camera.position.set(position);
        camera.up.set(Vector3.Y);
        camera.lookAt(target);
        pitch = MathUtils.asin(camera.direction.y) * MathUtils.radDeg;
        yaw = MathUtils.atan2(camera.direction.x, -camera.direction.z) * MathUtils.radDeg;
        speed = metresPerSecond;
        eyeLevel = false;
        camera.update();
    }

    public void toggleEyeLevel(float ground) {
        eyeLevel = !eyeLevel;
        eyeY = ground + 1.65f;
    }

    public boolean eyeLevel() {
        return eyeLevel;
    }

    public void ground(float height) {
        eyeY = height + 1.65f;
    }

    public void releaseLook() {
        lookToggled = false;
        if (Gdx.input.isCursorCatched()) Gdx.input.setCursorCatched(false);
    }

    public void update(float seconds) {
        update(seconds, null);
    }

    public void update(float seconds, EyeSurface surface) {
        Input input = Gdx.input;
        if (input.isKeyJustPressed(Input.Keys.EQUALS)) speed = Math.min(140, speed * 1.5f);
        if (input.isKeyJustPressed(Input.Keys.MINUS)) speed = Math.max(0.3f, speed / 1.5f);
        updateLook(input);

        forward.set(camera.direction.x, 0, camera.direction.z).nor();
        side.set(forward).crs(Vector3.Y).nor();
        movement.setZero();
        if (input.isKeyPressed(Input.Keys.W)) movement.add(forward);
        if (input.isKeyPressed(Input.Keys.S)) movement.sub(forward);
        if (input.isKeyPressed(Input.Keys.D)) movement.add(side);
        if (input.isKeyPressed(Input.Keys.A)) movement.sub(side);
        if (!eyeLevel && input.isKeyPressed(Input.Keys.E)) movement.y += 1;
        if (!eyeLevel && input.isKeyPressed(Input.Keys.Q)) movement.y -= 1;
        float boost = input.isKeyPressed(Input.Keys.SHIFT_LEFT) ? 2.5f : 1f;
        movement.nor().scl(speed * boost * Math.min(seconds, 0.05f));
        if (eyeLevel && surface != null) walkBy(movement.x, movement.z, surface);
        else camera.position.add(movement);
        if (eyeLevel) camera.position.y = surface == null ? eyeY : surface.height(camera.position.x, camera.position.z) + 1.65f;
        camera.update();
    }

    private void updateLook(Input input) {
        if (input.isKeyJustPressed(Input.Keys.C)) lookToggled = !lookToggled;
        boolean looking = lookToggled || input.isButtonPressed(Input.Buttons.RIGHT);
        if (looking != input.isCursorCatched()) {
            input.setCursorCatched(looking);
            lookX = input.getX();
            lookY = input.getY();
            return;
        }
        if (!looking) return;

        // The captured cursor has a virtual position that accumulates every motion event.
        int x = input.getX(), y = input.getY();
        int dx = x - lookX, dy = y - lookY;
        lookX = x;
        lookY = y;
        if (dx == 0 && dy == 0) return;
        yaw += dx * 0.17f;
        pitch = MathUtils.clamp(pitch - dy * 0.17f, -88, 88);
        float horizontal = MathUtils.cosDeg(pitch);
        camera.direction.set(MathUtils.sinDeg(yaw) * horizontal, MathUtils.sinDeg(pitch),
            -MathUtils.cosDeg(yaw) * horizontal).nor();
        camera.up.set(Vector3.Y);
        camera.normalizeUp();
    }

    public void walkBy(float dx, float dz, EyeSurface surface) {
        int steps = Math.max(1, (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dz)) / 0.20f));
        dx /= steps;
        dz /= steps;
        var p = camera.position;
        for (int i = 0; i < steps; i++) {
            if (surface.canTraverse(p.x, p.z, p.x + dx, p.z + dz)) {
                p.add(dx, 0, dz);
            } else {
                if (surface.canTraverse(p.x, p.z, p.x + dx, p.z)) p.x += dx;
                if (surface.canTraverse(p.x, p.z, p.x, p.z + dz)) p.z += dz;
            }
        }
    }
}
