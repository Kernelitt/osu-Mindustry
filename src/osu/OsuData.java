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

    public static int offset(){ return Core.settings.getInt("osu-offset", 0); }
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

    static Sound synth(String name, float freq, float dur, float noise){
        try{
            Fi f = root.child("cache").child(name + ".wav");
            if(!f.exists()){
                f.parent().mkdirs();
                int sr = 44100, n = (int)(sr * dur);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int bytes = n * 2;

                // RIFF header
                out.write("RIFF".getBytes("US-ASCII"));
                writeLE32(out, 36 + bytes);
                out.write("WAVE".getBytes("US-ASCII"));

                // fmt chunk
                out.write("fmt ".getBytes("US-ASCII"));
                writeLE32(out, 16);        // chunk size
                writeLE16(out, 1);         // PCM
                writeLE16(out, 1);         // mono
                writeLE32(out, sr);        // sample rate
                writeLE32(out, sr * 2);    // byte rate
                writeLE16(out, 2);         // block align
                writeLE16(out, 16);        // bits per sample

                // data chunk
                out.write("data".getBytes("US-ASCII"));
                writeLE32(out, bytes);

                java.util.Random r = new java.util.Random(name.hashCode());
                for(int i = 0; i < n; i++){
                    float t = i / (float)sr;
                    float env = (float)Math.exp(-t * 55f);
                    float v = (float)Math.sin(t * freq * Math.PI * 2) * (1 - noise)
                            + (r.nextFloat() * 2 - 1) * noise;
                    writeLE16(out, (short)(v * env * 12000));
                }

                try(OutputStream os = f.write(false)){
                    os.write(out.toByteArray());
                }
            }
            return Core.audio.newSound(f);
        }catch(Exception e){
            return new Sound();
        }
    }

    // Записывает 32-битное little-endian значение
    static void writeLE32(ByteArrayOutputStream out, int v){
        out.write(v & 0xFF);
        out.write((v >> 8) & 0xFF);
        out.write((v >> 16) & 0xFF);
        out.write((v >> 24) & 0xFF);
    }

    // Записывает 16-битное little-endian значение
    static void writeLE16(ByteArrayOutputStream out, int v){
        out.write(v & 0xFF);
        out.write((v >> 8) & 0xFF);
    }

    public static float arrowRotation(){ return Core.settings.getInt("osu-arrowrot", 0); }
}