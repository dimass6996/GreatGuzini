package village.vehicle;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.NinePatch;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane;
import com.badlogic.gdx.scenes.scene2d.ui.Slider;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.NinePatchDrawable;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.viewport.ScreenViewport;
import village.character.CharacterAppearance.Measure;

import java.util.HashMap;
import java.util.Map;
import java.util.function.DoubleConsumer;
import java.util.function.IntFunction;

final class VehicleUi implements AutoCloseable {
    private static final float WIDTH=340;
    private static final Color PAPER=Color.valueOf("f4ebd8"), INK=Color.valueOf("333026");
    private static final Color CREAM=Color.valueOf("fff9e9"), OLIVE=Color.valueOf("43573b"), MUTED=Color.valueOf("665f4e");
    private static final Color SELECTED=Color.valueOf("dce5ca"), WARM=Color.valueOf("d4c5a5");
    private final Stage stage=new Stage(new ScreenViewport());
    private final VehiclePreparationLab lab;
    private final BitmapFont body=new BitmapFont(Gdx.files.classpath("character-creator/text.fnt"));
    private final BitmapFont title=new BitmapFont(Gdx.files.classpath("character-creator/title.fnt"));
    private final Map<String,Actor> controls=new HashMap<>();
    private final Texture texture;
    private final TextButton.TextButtonStyle buttons,tabSelected;
    private final Label.LabelStyle copy,heading,muted;
    private final Slider.SliderStyle slider;
    private final Table dock=new Table();
    private final Table controlsArea=new Table();
    private final Label bottom;
    private final ScrollPane pane;
    private int tab;
    private float scale=1;

    VehicleUi(VehiclePreparationLab lab) {
        this.lab=lab;
        body.getData().setScale(.48f);
        title.getData().setScale(.65f);
        for (var font:new BitmapFont[]{body,title}) {
            font.getRegion().getTexture().setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
        }
        var image=new Pixmap(32,32,Pixmap.Format.RGBA8888);
        image.setBlending(Pixmap.Blending.None);
        for (int y=0;y<32;y++) for (int x=0;x<32;x++) {
            double d=Math.hypot(Math.max(0,Math.abs(x-15.5)-7.5),Math.max(0,Math.abs(y-15.5)-7.5));
            int a=(int)Math.round(255*Math.max(0,Math.min(1,8.2-d)));
            image.drawPixel(x,y,0xffffff00|a);
        }
        texture=new Texture(image);
        texture.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
        image.dispose();
        copy=new Label.LabelStyle(body,INK);
        muted=new Label.LabelStyle(body,MUTED);
        heading=new Label.LabelStyle(title,INK);
        buttons=new TextButton.TextButtonStyle(patch(CREAM),patch(WARM),patch(SELECTED),body);
        buttons.over=patch(SELECTED);
        buttons.fontColor=INK;
        tabSelected=new TextButton.TextButtonStyle(patch(OLIVE),patch(OLIVE),patch(OLIVE),body);
        tabSelected.fontColor=CREAM;
        slider=new Slider.SliderStyle(patch(WARM),patch(OLIVE));
        slider.knob.setMinWidth(23);
        slider.knob.setMinHeight(23);
        slider.background.setMinHeight(8);
        slider.knobBefore=patch(OLIVE);
        slider.knobBefore.setMinHeight(7);
        stage.addActor(dock);
        controlsArea.top().left();
        var track=patch(WARM);
        var thumb=patch(OLIVE);
        track.setMinWidth(8);
        thumb.setMinWidth(8);
        pane=new ScrollPane(controlsArea,new ScrollPane.ScrollPaneStyle(null,null,null,track,thumb));
        pane.setScrollingDisabled(true,false);
        pane.setFadeScrollBars(false);
        pane.setScrollbarsOnTop(false);
        pane.setOverscroll(false,false);
        pane.setFlickScroll(false);
        bottom=new Label("",muted);
        bottom.setWrap(true);
        rebuild(false);
    }

    Stage stage() { return stage; }
    int left() { return Math.round(scale*WIDTH); }

    void size(int w,int h) {
        if (w<1 || h<1) return;
        scale=Math.min(h/720f,w/860f);
        ((ScreenViewport)stage.getViewport()).setUnitsPerPixel(1/scale);
        stage.getViewport().update(w,h,true);
        dock.setBounds(0,0,WIDTH,h/scale);
        dock.invalidateHierarchy();
    }

    void draw(float dt) {
        bottom.setText(lab.status());
        stage.act(dt);
        stage.draw();
    }

    void refresh() { rebuild(true); }

    private NinePatchDrawable patch(Color color) {
        var p=new NinePatch(texture,9,9,9,9);
        p.setColor(color);
        return new NinePatchDrawable(p);
    }

    private void rebuild(boolean keepScroll) {
        float oldScroll=pane.getScrollY();
        dock.clear();
        controlsArea.clear();
        controls.clear();
        dock.setBackground(patch(PAPER));
        dock.top().left().pad(19,17,14,17);
        dock.add(new Label("ГАРАЖ ДЕРЕВНИ",muted)).left().row();
        dock.add(new Label(lab.definition().label(),heading)).left().padTop(3).padBottom(10).row();
        var tabs=new Table();
        String[] names={"Кузов","Посадка","Камера"};
        for (int i=0;i<names.length;i++) {
            int index=i;
            var button=button("tab-"+i,names[i],i==tab,()->{ tab=index; rebuild(false); });
            tabs.add(button).width(100).height(41).padRight(i==2?0:3);
        }
        dock.add(tabs).left().padBottom(14).row();
        if (tab==0) exterior();
        else if(tab==1) seating();
        else cameras();
        dock.add(pane).expand().fill().width(306).row();
        dock.add(bottom).width(300).height(58).left().padTop(9);
        dock.invalidateHierarchy();
        dock.validate();
        pane.layout();
        pane.setScrollY(keepScroll?oldScroll:0);
    }

    private void exterior() {
        section("Двери и панели");
        var def=lab.definition();
        paired(def.joints().size(),i->button("joint-"+i,def.joints().get(i).label(),
            lab.vehicle().open(i),()->lab.toggleJoint(i)));
        pair(button("open-all","Открыть все",false,()->lab.openAll(true)),
            button("close-all","Закрыть все",false,()->lab.openAll(false)));
        section("Краска кузова");
        paired(def.paints().size(),i->button("paint-"+i,def.paints().get(i).label(),
            lab.vehicle().paint()==i,()->lab.paint(i)));
        pair(button("lights",lab.vehicle().lights()?"Свет включён":"Включить фары",lab.vehicle().lights(),lab::toggleLights),
            button("spin","Прокрутить",false,lab::spin));
        slider("steer","Руль и колёса",lab.steeringInput()/33f,lab::steerSlider);
        section("Геометрия");
        pair(button("raw",lab.vehicle().isOriginal()?"Показать результат":"Показать исходник",lab.vehicle().isOriginal(),lab::toggleRaw),
            button("lod","LOD "+lab.vehicle().lod(),false,lab::cycleLod));
    }

    private void seating() {
        section("Место");
        paired(lab.definition().seats().size(),i->button("seat-"+i,lab.definition().seats().get(i).label(),
            lab.seatIndex()==i,()->lab.selectSeat(i)));
        pair(button("sit",lab.isSeated()?"Выйти":"Посадить",lab.isSeated(),lab::toggleOccupant),
            button("fill","Все места",lab.occupied()==lab.definition().seats().size(),lab::fill));
        wide(button("saved","Загрузить сохранённый образ",false,lab::load));
        pair(button("seat-cockpit","Глазами водителя",false,()->lab.view("inside")),
            button("seat-hands","Кисти и педали",false,()->lab.view("hands")));
        wide(button("seat-bounds",lab.debug()?"Скрыть габариты":"Габариты тела и салона",lab.debug(),lab::toggleDebug));
        section("Проверочные образы");
        String[] names={"175 см","122 см","222 см","Полный","Живот и руки","Большая голова"};
        for (int i=0;i<names.length;i+=2) {
            int index=i;
            pair(button("profile-"+i,names[i],false,()->lab.profile(index)),
                button("profile-"+(i+1),names[i+1],false,()->lab.profile(index+1)));
        }
        section("Регулировка посадки");
        slider("slide","Сиденье вперёд / назад",lab.slideInput(),lab::slide);
        slider("lift","Высота сиденья",lab.liftInput(),lab::lift);
        section("Пропорции для примерки");
        measure(Measure.HEIGHT,"Рост");
        measure(Measure.MASS,"Полнота");
        measure(Measure.TORSO_WIDTH,"Ширина корпуса");
        measure(Measure.TORSO_DEPTH,"Глубина корпуса");
        measure(Measure.BELLY,"Живот");
        measure(Measure.ARM_LENGTH,"Длина рук");
        measure(Measure.LEG_LENGTH,"Длина ног");
        measure(Measure.HEAD_SIZE,"Размер головы");
    }

    private void cameras() {
        section("Точка обзора");
        pair(button("orbit","Общий план",false,()->lab.view("orbit")),
             button("inside","Из салона",false,()->lab.view("inside")));
        pair(button("front","Спереди",false,()->lab.view("front")),
             button("rear","Сзади",false,()->lab.view("rear")));
        pair(button("side","Сбоку",false,()->lab.view("side")),
             button("cargo","Багажник",false,()->lab.view("cargo")));
        pair(button("top","Салон сверху",false,()->lab.view("top")),
             button("hands","От пассажира",false,()->lab.view("hands")));
        pair(button("instruments","Панель приборов",false,()->lab.view("instruments")),
             button("lamps","Передние фары",false,()->lab.view("lamps")));
        pair(button("wheel","Колесо вблизи",false,()->lab.view("wheel")),
             button("tail-lamps","Задние фонари",false,()->lab.view("tail-lamps")));
        section("Диагностика");
        wide(button("debug",lab.debug()?"Скрыть коллизии и точки":"Коллизии и посадочные точки",lab.debug(),lab::toggleDebug));
        var tips=new Label("Перетащите мышью по сцене, чтобы повернуть камеру. Колесо приближает. В салоне мышь управляет направлением взгляда.",muted);
        tips.setWrap(true);
        controlsArea.add(tips).width(284).padTop(11).left().row();
    }

    private void measure(Measure m,String label) {
        slider(m.name(),label,lab.appearance().get(m),value->lab.measure(m,(float)value));
    }

    private void section(String text) {
        controlsArea.add(new Label(text,copy)).left().padTop(9).padBottom(6).row();
    }

    private void slider(String id,String name,float value,DoubleConsumer change) {
        var row=new Table();
        var text=new Label(name,copy);
        var label=new Label(percent(value),muted);
        label.setAlignment(Align.right);
        var bar=new Slider(-1,1,.01f,false,slider);
        bar.setValue(value);
        controls.put(id,bar);
        bar.addListener(new ChangeListener() {
            @Override public void changed(ChangeEvent event,Actor actor) {
                label.setText(percent(bar.getValue()));
                change.accept(bar.getValue());
            }
        });
        row.add(text).left().expandX();
        row.add(label).right();
        row.row();
        row.add(bar).colspan(2).width(281).height(35);
        controlsArea.add(row).width(285).left().padTop(5).row();
    }

    private static String percent(float value) { return Math.round(value*100)+"%"; }

    private TextButton button(String id,String text,boolean active,Runnable listener) {
        var control=new TextButton(text,active?tabSelected:buttons);
        control.getLabel().setWrap(true);
        control.getLabel().setAlignment(Align.center);
        control.addListener(new ChangeListener() {
            @Override public void changed(ChangeEvent event,Actor actor) { listener.run(); }
        });
        controls.put(id,control);
        return control;
    }

    private void pair(TextButton a,TextButton b) {
        var row=new Table();
        row.add(a).width(142).height(39).padRight(6);
        row.add(b).width(142).height(39);
        controlsArea.add(row).left().padBottom(5).row();
    }

    private void paired(int size,IntFunction<TextButton> create) {
        for (int i=0;i<size;i+=2) pair(create.apply(i),i+1<size?create.apply(i+1):null);
    }

    private void wide(TextButton button) {
        controlsArea.add(button).width(290).height(41).left().padBottom(5).row();
    }

    void click(String id) {
        var button=(TextButton)controls.get(id);
        if (button==null) throw new IllegalStateException("Missing control "+id);
        button.fire(new ChangeListener.ChangeEvent());
    }

    @Override public void close() {
        stage.dispose();
        texture.dispose();
        body.dispose();
        title.dispose();
    }
}
