package village.character;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.NinePatch;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.MathUtils;

import java.util.ArrayList;
import java.util.List;

import static village.character.CharacterAppearance.*;
import static village.character.CreatorText.tr;

final class CreatorUi implements AutoCloseable {
    private static final Color PAPER=Color.valueOf("f6efdf"), LIGHT=Color.valueOf("fff9eb");
    private static final Color INK=Color.valueOf("302d22"), MUTED=Color.valueOf("625f4d");
    private static final Color RULE=Color.valueOf("e3d8bf"), OLIVE=Color.valueOf("44573a");
    private static final Color CHOSEN=Color.valueOf("dae2c9"), HOVER=Color.valueOf("e9e9d8");
    private static final Color TRACK=Color.valueOf("ddd3bc"), GOLD=Color.valueOf("c09557");
    private static final Color PRESSED=Color.valueOf("c7d2b5"), DEEP_OLIVE=Color.valueOf("34452d");
    private static final Color OLIVE_HOVER=Color.valueOf("536c45"), CREAM=Color.valueOf("fffdf2");
    private static final String[] PALETTE={"2c2421","78462e","b77b49","d7b58b","617749","4b76a0",
        "614b7e","98545b","d6a64f","e8d2a8","f7f4e9","ffffff"};
    private static final String[] IRIS={"","815636","547c4c","417891","8a7140","80738c","394541"};
    private static final List<Slot> HAIR=List.of(Slot.FACIAL,Slot.HAIR);
    private static final List<Slot> WEAR=List.of(Slot.UPPER,Slot.LOWER,Slot.SHOES,Slot.HAT);
    private final CharacterCreator creator;
    private final CharacterWardrobe wardrobe;
    private final CreatorThumbnails thumbnails;
    private final SpriteBatch batch=new SpriteBatch();
    private final BitmapFont text=new BitmapFont(Gdx.files.classpath("character-creator/text.fnt"));
    private final BitmapFont display=new BitmapFont(Gdx.files.classpath("character-creator/title.fnt"));
    private final GlyphLayout glyph=new GlyphLayout();
    private final Matrix4 screen=new Matrix4();
    private final Texture pixels;
    private final NinePatch rounds;
    private final ArrayList<Hit> hits=new ArrayList<>();
    private Category category=Category.BODY;
    private Slot hairSlot=Slot.FACIAL,wearSlot=Slot.UPPER;
    private Box scrollArea=new Box(0,0,0,0);
    private Hit active,focused;
    private float scale=1,scroll,contentHeight,fade=1;
    private boolean draggingRail;
    private float railOffset;
    private int width,height,left;

    record Box(float x,float y,float w,float h) {
        boolean contains(float px,float py) { return px>=x && px<=x+w && py>=y && py<=y+h; }
        boolean overlaps(Box b) { return x<b.x+b.w && x+w>b.x && y<b.y+b.h && y+h>b.y; }
    }

    private record Slider(Measure key,float x,float width) {}
    private record Hit(String id,Box box,Runnable action,Slider slider) {}

    CreatorUi(CharacterCreator creator,CharacterWardrobe wardrobe,CreatorThumbnails thumbnails) {
        this.creator=creator;
        this.wardrobe=wardrobe;
        this.thumbnails=thumbnails;
        var pixmap=new Pixmap(64,64,Pixmap.Format.RGBA8888);
        pixmap.setBlending(Pixmap.Blending.None);
        for (int y=0;y<64;y++) for (int x=0;x<64;x++) {
            double d=Math.hypot(Math.max(0,Math.abs(x-31.5)-18.5),Math.max(0,Math.abs(y-31.5)-18.5));
            int alpha=Math.round(255*MathUtils.clamp((float)(13.1-d),0,1));
            pixmap.drawPixel(x,y,0xffffff00|alpha);
        }
        pixels=new Texture(pixmap);
        pixels.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
        pixmap.dispose();
        rounds=new NinePatch(new TextureRegion(pixels),14,14,14,14);
        text.getRegion().getTexture().setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
        display.getRegion().getTexture().setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
    }

    void size(int w,int h) {
        width=w;
        height=h;
        left=MathUtils.clamp(Math.round(w*.386f),312,Math.round(w*.48f));
        scale=Math.max(.64f,Math.min(h/720f,left/474f));
        rounds.setLeftWidth(9*scale);
        rounds.setRightWidth(9*scale);
        rounds.setTopHeight(9*scale);
        rounds.setBottomHeight(9*scale);
        screen.setToOrtho2D(0,0,w,h);
        batch.setProjectionMatrix(screen);
    }

    int left() { return left; }
    boolean isFace() { return category==Category.FACE || category==Category.HEAD || category==Category.HAIR; }
    private Slot slot() { return category==Category.HAIR?hairSlot:wearSlot; }

    List<CharacterWardrobe.Part> visibleItems() {
        return category==Category.HAIR || category==Category.WEAR?wardrobe.choices(slot()):List.of();
    }

    void draw(float dt) {
        fade=Math.min(1,fade+dt*5);
        var previousFocus=focused==null?"":focused.id();
        hits.clear();
        float margin=25*scale, inner=left-2*margin;
        float heading=177*scale;
        float footer=height-181*scale;
        scrollArea=new Box(margin,heading+51*scale,inner,Math.max(52,footer-heading-58*scale));

        batch.begin();
        block(PAPER,0,0,left,height);
        block(RULE,left-1,0,1,height);
        block(new Color(.10f,.13f,.08f,.18f),left,0,4*scale,height);
        round(OLIVE,margin,16*scale,32*scale,28*scale);
        leafIcon(margin+16*scale,30*scale,LIGHT);
        label(tr("brand"),margin+43*scale,30*scale,15,OLIVE);
        title(tr("title"),margin,72*scale,43,INK);
        float tabWidth=(inner-4*7*scale)/5;
        int i=0;
        for (var option:Category.values()) {
            float x=margin+i++*(tabWidth+7*scale);
            var box=new Box(x,101*scale,tabWidth,64*scale);
            boolean selected=option==category;
            button("tab-"+option.name(),box,"",selected?OLIVE:LIGHT,INK,true,()->select(option));
            icon(option,x+tabWidth/2,box.y+20*scale,selected?LIGHT:OLIVE);
            centered(tr("category."+option.name()),box.x,box.w,box.y+48*scale,17,selected?LIGHT:INK);
        }
        title(tr("category."+category.name()),margin,heading+22*scale,34,INK);
        button("reset-category",new Box(left-margin-164*scale,heading+2*scale,164*scale,42*scale),
            tr("reset-category"),LIGHT,MUTED,true,()->creator.reset(category));
        batch.end();

        beginClip(scrollArea);
        batch.begin();
        drawContents();
        batch.end();
        Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST);

        batch.begin();
        scrollRail();
        float y=footer;
        block(RULE,margin,y-4*scale,inner,1);
        row(margin,y+5*scale,inner,41,new String[]{"random","wild"},new String[]{tr("random"),tr("wild")},
            new boolean[]{true,true},new Runnable[]{()->creator.randomize(false),()->creator.randomize(true)});
        float actionY=y+53*scale, key=40*scale;
        historyButton("undo",new Box(margin,actionY,key,41*scale),false,creator.canUndo(),creator::undo);
        historyButton("redo",new Box(margin+key+6*scale,actionY,key,41*scale),true,creator.canRedo(),creator::redo);
        float start=2*key+12*scale;
        row(margin+start,actionY,inner-start,41,new String[]{"reset-all","save","load"},
            new String[]{tr("reset"),tr("save"),tr("load")},new boolean[]{true,true,true},
            new Runnable[]{creator::resetAll,creator::save,creator::load});
        button("confirm",new Box(margin,y+102*scale,inner,50*scale),tr("confirm"),OLIVE,LIGHT,true,creator::confirm);
        centered(creator.message(),margin,inner,y+167*scale,16,MUTED);
        drawPreview();
        if (creator.confirmed()) drawConfirmation();
        batch.end();
        focused=hits.stream().filter(h->h.id.equals(previousFocus)).findFirst().orElse(null);
    }

    private void drawContents() {
        float x=scrollArea.x+4*scale, w=scrollArea.w-21*scale;
        float start=scrollArea.y-scroll;
        float y=start+4*scale;
        var model=creator.current();
        if (category==Category.FACE) {
            label(tr("iris"),x+4*scale,y+19*scale,20,INK);
            swatches("eyes",x+111*scale,y,w-111*scale,IRIS,model.eyes(),creator::eyeColor);
            y+=54*scale;
        }
        for (var key:Measure.values()) if (key.category==category) {
            slider(key,x,y,w,model.get(key));
            y+=63*scale;
        }
        if (category==Category.HAIR || category==Category.WEAR) {
            var slots=category==Category.HAIR?HAIR:WEAR;
            float wSlot=(w-(slots.size()-1)*6*scale)/slots.size();
            int i=0;
            for (var pick:slots) {
                var box=new Box(x+(wSlot+6*scale)*i++,y,wSlot,44*scale);
                boolean selected=pick==slot();
                paintButton("slot-"+pick.name(),box,tr("slot."+pick.name()),selected?CHOSEN:LIGHT,INK,true,()->{
                    if (category==Category.HAIR) hairSlot=pick;
                    else wearSlot=pick;
                    scroll=0;
                    fade=.65f;
                },true);
            }
            y+=54*scale;
            Slot slot=slot();
            var active=model.get(slot);
            label(tr("color"),x,y+17*scale,18,MUTED);
            swatches("main",x+82*scale,y,w-82*scale,PALETTE,active.color(),c->creator.itemColor(slot,c,false));
            y+=43*scale;
            if (slot==Slot.UPPER || slot==Slot.LOWER) {
                label(tr("trim"),x,y+17*scale,18,MUTED);
                swatches("trim",x+82*scale,y,w-82*scale,PALETTE,active.trim(),c->creator.itemColor(slot,c,true));
                y+=45*scale;
            }
            float cardWidth=(w-10*scale)/2, cardHeight=124*scale;
            var options=wardrobe.choices(slot);
            for (int item=0;item<=options.size();item++) {
                CharacterWardrobe.Part part=item==0?null:options.get(item-1);
                var card=new Box(x+(item%2)*(cardWidth+10*scale),y+(item/2)*(cardHeight+9*scale),cardWidth,cardHeight);
                drawItem(part,slot,card,part==null?active.id().isEmpty():active.id().equals(part.id()));
            }
            y+=(options.size()/2+1)*(cardHeight+9*scale);
        }
        contentHeight=y-start;
        scroll=Math.min(scroll,Math.max(0,contentHeight-scrollArea.h));
    }

    private void slider(Measure key,float x,float y,float w,float value) {
        var box=new Box(x,y,w,60*scale);
        if (!box.overlaps(scrollArea)) return;
        String id="slider-"+key.name();
        round(hover(box,true)?HOVER:LIGHT,box.x,box.y,box.w,box.h-3*scale);
        label(tr("measure."+key.name()),x+12*scale,y+15*scale,20,INK);
        String number=key==Measure.HEIGHT?Math.round(172*(1+.29f*value))+" см":Math.round(value*100)+ "%";
        right(number,x+w-12*scale,y+15*scale,18,OLIVE);
        float py=y+40*scale, start=x+17*scale, track=w-34*scale;
        float knob=start+track*(value+1)*.5f, center=start+track/2;
        capsule(TRACK,start,py-4*scale,track,9*scale);
        if (Math.abs(knob-center)>1) capsule(OLIVE,Math.min(center,knob),py-4*scale,Math.abs(knob-center),9*scale);
        block(GOLD,center-scale,py-7*scale,2*scale,14*scale);
        round(TRACK,knob-13*scale,py-10*scale,26*scale,25*scale);
        round(focused(id)?GOLD:OLIVE,knob-12*scale,py-12*scale,24*scale,24*scale);
        round(pressed(id)?PRESSED:CREAM,knob-9*scale,py-9*scale,18*scale,18*scale);
        var ground=new Box(x,y+21*scale,w,39*scale);
        hits.add(new Hit(id,ground,null,new Slider(key,start,track)));
    }

    private void swatches(String group,float x,float y,float width,String[] colors,String selected,
                          java.util.function.Consumer<String> choose) {
        float cell=Math.min(42*scale,width/colors.length);
        for (int i=0;i<colors.length;i++) {
            String hex=colors[i];
            var swatch=new Box(x+cell*i,y,cell-2*scale,33*scale);
            if (!swatch.overlaps(scrollArea)) continue;
            String id=group+"-"+i;
            Color rim=hex.equals(selected)?OLIVE:pressed(id)||hover(swatch,true)?GOLD:RULE;
            round(rim,swatch.x,swatch.y,swatch.w,swatch.h);
            round(Color.valueOf(hex.isEmpty()?"553724":hex),swatch.x+3*scale,swatch.y+3*scale,
                swatch.w-6*scale,swatch.h-6*scale);
            hits.add(new Hit(id,swatch,()->choose.accept(hex),null));
        }
    }

    private void drawItem(CharacterWardrobe.Part part,Slot slot,Box box,boolean selected) {
        if (!box.overlaps(scrollArea)) return;
        String id=part==null?"":part.id();
        String control="item-"+(id.isEmpty()?"none":id);
        var fill=pressed(control)?PRESSED:selected?CHOSEN:hover(box,true)?HOVER:LIGHT;
        round(focused(control)?GOLD:selected?OLIVE:RULE,box.x,box.y,box.w,box.h);
        round(fill,box.x+1.5f,box.y+1.5f,box.w-3,box.h-3);
        if (part==null) {
            round(RULE,box.x+box.w*.5f-24*scale,box.y+23*scale,48*scale,43*scale);
            block(MUTED,box.x+(box.w-18*scale)/2,box.y+44*scale,18*scale,2*scale);
        } else {
            var region=thumbnails.get(id);
            if (region!=null) {
                float side=96*scale;
                batch.setColor(1,1,1,fade);
                batch.draw(region,box.x+(box.w-side)/2,height-box.y-side-2*scale,side,side);
                batch.setColor(Color.WHITE);
            }
        }
        labelClamped(tr(control.replace("item-","item.")),box.x,box.y+106*scale,box.w,17,INK);
        hits.add(new Hit(control,box,()->creator.item(slot,part),null));
    }

    private void scrollRail() {
        if (contentHeight<=scrollArea.h) return;
        var thumb=thumb();
        round(RULE,thumb.x,scrollArea.y,thumb.w,scrollArea.h);
        round(draggingRail || hover(rail(),false)?OLIVE:Color.valueOf("849473"),thumb.x,thumb.y,thumb.w,thumb.h);
    }

    private Box rail() { return new Box(left-41*scale,scrollArea.y,22*scale,scrollArea.h); }

    private Box thumb() {
        float h=scrollArea.h, size=Math.max(34*scale,h*h/contentHeight);
        return new Box(left-36*scale,scrollArea.y+(h-size)*scroll/(contentHeight-h),8*scale,size);
    }

    private void drawPreview() {
        float x=left+22*scale,y=height-86*scale,w=width-left-44*scale;
        float pill=Math.min(w,448*scale), start=x+(w-pill)/2;
        round(new Color(.16f,.21f,.13f,.94f),start,y,pill,54*scale);
        String[] moves={"Idle","Walk","Run","Jump"};
        float step=(pill-12*scale)/4;
        for (int i=0;i<moves.length;i++) {
            String clip=moves[i];
            boolean chosen=creator.clip().equals(clip);
            button("clip-"+clip,new Box(start+6*scale+i*step,y+5*scale,step-2*scale,44*scale),tr("clip."+clip),
                chosen?CHOSEN:new Color(.24f,.29f,.19f,.9f),chosen?INK:LIGHT,true,()->creator.clip(clip));
        }
        centered(tr("hint"),x,w,height-16*scale,16,LIGHT);
        if (isFace()) button("frame-face",new Box(width-195*scale,19*scale,176*scale,44*scale),
            tr(creator.faceView()?"full-body":"face-detail"),LIGHT,OLIVE,true,creator::toggleFraming);
    }

    private void drawConfirmation() {
        hits.clear();
        block(new Color(.13f,.17f,.10f,.68f),0,0,width,height);
        float w=405*scale,h=148*scale,x=(width-w)/2,y=(height-h)/2;
        round(PAPER,x,y,w,h);
        centered(tr("done"),x,w,y+40*scale,24,OLIVE);
        button("edit-again",new Box(x+25*scale,y+79*scale,w-50*scale,46*scale),tr("edit-again"),OLIVE,LIGHT,true,creator::editAgain);
    }

    private void historyButton(String id,Box box,boolean redo,boolean enabled,Runnable action) {
        button(id,box,"",LIGHT,INK,enabled,action);
        float x=box.x+box.w/2,y=box.y+box.h/2, d=(redo?-1:1)*scale;
        Color color=enabled?OLIVE:TRACK;
        line(color,x+7*d,y+4*scale,x+7*d,y,2*scale);
        line(color,x+7*d,y,x-6*d,y,2*scale);
        line(color,x-6*d,y,x-1*d,y-5*scale,2*scale);
        line(color,x-6*d,y,x-1*d,y+5*scale,2*scale);
    }

    private void row(float x,float y,float w,int h,String[] ids,String[] names,boolean[] enabled,Runnable[] actions) {
        float gap=5*scale, cell=(w-(names.length-1)*gap)/names.length;
        for (int i=0;i<names.length;i++) button(ids[i],new Box(x+(cell+gap)*i,y,cell,h*scale),
            names[i],LIGHT,INK,enabled[i],actions[i]);
    }

    private void select(Category next) {
        if (category==next) return;
        category=next;
        scroll=0;
        fade=.52f;
        creator.categoryChanged();
    }

    private void button(String id,Box box,String title,Color background,Color fg,boolean enabled,Runnable action) {
        paintButton(id,box,title,background,fg,enabled,action,false);
    }

    private void paintButton(String id,Box box,String title,Color background,Color fg,boolean enabled,Runnable action,boolean clip) {
        if (clip && !box.overlaps(scrollArea)) return;
        Color color=background;
        if (!enabled) color=PAPER;
        else if (pressed(id)) color=background==OLIVE?DEEP_OLIVE:PRESSED;
        else if (hover(box,clip)) color=background==OLIVE?OLIVE_HOVER:background==LIGHT?HOVER:background;
        if (focused(id)) round(GOLD,box.x-2,box.y-2,box.w+4,box.h+4);
        round(background==OLIVE?DEEP_OLIVE:RULE,box.x,box.y+2*scale,box.w,box.h);
        round(color,box.x,box.y,box.w,box.h);
        if (!title.isEmpty()) {
            float size=box.h>=48*scale?21:18;
            size=Math.min(size,size*(box.w-9*scale)/Math.max(1,textWidth(title,size)));
            centered(title,box.x,box.w,box.y+box.h*.51f,size,enabled?fg:MUTED);
        }
        if (enabled) hits.add(new Hit(id,box,action,null));
    }

    boolean down(float x,float y,int button) {
        if (button!=Input.Buttons.LEFT) return x<left || creator.confirmed();
        if (!creator.confirmed() && contentHeight>scrollArea.h && rail().contains(x,y)) {
            var thumb=thumb();
            railOffset=y>=thumb.y && y<=thumb.y+thumb.h?y-thumb.y:thumb.h/2;
            draggingRail=true;
            dragRail(y);
            return true;
        }
        for (int i=hits.size()-1;i>=0;i--) {
            var pick=hits.get(i);
            if (!pick.box.contains(x,y) || inContent(pick) && !scrollArea.contains(x,y)) continue;
            active=focused=pick;
            if (pick.slider!=null) {
                creator.begin();
                slide(pick.slider,x);
            }
            return true;
        }
        return x<left || creator.confirmed();
    }

    boolean drag(float x,float y) {
        if (draggingRail) { dragRail(y); return true; }
        if (active==null) return false;
        if (active.slider!=null) slide(active.slider,x);
        return true;
    }

    boolean up(float x,float y) {
        if (draggingRail) { draggingRail=false; return true; }
        if (active==null) return false;
        var hit=active;
        active=null;
        if (hit.slider!=null) creator.end();
        else if (hit.box.contains(x,y) && (!inContent(hit) || scrollArea.contains(x,y))) hit.action.run();
        return true;
    }

    private void dragRail(float y) {
        float span=scrollArea.h-thumb().h;
        scroll=MathUtils.clamp((y-scrollArea.y-railOffset)/span,0,1)*(contentHeight-scrollArea.h);
    }

    private boolean pressed(String id) { return active!=null && active.id.equals(id); }
    private boolean focused(String id) { return focused!=null && focused.id.equals(id); }
    private boolean hover(Box box,boolean clip) {
        int x=Gdx.input.getX(), y=Gdx.input.getY();
        return box.contains(x,y) && (!clip || scrollArea.contains(x,y));
    }

    private void slide(Slider slider,float x) {
        float v=MathUtils.clamp((x-slider.x)/slider.width*2-1,-1,1);
        creator.slider(slider.key,Math.round(v*100)/100f);
    }

    private static boolean inContent(Hit hit) {
        return hit.slider!=null || hit.id.startsWith("item-") || hit.id.startsWith("main-") ||
            hit.id.startsWith("trim-") || hit.id.startsWith("eyes-") || hit.id.startsWith("slot-");
    }

    void wheel(float delta) { scroll=MathUtils.clamp(scroll+delta*63*scale,0,Math.max(0,contentHeight-scrollArea.h)); }

    boolean keyboard(int key) {
        if (key==Input.Keys.TAB && !hits.isEmpty()) {
            int index=focused==null?-1:hits.indexOf(focused);
            focused=hits.get(Math.floorMod(index+(Gdx.input.isKeyPressed(Input.Keys.SHIFT_LEFT)?-1:1),hits.size()));
            return true;
        }
        if (focused!=null && focused.slider!=null && (key==Input.Keys.LEFT || key==Input.Keys.RIGHT)) {
            var m=focused.slider.key;
            creator.begin();
            creator.slider(m,MathUtils.clamp(creator.current().get(m)+(key==Input.Keys.RIGHT?.05f:-.05f),-1,1));
            creator.end();
            return true;
        }
        if (focused!=null && focused.action!=null && (key==Input.Keys.ENTER || key==Input.Keys.SPACE)) {
            focused.action.run();
            return true;
        }
        return false;
    }

    Box target(String id) {
        for (var hit:hits) if (hit.id.equals(id)) {
            if (!inContent(hit)) return hit.box;
            float top=Math.max(hit.box.y,scrollArea.y);
            float bottom=Math.min(hit.box.y+hit.box.h,scrollArea.y+scrollArea.h);
            if (bottom-top>=12*scale) return new Box(hit.box.x,top,hit.box.w,bottom-top);
        }
        return null;
    }

    private void beginClip(Box b) {
        float sx=(float)Gdx.graphics.getBackBufferWidth()/width, sy=(float)Gdx.graphics.getBackBufferHeight()/height;
        Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST);
        Gdx.gl.glScissor((int)(b.x*sx),(int)((height-b.y-b.h)*sy),(int)(b.w*sx),(int)(b.h*sy));
    }

    private void title(String value,float x,float centerY,float size,Color color) {
        drawText(display,value,x,centerY,size,48,color);
    }

    private void label(String value,float x,float centerY,float size,Color color) {
        drawText(text,value,x,centerY,size,36,color);
    }

    private void drawText(BitmapFont font,String value,float x,float centerY,float size,float base,Color color) {
        font.getData().setScale(size*scale/base);
        font.setColor(color);
        font.draw(batch,value,x,height-centerY+font.getCapHeight()*.49f);
    }

    private float textWidth(String value,float size) {
        text.getData().setScale(size*scale/36);
        glyph.setText(text,value);
        return glyph.width;
    }

    private void centered(String value,float x,float w,float y,float size,Color color) {
        label(value,x+(w-textWidth(value,size))/2,y,size,color);
    }
    private void right(String value,float x,float y,float size,Color color) {
        label(value,x-textWidth(value,size),y,size,color);
    }
    private void labelClamped(String value,float x,float y,float w,float size,Color color) {
        if (textWidth(value,size)>w-8*scale) {
            while (value.length()>1 && textWidth(value+"...",size)>w-8*scale) {
                value=value.substring(0,value.length()-1);
            }
            value+="...";
        }
        centered(value,x,w,y,size,color);
    }

    private void leafIcon(float x,float y,Color color) {
        line(color,x-6*scale,y+5*scale,x+5*scale,y-5*scale,1.5f*scale);
        line(color,x-2*scale,y+1*scale,x-4*scale,y-5*scale,1.6f*scale);
        line(color,x+.8f*scale,y-1*scale,x+6*scale,y+1*scale,1.6f*scale);
    }

    private void icon(Category c,float x,float y,Color color) {
        float d=1.6f*scale;
        switch(c) {
            case BODY -> {
                round(color,x-3*d,y-5*d,6*d,6*d);
                line(color,x-6*d,y+7*d,x-4*d,y+3*d,1.6f*d);
                line(color,x-4*d,y+3*d,x+4*d,y+3*d,1.6f*d);
                line(color,x+4*d,y+3*d,x+6*d,y+7*d,1.6f*d);
            }
            case HEAD -> {
                round(color,x-5*d,y-6*d,10*d,12*d);
                round(INK,x-2*d,y-3*d,4*d,3*d);
            }
            case FACE -> {
                round(color,x-6*d,y-5*d,4*d,4*d);
                round(color,x+2*d,y-5*d,4*d,4*d);
                line(color,x-5*d,y+2*d,x,y+5*d,1.5f*d);
                line(color,x,y+5*d,x+5*d,y+2*d,1.5f*d);
            }
            case HAIR -> {
                line(color,x-6*d,y+4*d,x-2*d,y-4*d,1.8f*d);
                line(color,x-2*d,y-4*d,x+1*d,y+3*d,1.8f*d);
                line(color,x+1*d,y+3*d,x+6*d,y-4*d,1.8f*d);
            }
            case WEAR -> {
                line(color,x-7*d,y-3*d,x-4*d,y-6*d,1.7f*d);
                line(color,x-4*d,y-6*d,x+4*d,y-6*d,1.7f*d);
                line(color,x+4*d,y-6*d,x+7*d,y-3*d,1.7f*d);
                block(color,x-4*d,y-3*d,8*d,9*d);
            }
        }
    }

    private void line(Color c,float x,float y,float ex,float ey,float width) {
        float dx=ex-x,dy=y-ey;
        batch.setColor(c);
        batch.draw(pixels,x,height-y-width/2,0,width/2,(float)Math.hypot(dx,dy),width,
            1,1,MathUtils.atan2(dy,dx)*MathUtils.radDeg,15,15,1,1,false,false);
        batch.setColor(Color.WHITE);
    }

    private void round(Color c,float x,float y,float w,float h) {
        if (w<18*scale || h<18*scale) {
            batch.setColor(c);
            batch.draw(pixels,x,height-y-h,w,h);
            batch.setColor(Color.WHITE);
            return;
        }
        rounds.setColor(c);
        rounds.draw(batch,x,height-y-h,w,h);
    }

    private void capsule(Color color,float x,float y,float w,float h) {
        if (w<h) { round(color,x,y,w,h); return; }
        round(color,x,y,h,h);
        round(color,x+w-h,y,h,h);
        block(color,x+h/2,y,w-h,h);
    }

    private void block(Color c,float x,float y,float w,float h) {
        batch.setColor(c);
        batch.draw(pixels,x,height-y-h,w,h,15,15,1,1,false,false);
        batch.setColor(Color.WHITE);
    }

    @Override public void close() {
        display.dispose();
        text.dispose();
        batch.dispose();
        pixels.dispose();
    }
}
