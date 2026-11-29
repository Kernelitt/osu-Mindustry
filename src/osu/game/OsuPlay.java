package osu.game;

import arc.*;
import arc.audio.Music;
import arc.audio.Sound;
import arc.files.Fi;
import arc.graphics.*;
import arc.graphics.Texture.TextureFilter;
import arc.graphics.g2d.*;
import arc.input.KeyCode;
import arc.math.*;
import arc.math.geom.Vec2;
import arc.scene.Element;
import arc.scene.Group;
import arc.scene.event.*;
import arc.scene.ui.layout.Table;
import arc.struct.Seq;
import arc.util.*;
import mindustry.graphics.Pal;
import mindustry.ui.Fonts;
import mindustry.ui.dialogs.BaseDialog;
import osu.OsuData;
import osu.OsuMod;
import osu.OsuSkin;
import osu.beatmap.OsuBeatmap;
import osu.beatmap.OsuBeatmap.*;

import static mindustry.Vars.*;
import static osu.beatmap.OsuBeatmap.*;

public class OsuPlay extends Group {
    static final Color[] comboColors = {
        Color.valueOf("ff8ca0"), Color.valueOf("8cd0ff"),
        Color.valueOf("b78cff"), Color.valueOf("9dff8c")
    };

    final OsuBeatmap map;
    final Music music;
    Texture bg;
    TextureRegion bgReg;

    float clock, lastClock, startAt;
    long startNano = System.nanoTime();
    boolean musicStarted, paused, over;

    int idx, combo, maxCombo, n300, n100, n50, nMiss;
    long score;
    float hp = 1f;
    int held;

    final Vec2 cursor = new Vec2();
    final Seq<Hit> active = new Seq<>();

    float ox, oy, scl;

    // Displayed (smoothed) values
    float dScore, dAcc = 1, dHp = 1, dProg;

    // Raw input tracking for cursor
    float lastRawX, lastRawY;
    boolean rawInit;

    arc.Graphics.Cursor hiddenCursor;

    // Break state
    boolean inBreak;
    float dBreakAlpha, dBreakDim;

    // ===== SPINNER INERTIA =====
    // Angular velocity in radians/sec for active spinner
    float spinnerAngVel = 0;
    float spinnerLastAng = Float.NaN;
    float spinnerFriction = 3.5f; // rad/s^2 decay rate

    // ===== KEY OVERLAY STATE =====
    boolean keyLeftDown, keyRightDown;
    float keyLeftAlpha, keyRightAlpha;

    // ===== FADE-IN for spinner/break =====
    float spinnerGlobalAlpha = 0;

    static class Fx {
        float x, y, born;
        int kind, result;
        Color color = Color.white;
    }

    final Seq<Fx> fx = new Seq<>();

    public OsuPlay(OsuBeatmap map) throws Exception {
        this.map = map;
        for (Hit h : map.objects) h.reset();

        music = Core.audio.newMusic(map.dir.child(map.audioName));
        if (music.getLength() <= 0f) throw new Exception("Failed to load audio: " + map.audioName);
        music.setVolume(OsuData.musicVol());

        try {
            if (!map.bgName.isEmpty() && map.dir.child(map.bgName).exists()) {
                bg = new Texture(map.dir.child(map.bgName));
                bg.setFilter(TextureFilter.linear, TextureFilter.linear);
                bgReg = new TextureRegion(bg);
            }
        } catch (Throwable ignored) {}

        startAt = -Math.max(map.preempt + 600f, 1500f);
        clock = lastClock = startAt;

        setFillParent(true);
        touchable = Touchable.enabled;

        cursor.set(Core.graphics.getWidth() / 2f, Core.graphics.getHeight() / 2f);

        addListener(new InputListener() {
            @Override
            public boolean touchDown(InputEvent e, float x, float y, int p, KeyCode b) {
                moveCursor(x, y);
                press();
                return true;
            }

            @Override
            public void touchUp(InputEvent e, float x, float y, int p, KeyCode b) {
                held = Math.max(0, held - 1);
            }

            @Override
            public void touchDragged(InputEvent e, float x, float y, int p) {
                moveCursor(x, y);
            }

            @Override
            public boolean mouseMoved(InputEvent e, float x, float y) {
                moveCursor(x, y);
                return true;
            }

            @Override
            public boolean keyDown(InputEvent e, KeyCode k) {
                if (k == KeyCode.escape) { pause(); return true; }
                if (k == KeyCode.z || k == KeyCode.x) {
                    if (k == KeyCode.z) keyLeftDown = true;
                    else keyRightDown = true;
                    press();
                    return true;
                }
                return false;
            }

            @Override
            public boolean keyUp(InputEvent e, KeyCode k) {
                if (k == KeyCode.z || k == KeyCode.x) {
                    if (k == KeyCode.z) keyLeftDown = false;
                    else keyRightDown = false;
                    held = Math.max(0, held - 1);
                }
                return false;
            }
        });
    }

    void moveCursor(float x, float y) {
        float sens = OsuData.cursorSensitivity();
        if (!rawInit) {
            lastRawX = x; lastRawY = y; rawInit = true;
            cursor.set(x, y);
            return;
        }
        cursor.x = Mathf.clamp(cursor.x + (x - lastRawX) * sens, 0, Core.graphics.getWidth());
        cursor.y = Mathf.clamp(cursor.y + (y - lastRawY) * sens, 0, Core.graphics.getHeight());
        lastRawX = x;
        lastRawY = y;
    }

    public void start() {
        setBounds(0, 0, Core.graphics.getWidth(), Core.graphics.getHeight());
        Core.scene.add(this);
        Core.scene.setKeyboardFocus(this);
        ui.menuGroup.touchable = Touchable.disabled;
        try {
            Pixmap pm = new Pixmap(32, 32);
            hiddenCursor = Core.graphics.newCursor(pm, 0, 0);
            pm.dispose();
            if (hiddenCursor != null) Core.graphics.cursor(hiddenCursor);
        } catch (Throwable ignored) {}
    }

    @Override
    public Element hit(float x, float y, boolean touchable) { return this; }

    void updateClock() {
        if (musicStarted && music.isPlaying()) {
            clock = music.getPosition() * 1000f - OsuData.offset();
        } else if (!paused) {
            clock = startAt + (System.nanoTime() - startNano) / 1_000_000f;
            if (clock >= 0 && !musicStarted) { music.play(); musicStarted = true; }
        }
    }

    @Override
    public void act(float delta) {
        setBounds(0, 0, Core.graphics.getWidth(), Core.graphics.getHeight());
        super.act(delta);
        if (paused || over) return;

        music.setVolume(OsuData.musicVol());
        updateClock();

        float dt = Math.max(0, clock - lastClock) / 1000f;
        lastClock = clock;

        // Break detection
        inBreak = false;
        for (Break b : map.breaks) {
            if (clock >= b.start && clock <= b.end && b.end - b.start > 2000) {
                inBreak = true;
                break;
            }
        }

        // Spawn objects into active list
        while (idx < map.objects.size && map.objects.get(idx).time - map.preempt <= clock)
            active.add(map.objects.get(idx++));

        for(Hit h : active) update(h);

        active.removeAll(h -> h.done && clock - h.judgedAt > 300f);
        fx.removeAll(f -> clock - f.born > 600f);

        // HP drain (not during breaks)
        if (!inBreak) hp -= (0.002f + map.hp * 0.001f) * dt;
        if (hp <= 0 && !OsuData.noFail()) fail();
        hp = Mathf.clamp(hp, 0, 1);

        // Smooth displayed values
        float k = Math.min(1, dt * 10);
        dScore += (score - dScore) * k;
        dAcc += (acc() - dAcc) * k;
        dHp += (hp - dHp) * Math.min(1, dt * 6);

        float prog = map.objects.size == 0 ? 0 : Mathf.clamp(clock / map.objects.peek().end(), 0, 1);
        dProg += (prog - dProg) * Math.min(1, dt * 4);

        // Smooth break fade
        dBreakAlpha += ((inBreak ? 1 : 0) - dBreakAlpha) * Math.min(1, dt * 3);
        dBreakDim += ((inBreak ? 0.3f : 0) - dBreakDim) * Math.min(1, dt * 3);

        // Key overlay fade
        keyLeftAlpha += ((keyLeftDown ? 1 : 0) - keyLeftAlpha) * Math.min(1, dt * 12);
        keyRightAlpha += ((keyRightDown ? 1 : 0) - keyRightAlpha) * Math.min(1, dt * 12);

        // Finish condition
        if (idx >= map.objects.size && active.isEmpty() && clock > map.objects.peek().end() + 1200f)
            finish();
    }

void update(Hit h){
    if(h.done) return;
    if(h.type == CIRCLE){
        if(clock > h.time + map.w50) judge(h, 0);
    }else if(h.type == SLIDER){
        if(!h.headDone && clock > h.time + map.w50){ h.headDone = true; breakCombo(); }
        Vec2 ball = ballPos(h);
        boolean tracking = held > 0 && cursor.dst(ball) <= map.radius * scl * 2.4f;
        for(Tick t : h.ticks){
            if(t.processed || t.time > clock) continue;
            t.processed = true;
            t.hit = tracking;
            if(t.hit){ h.partsHit++; score += t.kind == 0 ? 10 : 30; }
            else if(t.kind != 2){ breakCombo(); hp -= 0.01f; }
        }
        if(clock >= h.end){
            int parts = h.partsHit + (h.headHit ? 1 : 0);
            float ratio = parts / (float)(h.ticks.size + 1);
            judge(h, ratio >= 1 ? 300 : ratio >= 0.5f ? 100 : parts > 0 ? 50 : 0);
        }
    }else{ // SPINNER с инерцией
        float cx = Core.graphics.getWidth() / 2f, cy = Core.graphics.getHeight() / 2f;
        
        if(clock >= h.time && clock <= h.end){
            if(held > 0){
                float dx = cursor.x - cx, dy = cursor.y - cy;
                float ang = (float)Math.atan2(dy, dx);
                if(!Float.isNaN(h.lastAng)){
                    float d = ang - h.lastAng;
                    while(d > Math.PI) d -= Math.PI * 2;
                    while(d < -Math.PI) d += Math.PI * 2;
                    h.rot += Math.abs(d) / (Math.PI * 2);
                    h.rotVis += d / (Math.PI * 2);
                    h.spinnerVel = (float)(d / (Math.PI * 2)) * 60f;
                }
                h.lastAng = ang;
                h.lastInput = clock;
            }else{
                // Инерция: продолжаем вращение с затуханием
                if(clock - h.lastInput < 2000f){ // 2 секунды инерции
                    float decay = Mathf.clamp(1f - (clock - h.lastInput) / 2000f, 0, 1);
                    h.rotVis += h.spinnerVel * decay * 0.016f; // предполагаем ~60 FPS
                }
            }
        }
        
        if(clock > h.end){
            int res = h.rot >= h.rotReq ? 300 : h.rot >= h.rotReq - 1 ? 100 : h.rot >= h.rotReq * 0.25f ? 50 : 0;
            int full = (int)h.rot;
            score += full * 100L + Math.max(0, full - (int)h.rotReq) * 1000L;
            judge(h, res);
        }
    }
}

    Vec2 ballPos(Hit h) {
        float t = Mathf.clamp((clock - h.time) / h.spanDur, 0, h.spans);
        int span = Math.min((int) t, h.spans - 1);
        float f = t - span;
        Vec2 p = h.path.at((span % 2 == 0 ? f : 1 - f) * h.pxLen);
        return screen(p.x + stackOff(h), p.y + stackOff(h));
    }

    float stackOff(Hit h) { return -6.4f * map.scale * h.stack; }

    Vec2 screen(float x, float y) { return new Vec2(ox + x * scl, oy + (384f - y) * scl); }

    Vec2 pos(Hit h) { return screen(h.x + stackOff(h), h.y + stackOff(h)); }

    void press() {
        held++;
        if (paused || over) return;

        spawnFx(cursor.x, cursor.y, 2, 0, Color.white);

        Hit best = null;
        for (Hit h : active) {
            if (h.done || h.type == SPINNER || h.headDone) continue;
            if (Math.abs(clock - h.time) > map.w50) continue;
            if (cursor.dst(pos(h)) > map.radius * scl) continue;
            if (best == null || h.time < best.time) best = h;
        }
        if (best == null) return;

        float err = Math.abs(clock - best.time);
        int res = err <= map.w300 ? 300 : err <= map.w100 ? 100 : 50;

        if (best.type == CIRCLE) {
            judge(best, res);
        } else {
            best.headDone = best.headHit = true;
            best.partsHit++;
            hitSound(best);
        }
    }

    void breakCombo() {
        if (combo >= 20 && OsuSkin.current.combobreak != null)
            OsuSkin.current.combobreak.play(OsuData.sfxVol());
        combo = 0;
    }

    void judge(Hit h, int res) {
        h.done = true;
        h.result = res;
        h.judgedAt = clock;

        Vec2 p = h.type == SPINNER
            ? new Vec2(Core.graphics.getWidth() / 2f, Core.graphics.getHeight() / 2f)
            : pos(h);

        if (OsuData.showJudgements()) spawnFx(p.x, p.y, 0, res, Color.white);

        if (res > 0) {
            combo++;
            maxCombo = Math.max(maxCombo, combo);
            score += (long)(res * (1 + Math.max(combo - 1, 0) * map.diffMult / 25f));
            hp += res == 300 ? 0.012f : res == 100 ? 0.006f : 0.002f;
            hitSound(h);
            if (OsuData.showLighting())
                spawnFx(p.x, p.y, 1, res, comboColors[h.colorIdx % comboColors.length]);
        } else {
            breakCombo();
            hp -= 0.05f + map.hp * 0.005f;
        }

        if (res == 300) n300++;
        else if (res == 100) n100++;
        else if (res == 50) n50++;
        else nMiss++;

        hp = Mathf.clamp(hp, 0, 1);
    }

    void spawnFx(float x, float y, int kind, int result, Color c) {
        Fx f = new Fx();
        f.x = x; f.y = y; f.born = clock;
        f.kind = kind; f.result = result; f.color = c;
        fx.add(f);
    }

    void hitSound(Hit h) {
        float vol = OsuData.sfxVol() * (h.sampleVol > 0 ? h.sampleVol / 100f : 1f);
        int ns = h.normSet != 0 ? h.normSet : map.sampleSetAt(h.time);
        int as = h.addSet != 0 ? h.addSet : ns;
        playSample(h, "normal", ns, vol);
        if ((h.hitSound & 2) != 0) playSample(h, "whistle", as, vol);
        if ((h.hitSound & 4) != 0) playSample(h, "finish", as, vol);
        if ((h.hitSound & 8) != 0) playSample(h, "clap", as, vol);
    }

    void playSample(Hit h, String sound, int set, float vol) {
        String setName = set == 2 ? "soft" : set == 3 ? "drum" : "normal";
        if (!h.customSample.isEmpty() && !sound.equals("normal")) {
            Fi f = map.dir.child(h.customSample);
            if (f.exists()) { OsuSkin.playFile(f, vol); return; }
        }
        String idxStr = h.sampleIdx > 1 ? "" + h.sampleIdx : "";
        Sound s = OsuSkin.sound(setName + "-hit" + sound + idxStr);
        if (s != null) { s.play(vol); return; }
        Sound fb = sound.equals("whistle") ? OsuData.whistle
                 : sound.equals("finish") ? OsuData.finish
                 : sound.equals("clap") ? OsuData.clap
                 : OsuData.normal;
        fb.play(vol);
    }

    float acc() {
        int n = n300 + n100 + n50 + nMiss;
        return n == 0 ? 1 : (n300 * 300f + n100 * 100f + n50 * 50f) / (n * 300f);
    }

    String grade() {
        int total = n300 + n100 + n50 + nMiss;
        if (total == 0) return "D";
        float r300 = (float) n300 / total, r50 = (float) n50 / total;
        if (acc() >= 1f) return "SS";
        if (r300 > 0.9f && r50 < 0.01f && nMiss == 0) return "S";
        if ((r300 > 0.8f && r50 < 0.5f && nMiss == 0) || (r300 > 0.9f && nMiss > 0)) return "A";
        if ((r300 > 0.7f && nMiss == 0) || (r300 > 0.8f && nMiss > 0)) return "B";
        if (r300 > 0.6f) return "C";
        return "D";
    }

    void bakeSlider(Hit h) {
        float r = map.radius, border = Math.max(2f, r * 0.13f), pad = r + 2;
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (Vec2 p : h.path.pts) {
            minX = Math.min(minX, p.x); minY = Math.min(minY, p.y);
            maxX = Math.max(maxX, p.x); maxY = Math.max(maxY, p.y);
        }
        int BS = 2;
        int w = Math.max(2, Math.min(4096, (int) Math.ceil((maxX - minX + pad * 2) * BS)));
        int hh = Math.max(2, Math.min(4096, (int) Math.ceil((maxY - minY + pad * 2) * BS)));
        Pixmap pm = new Pixmap(w, hh);
        int bc = Color.white.rgba();
        int body = new Color(0.07f, 0.07f, 0.11f, 1f).rgba();
        boolean drawBorder = OsuData.sliderBorder();
        float step = 1f;
        if (drawBorder) {
            for (float d = 0; d <= h.path.length + 0.01f; d += step) {
                Vec2 p = h.path.at(Math.min(d, h.path.length));
                pm.fillCircle((int)((p.x - minX + pad) * BS), (int)((p.y - minY + pad) * BS), (int)(r * BS), bc);
            }
        }
        float ir = drawBorder ? r - border : r;
        for (float d = 0; d <= h.path.length + 0.01f; d += step) {
            Vec2 p = h.path.at(Math.min(d, h.path.length));
            pm.fillCircle((int)((p.x - minX + pad) * BS), (int)((p.y - minY + pad) * BS), (int)(ir * BS), body);
        }
        Texture t = new Texture(pm);
        t.setFilter(TextureFilter.linear, TextureFilter.linear);
        pm.dispose();
        h.body = new TextureRegion(t);
        h.bx = minX - pad; h.by = minY - pad;
        h.bw = maxX - minX + pad * 2;
        h.bh = maxY - minY + pad * 2;
    }

    // ==================== DRAWING ====================

    @Override
    public void draw() {
        if (hiddenCursor != null && !paused && !over) Core.graphics.cursor(hiddenCursor);

        float w = Core.graphics.getWidth(), h = Core.graphics.getHeight();
        scl = Math.min(w / 512f, h / 384f) * 0.8f;
        ox = (w - 512f * scl) / 2f;
        oy = (h - 384f * scl) / 2f + h * 0.02f;

        OsuSkin s = OsuSkin.current;

        // Background
        if (bgReg != null) {
            float cover = Math.max(w / bgReg.width, h / bgReg.height);
            Draw.color(1, 1, 1, 1);
            Draw.rect(bgReg, w / 2f, h / 2f, bgReg.width * cover, bgReg.height * cover);
        }

        // Dim
        float bgDim = !inBreak ? OsuData.dim() : OsuData.dim() * (1 - dBreakDim / 0.3f * 0.3f) + dBreakDim;
        Draw.color(0, 0, 0, bgDim);
        Fill.square(w / 2f, h / 2f, Math.max(w, h));

        drawBreaks(w, h);

        // Sliders (behind circles)
        for (int i = active.size - 1; i >= 0; i--)
            if (active.get(i).type == SLIDER) drawSlider(active.get(i));

        drawFx(1); // lighting behind objects

        // Circles and spinners
        for (int i = active.size - 1; i >= 0; i--) drawObject(active.get(i));

        drawFx(0); // judgements
        drawFx(2); // click ripples

        drawCursor(s);
        drawHud(w, h, s);

        Draw.reset();
    }

    // ===== BREAK TIMER with smooth fade =====
    void drawBreaks(float w, float h) {
        if (dBreakAlpha < 0.01f || !OsuData.showBreaks()) return;

        // Smooth fade in/out via dBreakAlpha
        float alpha = dBreakAlpha;

        Break b = null;
        for (Break br : map.breaks) {
            if (clock >= br.start && clock <= br.end && br.end - br.start > 2000) {
                b = br;
                break;
            }
        }
        if (b == null) return;

        float frac = Mathf.clamp((b.end - clock) / (b.end - b.start), 0, 1);
        float cx = w / 2f, cy = h / 2f, bw = 300f, bh = 20f;

        // Background bar
        Draw.color(0.2f, 0.2f, 0.25f, alpha * 0.8f);
        drawRoundedRect(cx - bw / 2, cy - bh / 2, bw, bh, 10f);

        // Progress fill
        Draw.color(Pal.accent, alpha);
        drawRoundedRect(cx - bw / 2, cy - bh / 2, bw * frac, bh, 10f);

        // Timer text
        Fonts.outline.setColor(1f, 1f, 1f, alpha);
        Fonts.outline.draw("" + Mathf.ceil((b.end - clock) / 1000f), cx, cy, Align.center);
    }
    
    void drawRoundedRect(float x, float y, float w, float h, float r){
        if(w <= 0 || h <= 0) return;
        r = Math.min(r, Math.min(w, h) / 2f);
        
        // Центральный прямоугольник
        Fill.rect(x + w / 2f, y + h / 2f, w - r * 2f, h - r * 2f);
        
        // Края (прямоугольники)
        Fill.rect(x + w / 2f, y + r / 2f, w - r * 2f, r);
        Fill.rect(x + w / 2f, y + h - r / 2f, w - r * 2f, r);
        Fill.rect(x + r / 2f, y + h / 2f, r, h - r * 2f);
        Fill.rect(x + w - r / 2f, y + h / 2f, r, h - r * 2f);
        
        // Углы (полные круги)
        Fill.poly(x + r, y + r, 16, r);
        Fill.poly(x + w - r, y + r, 16, r);
        Fill.poly(x + r, y + h - r, 16, r);
        Fill.poly(x + w - r, y + h - r, 16, r);
    }
    // ===== HIT OBJECTS =====
    void drawObject(Hit o) {
        if (o.type == SPINNER) { drawSpinner(o); return; }

        float alpha = o.done
            ? Math.max(0, 1 - (clock - o.judgedAt) / 200f)
            : Mathf.clamp((clock - (o.time - map.preempt)) / map.fadeIn, 0, 1);
        if (alpha <= 0) return;
        if (o.type == SLIDER && o.headDone) return;

        Vec2 p = pos(o);
        float r = map.radius * scl;
        Color c = comboColors[o.colorIdx % comboColors.length];
        OsuSkin s = OsuSkin.current;

        if (s.hitcircle != null) {
            Draw.color(c.r, c.g, c.b, alpha);
            Draw.rect(s.hitcircle, p.x, p.y, r * 2, r * 2);
            if (s.hitcircleoverlay != null) {
                Draw.color(1, 1, 1, alpha);
                Draw.rect(s.hitcircleoverlay, p.x, p.y, r * 2, r * 2);
            }
        } else {
            Draw.color(c.r, c.g, c.b, alpha * 0.45f);
            Fill.poly(p.x, p.y, 48, r);
            Draw.color(1, 1, 1, alpha);
            Lines.stroke(Math.max(2f, r * 0.09f));
            Lines.poly(p.x, p.y, 48, r);
        }

        // Numbers
        if (OsuData.showNumbers()) {
            Fonts.def.getData().setScale(Math.max(0.5f, r / 26f));
            Fonts.def.setColor(1, 1, 1, alpha);
            Fonts.def.draw(o.comboNum + "", p.x, p.y + r * 0.3f, Align.center);
            Fonts.def.getData().setScale(1f);
        }

        // Approach circle
        if (OsuData.showApproach() && !o.done && clock < o.time) {
            float ap = Mathf.clamp((o.time - clock) / map.preempt, 0, 1);
            float ar = r * (1 + 2.2f * ap);
            Draw.color(c.r, c.g, c.b, alpha);
            if (s.approachcircle != null) {
                Draw.rect(s.approachcircle, p.x, p.y, ar * 2, ar * 2);
            } else {
                Lines.stroke(2.5f);
                Lines.poly(p.x, p.y, 48, ar);
            }
        }
    }

    // ===== SLIDER with fixed reverse arrows =====
    void drawSlider(Hit o) {
        float alpha = Mathf.clamp((clock - (o.time - map.preempt)) / map.fadeIn, 0, 1);
        if (clock > o.end) alpha *= Math.max(0, 1 - (clock - o.end) / 200f);
        if (alpha <= 0) return;

        float r = map.radius * scl, so = stackOff(o);

        if (o.body == null) bakeSlider(o);

        Vec2 c = screen(o.bx + o.bw / 2f + so, o.by + o.bh / 2f + so);
        Draw.color(1, 1, 1, alpha);
        Draw.rect(o.body, c.x, c.y, o.bw * scl, o.bh * scl);

        OsuSkin s = OsuSkin.current;

        // ===== REVERSE ARROWS - fixed: show all, correct rotation, early appearance =====
        if(o.spans > 1){
            int currentSpan = Mathf.clamp((int)((clock - o.time) / o.spanDur), 0, o.spans - 1);
            for(int span = currentSpan; span < o.spans - 1; span++){
                float turnTime = o.time + (span + 1) * o.spanDur;
                float showStart = turnTime - map.preempt * 0.5f;
                if(clock < showStart || clock > turnTime + 200) continue;
                
                // Позиция поворота
                Vec2 turn = span % 2 == 0 ? o.path.at(o.pxLen) : o.path.at(0);
                
                // Направление ПОСЛЕ поворота (куда будет двигаться мяч)
                Vec2 nextDir;
                if(span % 2 == 0){
                    // Двигаемся вперёд, после поворота пойдём назад
                    nextDir = o.path.at(Math.max(0, o.pxLen - 8));
                }else{
                    // Двигаемся назад, после поворота пойдём вперёд
                    nextDir = o.path.at(Math.min(o.pxLen, 8));
                }
                
                Vec2 ts = screen(turn.x + so, turn.y + so);
                Vec2 ns = screen(nextDir.x + so, nextDir.y + so);
                
                // Угол направления (куда указывает стрелка)
                float ang = Mathf.atan2(ns.y - ts.y, ns.x - ts.x);
                float size = r * 2.4f;
                float alpha2 = Mathf.clamp((clock - showStart) / (map.fadeIn * 0.5f), 0, 1);
                
                if(s.reversearrow != null){
                    Draw.color(1, 1, 1, alpha * alpha2);
                    Draw.rect(s.reversearrow, ts.x, ts.y, size, size, ang);
                }else{
                    Draw.color(1, 1, 1, alpha * alpha2);
                    float rad = ang * Mathf.degRad;
                    Vec2 dir = new Vec2(Mathf.cos(rad), Mathf.sin(rad));
                    Vec2 perp = new Vec2(-dir.y, dir.x);
                    Fill.tri(
                        ts.x + dir.x * size * 0.5f, ts.y + dir.y * size * 0.5f,
                        ts.x - dir.x * size * 0.3f + perp.x * size * 0.4f, ts.y - dir.y * size * 0.3f + perp.y * size * 0.4f,
                        ts.x - dir.x * size * 0.3f - perp.x * size * 0.4f, ts.y - dir.y * size * 0.3f - perp.y * size * 0.4f
                    );
                }
            }
        }

        // Ball and follow circle
        if (clock >= o.time && clock <= o.end) {
            Vec2 b = ballPos(o);
            if (held > 0) {
                if (s.followcircle != null) {
                    Draw.color(1, 1, 1, alpha * 0.6f);
                    Draw.rect(s.followcircle, b.x, b.y, r * 4.8f, r * 4.8f);
                } else {
                    Draw.color(Pal.accent, alpha * 0.6f);
                    Lines.stroke(2f);
                    Lines.poly(b.x, b.y, 48, r * 2.4f);
                }
            }
            if (s.sliderball != null) {
                Draw.color(1, 1, 1, alpha);
                Draw.rect(s.sliderball, b.x, b.y, r * 2.2f, r * 2.2f);
            } else {
                Draw.color(1, 1, 1, alpha);
                Fill.poly(b.x, b.y, 32, r * 0.85f);
            }
        }
    }

    // ===== SPINNER with smooth fade-in and inertia visuals =====
    void drawSpinner(Hit o) {
        if (clock < o.time - map.preempt || clock > o.end + 400) return;

        float w = Core.graphics.getWidth(), h = Core.graphics.getHeight();
        float cx = w / 2f, cy = h / 2f;
        float R = Math.min(w, h) * 0.3f;

        // Smooth fade in/out
        float fadeIn = Mathf.clamp((clock - (o.time - map.preempt)) / (map.fadeIn * 0.6f), 0, 1);
        float fadeOut = clock > o.end ? Math.max(0, 1 - (clock - o.end) / 300f) : 1;
        float alpha = fadeIn * fadeOut;
        if (alpha <= 0) return;

        float prog = Mathf.clamp(o.rot / Math.max(o.rotReq, 0.1f), 0, 1);
        OsuSkin s = OsuSkin.current;

        // Background
        if (s.spinnerBackground != null) {
            Draw.color(1, 1, 1, alpha * 0.8f);
            Draw.rect(s.spinnerBackground, cx, cy, R * 2.4f, R * 2.4f);
        } else {
            Draw.color(0, 0, 0, alpha * 0.5f);
            Fill.poly(cx, cy, 64, R * 1.2f);
        }

        // Approach circle (shrinks as progress increases)
        if (s.spinnerApproach != null) {
            float d = R * 2 * (1.3f - 0.3f * prog);
            Draw.color(Pal.accent, alpha * 0.9f);
            Draw.rect(s.spinnerApproach, cx, cy, d, d);
        } else {
            Draw.color(Pal.accent, alpha * 0.9f);
            Lines.stroke(5f);
            Lines.poly(cx, cy, 64, R * (1.3f - 0.3f * prog));
        }

        // Spinning circle
        float rot = o.rotVis * 360f;
        if (s.spinnerCircle != null) {
            Draw.color(1, 1, 1, alpha);
            Draw.rect(s.spinnerCircle, cx, cy, R * 2, R * 2, rot);
        } else {
            Draw.color(1, 1, 1, alpha * 0.9f);
            Lines.stroke(4f);
            Lines.poly(cx, cy, 64, R);
            // Spinning indicator line
            float rad = rot * Mathf.degRad;
            Lines.stroke(6f);
            Draw.color(Pal.accent, alpha);
            Lines.line(cx, cy, cx + Mathf.cos(rad) * R, cy + Mathf.sin(rad) * R);
        }

        // Progress arc
        Draw.color(Pal.accent, alpha * 0.5f);
        Fill.arc(cx, cy, R * 0.5f, prog);

        // RPM display
        if (clock >= o.time) {
            float elapsed = Math.max(clock - o.time, 1) / 1000f;
            int rpm = (int)(Math.abs(spinnerAngVel) / (Math.PI * 2) * 60);
            Fonts.outline.setColor(Color.white.cpy().a(alpha));
            Fonts.outline.draw(rpm + " RPM", cx, cy - R - 24f, Align.center);
        }
    }

    // ===== FX =====
    void drawFx(int kind) {
        OsuSkin s = OsuSkin.current;
        float r = map.radius * scl;

        for (Fx f : fx) {
            if (f.kind != kind) continue;
            float age = clock - f.born;

            if (kind == 0) { // Judgement
                float life = 500;
                if (age > life) continue;
                float a = age < life * 0.7f ? 1 : 1 - (age - life * 0.7f) / (life * 0.3f);
                float sc = r * 3.2f * (1 + (age < 100 ? (1 - age / 100f) * 0.3f : 0));
                TextureRegion reg = f.result == 300 ? s.hit300
                    : f.result == 100 ? s.hit100
                    : f.result == 50 ? s.hit50
                    : s.hit0;
                if (reg != null) {
                    Draw.color(1, 1, 1, a);
                    Draw.rect(reg, f.x, f.y - age * 0.04f, sc, sc);
                } else {
                    Fonts.outline.setColor(
                        f.result == 0 ? Color.scarlet.cpy().a(a)
                        : f.result == 300 ? Color.valueOf("8cd0ff").cpy().a(a)
                        : f.result == 100 ? Color.valueOf("9dff8c").cpy().a(a)
                        : Color.valueOf("ffd08c").cpy().a(a)
                    );
                    Fonts.outline.draw(f.result == 0 ? "miss" : "" + f.result, f.x, f.y - age * 0.04f, Align.center);
                }

            } else if (kind == 1) { // Hit lighting
                float t = age / 300f;
                if (t > 1) continue;
                float sz = r * 5f * (0.5f + t);
                if (s.lighting != null) {
                    Draw.color(f.color, (1 - t) * 0.8f);
                    Draw.rect(s.lighting, f.x, f.y, sz, sz);
                } else {
                    Draw.color(f.color, (1 - t) * 0.6f);
                    Lines.stroke(3f);
                    Lines.poly(f.x, f.y, 32, r * (0.5f + t));
                }

            } else { // Click ripple
                float t = age / 250f;
                if (t > 1) continue;
                Draw.color(1, 1, 1, (1 - t) * 0.5f);
                Lines.stroke(2f);
                Lines.poly(f.x, f.y, 32, r * (0.6f + t * 1.6f));
            }
        }
    }

    // ===== CURSOR =====
    void drawCursor(OsuSkin s) {
        float cs = OsuData.cursorSize();
        if (s.cursor != null) {
            Draw.color(1, 1, 1, 1);
            Draw.rect(s.cursor, cursor.x, cursor.y, cs, cs);
        } else {
            Draw.color(Color.white, 1f);
            Fill.poly(cursor.x, cursor.y, 24, cs * 0.18f);
            Draw.color(Pal.accent, 1f);
            Lines.stroke(2.5f);
            Lines.poly(cursor.x, cursor.y, 24, cs * 0.23f);
        }
    }

    // ===== HUD with full skin support =====
    void drawHud(float w, float h, OsuSkin s) {
        // ===== HP BAR =====
        if (s.scorebarBg != null) {
            // Use skin's scorebar
            float barW = s.scorebarBg.width * 0.8f;
            float barH = s.scorebarBg.height * 0.8f;
            float barX = 10f, barY = h - barH - 10f;

            Draw.color(1, 1, 1, 1);
            Draw.rect(s.scorebarBg, barX + barW / 2, barY + barH / 2, barW, barH);

            if (s.scorebarColour != null) {
                // Clip to HP percentage
                float fillW = barW * dHp;
                Draw.color(1, 1, 1, 1);
                // Simple approach: draw scaled
                Draw.rect(s.scorebarColour, barX + fillW / 2, barY + barH / 2, fillW, barH * 0.8f);
            }
        } else {
            // Fallback HP bar at top
            Draw.color(0.2f, 0.2f, 0.25f);
            drawRoundedRect(0, h - 10f, w, 8f, 4f);
            Draw.color(dHp > 0.3f ? Pal.accent : Color.scarlet);
            drawRoundedRect(0, h - 10f, w * dHp, 8f, 4f);
        }

        // ===== PROGRESS BAR =====
        Draw.color(0.2f, 0.2f, 0.25f, 0.5f);
        drawRoundedRect(0, 0, w, 6f, 3f);
        Draw.color(1, 1, 1, 0.3f);
        drawRoundedRect(0, 0, w * dProg, 6f, 3f);

        // ===== SCORE (top-right) =====
        String scoreStr = String.format("%08d", (long) dScore);
        float digitH = 28f;
        float scoreX = w - 12f;

        if (hasSkinDigits(s.scoreDigits)) {
            // Draw right-aligned with skin digits
            float totalW = scoreStr.length() * digitH * 0.7f;
            OsuSkin.drawDigits(s.scoreDigits, scoreStr, scoreX - totalW, h - 36f, digitH, 1f);
        } else {
            Fonts.outline.setColor(Color.white);
            Fonts.outline.draw(scoreStr, scoreX, h - 24f, Align.right);
        }

        // ===== ACCURACY =====
        String accStr = String.format("%.2f%%", dAcc * 100f);
        if (s.scorePercent != null && hasSkinDigits(s.scoreDigits)) {
            // Could draw with skin, fallback to text for now
            Fonts.outline.setColor(Color.white);
            Fonts.outline.draw(accStr, scoreX, h - 52f, Align.right);
        } else {
            Fonts.outline.setColor(Color.white);
            Fonts.outline.draw(accStr, scoreX, h - 52f, Align.right);
        }

        // ===== COMBO (bottom-left) =====
        if (combo > 0 || maxCombo > 0) {
            String comboStr = combo + "x";
            float comboDigitH = 40f;

            if (hasSkinDigits(s.comboDigits)) {
                // Draw combo digits with skin
                String numPart = combo + "";
                float numW = numPart.length() * comboDigitH * 0.7f;
                float comboX = 16f;
                float comboY = 50f;
                float drawn = OsuSkin.drawDigits(s.comboDigits, numPart, comboX, comboY, comboDigitH, 1f);
                // Draw "x"
                Fonts.outline.setColor(Color.white);
                Fonts.outline.draw("x", comboX + drawn + 4f, comboY, Align.left);
            } else {
                Fonts.outline.setColor(Color.white);
                Fonts.outline.draw(comboStr, 16f, 40f, Align.left);
            }
        }

        // ===== MISS COUNTER =====
        if (nMiss > 0) {
            Fonts.outline.setColor(Color.scarlet);
            Fonts.outline.draw("miss: " + nMiss, 16f, 72f, Align.left);
        }

        // ===== GRADE =====
        String g = grade();
        Color gc = g.equals("SS") || g.equals("S") ? Color.valueOf("ffd700")
            : g.equals("A") ? Color.valueOf("8cd0ff")
            : g.equals("B") ? Color.valueOf("9dff8c")
            : Color.lightGray;
        Fonts.outline.setColor(gc);
        Fonts.outline.draw(g, w - 12f, h - 76f, Align.right);

        // ===== KEY OVERLAY (main1/main2) =====
        drawKeyOverlay(w, h, s);
    }

    boolean hasSkinDigits(TextureRegion[] digits) {
        for (TextureRegion r : digits) if (r != null) return true;
        return false;
    }

    // ===== KEY OVERLAY =====
    void drawKeyOverlay(float w, float h, OsuSkin s) {
        float baseX = w - 120f;
        float baseY = 60f;
        float keyW = 50f, keyH = 30f, gap = 8f;

        // Left key (Z / main1)
        float lx = baseX - keyW - gap;
        if (s.keyOverlayLeft != null) {
            TextureRegion reg = keyLeftAlpha > 0.5f && s.keyOverlayLeftDown != null
                ? s.keyOverlayLeftDown : s.keyOverlayLeft;
            Draw.color(1, 1, 1, 0.7f + keyLeftAlpha * 0.3f);
            Draw.rect(reg, lx + keyW / 2, baseY + keyH / 2, keyW, keyH);
        } else {
            Draw.color(keyLeftAlpha > 0.5f ? Pal.accent : Color.darkGray, 0.6f);
            Fill.rect(lx + keyW / 2, baseY + keyH / 2, keyW, keyH);
            Draw.color(1, 1, 1, 0.8f);
            Lines.stroke(1.5f);
            Lines.rect(lx, baseY, keyW, keyH);
            Fonts.def.setColor(1, 1, 1, 0.9f);
            Fonts.def.draw("Z", lx + keyW / 2, baseY + keyH / 2 + 5f, Align.center);
        }

        // Right key (X / main2)
        float rx = baseX;
        if (s.keyOverlayRight != null) {
            TextureRegion reg = keyRightAlpha > 0.5f && s.keyOverlayRightDown != null
                ? s.keyOverlayRightDown : s.keyOverlayRight;
            Draw.color(1, 1, 1, 0.7f + keyRightAlpha * 0.3f);
            Draw.rect(reg, rx + keyW / 2, baseY + keyH / 2, keyW, keyH);
        } else {
            Draw.color(keyRightAlpha > 0.5f ? Pal.accent : Color.darkGray, 0.6f);
            Fill.rect(rx + keyW / 2, baseY + keyH / 2, keyW, keyH);
            Draw.color(1, 1, 1, 0.8f);
            Lines.stroke(1.5f);
            Lines.rect(rx, baseY, keyW, keyH);
            Fonts.def.setColor(1, 1, 1, 0.9f);
            Fonts.def.draw("X", rx + keyW / 2, baseY + keyH / 2 + 5f, Align.center);
        }
    }

    // ===== PAUSE / FAIL / FINISH =====
    void pause() {
        if (over) return;
        paused = true;
        music.pause(true);
        Core.graphics.restoreCursor();

        BaseDialog d = new BaseDialog("Pause");
        d.cont.add(map.title + " [" + map.diffName + "]").row();
        d.buttons.button("Continue", d::hide).size(200f, 60f);
        d.buttons.button("Retry", () -> { quit(); d.hide(); OsuMod.select.play(map.file); }).size(200f, 60f);
        d.buttons.button("Quit", () -> { quit(); d.hide(); OsuMod.select.open(); }).size(200f, 60f);
        d.addCloseListener();
        d.hidden(() -> {
            if (paused && !over) {
                paused = false;
                startNano = System.nanoTime() - (long)((clock - startAt) * 1_000_000f);
                music.pause(false);
                Core.scene.setKeyboardFocus(this);
                if (hiddenCursor != null) Core.graphics.cursor(hiddenCursor);
            }
        });
        d.show();
    }

    void fail() {
        over = true;
        music.stop();
        Core.graphics.restoreCursor();
        if (!paused && OsuSkin.current.failsound != null)
            OsuSkin.current.failsound.play(OsuData.sfxVol());
        resultDialog("Failed!");
    }

    void finish() {
        over = true;
        music.stop();
        Core.graphics.restoreCursor();
        if (!paused && OsuSkin.current.applause != null)
            OsuSkin.current.applause.play(OsuData.sfxVol());
        resultDialog("Result");
    }

    void resultDialog(String title) {
        BaseDialog d = new BaseDialog(title);
        Table c = d.cont;
        c.add(map.artist + " — " + map.title).row();
        c.add("[" + map.diffName + "] mapped by " + map.creator).row();
        c.add("Grade: " + grade()).row();
        c.add("Score: " + score).row();
        c.add(String.format("Accuracy: %.2f%%   Max combo: %dx", acc() * 100f, maxCombo)).row();
        c.add(String.format("300: %d  100: %d  50: %d  miss: %d", n300, n100, n50, nMiss)).row();
        d.buttons.button("Retry", () -> { quit(); d.hide(); OsuMod.select.play(map.file); }).size(200f, 60f);
        d.buttons.button("Back", () -> { quit(); d.hide(); OsuMod.select.open(); }).size(200f, 60f);
        d.show();
    }

    void quit() {
        over = true;
        ui.menuGroup.touchable = Touchable.childrenOnly;
        music.stop();
        try { music.dispose(); } catch (Throwable ignored) {}
        if (bg != null) bg.dispose();
        for (Hit h : map.objects)
            if (h.body != null) { h.body.texture.dispose(); h.body = null; }
        try {
            Core.graphics.restoreCursor();
            if (hiddenCursor != null) { hiddenCursor.dispose(); hiddenCursor = null; }
        } catch (Throwable ignored) {}
        Core.scene.setKeyboardFocus(null);
        remove();
    }
}