package osu.skin;

import arc.Core;
import arc.files.Fi;
import arc.graphics.Texture;
import arc.graphics.Texture.TextureFilter;
import arc.graphics.g2d.TextureRegion;
import arc.struct.Seq;
import osu.OsuSkin;

/** Ассеты активного скина, загружаемые независимо от OsuSkin.load()/loadSkin(). */
public class SkinAssets{
    public Fi dir;
    public SkinConfig cfg = new SkinConfig();
    public TextureRegion[] ballFrames, barColourFrames;
    public TextureRegion ballNd, ballSpec;
    public TextureRegion barBg, barColour, barMarker, barKi, barKiDanger, barKiDanger2;
    public TextureRegion endCircle, startCircle, startOverlay, scorePoint;

    public TextureRegion[] scoreFont = new TextureRegion[10], comboFont = new TextureRegion[10];
    public TextureRegion scoreDot, scorePercent, scoreX;
    public Fi defaultDir;

    final Seq<Texture> owned = new Seq<>();

    public static SkinAssets load(){
        SkinAssets a = new SkinAssets();
        String name = Core.settings.getString("osu-skin", "default");
        a.dir = OsuSkin.skinsDir().child(name);
        if(!a.dir.exists()) a.dir = OsuSkin.dir();

        a.cfg = SkinConfig.parse(a.dir.child("skin.ini"));

        a.ballFrames   = a.frames("sliderb", false);
        a.ballNd       = a.reg("sliderb-nd");
        a.ballSpec     = a.reg("sliderb-spec");

        a.barBg        = a.reg("scorebar-bg");
        a.barColour    = a.reg("scorebar-colour");
        a.barColourFrames = a.frames("scorebar-colour", true);
        a.barMarker    = a.reg("scorebar-marker");
        a.barKi        = a.reg("scorebar-ki");
        a.barKiDanger  = a.reg("scorebar-kidanger");
        a.barKiDanger2 = a.reg("scorebar-kidanger2");

        a.endCircle    = a.reg("sliderendcircle");
        a.startCircle  = a.reg("sliderstartcircle");
        a.startOverlay = a.reg("sliderstartcircleoverlay");
        a.scorePoint   = a.reg("sliderscorepoint");

        a.defaultDir = extractDefault();
        for(int i = 0; i < 10; i++){
            a.scoreFont[i] = a.reg(a.cfg.scorePrefix + "-" + i);
            a.comboFont[i] = a.reg(a.cfg.comboPrefix + "-" + i);
        }
        a.scoreDot     = a.reg("score-dot");
        a.scorePercent = a.reg("score-percent");
        a.scoreX       = a.reg("score-x");
        return a;
    }

    public TextureRegion reg(String name){
        TextureRegion r = regFrom(dir, name);
        if(r == null && defaultDir != null) r = regFrom(defaultDir, name);
        return r;
    }

    TextureRegion regFrom(Fi d, String name){
        if(d == null) return null;
        for(String n : new String[]{name + "@2x", name}){
            Fi f = d.child(n + ".png");
            if(!f.exists()) continue;
            try{
                Texture t = new Texture(f);
                t.setFilter(TextureFilter.linear, TextureFilter.linear);
                owned.add(t);
                return new TextureRegion(t);
            }catch(Throwable ignored){}
        }
        return null;
    }

    /** Распаковка встроенного скина из jar в <data>/osu/default-skin. */
    static Fi extractDefault(){
        Fi out = osu.OsuData.root.child("default-skin");
        out.mkdirs();
        String[] names = {
            "hitcircle","hitcircleoverlay","approachcircle","cursor","cursortrail",
            "sliderb0","sliderb-nd","sliderb-spec","sliderfollowcircle","reversearrow","sliderscorepoint",
            "sliderendcircle","scorebar-bg","scorebar-colour","scorebar-ki","scorebar-kidanger","scorebar-kidanger2",
            "hit0","hit50","hit100","hit300","lighting",
            "spinner-background","spinner-circle","spinner-approachcircle",
            "score-dot","score-percent","score-x",
            "score-0","score-1","score-2","score-3","score-4","score-5","score-6","score-7","score-8","score-9",
            "default-0","default-1","default-2","default-3","default-4","default-5","default-6","default-7","default-8","default-9"
        };
        for(String n : names){
            Fi dst = out.child(n + ".png");
            if(dst.exists()) continue;
            try(java.io.InputStream in = SkinAssets.class.getResourceAsStream("/assets/osu/skin/" + n + ".png")){
                if(in == null) continue;
                try(java.io.OutputStream os = dst.write(false)){
                    byte[] buf = new byte[8192]; int k;
                    while((k = in.read(buf)) > 0) os.write(buf, 0, k);
                }
            }catch(Throwable ignored){}
        }
        return out;
    }

    public TextureRegion[] frames(String base, boolean dash){
        Seq<TextureRegion> out = new Seq<>();
        for(int i = 0; i < 64; i++){
            TextureRegion r = reg(base + (dash ? "-" : "") + i);
            if(r == null) break;
            out.add(r);
        }
        return out.isEmpty() ? null : out.toArray(TextureRegion.class);
    }

    public void dispose(){
        for(Texture t : owned){ try{ t.dispose(); }catch(Throwable ignored){} }
        owned.clear();
    }
}