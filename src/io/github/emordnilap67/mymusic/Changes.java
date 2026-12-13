package io.github.emordnilap67.mymusic;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.provider.DocumentsContract;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * CHANGES CARRY OVER. Each device keeps a list of
 * the changes made on it in its own app files (changes.txt): a song deleted, a song moved to another playlist, a playlist renamed,
 * deleted or emptied. When the two meet, each reads the other's list and does the new ones here too - before any new
 * songs are copied, so a renamed or moved playlist is never copied over as new. What came from the other device is never
 * written into this device's list (no ping-pong). A song is only deleted here if it is the same size as the one deleted.
 */
final class Changes {
    static final String FILE = "changes.txt";
    private static final Map<String, Long> failed = new ConcurrentHashMap<>();   // device id -> when its list could not be read

    // one change made on this device: when, what, which, to where, its size
    static synchronized void log(Context c, String kind, String a, String b, long size) {
        try {
            File f = new File(c.getApplicationContext().getFilesDir(), FILE);
            String line = System.currentTimeMillis() + "\t" + kind + "\t" + clean(a) + "\t" + clean(b) + "\t" + size + "\n";
            try (FileOutputStream o = new FileOutputStream(f, true)) {
                o.write(line.getBytes("UTF-8"));
            }
            if (f.length() > 512 * 1024) trim(f);
            Link.nudge();
        } catch (Exception ignored) {
        }
    }

    // the list the other device asks for
    static synchronized String mine(Context c) {
        File f = new File(c.getApplicationContext().getFilesDir(), FILE);
        try {
            return "#changes\n" + (f.isFile() ? new String(read(f), "UTF-8") : "");
        } catch (Exception e) {
            return "#changes\n";
        }
    }

    // the other device's new changes, done here too; false = its list could not be read (then no new songs this time)
    static boolean fromPeer(Context c, Uri tree, Connect.Peer p) {
        long now = System.currentTimeMillis();
        Long f = failed.get(p.id);
        if (f != null && now - f < 30000L) return false;
        String r = Connect.call(p, "GET", "/linkchanges", null, 4000);
        if (r == null || !r.startsWith("#changes")) {
            failed.put(p.id, now);
            return false;
        }
        failed.remove(p.id);
        SharedPreferences sp = Link.prefs(c);
        long since = sp.getLong("applied-" + p.id, 0), top = since;
        List<String[]> todo = new ArrayList<>();
        for (String line : r.split("\n")) {
            String[] x = line.split("\t", -1);
            if (x.length < 5) continue;
            long t;
            try {
                t = Long.parseLong(x[0]);
            } catch (Exception e) {
                continue;
            }
            if (t <= since) continue;
            todo.add(x);
            if (t > top) top = t;
        }
        int done = 0;
        for (String[] x : todo) {
            long size = 0;
            try {
                size = Long.parseLong(x[4]);
            } catch (Exception ignored) {
            }
            if (apply(c, tree, x[1], x[2], x[3], size)) done++;
        }
        sp.edit().putLong("applied-" + p.id, top).apply();
        if (done > 0) {
            if (PlayerService.instance != null) PlayerService.run(c, MainActivity.LIBRARY_CHANGED);
            MainActivity.page("window.onLibrary&&onLibrary(" + Library.q(done + (done == 1 ? " change" : " changes")
                    + " from the " + p.name.toLowerCase(Locale.ROOT)) + ")");
        }
        return true;
    }

    // one change done here; true = something changed
    private static boolean apply(Context c, Uri tree, String kind, final String a, String b, long size) {
        try {
            Library lib = Library.get(c);
            if (kind.equals("del")) {
                Library.Song s = lib.byKey.get(a);
                if (s == null || (size > 0 && s.size > 0 && s.size != size)) return false;
                String fid = folder(c, tree, s.pl);
                String doc = fid == null ? null : Importer.names(c, tree, fid).get(s.file.toLowerCase());
                if (doc == null) return false;
                if (!DocumentsContract.deleteDocument(c.getContentResolver(), DocumentsContract.buildDocumentUriUsingTree(tree, doc))) return false;
                List<String> paths = new ArrayList<>();
                paths.add(s.path);
                Importer.scan(c, paths);
                Library.load(c);
                return true;
            }
            if (kind.equals("move")) {
                Library.Song s = lib.byKey.get(a);
                int k = b.indexOf('/');
                if (s == null || k <= 0) return false;
                final String[] r = Importer.moveSong(c, tree, s, b.substring(0, k));
                if (r[1] == null) return false;
                if (PlayerService.instance != null) PlayerService.run(c, new PlayerService.Job() {
                    @Override
                    public void run(PlayerService p) {
                        p.moved(a, r[1]);
                    }
                });
                return true;
            }
            if (kind.equals("ren")) {
                if (folder(c, tree, a) == null || (!b.equalsIgnoreCase(a) && folder(c, tree, b) != null)) return false;
                final String[] r = Importer.renamePlaylist(c, tree, a, b);
                if (r[1] == null) return false;
                if (PlayerService.instance != null) PlayerService.run(c, new PlayerService.Job() {
                    @Override
                    public void run(PlayerService p) {
                        p.renamedPl(r[2], r[1]);
                    }
                });
                else Rename.queueFiles(c, r[2], r[1]);
                MainActivity.page("window.onRenamed&&onRenamed(" + Library.q(r[2]) + "," + Library.q(r[1]) + ")");
                return true;
            }
            if (kind.equals("delpl")) return folder(c, tree, a) != null && Importer.deletePlaylist(c, tree, a).startsWith("Deleted ");
            if (kind.equals("clear")) return folder(c, tree, a) != null && Importer.emptyPlaylist(c, tree, a).startsWith("Deleted ");
        } catch (Exception ignored) {
        }
        return false;
    }

    // a playlist folder here, by name (any capitals): its document id, or null
    private static String folder(Context c, Uri tree, String name) {
        for (String[] f : Importer.folders(c, tree)) if (f[1].equalsIgnoreCase(name)) return f[0];
        return null;
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    // the list grew past half a megabyte: the older half goes
    private static void trim(File f) throws Exception {
        String[] lines = new String(read(f), "UTF-8").split("\n");
        StringBuilder b = new StringBuilder();
        for (int i = lines.length / 2; i < lines.length; i++) if (!lines[i].isEmpty()) b.append(lines[i]).append('\n');
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            o.write(b.toString().getBytes("UTF-8"));
        }
        if (!tmp.renameTo(f)) tmp.delete();
    }

    private static byte[] read(File f) throws Exception {
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        }
    }
}
