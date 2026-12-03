package village.building;

import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;

import java.util.ArrayList;
import java.util.List;

import static village.building.BuildingPartDefinition.Type.*;

/** Low-resolution static contact and window bounce atlas, one slice per occupied floor. */
final class RoomLight implements AutoCloseable {
    private static final float STEP=.25f;
    private static final int FLOORS=5;

    private record Window(float x,float z,float dx,float dz,float strength) {}
    private record Tile(int x,int z) {}

    private final Texture texture;
    private final float minX,minZ,width,depth;

    RoomLight(List<BuildingAssembler.Placed> parts,List<BuildingPartDefinition.Bounds> furniture) {
        float a=Float.POSITIVE_INFINITY,b=Float.POSITIVE_INFINITY,c=Float.NEGATIVE_INFINITY,d=Float.NEGATIVE_INFINITY;
        for(var part:parts) {
            var box=part.definition().bounds().placed(part.instance());
            a=Math.min(a,box.minX());b=Math.min(b,box.minZ());c=Math.max(c,box.maxX());d=Math.max(d,box.maxZ());
        }
        minX=parts.isEmpty()?0:(float)Math.floor(a)-2;
        minZ=parts.isEmpty()?0:(float)Math.floor(b)-2;
        int w=parts.isEmpty()?1:Math.clamp((int)Math.ceil((c-minX+2)/STEP),1,320);
        int h=parts.isEmpty()?1:Math.clamp((int)Math.ceil((d-minZ+2)/STEP),1,320);
        width=w*STEP;depth=h*STEP;
        Pixmap atlas=new Pixmap(w,h*FLOORS,Pixmap.Format.RGBA8888);
        atlas.setBlending(Pixmap.Blending.None);
        for(int level=0;level<FLOORS;level++) {
            bake(atlas,level,w,h,parts,furniture);
        }
        texture=new Texture(atlas);
        texture.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
        atlas.dispose();
    }

    private void bake(Pixmap atlas,int level,int w,int h,List<BuildingAssembler.Placed> parts,
                      List<BuildingPartDefinition.Bounds> furniture) {
        float y=level*3;
        boolean[] wall=new boolean[w*h], contact=new boolean[w*h], ceiling=new boolean[w*h];
        List<Window> windows=new ArrayList<>();
        for(var part:parts) {
            var def=part.definition();
            if (def.type()==WALL || def.type()==CORNER || def.type()==COLUMN) {
                for(var b:def.collision()) {
                    var box=b.placed(part.instance());
                    if (box.minY()<y+.27f && box.maxY()>y+1)
                        stamp(box,w,h,wall,.09f);
                }
            }
            if ((def.type()==SLAB || def.type()==ROOF) && Math.abs(part.instance().y-(y+3))<.01f) {
                stamp(def.bounds().placed(part.instance()),w,h,ceiling,0);
            }
            if(def.type()==FRAME && def.slots().contains("glass") && part.instance().y>=y && part.instance().y<y+2.7f) {
                var frame=part.instance();
                var point=frame.transform(def.dimensions().x*.5f,0,.62f);
                var center=frame.transform(def.dimensions().x*.5f,0,0);
                windows.add(new Window(point.x,point.z,(point.x-center.x)/.62f,(point.z-center.z)/.62f,
                    Math.min(1.05f,.38f+def.dimensions().x*.22f)));
            }
        }
        System.arraycopy(wall,0,contact,0,wall.length);
        for (var part:parts) {
            if (part.definition().type()!=STAIR) continue;
            for (var body:part.definition().collision()) {
                var step=body.placed(part.instance());
                if (step.minY()<y+.04f && step.maxY()>y+.15f) stamp(step,w,h,contact,0);
            }
        }
        for(var box:furniture) if(box.minY()<y+.1f && box.maxY()>y+.22f) stamp(box,w,h,contact,0);
        int[] distance=distance(contact,w,h);
        for(int zz=0;zz<h;zz++) for(int xx=0;xx<w;xx++) {
            int p=zz*w+xx;
            float sky=0;
            if(ceiling[p] && !wall[p]) {
                float x=minX+(xx+.5f)*STEP,z=minZ+(zz+.5f)*STEP;
                for(Window window:windows) {
                    float dx=x-window.x,dz=z-window.z;
                    float length2=dx*dx+dz*dz;
                    float side=dx*window.dx+dz*window.dz;
                    if(length2>81 || side<-.04f) continue;
                    float facing=Math.min(1,(side+.8f)/(float)Math.sqrt(length2+.18f));
                    if (blocked(wall,w,h,x,z,window)) continue;
                    sky+=window.strength*facing/(1+.24f*length2);
                }
            }
            int cover=ceiling[p]?255:0;
            int shaded=Math.round(255*Math.max(0,1-distance[p]/8f));
            int daylight=Math.round(Math.min(1,sky)*255);
            atlas.drawPixel(xx,level*h+zz,shaded<<24|daylight<<16|cover<<8|255);
        }
    }

    private boolean blocked(boolean[] cells,int w,int h,float x,float z,Window source) {
        float dx=x-source.x,dz=z-source.z;
        int count=(int)(Math.hypot(dx,dz)/.38);
        for(int i=1;i<count;i++) {
            int a=(int)Math.floor((source.x+dx*i/count-minX)/STEP);
            int b=(int)Math.floor((source.z+dz*i/count-minZ)/STEP);
            if(a>=0 && a<w && b>=0 && b<h && cells[b*w+a]) return true;
        }
        return false;
    }

    private void stamp(BuildingPartDefinition.Bounds box,int w,int h,boolean[] field,float epsilon) {
        int ax=Math.clamp((int)Math.floor((box.minX()-epsilon-minX)/STEP),0,w);
        int az=Math.clamp((int)Math.floor((box.minZ()-epsilon-minZ)/STEP),0,h);
        int bx=Math.clamp((int)Math.ceil((box.maxX()+epsilon-minX)/STEP),0,w);
        int bz=Math.clamp((int)Math.ceil((box.maxZ()+epsilon-minZ)/STEP),0,h);
        for(int z=az;z<bz;z++) for(int x=ax;x<bx;x++) field[z*w+x]=true;
    }

    private static int[] distance(boolean[] occupied,int w,int h) {
        int[] result=new int[occupied.length];
        var queue=new java.util.ArrayDeque<Tile>();
        java.util.Arrays.fill(result,8);
        for(int z=0;z<h;z++) for(int x=0;x<w;x++) if(occupied[z*w+x]) {
            result[z*w+x]=0;queue.add(new Tile(x,z));
        }
        int[] dx={-1,1,0,0},dz={0,0,-1,1};
        while(!queue.isEmpty()) {
            Tile a=queue.remove();
            int score=result[a.z*w+a.x]+1;
            for(int i=0;i<4;i++) {
                int x=a.x+dx[i],z=a.z+dz[i];
                if(x<0 || z<0 || x>=w || z>=h || score>=result[z*w+x]) continue;
                result[z*w+x]=score;
                queue.add(new Tile(x,z));
            }
        }
        return result;
    }

    void bind(ShaderProgram shader) {
        texture.bind(3);
        shader.setUniformi("u_roomMap",3);
        shader.setUniformf("u_roomBounds",minX,minZ,width,depth);
        shader.setUniformf("u_roomSlice",FLOORS);
    }

    @Override public void close() { texture.dispose(); }
}
