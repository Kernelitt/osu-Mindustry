package osu.skin;

import arc.files.Fi;
import arc.graphics.Color;
import arc.struct.ObjectMap;
import arc.struct.Seq;
import arc.util.Log;

/** Парсер skin.ini по LegacySkinDecoder/LegacySkinConfiguration. */
public class SkinConfig{
    public String name = "Unknown", author = "Unknown";
    public float version = 1f;
    public boolean latest;

    public Seq<Color> combo = new Seq<>();
    public Color sliderBorder = Color.white.cpy();
    public Color sliderTrack = new Color(0.07f, 0.07f, 0.11f, 1f);
    public boolean sliderTrackOverride;
    public Color sliderBall = Color.white.cpy();
    public Color spinnerApproach = Color.white.cpy();
    public Color inputOverlayText = Color.white.cpy();

    public String hitCirclePrefix = "default", scorePrefix = "score", comboPrefix = "score";
    public int hitCircleOverlap = -2, scoreOverlap = 0, comboOverlap = 0;

    public int animationFramerate = -1;      // -1 = не задан
    public boolean layeredHitSounds = true;
    public boolean allowSliderBallTint;
    public boolean sliderBallFlip = true;
    public int sliderBallFrames = 1;
    public boolean cursorRotate = true, cursorExpand = true, cursorCentre = true, cursorTrailRotate = true;
    public boolean overlayAboveNumber = true;
    public int sliderStyle = 2;
    public boolean spinnerFadePlayfield, spinnerNoBlink, spinnerFrequencyModulate = true;

    public ObjectMap<String, String> raw = new ObjectMap<>();

    public static final Seq<Color> DEFAULT_COMBO = Seq.with(
        Color.valueOf("ffc000"), Color.valueOf("00ca00"),
        Color.valueOf("127cff"), Color.valueOf("f21839"));

    /** Комбо-цвета скина или дефолтные, если в skin.ini их нет. */
    public Seq<Color> colors(){
        return combo.isEmpty() ? DEFAULT_COMBO : combo;
    }

    public static SkinConfig parse(Fi file){
        SkinConfig c = new SkinConfig();
        if(file == null || !file.exists()) return c;
        String text = file.readString();
        if(text.startsWith("\uFEFF")) text = text.substring(1);
        String section = "";
        for(String line : text.replace("\r", "").split("\n")){
            line = line.trim();
            if(line.isEmpty() || line.startsWith("//") || line.startsWith("#")) continue;
            if(line.startsWith("[") && line.endsWith("]")){ section = line.toLowerCase(); continue; }
            int i = line.indexOf(':');
            if(i < 0) continue;
            String k = line.substring(0, i).trim(), v = line.substring(i + 1).trim();
            if(v.isEmpty()) continue;
            c.raw.put(k.toLowerCase(), v);
            try{
                switch(section){
                    case "[general]" -> {
                        switch(k){
                            case "Name" -> c.name = v;
                            case "Author" -> c.author = v;
                            case "Version" -> {
                                if(v.equalsIgnoreCase("latest")){ c.version = 2.7f; c.latest = true; }
                                else c.version = Float.parseFloat(v);
                            }
                            case "AnimationFramerate" -> c.animationFramerate = Integer.parseInt(v);
                            case "LayeredHitSounds" -> c.layeredHitSounds = flag(v);
                            case "AllowSliderBallTint" -> c.allowSliderBallTint = flag(v);
                            case "SliderBallFlip" -> c.sliderBallFlip = flag(v);
                            case "SliderBallFrames" -> c.sliderBallFrames = Math.max(1, Integer.parseInt(v));
                            case "CursorRotate" -> c.cursorRotate = flag(v);
                            case "CursorExpand" -> c.cursorExpand = flag(v);
                            case "CursorCentre" -> c.cursorCentre = flag(v);
                            case "CursorTrailRotate" -> c.cursorTrailRotate = flag(v);
                            // в стабильных скинах ключ встречается с опечаткой Numer
                            case "HitCircleOverlayAboveNumer", "HitCircleOverlayAboveNumber" -> c.overlayAboveNumber = flag(v);
                            case "SliderStyle" -> c.sliderStyle = Integer.parseInt(v);
                            case "SpinnerFadePlayfield" -> c.spinnerFadePlayfield = flag(v);
                            case "SpinnerNoBlink" -> c.spinnerNoBlink = flag(v);
                            case "SpinnerFrequencyModulate" -> c.spinnerFrequencyModulate = flag(v);
                        }
                    }
                    case "[colours]" -> {
                        if(k.startsWith("Combo") && !k.equalsIgnoreCase("ComboBurstRandom")){
                            int idx = Integer.parseInt(k.substring(5).trim()) - 1;
                            Color col = rgb(v);
                            while(c.combo.size <= idx) c.combo.add((Color)null);
                            c.combo.set(idx, col);
                        }else switch(k){
                            case "SliderBorder" -> c.sliderBorder = rgb(v);
                            case "SliderTrackOverride" -> { c.sliderTrack = rgb(v); c.sliderTrackOverride = true; }
                            case "SliderBall" -> c.sliderBall = rgb(v);
                            case "SpinnerApproachCircle" -> c.spinnerApproach = rgb(v);
                            case "InputOverlayText" -> c.inputOverlayText = rgb(v);
                        }
                    }
                    case "[fonts]" -> {
                        switch(k){
                            case "HitCirclePrefix" -> c.hitCirclePrefix = v;
                            case "HitCircleOverlap" -> c.hitCircleOverlap = Integer.parseInt(v);
                            case "ScorePrefix" -> c.scorePrefix = v;
                            case "ScoreOverlap" -> c.scoreOverlap = Integer.parseInt(v);
                            case "ComboPrefix" -> c.comboPrefix = v;
                            case "ComboOverlap" -> c.comboOverlap = Integer.parseInt(v);
                        }
                    }
                }
            }catch(Throwable e){ Log.warn("skin.ini: @ -> @", line, e.getMessage()); }
        }
        c.combo.removeAll(x -> x == null);
        if(c.combo.isEmpty()){
            c.combo.add(Color.valueOf("ffc000"));
            c.combo.add(Color.valueOf("00ca00"));
            c.combo.add(Color.valueOf("127cff"));
            c.combo.add(Color.valueOf("f21839"));
        }
        return c;
    }

    static boolean flag(String v){ return v.trim().equals("1") || v.equalsIgnoreCase("true"); }

    static Color rgb(String v){
        String[] p = v.split(",");
        Color c = new Color();
        c.r = Integer.parseInt(p[0].trim()) / 255f;
        c.g = Integer.parseInt(p[1].trim()) / 255f;
        c.b = Integer.parseInt(p[2].trim()) / 255f;
        c.a = p.length > 3 ? Integer.parseInt(p[3].trim()) / 255f : 1f;
        return c;
    }

    /** Задержка кадра анимации: явный AnimationFramerate, иначе дефолт 60 FPS. */
    public float frameDelay(){ return animationFramerate > 0 ? 1000f / animationFramerate : 1000f / 60f; }
}