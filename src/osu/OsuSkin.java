package osu;

import arc.Core;
import arc.audio.Sound;
import arc.files.Fi;
import arc.graphics.Texture;
import arc.graphics.Texture.TextureFilter;
import arc.graphics.g2d.TextureRegion;
import arc.struct.ObjectMap;
import arc.struct.Seq;

public class OsuSkin{
    public TextureRegion hitcircle, hitcircleoverlay, approachcircle, cursor, sliderball, followcircle,
        reversearrow, hit300, hit100, hit50, hit0, lighting, spinnerBackground, spinnerCircle, spinnerApproach,sliderScorePoint;
    public Sound combobreak, applause, failsound;
    public Seq<Texture> textures = new Seq<>();
    public static OsuSkin current = new OsuSkin();
    static ObjectMap<String, Sound> sounds = new ObjectMap<>();

    public static Fi dir(){ return OsuData.root.child("skin"); }

    public static void load(){
        current.dispose();
        current = new OsuSkin();
        current.hitcircle        = reg("hitcircle");
        current.hitcircleoverlay = reg("hitcircleoverlay");
        current.approachcircle   = reg("approachcircle");
        current.cursor           = reg("cursor");
        current.sliderball       = reg("sliderb0");
        current.followcircle     = reg("sliderfollowcircle");
        current.reversearrow     = reg("reversearrow");
        current.hit300           = reg("hit300");
        current.hit100           = reg("hit100");
        current.hit50            = reg("hit50");
        current.hit0             = reg("hit0");
        current.lighting         = reg("lighting");
        current.spinnerBackground = reg("spinner-background");
        current.spinnerCircle    = reg("spinner-circle");
        current.spinnerApproach  = reg("spinner-approachcircle");
        current.sliderScorePoint = reg("sliderscorepoint");
        
        current.combobreak = loadSound("combobreak");
        current.applause   = loadSound("applause");
        current.failsound  = loadSound("failsound");
        sounds.clear();
    }

    static TextureRegion reg(String name){
        for(String n : new String[]{name + "@2x", name}){
            Fi f = dir().child(n + ".png");
            if(f.exists()){
                Texture t = new Texture(f);
                t.setFilter(TextureFilter.linear, TextureFilter.linear);
                current.textures.add(t);
                return new TextureRegion(t);
            }
        }
        return null;
    }
    static Sound loadSound(String base){
        for(String ext : new String[]{".mp3", ".wav", ".ogg"}){
            Fi f = dir().child(base + ext);
            if(f.exists()) return Core.audio.newSound(f);
        }
        return null;
    }
    /** Звук скина по имени файла (без .wav), с кэшем. null — нет в скине. */
    public static Sound sound(String name){
        if(sounds.containsKey(name)) return sounds.get(name);
        Sound s = null;
        Fi f = dir().child(name + ".wav");
        if(f.exists()) s = Core.audio.newSound(f);
        sounds.put(name, s);
        return s;
    }

    /** Кастомный звук из папки карты. */
    public static void playFile(Fi f, float vol){
        String k = f.path();
        if(!sounds.containsKey(k)) sounds.put(k, Core.audio.newSound(f));
        Sound s = sounds.get(k);
        if(s != null) s.play(vol);
    }

    public void dispose(){
        for(Texture t : textures) t.dispose();
        textures.clear();
    }
}