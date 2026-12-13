package io.github.emordnilap67.mymusic;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * PAIRING. Your devices only let each other in once you pair them: each install starts with its own random key, so another
 * Carmen Musicum on the same Wi-Fi (someone else's) can't see your music, take your songs or send you its deletes.
 *
 * To pair, open "Pair a device" on both devices (same Wi-Fi). They find each other, agree on a secret the Wi-Fi never
 * carries (ECDH), and both show the same 6-digit code - tap that code on both. Then they share one key (sent locked with
 * the secret). Pair a third device with either one and all three share it.
 *
 * The key itself never travels in the open: every request carries a stamp made with it (HMAC of the time, the method and
 * the path), good for 5 minutes.
 */
final class Pair {
    private static final String PREFS = "pair";
    private static final long OPEN_MS = 3 * 60000L;
    private static final long STAMP_S = 300;
    private static final SecureRandom RNG = new SecureRandom();

    private static Context app;
    private static volatile byte[] key = new byte[32];

    // the pairing window: open on this device until then, this window's own key pair, the devices answering
    private static volatile long openUntil;
    private static volatile KeyPair kp;
    private static final Map<String, Cand> cands = new ConcurrentHashMap<>();

    /** a device found while pairing */
    static final class Cand {
        String id = "", name = "", label = "", host = "";
        int port;
        byte[] secret;
        String code = "";
        volatile boolean mine, theirs, done, sending;
        byte[] theirKey;
        boolean theirOthers;
    }

    private Pair() {}

    // ---------------------------------------------------------------- the key

    /** this device's key, made the first time (then the devices it knew before must be paired once) */
    static synchronized void start(Context c) {
        if (app != null) return;
        app = c.getApplicationContext();
        SharedPreferences sp = prefs();
        String k = sp.getString("key", "");
        if (k.matches("[0-9a-f]{64}")) {
            key = unhex(k);
            return;
        }
        newKey();
        app.getSharedPreferences("connect", Context.MODE_PRIVATE).edit().remove("peers").apply();
    }

    private static SharedPreferences prefs() {
        return app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void newKey() {
        byte[] k = new byte[32];
        RNG.nextBytes(k);
        key = k;
        prefs().edit().putString("key", hex(k)).putString("paired", "[]").apply();
    }

    /** the stamp a request carries: the time, then the HMAC of the time, the method and the path */
    static String auth(String method, String path) {
        long t = System.currentTimeMillis() / 1000;
        return t + "." + hex(hmac(key, t + " " + method + " " + path));
    }

    /** is this stamp from a paired device (and fresh)? */
    static boolean check(String stamp, String method, String path) {
        try {
            int d = stamp.indexOf('.');
            if (d <= 0) return false;
            long t = Long.parseLong(stamp.substring(0, d));
            if (Math.abs(System.currentTimeMillis() / 1000 - t) > STAMP_S) return false;
            return MessageDigest.isEqual(unhex(stamp.substring(d + 1)), hmac(key, t + " " + method + " " + path));
        } catch (Exception e) {
            return false;
        }
    }

    /** unpair everything: a new key, so no device knows this one any more */
    static void reset(Context c) {
        start(c);
        newKey();
        close();
        Connect.forgetAll();
    }

    // ---------------------------------------------------------------- the pairing window

    static void open(Context c) {
        start(c);
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
            g.initialize(new ECGenParameterSpec("secp256r1"));
            kp = g.generateKeyPair();
        } catch (Exception e) {
            kp = null;
            return;
        }
        cands.clear();
        openUntil = System.currentTimeMillis() + OPEN_MS;
        Connect.scan();
    }

    static void close() {
        openUntil = 0;
        kp = null;
        cands.clear();
    }

    static boolean isOpen() {
        return kp != null && System.currentTimeMillis() < openUntil;
    }

    /** for the page: the window, the devices found with their codes, and the devices paired */
    static String state() {
        try {
            JSONObject o = new JSONObject();
            o.put("open", isOpen());
            o.put("left", Math.max(0, (openUntil - System.currentTimeMillis()) / 1000));
            JSONArray a = new JSONArray();
            for (Cand c : new ArrayList<>(cands.values())) {
                a.put(new JSONObject().put("id", c.id).put("name", c.name).put("label", c.label).put("code", c.code)
                        .put("mine", c.mine).put("theirs", c.theirs).put("done", c.done));
            }
            o.put("found", a);
            JSONArray p = new JSONArray(prefs().getString("paired", "[]"));
            o.put("paired", p);
            return o.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    // ---------------------------------------------------------------- the other device, asking (no key needed)

    /** /pairhi: a device with its window open says who it is; /pairok: it saw the same code */
    static void serve(Socket s, String path, String body, String from) throws Exception {
        String out = null;
        if (isOpen()) {
            JSONObject o = new JSONObject(body.isEmpty() ? "{}" : body);
            if (path.startsWith("/pairhi")) {
                Cand c = meet(o, from);
                if (c != null) out = hello().toString();
            } else if (path.startsWith("/pairok")) {
                Cand c = cands.get(o.optString("id"));
                if (c != null && took(c, o)) out = "{\"ok\":true}";
            }
        }
        Link.reply(s, out);
    }

    /** this device knocks on one that would not let it in: is its window open too? */
    static void knock(String host, int port) {
        if (!isOpen() || host == null || host.isEmpty()) return;
        try {
            String r = post(host, port, "/pairhi", hello().toString());
            if (r != null) meet(new JSONObject(r), host);
        } catch (Exception ignored) {
        }
    }

    private static JSONObject hello() throws Exception {
        KeyPair k = kp;
        return new JSONObject().put("id", Connect.myId).put("name", Connect.myName).put("label", Connect.myLabel)
                .put("port", Connect.myPort).put("pub", Base64.getEncoder().encodeToString(k.getPublic().getEncoded()));
    }

    // a device found: the secret only the two know, and the code both show
    private static Cand meet(JSONObject o, String host) {
        try {
            String id = o.optString("id");
            KeyPair k = kp;
            if (k == null || !id.matches("[A-Za-z0-9]{8,40}") || id.equals(Connect.myId)) return null;
            Cand c = cands.get(id);
            if (c != null && c.secret != null) return c;
            if (cands.size() >= 8) return null;
            byte[] theirPub = Base64.getDecoder().decode(o.optString("pub"));
            c = new Cand();
            c.id = id;
            c.name = clip(o.optString("name", "Device"));
            c.label = clip(o.optString("label"));
            c.host = host;
            c.port = o.optInt("port", Connect.PORT);
            c.secret = secret(k, theirPub);
            c.code = code(c.secret);
            cands.put(id, c);
            return c;
        } catch (Exception e) {
            return null;
        }
    }

    /** the same code on both: tapped here */
    static void same(final String id) {
        final Cand c = cands.get(id);
        if (c == null || !isOpen() || c.sending || c.done) return;
        c.mine = true;
        c.sending = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String r = post(c.host, c.port, "/pairok", ok(c).toString());
                    if (r == null) c.mine = false;      // not through: tap it again
                    finish(c);
                } catch (Exception e) {
                    c.mine = false;
                } finally {
                    c.sending = false;
                }
            }
        }).start();
    }

    // what this device sends when its code was tapped: proof it has the secret, and its key locked with it
    private static JSONObject ok(Cand c) throws Exception {
        byte[] iv = new byte[12];
        RNG.nextBytes(iv);
        Cipher ci = Cipher.getInstance("AES/GCM/NoPadding");
        ci.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(sub(c.secret, "box"), "AES"), new GCMParameterSpec(128, iv));
        byte[] box = ci.doFinal(key);
        return new JSONObject().put("id", Connect.myId).put("mac", hex(hmac(sub(c.secret, "ok"), "ok " + Connect.myId)))
                .put("iv", hex(iv)).put("box", hex(box)).put("others", others());
    }

    // the other device's code was tapped there
    private static boolean took(Cand c, JSONObject o) {
        try {
            if (!MessageDigest.isEqual(unhex(o.optString("mac")), hmac(sub(c.secret, "ok"), "ok " + c.id))) return false;
            Cipher ci = Cipher.getInstance("AES/GCM/NoPadding");
            ci.init(Cipher.DECRYPT_MODE, new SecretKeySpec(sub(c.secret, "box"), "AES"),
                    new GCMParameterSpec(128, unhex(o.optString("iv"))));
            byte[] k = ci.doFinal(unhex(o.optString("box")));
            if (k.length != 32) return false;
            c.theirKey = k;
            c.theirOthers = o.optBoolean("others");
            c.theirs = true;
            finish(c);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // tapped on both: one key for both - the one already shared with other devices, else the lower id's
    private static synchronized void finish(Cand c) {
        if (!c.mine || !c.theirs || c.done || c.theirKey == null) return;
        boolean mineOthers = others();
        boolean keepMine = mineOthers != c.theirOthers ? mineOthers : Connect.myId.compareTo(c.id) < 0;
        List<String[]> was = new ArrayList<>();
        try {
            JSONArray p = new JSONArray(prefs().getString("paired", "[]"));
            for (int i = 0; i < p.length(); i++) was.add(new String[]{p.getJSONObject(i).optString("id"), p.getJSONObject(i).optString("name")});
        } catch (Exception ignored) {
        }
        if (!keepMine) {
            key = c.theirKey;
            was.clear();
        }
        JSONArray now = new JSONArray();
        try {
            for (String[] w : was) if (!w[0].equals(c.id)) now.put(new JSONObject().put("id", w[0]).put("name", w[1]));
            now.put(new JSONObject().put("id", c.id).put("name", c.label.isEmpty() ? c.name : c.label));
        } catch (Exception ignored) {
        }
        prefs().edit().putString("key", hex(key)).putString("paired", now.toString()).apply();
        c.done = true;
        Connect.pairedWith(c.id, c.name, c.label, c.host, c.port, !keepMine);
    }

    private static boolean others() {
        try {
            return new JSONArray(prefs().getString("paired", "[]")).length() > 0;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- the sums

    /** both sides get the same secret: ECDH, then hashed with both public keys (in a fixed order) */
    static byte[] secret(KeyPair mine, byte[] theirPub) throws Exception {
        PublicKey tp = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(theirPub));
        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(mine.getPrivate());
        ka.doPhase(tp, true);
        byte[] z = ka.generateSecret();
        byte[] a = mine.getPublic().getEncoded(), b = tp.getEncoded();
        boolean aFirst = hex(a).compareTo(hex(b)) < 0;
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update("carmen-musicum-pair".getBytes("UTF-8"));
        md.update(z);
        md.update(aFirst ? a : b);
        md.update(aFirst ? b : a);
        return md.digest();
    }

    /** the 6 digits both screens show */
    static String code(byte[] secret) {
        byte[] h = sub(secret, "code");
        long n = ((h[0] & 0xffL) << 24 | (h[1] & 0xffL) << 16 | (h[2] & 0xffL) << 8 | (h[3] & 0xffL)) % 1000000L;
        String s = String.format(Locale.ROOT, "%06d", n);
        return s.substring(0, 3) + " " + s.substring(3);
    }

    private static byte[] sub(byte[] secret, String what) {
        byte[] h = hmac(secret, what);
        return "box".equals(what) ? java.util.Arrays.copyOf(h, 16) : h;
    }

    static byte[] hmac(byte[] k, String text) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(k, "HmacSHA256"));
            return m.doFinal(text.getBytes("UTF-8"));
        } catch (Exception e) {
            return new byte[32];
        }
    }

    // one POST to a device that does not know this one yet (no stamp)
    private static String post(String host, int port, String path, String body) {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, port), 1500);
            s.setSoTimeout(4000);
            byte[] b = body.getBytes("UTF-8");
            OutputStream os = s.getOutputStream();
            os.write(("POST " + path + " HTTP/1.1\r\nHost: " + host + "\r\nContent-Type: application/json\r\nContent-Length: "
                    + b.length + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
            os.write(b);
            os.flush();
            InputStream in = new BufferedInputStream(s.getInputStream());
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0 && bo.size() < 65536) bo.write(buf, 0, n);
            String r = bo.toString("UTF-8");
            if (!r.startsWith("HTTP/1.1 200")) return null;
            int i = r.indexOf("\r\n\r\n");
            return i < 0 ? null : r.substring(i + 4);
        } catch (Exception e) {
            return null;
        } finally {
            try {
                s.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static String clip(String s) {
        s = s == null ? "" : s.replaceAll("[\\p{Cntrl}<>]", "").trim();
        return s.length() > 40 ? s.substring(0, 40) : s;
    }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format(Locale.ROOT, "%02x", x));
        return s.toString();
    }

    static byte[] unhex(String s) {
        if (s == null || s.length() % 2 != 0) return new byte[0];
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return b;
    }
}
