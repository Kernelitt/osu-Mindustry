package osu.ui;

import arc.*;
import arc.audio.Music;
import arc.files.Fi;
import arc.graphics.Color;
import arc.graphics.Texture;
import arc.graphics.Texture.TextureFilter;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.TextureRegion;
import arc.input.KeyCode;
import arc.math.Mathf;
import arc.scene.event.InputEvent;
import arc.scene.event.InputListener;
import arc.scene.event.Touchable;
import arc.scene.style.Drawable;
import arc.scene.ui.Button;
import arc.scene.ui.ScrollPane;
import arc.scene.ui.TextField;
import arc.scene.ui.layout.Table;
import arc.struct.Seq;
import arc.util.Log;
import mindustry.gen.Icon;
import mindustry.gen.Tex;
import mindustry.graphics.Pal;
import mindustry.ui.Styles;
import mindustry.ui.FileChooser;
import mindustry.ui.dialogs.BaseDialog;
import osu.OsuData;
import osu.OsuSkin;
import osu.beatmap.OsuBeatmap;
import osu.game.OsuPlay;

import java.io.*;
import java.util.zip.*;

import static mindustry.Vars.*;

/**
 * Полноэкранная сцена выбора карт в стиле osu!lazer.
 */
public class OsuSelect extends Table{
    Seq<OsuBeatmap> maps = new Seq<>();
    Seq<Fi> visibleSets = new Seq<>();
    String filter = "";
    Fi selectedSet;
    int selectedDiffIdx = 0;

    Table carousel, diffPanel, topBar, bottomBar, previewPanel;
    ScrollPane carouselPane, diffPane;

    // Фон выбранной карты
    Texture bgTexture;
    TextureRegion bgReg;
    String currentBgPath = "";

    // Музыкальное превью
    Music previewMusic;
    String currentPreview = "";

    // Анимации
    float panelFade = 0;
    float bgFade = 0;

    boolean opened = false;

    public OsuSelect(){
        setFillParent(true);
        touchable = Touchable.enabled;

        buildUI();
        OsuSkin.load();
        addListener(new InputListener(){
            @Override public boolean keyDown(InputEvent e, KeyCode k){
                if(k == KeyCode.escape){ close(); return true; }
                return false;
            }
        });
    }

static String defaultOsuPath(){
    if(arc.util.OS.isWindows){
        String app = System.getenv("LOCALAPPDATA");
        return app == null ? "" : app + "/osu!";
    }
    if(arc.util.OS.isMac) return "/Applications/osu!.app/Contents/Resources";
    return System.getProperty("user.home") + "/.local/share/osu";
}

    void scanOsuFolder(){
        BaseDialog d = new BaseDialog("Import from osu!stable");
        d.cont.add("osu!stable directory").row();
        TextField path = d.cont.field(Core.settings.getString("osu-path", defaultOsuPath()), t -> {}).width(520f).get();
        d.cont.row();
        d.buttons.button("Scan", () -> {
            String p = path.getText();
            Core.settings.put("osu-path", p);
            d.hide();
            ui.loadAnd(() -> doScan(p));
        }).size(200f, 60f);
        d.buttons.button("Cancel", d::hide).size(160f, 60f);
        d.show();
    }

    void doScan(String root){
        Fi osu = Core.files.absolute(root);
        if(!osu.exists()){ ui.showErrorMessage("Папка не найдена: " + root); return; }
        int sets = 0, skins = 0;
        Fi songs = osu.child("Songs");
        if(songs.exists()){
            for(Fi set : songs.list()){
                if(!set.isDirectory()) continue;
                Fi dest = OsuData.beatmaps.child(set.name());
                if(dest.exists()) continue;
                dest.mkdirs();
                for(Fi f : set.list()){
                    if(f.isDirectory()) continue;
                    String e = f.extension().toLowerCase();
                    if(e.equals("osu") || e.equals("osb") || e.equals("mp3") || e.equals("ogg") || e.equals("wav")
                        || e.equals("png") || e.equals("jpg") || e.equals("jpeg")){
                        try{ f.copyTo(dest.child(f.name())); }catch(Throwable ignored){}
                    }
                }
                sets++;
            }
        }
        Fi sk = osu.child("Skins");
        if(sk.exists()){
            for(Fi skin : sk.list()){
                if(!skin.isDirectory()) continue;
                Fi dest = OsuSkin.skinsDir().child(skin.name());
                if(dest.exists()) continue;
                dest.mkdirs();
                for(Fi f : skin.list()){
                    if(f.isDirectory()) continue;
                    String e = f.extension().toLowerCase();
                    if(e.equals("png") || e.equals("wav") || e.equals("mp3") || e.equals("ogg") || e.equals("ini")){
                        try{ f.copyTo(dest.child(f.name())); }catch(Throwable ignored){}
                    }
                }
                skins++;
            }
        }
        OsuSkin.getAvailableSkins();
        scan();
        rebuild();
        ui.showInfo("Imported: " + sets + " maps, " + skins + " skins");
    }

    void buildUI(){
        // ============== TOP BAR ==============
        topBar = new Table();
        topBar.background(Tex.pane);

        topBar.table(search -> {
            search.image(Icon.zoomSmall).padRight(8f);
            TextField field = new TextField("", Styles.defaultField);
            field.setMessageText("Search beatmaps...");
            field.changed(() -> {
                filter = field.getText().toLowerCase();
                rebuild();
            });
            search.add(field).width(400f).height(45f);
        }).padLeft(20f);

        //topBar.button("Skin editor", () -> {
        //    close();
        //    new osu.ui.OsuSkinEditor(this::open).open();
        //}).size(160f, 45f).padRight(8f);

        topBar.button("Scan osu!", Icon.folder, this::scanOsuFolder).size(160f, 45f).padRight(8f);

        topBar.button("Import .osz", Icon.download, () ->
            FileChooser.open("osz").title("Import beatmap").submit(this::importOsz)
        ).size(160f, 45f).padRight(8f);

        topBar.button("Import .osk", Icon.download, () ->
            FileChooser.open("osk").title("Import skin").submit(this::importSkin)
        ).size(160f, 45f).padRight(8f);

        topBar.button(Icon.settings, this::settings).size(45f, 45f).padRight(20f);

        add(topBar).growX().height(65f).row();

        // ============== MAIN AREA ==============
        table(main -> {
            // LEFT: Carousel
            main.table(left -> {
                left.background(Tex.pane);
                carousel = new Table();
                carousel.left().top();
                carouselPane = new ScrollPane(carousel, Styles.smallPane);
                carouselPane.setFadeScrollBars(false);
                left.add(carouselPane).grow().pad(6f);
            }).width(500f).growY();

            // MIDDLE: Difficulties
            main.table(mid -> {
                mid.background(Tex.paneSolid);
                diffPanel = new Table();
                diffPanel.left().top();
                diffPane = new ScrollPane(diffPanel, Styles.smallPane);
                diffPane.setFadeScrollBars(false);
                mid.add(diffPane).grow().pad(6f);
            }).width(420f).growY().padLeft(4f);

            // RIGHT: Preview
            previewPanel = new Table();
            previewPanel.background(Tex.paneSolid);
            previewPanel.touchable = Touchable.enabled;
            main.add(previewPanel).width(540f).growY().padLeft(4f).padRight(6f);
        }).grow().row();

        // ============== BOTTOM BAR ==============
        bottomBar = new Table();
        bottomBar.background(Tex.pane);
        bottomBar.left();

        bottomBar.button("Back", Icon.left, this::close).size(140f, 50f).padLeft(20f);
        bottomBar.add().growX();
        bottomBar.label(() -> "[gray]" + maps.size + " beatmaps").padRight(20f);

        add(bottomBar).growX().height(60f);
    }

    public void open(){
        if(opened) return;
        opened = true;

        scan();
        rebuild();

        ui.menuGroup.touchable = Touchable.disabled;
        Core.scene.add(this);
        Core.scene.setKeyboardFocus(this);
        panelFade = 0;
    }

    public void close(){
        if(!opened) return;
        opened = false;

        stopPreview();
        disposeBg();

        ui.menuGroup.touchable = Touchable.childrenOnly;
        Core.scene.setKeyboardFocus(null);
        remove();
    }

    @Override
    public void act(float delta){
        super.act(delta);
        panelFade = Mathf.lerp(panelFade, 1f, Math.min(1f, delta * 8f));
        // Плавное появление фона карты
        float targetBg = bgReg != null ? 1f : 0f;
        bgFade = Mathf.lerp(bgFade, targetBg, Math.min(1f, delta * 4f));
    }

    @Override
    public void draw(){
        float w = Core.graphics.getWidth(), h = Core.graphics.getHeight();

        // СЛОЙ 1: сплошной тёмный фон (полностью непрозрачный)
        Draw.color(0.06f, 0.06f, 0.09f, panelFade);
        Fill.rect(w / 2f, h / 2f, w, h);

        // СЛОЙ 2: фон выбранной карты
        if(bgReg != null && bgFade > 0.01f){
            float cover = Math.max(w / bgReg.width, h / bgReg.height);
            Draw.color(1, 1, 1, bgFade * 0.4f * panelFade);
            Draw.rect(bgReg, w / 2f, h / 2f, bgReg.width * cover, bgReg.height * cover);

            // Затемнение поверх фона, чтобы UI был читаемым
            Draw.color(0, 0, 0, 0.5f * panelFade);
            Fill.rect(w / 2f, h / 2f, w, h);
        }

        Draw.color(1, 1, 1, panelFade);
        Draw.reset();
        super.draw();
    }

    void scan(){
        maps.clear();
        for(Fi set : OsuData.beatmaps.list()){
            if(!set.isDirectory()) continue;
            for(Fi f : set.list()){
                if(!f.extEquals("osu")) continue;
                try{
                    // Проверяем кэш звёзд
                    Fi cache = f.sibling(f.nameWithoutExtension() + ".stars");
                    OsuBeatmap b = OsuBeatmap.parse(f, true);
                    if(b.mode == 0){
                        if(cache.exists()){
                            try{
                                b.starRating = Float.parseFloat(cache.readString().trim());
                            }catch(Exception e){
                                b.calculateStarRating();
                                cache.writeString(b.starRating + "");
                            }
                        }else{
                            cache.writeString(b.starRating + "");
                        }
                        maps.add(b);
                    }
                }catch(Throwable e){
                    Log.warn("osu: unsupported gamemode @", f);
                }
            }
        }
    }

    void rebuild(){
        carousel.clearChildren();
        visibleSets.clear();

        for(OsuBeatmap b : maps){
            String s = (b.artist + " " + b.title + " " + b.creator).toLowerCase();
            if(!filter.isEmpty() && !s.contains(filter)) continue;
            if(!visibleSets.contains(b.dir)) visibleSets.add(b.dir);
        }

        for(Fi set : visibleSets){
            OsuBeatmap first = maps.find(b -> b.dir.equals(set));
            if(first == null) continue;

            final boolean selected = set.equals(selectedSet);

            carousel.button(t -> {
                t.left();
                t.table(info -> {
                    info.left();
                    info.add("[white]" + escape(first.title)).left().row();
                    info.add("[lightgray]" + escape(first.artist)).left().padTop(2f).row();
                    info.add("[gray]mapped by " + escape(first.creator)).left().padTop(2f);
                }).pad(12f).left().growX();
            }, Styles.flatTogglet, () -> {
                selectedSet = set;
                selectedDiffIdx = 0;
                showDiffs();
                showPreview();
                rebuild();
            }).checked(b -> selected).width(480f).minHeight(80f).left().padBottom(2f).row();
        }

        if(selectedSet == null && visibleSets.any()){
            selectedSet = visibleSets.first();
            showDiffs();
            showPreview();
        }
    }

    static String escape(String s){
        return s == null ? "" : s.replace("[", "[[");
    }

    void showDiffs(){
        diffPanel.clearChildren();
        if(selectedSet == null) return;

        Seq<OsuBeatmap> diffs = getSortedDiffs();
        if(diffs.isEmpty()) return;

        OsuBeatmap first = diffs.first();
        diffPanel.table(header -> {
            header.left();
            header.add("[accent]" + escape(first.title)).left().row();
            header.add("[lightgray]" + escape(first.artist)).left().padTop(4f).row();
            header.add("[gray]" + escape(first.creator)).left();
        }).pad(12f).left().growX().row();

        diffPanel.image(Tex.whiteui).color(Pal.accent).height(2f).growX().row();

        for(int i = 0; i < diffs.size; i++){
            OsuBeatmap b = diffs.get(i);
            final boolean sel = i == selectedDiffIdx;
            final int diffIdx = i;
            final Color starColor = getStarColor(b.starRating);

            diffPanel.button(t -> {
                t.left();
                t.table(info -> {
                    info.left();
                    info.add(String.format("[#%s]\u2605 %.2f[] ", starColor.toString().substring(0, 6), b.starRating))
                        .left().row();
                    info.add((sel ? "[accent]" : "[white]") + escape(b.diffName)).left().padTop(2f).row();
                    info.add(String.format("[gray]CS%.1f  AR%.1f  OD%.1f  HP%.1f", b.cs, b.ar, b.od, b.hp))
                        .left().padTop(4f).row();
                    info.add(String.format("[gray]Aim %.2f  Speed %.2f", b.aimDifficulty, b.speedDifficulty))
                        .left().padTop(2f);
                }).pad(12f).left().growX();
            }, Styles.flatTogglet, () -> {
                selectedDiffIdx = diffIdx;
                showDiffs();
                showPreview();
                play(diffs.get(diffIdx).file);
            }).checked(btn -> sel).width(400f).minHeight(100f).left().padBottom(2f).row();
        }
    }

    Seq<OsuBeatmap> getSortedDiffs(){
        Seq<OsuBeatmap> diffs = new Seq<>();
        for(OsuBeatmap b : maps){
            if(b.dir.equals(selectedSet)) diffs.add(b);
        }
        diffs.sort((a, b) -> Float.compare(a.starRating, b.starRating));
        return diffs;
    }

    void showPreview(){
        previewPanel.clearChildren();
        if(selectedSet == null) return;

        Seq<OsuBeatmap> diffs = getSortedDiffs();
        if(diffs.isEmpty()) return;

        final OsuBeatmap previewMap = diffs.get(Math.min(selectedDiffIdx, diffs.size - 1));

        loadBg(previewMap);

        previewPanel.table(info -> {
            info.left().top();
            // Миниатюра фона
            if(bgReg != null){
                info.image(bgReg).scaling(arc.util.Scaling.fit).size(240f, 135f).pad(16f).row();
            }
            info.add("[white]" + escape(previewMap.title)).left().padLeft(16f).row();
            info.add("[lightgray]" + escape(previewMap.artist)).left().padTop(4f).padLeft(16f).row();
            info.add("[gray]Length: " + formatTime(previewMap) + "   BPM: " + (int)getBPM(previewMap))
                .left().padTop(4f).padLeft(16f).row();
            info.add("[gray]Creator: " + escape(previewMap.creator))
                .left().padTop(4f).padLeft(16f).row();
            info.add(String.format("[gray]Objects: %d   Max combo: ~%d",
                previewMap.objects.size, previewMap.objects.size))
                .left().padTop(4f).padLeft(16f);
        }).pad(8f).left().top().growX().row();

        previewPanel.add().growY().row();

        previewPanel.button("[accent]\u25B6  PLAY", Styles.flatt, () -> {
            play(previewMap.file);
        }).width(320f).height(70f).pad(16f);

        startPreview(previewMap);
    }

    void loadBg(OsuBeatmap b){
        String path = b.bgName.isEmpty() ? "" : b.dir.child(b.bgName).path();
        if(path.equals(currentBgPath)) return;

        disposeBg();
        if(b.bgName.isEmpty()) return;

        try{
            Fi bgFile = b.dir.child(b.bgName);
            if(bgFile.exists()){
                bgTexture = new Texture(bgFile);
                bgTexture.setFilter(TextureFilter.linear, TextureFilter.linear);
                bgReg = new TextureRegion(bgTexture);
                currentBgPath = path;
                bgFade = 0; // плавно появится в act()
            }
        }catch(Exception e){
            Log.warn("Failed to load background: @", e.getMessage());
        }
    }

    void disposeBg(){
        if(bgTexture != null){
            try{ bgTexture.dispose(); }catch(Throwable ignored){}
            bgTexture = null;
            bgReg = null;
            currentBgPath = "";
            bgFade = 0;
        }
    }

    void startPreview(OsuBeatmap b){
        if(b.audioName.isEmpty()) return;

        String audioPath = b.dir.child(b.audioName).path();
        if(audioPath.equals(currentPreview)) return;

        stopPreview();

        try{
            previewMusic = Core.audio.newMusic(b.dir.child(b.audioName));
            previewMusic.setVolume(OsuData.musicVol() * 0.4f);
            previewMusic.setLooping(true);
            previewMusic.play();
            currentPreview = audioPath;
        }catch(Exception e){
            Log.warn("Failed to play preview: @", e.getMessage());
        }
    }

    void stopPreview(){
        if(previewMusic != null){
            try{ previewMusic.stop(); previewMusic.dispose(); }catch(Throwable ignored){}
            previewMusic = null;
            currentPreview = "";
        }
    }

    String formatTime(OsuBeatmap b){
        if(b.objects.isEmpty()) return "?:??";
        float secs = b.objects.peek().end() / 1000f;
        int m = (int)(secs / 60);
        int s = (int)(secs % 60);
        return m + ":" + (s < 10 ? "0" : "") + s;
    }

    float getBPM(OsuBeatmap b){
        if(b.timing.isEmpty()) return 0;
        for(OsuBeatmap.Timing t : b.timing){
            if(t.red && t.beatLen > 0) return 60000f / t.beatLen;
        }
        return 0;
    }

    Color getStarColor(float stars){
        if(stars < 2) return Color.valueOf("88b300");
        if(stars < 3) return Color.valueOf("66ccff");
        if(stars < 4) return Color.valueOf("ffcc22");
        if(stars < 5) return Color.valueOf("ff66aa");
        if(stars < 6) return Color.valueOf("c4561e");
        if(stars < 7) return Color.valueOf("993366");
        return Color.valueOf("555555");
    }

    public void play(Fi file){
        try{
            stopPreview();
            disposeBg();
            OsuBeatmap full = OsuBeatmap.parse(file, false);
            if(full.objects.isEmpty()) throw new Exception("Empty map!");
            close();
            new OsuPlay(full).start();
        }catch(Throwable e){
            Log.err(e);
            ui.showException("Error loading map", e);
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
                        if(e.isDirectory() || name.contains("..")) continue;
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
                ui.showException("Import error", e);
            }
        });
    }

    void importSkin(Fi file){
        ui.loadAnd(() -> {
            try{
                String skinName = file.nameWithoutExtension().replaceAll("[\\\\/:*?\"<>|]", "_");
                Fi dest = OsuSkin.skinsDir().child(skinName);
                dest.mkdirs();
                try(ZipInputStream zip = new ZipInputStream(new BufferedInputStream(file.read()))){
                    ZipEntry e;
                    byte[] buf = new byte[8192];
                    while((e = zip.getNextEntry()) != null){
                        String name = e.getName().replace('\\', '/');
                        if(e.isDirectory() || name.contains("..")) continue;
                        String base = name.substring(name.lastIndexOf('/') + 1);
                        String low = base.toLowerCase();
                        if(!(low.endsWith(".png") || low.endsWith(".wav") || low.endsWith(".mp3") || low.endsWith(".ogg")))
                            continue;
                        try(OutputStream os = dest.child(base).write(false)){
                            int n;
                            while((n = zip.read(buf)) > 0) os.write(buf, 0, n);
                        }
                    }
                }
                OsuSkin.getAvailableSkins();
            }catch(Exception e){
                ui.showException("Skin import error", e);
            }
        });
    }

    // ============== НАСТРОЙКИ: ScrollPane + сетка скинов ==============
    void settings(){
        BaseDialog d = new BaseDialog("osu! settings");

        Table content = new Table();
        content.left().top();

        // --- Скины: сетка 3 колонки внутри ScrollPane ---
        content.add("[accent]Skins").left().row();
        Seq<String> skins = OsuSkin.getAvailableSkins();
        final String currentSkin = Core.settings.getString("osu-skin", "default");

        Table skinGrid = new Table();
        skinGrid.left().top();
        int col = 0;
        for(String skin : skins){
            final String sk = skin;
            skinGrid.button(skin, Styles.flatTogglet, () -> {
                Core.settings.put("osu-skin", sk);
                OsuSkin.loadSkin(sk);
                d.hide();
                settings();
            }).size(170f, 48f).checked(b -> sk.equals(currentSkin)).pad(3f);
            col++;
            if(col % 3 == 0) skinGrid.row();
        }
        if(col % 3 != 0) skinGrid.row();

        // ScrollPane для скинов с фиксированной высотой (макс. 3 ряда видимых)
        ScrollPane skinPane = new ScrollPane(skinGrid, Styles.smallPane);
        skinPane.setFadeScrollBars(false);
        content.add(skinPane).height(Math.min(skins.size / 3 + 1, 3) * 54f).growX().padTop(6f).row();

        content.add().height(16f).row();

        // --- Аудио ---
        content.add("[accent]Audio").left().row();
        content.add("Music volume").left().row();
        content.slider(0, 100, 1, Core.settings.getInt("osu-music", 80),
            v -> Core.settings.put("osu-music", (int)v)).width(340f).left().row();

        content.add("SFX volume").left().row();
        content.slider(0, 100, 1, Core.settings.getInt("osu-sfx", 70),
            v -> Core.settings.put("osu-sfx", (int)v)).width(340f).left().row();

        content.add("Background dim").left().row();
        content.slider(0, 100, 5, Core.settings.getInt("osu-dim", 70),
            v -> Core.settings.put("osu-dim", (int)v)).width(340f).left().row();

        content.add("Music offset (ms)").left().row();
        content.field(Core.settings.getInt("osu-offset", 0) + "", t -> {
            try{ Core.settings.put("osu-offset", Integer.parseInt(t.trim())); }catch(Exception ignored){}
        }).width(160f).left().row();

        content.add().height(16f).row();

        // --- Геймплей ---
        content.add("[accent]Gameplay").left().row();
        content.check("Approach circles", OsuData.showApproach(), v -> Core.settings.put("osu-approach", v)).left().row();
        content.check("Hit lighting", OsuData.showLighting(), v -> Core.settings.put("osu-lighting", v)).left().row();
        content.check("Judgements", OsuData.showJudgements(), v -> Core.settings.put("osu-judgements", v)).left().row();
        content.check("Note numbers", OsuData.showNumbers(), v -> Core.settings.put("osu-numbers", v)).left().row();
        content.check("Slider border", OsuData.sliderBorder(), v -> Core.settings.put("osu-borders", v)).left().row();
        content.check("Break timers", OsuData.showBreaks(), v -> Core.settings.put("osu-breaks", v)).left().row();
        content.check("No Fail", OsuData.noFail(), v -> Core.settings.put("osu-nofail", v)).left().row();

        content.add().height(16f).row();

        // --- Курсор ---
        content.add("[accent]Cursor").left().row();
        content.add("Cursor size").left().row();
        content.slider(20, 120, 2, Core.settings.getInt("osu-cursorsize", 50),
            v -> Core.settings.put("osu-cursorsize", (int)v)).width(340f).left().row();

        content.add("Cursor sensitivity").left().row();
        content.slider(10, 200, 5, Core.settings.getInt("osu-sensitivity", 100),
            v -> Core.settings.put("osu-sensitivity", (int)v)).width(340f).left().row();

        content.add().height(16f).row();

        content.button("Reload skin", () -> OsuSkin.load()).size(300f, 48f).left().padTop(8f).row();

        // Оборачиваем ВСЁ содержимое в ScrollPane — меню больше не переполнится
        ScrollPane pane = new ScrollPane(content, Styles.smallPane);
        pane.setFadeScrollBars(false);
        d.cont.add(pane).width(560f).height(Math.min(Core.graphics.getHeight() * 0.7f, 600f)).row();

        d.buttons.button("OK", d::hide).size(160f, 60f);
        d.show();
    }
}