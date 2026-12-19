package village.building.art;

import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelBatch;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.attributes.BlendingAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.DepthTestAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.IntAttribute;
import com.badlogic.gdx.graphics.g3d.utils.MeshPartBuilder;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.math.Vector3;
import net.mgsx.gltf.scene3d.attributes.PBRFloatAttribute;
import net.mgsx.gltf.scene3d.shaders.PBRShaderProvider;
import village.render.Daylight;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static village.building.core.CoreGeometry.*;

/** Builds continuous glazing from the derived aperture, keeping the frame profile independent of its span. */
final class JoinedGlazing implements AutoCloseable {
    private record Glazing(Model model,ModelInstance instance) {}
    private final List<Glazing> windows=new ArrayList<>();
    private final Daylight light;
    private final CountrysideFinishes finishes;
    private ModelBatch batch;

    JoinedGlazing(Daylight light,CountrysideFinishes finishes) {
        this.light=light;
        this.finishes=finishes;
    }

    void rebuild(List<WindowRun> runs,Function<String,CountrysideSkin.Appearance> appearance) {
        windows.forEach(window->window.model().dispose());
        windows.clear();
        for(WindowRun run:runs) {
            Portal span=run.span();
            if(!span.opening().leaf()) continue;
            var art=appearance.apply(span.opening().id());
            var surface=art.timberSkin()?CountrysideFinishes.Surface.TIMBER:CountrysideFinishes.Surface.PLAIN;
            var frame=finishes.get(art.wood().frame(),surface);
            var glass=Daylight.matte("b9dfdc");
            glass.set(new BlendingAttribute(true,.24f),new DepthTestAttribute(GL20.GL_LEQUAL,false),
                IntAttribute.createCullFace(GL20.GL_NONE),PBRFloatAttribute.createRoughness(.27f));

            var model=new ModelBuilder();
            model.begin();
            var trim=model.part("window-frame",GL20.GL_TRIANGLES,Usage.Position|Usage.Normal|Usage.TextureCoordinates,frame);
            double a=span.start(),b=span.end(),y=span.bottom(),top=span.top();
            double rim=.074,depth=Math.min(.09,span.half()*1.75);
            bar(trim,span,a,y,a+rim,top,depth);
            bar(trim,span,b-rim,y,b,top,depth);
            bar(trim,span,a+rim,y,b-rim,y+rim,depth);
            bar(trim,span,a+rim,top-rim,b-rim,top,depth);
            var pane=model.part("window-glass",GL20.GL_TRIANGLES,Usage.Position|Usage.Normal,glass);
            pane.rect(vec(span.point(a+rim,y+rim,0)),vec(span.point(b-rim,y+rim,0)),
                vec(span.point(b-rim,top-rim,0)),vec(span.point(a+rim,top-rim,0)),
                span.alongX()?new Vector3(0,0,1):new Vector3(-1,0,0));
            Model built=model.end();
            windows.add(new Glazing(built,new ModelInstance(built)));
        }
    }

    private static Vector3 vec(V p) {return new Vector3((float)p.x(),(float)p.y(),(float)p.z());}

    private static void bar(MeshPartBuilder shape,Portal span,double a,double y,double b,double top,double depth) {
        V mid=span.point((a+b)*.5,(y+top)*.5,0);
        shape.box((float)mid.x(),(float)mid.y(),(float)mid.z(),
            (float)(span.alongX()?b-a:depth),(float)(top-y),(float)(span.alongX()?depth:b-a));
    }

    void draw(Camera camera) {
        if(windows.isEmpty()) return;
        if(batch==null) batch=new ModelBatch(PBRShaderProvider.createDefault(0));
        batch.begin(camera);
        for(Glazing window:windows) batch.render(window.instance(),light.renderer().environment);
        batch.end();
    }

    @Override public void close() {
        windows.forEach(window->window.model().dispose());
        if(batch!=null) batch.dispose();
    }
}
