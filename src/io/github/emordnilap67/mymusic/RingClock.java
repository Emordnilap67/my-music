package io.github.emordnilap67.mymusic;

import org.json.JSONObject;

final class RingClock {
    static final double TURN = 2 * Math.PI / 52000;
    static final double SHUF = 1e10;
    private static double st = SHUF, sp;
    private static long at = System.currentTimeMillis();
    private static boolean run;
    private static int v;

    private RingClock() { }

    private static void roll() {
        long now = System.currentTimeMillis();
        if (run && now > at) {
            st += now - at;
            sp = (sp + TURN * (now - at)) % (2 * Math.PI);
        }
        at = now;
    }

    static synchronized void playing(boolean p) {
        if (p == run) return;
        roll();
        run = p;
    }

    static synchronized void page(String json) {
        put(json);
    }

    static synchronized void set(String json) {
        if (put(json)) v++;
    }

    static synchronized void follow(JSONObject state) {
        JSONObject r = state.optJSONObject("ring");
        if (r == null) { playing(state.optBoolean("playing")); return; }
        run = state.optBoolean("playing");
        st = r.optDouble("st", st);
        sp = r.optDouble("sp", sp);
        long age = Math.max(0, Math.min(10000, state.optLong("ringNow") - r.optLong("at")));
        at = System.currentTimeMillis() - (run ? age : 0);
    }

    private static boolean put(String json) {
        try {
            JSONObject o = new JSONObject(json);
            double a = o.getDouble("st"), b = o.optDouble("sp", sp);
            if (Double.isNaN(a) || Double.isNaN(b) || a < 0) return false;
            st = a;
            sp = b;
            long t = o.optLong("at"), now = System.currentTimeMillis();
            at = t > now - 10000 && t <= now ? t : now;
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static synchronized String json() {
        roll();
        return "{\"st\":" + Math.round(st) + ",\"sp\":" + Math.round(sp * 10000) / 10000.0 + ",\"at\":" + at + ",\"v\":" + v + ",\"run\":" + run + "}";
    }
}
