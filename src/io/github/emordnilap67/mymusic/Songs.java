package io.github.emordnilap67.mymusic;

import android.content.Context;
import android.net.Uri;
import java.io.BufferedInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLEncoder;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The songs copy themselves between your devices.
 * The list this device gives the other one - every playlist, every song file in it, and its size.
 * Hidden songs too: hiding is per device, and the file is still there.
 */
final class Songs {
    static String list(Context c) {
        Library l = Library.get(c);
        Map<String, StringBuilder> pls = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        List<Library.Song> all = new ArrayList<>();
        for (Library.Pl p : l.playlists) {
            pls.put(p.name, new StringBuilder());
            all.addAll(p.songs);
        }
        all.addAll(l.hiddenSongs);
        for (Library.Song s : all) {
            StringBuilder b = pls.get(s.pl);
            if (b == null) {
                b = new StringBuilder();
                pls.put(s.pl, b);
            }
            if (b.length() > 0) b.append(",");
            b.append("[").append(Library.q(s.file)).append(",").append(s.size).append("]");
        }
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, StringBuilder> e : pls.entrySet()) {
            if (out.length() > 0) out.append(",");
            out.append("{\"name\":").append(Library.q(e.getKey())).append(",\"songs\":[").append(e.getValue()).append("]}");
        }
        return "{\"playlists\":[" + out + "]}";
    }

    // one song's file, sent as it is - the other device asked for /song?p=<playlist>&f=<file>
    static void send(Context c, Socket sock, String path) throws Exception {
        String p = "", f = "";
        for (String part : path.substring(path.indexOf('?') + 1).split("&")) {
            if (part.startsWith("p=")) p = URLDecoder.decode(part.substring(2), "UTF-8");
            if (part.startsWith("f=")) f = URLDecoder.decode(part.substring(2), "UTF-8");
        }
        Library l = Library.get(c);
        Library.Song song = l.byKey.get(p + "/" + f);
        if (song == null) for (Library.Song h : l.hiddenSongs) if (h.key.equals(p + "/" + f)) song = h;
        OutputStream os = sock.getOutputStream();
        if (song == null) {
            os.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes("UTF-8"));
            return;
        }
        Embed.waitIfWriting(song.path);
        InputStream in = new FileInputStream(song.path);
        try {
            long size = new File(song.path).length();
            os.write(("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: " + size
                    + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            os.flush();
        } finally {
            in.close();
        }
    }

    // take the songs this device doesn't have from the other one - its list, then each missing song into the
    // same playlist folder (a new playlist is made). Copies only, never deletes; a name already in the folder is skipped.
    static String take(Context c, Uri tree, String peerId) {
        Connect.Peer peer = Connect.seen.get(peerId);
        if (peer == null) return "That device isn't on this Wi-Fi right now";
        String list = Connect.call(peer, "GET", "/songs", null, 20000);
        if (list == null) return "Couldn't reach the " + peer.name.toLowerCase();
        int got = 0, failed = 0;
        List<String> paths = new ArrayList<>();
        try {
            JSONObject j = new JSONObject(list);
            if (!j.has("playlists")) return "Update Carmen Musicum on the " + peer.name.toLowerCase() + " first";
            JSONArray pls = j.getJSONArray("playlists");
            for (int i = 0; i < pls.length(); i++) {
                String pl = pls.getJSONObject(i).getString("name");
                JSONArray songs = pls.getJSONObject(i).getJSONArray("songs");
                if (songs.length() == 0) continue;
                String folderId = Importer.folderId(c, tree, pl);
                if (folderId == null) {
                    failed += songs.length();
                    continue;
                }
                Map<String, String> have = Importer.names(c, tree, folderId);
                for (int k = 0; k < songs.length(); k++) {
                    String file = songs.getJSONArray(k).getString(0), low = file.toLowerCase();
                    if (have.containsKey(low) || have.containsKey(low.replaceAll("[:?*\"<>|\\\\]", "_"))) continue;
                    String path = fetch(c, tree, folderId, peer, pl, file);
                    if (path == null) failed++;
                    else {
                        got++;
                        paths.add(path);
                    }
                }
            }
        } catch (Exception e) {
            failed++;
        }
        Importer.scan(c, paths);
        if (got == 0 && failed == 0) return "You already have every song on the " + peer.name.toLowerCase();
        return got + (got == 1 ? " song" : " songs") + " copied from the " + peer.name.toLowerCase() + (failed > 0 ? " · " + failed + " didn't come" : "");
    }

    // one song from the other device, straight into the playlist folder - the path it got, or null
    static String fetch(Context c, Uri tree, String folderId, Connect.Peer peer, String pl, String file) {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(peer.host, peer.port), 5000);
            s.setSoTimeout(30000);
            String path = "/song?p=" + URLEncoder.encode(pl, "UTF-8") + "&f=" + URLEncoder.encode(file, "UTF-8");
            s.getOutputStream().write(("GET " + path + " HTTP/1.1\r\nX-Carmen: " + Pair.auth("GET", path)
                    + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
            InputStream in = new BufferedInputStream(s.getInputStream());
            if (!line(in).contains(" 200")) return null;
            long len = -1;
            for (String h = line(in); !h.isEmpty(); h = line(in))
                if (h.toLowerCase().startsWith("content-length:")) len = Long.parseLong(h.substring(15).trim());
            if (len < 0) return null;
            return Importer.write(c.getContentResolver(), tree, folderId, new Exact(in, len), file,
                    file.toLowerCase().endsWith(".mp3") ? "audio/mpeg" : "audio/*");
        } catch (Exception e) {
            return null;
        } finally {
            try {
                s.close();
            } catch (Exception ignored) {
            }
        }
    }

    // one line of the answer's header
    private static String line(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder();
        int ch;
        while ((ch = in.read()) >= 0 && ch != '\n') if (ch != '\r') b.append((char) ch);
        return b.toString();
    }

    // reads exactly len bytes: a song cut short is an error, so Importer.write leaves no half song behind
    private static final class Exact extends FilterInputStream {
        long left;

        Exact(InputStream in, long len) {
            super(in);
            left = len;
        }

        @Override
        public int read(byte[] b, int off, int n) throws IOException {
            if (left <= 0) return -1;
            int k = super.read(b, off, (int) Math.min(n, left));
            if (k < 0) throw new IOException("cut short");
            left -= k;
            return k;
        }
    }
}
