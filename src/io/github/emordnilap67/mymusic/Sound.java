package io.github.emordnilap67.mymusic;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.audiofx.DynamicsProcessing;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The Sound settings and the effects on each player.
 * - EVEN OUT THE VOLUME (on unless turned off): each song is brought to about the same
 *   loudness (Loud.java measures it). A loud song is turned down with the player's own
 *   volume; a quiet one is turned up, with a limiter holding back the peaks.
 * - CROSSFADE (6 s unless changed, 0 = off): songs blend into each other; see PlayerService.
 * - EQUALIZER (off unless turned on): Android's own, with this phone's bands and presets. Its top band sits at 0 dB and
 *   the gain gives that back, so more bass is more bass and never a quieter song.
 * - LOUDER ON BLUETOOTH (0 to 10 dB, 0 = off): on a Bluetooth speaker, earbuds, the car, wired or USB headphones every
 *   song is turned up this much. The phone's own speaker stays as it was. The Sound sheet says which speaker it is
 *   playing through.
 * - HOW IT IS TURNED UP: DynamicsProcessing (Android 9 and newer) - a plain gain, then a limiter that only holds back the
 *   very top. Every step up is louder or, for a song with no room left, the same. Android's LoudnessEnhancer squeezes
 *   everything above about -8 dB seven to one, so a few dB more made most songs quieter; it stays only for a phone
 *   without DynamicsProcessing. Android puts the phone's volume on after it, so every step of the volume counts.
 * Settings live in the player's preferences, so the player uses them with the app closed.
 */
final class Sound {

    private Sound() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("player", Context.MODE_PRIVATE);
    }

    static boolean levelOn(Context c) {
        return prefs(c).getBoolean("level", true);
    }

    /** the crossfade in ms (0 = off) */
    static int xfadeMs(Context c) {
        return Math.max(0, Math.min(12, prefs(c).getInt("xfade", 6))) * 1000;
    }

    /** how many dB louder on Bluetooth and other outside speakers (0 = off) - 10 unless changed */
    static int boostDb(Context c) {
        return Math.max(0, Math.min(10, prefs(c).getInt("boost", 10)));
    }

    /** the music goes out to a Bluetooth / wired / USB device, not the phone's own speaker */
    static boolean outside(Context c) {
        return outDevice(c) != null;
    }

    /** the same, also asking the player where its sound really goes right now */
    static boolean outside(Context c, MediaPlayer m) {
        if (outDevice(c) != null) return true;
        if (m == null || Build.VERSION.SDK_INT < 28) return false;
        try {
            AudioDeviceInfo d = m.getRoutedDevice();
            return d != null && isOut(d.getType());
        } catch (Throwable e) {
            return false;
        }
    }

    /** the outside speaker's name, for the Sound sheet ("" = none) */
    static String outName(Context c) {
        AudioDeviceInfo d = outDevice(c);
        if (d == null) return "";
        CharSequence n = d.getProductName();
        return n == null ? "" : n.toString().trim();
    }

    private static AudioDeviceInfo outDevice(Context c) {
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) if (isOut(d.getType())) return d;
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static boolean isOut(int type) {
        switch (type) {
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
            case AudioDeviceInfo.TYPE_BLE_HEADSET:
            case AudioDeviceInfo.TYPE_BLE_SPEAKER:
            case AudioDeviceInfo.TYPE_BLE_BROADCAST:
            case AudioDeviceInfo.TYPE_HEARING_AID:
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
            case AudioDeviceInfo.TYPE_WIRED_HEADSET:
            case AudioDeviceInfo.TYPE_USB_HEADSET:
            case AudioDeviceInfo.TYPE_USB_DEVICE:
            case AudioDeviceInfo.TYPE_LINE_ANALOG:
            case AudioDeviceInfo.TYPE_LINE_DIGITAL:
            case AudioDeviceInfo.TYPE_AUX_LINE:
            case AudioDeviceInfo.TYPE_DOCK:
                return true;
            default:
                return false;
        }
    }

    /** this phone has DynamicsProcessing and it opens */
    private static Boolean canLift;
    private static boolean lifts(Context c) {
        if (canLift != null) return canLift;
        boolean ok = false;
        if (Build.VERSION.SDK_INT >= 28) {
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
                new Lift(am.generateAudioSessionId()).release();
                ok = true;
            } catch (Throwable ignored) {
            }
        }
        canLift = ok;
        return ok;
    }

    static boolean eqOn(Context c) {
        return prefs(c).getBoolean("eqOn", false);
    }

    /** the equalizer's band levels (millibels), as saved */
    static int[] eqLevels(Context c) {
        String s = prefs(c).getString("eqLv", "");
        if (s.isEmpty()) return new int[0];
        String[] p = s.split(",");
        int[] out = new int[p.length];
        for (int i = 0; i < p.length; i++) {
            try {
                out[i] = Integer.parseInt(p[i].trim());
            } catch (NumberFormatException e) {
                out[i] = 0;
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ the effects on one player

    /** Louder on Bluetooth: turns a song up by so many dB, with a limiter after it for the peaks. (LoudnessEnhancer squeezes
        everything loud together first, so more of it made a loud song quieter.) */
    private static final class Lift {
        private static final float FROM = -6f, HOLD = 10f;
        private final DynamicsProcessing d;
        Lift(int session) {
            DynamicsProcessing.Config.Builder b = new DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, false, 0, false, 0, false, 0, true);
            b.setPreferredFrameDuration(10f);
            b.setLimiterAllChannelsTo(new DynamicsProcessing.Limiter(true, true, 0, 1f, 60f, HOLD, FROM, 0f));
            d = new DynamicsProcessing(0, session, b.build());
        }
        void set(float db) {
            if (db > 0.05f) {
                d.setInputGainAllChannelsTo(db);
                if (!d.getEnabled()) d.setEnabled(true);
            } else if (d.getEnabled()) {
                d.setEnabled(false);
            }
        }
        void release() {
            d.release();
        }
    }
    /** the equalizer and the lift on one player's sound */
    static final class Fx {
        private Equalizer eq;
        private Lift lift;
        private LoudnessEnhancer le;

        private float eqTop;
        static Fx attach(Context c, MediaPlayer m) {
            Fx f = new Fx();
            int s = m.getAudioSessionId();
            if (Build.VERSION.SDK_INT >= 28) {
                try {
                    f.lift = new Lift(s);
                } catch (Throwable ignored) {
                }
            }
            if (f.lift == null) {
            try {
                f.le = new LoudnessEnhancer(s);
            } catch (Throwable ignored) {
                }
            }
            try {
                f.eq = new Equalizer(0, s);
            } catch (Throwable ignored) {
            }
            f.equalize(c);
            return f;
        }

        /** turn the song up this many dB (0 or less = off) */
        float gain(float db, float room) {
            if (lift != null) {
                float g = Math.min(db + eqTop, room + eqTop / 2);
            try {
                    lift.set(g);
                    return g < 0 ? (float) Math.pow(10, g / 20.0) : 1f;
                } catch (Throwable t) {
                    return db < 0 ? (float) Math.pow(10, db / 20.0) : 1f;
                }
            }
            if (le != null) {
                try {
                    boolean on = db >= 8f && room >= 11f;
                    if (on) le.setTargetGain(Math.round(db * 100));
                    le.setEnabled(on);
            } catch (Throwable ignored) {
            }
        }

        /** the equalizer as the settings say */
            return db < 0 ? (float) Math.pow(10, db / 20.0) : 1f;
        }
        void equalize(Context c) {
            eqTop = 0;
            if (eq == null) return;
            try {
                if (!eqOn(c)) {
                    eq.setEnabled(false);
                    return;
                }
                int[] lv = eqLevels(c);
                short n = eq.getNumberOfBands();
                short[] r = eq.getBandLevelRange();
                int top = 0;                                 // on an outside speaker the top band sits at 0 dB
                if (lift != null || outside(c)) for (short b = 0; b < n; b++) top = Math.max(top, Math.min(r[1], b < lv.length ? lv[b] : 0));
                for (short b = 0; b < n; b++) {
                    int v = b < lv.length ? lv[b] : 0;
                    eq.setBandLevel(b, (short) Math.max(r[0], Math.min(r[1], v) - top));
                }
                eq.setEnabled(true);
                if (lift != null) eqTop = top / 100f;
            } catch (Throwable ignored) {
            }
        }

        void release() {
            try {
                if (eq != null) eq.release();
            } catch (Throwable ignored) {
            }
            try {
                if (lift != null) lift.release();
            } catch (Throwable ignored) {
            }
            try {
                if (le != null) le.release();
            } catch (Throwable ignored) {
            }
            eq = null;
            lift = null;
            le = null;
        }
    }

    // ------------------------------------------------------------------ the page's Sound sheet

    /** everything the Sound sheet shows, as JSON */
    static String info(Context c) {
        try {
            JSONObject o = new JSONObject();
            o.put("level", levelOn(c));
            o.put("xfade", xfadeMs(c) / 1000);
            o.put("boost", boostDb(c));
            o.put("outside", outside(c));
            o.put("outName", outName(c));
            o.put("lifts", lifts(c));
            o.put("measured", Loud.count(c));
            o.put("total", Library.get(c).byKey.size());
            JSONObject e = new JSONObject();
            e.put("on", eqOn(c));
            Equalizer q = null;
            try {
                AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
                q = new Equalizer(0, am.generateAudioSessionId());
                short n = q.getNumberOfBands();
                short[] r = q.getBandLevelRange();
                e.put("min", r[0]);
                e.put("max", r[1]);
                int[] saved = eqLevels(c);
                JSONArray hz = new JSONArray(), lv = new JSONArray();
                for (short b = 0; b < n; b++) {
                    hz.put(q.getCenterFreq(b) / 1000);
                    lv.put(b < saved.length ? Math.max(r[0], Math.min(r[1], saved[b])) : 0);
                }
                e.put("hz", hz);
                e.put("lv", lv);
                JSONArray ps = new JSONArray();
                for (short p = 0; p < q.getNumberOfPresets(); p++) {
                    q.usePreset(p);
                    JSONObject one = new JSONObject();
                    one.put("n", q.getPresetName(p));
                    JSONArray pl = new JSONArray();
                    for (short b = 0; b < n; b++) pl.put(q.getBandLevel(b));
                    one.put("lv", pl);
                    ps.put(one);
                }
                e.put("presets", ps);
            } catch (Throwable t) {
                e.put("none", true);                      // this phone has no equalizer for apps
            } finally {
                if (q != null) q.release();
            }
            o.put("eq", e);
            return o.toString();
        } catch (Exception x) {
            return "{}";
        }
    }

    /** a change from the Sound sheet: any of level, xfade, boost, eqOn, eqLv */
    static void set(Context c, String json) {
        try {
            JSONObject o = new JSONObject(json);
            SharedPreferences.Editor ed = prefs(c).edit();
            if (o.has("level")) ed.putBoolean("level", o.getBoolean("level"));
            if (o.has("xfade")) ed.putInt("xfade", Math.max(0, Math.min(12, o.getInt("xfade"))));
            if (o.has("boost")) ed.putInt("boost", Math.max(0, Math.min(10, o.getInt("boost"))));
            if (o.has("eqOn")) ed.putBoolean("eqOn", o.getBoolean("eqOn"));
            if (o.has("eqLv")) {
                JSONArray a = o.getJSONArray("eqLv");
                StringBuilder b = new StringBuilder();
                for (int i = 0; i < a.length(); i++) {
                    if (i > 0) b.append(',');
                    b.append(a.getInt(i));
                }
                ed.putString("eqLv", b.toString());
            }
            ed.apply();
        } catch (Exception ignored) {
        }
    }
}
