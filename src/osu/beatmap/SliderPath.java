package osu.beatmap;

import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.struct.Seq;

public class SliderPath{
    public Vec2[] pts;
    public float[] cum;
    public float length;

    public SliderPath(Seq<Vec2> anchors, char type, float expected){
        if(anchors.size == 0) anchors.add(new Vec2());
        Seq<Vec2> raw = new Seq<>();
        if(type == 'L'){
            for(Vec2 a : anchors) raw.add(a.cpy());
        }else if(type == 'C'){
            catmull(anchors, raw);
        }else if(type == 'P' && anchors.size == 3 && perfect(anchors, raw)){
            // готово
        }else{
            bezier(anchors, raw);
        }
        // защита: вырожденная/NaN кривая -> видимая прямая от старта
        if(raw.size < 2 || !finite(raw)){
            raw.clear();
            Vec2 start = anchors.first().cpy();
            Vec2 dir = anchors.size > 1 ? anchors.get(1).cpy().sub(start) : new Vec2(1, 0);
            if(dir.len() < 0.001f) dir.set(1, 0);
            raw.add(start);
            raw.add(start.cpy().add(dir.nor().scl(Math.max(expected, 1f))));
        }
        fit(raw, expected);
        resample(raw, 1.5f);
        pts = raw.toArray(Vec2.class);
        cum = new float[pts.length];
        for(int i = 1; i < pts.length; i++) cum[i] = cum[i - 1] + pts[i].dst(pts[i - 1]);
        length = cum[cum.length - 1];
    }

    public Vec2 at(float dist){
        dist = Mathf.clamp(dist, 0, length);
        int lo = 0, hi = cum.length - 1;
        while(lo < hi - 1){
            int mid = (lo + hi) >>> 1;
            if(cum[mid] <= dist) lo = mid; else hi = mid;
        }
        float seg = cum[hi] - cum[lo];
        float t = seg < 0.0001f ? 0 : (dist - cum[lo]) / seg;
        return new Vec2(pts[lo]).lerp(pts[hi], t);
    }

    static boolean finite(Seq<Vec2> p){
        for(Vec2 v : p) if(Float.isNaN(v.x) || Float.isNaN(v.y) || Float.isInfinite(v.x) || Float.isInfinite(v.y)) return false;
        return true;
    }

    void fit(Seq<Vec2> p, float expected){
        if(p.size < 2) p.add(p.peek().cpy().add(Math.max(expected, 1), 0));
        float total = 0;
        for(int i = 1; i < p.size; i++) total += p.get(i).dst(p.get(i - 1));
        if(total < expected - 0.01f){
            Vec2 last = p.get(p.size - 1), prev = p.get(p.size - 2);
            Vec2 dir = last.cpy().sub(prev);
            if(dir.len() < 0.0001f) dir.set(1, 0);
            p.add(last.cpy().add(dir.nor().scl(expected - total)));
        }else if(total > expected){
            float acc = 0;
            for(int i = 1; i < p.size; i++){
                float d = p.get(i).dst(p.get(i - 1));
                if(d > 0 && acc + d >= expected){
                    Vec2 cut = p.get(i - 1).cpy().lerp(p.get(i), (expected - acc) / d);
                    p.truncate(i);
                    p.add(cut);
                    break;
                }
                acc += d;
            }
        }
    }

    void resample(Seq<Vec2> p, float step){
        if(p.size < 2) return;
        float[] c = new float[p.size];
        for(int i = 1; i < p.size; i++) c[i] = c[i - 1] + p.get(i).dst(p.get(i - 1));
        float total = c[c.length - 1];
        if(total <= 0) return;
        Seq<Vec2> out = new Seq<>();
        out.add(p.first().cpy());
        int seg = 1;
        for(float d = step; d < total - 0.01f; d += step){
            while(seg < c.length - 1 && c[seg] < d) seg++;
            float t = (d - c[seg - 1]) / Math.max(c[seg] - c[seg - 1], 0.0001f);
            out.add(p.get(seg - 1).cpy().lerp(p.get(seg), t));
        }
        out.add(p.peek().cpy());
        p.clear();
        for(Vec2 v : out) p.add(v);
    }

    void bezier(Seq<Vec2> a, Seq<Vec2> out){
        Seq<Vec2> seg = new Seq<>();
        seg.add(a.get(0));
        for(int i = 1; i < a.size; i++){
            if(a.get(i).epsilonEquals(a.get(i - 1), 0.01f)){
                sampleBezier(seg, out);
                seg.clear();
            }
            seg.add(a.get(i));
        }
        sampleBezier(seg, out);
        if(out.size == 0) out.add(a.get(0).cpy());
    }

    void sampleBezier(Seq<Vec2> c, Seq<Vec2> out){
        if(c.size == 1){ addDistinct(out, c.get(0)); return; }
        int steps = Math.max(16, c.size * 8);
        Vec2[] tmp = c.toArray(Vec2.class);
        for(int s = 0; s <= steps; s++){
            float t = s / (float)steps;
            Vec2[] w = new Vec2[tmp.length];
            for(int i = 0; i < tmp.length; i++) w[i] = tmp[i].cpy();
            for(int k = w.length - 1; k > 0; k--)
                for(int i = 0; i < k; i++) w[i].lerp(w[i + 1], t);
            addDistinct(out, w[0]);
        }
    }

    void catmull(Seq<Vec2> a, Seq<Vec2> out){
        int n = a.size;
        for(int i = 0; i < n - 1; i++){
            Vec2 p0 = a.get(Math.max(i - 1, 0)), p1 = a.get(i), p2 = a.get(i + 1), p3 = a.get(Math.min(i + 2, n - 1));
            float t0 = 0,
                t1 = t0 + (float)Math.sqrt(Math.max(p0.dst(p1), 0.001)),
                t2 = t1 + (float)Math.sqrt(Math.max(p1.dst(p2), 0.001)),
                t3 = t2 + (float)Math.sqrt(Math.max(p2.dst(p3), 0.001));
            for(int s = 0; s < 16; s++){
                float t = Mathf.lerp(t1, t2, s / 16f);
                Vec2 a1 = p0.cpy().scl((t1 - t) / (t1 - t0)).add(p1.cpy().scl((t - t0) / (t1 - t0)));
                Vec2 a2 = p1.cpy().scl((t2 - t) / (t2 - t1)).add(p2.cpy().scl((t - t1) / (t2 - t1)));
                Vec2 a3 = p2.cpy().scl((t3 - t) / (t3 - t2)).add(p3.cpy().scl((t - t2) / (t3 - t2)));
                Vec2 b1 = a1.cpy().scl((t2 - t) / (t2 - t0)).add(a2.cpy().scl((t - t0) / (t2 - t0)));
                Vec2 b2 = a2.cpy().scl((t3 - t) / (t3 - t1)).add(a3.cpy().scl((t - t1) / (t3 - t1)));
                addDistinct(out, b1.scl((t2 - t) / (t2 - t1)).add(b2.scl((t - t1) / (t2 - t1))));
            }
        }
        addDistinct(out, a.peek());
    }

    boolean perfect(Seq<Vec2> a, Seq<Vec2> out){
        Vec2 p1 = a.get(0), p2 = a.get(1), p3 = a.get(2);
        double d = 2 * (p1.x * (p2.y - p3.y) + p2.x * (p3.y - p1.y) + p3.x * (p1.y - p2.y));
        if(Math.abs(d) < 1e-6) return false;
        double s1 = p1.x * p1.x + p1.y * p1.y, s2 = p2.x * p2.x + p2.y * p2.y, s3 = p3.x * p3.x + p3.y * p3.y;
        double cx = (s1 * (p2.y - p3.y) + s2 * (p3.y - p1.y) + s3 * (p1.y - p2.y)) / d;
        double cy = (s1 * (p3.x - p2.x) + s2 * (p1.x - p3.x) + s3 * (p2.x - p1.x)) / d;
        double r = Math.hypot(p1.x - cx, p1.y - cy);
        if(r > 30000) return false;
        double a1 = Math.atan2(p1.y - cy, p1.x - cx), a2 = Math.atan2(p2.y - cy, p2.x - cx), a3 = Math.atan2(p3.y - cy, p3.x - cx);
        double tau = Math.PI * 2;
        double pos = norm(a2 - a1, 1) + norm(a3 - a2, 1);
        double neg = norm(a2 - a1, -1) + norm(a3 - a2, -1);
        double sweep = Math.abs(pos) <= tau + 1e-6 ? pos : neg;
        int steps = Math.max(16, (int)(Math.abs(sweep) * r / 2));
        for(int s = 0; s <= steps; s++){
            double ang = a1 + sweep * s / steps;
            addDistinct(out, new Vec2((float)(cx + Math.cos(ang) * r), (float)(cy + Math.sin(ang) * r)));
        }
        return true;
    }

    static float norm(double d, double dir){
        d %= Math.PI * 2;
        if(dir > 0){ if(d < 0) d += Math.PI * 2; }
        else{ if(d > 0) d -= Math.PI * 2; }
        return (float)d;
    }

    static void addDistinct(Seq<Vec2> out, Vec2 v){
        if(out.size == 0 || out.peek().dst(v) > 0.05f) out.add(v.cpy());
    }
}