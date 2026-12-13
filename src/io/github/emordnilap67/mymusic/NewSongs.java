package io.github.emordnilap67.mymusic;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.provider.DocumentsContract;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The songs copy by themselves. When this device finds the other one, it takes the songs
 * the other one got SINCE THE TWO LAST MET - so a song deleted, moved or renamed here never comes back. The first time they
 * meet it only remembers the other one's list ("Take its songs" fills in the rest). Copies only, never deletes - except its own
 * half-copied song when the app was closed in the middle of one. The switch is in the Play on sheet (newsongs.js).
 */
final class NewSongs {
    private static final AtomicBoolean busy = new AtomicBoolean();
    private static final Map<String, Long> read = new ConcurrentHashMap<>();    // device id -> when its list was last read
    private static final Map<String, Long> tried = new ConcurrentHashMap<>();   // device id -> when it was last asked
    static volatile String status = "";                                          // "Copying 3 of 12 from the tablet"

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("newsongs", Context.MODE_PRIVATE);
    }

    static boolean on(Context c) {
        return prefs(c).getBoolean("auto", true);
    }

    static void setOn(Context c, boolean on) {
        prefs(c).edit().putBoolean("auto", on).apply();
        if (on) look(c);
    }

    // for the Play on sheet: the switch, and what it is doing right now
    static String json(Context c) {
        return "{\"auto\":" + on(c) + ",\"copy\":" + Library.q(status) + "}";
    }

    private static void tell(Context c) {
        MainActivity.page("window.onNewSongs&&onNewSongs(" + json(c) + ")");
    }

    // the page calls this when it opens, comes back on screen, or finds a device
    static void look(Context c) {
        final Context a = c.getApplicationContext();
        if (!on(a) || !busy.compareAndSet(false, true)) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Uri tree = Importer.tree(a);
                    if (tree == null) return;
                    unfinished(a, tree);
                    long now = System.currentTimeMillis();
                    for (Connect.Peer p : new ArrayList<>(Connect.seen.values())) {
                        if (!on(a)) break;
                        Long r = read.get(p.id), t = tried.get(p.id);
                        if (r != null && now - r < 10 * 60000L) continue;     // its list was read in the last 10 minutes
                        if (t != null && now - t < 30000L) continue;          // asked half a minute ago - not on this Wi-Fi
                        tried.put(p.id, now);
                        fromPeer(a, tree, p);
                    }
                } catch (Exception ignored) {
                } finally {
                    status = "";
                    busy.set(false);
                    tell(a);
                }
            }
        }).start();
    }

    private static void fromPeer(Context c, Uri tree, Connect.Peer p) throws Exception {
        String list = Connect.call(p, "GET", "/songs", null, 4000);
        if (list == null) return;
        JSONObject j = new JSONObject(list);
        if (!j.has("playlists")) return;                          // an older Carmen Musicum there
        read.put(p.id, System.currentTimeMillis());
        File memo = new File(c.getFilesDir(), "newsongs-" + p.id + ".txt");
        Set<String> before = memo.isFile() ? load(memo) : null;   // null = the first time these two meet
        Set<String> now = new HashSet<>();
        List<String[]> want = new ArrayList<>();                  // playlist, file, size - new there since last time
        JSONArray pls = j.getJSONArray("playlists");
        for (int i = 0; i < pls.length(); i++) {
            String pl = pls.getJSONObject(i).getString("name");
            JSONArray songs = pls.getJSONObject(i).getJSONArray("songs");
            for (int k = 0; k < songs.length(); k++) {
                String file = songs.getJSONArray(k).getString(0);
                now.add(pl + "/" + file);
                if (before != null && !before.contains(pl + "/" + file))
                    want.add(new String[]{pl, file, String.valueOf(songs.getJSONArray(k).getLong(1))});
            }
        }
        Map<String, String> ids = new HashMap<>();
        Map<String, Map<String, String>> have = new HashMap<>();
        List<String[]> missing = new ArrayList<>();
        for (String[] w : want) {
            if (!ids.containsKey(w[0])) {
                String id = Importer.folderId(c, tree, w[0]);
                ids.put(w[0], id);
                have.put(w[0], id == null ? null : Importer.names(c, tree, id));
            }
            Map<String, String> h = have.get(w[0]);
            String low = w[1].toLowerCase();
            if (h == null) now.remove(w[0] + "/" + w[1]);                   // its folder couldn't be made - next time
            else if (!h.containsKey(low) && !h.containsKey(low.replaceAll("[:?*\"<>|\\\\]", "_"))) missing.add(w);
        }
        String who = p.name.toLowerCase();
        int got = 0;
        List<String> paths = new ArrayList<>();
        if (!missing.isEmpty()) MainActivity.page("window.onBusy&&onBusy(" + Library.q("Copying " + missing.size()
                + (missing.size() == 1 ? " new song" : " new songs") + " from the " + who) + ")");
        for (int i = 0; i < missing.size(); i++) {
            String[] m = missing.get(i);
            if (!on(c)) {                                         // switched off: the rest count as new next time
                for (int r = i; r < missing.size(); r++) now.remove(missing.get(r)[0] + "/" + missing.get(r)[1]);
                break;
            }
            status = "Copying " + (i + 1) + " of " + missing.size() + " from the " + who;
            tell(c);
            if (new File(Library.rootPath() + "/" + m[0] + "/" + m[1]).exists()) continue;     // a sync app put it there meanwhile
            prefs(c).edit().putString("copying", m[0] + "\t" + m[1] + "\t" + m[2]).commit();
            String path = Songs.fetch(c, tree, ids.get(m[0]), p, m[0], m[1]);
            prefs(c).edit().remove("copying").commit();
            if (path == null) now.remove(m[0] + "/" + m[1]);       // didn't come - it counts as new next time
            else {
                got++;
                paths.add(path);
            }
        }
        save(memo, now);
        Importer.scan(c, paths);
        if (got > 0) MainActivity.page("window.onBusy&&onBusy(" + Library.q(got + (got == 1 ? " new song" : " new songs")
                + " from the " + who) + ")");
    }

    // the app was closed in the middle of a song: that half song goes (it comes again next time); a whole one stays
    private static void unfinished(Context c, Uri tree) {
        String[] m = prefs(c).getString("copying", "").split("\t");
        prefs(c).edit().remove("copying").commit();
        if (m.length < 3) return;
        File f = new File(Library.rootPath() + "/" + m[0] + "/" + m[1]);
        if (!f.isFile() || f.length() >= Long.parseLong(m[2])) return;
        String id = Importer.folderId(c, tree, m[0]);
        Map<String, String> h = id == null ? null : Importer.names(c, tree, id);
        String doc = h == null ? null : h.get(m[1].toLowerCase());
        try {
            if (doc != null) DocumentsContract.deleteDocument(c.getContentResolver(), DocumentsContract.buildDocumentUriUsingTree(tree, doc));
        } catch (Exception ignored) {
        }
    }

    // the other device's list from last time, one playlist/file a line
    private static Set<String> load(File f) {
        Set<String> s = new HashSet<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"))) {
            for (String l = r.readLine(); l != null; l = r.readLine()) s.add(l);
        } catch (Exception ignored) {
        }
        return s;
    }

    private static void save(File f, Set<String> keys) {
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            for (String k : keys) o.write((k + "\n").getBytes("UTF-8"));
        } catch (Exception e) {
            return;
        }
        tmp.renameTo(f);
    }
}
