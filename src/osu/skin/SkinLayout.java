package osu.skin;

import arc.Core;
import arc.files.Fi;
import arc.struct.ObjectMap;
import arc.util.serialization.Jval;

/** Состояние элемента HUD (аналог SkinnableInfo/ISerialisableDrawable). */
public class SkinLayout{
    public static class Item{
        public float x, y;          // смещение от якоря, osu-px
        public float scale = 1f;
        public float rotation;
        public int anchor = 0;      // 0..8: сетка 3x3 (лево-верх … право-низ)
        public boolean visible = true;
        public boolean fixedAnchor;
    }

    public static final String[] ELEMENTS = {
        "health", "score", "accuracy", "combo", "grade", "keyoverlay", "progress", "judgements", "hiterror"
    };

    static ObjectMap<String, Item> items = new ObjectMap<>();

    public static Item get(String id){
        Item i = items.get(id);
        if(i == null){ i = new Item(); items.put(id, i); }
        return i;
    }

    static Fi file(){
        String skin = Core.settings.getString("osu-skin", "default");
        return osu.OsuSkin.skinsDir().child(skin).child("layout.json");
    }

    public static void load(){
        items.clear();
        Fi f = file();
        if(!f.exists()) return;
        try{
            Jval root = Jval.read(f.readString());
            for(String id : ELEMENTS){
                Jval v = root.get(id);
                if(v == null) continue;
                Item i = get(id);
                i.x = v.getFloat("x", 0); i.y = v.getFloat("y", 0);
                i.scale = v.getFloat("scale", 1); i.rotation = v.getFloat("rotation", 0);
                i.anchor = v.getInt("anchor", 0);
                i.visible = v.getBool("visible", true);
                i.fixedAnchor = v.getBool("fixedAnchor", false);
            }
        }catch(Throwable ignored){}
    }

    public static void save(){
        Jval root = Jval.newObject();
        for(String id : ELEMENTS){
            Item i = get(id);
            Jval o = Jval.newObject();
            o.put("x", i.x);
            o.put("y", i.y);
            o.put("scale", i.scale);
            o.put("rotation", i.rotation);
            o.put("anchor", i.anchor);
            o.put("visible", i.visible);
            o.put("fixedAnchor", i.fixedAnchor);
            root.add(id, o);
        }
        Fi f = file();
        f.parent().mkdirs();
        f.writeString(root.toString(Jval.Jformat.formatted));
    }

    /** Экранные координаты якоря элемента в HUD-пространстве 640x480. */
    public static float anchorX(int anchor, float hs, float w){
        int col = anchor % 3;
        return col == 0 ? 0 : col == 1 ? w / 2f : w;
    }
    public static float anchorY(int anchor, float hs, float h){
        int row = anchor / 3;
        return row == 0 ? h : row == 1 ? h / 2f : 0;
    }
}