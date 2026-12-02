package osu.ui;

import arc.*;
import arc.graphics.*;
import arc.graphics.g2d.*;
import arc.input.KeyCode;
import arc.math.Mathf;
import arc.scene.Element;
import arc.scene.Group;
import arc.scene.event.*;
import arc.util.Align;
import mindustry.graphics.Pal;
import mindustry.ui.Fonts;
import osu.skin.SkinLayout;

import static mindustry.Vars.*;

/** Оверлей-редактор: выбор элемента, перетаскивание, масштаб, поворот, сохранение. */
public class OsuSkinEditor extends Group{
    String selected = "health";
    boolean dragging;
    float dragX, dragY;
    Runnable onClose;

    public OsuSkinEditor(Runnable onClose){
        this.onClose = onClose;
        setFillParent(true);
        touchable = Touchable.enabled;
        SkinLayout.load();
        addListener(new InputListener(){
            @Override public boolean touchDown(InputEvent e, float x, float y, int p, KeyCode b){
                // выбираем ближайший элемент
                float hs = Core.graphics.getHeight() / 480f;
                float best = Float.MAX_VALUE;
                for(String id : SkinLayout.ELEMENTS){
                    SkinLayout.Item it = SkinLayout.get(id);
                    float ax = SkinLayout.anchorX(it.anchor, hs, Core.graphics.getWidth()) + it.x * hs;
                    float ay = SkinLayout.anchorY(it.anchor, hs, Core.graphics.getHeight()) - it.y * hs;
                    float d = Mathf.dst(x, y, ax, ay);
                    if(d < best && d < 120f){ best = d; selected = id; }
                }
                dragging = true; dragX = x; dragY = y;
                return true;
            }
            @Override public void touchDragged(InputEvent e, float x, float y, int p){
                if(!dragging) return;
                float hs = Core.graphics.getHeight() / 480f;
                SkinLayout.Item it = SkinLayout.get(selected);
                it.x += (x - dragX) / hs;
                it.y -= (y - dragY) / hs;
                dragX = x; dragY = y;
            }
            @Override public void touchUp(InputEvent e, float x, float y, int p, KeyCode b){ dragging = false; }
            @Override public boolean scrolled(InputEvent e, float x, float y, float ax, float ay){
                SkinLayout.Item it = SkinLayout.get(selected);
                it.scale = Mathf.clamp(it.scale - ay * 0.05f, 0.2f, 4f);
                return true;
            }
            @Override public boolean keyDown(InputEvent e, KeyCode k){
                SkinLayout.Item it = SkinLayout.get(selected);
                if(k == KeyCode.escape){ close(); return true; }
                if(k == KeyCode.left) it.x -= 1;
                if(k == KeyCode.right) it.x += 1;
                if(k == KeyCode.up) it.y -= 1;
                if(k == KeyCode.down) it.y += 1;
                if(k == KeyCode.q) it.rotation -= 5;
                if(k == KeyCode.e) it.rotation += 5;
                if(k == KeyCode.v) it.visible = !it.visible;
                if(k == KeyCode.a){ it.anchor = (it.anchor + 1) % 9; it.fixedAnchor = true; }
                if(k == KeyCode.r){ it.x = it.y = it.rotation = 0; it.scale = 1; it.visible = true; }
                if(k == KeyCode.s) SkinLayout.save();
                return true;
            }
        });
    }

    public void open(){
        Core.scene.add(this);
        Core.scene.setKeyboardFocus(this);
        ui.menuGroup.touchable = Touchable.disabled;
    }

    void close(){
        SkinLayout.save();
        ui.menuGroup.touchable = Touchable.childrenOnly;
        Core.scene.setKeyboardFocus(null);
        remove();
        if(onClose != null) onClose.run();
    }

    @Override public Element hit(float x, float y, boolean t){ return this; }

    @Override public void draw(){
        float w = Core.graphics.getWidth(), h = Core.graphics.getHeight();
        float hs = h / 480f;
        Draw.color(0, 0, 0, 0.6f);
        Fill.square(w / 2f, h / 2f, Math.max(w, h));
        // сетка HUD-пространства
        Draw.color(1, 1, 1, 0.08f);
        Lines.stroke(1f);
        for(int i = 0; i <= 640; i += 40) Lines.line(i * hs, 0, i * hs, h);
        for(int i = 0; i <= 480; i += 40) Lines.line(0, i * hs, w, i * hs);

        for(String id : SkinLayout.ELEMENTS){
            SkinLayout.Item it = SkinLayout.get(id);
            float ax = SkinLayout.anchorX(it.anchor, hs, w) + it.x * hs;
            float ay = SkinLayout.anchorY(it.anchor, hs, h) - it.y * hs;
            boolean sel = id.equals(selected);
            Draw.color(sel ? Pal.accent : Color.white, it.visible ? 0.9f : 0.3f);
            Lines.stroke(sel ? 3f : 1.5f);
            Lines.poly(ax, ay, 4, 26f * it.scale, 45f);
            Fonts.outline.setColor(sel ? Pal.accent : Color.white);
            Fonts.outline.draw(id + (it.visible ? "" : " (off)"), ax, ay - 34f, Align.center);
        }
        Fonts.outline.setColor(Color.white);
        Fonts.outline.draw("ЛКМ — выбрать/тащить · колесо — масштаб · Q/E — поворот · A — якорь · V — вкл/выкл · R — сброс · S — сохранить · Esc — выход",
            w / 2f, 30f, Align.center);
        Draw.reset();
    }
}