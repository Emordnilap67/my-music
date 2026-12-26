package io.github.emordnilap67.mymusic;

import android.content.Context;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import org.json.JSONObject;

final class Added {
    private static Map<String, Long> mine, others;

    private static File file(Context c) {
        return new File(c.getFilesDir(), "added.json");
    }

    private static Map<String, Long> read(File f) {
        Map<String, Long> m = new HashMap<>();
        if (!f.isFile()) return m;
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int n = 0;
            while (n < b.length) {
                int k = in.read(b, n, b.length - n);
                if (k < 0) break;
                n += k;
            }
            JSONObject o = new JSONObject(new String(b, 0, n, "UTF-8"));
            if (o.has("files")) return m;
            for (Iterator<String> it = o.keys(); it.hasNext(); ) {
                String k = it.next();
                long v = o.optLong(k, 0);
                if (v > 0) m.put(k, v);
            }
        } catch (Exception ignored) {
        }
        return m;
    }

    private static void write(File f, byte[] b) {
        try {
            File tmp = new File(f.getPath() + ".tmp");
            try (FileOutputStream o = new FileOutputStream(tmp)) {
                o.write(b);
            }
            if (!tmp.renameTo(f)) tmp.delete();
        } catch (Exception ignored) {
        }
    }

    private static void save(Context c) {
        try {
            write(file(c), new JSONObject(mine).toString().getBytes("UTF-8"));
        } catch (Exception ignored) {
        }
    }

    private static void load(Context c) {
        if (mine == null) mine = read(file(c));
        if (others == null) {
            Map<String, Long> m = new HashMap<>();
            File[] fs = c.getFilesDir().listFiles();
            if (fs != null) for (File f : fs) {
                String n = f.getName();
                if (!n.startsWith("added-other-") || !n.endsWith(".json")) continue;
                for (Map.Entry<String, Long> e : read(f).entrySet()) {
                    Long o = m.get(e.getKey());
                    if (o == null || e.getValue() < o) m.put(e.getKey(), e.getValue());
                }
            }
            others = m;
        }
    }

    private static long first(String key, long here) {
        Long o = others.get(key);
        return o != null && o < here ? o : here;
    }

    static synchronized void mark(Context c, Collection<Library.Song> songs) {
        load(c);
        boolean changed = false;
        for (Library.Song s : songs) {
            if (s.added <= 0) {
                s.first = s.added;
                continue;
            }
            Long m = mine.get(s.key);
            if (m == null || s.added < m) {
                mine.put(s.key, s.added);
                m = s.added;
                changed = true;
            }
            s.first = first(s.key, m);
        }
        if (changed) save(c);
    }

    static synchronized void move(Context c, String from, String to) {
        load(c);
        Long v = mine.remove(from);
        if (v == null) return;
        Long t = mine.get(to);
        if (t == null || v < t) mine.put(to, v);
        save(c);
    }

    static synchronized void renamed(Context c, String pre, String now) {
        load(c);
        Map<String, Long> m = new HashMap<>();
        boolean changed = false;
        for (Map.Entry<String, Long> e : mine.entrySet()) {
            String n = Rename.re(e.getKey(), pre, now);
            if (!n.equals(e.getKey())) changed = true;
            Long o = m.get(n);
            if (o == null || e.getValue() < o) m.put(n, e.getValue());
        }
        if (!changed) return;
        mine = m;
        save(c);
    }

    static synchronized String json(Context c) {
        load(c);
        return new JSONObject(mine).toString();
    }

    static synchronized boolean took(Context c, String id, byte[] b) {
        try {
            JSONObject o = new JSONObject(new String(b, "UTF-8"));
            if (o.has("files")) return false;
            File f = new File(c.getFilesDir(), "added-other-" + id + ".json");
            if (f.isFile() && f.length() == b.length) {
                byte[] old = new byte[b.length];
                try (FileInputStream in = new FileInputStream(f)) {
                    int n = 0;
                    while (n < old.length) {
                        int k = in.read(old, n, old.length - n);
                        if (k < 0) break;
                        n += k;
                    }
                }
                if (java.util.Arrays.equals(old, b)) return false;
            }
            write(f, b);
            others = null;
            load(c);
            for (Library.Song s : Library.get(c).byKey.values()) {
                if (s.added <= 0) continue;
                Long m = mine.get(s.key);
                if (first(s.key, m != null ? m : s.added) != s.first) return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }
}
