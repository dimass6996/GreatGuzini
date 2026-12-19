package village.character;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Matrix4;

import village.dev.LabHud;

import java.util.List;
import java.util.Locale;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

final class CharacterPhysicsPanel {
    private record Slider(String label,float min,float max,DoubleSupplier get,DoubleConsumer set) {}
    static final String[] PRESETS={"Устойчивый","Мягкая физика","Расслабленный","Жёсткие мышцы","Пьяный персонаж"};
    private static final Color TRACK=Color.valueOf("525a47"),KNOB=Color.valueOf("dcd3a0");
    enum Page { PHYSICS, MUSCLES, GAIT, CAMERA }

    private final List<Slider> physics,muscles,gait,camera;
    private List<Slider> rows;
    private final Runnable retune;
    private final IntConsumer preset;
    private final Supplier<String> save,saveCamera;
    private String saveStatus="";
    private final Matrix4 projection=new Matrix4();
    private LabHud layout;
    private int active=-1;
    private static final int PANEL=406,TOP=64,ROW=25,START=238,END=382;

    CharacterPhysicsPanel(RagdollSettings s,CharacterPhysicsCamera view,Runnable retune,IntConsumer preset,Supplier<String> save) {
        this.retune=retune;
        this.preset=preset;
        this.save=save;
        saveCamera=view::savePreferences;
        camera=List.of(new Slider("Угол обзора, град.",CharacterPhysicsCamera.MIN_FOV,CharacterPhysicsCamera.MAX_FOV,view::fov,v->view.fov((float)v)),
            new Slider("Покачивание",0,1,view::bobIntensity,v->view.bobIntensity((float)v)));
        physics=List.of(new Slider("Масса, кг",38,132,()->s.mass,v->s.mass=(float)v),
            new Slider("Доля торса",.55f,1.65f,()->s.torsoBias,v->s.torsoBias=(float)v),
            new Slider("Трение",.1f,1.45f,()->s.friction,v->s.friction=(float)v),
            new Slider("Упругость",0,.45f,()->s.bounce,v->s.bounce=(float)v),
            new Slider("Линейное затухание",0,.78f,()->s.linear,v->s.linear=(float)v),
            new Slider("Угловое затухание",0,.90f,()->s.angular,v->s.angular=(float)v),
            new Slider("Жёсткость суставов P",.1f,1.9f,()->s.stiffness,v->s.stiffness=(float)v),
            new Slider("Сила мышц",0,1.65f,()->s.strength,v->s.strength=(float)v),
            new Slider("Демпфирование D",.1f,2,()->s.muscleDamping,v->s.muscleDamping=(float)v),
            new Slider("Лимит момента",.15f,1.85f,()->s.torque,v->s.torque=(float)v),
            new Slider("Стабилизация торса",0,1.8f,()->s.trunkSupport,v->s.trunkSupport=(float)v),
            new Slider("Стабилизация опоры",0,1.65f,()->s.balance,v->s.balance=(float)v),
            new Slider("Скорость ходьбы",.15f,2.4f,()->s.walkSpeed,v->s.walkSpeed=(float)v),
            new Slider("Высота прыжка, м",.32f,1.08f,()->s.jumpHeight,v->s.jumpHeight=(float)v),
            new Slider("Порог потери опоры",.45f,1.65f,()->s.fallThreshold,v->s.fallThreshold=(float)v),
            new Slider("Движение камеры",0,1,()->s.camera,v->s.camera=(float)v),
            new Slider("Стабилизация вида",0,1,()->s.horizon,v->s.horizon=(float)v));
        var names=java.util.Map.of("pelvis","Таз","chest","Позвоночник","head","Шея и голова",
            "upper_arm","Плечи","forearm","Локти","hand","Кисти","thigh","Бёдра","shin","Колени","foot","Голеностопы");
        var sliders=new java.util.ArrayList<Slider>();
        for (var group:s.tone.keySet())
            sliders.add(new Slider(names.get(group),0,1.85f,()->s.tone.get(group),value->s.tone.put(group,(float)value)));
        muscles=List.copyOf(sliders);
        gait=List.of(new Slider("Высота таза",.80f,1.08f,()->s.gait.pelvisHeight,v->s.gait.pelvisHeight=(float)v),
            new Slider("Поддержка тела",0,1.40f,()->s.gait.support,v->s.gait.support=(float)v),
            new Slider("Демпфирование",6,36,()->s.gait.damping,v->s.gait.damping=(float)v),
            new Slider("Лимит от веса тела",.70f,2.4f,()->s.gait.forceLimit,v->s.gait.forceLimit=(float)v),
            new Slider("Длина шага",.40f,1.08f,()->s.gait.stepLength,v->s.gait.stepLength=(float)v),
            new Slider("Подъём ступни",.09f,.43f,()->s.gait.lift,v->s.gait.lift=(float)v),
            new Slider("Частота шагов, Гц",1.8f,4.7f,()->s.gait.cadence,v->s.gait.cadence=(float)v),
            new Slider("Ширина постановки",.90f,1.40f,()->s.gait.width,v->s.gait.width=(float)v),
            new Slider("Жёсткость коленей",.40f,2,()->s.gait.knees,v->s.gait.knees=(float)v),
            new Slider("Жёсткость голеностопа",.40f,2,()->s.gait.ankles,v->s.gait.ankles=(float)v),
            new Slider("Покачивание торса",0,1.70f,()->s.gait.sway,v->s.gait.sway=(float)v));
        show(Page.PHYSICS);
    }

    void show(Page page) {
        rows=switch (page) {
            case PHYSICS -> physics;
            case MUSCLES -> muscles;
            case GAIT -> gait;
            case CAMERA -> camera;
        };
        saveStatus="";
        active=-1;
    }

    void draw(ShapeRenderer shapes,SpriteBatch batch,BitmapFont font,BitmapFont title,int width,int height,int index) {
        layout=LabHud.fit(width,height);
        float h=layout.height();
        layout.project(projection);
        shapes.setProjectionMatrix(projection);
        batch.setProjectionMatrix(projection);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(.091f,.123f,.083f,.98f);
        shapes.rect(16,rows==camera?h-292:h-666,PANEL,rows==camera?240:614);
        for (int i=0;i<rows.size();i++) {
            var row=rows.get(i);
            float y=h-TOP-i*ROW-66;
            shapes.setColor(TRACK);
            shapes.rect(START,y,END-START,6);
            float x=START+(END-START)*(float)((row.get.getAsDouble()-row.min)/(row.max-row.min));
            shapes.setColor(KNOB);
            shapes.rect(START,y,x-START,6);
            shapes.circle(x,y+3,7,14);
        }
        if (rows==gait || rows==camera) {
            shapes.setColor(TRACK);
            shapes.rect(27,h-(rows==camera?235:535),180,30);
        }
        for (int i=0;i<PRESETS.length && rows!=gait && rows!=camera;i++) {
            shapes.setColor(i==index?new Color(.31f,.37f,.21f,1):TRACK);
            shapes.rect(27+(i%2)*190,h-562-(i/2)*34,180,28);
        }
        shapes.end();
        batch.begin();
        title.draw(batch,rows==camera?"Первое лицо":rows==gait?"Физическая походка":rows==muscles?"Напряжение мышц":"Настройка физики",29,h-68);
        for (int i=0;i<rows.size();i++) {
            var row=rows.get(i);
            float y=h-TOP-i*ROW-61;
            font.draw(batch,row.label,30,y+4);
            var label=String.format(Locale.ROOT,"%.2f",row.get.getAsDouble());
            font.draw(batch,label,START-44,y+4);
        }
        if (rows==gait) {
            font.draw(batch,"Сохранить · Enter",40,h-513);
            font.draw(batch,saveStatus,30,h-555);
            font.draw(batch,"Высота и ширина зависят от пропорций.",30,h-593);
            font.draw(batch,"Длина и подъём заданы в долях длины ноги.",30,h-617);
        } else if (rows==camera) {
            font.draw(batch,"Сохранить · Enter",40,h-213);
            font.draw(batch,saveStatus,30,h-254);
        } else {
            for (int i=0;i<PRESETS.length;i++) font.draw(batch,PRESETS[i],37+(i%2)*190,h-541-(i/2)*34);
        }
        font.draw(batch,"F1 Физика · F2 Мышцы · F4 Походка · F7 Камера",31,h-(rows==camera?273:641));
        batch.end();
    }

    void savePage() {
        if (rows==gait) saveStatus=save.get();
        if (rows==camera) saveStatus=saveCamera.get();
    }

    boolean pointer(int x,int y,boolean start) {
        if (layout==null) return false;
        float px=x/layout.scale(),py=y/layout.scale();
        if (start) {
            active=-1;
            int saveY=rows==camera?205:505;
            if ((rows==gait || rows==camera) && px>=27 && px<=207 && py>=saveY && py<=saveY+30) {
                savePage();
                return true;
            }
            for (int i=0;i<PRESETS.length && rows!=gait && rows!=camera;i++) {
                if (Math.abs(px-(117+(i%2)*190))<90 && Math.abs(py-(548+(i/2)*34))<14) {
                    preset.accept(i);return true;
                }
            }
            int row=Math.round((py-(TOP+63))/ROW);
            if (px<START-9 || px>END+14 || row<0 || row>=rows.size()) return false;
            active=row;
        }
        if (active<0) return false;
        var row=rows.get(active);
        double value=row.min+(row.max-row.min)*Math.clamp((px-START)/(END-START),0,1);
        row.set.accept(value);
        if (rows==physics && active<6) retune.run();
        return true;
    }
}
