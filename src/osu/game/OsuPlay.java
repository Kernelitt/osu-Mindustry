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
import osu.skin.SkinConfig;
import osu.skin.SkinLayout;

import static mindustry.Vars.*;
import static osu.beatmap.OsuBeatmap.*;

public class OsuPlay extends Group{
    final OsuBeatmap map;
    final Music music;
    Texture bg; TextureRegion bgReg;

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

    float dScore, dAcc = 1, dHp = 1, dProg;
    float lastRawX, lastRawY; boolean rawInit;
    arc.Graphics.Cursor hiddenCursor;

    boolean inBreak;
    float dBreakAlpha, dBreakDim;

    // спиннер
    float spinAngle = Float.NaN, spinVel, spinIdle, spinPrevClock;
    // курсор
    float cursorRot, cursorScale = 1f;
    // HP-полоска
    float hpFillWidth, markerScale = 1f, lastHp = 1f;
    final TextureRegion clip = new TextureRegion();
    // оверлей клавиш
    boolean keyLeftDown, keyRightDown;
    float keyLeftAlpha, keyRightAlpha;
    osu.skin.SkinAssets assets;
    static class Fx{ float x, y, born; int kind, result; Color color = Color.white; }
    final Seq<Fx> fx = new Seq<>();

    public OsuPlay(OsuBeatmap map) throws Exception{
        this.map = map;
        assets = osu.skin.SkinAssets.load();
        for(Hit h : map.objects) h.reset();
        music = Core.audio.newMusic(map.dir.child(map.audioName));
        if(music.getLength() <= 0f) throw new Exception("Не загрузилось аудио: " + map.audioName);
        music.setVolume(OsuData.musicVol());
        try{
            if(!map.bgName.isEmpty() && map.dir.child(map.bgName).exists()){
                bg = new Texture(map.dir.child(map.bgName));
                bg.setFilter(TextureFilter.linear, TextureFilter.linear);
                bgReg = new TextureRegion(bg);
            }
        }catch(Throwable ignored){}

        startAt = -Math.max(map.preempt + 600f, 1500f);
        clock = lastClock = startAt;
        spinPrevClock = clock;

        setFillParent(true);
        touchable = Touchable.enabled;
        cursor.set(Core.graphics.getWidth() / 2f, Core.graphics.getHeight() / 2f);

        addListener(new InputListener(){
            @Override public boolean touchDown(InputEvent e, float x, float y, int p, KeyCode b){ moveCursor(x, y); press(); return true; }
            @Override public void touchUp(InputEvent e, float x, float y, int p, KeyCode b){ held = Math.max(0, held - 1); }
            @Override public void touchDragged(InputEvent e, float x, float y, int p){ moveCursor(x, y); }
            @Override public boolean mouseMoved(InputEvent e, float x, float y){ moveCursor(x, y); return true; }
            @Override public boolean keyDown(InputEvent e, KeyCode k){
                if(k == KeyCode.escape){ pause(); return true; }
                if(k == KeyCode.z){ keyLeftDown = true; press(); return true; }
                if(k == KeyCode.x){ keyRightDown = true; press(); return true; }
                return false;
            }
            @Override public boolean keyUp(InputEvent e, KeyCode k){
                if(k == KeyCode.z){ keyLeftDown = false; held = Math.max(0, held - 1); }
                if(k == KeyCode.x){ keyRightDown = false; held = Math.max(0, held - 1); }
                return false;
            }
        });
    }

    // ==================== INPUT / LIFECYCLE ====================

    void moveCursor(float x, float y){
        float sens = OsuData.cursorSensitivity();
        if(!rawInit){ lastRawX = x; lastRawY = y; rawInit = true; cursor.set(x, y); return; }
        cursor.x = Mathf.clamp(cursor.x + (x - lastRawX) * sens, 0, Core.graphics.getWidth());
        cursor.y = Mathf.clamp(cursor.y + (y - lastRawY) * sens, 0, Core.graphics.getHeight());
        lastRawX = x; lastRawY = y;
    }

    public void start(){
        setBounds(0, 0, Core.graphics.getWidth(), Core.graphics.getHeight());
        Core.scene.add(this);
        Core.scene.setKeyboardFocus(this);
        ui.menuGroup.touchable = Touchable.disabled;
        try{
            Pixmap pm = new Pixmap(32, 32);
            hiddenCursor = Core.graphics.newCursor(pm, 0, 0);
            pm.dispose();
            if(hiddenCursor != null) Core.graphics.cursor(hiddenCursor);
        }catch(Throwable ignored){}
    }

    @Override public Element hit(float x, float y, boolean touchable){ return this; }

    void updateClock(){
        if(musicStarted && music.isPlaying()){
            clock = music.getPosition() * 1000f - OsuData.offset();
        }else if(!paused){
            clock = startAt + (System.nanoTime() - startNano) / 1_000_000f;
            if(clock >= 0 && !musicStarted){ music.play(); musicStarted = true; }
        }
    }

    @Override public void act(float delta){
        setBounds(0, 0, Core.graphics.getWidth(), Core.graphics.getHeight());
        super.act(delta);
        if(paused || over) return;
        music.setVolume(OsuData.musicVol());
        updateClock();
        float dt = Math.max(0, clock - lastClock) / 1000f;
        lastClock = clock;

        SkinConfig cfg = OsuSkin.current.config;

        inBreak = false;
        for(Break b : map.breaks){
            if(clock >= b.start && clock <= b.end && b.end - b.start > 2000){ inBreak = true; break; }
        }

        while(idx < map.objects.size && map.objects.get(idx).time - map.preempt <= clock)
            active.add(map.objects.get(idx++));
        for(Hit h : active) update(h);
        active.removeAll(h -> h.done && clock - h.judgedAt > 300f);
        fx.removeAll(f -> clock - f.born > 600f);

        if(!inBreak) hp -= (0.002f + map.hp * 0.001f) * dt;
        if(hp <= 0 && !OsuData.noFail()) fail();
        hp = Mathf.clamp(hp, 0, 1);

        float k = Math.min(1, dt * 10);
        dScore += (score - dScore) * k;
        dAcc += (acc() - dAcc) * k;
        dHp += (hp - dHp) * Math.min(1, dt * 6);
        float prog = map.objects.size == 0 ? 0 : Mathf.clamp(clock / map.objects.peek().end(), 0, 1);
        dProg += (prog - dProg) * Math.min(1, dt * 4);
        dBreakAlpha += ((inBreak ? 1 : 0) - dBreakAlpha) * Math.min(1, dt * 4);
        dBreakDim += ((inBreak ? 0.3f : 0) - dBreakDim) * Math.min(1, dt * 4);

        keyLeftAlpha += ((keyLeftDown ? 1 : 0) - keyLeftAlpha) * Math.min(1, dt * 12);
        keyRightAlpha += ((keyRightDown ? 1 : 0) - keyRightAlpha) * Math.min(1, dt * 12);

        // курсор: вращение и расширение по skin.ini
        if(cfg.cursorRotate) cursorRot += dt * 200f;
        float target = (cfg.cursorExpand && held > 0) ? 1.25f : 1f;
        cursorScale += (target - cursorScale) * Math.min(1, dt * 12);

        if(hp > lastHp) markerScale = 1.2f;
        markerScale += (1f - markerScale) * Math.min(1, dt * 8);
        lastHp = hp;

        if(idx >= map.objects.size && active.isEmpty() && clock > map.objects.peek().end() + 1200f) finish();
    }

    // ==================== GAMEPLAY ====================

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
        }else{
            float cx = Core.graphics.getWidth() / 2f, cy = Core.graphics.getHeight() / 2f;
            if(clock < h.time){ spinAngle = Float.NaN; spinVel = 0; spinIdle = 0; spinPrevClock = clock; }
            float sdt = Math.max(0.0001f, (clock - spinPrevClock) / 1000f);
            spinPrevClock = clock;

            if(clock >= h.time && clock <= h.end){
                boolean moved = false;
                if(held > 0){
                    float ang = (float)Math.atan2(cursor.y - cy, cursor.x - cx);
                    if(!Float.isNaN(spinAngle)){
                        float d = ang - spinAngle;
                        while(d > Math.PI) d -= Math.PI * 2;
                        while(d < -Math.PI) d += Math.PI * 2;
                        float turns = d / (float)(Math.PI * 2);
                        if(Math.abs(turns) > 0.00005f){
                            h.rot += Math.abs(turns);
                            h.rotVis += turns;
                            spinVel = turns / sdt;
                            moved = true;
                        }
                    }
                    spinAngle = ang;
                }
                if(moved) spinIdle = 0;
                else{
                    spinIdle += sdt;
                    h.rotVis += spinVel * (float)Math.exp(-spinIdle * 4f) * sdt;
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

    Vec2 ballPos(Hit h){
        float t = Mathf.clamp((clock - h.time) / h.spanDur, 0, h.spans);
        int span = Math.min((int)t, h.spans - 1);
        float f = t - span;
        Vec2 p = h.path.at((span % 2 == 0 ? f : 1 - f) * h.pxLen);
        return screen(p.x + stackOff(h), p.y + stackOff(h));
    }

    float stackOff(Hit h){ return -6.4f * map.scale * h.stack; }
    Vec2 screen(float x, float y){ return new Vec2(ox + x * scl, oy + (384f - y) * scl); }
    Vec2 pos(Hit h){ return screen(h.x + stackOff(h), h.y + stackOff(h)); }

    Color comboColor(int i){
        arc.struct.Seq<Color> c = assets.cfg.colors();
        return c.get(((i % c.size) + c.size) % c.size);
    }

    void press(){
        held++;
        if(paused || over) return;
        spawnFx(cursor.x, cursor.y, 2, 0, Color.white);
        Hit best = null;
        for(Hit h : active){
            if(h.done || h.type == SPINNER || h.headDone) continue;
            if(Math.abs(clock - h.time) > map.w50) continue;
            if(cursor.dst(pos(h)) > map.radius * scl) continue;
            if(best == null || h.time < best.time) best = h;
        }
        if(best == null) return;
        float err = Math.abs(clock - best.time);
        int res = err <= map.w300 ? 300 : err <= map.w100 ? 100 : 50;
        if(best.type == CIRCLE){
            judge(best, res);
        }else{
            best.headDone = best.headHit = true;
            best.partsHit++;
            hitSound(best);
        }
    }

    void breakCombo(){
        if(combo >= 20 && OsuSkin.current.combobreak != null) OsuSkin.current.combobreak.play(OsuData.sfxVol());
        combo = 0;
    }

    void judge(Hit h, int res){
        h.done = true; h.result = res; h.judgedAt = clock;
        Vec2 p = h.type == SPINNER ? new Vec2(Core.graphics.getWidth() / 2f, Core.graphics.getHeight() / 2f) : pos(h);
        if(OsuData.showJudgements()) spawnFx(p.x, p.y, 0, res, Color.white);
        if(res > 0){
            combo++; maxCombo = Math.max(maxCombo, combo);
            score += (long)(res * (1 + Math.max(combo - 1, 0) * map.diffMult / 25f));
            hp += res == 300 ? 0.012f : res == 100 ? 0.006f : 0.002f;
            hitSound(h);
            if(OsuData.showLighting()) spawnFx(p.x, p.y, 1, res, comboColor(h.colorIdx));
        }else{
            breakCombo();
            hp -= 0.05f + map.hp * 0.005f;
        }
        if(res == 300) n300++; else if(res == 100) n100++; else if(res == 50) n50++; else nMiss++;
        hp = Mathf.clamp(hp, 0, 1);
    }

    void spawnFx(float x, float y, int kind, int result, Color c){
        Fx f = new Fx(); f.x = x; f.y = y; f.born = clock; f.kind = kind; f.result = result; f.color = c;
        fx.add(f);
    }

    void hitSound(Hit h){
        SkinConfig cfg = OsuSkin.current.config;
        float vol = OsuData.sfxVol() * (h.sampleVol > 0 ? h.sampleVol / 100f : 1f);
        int ns = h.normSet != 0 ? h.normSet : map.sampleSetAt(h.time);
        int as = h.addSet != 0 ? h.addSet : ns;
        playSample(h, "normal", ns, vol);
        if((h.hitSound & 2) != 0) playSample(h, "whistle", as, vol);
        if((h.hitSound & 4) != 0) playSample(h, "finish", as, vol);
        if((h.hitSound & 8) != 0) playSample(h, "clap", as, vol);
        // LayeredHitSounds: normal добавляется к additions, если его бит не выставлен
        if(cfg.layeredHitSounds && (h.hitSound & 1) == 0 && (h.hitSound & 14) != 0)
            playSample(h, "normal", ns, vol * 0.8f);
    }

    void playSample(Hit h, String sound, int set, float vol){
        String setName = set == 2 ? "soft" : set == 3 ? "drum" : "normal";
        if(!h.customSample.isEmpty() && !sound.equals("normal")){
            Fi f = map.dir.child(h.customSample);
            if(f.exists()){ OsuSkin.playFile(f, vol); return; }
        }
        String idxStr = h.sampleIdx > 1 ? "" + h.sampleIdx : "";
        Sound s = OsuSkin.sound(setName + "-hit" + sound + idxStr);
        if(s == null && !idxStr.isEmpty()) s = OsuSkin.sound(setName + "-hit" + sound);
        if(s != null){ s.play(vol); return; }
        Sound fb = sound.equals("whistle") ? OsuData.whistle : sound.equals("finish") ? OsuData.finish
            : sound.equals("clap") ? OsuData.clap : OsuData.normal;
        fb.play(vol);
    }

    float acc(){
        int n = n300 + n100 + n50 + nMiss;
        return n == 0 ? 1 : (n300 * 300f + n100 * 100f + n50 * 50f) / (n * 300f);
    }

    String grade(){
        int total = n300 + n100 + n50 + nMiss;
        if(total == 0) return "D";
        float r300 = (float)n300 / total, r50 = (float)n50 / total;
        if(acc() >= 1f) return "SS";
        if(r300 > 0.9f && r50 < 0.01f && nMiss == 0) return "S";
        if((r300 > 0.8f && r50 < 0.5f && nMiss == 0) || (r300 > 0.9f && nMiss > 0)) return "A";
        if((r300 > 0.7f && nMiss == 0) || (r300 > 0.8f && nMiss > 0)) return "B";
        if(r300 > 0.6f) return "C";
        return "D";
    }

    // ==================== SLIDER BAKE ====================

    void bakeSlider(Hit h){
        SkinConfig cfg = OsuSkin.current.config;
        float r = map.radius, border = Math.max(2f, r * 0.13f), pad = r + 2;
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for(Vec2 p : h.path.pts){
            minX = Math.min(minX, p.x); minY = Math.min(minY, p.y);
            maxX = Math.max(maxX, p.x); maxY = Math.max(maxY, p.y);
        }
        int BS = 2;
        int w = Math.max(2, Math.min(4096, (int)Math.ceil((maxX - minX + pad * 2) * BS)));
        int hh = Math.max(2, Math.min(4096, (int)Math.ceil((maxY - minY + pad * 2) * BS)));
        Pixmap pm = new Pixmap(w, hh);
        int bc = assets.cfg.sliderBorder.rgba();
        Color track = assets.cfg.sliderTrackOverride ? assets.cfg.sliderTrack : new Color(0.07f, 0.07f, 0.11f, 1f);
        int body = track.rgba();
        boolean drawBorder = OsuData.sliderBorder();
        float step = 1f;
        if(drawBorder){
            for(float d = 0; d <= h.path.length + 0.01f; d += step){
                Vec2 p = h.path.at(Math.min(d, h.path.length));
                pm.fillCircle((int)((p.x - minX + pad) * BS), (int)((p.y - minY + pad) * BS), (int)(r * BS), bc);
            }
        }
        float ir = drawBorder ? r - border : r;
        for(float d = 0; d <= h.path.length + 0.01f; d += step){
            Vec2 p = h.path.at(Math.min(d, h.path.length));
            pm.fillCircle((int)((p.x - minX + pad) * BS), (int)((p.y - minY + pad) * BS), (int)(ir * BS), body);
        }
        Texture t = new Texture(pm);
        t.setFilter(TextureFilter.linear, TextureFilter.linear);
        pm.dispose();
        h.body = new TextureRegion(t);
        h.bx = minX - pad; h.by = minY - pad;
        h.bw = maxX - minX + pad * 2; h.bh = maxY - minY + pad * 2;
    }

    // ==================== DRAW ====================

    @Override public void draw(){
        if(hiddenCursor != null && !paused && !over) Core.graphics.cursor(hiddenCursor);
        float w = Core.graphics.getWidth(), h = Core.graphics.getHeight();
        scl = Math.min(w / 512f, h / 384f) * 0.8f;
        ox = (w - 512f * scl) / 2f; oy = (h - 384f * scl) / 2f + h * 0.02f;
        OsuSkin s = OsuSkin.current;

        if(bgReg != null){
            float cover = Math.max(w / bgReg.width, h / bgReg.height);
            Draw.color(1, 1, 1, 1);
            Draw.rect(bgReg, w / 2f, h / 2f, bgReg.width * cover, bgReg.height * cover);
        }
        float dim = (bgReg != null ? OsuData.dim() : 0.85f) * (1f - dBreakAlpha * 0.85f);
        Draw.color(0, 0, 0, dim);
        Fill.square(w / 2f, h / 2f, Math.max(w, h));

        drawBreaks(w, h);
        for(int i = active.size - 1; i >= 0; i--) if(active.get(i).type == SLIDER) drawSlider(active.get(i));
        drawFx(1);
        for(int i = active.size - 1; i >= 0; i--) drawObject(active.get(i));
        drawFx(0);
        drawFx(2);
        drawCursor(s);
        drawHud(w, h);
        Draw.reset();
    }

    void drawBreaks(float w, float h){
        if(dBreakAlpha < 0.01f || !OsuData.showBreaks()) return;
        Break b = null;
        for(Break br : map.breaks){
            if(clock >= br.start && clock <= br.end && br.end - br.start > 2000){ b = br; break; }
        }
        if(b == null) return;
        float frac = Mathf.clamp((b.end - clock) / (b.end - b.start), 0, 1);
        float cx = w / 2f, cy = h / 2f, bw = 320f, bh = 22f;
        Draw.color(0.12f, 0.12f, 0.16f, dBreakAlpha * 0.9f);
        drawRoundedRect(cx - bw / 2 - 3f, cy - bh / 2 - 3f, bw + 6f, bh + 6f, 13f);
        Draw.color(Pal.accent, dBreakAlpha);
        drawRoundedRect(cx - bw / 2, cy - bh / 2, bw * frac, bh, 11f);
        Fonts.outline.setColor(1f, 1f, 1f, dBreakAlpha);
        Fonts.outline.draw("" + Mathf.ceil((b.end - clock) / 1000f), cx, cy + 6f, Align.center);
    }

    void drawRoundedRect(float x, float y, float w, float h, float r){
        if(w <= 0 || h <= 0) return;
        r = Math.min(r, Math.min(w, h) / 2f);
        Fill.rect(x + w / 2f, y + h / 2f, w - r * 2f, h);
        Fill.rect(x + r / 2f, y + h / 2f, r, h - r * 2f);
        Fill.rect(x + w - r / 2f, y + h / 2f, r, h - r * 2f);
        Fill.poly(x + r, y + r, 20, r);
        Fill.poly(x + w - r, y + r, 20, r);
        Fill.poly(x + r, y + h - r, 20, r);
        Fill.poly(x + w - r, y + h - r, 20, r);
    }

    void drawHealthBar(float w, float h){
        OsuSkin s = OsuSkin.current;
        osu.skin.SkinLayout.Item it = osu.skin.SkinLayout.get("health");
        if(!it.visible) return;
        float hs = h / 900f;
        float sc = hs * it.scale;
        float left = it.x * hs, top = h - it.y * hs;

        TextureRegion bg = assets.barBg != null ? assets.barBg : s.scorebarBg;
        if(bg == null){
            Draw.color(0.12f, 0.12f, 0.16f, 1f);
            drawRoundedRect(left, top - 12f, w, 10f, 5f);
            Draw.color(dHp > 0.3f ? Pal.accent : Color.scarlet);
            drawRoundedRect(left + 1f, top - 11f, (w - 2f) * dHp, 8f, 4f);
            return;
        }

        boolean newStyle = assets.barMarker != null;
        float bw = bg.width * sc, bh = bg.height * sc;
        Draw.color(1, 1, 1, 1);
        Draw.rect(bg, left + bw / 2f, top - bh / 2f, bw, bh);

        TextureRegion fill = assets.barColour;
        if(assets.barColourFrames != null)
            fill = assets.barColourFrames[(int)(Math.max(0, clock) / assets.cfg.frameDelay()) % assets.barColourFrames.length];
        if(fill == null) fill = s.scorebarColour;
        if(fill == null) return;

        float offX = (newStyle ? 8.5f : 3f) * sc, offY = (newStyle ? 9.8f : 10f) * sc;
        float maxW = fill.width;
        hpFillWidth += (dHp * maxW - hpFillWidth) * 0.25f;
        hpFillWidth = Mathf.clamp(hpFillWidth, 0, maxW);
        if(hpFillWidth < 0.5f) return;

        Color fc = Color.white;
        if(dHp < 0.2f) fc = Tmp.c1.set(Color.black).lerp(Color.scarlet, (0.2f - dHp) / 0.2f);
        else if(dHp < 0.5f) fc = Tmp.c1.set(Color.white).lerp(Color.black, (0.5f - dHp) / 0.5f);

        clip.set(fill);
        clip.setU2(clip.u + (clip.u2 - clip.u) * (hpFillWidth / maxW));
        clip.width = Math.max(1, (int)hpFillWidth);

        float fx = left + offX, fy = top - offY;
        float fw = hpFillWidth * sc, fh = fill.height * sc;
        Draw.color(fc.r, fc.g, fc.b, 1f);
        Draw.rect(clip, fx + fw / 2f, fy - fh / 2f, fw, fh);

        TextureRegion marker = newStyle ? assets.barMarker
            : dHp < 0.2f ? assets.barKiDanger2
            : dHp < 0.5f ? assets.barKiDanger
            : assets.barKi;
        if(marker != null){
            float mx = fx + fw, my = newStyle ? fy - fh / 2f : fy;
            Draw.color(newStyle ? fc.r : 1f, newStyle ? fc.g : 1f, newStyle ? fc.b : 1f, 1f);
            Draw.rect(marker, mx, my, marker.width * sc * markerScale, marker.height * sc * markerScale);
        }
    }

    // ---------- ноты ----------
    void drawObject(Hit o){
        if(o.type == SPINNER){ drawSpinner(o); return; }
        float alpha = o.done ? Math.max(0, 1 - (clock - o.judgedAt) / 200f)
            : Mathf.clamp((clock - (o.time - map.preempt)) / map.fadeIn, 0, 1);
        if(alpha <= 0) return;
        if(o.type == SLIDER && o.headDone) return;

        Vec2 p = pos(o);
        float r = map.radius * scl;
        Color c = comboColor(o.colorIdx);
        OsuSkin s = OsuSkin.current;
        SkinConfig cfg = s.config;

        if(OsuData.showApproach() && !o.done && clock < o.time){
            float ap = Mathf.clamp((o.time - clock) / map.preempt, 0, 1);
            float ar = r * (1 + 2.2f * ap);
            Draw.color(c.r, c.g, c.b, alpha);
            if(s.approachcircle != null) Draw.rect(s.approachcircle, p.x, p.y, ar * 2, ar * 2);
            else{ Lines.stroke(2.5f); Lines.poly(p.x, p.y, 48, ar); }
        }

        boolean overlayAbove = cfg.overlayAboveNumber;
        if(s.hitcircle != null){
            Draw.color(c.r, c.g, c.b, alpha);
            Draw.rect(s.hitcircle, p.x, p.y, r * 2, r * 2);
            if(!overlayAbove) drawOverlay(s, p, r, alpha);
            drawCircleNumber(s, o.comboNum, p.x, p.y, r, alpha);
            if(overlayAbove) drawOverlay(s, p, r, alpha);
        }else{
            Draw.color(c.r, c.g, c.b, alpha * 0.45f);
            Fill.poly(p.x, p.y, 48, r);
            Draw.color(1, 1, 1, alpha);
            Lines.stroke(Math.max(2f, r * 0.09f));
            Lines.poly(p.x, p.y, 48, r);
            drawCircleNumber(s, o.comboNum, p.x, p.y, r, alpha);
        }
    }

    void drawOverlay(OsuSkin s, Vec2 p, float r, float alpha){
        if(s.hitcircleoverlay == null) return;
        Draw.color(1, 1, 1, alpha);
        Draw.rect(s.hitcircleoverlay, p.x, p.y, r * 2, r * 2);
    }

    void drawCircleNumber(OsuSkin s, int num, float cx, float cy, float r, float alpha){
        if(!OsuData.showNumbers()) return;
        String str = "" + num;
        TextureRegion[] d = s.hitCircleDigits;
        boolean has = d != null;
        if(has){
            has = false;
            for(char ch : str.toCharArray()){
                int i = ch - '0';
                if(i >= 0 && i < d.length && d[i] != null){ has = true; break; }
            }
        }
        if(!has){
            Fonts.def.getData().setScale(Math.max(0.5f, r / 52f));
            Fonts.def.setColor(1, 1, 1, alpha);
            Fonts.def.draw(str, cx, cy + r * 0.3f, Align.center);
            Fonts.def.getData().setScale(1f);
            return;
        }
        float dh = r * 0.58f;
        float sc = dh / Math.max(1, d[0] != null ? d[0].height : 64);
        float ov = s.config.hitCircleOverlap * sc;
        float total = 0;
        for(char ch : str.toCharArray()){
            TextureRegion t = d[ch - '0'];
            if(t != null) total += t.width * sc - ov;
        }
        total += ov;
        float x = cx - total / 2f;
        Draw.color(1, 1, 1, alpha);
        for(char ch : str.toCharArray()){
            TextureRegion t = d[ch - '0'];
            if(t == null) continue;
            float w = t.width * sc;
            Draw.rect(t, x + w / 2f, cy, w, dh);
            x += w - ov;
        }
    }

    // ---------- слайдер ----------
    void drawSlider(Hit o){
        float alpha = Mathf.clamp((clock - (o.time - map.preempt)) / map.fadeIn, 0, 1);
        if(clock > o.end) alpha *= Math.max(0, 1 - (clock - o.end) / 200f);
        if(alpha <= 0) return;
        float r = map.radius * scl, so = stackOff(o);
        OsuSkin s = OsuSkin.current;

        if(o.body == null) bakeSlider(o);
        Vec2 c = screen(o.bx + o.bw / 2f + so, o.by + o.bh / 2f + so);
        Draw.color(1, 1, 1, alpha);
        Draw.rect(o.body, c.x, c.y, o.bw * scl, o.bh * scl);

        // точки очков
        TextureRegion sp = assets.scorePoint != null ? assets.scorePoint : s.sliderScorePoint;
        if(sp != null){
            for(Tick t : o.ticks){
                if(t.kind != 0 || t.processed) continue;
                Vec2 tp = screen(t.x + so, t.y + so);
                Draw.color(1, 1, 1, alpha);
                Draw.rect(sp, tp.x, tp.y, r * 0.55f, r * 0.55f);
            }
        }

        // ===== SliderStyle: 2 -> хвост слайдера выглядит как нота =====
        if(assets.cfg.sliderStyle == 2){
            Vec2 ep = screen(o.ex + so, o.ey + so);
            Color cc = comboColor(o.colorIdx);
            TextureRegion base = assets.endCircle != null ? assets.endCircle : s.hitcircle;
            if(base != null){
                Draw.color(cc.r, cc.g, cc.b, alpha);
                Draw.rect(base, ep.x, ep.y, r * 2, r * 2);
                if(assets.endCircle == null && s.hitcircleoverlay != null){
                    Draw.color(1, 1, 1, alpha);
                    Draw.rect(s.hitcircleoverlay, ep.x, ep.y, r * 2, r * 2);
                }
            }else{
                Draw.color(cc.r, cc.g, cc.b, alpha * 0.45f);
                Fill.poly(ep.x, ep.y, 48, r);
                Draw.color(1, 1, 1, alpha);
                Lines.stroke(Math.max(2f, r * 0.09f));
                Lines.poly(ep.x, ep.y, 48, r);
            }
        }

        // ===== REVERSE ARROW =====
        if(o.spans > 1){
            OsuSkin sk = OsuSkin.current;
            for(int span = 0; span < o.spans - 1; span++){
                float turnTime = o.time + (span + 1) * o.spanDur;
                // появление вместе со слайдером, гаснет после срабатывания этого repeat
                float a = Mathf.clamp((clock - (o.time - map.preempt)) / 150f, 0, 1);
                float animDur = Math.min(300f, o.spanDur);
                if(clock > turnTime) a *= Math.max(0, 1 - (clock - turnTime) / animDur);
                if(a <= 0.01f) continue;

                boolean atEnd = span % 2 == 0;
                Vec2 turn = atEnd ? o.path.at(o.pxLen) : o.path.at(0);
                Vec2 inner = arrowInner(o, turn, atEnd);
                Vec2 ts = screen(turn.x + so, turn.y + so);
                Vec2 is = screen(inner.x + so, inner.y + so);
                float ang = (float)Math.toDegrees(Math.atan2(is.y - ts.y, is.x - ts.x)) + OsuData.arrowRotation();
                float loop = ((((clock - turnTime) % 300f) + 300f) % 300f) / 300f;
                float eased = 1f - (1f - loop) * (1f - loop);
                float pulse = 1.3f - 0.3f * eased;
                float wobble = assets.cfg.version <= 1f ? Mathf.lerp(5.625f, -5.625f, loop) : 0f;

                float size = r * 1.6f * pulse;
                Draw.color(1, 1, 1, alpha * a);
                if(sk.reversearrow != null){
                    Draw.rect(sk.reversearrow, ts.x, ts.y, size, size, ang + wobble);
                }else{
                    double rad = Math.toRadians(ang + wobble);
                    Vec2 dir = new Vec2((float)Math.cos(rad), (float)Math.sin(rad));
                    Vec2 perp = new Vec2(-dir.y, dir.x);
                    Fill.tri(ts.x + dir.x * size * 0.5f, ts.y + dir.y * size * 0.5f,
                        ts.x - dir.x * size * 0.3f + perp.x * size * 0.4f, ts.y - dir.y * size * 0.3f + perp.y * size * 0.4f,
                        ts.x - dir.x * size * 0.3f - perp.x * size * 0.4f, ts.y - dir.y * size * 0.3f - perp.y * size * 0.4f);
                }
            }
        }

        // ===== ШАР: nd + анимация + spec =====
        if(clock >= o.time && clock <= o.end){
            Vec2 b = ballPos(o);
            if(held > 0){
                if(s.followcircle != null){ Draw.color(1, 1, 1, alpha * 0.6f); Draw.rect(s.followcircle, b.x, b.y, r * 4.8f, r * 4.8f); }
                else{ Draw.color(Pal.accent, alpha * 0.6f); Lines.stroke(2f); Lines.poly(b.x, b.y, 48, r * 2.4f); }
            }

            float t = Mathf.clamp((clock - o.time) / o.spanDur, 0, o.spans);
            int span = Math.min((int)t, o.spans - 1);
            float dist = (span % 2 == 0 ? t - span : 1 - (t - span)) * o.pxLen;
            float dd = span % 2 == 0 ? 6f : -6f;
            Vec2 p1 = o.path.at(Mathf.clamp(dist, 0, o.pxLen));
            Vec2 p2 = o.path.at(Mathf.clamp(dist + dd, 0, o.pxLen));
            Vec2 s1 = screen(p1.x + so, p1.y + so), s2 = screen(p2.x + so, p2.y + so);
            float ballAng = Mathf.dst(s1.x, s1.y, s2.x, s2.y) < 0.01f ? 0
                : (float)Math.toDegrees(Math.atan2(s2.y - s1.y, s2.x - s1.x));

            float velocity = o.pxLen / Math.max(o.spanDur, 1f);
            float frameDelay = Math.max(0.15f / Math.max(velocity, 0.0001f) * (1000f / 60f), 1000f / 60f);
            if(assets.cfg.animationFramerate > 0) frameDelay = assets.cfg.frameDelay();

            Color tint = assets.cfg.allowSliderBallTint ? comboColor(o.colorIdx) : assets.cfg.sliderBall;
            float sz = r * 2.2f;

            if(assets.ballNd != null){
                Draw.color(5f / 255f, 5f / 255f, 5f / 255f, alpha);
                Draw.rect(assets.ballNd, b.x, b.y, sz, sz);
            }

            TextureRegion[] bf = assets.ballFrames;
            TextureRegion ball = bf != null
                ? bf[(int)(Math.max(0, clock - o.time) / frameDelay) % bf.length]
                : s.sliderball;

            Draw.color(tint.r, tint.g, tint.b, alpha);
            if(ball != null){
                boolean flip = assets.cfg.sliderBallFlip && span % 2 == 1;
                if(flip){
                    TextureRegion tmp = new TextureRegion(ball);
                    tmp.flip(true, false);
                    Draw.rect(tmp, b.x, b.y, sz, sz, ballAng);
                }else Draw.rect(ball, b.x, b.y, sz, sz, ballAng);
            }else Fill.poly(b.x, b.y, 32, r * 0.85f);

            if(assets.ballSpec != null){
                Draw.color(1, 1, 1, alpha * 0.5f);
                Draw.rect(assets.ballSpec, b.x, b.y, sz, sz);
            }
        }
    }

    Vec2 arrowInner(Hit o, Vec2 turn, boolean atEnd){
        for(float dd = 2f; dd <= Math.max(o.pxLen, 2f); dd += 2f){
            Vec2 q = o.path.at(atEnd ? o.pxLen - dd : dd);
            if(Mathf.dst(q.x, q.y, turn.x, turn.y) > 1f) return q;
        }
        return o.path.at(atEnd ? 0 : o.pxLen);
    }

    // ---------- спиннер ----------
    void drawSpinner(Hit o){
        if(clock < o.time - map.preempt || clock > o.end + 400) return;
        float w = Core.graphics.getWidth(), h = Core.graphics.getHeight();
        float cx = w / 2f, cy = h / 2f, R = Math.min(w, h) * 0.3f;
        float fade = Mathf.clamp((clock - (o.time - map.preempt)) / 300f, 0, 1);
        if(clock > o.end) fade *= Math.max(0, 1 - (clock - o.end) / 300f);
        if(fade <= 0) return;
        float prog = Mathf.clamp(o.rot / Math.max(o.rotReq, 0.1f), 0, 1);
        OsuSkin s = OsuSkin.current;

        if(s.spinnerBackground != null){ Draw.color(1, 1, 1, fade * 0.85f); Draw.rect(s.spinnerBackground, cx, cy, R * 2.4f, R * 2.4f); }
        else{ Draw.color(0, 0, 0, fade * 0.5f); Fill.poly(cx, cy, 64, R * 1.2f); }

        Color ac = s.config.spinnerApproach;
        if(s.spinnerApproach != null){
            float d = R * 2 * (1.3f - 0.3f * prog);
            Draw.color(ac.r, ac.g, ac.b, fade * 0.9f);
            Draw.rect(s.spinnerApproach, cx, cy, d, d);
        }else{
            Draw.color(Pal.accent, fade * 0.9f);
            Lines.stroke(5f);
            Lines.poly(cx, cy, 64, R * (1.3f - 0.3f * prog));
        }

        float rot = o.rotVis * 360f;
        if(s.spinnerCircle != null){ Draw.color(1, 1, 1, fade); Draw.rect(s.spinnerCircle, cx, cy, R * 2, R * 2, rot); }
        else{
            Draw.color(1, 1, 1, fade * 0.9f); Lines.stroke(4f); Lines.poly(cx, cy, 64, R);
            float rad = rot * Mathf.degRad;
            Lines.stroke(6f); Draw.color(Pal.accent, fade);
            Lines.line(cx, cy, cx + Mathf.cos(rad) * R, cy + Mathf.sin(rad) * R);
        }

        if(clock >= o.time){
            Fonts.outline.setColor(1f, 1f, 1f, fade);
            Fonts.outline.draw((int)(Math.abs(spinVel) * 60) + " RPM", cx, cy - R - 24f, Align.center);
        }
    }

    // ---------- эффекты ----------
    void drawFx(int kind){
        OsuSkin s = OsuSkin.current;
        float r = map.radius * scl;
        for(Fx f : fx){
            if(f.kind != kind) continue;
            float age = clock - f.born;
            if(kind == 0){
                float life = 500; if(age > life) continue;
                float a = age < life * 0.7f ? 1 : 1 - (age - life * 0.7f) / (life * 0.3f);
                float sc = r * 3.2f * (1 + (age < 100 ? (1 - age / 100f) * 0.3f : 0));
                TextureRegion[] fr = f.result == 300 ? s.hit300Frames : f.result == 100 ? s.hit100Frames
                    : f.result == 50 ? s.hit50Frames : s.hit0Frames;
                TextureRegion reg = fr != null && fr.length > 0
                    ? fr[Math.min(fr.length - 1, (int)(age / s.config.frameDelay()))]
                    : (f.result == 300 ? s.hit300 : f.result == 100 ? s.hit100 : f.result == 50 ? s.hit50 : s.hit0);
                if(reg != null){ Draw.color(1, 1, 1, a); Draw.rect(reg, f.x, f.y - age * 0.04f, sc, sc); }
                else{
                    Color cc = f.result == 0 ? Color.scarlet : f.result == 300 ? Color.valueOf("8cd0ff")
                        : f.result == 100 ? Color.valueOf("9dff8c") : Color.valueOf("ffd08c");
                    Fonts.outline.setColor(cc.r, cc.g, cc.b, a);
                    Fonts.outline.draw(f.result == 0 ? "miss" : "" + f.result, f.x, f.y - age * 0.04f, Align.center);
                }
            }else if(kind == 1){
                float t = age / 300f; if(t > 1) continue;
                float sz = r * 5f * (0.5f + t);
                if(s.lighting != null){ Draw.color(f.color, (1 - t) * 0.8f); Draw.rect(s.lighting, f.x, f.y, sz, sz); }
                else{ Draw.color(f.color, (1 - t) * 0.6f); Lines.stroke(3f); Lines.poly(f.x, f.y, 32, r * (0.5f + t)); }
            }else{
                float t = age / 250f; if(t > 1) continue;
                Draw.color(1, 1, 1, (1 - t) * 0.5f); Lines.stroke(2f); Lines.poly(f.x, f.y, 32, r * (0.6f + t * 1.6f));
            }
        }
    }

    void drawCursor(OsuSkin s){
        float cs = OsuData.cursorSize() * cursorScale;
        if(s.cursor != null){
            Draw.color(1, 1, 1, 1);
            Draw.rect(s.cursor, cursor.x, cursor.y, cs, cs, cursorRot);
        }else{
            Draw.color(Color.white, 1f); Fill.poly(cursor.x, cursor.y, 24, cs * 0.18f);
            Draw.color(Pal.accent, 1f); Lines.stroke(2.5f); Lines.poly(cursor.x, cursor.y, 24, cs * 0.23f);
        }
    }

    // ==================== HUD ====================

    void drawHud(float w, float h){
        OsuSkin s = OsuSkin.current;
        drawHealthBar(w, h);
        float hs = h / Core.graphics.getHeight();
        float right = w - 12f * hs;

        // ===== SCORE =====
        osu.skin.SkinLayout.Item si = osu.skin.SkinLayout.get("score");
        if(si.visible){
            String str = String.format(java.util.Locale.US, "%08d", (long)dScore);
            float dh = 52f * hs * si.scale;
            float x = right + si.x * hs, y = h - 42f * hs - si.y * hs;
            if(hasFont(assets.scoreFont)){
                float tw = skinTextWidth(str, assets.scoreFont, dh, assets.cfg.scoreOverlap);
                drawSkinText(str, assets.scoreFont, x - tw, y, dh, 1f, assets.cfg.scoreOverlap);
            }else{
                Fonts.outline.setColor(Color.white);
                Fonts.outline.draw(str, x, y, Align.right);
            }
        }

        // ===== ACCURACY =====
        osu.skin.SkinLayout.Item ai = osu.skin.SkinLayout.get("accuracy");
        if(ai.visible){
            String acc = String.format(java.util.Locale.US, "%.2f%%", dAcc * 100f);
            float ah = 36f * hs * ai.scale;
            float ax = right + ai.x * hs, ay = h - 86f * hs - ai.y * hs;
            float aw;
            if(hasFont(assets.scoreFont)){
                aw = skinTextWidth(acc, assets.scoreFont, ah, assets.cfg.scoreOverlap);
                drawSkinText(acc, assets.scoreFont, ax - aw, ay, ah, 1f, assets.cfg.scoreOverlap);
            }else{
                Fonts.outline.setColor(Color.white);
                Fonts.outline.draw(acc, ax, ay, Align.right);
                aw = 70f * hs;
            }
            drawProgressRing(ax - aw - 46f * hs, ay, 18f * hs, dProg, 0.95f);
        }

        // ===== COMBO =====
        osu.skin.SkinLayout.Item ci = osu.skin.SkinLayout.get("combo");
        if(ci.visible && combo > 0){
            String num = combo + "x";
            float ch = 72f * hs * ci.scale;
            float cx = 14f * hs + ci.x * hs, cy = 46f * hs - ci.y * hs;
            if(hasFont(assets.comboFont)){
                drawSkinText(num, assets.comboFont, cx, cy, ch, 1f, assets.cfg.comboOverlap);
            }else{
                Fonts.outline.setColor(Color.white);
                Fonts.outline.draw(num, cx, cy, Align.left);
            }
        }

        // здесь оставь свой существующий вызов оверлея клавиш:
        drawKeyOverlay(w, h, s);
    }

    void drawHealthBar(OsuSkin s, float w, float h, float hs){
        SkinLayout.Item it = SkinLayout.get("health");
        if(!it.visible) return;
        float sc = hs * it.scale;
        float left = it.x * hs, top = h - it.y * hs;

        if(s.scorebarBg == null){
            Draw.color(0.12f, 0.12f, 0.16f, 1f);
            drawRoundedRect(left, top - 12f, w, 10f, 5f);
            Draw.color(dHp > 0.3f ? Pal.accent : Color.scarlet);
            drawRoundedRect(left + 1f, top - 11f, (w - 2f) * dHp, 8f, 4f);
            return;
        }

        boolean newStyle = s.scorebarMarker != null;
        float bw = s.scorebarBg.width * sc, bh = s.scorebarBg.height * sc;
        Draw.color(1, 1, 1, 1);
        Draw.rect(s.scorebarBg, left + bw / 2f, top - bh / 2f, bw, bh);

        TextureRegion fill = s.scorebarColour;
        if(s.scorebarColourFrames != null && s.scorebarColourFrames.length > 0)
            fill = s.scorebarColourFrames[(int)(clock / s.config.frameDelay()) % s.scorebarColourFrames.length];
        if(fill == null) return;

        float offX = (newStyle ? 7.5f : 3f) * sc, offY = (newStyle ? 7.8f : 10f) * sc + 10 * sc;
        float maxW = fill.width;
        hpFillWidth += (dHp * maxW - hpFillWidth) * 0.25f;
        hpFillWidth = Mathf.clamp(hpFillWidth, 0, maxW);
        if(hpFillWidth < 0.5f) return;

        Color fc = Color.white;
        if(dHp < 0.2f) fc = Tmp.c1.set(Color.black).lerp(Color.scarlet, (0.2f - dHp) / 0.2f);
        else if(dHp < 0.5f) fc = Tmp.c1.set(Color.white).lerp(Color.black, (0.5f - dHp) / 0.5f);

        clip.set(fill);
        float frac = hpFillWidth / maxW;
        clip.setU2(clip.u + (clip.u2 - clip.u) * frac);
        clip.width = Math.max(1, (int)hpFillWidth);

        float fx = left + offX, fy = top - offY;
        float fw = hpFillWidth * sc, fh = fill.height * sc;
        Draw.color(fc.r, fc.g, fc.b, 1f);
        Draw.rect(clip, fx + fw / 2f, fy - fh / 2f, fw, fh);

        TextureRegion marker = newStyle ? s.scorebarMarker
            : dHp < 0.2f ? s.scorebarKiDanger2
            : dHp < 0.5f ? s.scorebarKiDanger
            : s.scorebarKi;
        if(marker != null){
            float mx = fx + fw;
            float my = newStyle ? fy - fh / 2f : fy;
            Draw.color(newStyle ? fc.r : 1f, newStyle ? fc.g : 1f, newStyle ? fc.b : 1f, 1f);
            Draw.rect(marker, mx, my, marker.width * sc * markerScale, marker.height * sc * markerScale);
        }
    }

    boolean hasDigits(TextureRegion[] d){
        if(d == null) return false;
        for(TextureRegion t : d) if(t != null) return true;
        return false;
    }

    float digitsWidth(TextureRegion[] d, String str, float dh, int overlap){
        if(d == null || d[0] == null) return str.length() * dh * 0.6f;
        float sc = dh / Math.max(1, d[0].height);
        float total = 0;
        for(char ch : str.toCharArray()){
            int i = ch - '0';
            if(i >= 0 && i < d.length && d[i] != null) total += d[i].width * sc - overlap * sc;
        }
        return total + overlap * sc;
    }

    void drawKeyOverlay(float w, float h, OsuSkin s){
        SkinLayout.Item it = SkinLayout.get("keyoverlay");
        if(!it.visible) return;
        float bx = w - 130f + it.x * hs(), by = 60f - it.y * hs();
        float kw = 50f * it.scale, kh = 30f * it.scale, gap = 8f;
        drawKey(s.keyOverlayLeft, s.keyOverlayLeftDown, keyLeftAlpha, bx - kw - gap, by, kw, kh, "Z");
        drawKey(s.keyOverlayRight, s.keyOverlayRightDown, keyRightAlpha, bx, by, kw, kh, "X");
    }

    float hs(){ return Core.graphics.getHeight() / 480f; }

    void drawKey(TextureRegion up, TextureRegion down, float a, float x, float y, float kw, float kh, String label){
        if(up != null){
            TextureRegion reg = a > 0.5f && down != null ? down : up;
            Draw.color(1, 1, 1, 0.7f + a * 0.3f);
            Draw.rect(reg, x + kw / 2f, y + kh / 2f, kw, kh);
        }else{
            Draw.color(a > 0.5f ? Pal.accent : Color.darkGray, 0.65f);
            Fill.rect(x + kw / 2f, y + kh / 2f, kw, kh);
            Draw.color(1, 1, 1, 0.8f);
            Lines.stroke(1.5f);
            Lines.line(x, y, x + kw, y);
            Lines.line(x, y + kh, x + kw, y + kh);
            Lines.line(x, y, x, y + kh);
            Lines.line(x + kw, y, x + kw, y + kh);
            Fonts.def.setColor(1, 1, 1, 0.9f);
            Fonts.def.draw(label, x + kw / 2f, y + kh / 2f + 5f, Align.center);
        }
    }

    float fontHeight(TextureRegion[] f){
        if(f != null) for(TextureRegion t : f) if(t != null) return Math.max(1, t.height);
        return 1;
    }

    boolean hasFont(TextureRegion[] f){
        if(f == null) return false;
        for(TextureRegion t : f) if(t != null) return true;
        return false;
    }

    TextureRegion glyph(char c, TextureRegion[] font){
        if(c >= '0' && c <= '9') return font == null ? null : font[c - '0'];
        if(c == '.' || c == ',') return assets.scoreDot;
        if(c == '%') return assets.scorePercent;
        if(c == 'x' || c == 'X') return assets.scoreX;
        return null;
    }

    float dotWidth(float h){ return h * 0.30f; }

    float skinTextWidth(String s, TextureRegion[] font, float h, int overlap){
        float sc = h / fontHeight(font), w = 0;
        for(int i = 0; i < s.length(); i++){
            char ch = s.charAt(i);
            TextureRegion g = glyph(ch, font);
            if(g != null) w += g.width * sc - overlap * sc;
            else if(ch == '.' || ch == ',') w += dotWidth(h) - overlap * sc;
        }
        return Math.max(0, w + overlap * sc);
    }

    /** x — левый край, y — центр по вертикали. */
    void drawSkinText(String s, TextureRegion[] font, float x, float y, float h, float alpha, int overlap){
        float sc = h / fontHeight(font), cx = x;
        Draw.color(1, 1, 1, alpha);
        for(int i = 0; i < s.length(); i++){
            char ch = s.charAt(i);
            TextureRegion g = glyph(ch, font);
            if(g != null){
                float w = g.width * sc;
                Draw.rect(g, cx + w / 2f, y, w, h);
                cx += w - overlap * sc;
            }else if(ch == '.' || ch == ','){
                float w = dotWidth(h);
                Draw.color(1, 1, 1, alpha);
                Fill.poly(cx + w / 2f, y - h * 0.32f, 12, Math.max(1f, h * 0.085f));
                cx += w - overlap * sc;
            }
        }
    }

    void drawProgressRing(float cx, float cy, float rad, float prog, float alpha){
        Draw.color(0.34f, 0.34f, 0.38f, alpha);
        Fill.poly(cx, cy, 48, rad);

        if(prog > 0.001f){
            Draw.color(1, 1, 1, alpha * 0.9f);
            Fill.arc(cx, cy, rad, Mathf.clamp(prog, 0, 1));
        }

        Draw.color(1, 1, 1, alpha);
        Lines.stroke(Math.max(1.5f, rad * 0.14f));
        Lines.poly(cx, cy, 48, rad);

        Fill.poly(cx, cy, 16, Math.max(1f, rad * 0.16f));
    }

    // ==================== PAUSE / END ====================

    void pause(){
        if(over) return;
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
            if(paused && !over){
                paused = false;
                startNano = System.nanoTime() - (long)((clock - startAt) * 1_000_000f);
                music.pause(false);
                Core.scene.setKeyboardFocus(this);
                if(hiddenCursor != null) Core.graphics.cursor(hiddenCursor);
            }
        });
        d.show();
    }

    void fail(){
        over = true; music.stop();
        Core.graphics.restoreCursor();
        if(OsuSkin.current.failsound != null) OsuSkin.current.failsound.play(OsuData.sfxVol());
        resultDialog("Fail!");
    }

    void finish(){
        over = true; music.stop();
        Core.graphics.restoreCursor();
        if(OsuSkin.current.applause != null) OsuSkin.current.applause.play(OsuData.sfxVol());
        resultDialog("Result");
    }

    void resultDialog(String title){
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

    void quit(){
        over = true;
        ui.menuGroup.touchable = Touchable.childrenOnly;
        music.stop();
        try{ music.dispose(); }catch(Throwable ignored){}
        if(bg != null) bg.dispose();
        for(Hit h : map.objects) if(h.body != null){ h.body.texture.dispose(); h.body = null; }
        try{
            Core.graphics.restoreCursor();
            if(hiddenCursor != null){ hiddenCursor.dispose(); hiddenCursor = null; }
        }catch(Throwable ignored){}
        Core.scene.setKeyboardFocus(null);
        if(assets != null) assets.dispose();
        remove();
    }
}