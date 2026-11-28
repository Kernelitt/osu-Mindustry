package osu;

import arc.*;
import mindustry.game.EventType.*;
import mindustry.gen.Icon;
import mindustry.mod.Mod;
import osu.ui.OsuSelect;

import static mindustry.Vars.*;

public class OsuMod extends Mod{
    public static OsuSelect select;

    public OsuMod(){
        if(headless) return; // серверу мод не нужен
        Events.on(ClientLoadEvent.class, e -> {
            OsuData.init();
            select = new OsuSelect();
            // официальный API кастомных кнопок главного меню (десктоп + мобильный)
            ui.menufrag.addButton("osu!", Icon.play, () -> select.show());
        });
    }
}