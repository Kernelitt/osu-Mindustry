package osu;

import arc.*;
import arc.audio.Sound;
import arc.files.Fi;
import arc.graphics.Texture;
import arc.graphics.Texture.TextureFilter;
import arc.graphics.g2d.TextureRegion;
import arc.struct.ObjectMap;
import arc.struct.Seq;
import osu.skin.SkinConfig;

public class OsuSkin{
    public String name = "default";
    
    // Hit objects
    public TextureRegion hitcircle, hitcircleoverlay, approachcircle;
    public TextureRegion sliderball, followcircle, reversearrow, sliderScorePoint;
    // Spinner
    public TextureRegion spinnerBackground, spinnerCircle, spinnerApproach, spinnerMiddle, spinnerBottom;
    // Judgements
    public TextureRegion hit300, hit100, hit50, hit0;
    public TextureRegion lighting;
    // Cursor
    public TextureRegion cursor, cursortrail, cursormiddle;
    // HUD - Score digits
    public TextureRegion[] scoreDigits = new TextureRegion[10];
    public TextureRegion scoreComma, scoreDot, scorePercent, scoreX;
    // HUD - Combo digits
    public TextureRegion[] comboDigits = new TextureRegion[10];
    // Key overlay
    public TextureRegion keyOverlayLeft, keyOverlayRight;
    public TextureRegion keyOverlayLeftDown, keyOverlayRightDown;
    // Sounds
    public Sound combobreak, applause, failsound;

    public SkinConfig config = new SkinConfig();
    public TextureRegion scorebarBg, scorebarColour, scorebarMarker, scorebarKi, scorebarKiDanger, scorebarKiDanger2;
    public TextureRegion[] scorebarColourFrames, sliderBallFrames, hit300Frames, hit100Frames, hit50Frames, hit0Frames;
    public TextureRegion sliderBallNd, sliderBallSpec;
    public TextureRegion[] hitCircleDigits = new TextureRegion[10];

    public Seq<Texture> textures = new Seq<>();
    public static OsuSkin current = new OsuSkin();
    static ObjectMap<String, Sound> sounds = new ObjectMap<>();
    static Seq<String> availableSkins = new Seq<>();

    public static Fi dir(){ return OsuData.root.child("skin"); }
    public static Fi skinsDir(){ return OsuData.root.child("skins"); }

    public static void load(){
        loadSkin(Core.settings.getString("osu-skin", "default"));
    }

    public static void loadSkin(String skinName){
        current.dispose();
        current = new OsuSkin();
        current.name = skinName;
        current.config = SkinConfig.parse(dir().child("skin.ini"));

        Fi skinDir = skinName.equals("default") ? dir() : skinsDir().child(skinName);
        
        // Core gameplay
        current.hitcircle = reg(skinDir, "hitcircle");
        current.hitcircleoverlay = reg(skinDir, "hitcircleoverlay");
        current.approachcircle = reg(skinDir, "approachcircle");
        current.cursor = reg(skinDir, "cursor");
        current.cursortrail = reg(skinDir, "cursortrail");
        current.cursormiddle = reg(skinDir, "cursormiddle");
        current.sliderBallFrames = frames("sliderb", false);
        current.sliderBallNd   = reg("sliderb-nd");
        current.sliderBallSpec = reg("sliderb-spec");
        current.followcircle = reg(skinDir, "sliderfollowcircle");
        current.reversearrow = reg(skinDir, "reversearrow");
        current.sliderScorePoint = reg(skinDir, "sliderscorepoint");
        
        // Spinner
        current.spinnerBackground = reg(skinDir, "spinner-background");
        current.spinnerCircle = reg(skinDir, "spinner-circle");
        current.spinnerApproach = reg(skinDir, "spinner-approachcircle");
        current.spinnerMiddle = reg(skinDir, "spinner-middle");
        current.spinnerBottom = reg(skinDir, "spinner-bottom");
        
        // Judgements
        current.hit300 = reg(skinDir, "hit300");
        current.hit100 = reg(skinDir, "hit100");
        current.hit50 = reg(skinDir, "hit50");
        current.hit0 = reg(skinDir, "hit0");
        current.lighting = reg(skinDir, "lighting");
        
        // Score digits
        for(int i = 0; i < 10; i++){
            current.scoreDigits[i] = reg(skinDir, "score-" + i);
        }
        current.scoreComma = reg(skinDir, "score-comma");
        current.scoreDot = reg(skinDir, "score-dot");
        current.scorePercent = reg(skinDir, "score-percent");
        current.scoreX = reg(skinDir, "score-x");
        
        // Combo digits
        for(int i = 0; i < 10; i++){
            current.comboDigits[i] = reg(skinDir, "combo-" + i);
        }

        for(int i = 0; i < 10; i++) current.hitCircleDigits[i] = reg(skinDir, current.config.hitCirclePrefix + "-" + i);

        // Score bar
        current.scorebarColour  = reg(skinDir, "scorebar-colour");
        current.scorebarMarker  = reg(skinDir, "scorebar-marker");
        current.scorebarKi      = reg(skinDir, "scorebar-ki");
        current.scorebarKiDanger = reg(skinDir, "scorebar-kidanger");
        current.scorebarKiDanger2 = reg(skinDir, "scorebar-kidanger2");
        current.scorebarColourFrames = frames("scorebar-colour", true);

        // Key overlay
        current.keyOverlayLeft = reg(skinDir, "main1");
        current.keyOverlayRight = reg(skinDir, "main2");
        current.keyOverlayLeftDown = reg(skinDir, "main1d");
        current.keyOverlayRightDown = reg(skinDir, "main2d");
        
        // Sounds
        current.combobreak = loadSound(skinDir, "combobreak");
        current.applause = loadSound(skinDir, "applause");
        current.failsound = loadSound(skinDir, "failsound");
        
        sounds.clear();
    }

    public static Seq<String> getAvailableSkins(){
        availableSkins.clear();
        availableSkins.add("default");
        if(skinsDir().exists()){
            for(Fi skin : skinsDir().list()){
                if(skin.isDirectory()){
                    availableSkins.add(skin.name());
                }
            }
        }
        return availableSkins;
    }

    static TextureRegion reg(Fi skinDir, String name){
        for(String n : new String[]{name + "@2x", name}){
            Fi f = skinDir.child(n + ".png");
            if(f.exists()){
                Texture t = new Texture(f);
                t.setFilter(TextureFilter.linear, TextureFilter.linear);
                current.textures.add(t);
                return new TextureRegion(t);
            }
        }
        return null;
    }

    static Sound loadSound(Fi skinDir, String base){
        for(String ext : new String[]{".mp3", ".wav", ".ogg"}){
            Fi f = skinDir.child(base + ext);
            if(f.exists()) return Core.audio.newSound(f);
        }
        return null;
    }

    public static Sound sound(String name){
        if(sounds.containsKey(name)) return sounds.get(name);
        Sound s = null;
        Fi skinDir = current.name.equals("default") ? dir() : skinsDir().child(current.name);
        Fi f = skinDir.child(name + ".wav");
        if(f.exists()) s = Core.audio.newSound(f);
        sounds.put(name, s);
        return s;
    }

    public static void playFile(Fi f, float vol){
        String k = f.path();
        if(!sounds.containsKey(k)) sounds.put(k, Core.audio.newSound(f));
        Sound s = sounds.get(k);
        if(s != null) s.play(vol);
    }

    public static float drawDigits(TextureRegion[] digits, String text, float x, float y, float charHeight, float alpha){
        float cx = x;
        for(int i = 0; i < text.length(); i++){
            char c = text.charAt(i);
            TextureRegion r = null;
            if(c >= '0' && c <= '9' && digits[c - '0'] != null){
                r = digits[c - '0'];
            }
            if(r != null){
                float w = charHeight * (r.width / (float)r.height);
                arc.graphics.g2d.Draw.color(1, 1, 1, alpha);
                arc.graphics.g2d.Draw.rect(r, cx + w / 2f, y, w, charHeight);
                cx += w;
            }else{
                cx += charHeight * 0.5f;
            }
        }
        return cx - x;
    }

    static TextureRegion reg(String name){
        return reg(dir(), name);
    }

    static TextureRegion[] frames(String base, boolean dash){
        Seq<TextureRegion> out = new Seq<>();
        for(int i = 0; i < 64; i++){
            TextureRegion r = reg(base + (dash ? "-" : "") + i);
            if(r == null) break;
            out.add(r);
        }
        return out.size == 0 ? null : out.toArray(TextureRegion.class);
    }

    public void dispose(){
        for(Texture t : textures) t.dispose();
        textures.clear();
    }
}