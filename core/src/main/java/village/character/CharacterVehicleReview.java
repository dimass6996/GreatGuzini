package village.character;

import com.badlogic.gdx.Gdx;
import village.dev.FrameCapture;

import java.nio.file.Path;

import static com.badlogic.gdx.Input.Keys.*;

/** Exercises vehicle commands through the character lab's input processor. */
final class CharacterVehicleReview {
    private final CharacterPhysicsLab lab;
    private final Path output;
    private int tick;

    CharacterVehicleReview(CharacterPhysicsLab lab,Path output) {
        this.lab=lab;
        this.output=output;
    }

    void advance() {
        for (int i=0;i<4;i++) {
            switch (++tick) {
                case 1 -> lab.inputKey(F6);
                case 27 -> lab.inputKey(E);
                case 193 -> {
                    check(lab.interaction().seat()==0 && lab.interaction().doorFraction()>.98f
                        && !lab.interaction().busy(),"driver door did not open");
                    lab.inputKey(F);
                }
                case 368 -> {
                    check(lab.interaction().seated() && lab.interaction().seat()==0,"driver seat was not reached");
                    lab.inputKey(C);
                }
                case 418 -> {
                    lab.inputKey(C);
                    lab.inputKey(F);
                }
                case 658 -> check(!lab.interaction().busy() && lab.player().walkerId()!=0,"walking did not resume");
                default -> { }
            }
            lab.proofStep(tick>664?1:0,0,false,false);
        }
    }

    void frame() {
        if (tick==192) FrameCapture.save(output.resolve("door.png"));
        if (tick==404) FrameCapture.save(output.resolve("cockpit.png"));
        if (tick==688) {
            FrameCapture.save(output.resolve("walk.png"));
            Gdx.app.exit();
        }
    }

    private static void check(boolean passed,String reason) {
        if (!passed) throw new IllegalStateException(reason);
    }
}
