package io.github.emordnilap67.mymusic;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONObject;

/**
 * AWAY FROM HOME.
 * Each device has its own outside door (phone 47077, tablet 47078) that the home router passes on to it. When the
 * other device does not answer on the Wi-Fi, this one tries it through home's internet address instead - everything
 * locked with a key only these two devices share (made when they meet at home, never sent outside). Away:
 * the buttons, what is playing, the last spot and the changes; the song files, pictures and lyrics wait for home.
 */
final class Away {
    private static boolean started;
    private static Context app;
    private static final SecureRandom RNG = new SecureRandom();
    private static final Map<String, Long> lanFail = new ConcurrentHashMap<>();   // device id -> when the Wi-Fi way failed
    private static final Map<String, Long> seen = new ConcurrentHashMap<>();      // locks already used -> when (no replays)

    static int outPort() {
        return "Tablet".equals(Connect.myName) ? 47078 : 47077;
    }

    // the outside door: only requests locked with a shared key get in
    static synchronized void start(Context c) {
        if (started) return;
        started = true;
        app = c.getApplicationContext();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                ServerSocket ss;
                try {
                    ss = new ServerSocket();
                    ss.setReuseAddress(true);
                    ss.bind(new InetSocketAddress(outPort()));
                } catch (Exception e) {
                    return;
                }
                while (true) {
                    final Socket s;
                    try {
                        s = ss.accept();
                    } catch (Exception e) {
                        return;
                    }
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            handle(s);
                        }
                    }).start();
                }
            }
        }, "away-door");
        t.setDaemon(true);
        t.start();
    }

    private static void handle(Socket s) {
        try {
            s.setSoTimeout(15000);
            InputStream in = new BufferedInputStream(s.getInputStream());
            String first = line(in);
            String from = "";
            int len = -1;
            for (String h = line(in); !h.isEmpty(); h = line(in)) {
                String low = h.toLowerCase(Locale.ROOT);
                if (low.startsWith("x-from:")) from = h.substring(7).trim();
                else if (low.startsWith("content-length:")) len = Integer.parseInt(h.substring(15).trim());
            }
            String key = Link.prefs(app).getString("key-" + from, null);
            if (!first.startsWith("POST /x ") || key == null || len < 29 || len > (1 << 20)) {
                deny(s);
                return;
            }
            byte[] box = new byte[len];
            int got = 0, n;
            while (got < len && (n = in.read(box, got, len - got)) > 0) got += n;
            JSONObject q;
            try {
                q = new JSONObject(new String(open(key, "q" + from, box), "UTF-8"));
            } catch (Exception wrongKey) {
                deny(s);
                return;
            }
            long now = System.currentTimeMillis();
            String once = hex(box, 12);
            if (Math.abs(now - q.optLong("t")) > 120000L || seen.containsKey(once)) {
                deny(s);
                return;
            }
            seen.put(once, now);
            for (Iterator<Map.Entry<String, Long>> it = seen.entrySet().iterator(); it.hasNext(); )
                if (now - it.next().getValue() > 300000L) it.remove();
            String path = q.optString("p"), out;
            if (path.startsWith("/link")) out = Link.answer(app, path);
            else out = Connect.route(q.optString("m", "GET"), path, q.optString("b", ""), "away");
            byte[] b = seal(key, "a" + from, (out == null ? "" : out).getBytes("UTF-8"));
            OutputStream os = s.getOutputStream();
            os.write(("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: " + b.length
                    + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
            os.write(b);
            os.flush();
        } catch (Exception ignored) {
        } finally {
            try {
                s.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static void deny(Socket s) throws Exception {
        s.getOutputStream().write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes("UTF-8"));
    }

    // Connect.call: the Wi-Fi way failed in the last minute - go straight through home's address
    static boolean skip(Connect.Peer p) {
        Long f = lanFail.get(p.id);
        return f != null && System.currentTimeMillis() - f < 60000L && ready(p);
    }

    // Connect.call: the Wi-Fi way just failed - try through home's address
    static String after(Connect.Peer p, String method, String path, String body, int ms) {
        lanFail.put(p.id, System.currentTimeMillis());
        return call(p, method, path, body, ms);
    }

    private static boolean ready(Connect.Peer p) {
        if (app == null) return false;
        SharedPreferences sp = Link.prefs(app);
        return sp.getString("key-" + p.id, null) != null && !sp.getString("home", "").isEmpty() && sp.getInt("out-" + p.id, 0) > 0;
    }

    // one request through home's address, locked; the answer, or null
    static String call(Connect.Peer p, String method, String path, String body, int ms) {
        if (!ready(p) || path.startsWith("/song") || path.startsWith("/small") || path.startsWith("/vizstream")) return null;
        SharedPreferences sp = Link.prefs(app);
        String key = sp.getString("key-" + p.id, null), home = sp.getString("home", "");
        Socket s = new Socket();
        try {
            JSONObject q = new JSONObject().put("t", System.currentTimeMillis()).put("m", method).put("p", path).put("b", body == null ? "" : body);
            byte[] box = seal(key, "q" + Connect.myId, q.toString().getBytes("UTF-8"));
            s.setTcpNoDelay(true);
            s.connect(new InetSocketAddress(home, sp.getInt("out-" + p.id, 0)), Math.max(ms, 3000));
            s.setSoTimeout(Math.max(ms, 3000) + 4000);
            OutputStream os = s.getOutputStream();
            os.write(("POST /x HTTP/1.1\r\nX-From: " + Connect.myId + "\r\nContent-Length: " + box.length
                    + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
            os.write(box);
            os.flush();
            InputStream in = new BufferedInputStream(s.getInputStream());
            if (!line(in).contains(" 200")) return null;
            int len = -1;
            for (String h = line(in); !h.isEmpty(); h = line(in))
                if (h.toLowerCase(Locale.ROOT).startsWith("content-length:")) len = Integer.parseInt(h.substring(15).trim());
            if (len < 28 || len > (8 << 20)) return null;
            byte[] b = new byte[len];
            int got = 0, n;
            while (got < len && (n = in.read(b, got, len - got)) > 0) got += n;
            if (got < len) return null;
            String out = new String(open(key, "a" + Connect.myId, b), "UTF-8");
            return out.isEmpty() ? null : out;
        } catch (Exception e) {
            return null;
        } finally {
            try {
                s.close();
            } catch (Exception ignored) {
            }
        }
    }

    // at home (Link.look): the shared key, each one's outside door and home's address, kept the same on both
    static void pair(Context c, Connect.Peer p) {
        try {
            SharedPreferences sp = Link.prefs(c);
            String r = Connect.call(p, "GET", "/linkpair?id=" + URLEncoder.encode(Connect.myId, "UTF-8") + "&out=" + outPort()
                    + "&home=" + URLEncoder.encode(sp.getString("home", ""), "UTF-8") + "&at=" + sp.getLong("homeAt", 0), null, 3000);
            if (r == null || !r.startsWith("{")) return;
            JSONObject o = new JSONObject(r);
            SharedPreferences.Editor e = sp.edit();
            if (o.optInt("out") > 0) e.putInt("out-" + p.id, o.optInt("out"));
            if (o.optLong("at") > sp.getLong("homeAt", 0) && okHome(o.optString("home")))
                e.putString("home", o.optString("home")).putLong("homeAt", o.optLong("at"));
            String k = o.optString("key");
            if (Connect.myId.compareTo(p.id) < 0 && k.matches("[0-9a-f]{64}")) e.putString("key-" + p.id, k);
            e.apply();
        } catch (Exception ignored) {
        }
    }

    // the other device asked /linkpair: the device with the larger id makes the key, the other keeps it
    static synchronized String paired(Context c, Map<String, String> q) {
        String id = q.get("id");
        if (id == null || !id.matches("[A-Za-z0-9]{8,40}") || id.equals(Connect.myId)) return "{}";
        SharedPreferences sp = Link.prefs(c);
        SharedPreferences.Editor e = sp.edit();
        try {
            int out = Integer.parseInt(q.get("out"));
            if (out > 0 && out < 65536) e.putInt("out-" + id, out);
        } catch (Exception ignored) {
        }
        String home = sp.getString("home", "");
        long at = sp.getLong("homeAt", 0);
        try {
            long their = Long.parseLong(q.get("at"));
            if (their > at && okHome(q.get("home"))) {
                home = q.get("home");
                at = their;
                e.putString("home", home).putLong("homeAt", at);
            }
        } catch (Exception ignored) {
        }
        String key = "";
        if (id.compareTo(Connect.myId) < 0) {
            key = sp.getString("key-" + id, null);
            if (key == null) {
                byte[] b = new byte[32];
                RNG.nextBytes(b);
                key = hex(b, 32);
                e.putString("key-" + id, key);
            }
        }
        e.commit();
        try {
            return new JSONObject().put("out", outPort()).put("home", home).put("at", at).put("key", key).toString();
        } catch (Exception x) {
            return "{}";
        }
    }

    // the Play on sheet: home's internet address, typed once (shared with the other device when they meet at home)
    static void setHome(Context c, String home) {
        String h = home == null ? "" : home.trim();
        if (!okHome(h)) return;
        Link.prefs(c).edit().putString("home", h).putLong("homeAt", System.currentTimeMillis()).apply();
    }

    private static boolean okHome(String h) {
        return h != null && h.length() <= 100 && h.matches("[A-Za-z0-9.:\\-]*");
    }

    // this device's address on the Wi-Fi (for the router's rule)
    static String lanIp() {
        String any = "";
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback()) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || !a.isSiteLocalAddress()) continue;
                    if (n.getName().startsWith("wlan")) return a.getHostAddress();
                    if (any.isEmpty()) any = a.getHostAddress();
                }
            }
        } catch (Exception ignored) {
        }
        return any;
    }

    // the lock: AES-GCM with the shared key; 12 random bytes first, then the locked words
    static byte[] seal(String keyHex, String aad, byte[] plain) throws Exception {
        byte[] n = new byte[12];
        RNG.nextBytes(n);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key(keyHex), "AES"), new GCMParameterSpec(128, n));
        c.updateAAD(aad.getBytes("UTF-8"));
        byte[] ct = c.doFinal(plain), out = new byte[12 + ct.length];
        System.arraycopy(n, 0, out, 0, 12);
        System.arraycopy(ct, 0, out, 12, ct.length);
        return out;
    }

    static byte[] open(String keyHex, String aad, byte[] box) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key(keyHex), "AES"), new GCMParameterSpec(128, box, 0, 12));
        c.updateAAD(aad.getBytes("UTF-8"));
        return c.doFinal(box, 12, box.length - 12);
    }

    private static byte[] key(String keyHex) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(("carmen-away:" + keyHex).getBytes("UTF-8"));
    }

    private static String hex(byte[] b, int n) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < n && i < b.length; i++) s.append(String.format(Locale.ROOT, "%02x", b[i]));
        return s.toString();
    }

    private static String line(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int ch;
        while ((ch = in.read()) >= 0 && ch != '\n') if (ch != '\r') b.write(ch);
        return b.toString("UTF-8");
    }
}
