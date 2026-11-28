package osu.ui;

import arc.*;
import arc.files.Fi;
import arc.scene.ui.TextField;
import arc.scene.ui.layout.Table;
import arc.struct.Seq;
import arc.util.Log;
import arc.scene.ui.Dialog;
import arc.util.Strings;
import mindustry.ui.FileChooser;
import mindustry.ui.dialogs.BaseDialog;
import osu.OsuData;
import osu.OsuSkin;
import osu.beatmap.OsuBeatmap;
import osu.game.OsuPlay;

import java.io.*;
import java.util.zip.*;

import static mindustry.Vars.*;

public class OsuSelect extends BaseDialog{
    Seq<OsuBeatmap> maps = new Seq<>();
    String filter = "";
    Fi selectedSet;
    Table list, diffs;

    public OsuSelect(){
        super("osu! — main");
        addCloseButton();
        buttons.button("Import map .osz", () ->
            FileChooser.open("osz").title("osu! map import").submit(this::importOsz)).size(200f, 60f);
        buttons.button("Import skin .osk", () ->
            FileChooser.open("osk").title("osu! skin import").submit(this::importSkin)).size(200f, 60f);

        buttons.button("Settings", this::settings).size(200f, 60f);

        cont.top();
        cont.field("", t -> { filter = t.toLowerCase(); rebuild(); }).growX().row();
        cont.table(t -> {
            t.pane(p -> list = p).growY().width(430f);
            t.pane(p -> diffs = p).grow();
        }).grow();
    }

    @Override public Dialog show(){
        scan();
        rebuild();
        return super.show();
    }

    void scan(){
        maps.clear();
        for(Fi set : OsuData.beatmaps.list()){
            if(!set.isDirectory()) continue;
            for(Fi f : set.list()){
                if(!f.extEquals("osu")) continue;
                try{
                    OsuBeatmap b = OsuBeatmap.parse(f, true);
                    if(b.mode == 0) maps.add(b); // только osu!standard
                }catch(Throwable e){ Log.warn("osu: unsupported gamemode @", f); }
            }
        }
    }

    void rebuild(){
        list.clearChildren();
        Seq<Fi> sets = new Seq<>();
        for(OsuBeatmap b : maps){
            String s = (b.artist + " " + b.title + " " + b.creator).toLowerCase();
            if(!filter.isEmpty() && !s.contains(filter)) continue;
            if(!sets.contains(b.dir)) sets.add(b.dir);
        }
        for(Fi set : sets){
            OsuBeatmap first = maps.find(b -> b.dir.equals(set));
            list.button(first.artist + " — " + first.title + "\n[gray]" + first.creator,
                () -> { selectedSet = set; showDiffs(); }).width(420f).left().row();
        }
        if(selectedSet == null && sets.any()){ selectedSet = sets.first(); showDiffs(); }
    }

    void showDiffs(){
        diffs.clearChildren();
        for(OsuBeatmap b : maps){
            if(!b.dir.equals(selectedSet)) continue;
            diffs.button(b.diffName + String.format("  CS%.1f AR%.1f OD%.1f HP%.1f", b.cs, b.ar, b.od, b.hp),
                () -> play(b.file)).width(420f).left().row();
        }
    }

    public void play(Fi file){
        try{
            OsuBeatmap full = OsuBeatmap.parse(file, false);
            if(full.objects.isEmpty()) throw new Exception("Empty map!");
            hide();
            new OsuPlay(full).start();
        }catch(Throwable e){
            Log.err(e);
            ui.showException("error loading map", e);
        }
    }

    void importOsz(Fi file){
        ui.loadAnd(() -> {
            try{
                Fi dest = OsuData.beatmaps.child(file.nameWithoutExtension().replaceAll("[\\\\/:*?\"<>|]", "_"));
                dest.mkdirs();
                try(ZipInputStream zip = new ZipInputStream(new BufferedInputStream(file.read()))){
                    ZipEntry e;
                    byte[] buf = new byte[8192];
                    while((e = zip.getNextEntry()) != null){
                        String name = e.getName().replace('\\', '/');
                        if(e.isDirectory() || name.contains("..")) continue; // zip-slip
                        Fi out = dest.child(name);
                        out.parent().mkdirs();
                        try(OutputStream os = out.write(false)){
                            int n;
                            while((n = zip.read(buf)) > 0) os.write(buf, 0, n);
                        }
                    }
                }
                scan();
                rebuild();
            }catch(Exception e){
                ui.showException("map import error", e);
            }
        });
    }

    void importSkin(Fi file){
        ui.loadAnd(() -> {
            try{
                Fi dest = OsuSkin.dir();
                dest.mkdirs();
                try(ZipInputStream zip = new ZipInputStream(new BufferedInputStream(file.read()))){
                    ZipEntry e;
                    byte[] buf = new byte[8192];
                    while((e = zip.getNextEntry()) != null){
                        String name = e.getName().replace('\\', '/');
                        if(e.isDirectory() || name.contains("..")) continue;
                        String base = name.substring(name.lastIndexOf('/') + 1);
                        String low = base.toLowerCase();
                        if(!(low.endsWith(".png") || low.endsWith(".wav") || low.endsWith(".mp3") || low.endsWith(".ogg"))) continue;
                        try(OutputStream os = dest.child(base).write(false)){
                            int n;
                            while((n = zip.read(buf)) > 0) os.write(buf, 0, n);
                        }
                    }
                }
                OsuSkin.load();
            }catch(Exception e){
                ui.showException("skin import error", e);
            }
        });
    }

    void settings(){
        BaseDialog d = new BaseDialog("osu! - settings");
        Table c = d.cont;
        c.left();
        c.add("Music volume").row();
        c.slider(0, 100, 1, Core.settings.getInt("osu-music", 80), v -> Core.settings.put("osu-music", (int)v)).row();
        c.add("Sfx volume").row();
        c.slider(0, 100, 1, Core.settings.getInt("osu-sfx", 70), v -> Core.settings.put("osu-sfx", (int)v)).row();
        c.add("BG dim").row();
        c.slider(0, 100, 5, Core.settings.getInt("osu-dim", 70), v -> Core.settings.put("osu-dim", (int)v)).row();
        c.add("Music offset (ms): ").row();
        c.field(Core.settings.getInt("osu-offset", 0) + "", t -> {
            try{ Core.settings.put("osu-offset", Integer.parseInt(t.trim())); }catch(Exception ignored){}
        }).width(160f).row();
        c.check("ApproachCircles", OsuData.showApproach(), v -> Core.settings.put("osu-approach", v)).row();
        c.check("Hit lighting", OsuData.showLighting(), v -> Core.settings.put("osu-lighting", v)).row();
        c.check("300/100/50", OsuData.showJudgements(), v -> Core.settings.put("osu-judgements", v)).row();
        c.check("Note Numbers", OsuData.showNumbers(), v -> Core.settings.put("osu-numbers", v)).row();
        c.check("Slider border", OsuData.sliderBorder(), v -> Core.settings.put("osu-borders", v)).row();
        c.add("Cursor size").row();
        c.slider(20, 120, 2, Core.settings.getInt("osu-cursorsize", 50), v -> Core.settings.put("osu-cursorsize", (int)v)).row();
        c.add("Cursor sensivity").row();
        c.slider(10, 200, 5, Core.settings.getInt("osu-sensitivity", 100), v -> Core.settings.put("osu-sensitivity", (int)v)).row();
        c.check("Show break timers", OsuData.showBreaks(), v -> Core.settings.put("osu-breaks", v)).row();

        c.add("Modes").row();
        c.check("No Fail", OsuData.noFail(), v -> Core.settings.put("osu-nofail", v)).row();

        d.buttons.button("Reload skin", () -> { OsuSkin.load(); }).size(220f, 60f);
        d.buttons.button("OK", d::hide).size(160f, 60f);
        d.show();
    }
}