package osu;

import arc.*;
import arc.audio.Sound;
import arc.files.Fi;

import java.io.*;

public class OsuData{
    public static Fi root, beatmaps;
    public static Sound normal, whistle, finish, clap;


    public static void init(){
        root = Core.settings.getDataDirectory().child("osu");
        beatmaps = root.child("beatmaps");
        beatmaps.mkdirs();
        normal  = synth("normal", 1100f, 0.045f, 0.15f);
        whistle = synth("whistle", 2100f, 0.06f, 0.05f);
        finish  = synth("finish", 700f, 0.12f, 0.8f);
        clap    = synth("clap", 1500f, 0.06f, 0.9f);
    }

    public static int offset(){ return Core.settings.getInt("osu-offset", 0); }        // универсальный офсет, мс
    public static float dim(){ return Core.settings.getInt("osu-dim", 70) / 100f; }

    public static float musicVol(){ return Core.settings.getInt("osu-music", 80) / 100f; }
    public static float sfxVol(){ return Core.settings.getInt("osu-sfx", 70) / 100f; }
    public static float cursorSize(){ return Core.settings.getInt("osu-cursorsize", 50); }
    public static float cursorSensitivity(){ return Core.settings.getInt("osu-sensitivity", 100) / 100f; }
    public static boolean showApproach(){ return Core.settings.getBool("osu-approach", true); }
    public static boolean showLighting(){ return Core.settings.getBool("osu-lighting", true); }
    public static boolean showJudgements(){ return Core.settings.getBool("osu-judgements", true); }
    public static boolean showNumbers(){ return Core.settings.getBool("osu-numbers", true); }
    public static boolean sliderBorder(){ return Core.settings.getBool("osu-borders", true); }
    public static boolean showBreaks(){ return Core.settings.getBool("osu-breaks", true); }


    public static boolean noFail(){ return Core.settings.getBool("osu-nofail", true); }

    /** Процедурный WAV (свои звуки, без ассетов osu!). later: импорт .osk */
    static Sound synth(String name, float freq, float dur, float noise){
        try{
            Fi f = root.child("cache").child(name + ".wav");
            if(!f.exists()){
                int sr = 44100, n = (int)(sr * dur);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                DataOutputStream d = new DataOutputStream(new BufferedOutputStream(out));
                int bytes = n * 2;
                d.writeBytes("RIFF"); writeInt(d, 36 + bytes); d.writeBytes("WAVEfmt ");
                writeInt(d, 16); d.writeShort(1); d.writeShort(1); writeInt(d, sr);
                writeInt(d, sr * 2); d.writeShort(2); d.writeShort(16);
                d.writeBytes("data"); writeInt(d, bytes);
                java.util.Random r = new java.util.Random(name.hashCode());
                for(int i = 0; i < n; i++){
                    float t = i / (float)sr, env = (float)Math.exp(-t * 55f);
                    float v = (float)Math.sin(t * freq * Math.PI * 2) * (1 - noise) + (r.nextFloat() * 2 - 1) * noise;
                    d.writeShort(Short.reverseBytes((short)(v * env * 12000)));
                }
                d.flush();
                try(OutputStream os = f.write(false)){ os.write(out.toByteArray()); }
            }
            return Core.audio.newSound(f);
        }catch(Exception e){ return new Sound(); }
    }
    static void writeInt(DataOutputStream d, int v) throws IOException{ d.writeInt(Integer.reverseBytes(v)); }
}