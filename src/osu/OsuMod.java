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
        if(headless) return; 
        Events.on(ClientLoadEvent.class, e -> {
            OsuData.init();
            select = new OsuSelect();
            ui.menufrag.addButton("osu!", Icon.play, () -> select.open());
        });
    }
}