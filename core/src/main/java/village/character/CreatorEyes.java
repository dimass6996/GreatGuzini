package village.character;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.utils.JsonReader;
import net.mgsx.gltf.scene3d.attributes.PBRTextureAttribute;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;

/** Recolors the existing iris texels while keeping the original pupil, highlights and face texture. */
final class CreatorEyes implements AutoCloseable {
    private record Texel(int x,int y,int original,float amount) {}
    private final Pixmap albedo;
    private final Texture tint;
    private final Texture original;
    private final Texture.TextureFilter originalMin,originalMag;
    private final ArrayList<Texel> iris=new ArrayList<>();
    private final ModelInstance body;
    private String applied="";

    CreatorEyes(ModelInstance body) {
        this.body=body;
        var sampler=((PBRTextureAttribute)body.materials.first().get(PBRTextureAttribute.BaseColorTexture)).textureDescription;
        original=sampler.texture;
        originalMin=sampler.minFilter;
        originalMag=sampler.magFilter;
        byte[] raw=Gdx.files.classpath("character-lab/display-body.glb").readBytes();
        int n=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).getInt(12);
        var doc=new JsonReader().parse(new String(raw,20,n,java.nio.charset.StandardCharsets.UTF_8));
        int texture=doc.get("materials").get(0).get("pbrMetallicRoughness").get("baseColorTexture").getInt("index");
        int source=doc.get("textures").get(texture).getInt("source");
        var view=doc.get("bufferViews").get(doc.get("images").get(source).getInt("bufferView"));
        albedo=new Pixmap(raw,28+n+view.getInt("byteOffset",0),view.getInt("byteLength"));
        albedo.setBlending(Pixmap.Blending.None);
        tint=new Texture(albedo);
        tint.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
        try (var mask=new PixmapResource(new Pixmap(Gdx.files.classpath("character-creator/iris-mask.png")))) {
            for (int y=0;y<mask.pixmap.getHeight();y++) for (int x=0;x<mask.pixmap.getWidth();x++) {
                float weight=(mask.pixmap.getPixel(x,y)&255)/255f;
                if (weight>.015f) iris.add(new Texel(x,y,albedo.getPixel(x,y),weight));
            }
        }
    }

    private record PixmapResource(Pixmap pixmap) implements AutoCloseable {
        @Override public void close() { pixmap.dispose(); }
    }

    void color(String hex) {
        if (applied.equals(hex)) return;
        applied=hex;
        if (!hex.isEmpty()) {
            Color hue=Color.valueOf(hex);
            for (var pixel:iris) {
                int rgb=pixel.original();
                int r=rgb>>>24, g=(rgb>>>16)&255, b=(rgb>>>8)&255;
                float light=.25f+.78f*(r*.31f+g*.53f+b*.16f)/125;
                float mix=pixel.amount()*.94f;
                int value=(blend(r,hue.r,light,mix)<<24)|(blend(g,hue.g,light,mix)<<16)
                    |(blend(b,hue.b,light,mix)<<8)|255;
                albedo.drawPixel(pixel.x(),pixel.y(),value);
            }
            tint.draw(albedo,0,0);
        }
        for (var material:body.materials) {
            var attr=(PBRTextureAttribute)material.get(PBRTextureAttribute.BaseColorTexture);
            if (attr==null) continue;
            var sampler=attr.textureDescription;
            sampler.texture=hex.isEmpty()?original:tint;
            sampler.minFilter=hex.isEmpty()?originalMin:Texture.TextureFilter.Linear;
            sampler.magFilter=hex.isEmpty()?originalMag:Texture.TextureFilter.Linear;
        }
    }

    private static int blend(int base,float hue,float light,float mix) {
        return Math.min(255,Math.round(base*(1-mix)+hue*255*light*mix));
    }

    @Override public void close() { tint.dispose(); albedo.dispose(); }
}
