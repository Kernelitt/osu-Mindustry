package osu.beatmap;

import arc.files.Fi;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.struct.Seq;
import arc.util.Log;
import arc.graphics.g2d.TextureRegion;

public class OsuBeatmap{
    public static final int CIRCLE = 0, SLIDER = 1, SPINNER = 2;
    public static class Break{ public float start, end; }
    public float starRating = 0;
    public float aimDifficulty = 0;
    public float speedDifficulty = 0;
    public int defaultSampleSet = 1;
    public Seq<Break> breaks = new Seq<>();

    public Fi file, dir;
    public String audioName = "", bgName = "", title = "", artist = "", creator = "", diffName = "";
    public int mode, setId = -1, leadIn, format = 14;
    public float hp = 5, cs = 5, od = 5, ar = -1, sliderMult = 1.4f, tickRate = 1, leniency = 0.7f;
    public Seq<Timing> timing = new Seq<>();
    public Seq<Hit> objects = new Seq<>();

    // производные
    public float radius, scale, preempt, fadeIn, w300, w100, w50, drainSec;
    public int diffMult;

    public static class Timing{
        public float time, beatLen = 500, sv = 1;
        public int volume = 100;
        public int sampleSet;
        public boolean red, kiai;
    }

    public static class Tick{
        public float time, x, y;
        public int kind; // 0 tick, 1 repeat, 2 tail
        public boolean hit, processed;
    }

    public static class Hit{
        public int type;
        public float x, y, time, end;
        public boolean newCombo;
        public int comboSkip, colorIdx, comboNum, hitSound;
        public float stack;
        public float rotVis;
        public float spinnerVel, lastInput = -99999;
        // slider
        public SliderPath path;
        public int spans = 1;
        public float spanDur, pxLen, ex, ey;
        public Seq<Tick> ticks = new Seq<>();
        // runtime
        public boolean done, headDone, headHit;
        public int result = -1, partsHit;
        public float judgedAt = -99999, rot, rotReq, lastAng = Float.NaN;
        public TextureRegion body; public float bx, by, bw, bh;
        public int normSet, addSet, sampleIdx, sampleVol; public String customSample = "";

        public float end(){ return type == CIRCLE ? time : end; }
        public Vec2 endPos(){ return type == SLIDER ? new Vec2(ex, ey) : new Vec2(x, y); }
        public void reset(){
            done = headDone = headHit = false; result = -1; partsHit = 0;
            judgedAt = -99999; rot = 0; lastAng = Float.NaN;
            rotVis = 0;
            for(Tick t : ticks){ t.hit = t.processed = false; }
        }
    }

    public static OsuBeatmap parse(Fi f, boolean metaOnly) throws Exception{
        OsuBeatmap b = new OsuBeatmap();
        b.file = f; b.dir = f.parent();
        String text = f.readString();
        if(text.startsWith("\uFEFF")) text = text.substring(1);
        String section = "";
        int off = 0;
        for(String line : text.replace("\r", "").split("\n")){
            line = line.trim();
            if(line.isEmpty() || line.startsWith("//")) continue;
            if(line.startsWith("osu file format v")){
                b.format = Integer.parseInt(line.substring(17).trim());
                off = b.format < 5 ? 24 : 0; // EARLY_VERSION_TIMING_OFFSET
                continue;
            }
            if(line.startsWith("[") && line.endsWith("]")){ section = line; continue; }
            try{
                switch(section){
                    case "[General]" -> {
                        int i = line.indexOf(':');
                        if(i < 0) break;
                        String k = line.substring(0, i).trim(), v = line.substring(i + 1).trim();
                        switch(k){
                            case "AudioFilename" -> b.audioName = v;
                            case "AudioLeadIn" -> b.leadIn = Integer.parseInt(v);
                            case "Mode" -> b.mode = Integer.parseInt(v);
                            case "SampleSet" -> b.defaultSampleSet = v.equals("Soft") ? 2 : v.equals("Drum") ? 3 : 1;
                            case "StackLeniency" -> b.leniency = Float.parseFloat(v);
                        }
                    }
                    case "[Metadata]" -> {
                        int i = line.indexOf(':');
                        if(i < 0) break;
                        String k = line.substring(0, i).trim(), v = line.substring(i + 1).trim();
                        switch(k){
                            case "Title" -> b.title = v;
                            case "TitleUnicode" -> { if(!v.isEmpty()) b.title = v; }
                            case "Artist" -> b.artist = v;
                            case "ArtistUnicode" -> { if(!v.isEmpty()) b.artist = v; }
                            case "Creator" -> b.creator = v;
                            case "Version" -> b.diffName = v;
                            case "BeatmapSetID" -> b.setId = Integer.parseInt(v);
                        }
                    }
                    case "[Difficulty]" -> {
                        int i = line.indexOf(':');
                        if(i < 0) break;
                        String k = line.substring(0, i).trim();
                        float v = Float.parseFloat(line.substring(i + 1).trim());
                        switch(k){
                            case "HPDrainRate" -> b.hp = v;
                            case "CircleSize" -> b.cs = v;
                            case "OverallDifficulty" -> b.od = v;
                            case "ApproachRate" -> b.ar = v;
                            case "SliderMultiplier" -> b.sliderMult = v;
                            case "SliderTickRate" -> b.tickRate = v;
                        }
                    }
                    case "[Events]" -> {
                        String[] p = line.split(",");
                        if((p[0].equals("0") || p[0].equalsIgnoreCase("Background")) && p.length >= 3)
                            b.bgName = p[2].replace("\"", "").trim();
                        if(p[0].equals("2") && p.length >= 3){
                            Break br = new Break();
                            br.start = Float.parseFloat(p[1]) + off;
                            br.end = Float.parseFloat(p[2]) + off;
                            b.breaks.add(br);
                        }
                    }
                    case "[TimingPoints]" -> {
                        String[] p = line.split(",");
                        Timing t = new Timing();
                        t.time = Float.parseFloat(p[0].trim()) + off;
                        double bl = Double.parseDouble(p[1].trim());
                        boolean red = p.length < 7 || p[6].trim().equals("1");
                        if(red && bl > 0 && !Double.isNaN(bl)){
                            t.red = true; t.beatLen = (float)bl;
                        }else{
                            t.red = false;
                            t.sv = Double.isNaN(bl) ? 1 : Mathf.clamp((float)(100.0 / -bl), 0.1f, 10f);
                        }
                        if(p.length >= 6) t.volume = (int)Float.parseFloat(p[5].trim());
                        if(p.length >= 4) t.sampleSet = (int)Float.parseFloat(p[3].trim());
                        if(p.length >= 8) t.kiai = (Integer.parseInt(p[7].trim()) & 1) != 0;
                        b.timing.add(t);
                    }
                    case "[HitObjects]" -> {
                        b.parseObject(line, off, !metaOnly);
                    }
                }
            }catch(Throwable e){
                Log.warn("osu: пропущена строка '@': @", line, e.getMessage());
            }
        }
        if(b.ar < 0) b.ar = b.od;
        b.hp = Mathf.clamp(b.hp, 0, 10); b.cs = Mathf.clamp(b.cs, 0, 10);
        b.od = Mathf.clamp(b.od, 0, 10); b.ar = Mathf.clamp(b.ar, 0, 10);
        b.sliderMult = Mathf.clamp(b.sliderMult, 0.4f, 3.6f);
        b.scale = (1f - 0.7f * (b.cs - 5) / 5f) / 2f;
        b.radius = 64f * b.scale;

        if(metaOnly){
            b.objects.sort((x, y) -> Float.compare(x.time, y.time));
            b.calculateStarRating();
            return b;
        }
        b.objects.sort((x, y) -> Float.compare(x.time, y.time));
        b.compute();
        return b;
    }

    void parseObject(String line, int off, boolean full){
        String[] p = line.split(",");
        Hit h = new Hit();
        h.x = Float.parseFloat(p[0]); h.y = Float.parseFloat(p[1]);
        h.time = Float.parseFloat(p[2]) + off;
        int type = Integer.parseInt(p[3]);
        h.hitSound = p.length > 4 ? Integer.parseInt(p[4]) : 0;
        h.newCombo = (type & 4) != 0;
        h.comboSkip = (type >> 4) & 7;
        if((type & 1) != 0){
            h.type = CIRCLE; h.end = h.time;
        }else if((type & 2) != 0){
            h.type = SLIDER;
            String[] curve = p[5].split("\\|");
            Seq<Vec2> anchors = new Seq<>();
            anchors.add(new Vec2(h.x, h.y));
            for(int i = 1; i < curve.length; i++){
                String[] xy = curve[i].split(":");
                anchors.add(new Vec2(Float.parseFloat(xy[0]), Float.parseFloat(xy[1])));
            }
            h.spans = Math.max(1, Integer.parseInt(p[6]));
            h.pxLen = Float.parseFloat(p[7]);
            // Кривую строим только в полном режиме
            if(full){
                h.path = new SliderPath(anchors, curve[0].charAt(0), h.pxLen);
            }
            // Для расчёта звёзд сохраняем последнюю точку как конец
            h.ex = anchors.peek().x;
            h.ey = anchors.peek().y;
        }else if((type & 8) != 0){
            h.type = SPINNER;
            h.end = Float.parseFloat(p[5]) + off;
            h.x = 256; h.y = 192;
        }else return;
        String hs = h.type == CIRCLE ? (p.length > 5 ? p[5] : "") : h.type == SLIDER ? (p.length > 10 ? p[10] : "") : (p.length > 6 ? p[6] : "");
        if(!hs.isEmpty()){
            String[] s = hs.split(":");
            try{
                if(s.length > 0) h.normSet = Integer.parseInt(s[0]);
                if(s.length > 1) h.addSet = Integer.parseInt(s[1]);
                if(s.length > 2) h.sampleIdx = Integer.parseInt(s[2]);
                if(s.length > 3) h.sampleVol = Integer.parseInt(s[3]);
                if(s.length > 4) h.customSample = s[4];
            }catch(Exception ignored){}
        }
        objects.add(h);
    }

    public int sampleSetAt(float time){
        int set = defaultSampleSet;
        for(Timing t : timing){ if(t.time > time) break; if(t.sampleSet != 0) set = t.sampleSet; }
        return set == 0 ? 1 : set;
    }

    public Timing redAt(float time){
        Timing r = null;
        for(Timing t : timing){ if(t.time > time) break; if(t.red) r = t; }
        if(r == null) r = new Timing();
        return r;
    }

    public float svAt(float time){
        float sv = 1;
        for(Timing t : timing){ if(t.time > time) break; if(!t.red) sv = t.sv; }
        return sv;
    }

    public void calculateStarRating(){
        if(objects.size < 2){
            starRating = aimDifficulty = speedDifficulty = 0;
            return;
        }

        float normRadius = radius > 0 ? radius / 54.4f : 1f;
        
        double sumAimStrainSq = 0;
        double sumSpeedStrainSq = 0;
        
        for(int i = 1; i < objects.size; i++){
            Hit prev = objects.get(i - 1);
            Hit curr = objects.get(i);
            
            float timeDelta = curr.time - prev.time;
            if(timeDelta <= 0) continue;
            
            // Позиции: конец предыдущего -> начало текущего
            float prevX, prevY;
            if(prev.type == SLIDER){
                prevX = prev.ex; prevY = prev.ey;
            }else if(prev.type == SPINNER){
                prevX = 256; prevY = 192;
            }else{
                prevX = prev.x; prevY = prev.y;
            }
            
            float currX = curr.x, currY = curr.y;
            if(curr.type == SPINNER){
                currX = 256; currY = 192;
            }
            
            float dx = currX - prevX;
            float dy = currY - prevY;
            float distance = (float)Math.sqrt(dx * dx + dy * dy);
            
            // === AIM STRAIN ===
            if(prev.type != SPINNER && curr.type != SPINNER){
                // Базовый strain: расстояние / время * нормализованный радиус
                double aimStrain = (distance / Math.max(timeDelta, 50)) * normRadius * 10.0;
                
                // Бонус за джампы (большие расстояния)
                if(distance > radius * 2){
                    aimStrain *= 1.3;
                }
                
                // Бонус за слайдеры (сложнее целиться)
                if(prev.type == SLIDER || curr.type == SLIDER){
                    aimStrain *= 1.2;
                }
                
                sumAimStrainSq += aimStrain * aimStrain;
            }
            
            // === SPEED STRAIN ===
            double speedStrain = 1000.0 / Math.max(timeDelta, 50);
            
            // Бонус за равномерные стримы
            if(i >= 2){
                Hit prev2 = objects.get(i - 2);
                float td2 = prev.time - prev2.time;
                if(td2 > 0 && Math.abs(timeDelta - td2) < 40){
                    speedStrain *= 1.15;
                }
            }
            
            sumSpeedStrainSq += speedStrain * speedStrain;
        }
        
        // === КОНВЕРТАЦИЯ В RATING ===
        // Эмпирические коэффициенты для получения реалистичных оценок
        double aimRating = Math.sqrt(sumAimStrainSq) * 0.029;
        double speedRating = Math.sqrt(sumSpeedStrainSq) * 0.03;
        
        // === STAR RATING ===
        starRating = (float)Math.sqrt(aimRating * aimRating + speedRating * speedRating);
        
        // Сохраняем промежуточные значения для отображения
        aimDifficulty = (float)aimRating;
        speedDifficulty = (float)speedRating;
        
        // Нормализация в диапазон 0-10
        starRating = Mathf.clamp(starRating, 0, 10);
    }

    void compute(){
        scale = (1f - 0.7f * (cs - 5) / 5f) / 2f;
        radius = 64f * scale; // == 54.4 - 4.48*CS
        preempt = ar < 5 ? 1800 - 120 * ar : 1200 - 150 * (ar - 5);
        fadeIn  = ar < 5 ? 1200 - 80 * ar  : 800 - 100 * (ar - 5);
        w300 = 80 - 6 * od; w100 = 140 - 8 * od; w50 = 200 - 10 * od;

        int color = 0, num = 0;
        for(Hit h : objects){
            if(h.type == SLIDER){
                float beat = redAt(h.time).beatLen;
                h.spanDur = h.pxLen / (100f * sliderMult * svAt(h.time)) * beat;
                h.end = h.time + h.spanDur * h.spans;
                Vec2 e = h.path.at(h.pxLen);
                h.ex = e.x; h.ey = e.y;

                float interval = beat / tickRate;
                for(int s = 0; s < h.spans; s++){
                    for(float t = interval; t < h.spanDur - 10f; t += interval){
                        float prog = t / h.spanDur;
                        Vec2 pos = h.path.at((s % 2 == 0 ? prog : 1 - prog) * h.pxLen);
                        Tick k = new Tick();
                        k.time = h.time + s * h.spanDur + t; k.x = pos.x; k.y = pos.y;
                        h.ticks.add(k);
                    }
                    if(s < h.spans - 1){
                        Vec2 pos = s % 2 == 0 ? new Vec2(h.ex, h.ey) : new Vec2(h.x, h.y);
                        Tick k = new Tick(); k.kind = 1;
                        k.time = h.time + (s + 1) * h.spanDur; k.x = pos.x; k.y = pos.y;
                        h.ticks.add(k);
                    }
                }
                Tick tail = new Tick(); tail.kind = 2; tail.time = h.end;
                Vec2 tp = h.spans % 2 == 1 ? new Vec2(h.ex, h.ey) : new Vec2(h.x, h.y);
                tail.x = tp.x; tail.y = tp.y;
                h.ticks.add(tail);
            }
            if(h.type == SPINNER){
                float dur = (h.end - h.time) / 1000f;
                float rps = od < 5 ? 1.5f + 0.2f * od : 1.25f + 0.25f * od;
                h.rotReq = dur * rps + 0.5f;
            }
            if(h.newCombo || h.type == SPINNER || color == 0 && num == 0){
                if(h.newCombo) color += 1 + h.comboSkip;
                num = 0;
            }
            h.colorIdx = color;
            h.comboNum = ++num;
        }
        applyStacking();
        calculateStarRating();
        if(objects.size > 0){
            drainSec = Math.max(1, (objects.peek().end() - objects.first().time) / 1000f);
            diffMult = Math.round((hp + cs + od + Mathf.clamp(objects.size / drainSec * 8f, 0, 16)) / 38f * 5f);
        }
    }

    void applyStacking(){
        Seq<Hit> o = objects;
        for(Hit h : o) h.stack = 0;
        if(format < 6) return;
        float threshold = (int)preempt * leniency;
        for(int i = o.size - 1; i > 0; i--){
            Hit I = o.get(i);
            if(I.stack != 0 || I.type == SPINNER) continue;
            int n = i;
            if(I.type == CIRCLE){
                while(--n >= 0){
                    Hit N = o.get(n);
                    if(N.type == SPINNER) continue;
                    if((int)I.time - (int)N.end() > threshold) break;
                    if(N.type == SLIDER && dst(N.ex, N.ey, I.x, I.y) < 3){
                        float offset = I.stack - N.stack + 1;
                        for(int j = n + 1; j <= i; j++){
                            Hit J = o.get(j);
                            if(dst(N.ex, N.ey, J.x, J.y) < 3) J.stack -= offset;
                        }
                        break;
                    }
                    if(dst(N.x, N.y, I.x, I.y) < 3){
                        N.stack = I.stack + 1;
                        I = N;
                    }
                }
            }else if(I.type == SLIDER){
                while(--n >= 0){
                    Hit N = o.get(n);
                    if(N.type == SPINNER) continue;
                    if(I.time - N.time > threshold) break;
                    if(dst(N.endPos().x, N.endPos().y, I.x, I.y) < 3){
                        N.stack = I.stack + 1;
                        I = N;
                    }
                }
            }
        }
    }

    static float dst(float x1, float y1, float x2, float y2){ return Mathf.dst(x1, y1, x2, y2); }
}