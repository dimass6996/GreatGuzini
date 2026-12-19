package village.building.core;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.math.Vector3;
import village.building.art.CountrysideBuildingArt;

import java.util.LinkedHashMap;
import java.util.Map;

final class CatalogThumbnails implements AutoCloseable {
    private static final int WIDTH=196, HEIGHT=148;
    private final BuildingStandard standard;
    private final FrameBuffer buffer = new FrameBuffer(Pixmap.Format.RGBA8888,WIDTH,HEIGHT,true);
    private final OrthographicCamera camera = new OrthographicCamera();
    private final CountrysideBuildingArt art;
    private final java.util.List<ImportedArchitecture> imported;
    private final Map<String,TextureRegion> cache=new LinkedHashMap<>();

    CatalogThumbnails(BuildingStandard standard,ImportedArchitecture imported) {
        this(standard,imported==null?java.util.List.of():java.util.List.of(imported));
    }

    CatalogThumbnails(BuildingStandard standard,java.util.List<ImportedArchitecture> imported) {
        this.standard=standard;
        camera.near=.03f;
        camera.far=45;
        this.imported=java.util.List.copyOf(imported);
        art=imported.isEmpty() || imported.stream().anyMatch(ImportedArchitecture::mixesCountryside)
            ?new CountrysideBuildingArt(standard,camera,false):null;
    }

    TextureRegion get(BuildingCatalog.Variant variant) {
        return cache.computeIfAbsent(variant.id(),id -> render(variant));
    }

    private TextureRegion render(BuildingCatalog.Variant variant) {
        var sample=CatalogSamples.create(standard,variant);
        var renderer=imported.stream().filter(i->i.renders(variant)).findFirst().orElse(null);
        boolean nativeModel=renderer!=null;
        var models=nativeModel?renderer.assemble(sample.plan(),sample.world(),null):java.util.List.<ImportedArchitecture.Draw>of();
        if(!nativeModel) art.rebuild(sample.plan(),sample.world());
        var bounds=nativeModel?renderer.bounds(models):art.bounds();
        if (!bounds.isValid()) throw new IllegalStateException("Empty catalog model "+variant.id());
        Vector3 center=bounds.getCenter(new Vector3());
        float size=bounds.getDimensions(new Vector3()).len();
        camera.viewportHeight=Math.max(.35f,size*1.04f);
        camera.viewportWidth=camera.viewportHeight*WIDTH/HEIGHT;
        camera.up.set(Vector3.Y);
        camera.position.set(center).add(size*.58f,size*.59f,-size*.91f);
        camera.lookAt(center);
        camera.update();
        buffer.begin();
        try {
            Gdx.gl.glDepthMask(true);
            Gdx.gl.glClearColor(.15f,.19f,.17f,1);
            Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT|GL20.GL_DEPTH_BUFFER_BIT);
            if(nativeModel) renderer.draw(camera,models,false);
            else art.draw(camera);
            Pixmap pixels=Pixmap.createFromFrameBuffer(0,0,WIDTH,HEIGHT);
            try {
                Texture texture=new Texture(pixels);
                texture.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
                var result=new TextureRegion(texture);
                result.flip(false,true);
                return result;
            } finally { pixels.dispose(); }
        } finally { buffer.end(); }
    }

    @Override public void close() {
        for (TextureRegion image : cache.values()) image.getTexture().dispose();
        buffer.dispose();
        if(art!=null) art.close();
    }
}
