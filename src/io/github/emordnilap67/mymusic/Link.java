package io.github.emordnilap67.mymusic;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * EACH DEVICE ITS OWN DOOR. The app's line stays open in the background (a quiet
 * notification shows it), so a song started on the other device shows here at once - widget and lock screen too, with
 * the app closed - and the two catch up every 15 minutes: first the changes, then the small files, then the new songs.
 * Starts again after a restart and after an update. Off = the switch in the Play on sheet.
 */
public final class Link extends Service {
    static final String CH = "link";
    static final int NID = 68;
    private static final AtomicBoolean busy = new AtomicBoolean();
    private static volatile Link instance;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            look(Link.this);
            h.postDelayed(this, 15 * 60000L);
        }
    };

    static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("link", Context.MODE_PRIVATE);
    }

    static boolean on(Context c) {
        return prefs(c).getBoolean("bg", true);
    }

    // the one way in when the two meet: the changes first, then the small files, then the new songs
    static void look(Context c) {
        final Context a = c.getApplicationContext();
        Connect.start(a);
        Away.start(a);
        start(a);
        if (!busy.compareAndSet(false, true)) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean ok = true;
                try {
                    Uri tree = Importer.tree(a);
                    for (Connect.Peer p : new ArrayList<>(Connect.seen.values())) {
                        Away.pair(a, p);
                        if (tree != null && !Changes.fromPeer(a, tree, p)) ok = false;
                    }
                } catch (Exception e) {
                    ok = false;
                } finally {
                    busy.set(false);
                }
                SameOnBoth.look(a);
                if (ok) NewSongs.look(a);
            }
        }).start();
    }

    // the background link on (if switched on)
    static void start(Context c) {
        if (!on(c) || instance != null) return;
        try {
            c.startForegroundService(new Intent(c, Link.class));
        } catch (Exception ignored) {
        }
    }

    static void setBg(Context c, boolean on) {
        prefs(c).edit().putBoolean("bg", on).apply();
        Link l = instance;
        if (on) start(c.getApplicationContext());
        else if (l != null) l.stopSelf();
    }

    // Connect: this device follows the other one now - with the app closed, the player comes up for the widget and lock screen
    static void remoteOn() {
        Link l = instance;
        if (l == null || PlayerService.instance != null) return;
        try {
            l.startService(new Intent(l, PlayerService.class));
        } catch (Exception ignored) {
        }
    }

    // the Play on sheet: the switch, and the away-from-home box
    static String info(Context c) {
        SharedPreferences sp = prefs(c);
        JSONArray paired = new JSONArray();
        for (Connect.Peer p : Connect.seen.values()) if (sp.getString("key-" + p.id, null) != null) paired.put(p.name);
        try {
            return new JSONObject().put("bg", on(c)).put("running", instance != null).put("home", sp.getString("home", ""))
                    .put("out", Away.outPort()).put("ip", Away.lanIp()).put("me", Connect.myName).put("paired", paired).toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    // a change made here - the other device reads this list now, not in 15 minutes
    static void nudge() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                for (Connect.Peer p : new ArrayList<>(Connect.seen.values())) Connect.call(p, "GET", "/linknudge", null, 4000);
            }
        }).start();
    }
    // the other device asks: /linkchanges = this device's changes, /linkpair = the away-from-home key
    static String answer(Context c, String path) {
        if (path.startsWith("/linklog")) return LinkLog.all();
        if (path.startsWith("/linkchanges")) return Changes.mine(c);
        if (path.startsWith("/linkpair")) return Away.paired(c, query(path));
        if (path.startsWith("/linknudge")) { look(c); return "ok"; }
        return null;
    }

    static void reply(Socket s, String text) throws Exception {
        OutputStream os = s.getOutputStream();
        if (text == null) {
            os.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes("UTF-8"));
            return;
        }
        byte[] b = text.getBytes("UTF-8");
        os.write(("HTTP/1.1 200 OK\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: " + b.length
                + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
        os.write(b);
        os.flush();
    }

    private static Map<String, String> query(String path) {
        Map<String, String> m = new HashMap<>();
        int q = path.indexOf('?');
        if (q < 0) return m;
        for (String kv : path.substring(q + 1).split("&")) {
            int e = kv.indexOf('=');
            if (e <= 0) continue;
            try {
                m.put(kv.substring(0, e), URLDecoder.decode(kv.substring(e + 1), "UTF-8"));
            } catch (Exception ignored) {
            }
        }
        return m;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        Connect.start(this);
        Away.start(this);
        NotificationChannel ch = new NotificationChannel(CH, "Linked devices", NotificationManager.IMPORTANCE_MIN);
        ch.setShowBadge(false);
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(ch);
        int small = getResources().getIdentifier("ic_stat", "drawable", getPackageName());
        if (small == 0) small = android.R.drawable.ic_media_play;
        PendingIntent open = PendingIntent.getActivity(this, 1, new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CH).setSmallIcon(small).setContentTitle("Carmen Musicum")
                .setContentText("Linked with your other devices").setOngoing(true).setContentIntent(open).build();
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            else startForeground(NID, n);
        } catch (Exception e) {
            instance = null;
            stopSelf();
            return;
        }
        h.postDelayed(tick, 15 * 60000L);
    }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        if (!on(this)) stopSelf();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        h.removeCallbacks(tick);
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    // after a restart or an update: the link comes back by itself
    public static final class Boot extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            if (on(c)) start(c.getApplicationContext());
        }
    }
}
