package village.character;

import com.badlogic.gdx.Gdx;
import village.character.CharacterAppearance.Slot;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.model.NodePart;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.Renderable;
import com.badlogic.gdx.graphics.g3d.RenderableProvider;
import com.badlogic.gdx.graphics.g3d.utils.AnimationController;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.Pool;
import net.mgsx.gltf.loaders.glb.GLBLoader;
import net.mgsx.gltf.scene3d.attributes.PBRColorAttribute;
import net.mgsx.gltf.scene3d.scene.Scene;
import net.mgsx.gltf.scene3d.scene.SceneAsset;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Isolated owner of the prepared models. Each actor has its own pose, selection and palette. */
final class CharacterWardrobe implements AutoCloseable {
    private static final String ROOT = "character-lab/";

    record Part(String id, String label, Slot slot, List<String> files, List<String> bones, boolean tint,
                List<String> hides, int triangles, String liner) {
        boolean skinned() { return bones.isEmpty(); }
    }

    record Finish(String name, String main, String trim) {}
    record Preset(String title, Map<Slot, String> parts, Map<Slot, Finish> finishes) {}

    static final Preset[] PRESETS = {
        new Preset("Country driver", Map.of(
            Slot.FACIAL,"mustache-08", Slot.HAIR,"sideburns", Slot.HAT,"hat-01",
            Slot.UPPER,"jacket", Slot.LOWER,"trousers", Slot.SHOES,"sneaker"),
            Map.of(Slot.FACIAL, new Finish("Roasted chestnut","402312","402312"),
                Slot.HAIR, new Finish("Walnut","53361e","53361e"),
                Slot.UPPER, new Finish("Track blue","3866a9","f7f4e9"),
                Slot.LOWER, new Finish("Track blue","3866a9","f7f4e9"))),
        new Preset("Town gentleman", Map.of(
            Slot.FACIAL,"mustache-11", Slot.UPPER,"shirt",
            Slot.LOWER,"slacks", Slot.SHOES,"patent"),
            Map.of(Slot.FACIAL, new Finish("Espresso","2b211b","2b211b"),
                Slot.HAIR, new Finish("Pepper","504a47","504a47"),
                Slot.UPPER, new Finish("Linen blue","b9d1da","e0e9e9"),
                Slot.LOWER, new Finish("Slate trousers","495160","535e6c"))),
        new Preset("Garden regular", Map.of(
            Slot.FACIAL,"mustache-02", Slot.HAT,"hat-04", Slot.UPPER,"garden-top",
            Slot.LOWER,"garden-shorts", Slot.SHOES,"slide"),
            Map.of(Slot.FACIAL, new Finish("Sandy brown","876145","876145"),
                Slot.UPPER, new Finish("Garden olive","8b9b61","a8b48a"),
                Slot.LOWER, new Finish("Canvas","ba9467","c5a775")))
    };

    static final List<Finish> PALETTE = List.of(
        new Finish("Original","ffffff","ffffff"), new Finish("Espresso","30241f","30241f"),
        new Finish("Chestnut","68412b","68412b"), new Finish("Copper","9b5739","bb7c59"),
        new Finish("Salt and pepper","96908a","c5beb6"), new Finish("Indigo","4a5d91","d6e5f3"),
        new Finish("Sage","7d946a","acbc93"), new Finish("Wine","805160","c1949c")
    );

    private final Map<String, Part> parts = new LinkedHashMap<>();
    private final Map<String, SceneAsset> files = new HashMap<>();
    private final EnumMap<Slot, List<Part>> options = new EnumMap<>(Slot.class);
    private final Map<String, Matrix4> inverseRest = new HashMap<>();
    private final SceneAsset body;
    private final boolean polished;
    private static final int BODY_TRIANGLES = 39999;

    CharacterWardrobe() {
        this(false);
    }

    CharacterWardrobe(boolean polished) {
        this.polished=polished;
        var moustaches=polished?new JsonReader().parse(Gdx.files.classpath("character-creator/moustaches/inventory.json")):null;
        for (Slot slot : Slot.values()) options.put(slot, new ArrayList<>());
        for (var item : new JsonReader().parse(Gdx.files.classpath(ROOT+"catalog.json"))) {
            var slot = Slot.valueOf(item.getString("slot").toUpperCase(Locale.ROOT));
            String id=item.getString("id");
            int triangles=polished && slot==Slot.FACIAL?moustaches.get(id).getInt("triangles"):item.getInt("triangles");
            var part = new Part(id, item.getString("title"), slot,
                List.of(item.get("files").asStringArray()), List.of(item.get("bones").asStringArray()),
                item.getBoolean("tint"), List.of(item.get("hides").asStringArray()),
                triangles+item.getInt("linerTriangles",0),item.getString("liner",""));
            if (parts.putIfAbsent(part.id(),part)!=null) throw new IllegalStateException("Duplicate wardrobe item "+part.id());
            options.get(slot).add(part);
        }
        body = new GLBLoader().load(Gdx.files.classpath(ROOT+"display-body.glb"));
        var rest = new Scene(body.scene).modelInstance;
        for (var part : parts.values()) for (String id : part.bones()) {
            var node = Objects.requireNonNull(rest.getNode(id,true), "Missing accessory joint "+id);
            inverseRest.putIfAbsent(id,new Matrix4(node.globalTransform).inv());
        }
    }

    Actor actor(int preset, float x) {
        return new Actor(preset,x);
    }

    List<Part> choices(Slot slot) { return List.copyOf(options.get(slot)); }

    List<ModelInstance> preview(Part part) {
        var previews=part.files().stream().map(this::instance).toList();
        if (part.tint()) {
            Finish finish=switch (part.slot()) {
                case FACIAL, HAIR -> PALETTE.get(2);
                case HAT -> new Finish("Oak", "897556", "776346");
                default -> PALETTE.getFirst();
            };
            for (var preset:PRESETS) if (part.id().equals(preset.parts().get(part.slot()))) {
                finish=preset.finishes().getOrDefault(part.slot(),finish);
                break;
            }
            for (var model:previews) tint(model,finish);
        }
        return previews;
    }

    private static void tint(ModelInstance model,Finish finish) {
        for (Material material:model.materials) {
            if (material.id.equals("Hardware") || material.id.equals("Button") || material.id.equals("Sock knit")) continue;
            String hex=material.id.equals("Trim")?finish.trim():finish.main();
            float shade=switch(material.id) {
                case "Binding" -> .72f;
                case "Seam" -> .43f;
                case "Lining" -> .47f;
                default -> 1f;
            };
            var color=Color.valueOf(hex);
            color.set(linear(color.r)*shade,linear(color.g)*shade,linear(color.b)*shade,1);
            material.set(PBRColorAttribute.createBaseColorFactor(color));
        }
    }

    private static float linear(float value) {
        return value<=.04045f?value/12.92f:(float)Math.pow((value+.055f)/1.055f,2.4);
    }

    static CharacterAppearance appearance(int preset) {
        var source=PRESETS[preset];
        var values=new EnumMap<Slot,CharacterAppearance.Garment>(Slot.class);
        for (var slot:Slot.values()) {
            var finish=source.finishes().getOrDefault(slot,PALETTE.getFirst());
            values.put(slot,new CharacterAppearance.Garment(source.parts().getOrDefault(slot,""),finish.main(),finish.trim()));
        }
        return new CharacterAppearance(Map.of(),values,"");
    }

    void validate(CharacterAppearance value) {
        for (var slot:Slot.values()) {
            var id=value.get(slot).id();
            if (!id.isEmpty() && (parts.get(id)==null || parts.get(id).slot()!=slot)) {
                throw new IllegalArgumentException("Unavailable item "+id);
            }
        }
    }

    private ModelInstance instance(String file) {
        var asset=files.computeIfAbsent(file,key->new GLBLoader().load(Gdx.files.classpath(
            polished && key.startsWith("mustache-")?"character-creator/moustaches/"+key:ROOT+"parts/"+key)));
        return new Scene(asset.scene).modelInstance;
    }

    private record Piece(ModelInstance model, String bone, AnimationController animation) {}
    private record Worn(Part part, List<Piece> pieces) {}

    final class Actor implements RenderableProvider, AutoCloseable {
        private final ModelInstance mesh = new Scene(body.scene).modelInstance;
        private final AnimationController movement = new AnimationController(mesh);
        private final EnumMap<Slot, Worn> worn = new EnumMap<>(Slot.class);
        private final EnumMap<Slot, Finish> finishes = new EnumMap<>(Slot.class);
        private final Array<NodePart> skin = new Array<>();
        private final Matrix4 temp = new Matrix4();
        final float x;
        final int preset;
        private String clip = "Idle";
        private boolean loop = true;
        private boolean firstPerson;
        private AvatarGeometry editable;
        private CharacterAppearance appearance;

        Actor(int preset, float x) {
            this.preset=preset;
            this.x=x;
            mesh.transform.setToTranslation(x,0,0);
            for(var node:mesh.nodes) storeSkinMaterials(node);
            movement.setAnimation(clip,-1);
            restore();
        }

        void restore() {
            worn.clear();
            finishes.clear();
            finishes.putAll(PRESETS[preset].finishes());
            for (var choice:PRESETS[preset].parts().entrySet()) equip(choice.getKey(),parts.get(choice.getValue()));
            updateMasks();
        }

        void cycle(Slot slot,int direction) {
            var list=options.get(slot);
            var active=worn.get(slot);
            int index=active==null?-1:list.indexOf(active.part());
            int next=Math.floorMod(index+1+direction,list.size()+1)-1;
            equip(slot,next<0?null:list.get(next));
        }

        void cycleColor(Slot slot,int direction) {
            var current=finish(slot);
            int index=PALETTE.indexOf(current);
            if(index<0) index=direction>0?0:1;
            var next=PALETTE.get(Math.floorMod(index+direction,PALETTE.size()));
            finishes.put(slot,next);
            var layer=worn.get(slot);
            if(layer!=null) applyColor(layer,next);
            updateMasks();
        }

        boolean canTint(Slot slot) {
            var layer=worn.get(slot);
            return layer!=null && layer.part().tint();
        }

        Finish finish(Slot slot) {
            return finishes.getOrDefault(slot,PALETTE.getFirst());
        }

        String label(Slot slot) { return worn.containsKey(slot)?worn.get(slot).part().label():"None"; }

        void animation(String name, boolean repeat) {
            clip=name;
            loop=repeat;
            movement.setAnimation(name,repeat?-1:1);
            for (var layer:worn.values()) for (var piece:layer.pieces()) {
                if(piece.animation()!=null) piece.animation().setAnimation(name,repeat?-1:1);
            }
            update(0);
        }

        void blendAnimation(String name,boolean repeat,float seconds) {
            clip=name;
            loop=repeat;
            movement.animate(name,repeat?-1:1,1,null,seconds);
            for (var layer:worn.values()) for (var piece:layer.pieces()) {
                if (piece.animation()!=null) piece.animation().animate(name,repeat?-1:1,1,null,seconds);
            }
        }

        float duration() { return mesh.getAnimation(clip).duration; }

        void playback(float rate, float normalizedTime) {
            playback(movement, rate, normalizedTime);
            for (var layer : worn.values()) for (var piece : layer.pieces()) {
                if (piece.animation() != null) playback(piece.animation(), rate, normalizedTime);
            }
        }

        private void playback(AnimationController controller, float rate, float normalizedTime) {
            var current = controller.current;
            if (current == null) return;
            current.speed = rate;
            if (normalizedTime >= 0) current.time = current.duration * normalizedTime;
        }


        void update(float elapsed) {
            movement.update(elapsed);
            for (var layer:worn.values()) for (var piece:layer.pieces()) {
                if(piece.animation()!=null) {
                    piece.animation().update(elapsed);
                } else if (editable==null) {
                    temp.set(mesh.getNode(piece.bone(),true).globalTransform).mul(inverseRest.get(piece.bone()));
                    piece.model().transform.set(mesh.transform).mul(temp);
                }
            }
            if (editable!=null) refreshSkin();
        }

        void renderPose(Map<String,Matrix4> pose) {
            editable.seated(pose);
            refreshSkin();
        }

        private void refreshSkin() {
            editable.solvePose();
            editable.skin(mesh);
            for (var layer:worn.values()) for (var piece:layer.pieces()) {
                if (piece.animation()!=null) {
                    editable.skin(piece.model());
                    piece.model().transform.set(mesh.transform);
                } else {
                    editable.attach(piece.bone(),temp);
                    piece.model().transform.set(mesh.transform).mul(temp);
                }
            }
        }

        CharacterAppearance appearance() { return appearance; }

        void edit(CharacterAppearance value) {
            if (value.equals(appearance)) return;
            validate(value);
            boolean reshape=appearance==null || !appearance.measures().equals(value.measures());
            if (editable==null) editable=new AvatarGeometry(mesh,new Scene(body.scene).modelInstance);
            for (var slot:Slot.values()) {
                var next=value.get(slot);
                var old=worn.get(slot);
                var finish=new Finish("",next.color(),next.trim());
                finishes.put(slot,finish);
                if (!next.id().equals(old==null?"":old.part().id())) {
                    equip(slot,parts.get(next.id()));
                    reshape=true;
                } else if (old!=null) applyColor(old,finish);
            }
            if (reshape) {
                var layers=new ArrayList<AvatarGeometry.Layer>();
                layers.add(new AvatarGeometry.Layer(mesh,null));
                for (var wornLayer:worn.values()) for (var piece:wornLayer.pieces()) {
                    Slot slot=wornLayer.part().slot();
                    layers.add(new AvatarGeometry.Layer(piece.model(),piece.bone()!=null || slot==Slot.UPPER || slot==Slot.LOWER?slot:null));
                }
                editable.reshape(new CharacterMorph(value),layers);
                if (firstPerson) editable.firstPerson(true);
            }
            appearance=value;
            update(0);
        }

        ModelInstance editableBody() { return mesh; }
        AvatarGeometry poseGeometry() { return editable; }

        void place(Matrix4 transform,Map<String,Matrix4> posture) {
            mesh.transform.set(transform);
            editable.seated(posture);
            update(0);
        }

        void renderOrigin(Matrix4 transform) {
            mesh.transform.set(transform);
            for (var layer:worn.values()) for (var piece:layer.pieces()) {
                piece.model().transform.set(transform);
                if (piece.bone()!=null) {
                    editable.attach(piece.bone(),temp);
                    piece.model().transform.mul(temp);
                }
            }
        }

        void firstPerson(boolean value) {
            if (firstPerson==value) return;
            firstPerson=value;
            editable.firstPerson(value);
        }
        void blink(float amount) { if (editable!=null) editable.blink(amount); }
        void headGesture(float yaw,float pitch) { if (editable!=null) editable.headGesture(yaw,pitch); }
        float stature() { return editable==null?1.72f:editable.stature(); }

        void breathe(float expansion,float lean) {
            mesh.transform.idt().translate(x,0,0).rotate(com.badlogic.gdx.math.Vector3.Y,lean)
                .scale(1+expansion*.33f,1+expansion,1+expansion*.53f);
        }

        @Override public void close() {
            if (editable!=null) editable.close();
        }

        private void equip(Slot slot,Part part) {
            if(part==null) {
                worn.remove(slot);
                updateMasks();
                return;
            }
            var list=new ArrayList<Piece>();
            for(int i=0;i<part.files().size();i++) {
                var model=instance(part.files().get(i));
                list.add(part.skinned()?skinnedPiece(model):new Piece(model,part.bones().get(i),null));
            }
            if(!part.liner().isEmpty()) list.add(skinnedPiece(instance(part.liner())));
            var layer=new Worn(part,List.copyOf(list));
            applyColor(layer,finish(slot));
            worn.put(slot,layer);
            updateMasks();
        }

        private Piece skinnedPiece(ModelInstance model) {
            model.copyAnimations(mesh.animations);
            model.transform.set(mesh.transform);
            var animation=new AnimationController(model);
            animation.setAnimation(clip,loop?-1:1);
            animation.update(movement.current==null?0:movement.current.time);
            return new Piece(model,null,animation);
        }

        private void updateMasks() {
            var hidden=new HashSet<String>();
            for(var layer:worn.values()) hidden.addAll(layer.part().hides());
            for(var part:skin) part.enabled=!hidden.contains(part.material.id);
        }

        private void storeSkinMaterials(com.badlogic.gdx.graphics.g3d.model.Node node) {
            skin.addAll(node.parts);
            for(var child:node.getChildren()) storeSkinMaterials(child);
        }

        void verifyGarmentPose() {
            for(var layer:worn.values()) for(var piece:layer.pieces()) {
                if(piece.animation()==null) continue;
                for(String joint: List.of("pelvis","chest","upper_arm.L","forearm.R","thigh.L","shin.R")) {
                    var actual=piece.model().getNode(joint,true).globalTransform.val;
                    var expected=mesh.getNode(joint,true).globalTransform.val;
                    for(int i=0;i<16;i++) {
                        if(!Float.isFinite(actual[i]) || Math.abs(actual[i]-expected[i])>1e-5f) {
                            throw new IllegalStateException(layer.part().id()+" / "+clip+" differs at "+joint);
                        }
                    }
                }
            }
        }

        private void applyColor(Worn layer,Finish finish) {
            if(!layer.part().tint()) return;
            for (var object:layer.pieces()) tint(object.model(),finish);
        }

        int triangles() {
            return BODY_TRIANGLES+worn.values().stream().mapToInt(w->w.part().triangles()).sum();
        }

        @Override public void getRenderables(Array<Renderable> out,Pool<Renderable> pool) {
            mesh.getRenderables(out,pool);
            for(var layer:worn.values()) {
                var slot=layer.part().slot();
                if (firstPerson && (slot==Slot.HAT || slot==Slot.HAIR || slot==Slot.FACIAL)) continue;
                for(var piece:layer.pieces()) {
                    if (firstPerson && "head".equals(piece.bone())) continue;
                    piece.model().getRenderables(out,pool);
                }
            }
        }
    }

    /** Exercise every independent slot and both attachment paths before the repeatable capture. */
    void validate(Actor actor) {
        for(Slot slot:Slot.values()) {
            for(var part:options.get(slot)) {
                actor.equip(slot,part);
                actor.update(.016f);
                int expected=part.files().size()+(part.liner().isEmpty()?0:1);
                if(actor.worn.get(slot).pieces().size()!=expected) throw new IllegalStateException(part.id());
            }
        }
        for(var top:options.get(Slot.UPPER)) for(var bottom:options.get(Slot.LOWER)) {
            actor.equip(Slot.UPPER,top);
            actor.equip(Slot.LOWER,bottom);
            actor.cycleColor(Slot.UPPER,1);
            actor.update(.016f);
            actor.verifyGarmentPose();
        }
        actor.restore();
    }

    @Override public void close() {
        body.dispose();
        files.values().forEach(SceneAsset::dispose);
        files.clear();
    }
}
