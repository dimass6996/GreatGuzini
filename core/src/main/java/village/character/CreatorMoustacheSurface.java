package village.character;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;

/** Rest-space fit sampled from the face mesh using rays in Blender. */
final class CreatorMoustacheSurface {
    private static final int COLUMNS=81, ROWS=57;
    private static final float[] DEPTH=load();

    private CreatorMoustacheSurface() {}

    static Vector3 deform(CharacterMorph morph,float x,float y,float z,float size,Vector3 out) {
        float offset=z-depth(x,y);
        float width=x*(1+.76f*size);
        float height=1.264f+(y-1.264f)*(1+.46f*size);
        float distance=depth(width,height)+offset*(1+.48f*size);
        return morph.point(width,height,distance,null,0,out);
    }

    private static float depth(float x,float y) {
        float u=MathUtils.clamp((x+.34f)/.68f*(COLUMNS-1),0,COLUMNS-1.0001f);
        float v=MathUtils.clamp((y-1.10f)/.25f*(ROWS-1),0,ROWS-1.0001f);
        int i=(int)u,j=(int)v,k=j*COLUMNS+i;
        return MathUtils.lerp(MathUtils.lerp(DEPTH[k],DEPTH[k+1],u-i),
            MathUtils.lerp(DEPTH[k+COLUMNS],DEPTH[k+COLUMNS+1],u-i),v-j);
    }

    private static float[] load() {
        try (var stream=CreatorMoustacheSurface.class.getResourceAsStream("/character-creator/face-depth.bin")) {
            if (stream==null) throw new IllegalStateException("Missing moustache fit data");
            try (var input=new DataInputStream(stream)) {
                var depth=new float[COLUMNS*ROWS];
                for (int i=0;i<depth.length;i++) depth[i]=input.readFloat();
                return depth;
            }
        } catch (IOException problem) {
            throw new UncheckedIOException(problem);
        }
    }
}
