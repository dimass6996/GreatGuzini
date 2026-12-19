package village.building.core;

import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.model.Node;
import com.badlogic.gdx.graphics.g3d.model.NodePart;
import com.badlogic.gdx.graphics.g3d.utils.MeshPartBuilder;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Cuts the installed aperture out of the authored wall without changing its material or vertex colours. */
final class WindowWallMesh {
    private WindowWallMesh() {}

    record Cut(String source,int leftMm,int bottomMm,int rightMm,int topMm) {}

    static Model build(Node wall,Cut cut,float halfWidth,float halfDepth) {
        float left=cut.leftMm()*.001f,right=cut.rightMm()*.001f;
        float low=cut.bottomMm()*.001f,high=cut.topMm()*.001f;
        var result=new ModelBuilder();
        result.begin();
        for(NodePart part:wall.parts) {
            Mesh source=part.meshPart.mesh;
            int stride=source.getVertexSize()/Float.BYTES;
            int coordinate=source.getVertexAttribute(Usage.Position).offset/Float.BYTES;
            float[] vertices=source.getVertices(new float[source.getNumVertices()*stride]);
            short[] indices=new short[part.meshPart.size];
            source.getIndices(part.meshPart.offset,indices.length,indices,0);
            var target=result.part(part.meshPart.id,GL20.GL_TRIANGLES,source.getVertexAttributes(),part.material);
            for(int i=0;i<indices.length;i+=3) {
                var triangle=List.of(vertex(vertices,stride,indices[i]),vertex(vertices,stride,indices[i+1]),
                    vertex(vertices,stride,indices[i+2]));
                if(outside(triangle,coordinate,left,false) || outside(triangle,coordinate,right,true)
                    || outside(triangle,coordinate+1,low,false) || outside(triangle,coordinate+1,high,true)) {
                    emit(target,triangle,coordinate);
                } else {
                    emit(target,clip(triangle,coordinate+1,low,false),coordinate);
                    emit(target,clip(triangle,coordinate+1,high,true),coordinate);
                    var middle=clip(clip(triangle,coordinate+1,low,true),coordinate+1,high,false);
                    emit(target,clip(middle,coordinate,left,false),coordinate);
                    emit(target,clip(middle,coordinate,right,true),coordinate);
                }
            }
            if(part.material.id.equals("Plaster") || part.material.id.equals("Lining")) {
                float[] sample=vertex(vertices,stride,indices[0]);
                int normal=source.getVertexAttribute(Usage.Normal).offset/Float.BYTES;
                float front=-halfDepth;
                for(short index:indices) front=Math.max(front,vertices[Short.toUnsignedInt(index)*stride+coordinate+2]);
                cap(target,sample,coordinate,normal,left,low,right,low,-halfDepth,front,0,1);
                cap(target,sample,coordinate,normal,right,high,left,high,-halfDepth,front,0,-1);
                if(left>-halfWidth+.001f) cap(target,sample,coordinate,normal,left,high,left,low,-halfDepth,front,1,0);
                if(right<halfWidth-.001f) cap(target,sample,coordinate,normal,right,low,right,high,-halfDepth,front,-1,0);
            }
        }
        return result.end();
    }

    private static float[] vertex(float[] vertices,int stride,short index) {
        int start=Short.toUnsignedInt(index)*stride;
        return Arrays.copyOfRange(vertices,start,start+stride);
    }

    private static boolean outside(List<float[]> triangle,int axis,float plane,boolean high) {
        for(float[] vertex:triangle) if(!inside(vertex[axis],plane,high)) return false;
        return true;
    }

    private static boolean inside(float coordinate,float plane,boolean high) {
        return high?coordinate>plane:coordinate<plane;
    }

    private static List<float[]> clip(List<float[]> polygon,int axis,float plane,boolean high) {
        if(polygon.isEmpty()) return polygon;
        var kept=new ArrayList<float[]>(polygon.size()+1);
        float[] previous=polygon.getLast();
        boolean previousInside=inside(previous[axis],plane,high);
        for(float[] current:polygon) {
            boolean currentInside=inside(current[axis],plane,high);
            if(currentInside!=previousInside) {
                float fraction=(plane-previous[axis])/(current[axis]-previous[axis]);
                float[] edge=new float[current.length];
                for(int i=0;i<edge.length;i++) edge[i]=previous[i]+(current[i]-previous[i])*fraction;
                edge[axis]=plane;
                kept.add(edge);
            }
            if(currentInside) kept.add(current);
            previous=current;
            previousInside=currentInside;
        }
        return kept;
    }

    private static void emit(MeshPartBuilder target,List<float[]> polygon,int at) {
        if(polygon.size()<3) return;
        float[] a=polygon.getFirst();
        for(int i=1;i<polygon.size()-1;i++) {
            float[] b=polygon.get(i),c=polygon.get(i+1);
            float x=b[at]-a[at],y=b[at+1]-a[at+1],z=b[at+2]-a[at+2];
            float X=c[at]-a[at],Y=c[at+1]-a[at+1],Z=c[at+2]-a[at+2];
            float nx=y*Z-z*Y,ny=z*X-x*Z,nz=x*Y-y*X;
            if(nx*nx+ny*ny+nz*nz>1e-14f) target.triangle(target.vertex(a),target.vertex(b),target.vertex(c));
        }
    }

    private static void cap(MeshPartBuilder target,float[] sample,int point,int normal,
                            float x,float y,float X,float Y,float back,float front,float nx,float ny) {
        float[] a=capVertex(sample,point,normal,x,y,back,nx,ny);
        float[] b=capVertex(sample,point,normal,x,y,front,nx,ny);
        float[] c=capVertex(sample,point,normal,X,Y,front,nx,ny);
        float[] d=capVertex(sample,point,normal,X,Y,back,nx,ny);
        target.rect(target.vertex(a),target.vertex(b),target.vertex(c),target.vertex(d));
    }

    private static float[] capVertex(float[] sample,int point,int normal,float x,float y,float z,float nx,float ny) {
        float[] vertex=sample.clone();
        vertex[point]=x;vertex[point+1]=y;vertex[point+2]=z;
        vertex[normal]=nx;vertex[normal+1]=ny;vertex[normal+2]=0;
        return vertex;
    }
}
