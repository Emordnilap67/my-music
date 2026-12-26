package io.github.emordnilap67.mymusic;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The same on both devices, over the app's own line - no sync app needed. Hearts (each
 * device's .favorites log), the last spot (its .nowplaying file), playlist pictures (.cover.jpg), by-ear lyrics (.lyrics) and
 * play counts. A device's own log comes only from that device; a picture or a lyrics file: the newer one stays; play counts
 * are added up (each device keeps its own, the other's are kept beside them). A file changed in the last 2 minutes waits for
 * the next look - if a sync app also runs, it brings it first, so nothing is written twice. Never deletes anything.
 */
final class SameOnBoth {
    private static final AtomicBoolean busy = new AtomicBoolean();
    private static final Map<String, Long> done = new ConcurrentHashMap<>();    // device id -> when its files were last read
    private static final Map<String, Long> tried = new ConcurrentHashMap<>();   // device id -> when it was last asked
    private static final Map<String, String> sums = new ConcurrentHashMap<>();  // document id|size|time -> its md5
    private static volatile Map<String, String[]> own;                          // this device's list, kept a minute
    private static volatile long ownAt;

    // the page calls this when it opens, comes back on screen, or finds a device
    static void look(Context c) {
        final Context a = c.getApplicationContext();
        if (!busy.compareAndSet(false, true)) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Uri tree = Importer.tree(a);
                    if (tree == null) return;
                    long now = System.currentTimeMillis();
                    for (Connect.Peer p : new ArrayList<>(Connect.seen.values())) {
                        Long d = done.get(p.id), t = tried.get(p.id);
                        if (d != null && now - d < 10 * 60000L) continue;     // read in the last 10 minutes
                        if (t != null && now - t < 30000L) continue;          // asked half a minute ago - not on this Wi-Fi
                        tried.put(p.id, now);
                        fromPeer(a, tree, p);
                    }
                } catch (Exception ignored) {
                } finally {
                    busy.set(false);
                }
            }
        }).start();
    }

    private static void fromPeer(Context c, Uri tree, Connect.Peer p) throws Exception {
        byte[] list = get(p, "/small");
        if (list == null) return;
        JSONArray a = new JSONObject(new String(list, "UTF-8")).optJSONArray("files");
        if (a == null) return;                                    // an older Carmen Musicum there
        done.put(p.id, System.currentTimeMillis());
        byte[] pl = get(p, "/smallplays");
        if (pl != null) {
            try {
                new JSONObject(new String(pl, "UTF-8"));          // only a real answer is kept
                File f = new File(c.getFilesDir(), "plays-other-" + p.id + ".json");
                if (!f.isFile() || !new String(read(new FileInputStream(f)), "UTF-8").equals(new String(pl, "UTF-8"))) {
                    File tmp = new File(f.getPath() + ".tmp");
                    try (FileOutputStream o = new FileOutputStream(tmp)) {
                        o.write(pl);
                    }
                    if (tmp.renameTo(f)) Plays.reload();
                }
            } catch (Exception ignored) {
            }
        }
        byte[] ad = get(p, "/smalladded");
        if (ad != null && Added.took(c, p.id, ad)) {
            Library.load(c);
            MainActivity.page("window.onLibrary&&onLibrary(" + Library.q("Recently added - the same as the " + p.name.toLowerCase(Locale.ROOT)) + ")");
        }
        Map<String, String[]> here = new HashMap<>();
        for (Map.Entry<String, String[]> e : files(c, tree, false).entrySet()) here.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue());
        ContentResolver r = c.getContentResolver();
        String favMine = ".favorites-" + Connect.myName.toLowerCase(Locale.ROOT) + "-" + Connect.myId.substring(0, 4) + ".txt";
        String npMine = ".nowplaying-" + Connect.myName.toLowerCase(Locale.ROOT) + "-" + Connect.myId.substring(0, 4) + ".txt";
        long now = System.currentTimeMillis();
        for (int i = 0; i < a.length(); i++) {
            JSONArray f = a.getJSONArray(i);
            String path = f.getString(0), sum = f.getString(3);
            long size = f.getLong(1), time = f.getLong(2);
            if (path.contains("..") || path.equalsIgnoreCase(favMine) || path.equalsIgnoreCase(npMine)) continue;
            if (now - time < 2 * 60000L) continue;                // changed in the last 2 minutes - next time
            boolean log = path.startsWith(".favorites-") || path.startsWith(".nowplaying-");
            String[] h = here.get(path.toLowerCase(Locale.ROOT));
            if (h != null) {
                if (String.valueOf(size).equals(h[1]) && sum.equals(md5(r, tree, h))) continue;      // the same here
                if (!log && Long.parseLong(h[2]) >= time) continue;   // a picture or lyrics: the newer one stays
            }
            byte[] b = get(p, "/smallfile?p=" + URLEncoder.encode(path, "UTF-8"));
            if (b != null && b.length == size) put(c, tree, path, h, b);
        }
    }

    // the other device asks: /small = its list, /smallfile?p= = one of them, /smallplays = this device's own play counts
    static void serve(Context c, Socket s, String path) throws Exception {
        byte[] b = null;
        Uri tree = Importer.tree(c);
        if (path.startsWith("/smallplays")) {
            File f = new File(c.getFilesDir(), "plays.json");
            b = f.isFile() ? read(new FileInputStream(f)) : "{}".getBytes("UTF-8");
        } else if (path.startsWith("/smalladded")) {
            b = Added.json(c).getBytes("UTF-8");
        } else if (tree != null && path.startsWith("/smallfile?p=")) {
            Map<String, String[]> m = own;
            if (m == null || System.currentTimeMillis() - ownAt > 60000L) m = files(c, tree, true);
            String[] f = m.get(URLDecoder.decode(path.substring(13), "UTF-8"));
            if (f != null) b = read(c.getContentResolver().openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, f[0])));
        } else if (tree != null) {
            Map<String, String[]> m = files(c, tree, true);
            own = m;
            ownAt = System.currentTimeMillis();
            JSONArray a = new JSONArray();
            for (Map.Entry<String, String[]> e : m.entrySet()) {
                String[] f = e.getValue();
                a.put(new JSONArray().put(e.getKey()).put(Long.parseLong(f[1])).put(Long.parseLong(f[2]))
                        .put(md5(c.getContentResolver(), tree, f)));
            }
            b = ("{\"files\":" + a + "}").getBytes("UTF-8");
        }
        OutputStream os = s.getOutputStream();
        if (b == null) {
            os.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes("UTF-8"));
            return;
        }
        os.write(("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: " + b.length
                + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
        os.write(b);
        os.flush();
    }

    // this device's play counts with the other devices' added: the times played added up, last played = the newest
    static String plays(Context c, JSONObject mine) {
        JSONObject out;
        try {
            out = new JSONObject(mine.toString());
        } catch (Exception e) {
            return mine.toString();
        }
        File[] fs = c.getApplicationContext().getFilesDir().listFiles();
        if (fs != null) for (File f : fs) {
            if (!f.getName().startsWith("plays-other-") || !f.getName().endsWith(".json")) continue;
            try {
                JSONObject o = new JSONObject(new String(read(new FileInputStream(f)), "UTF-8"));
                for (Iterator<String> it = o.keys(); it.hasNext(); ) {
                    String k = it.next();
                    JSONArray b = o.optJSONArray(k);
                    if (b == null) continue;
                    JSONArray m = out.optJSONArray(k), v = new JSONArray();
                    v.put((m == null ? 0 : m.optLong(0, 0)) + b.optLong(0, 0));
                    v.put(Math.max(m == null ? 0 : m.optLong(1, 0), b.optLong(1, 0)));
                    out.put(k, v);
                }
            } catch (Exception ignored) {
            }
        }
        return out.toString();
    }

    // the small files: path -> {document id, size, time}; own = only this device's own logs (not its copies of the other's)
    private static Map<String, String[]> files(Context c, Uri tree, boolean own) {
        Map<String, String[]> out = new HashMap<>();
        ContentResolver r = c.getContentResolver();
        String favMine = ".favorites-" + Connect.myName.toLowerCase(Locale.ROOT) + "-" + Connect.myId.substring(0, 4) + ".txt";
        String npMine = ".nowplaying-" + Connect.myName.toLowerCase(Locale.ROOT) + "-" + Connect.myId.substring(0, 4) + ".txt";
        for (String[] ch : list(r, tree, DocumentsContract.getTreeDocumentId(tree))) {
            String n = ch[1];
            boolean dir = DocumentsContract.Document.MIME_TYPE_DIR.equals(ch[2]);
            if (!dir) {
                boolean log = (n.startsWith(".favorites-") || n.startsWith(".nowplaying-")) && n.endsWith(".txt") && !n.contains("sync-conflict");
                if (own ? n.equals(favMine) || n.equals(npMine) : log) out.put(n, new String[]{ch[0], ch[3], ch[4]});
            } else if (n.equals(Heard.DIR)) {
                for (String[] pl : list(r, tree, ch[0])) {
                    if (!DocumentsContract.Document.MIME_TYPE_DIR.equals(pl[2])) continue;
                    for (String[] f : list(r, tree, pl[0]))
                        if (f[1].toLowerCase(Locale.ROOT).endsWith(".lrc") && !DocumentsContract.Document.MIME_TYPE_DIR.equals(f[2]))
                            out.put(n + "/" + pl[1] + "/" + f[1], new String[]{f[0], f[3], f[4]});
                }
            } else if (!n.startsWith(".") && !n.equalsIgnoreCase(Backup.DIR)) {
                for (String[] f : list(r, tree, ch[0]))
                    if (f[1].equals(Covers.SHARED)) out.put(n + "/" + f[1], new String[]{f[0], f[3], f[4]});
            }
        }
        return out;
    }

    // a folder's insides: {document id, name, type, size, time}
    private static List<String[]> list(ContentResolver r, Uri tree, String docId) {
        List<String[]> out = new ArrayList<>();
        Cursor q = null;
        try {
            q = r.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId), new String[]{
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED}, null, null, null);
            while (q != null && q.moveToNext())
                if (q.getString(1) != null)
                    out.add(new String[]{q.getString(0), q.getString(1), q.getString(2), String.valueOf(q.getLong(3)), String.valueOf(q.getLong(4))});
        } catch (Exception ignored) {
        } finally {
            if (q != null) q.close();
        }
        return out;
    }

    // a file's fingerprint: the same md5 = the same file
    private static String md5(ContentResolver r, Uri tree, String[] f) {
        String k = f[0] + "|" + f[1] + "|" + f[2], m = sums.get(k);
        if (m != null) return m;
        try {
            MessageDigest d = MessageDigest.getInstance("MD5");
            d.update(read(r.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, f[0]))));
            StringBuilder b = new StringBuilder();
            for (byte x : d.digest()) b.append(String.format("%02x", x));
            m = b.toString();
        } catch (Exception e) {
            return "";
        }
        sums.put(k, m);
        return m;
    }

    // writes one file in its place: lyrics folders are made as needed, an older copy is written over
    private static void put(Context c, Uri tree, String path, String[] have, byte[] b) {
        ContentResolver r = c.getContentResolver();
        try {
            Uri doc;
            if (have != null) doc = DocumentsContract.buildDocumentUriUsingTree(tree, have[0]);
            else {
                String[] parts = path.split("/");
                String parent = DocumentsContract.getTreeDocumentId(tree);
                for (int i = 0; i < parts.length - 1; i++) {
                    String next = null;
                    for (String[] ch : list(r, tree, parent))
                        if (ch[1].equalsIgnoreCase(parts[i]) && DocumentsContract.Document.MIME_TYPE_DIR.equals(ch[2])) next = ch[0];
                    if (next == null) {
                        if (i == 0 && !parts[0].startsWith(".")) return;     // a playlist this device doesn't have
                        Uri made = DocumentsContract.createDocument(r, DocumentsContract.buildDocumentUriUsingTree(tree, parent),
                                DocumentsContract.Document.MIME_TYPE_DIR, parts[i]);
                        if (made == null) return;
                        next = DocumentsContract.getDocumentId(made);
                    }
                    parent = next;
                }
                String name = parts[parts.length - 1], low = name.toLowerCase(Locale.ROOT);
                String type = low.endsWith(".jpg") ? "image/jpeg" : low.endsWith(".txt") ? "text/plain" : "application/octet-stream";
                doc = DocumentsContract.createDocument(r, DocumentsContract.buildDocumentUriUsingTree(tree, parent), type, name);
                if (doc == null) return;
                if (!DocumentsContract.getDocumentId(doc).endsWith("/" + name)) {   // Android named it something else
                    DocumentsContract.deleteDocument(r, doc);
                    return;
                }
            }
            try (OutputStream o = r.openOutputStream(doc, "wt")) {
                o.write(b);
            }
        } catch (Exception ignored) {
        }
    }

    // one answer from the other device, whole - or null
    private static byte[] get(Connect.Peer p, String path) {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(p.host, p.port), 4000);
            s.setSoTimeout(60000);
            s.getOutputStream().write(("GET " + path + " HTTP/1.1\r\nX-Carmen: " + Pair.auth("GET", path) + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
            InputStream in = new BufferedInputStream(s.getInputStream());
            if (!line(in).contains(" 200")) return null;
            int len = -1;
            for (String h = line(in); !h.isEmpty(); h = line(in))
                if (h.toLowerCase(Locale.ROOT).startsWith("content-length:")) len = Integer.parseInt(h.substring(15).trim());
            if (len < 0 || len > (64 << 20)) return null;
            byte[] b = new byte[len];
            int got = 0, n;
            while (got < len && (n = in.read(b, got, len - got)) > 0) got += n;
            return got == len ? b : null;
        } catch (Exception e) {
            return null;
        } finally {
            try {
                s.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static String line(InputStream in) throws Exception {
        StringBuilder b = new StringBuilder();
        int ch;
        while ((ch = in.read()) >= 0 && ch != '\n') if (ch != '\r') b.append((char) ch);
        return b.toString();
    }

    // a whole file (or stream) into memory - these files are small
    private static byte[] read(InputStream in) throws Exception {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        } finally {
            in.close();
        }
    }
}
