package village.character;

import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.model.Node;
import com.badlogic.gdx.graphics.g3d.model.NodePart;
import com.badlogic.gdx.math.ConvexHull;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.ShortArray;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import village.character.CharacterAppearance.Slot;

/** Owns the editable vertex buffers and adapts the pose palette to the new rest lengths. */
final class AvatarGeometry implements AutoCloseable {
    private record Joint(int parent,int arm,boolean clavicle,Node animated,Matrix4 inverse,Vector3 position,Vector3 restDelta,Vector3 poseDelta) {}
    record Layer(ModelInstance model,Slot accessory) {}
    record FitShape(BoundingBox torso,BoundingBox head,BoundingBox leftFoot,BoundingBox rightFoot,float[][] slices) {}

    private final Map<ModelInstance,List<Surface>> surfaces=new IdentityHashMap<>();
    private final Map<String,Integer> ids=new LinkedHashMap<>();
    private final List<Joint> joints=new ArrayList<>();
    private final ModelInstance body;
    private final Matrix4 mat=new Matrix4();
    private final Vector3 temp=new Vector3();
    private final ArmClearance armClearance=new ArmClearance();
    private final Matrix4 chestFrame=new Matrix4(), inverseChestFrame=new Matrix4();
    private final Matrix4[] armCorrections={new Matrix4(),new Matrix4()};
    private final Vector3[] clavicleOffsets={new Vector3(),new Vector3()};
    private final Vector3[] armPoints={new Vector3(),new Vector3(),new Vector3()};
    private final Joint[][] armJoints=new Joint[2][3];
    private final Joint chest;
    private Map<String,Matrix4> seated;
    private float stature=1.72f;
    private float headYaw,headPitch;

    AvatarGeometry(ModelInstance body,ModelInstance rest) {
        this.body=body;
        for (Node node:rest.nodes) add(node,-1);
        chest=joints.get(ids.get("chest"));
        for (int i=0;i<armJoints.length;i++) {
            String side=i==0?".L":".R";
            armJoints[i][0]=joints.get(ids.get("upper_arm"+side));
            armJoints[i][1]=joints.get(ids.get("forearm"+side));
            armJoints[i][2]=joints.get(ids.get("hand"+side));
        }
    }

    private void add(Node node,int parent) {
        int index=joints.size();
        ids.put(node.id,index);
        int arm=switch(node.id) {
            case "clavicle.L","upper_arm.L" -> 0;
            case "clavicle.R","upper_arm.R" -> 1;
            default -> parent<0?-1:joints.get(parent).arm;
        };
        joints.add(new Joint(parent,arm,node.id.startsWith("clavicle."),body.getNode(node.id,true),new Matrix4(node.globalTransform).inv(),
            node.globalTransform.getTranslation(new Vector3()),new Vector3(),new Vector3()));
        for (var child:node.getChildren()) add(child,index);
    }

    void reshape(CharacterMorph morph,List<Layer> layers) {
        surfaces.entrySet().removeIf(entry -> {
            if (layers.stream().anyMatch(layer->layer.model()==entry.getKey())) return false;
            entry.getValue().forEach(Surface::close);
            return true;
        });
        for (var layer:layers) {
            var buffers=surfaces.computeIfAbsent(layer.model(),model->copySurfaces(model,layer.accessory()));
            for (var buffer:buffers) buffer.shape(morph,layer.accessory(),layer.model()==body);
        }
        for (var joint:joints) {
            var p=joint.position;
            morph.point(p.x,p.y,p.z,null,0,joint.restDelta).sub(p);
        }
        armClearance.reshape(morph);
        stature=morph.point(0,1.72f,0,Slot.HAT,0,temp).y;
    }

    void blink(float amount) {
        var buffers=surfaces.get(body);
        if (buffers!=null) for (var buffer:buffers) buffer.blink(amount);
    }

    void solvePose() {
        if (seated!=null) return;
        for (var joint:joints) {
            joint.poseDelta.set(joint.restDelta);
            if (joint.parent<0) continue;
            var parent=joints.get(joint.parent);
            mat.set(parent.animated.globalTransform).mul(parent.inverse);
            joint.poseDelta.sub(parent.restDelta).rot(mat).add(parent.poseDelta);
        }
        if (armClearance.active()) solveArms();
    }

    private void solveArms() {
        chestFrame.set(chest.animated.globalTransform).mul(chest.inverse);
        shiftRest(chestFrame,chest);
        inverseChestFrame.set(chestFrame).inv();
        for (int side=0;side<armJoints.length;side++) {
            var chain=armJoints[side];
            for (int i=0;i<chain.length;i++) {
                var joint=chain[i];
                joint.animated.globalTransform.getTranslation(armPoints[i]).add(joint.poseDelta).mul(inverseChestFrame);
            }
            armClearance.solve(side==0?1:-1,armPoints[0],armPoints[1],armPoints[2],mat);
            armCorrections[side].set(chestFrame).mul(mat).mul(inverseChestFrame);
            clavicleOffsets[side].set(armPoints[0]).mul(mat).sub(armPoints[0]).rot(chestFrame).scl(.28f);
        }
    }

    void skin(ModelInstance model) {
        for (Node node:model.nodes) skin(node);
    }

    private void skin(Node node) {
        for (NodePart part:node.parts) if (part.bones!=null) {
            for (int i=0;i<part.bones.length;i++) {
                var jointNode=part.invBoneBindTransforms.getKeyAt(i);
                if (seated!=null) {
                    part.bones[i].set(seated.getOrDefault(jointNode.id,seated.get("pelvis")));
                    continue;
                }
                var joint=joints.get(ids.get(jointNode.id));
                var original=posed(jointNode,part.bones[i]).mul(part.invBoneBindTransforms.getValueAt(i));
                shiftRest(original,joint);
                applyArmCorrection(original,joint);
            }
        }
        for (var child:node.getChildren()) skin(child);
    }

    void attach(String name,Matrix4 out) {
        if (seated!=null) {
            out.set(seated.getOrDefault(name,seated.get("pelvis")));
            return;
        }
        var joint=joints.get(ids.get(name));
        posed(joint.animated,out).mul(joint.inverse);
        shiftRest(out,joint);
        applyArmCorrection(out,joint);
    }

    private void shiftRest(Matrix4 matrix,Joint joint) {
        temp.set(joint.restDelta).rot(matrix).scl(-1).add(joint.poseDelta);
        matrix.trn(temp);
    }

    private void applyArmCorrection(Matrix4 matrix,Joint joint) {
        if (joint.arm<0 || !armClearance.active()) return;
        if (joint.clavicle) matrix.trn(clavicleOffsets[joint.arm]);
        else matrix.mulLeft(armCorrections[joint.arm]);
    }

    float stature() { return stature; }

    Vector3 restJoint(String name) {
        var joint=joints.get(ids.get(name));
        return new Vector3(joint.position).add(joint.restDelta);
    }

    /** A copied animation palette in the morphed mesh's coordinates, even while a physical override is rendered. */
    void sampleAnimation(Map<String,Matrix4> output) {
        var override=seated;
        seated=null;
        try {
            solvePose();
            for (var id:ids.keySet()) attach(id,output.computeIfAbsent(id,key->new Matrix4()));
        } finally {
            seated=override;
        }
    }

    void seated(Map<String,Matrix4> transforms) { seated=transforms; }

    void firstPerson(boolean enabled) {
        for (var layer:surfaces.values()) for (var surface:layer) surface.localView(enabled);
    }

    FitShape fitShape() {
        var torso=new BoundingBox().inf();
        var head=new BoundingBox().inf();
        var leftFoot=new BoundingBox().inf();
        var rightFoot=new BoundingBox().inf();
        var bands=new BoundingBox[8];
        for (int i=0;i<bands.length;i++) bands[i]=new BoundingBox().inf();
        for (var pieces:surfaces.values()) for (var piece:pieces) {
            piece.measure(torso,head,leftFoot,rightFoot,bands);
        }
        var slices=new ArrayList<float[]>();
        for (var band:bands) if (band.isValid()) {
            slices.add(new float[]{(band.min.y+band.max.y)*.5f,
                Math.max(-band.min.x,band.max.x),band.min.z,band.max.z});
        }
        if (slices.size()>1) {
            var first=slices.getFirst().clone();
            first[0]=torso.min.y;
            var last=slices.getLast().clone();
            last[0]=torso.max.y;
            slices.addFirst(first);
            slices.add(last);
            slices.sort(java.util.Comparator.comparingDouble(s->s[0]));
        }
        return new FitShape(torso,head,leftFoot,rightFoot,slices.toArray(float[][]::new));
    }

    void headGesture(float yaw,float pitch) {
        headYaw=yaw;
        headPitch=pitch;
    }

    private Matrix4 posed(Node joint,Matrix4 out) {
        out.set(joint.globalTransform);
        if (joint.id.equals("head")) out.rotate(Vector3.Y,headYaw).rotate(Vector3.X,headPitch);
        return out;
    }

    @Override public void close() {
        surfaces.values().forEach(list->list.forEach(Surface::close));
        surfaces.clear();
    }

    private static List<Surface> copySurfaces(ModelInstance model,Slot slot) {
        var groups=new IdentityHashMap<Mesh,List<NodePart>>();
        for (Node node:model.nodes) groupParts(node,groups);
        Material fabric=model.getMaterial("Fabric");
        var copies=new ArrayList<Surface>();
        groups.forEach((source,parts)->copies.add(new Surface(source,parts,slot==Slot.UPPER,fabric)));
        return copies;
    }

    private static void groupParts(Node node,Map<Mesh,List<NodePart>> groups) {
        for (var part:node.parts) groups.computeIfAbsent(part.meshPart.mesh,key->new ArrayList<>()).add(part);
        for (var child:node.getChildren()) groupParts(child,groups);
    }

    private static final class Surface implements AutoCloseable {
        private final Mesh mesh;
        private final float[] rest, edit;
        private record ViewRange(NodePart part,int offset,int size,int localOffset,int localSize,
                                 Material material,Material localMaterial) {}
        private final List<ViewRange> ranges=new ArrayList<>();
        private final int stride,position,normal;
        private final int worldVertexFloats;
        private int[] lids=new int[0];
        private float[] blinkDelta=new float[0];
        private float previous;
        private final Vector3 p=new Vector3(), dx=new Vector3(), dy=new Vector3(), dz=new Vector3();
        private final Vector3 n=new Vector3(), cross=new Vector3();
        private Slot slot;
        private boolean body;

        Surface(Mesh from,List<NodePart> parts,boolean upper,Material fabric) {
            stride=from.getVertexSize()/Float.BYTES;
            position=from.getVertexAttribute(Usage.Position).offset/Float.BYTES;
            normal=from.getVertexAttribute(Usage.Normal)==null?-1:from.getVertexAttribute(Usage.Normal).offset/Float.BYTES;
            worldVertexFloats=from.getNumVertices()*stride;
            var vertices=new FloatArray(worldVertexFloats);
            vertices.size=worldVertexFloats;
            from.getVertices(vertices.items);
            // Keep the original draw ranges untouched for third person and shadows.
            // Local ranges reuse the same palette and skin weights.
            var indices=new ShortArray(from.getNumIndices());
            indices.size=from.getNumIndices();
            from.getIndices(indices.items);
            int[] localVertices=new int[from.getNumVertices()];
            Arrays.fill(localVertices,-1);
            for (var part:parts) {
                var range=part.meshPart;
                int start=indices.size;
                Material localMaterial=part.material;
                if ("Skin".equals(part.material.id)) {
                    // In display-body the hands end below .96 m and the chin starts
                    // above 1.01 m in bind space. Torso and sleeves have their own parts.
                    for (int i=range.offset;i<range.offset+range.size;i+=3) {
                        if (vertices.get(Short.toUnsignedInt(indices.get(i))*stride+position+1)<.99f)
                            indices.add(indices.get(i),indices.get(i+1),indices.get(i+2));
                    }
                } else if (upper && fabric!=null && "Lining".equals(part.material.id)) {
                    if (!coverNeckline(vertices,indices,range.offset,range.size)) continue;
                    localMaterial=fabric;
                } else if (upper || "Torso".equals(part.material.id)) {
                    for (int i=range.offset;i<range.offset+range.size;i++)
                        indices.add(localTorsoVertex(vertices,localVertices,indices.get(i)));
                } else continue;
                ranges.add(new ViewRange(part,range.offset,range.size,start,indices.size-start,part.material,localMaterial));
            }
            rest=vertices.toArray();
            edit=new float[rest.length];
            mesh=new Mesh(false,rest.length/stride,indices.size,from.getVertexAttributes());
            mesh.setIndices(indices.items,0,indices.size);
            for (var part:parts) part.meshPart.mesh=mesh;
        }

        private short localTorsoVertex(FloatArray vertices,int[] remap,short index) {
            int source=Short.toUnsignedInt(index);
            if (remap[source]<0) {
                int start=source*stride;
                var vertex=Arrays.copyOfRange(vertices.items,start,start+stride);
                remap[source]=source;
                if (shapeLocalTorso(vertex) && vertices.size/stride<65536) {
                    remap[source]=vertices.size/stride;
                    vertices.addAll(vertex);
                }
            }
            return (short)remap[source];
        }

        // Ease the front of the upper chest out of the owner's view. The
        // shoulders, wrists, waist and clothing on the back keep their shape.
        private boolean shapeLocalTorso(float[] vertex) {
            float x=vertex[position],y=vertex[position+1],z=vertex[position+2];
            float across=Math.clamp((Math.abs(x)-.27f)/.22f,0,1);
            float height=Math.clamp((y-.57f)/.37f,0,1);
            float depth=Math.clamp((z+.18f)/.47f,0,1);
            float core=1-HybridFeet.smooth(across);
            float upper=HybridFeet.smooth(height);
            float front=HybridFeet.smooth(depth);
            float offset=.285f;
            float shift=offset*core*upper*front;
            if (shift==0) return false;
            vertex[position+2]-=shift;
            if (normal>=0) {
                float dx=-Math.signum(x)*smoothSlope(across)*offset*upper*front/.22f;
                float dy=smoothSlope(height)*offset*core*front/.37f;
                float dz=1-smoothSlope(depth)*offset*core*upper/.47f;
                float nz=vertex[normal+2];
                n.set(dz*vertex[normal]+dx*nz,dz*vertex[normal+1]+dy*nz,nz).nor();
                vertex[normal]=n.x;
                vertex[normal+1]=n.y;
                vertex[normal+2]=n.z;
            }
            return true;
        }

        private static float smoothSlope(float t) { return 6*t*(1-t); }

        // The tailored upper pieces share a sloping neck opening. Close that
        // opening with an outward-facing fabric surface for the owner's view.
        // The original lining is still used in the world pass.
        private boolean coverNeckline(FloatArray vertices,ShortArray indices,int offset,int size) {
            var outline=new FloatArray();
            var sources=new ShortArray();
            var visited=new BitSet();
            for (int i=offset;i<offset+size;i++) {
                int vertex=Short.toUnsignedInt(indices.get(i));
                if (visited.get(vertex)) continue;
                visited.set(vertex);
                int at=vertex*stride+position;
                float x=vertices.get(at),y=vertices.get(at+1),z=vertices.get(at+2);
                if (Math.abs(x)>.44f || y+.085f*z<1.074f) continue;
                outline.add(x,z);
                sources.add((short)vertex);
            }
            if (sources.size<3) return false;
            var hull=new ConvexHull().computeIndices(outline,false,false);
            int count=hull.size-1;
            if (count<3 || vertices.size/stride+count+1>65536) return false;
            var ring=new ShortArray(count);
            p.setZero();
            for (int i=0;i<count;i++) {
                int source=Short.toUnsignedInt(sources.get(hull.get(i)))*stride;
                var vertex=Arrays.copyOfRange(vertices.items,source,source+stride);
                vertex[position]*=1.025f;
                vertex[position+1]+=.008f;
                vertex[position+2]*=1.025f;
                p.add(vertex[position],vertex[position+1],vertex[position+2]);
                ring.add(writeCoverVertex(vertices,vertex));
            }
            int source=Short.toUnsignedInt(sources.get(hull.first()))*stride;
            var center=Arrays.copyOfRange(vertices.items,source,source+stride);
            p.scl(1f/count);
            center[position]=p.x;
            center[position+1]=p.y+.022f;
            center[position+2]=p.z;
            short middle=writeCoverVertex(vertices,center);
            for (int i=0;i<count;i++) indices.add(middle,ring.get((i+1)%count),ring.get(i));
            return true;
        }

        private short writeCoverVertex(FloatArray vertices,float[] vertex) {
            if (normal>=0) {
                vertex[normal]=0;
                vertex[normal+1]=.996f;
                vertex[normal+2]=.085f;
            }
            shapeLocalTorso(vertex);
            short index=(short)(vertices.size/stride);
            vertices.addAll(vertex);
            return index;
        }

        void localView(boolean enabled) {
            for (var range:ranges) {
                range.part.meshPart.offset=enabled?range.localOffset:range.offset;
                range.part.meshPart.size=enabled?range.localSize:range.size;
                range.part.material=enabled?range.localMaterial:range.material;
            }
        }

        void shape(CharacterMorph morph,Slot kind,boolean body) {
            slot=kind;
            this.body=body;
            System.arraycopy(rest,0,edit,0,rest.length);
            for (int i=0;i<rest.length;i+=stride) {
                int at=i+position;
                float x=rest[at],y=rest[at+1],z=rest[at+2];
                morph.point(x,y,z,kind,0,p);
                edit[at]=p.x;
                edit[at+1]=p.y;
                edit[at+2]=p.z;
                if (normal<0) continue;
                // The cofactors of the deformation gradient transport the original smooth normals.
                final float step=.002f;
                morph.point(x+step,y,z,kind,0,dx).sub(p);
                morph.point(x,y+step,z,kind,0,dy).sub(p);
                morph.point(x,y,z+step,kind,0,dz).sub(p);
                int a=i+normal;
                n.set(dy).crs(dz).scl(rest[a])
                    .mulAdd(cross.set(dz).crs(dx),rest[a+1])
                    .mulAdd(cross.set(dx).crs(dy),rest[a+2]).nor();
                if (n.isZero()) continue;
                edit[a]=n.x;
                edit[a+1]=n.y;
                edit[a+2]=n.z;
                float clearance=morph.seamClearance(kind,x,y);
                edit[at]+=n.x*clearance;
                edit[at+1]+=n.y*clearance;
                edit[at+2]+=n.z*clearance;
            }
            if (body) findLids(morph);
            previous=0;
            mesh.setVertices(edit);
        }

        void measure(BoundingBox torso,BoundingBox head,BoundingBox leftFoot,BoundingBox rightFoot,BoundingBox[] bands) {
            if (!body && slot!=Slot.UPPER && slot!=Slot.LOWER && slot!=Slot.SHOES
                && slot!=Slot.HAT && slot!=Slot.HAIR && slot!=Slot.FACIAL) return;
            for (int i=position;i<worldVertexFloats;i+=stride) {
                float x=rest[i],y=rest[i+1];
                p.set(edit[i],edit[i+1],edit[i+2]);
                if (slot==Slot.HAT || slot==Slot.HAIR || slot==Slot.FACIAL || body && y>=1.15f) {
                    head.ext(p);
                } else if (slot==Slot.SHOES || body && y<.155f) {
                    (x>=0?leftFoot:rightFoot).ext(p);
                } else if (y>=.40f && y<1.17f && Math.abs(x)<.524f) {
                    torso.ext(p);
                    int band=Math.min(bands.length-1,(int)((y-.40f)/.77f*bands.length));
                    bands[band].ext(p);
                }
            }
        }

        private void findLids(CharacterMorph morph) {
            int[] indices=new int[rest.length/stride];
            float[] offsets=new float[indices.length];
            int count=0;
            for (int i=position;i<rest.length;i+=stride) {
                if (rest[i+1]<1.32f || rest[i+1]>1.58f || rest[i+2]<.135f) continue;
                morph.point(rest[i],rest[i+1],rest[i+2],null,1,p);
                float delta=p.y-edit[i+1];
                if (Math.abs(delta)<.00001f) continue;
                indices[count]=i+1;
                offsets[count++]=delta;
            }
            lids=java.util.Arrays.copyOf(indices,count);
            blinkDelta=java.util.Arrays.copyOf(offsets,count);
        }

        void blink(float amount) {
            if (lids.length==0 || Math.abs(previous-amount)<.015f && amount!=0 || previous==amount) return;
            for (int i=0;i<lids.length;i++) edit[lids[i]]+=blinkDelta[i]*(amount-previous);
            previous=amount;
            mesh.setVertices(edit);
        }

        @Override public void close() { mesh.dispose(); }
    }
}
