package village.building.core;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Matrix4;

import java.util.List;

import static com.badlogic.gdx.Input.Keys.*;

final class CatalogMenu implements AutoCloseable {
    private static final float WIDTH=1136, HEIGHT=565, ROW=40;
    private static final int CARDS=6;
    private static final Color PANEL=Color.valueOf("1d2723"), TILE=Color.valueOf("29362f"), ACTIVE=Color.valueOf("3f5042"),
        EDGE=Color.valueOf("cda76b"), INK=Color.valueOf("f4ebd8"), SUB=Color.valueOf("bdc8b7");
    private static final float CARD_X=464, CARD_Y=HEIGHT-128, CARD_W=205, CARD_H=163, GAP=12;
    private final BuildingCatalog catalog=BuildingCatalog.installed();
    private final CatalogThumbnails images;
    private final List<ImportedArchitecture> imported;
    private final List<BuildingCatalog.Category> categories;
    private final BitmapFont font=new BitmapFont(Gdx.files.classpath("fonts/red-hat-text.fnt"));
    private final GlyphLayout measure = new GlyphLayout();
    private int section, item, variant, focus;
    private Layout layout;

    private record Layout(float x,float y,float scale,int screenHeight) {
        float x(float value) {return x+value*scale;}
        float y(float value) {return y+value*scale;}
        float inputX(int value) {return (value-x)/scale;}
        float inputY(int value) {return (screenHeight-value-y)/scale;}
        int mouseX(float value) {return Math.round(x(value));}
        int mouseY(float value) {return Math.round(screenHeight-y(value));}
    }

    CatalogMenu(BuildingStandard standard) { this(standard,List.of()); }

    CatalogMenu(BuildingStandard standard,ImportedArchitecture art) {
        this(standard,art==null?List.of():List.of(art));
    }

    CatalogMenu(BuildingStandard standard,List<ImportedArchitecture> art) {
        imported=List.copyOf(art);
        categories=catalog.categories().stream()
            .map(category -> new BuildingCatalog.Category(category.name(),category.types().stream()
                .filter(type -> !variants(type.id()).isEmpty()).toList()))
            .filter(category -> !category.types().isEmpty()).toList();
        images=new CatalogThumbnails(standard,imported);
        font.getRegion().getTexture().setFilter(com.badlogic.gdx.graphics.Texture.TextureFilter.Linear,
            com.badlogic.gdx.graphics.Texture.TextureFilter.Linear);
        resize(Gdx.graphics.getWidth(),Gdx.graphics.getHeight());
    }

    void resize(int width,int height) {
        float scale=Math.max(.05f,Math.min((width-28)/WIDTH,(height-28)/HEIGHT));
        layout=new Layout((width-WIDTH*scale)/2,(height-HEIGHT*scale)/2,scale,height);
    }

    void open(BuildingCatalog.Variant equipped) {
        if(equipped==null) return;
        for(int category=0;category<categories.size();category++) {
            var types=categories.get(category).types();
            int type=types.indexOf(equipped.type());
            if(type>=0) {
                section=category;item=type;
                variant=Math.max(0,variants().indexOf(equipped));
                focus=1;
                return;
            }
        }
    }

    private List<BuildingCatalog.StructuralType> items() {return categories.get(section).types();}
    List<BuildingCatalog.Variant> variants(String type) {
        return catalog.variants(type).stream()
            .filter(v -> imported.isEmpty() ? !ImportedArchitecture.supports(v) && !ImportedArchitecture.brickVariant(v) && !ImportedArchitecture.highTechVariant(v)
                                        : imported.stream().anyMatch(a->a.offered(v)))
            .sorted(java.util.Comparator.comparing(v->imported.stream().anyMatch(a->a.renders(v))?0:1)).toList();
    }
    private List<BuildingCatalog.Variant> variants() {return variants(items().get(item).id());}
    private BuildingCatalog.Variant selected() {return variants().get(variant);}
    private int page() {return variant/CARDS;}
    private void selectSection(int next) {section=next;item=0;variant=0;}
    private void selectItem(int next) {item=next;variant=0;}

    BuildingCatalog.Variant key(int key) {
        switch(key) {
            case TAB -> focus=Math.floorMod(focus+(Gdx.input.isKeyPressed(SHIFT_LEFT)?-1:1),3);
            case LEFT, RIGHT -> {
                if(focus==2) variant=Math.floorMod(variant+(key==RIGHT?1:-1),variants().size());
                else focus=Math.clamp(focus+(key==RIGHT?1:-1),0,2);
            }
            case UP, DOWN -> {
                int step=key==DOWN?1:-1;
                if(focus==0) selectSection(Math.floorMod(section+step,categories.size()));
                else if(focus==1) selectItem(Math.floorMod(item+step,items().size()));
                else variant=Math.floorMod(variant+step*3,variants().size());
            }
            case ENTER, SPACE -> {
                if(focus==2) return selected();
                focus++;
            }
            default -> { }
        }
        return null;
    }

    BuildingCatalog.Variant click(int mouseX,int mouseY) {
        float x=layout.inputX(mouseX), y=layout.inputY(mouseY);
        if(y<35 || y>HEIGHT-92) return null;
        int line=(int)((HEIGHT-92-y)/ROW);
        if(x>=23 && x<218 && line<categories.size()) {
            selectSection(line);focus=1;return null;
        }
        if(x>=233 && x<447 && line<items().size()) {
            selectItem(line);focus=2;return null;
        }
        if(y<72 && x>=918) {
            int pages=(variants().size()+CARDS-1)/CARDS;
            int next=Math.floorMod(page()+(x<1010?-1:1),pages);
            variant=next*CARDS;
            return null;
        }
        int first=page()*CARDS;
        for(int i=0;i<Math.min(CARDS,variants().size()-first);i++) {
            float left=cardX(i), bottom=cardY(i);
            if(x>=left && x<left+CARD_W && y>=bottom && y<bottom+CARD_H) {
                variant=first+i;focus=2;return selected();
            }
        }
        return null;
    }

    private static float cardX(int index) {return CARD_X+index%3*(CARD_W+GAP);}
    private static float cardY(int index) {return CARD_Y-CARD_H-index/3*(CARD_H+GAP);}
    private float rowY(int index) {return HEIGHT-92-(index+1)*ROW;}
    int categoryX() {return layout.mouseX(100);}
    int categoryY(BuildingCatalog.StructuralType type) {
        for(int i=0;i<categories.size();i++) if(categories.get(i).types().contains(type))
            return layout.mouseY(rowY(i)+ROW/2);
        throw new IllegalArgumentException(type.id());
    }
    int typeX() {return layout.mouseX(310);}
    int typeY(BuildingCatalog.StructuralType type) {return layout.mouseY(rowY(items().indexOf(type))+ROW/2);}
    int nextPageX() { return layout.mouseX(1050); }
    int nextPageY() { return layout.mouseY(44); }
    boolean isOnPage(BuildingCatalog.Variant target) {
        return variants().indexOf(target)/CARDS==page();
    }
    int variantX(BuildingCatalog.Variant target) {return layout.mouseX(cardX(variants().indexOf(target)%CARDS)+CARD_W/2);}
    int variantY(BuildingCatalog.Variant target) {return layout.mouseY(cardY(variants().indexOf(target)%CARDS)+CARD_H/2);}

    void draw(ShapeRenderer shapes, SpriteBatch batch, Matrix4 projection) {
        var visible=variants().subList(page()*CARDS,Math.min((page()+1)*CARDS,variants().size()));
        var small=items().stream().map(t -> images.get(!imported.isEmpty()?variants(t.id()).getFirst():catalog.defaultVariant(t.id()))).toList();
        var thumbnails=visible.stream().map(images::get).toList();
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glDisable(GL20.GL_CULL_FACE);
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA);
        shapes.setProjectionMatrix(projection);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(0,0,0,.49f);
        shapes.rect(0,0,Gdx.graphics.getWidth(),Gdx.graphics.getHeight());
        rect(shapes,PANEL,0,0,WIDTH,HEIGHT);
        rect(shapes,EDGE,20,HEIGHT-66,WIDTH-40,1);
        for(int i=0;i<categories.size();i++) {
            rect(shapes,i==section?ACTIVE:TILE,23,rowY(i)+3,195,34);
            if(i==section && focus==0) rect(shapes,EDGE,23,rowY(i)+3,3,34);
        }
        for(int i=0;i<items().size();i++) {
            rect(shapes,i==item?ACTIVE:TILE,233,rowY(i)+3,212,34);
            if(i==item && focus==1) rect(shapes,EDGE,233,rowY(i)+3,3,34);
        }
        for(int i=0;i<visible.size();i++) {
            float x=cardX(i),y=cardY(i);
            int index=page()*CARDS+i;
            if(index==variant) rect(shapes,EDGE,x-1,y-1,CARD_W+2,CARD_H+2);
            rect(shapes,index==variant?ACTIVE:TILE,x,y,CARD_W,CARD_H);
        }
        shapes.end();

        batch.setProjectionMatrix(projection);
        batch.begin();
        drawText(batch,font,INK,"Building catalog",24,HEIGHT-20,1.9f);
        drawText(batch,font,SUB,"Q  Close     Tab / arrows  Browse     Enter  Equip",713,HEIGHT-30,1.05f);
        drawText(batch,font,SUB,"Category",25,HEIGHT-75,1.05f);
        drawText(batch,font,SUB,"Building piece",235,HEIGHT-75,1.05f);
        var type=items().get(item);
        drawText(batch,font,INK,title(type),CARD_X,HEIGHT-78,1.55f);
        drawText(batch,font,SUB,type.measure()+"  ·  Select a finish",CARD_X,HEIGHT-104,1.08f);

        for(int i=0;i<categories.size();i++)
            drawText(batch,font,i==section?INK:SUB,categories.get(i).name(),33,rowY(i)+25,1.12f);
        for(int i=0;i<items().size();i++) {
            image(batch,small.get(i),240,rowY(i)+4,49,32);
            drawText(batch,font,i==item?INK:SUB,title(items().get(i)),296,rowY(i)+24,1.04f);
        }
        for(int i=0;i<visible.size();i++) {
            float x=cardX(i), y=cardY(i);
            image(batch,thumbnails.get(i),x+6,y+44,CARD_W-12,CARD_H-50);
            var choice=visible.get(i);
            drawText(batch,font,INK,choice.finish().name(),x+11,y+34,1.18f);
            drawText(batch,font,SUB,choice.collection().name(),x+11,y+16,.99f);
        }
        if(variants().size()>CARDS)
            drawText(batch,font,INK,"<     "+(page()+1)+" / "+((variants().size()+CARDS-1)/CARDS)+"     >",929,49,1.12f);
        drawText(batch,font,SUB,"Unlimited pieces in this lab",23,27,1.03f);
        font.getData().setScale(1);
        font.setColor(Color.WHITE);
        batch.end();
    }

    private static String title(BuildingCatalog.StructuralType type) {return type.label().split(" / ",2)[0];}

    private void drawText(SpriteBatch batch, BitmapFont font, Color color, String value, float x,float y,float scale) {
        font.getData().setScale(scale*.67f*layout.scale());
        font.setColor(color);
        measure.setText(font,value);
        font.draw(batch,measure,layout.x(x),layout.y(y));
    }

    private void image(SpriteBatch batch,TextureRegion image,float x,float y,float w,float h) {
        batch.setColor(Color.WHITE);
        batch.draw(image,layout.x(x),layout.y(y),w*layout.scale(),h*layout.scale());
    }

    private void rect(ShapeRenderer shape,Color color,float x,float y,float w,float h) {
        shape.setColor(color);shape.rect(layout.x(x),layout.y(y),w*layout.scale(),h*layout.scale());
    }

    void verifyThumbnails() {
        for(var category:categories) for(var type:category.types())
            for(var variant:variants(type.id())) images.get(variant);
    }

    @Override public void close() {images.close();font.dispose();}
}
