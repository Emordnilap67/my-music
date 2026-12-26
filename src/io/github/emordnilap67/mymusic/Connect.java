package io.github.emordnilap67.mymusic;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.Manifest;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.media.AudioManager;
import android.net.Uri;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Inet4Address;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * CONNECT - play on another device, like Spotify Connect.
 *
 * Every device with Carmen Musicum open listens on the Wi-Fi (port 47067) and makes itself known through Android's own
 * network discovery (NSD). Both devices hold the same songs in the same playlists (copied or synced between them), so
 * NOTHING IS STREAMED: "play on the tablet" hands the tablet the whole queue and the spot in the song, this device stops,
 * and it becomes the REMOTE - every button of the player goes to the tablet, and the player shows the tablet's song (its
 * picture, words and times come from this device's own copy; songs it lacks are left out). "This phone" brings it back
 * the same way. The volume keys turn the other device up and down while it is the one playing.
 *
 * Only the devices you paired are let in (Pair.java): every request carries a stamp made with the key they share. Another
 * Carmen Musicum on the same Wi-Fi that was never paired with this one can't see it, play on it or take anything from it.
 */
final class Connect {
    static final int PORT = 47067;
    static final String TYPE = "_carmenmusicum._tcp";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService POOL = Executors.newCachedThreadPool();
    /** button presses for the other device go one at a time, in the order they were made */
    private static final ExecutorService CMD = Executors.newSingleThreadExecutor();

    static final class Peer {
        String id = "", name = "", host = "", label = "";
        int port;
    }

    private static boolean started;
    private static Context app;
    static String myId = "", myName = "Phone", myLabel = "";
    static int myPort = PORT;
    private static NsdManager.RegistrationListener reg;

    /** the device this one is the remote of; null = this device plays the music itself */
    static volatile Peer remote;
    /** true = this device follows the other one by itself (the other one started playing, so it attached);
        false = picked in the Play on sheet (a real remote: every button goes there) */
    static volatile boolean byItself;

    /** the other device's last answer to "what is playing?" (with "remote" added) */
    static volatile String remoteState = "{}";
    private static volatile int fails;
    private static volatile long followAt;
    private static volatile boolean asking;
    /* the same heart on both: /state carries the playing device's heart ("fav") and the remote takes it; the playing device
       pokes the devices following it the moment its heart changes, so they ask at once instead of at the next 2.5 s.
       followers = who asked /state lately (id -> when); favHold = the remote's own tap, kept for 4 s so an answer already on
       its way (from before the tap) can't flip it back */
    private static final Map<String, Long> followers = new ConcurrentHashMap<>();
    private static volatile String favHoldKey = "";
    private static volatile long favHoldUntil;

    /** devices found (id -> where) */
    static final Map<String, Peer> seen = new ConcurrentHashMap<>();
    private static volatile boolean scanning;
    private static final List<NsdServiceInfo> toResolve = new ArrayList<>();
    private static boolean resolving;

    /** started by the app and by the player, whichever comes first; runs while the app is alive */
    static synchronized void start(Context c) {
        if (started) return;
        started = true;
        app = c.getApplicationContext();
        SharedPreferences pr = app.getSharedPreferences("connect", Context.MODE_PRIVATE);
        myId = pr.getString("id", "");
        if (myId.length() < 8) {
            myId = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
            pr.edit().putString("id", myId).apply();
        }
        myName = app.getResources().getConfiguration().smallestScreenWidthDp >= 600 ? "Tablet" : "Phone";
        myLabel = deviceName(app);
        Pair.start(app);
        try {
            JSONArray a = new JSONArray(pr.getString("peers", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Peer p = new Peer();
                p.id = o.optString("id");
                p.name = o.optString("name");
                p.label = o.optString("label");
                p.host = o.optString("host");
                p.port = o.optInt("port", PORT);
                if (!p.id.isEmpty() && !p.id.equals(myId)) seen.put(p.id, p);
            }
        } catch (Exception ignored) {
        }
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                serve();
            }
        });
    }

    private static String deviceName(Context c) {
        String n = null;
        try {
            n = android.provider.Settings.Global.getString(c.getContentResolver(), "device_name");
        } catch (Exception ignored) {
        }
        if (n == null || n.trim().isEmpty()) n = Build.MODEL;
        n = n == null ? "" : n.trim();
        return n.length() > 40 ? n.substring(0, 40) : n;
    }


    // ---------------------------------------------------------------- this device, listening

    private static void serve() {
        ServerSocket ss = null;
        for (int p = PORT; p < PORT + 6 && ss == null; p++) {
            try {
                ss = new ServerSocket();
                ss.setReuseAddress(true);
                ss.bind(new InetSocketAddress(p));
                myPort = p;
            } catch (IOException e) {
                try {
                    if (ss != null) ss.close();
                } catch (IOException ignored) {
                }
                ss = null;
            }
        }
        if (ss == null) return;
        register();
        while (true) {
            final Socket s;
            try {
                s = ss.accept();
            } catch (IOException e) {
                return;
            }
            POOL.execute(new Runnable() {
                @Override
                public void run() {
                    handle(s);
                }
            });
        }
    }

    private static NsdManager nsd() {
        return (NsdManager) app.getSystemService(Context.NSD_SERVICE);
    }

    private static void register() {
        try {
            NsdServiceInfo si = new NsdServiceInfo();
            si.setServiceName("Carmen " + myName + " " + myId.substring(0, 4));
            si.setServiceType(TYPE);
            si.setPort(myPort);
            si.setAttribute("id", myId);
            si.setAttribute("name", myName);
            reg = new NsdManager.RegistrationListener() {
                @Override public void onRegistrationFailed(NsdServiceInfo i, int e) { }
                @Override public void onUnregistrationFailed(NsdServiceInfo i, int e) { }
                @Override public void onServiceRegistered(NsdServiceInfo i) { }
                @Override public void onServiceUnregistered(NsdServiceInfo i) { }
            };
            nsd().registerService(si, NsdManager.PROTOCOL_DNS_SD, reg);
        } catch (Exception ignored) {
        }
    }

    private static void handle(Socket s) {
        try {
            s.setTcpNoDelay(true);
            s.setSoTimeout(6000);
            InputStream in = new BufferedInputStream(s.getInputStream());
            String line = readLine(in);
            if (line == null) return;
            String[] rl = line.split(" ");
            String method = rl[0], path = rl.length > 1 ? rl[1] : "/";
            int len = 0;
            String tok = "", fromId = "", h;
            while ((h = readLine(in)) != null && !h.isEmpty()) {
                int c = h.indexOf(':');
                if (c < 0) continue;
                String k = h.substring(0, c).trim().toLowerCase(Locale.ROOT), v = h.substring(c + 1).trim();
                if (k.equals("content-length")) len = Integer.parseInt(v);
                else if (k.equals("x-carmen")) tok = v;
                else if (k.equals("x-id")) fromId = v;
            }
            byte[] body = new byte[Math.max(0, Math.min(len, 4 << 20))];
            int got = 0;
            while (got < body.length) {
                int n = in.read(body, got, body.length - got);
                if (n < 0) break;
                got += n;
            }
            // pairing: a device with its "Pair a device" window open (no key yet)
            if (path.startsWith("/pair")) {
                Pair.serve(s, path, new String(body, 0, got, "UTF-8"), s.getInetAddress() == null ? "" : s.getInetAddress().getHostAddress());
                return;
            }
            boolean ok = Pair.check(tok, method, path);
            // a call from the other device says where it is now
            if (ok) LinkLog.heard(fromId, s);
            if (ok && path.startsWith("/vizstream")) {   // the ring's readings, as they come
                vizStream(s);
                return;
            }
            if (ok && path.startsWith("/link")) {
                Link.reply(s, Link.answer(app, path));
                return;
            }
            if (ok && path.startsWith("/small")) {
                SameOnBoth.serve(app, s, path);
                return;
            }
            if (ok && path.startsWith("/song?")) {
                Songs.send(app, s, path);
                return;
            }
            int code = 200;
            String out;
            if (!ok) {
                code = 403;
                out = "{\"ok\":false}";
            } else {
                out = route(method, path, new String(body, 0, got, "UTF-8"), s.getInetAddress() == null ? "" : s.getInetAddress().getHostAddress());
            }
            byte[] ob = out.getBytes("UTF-8");
            OutputStream os = s.getOutputStream();
            os.write(("HTTP/1.1 " + code + (code == 200 ? " OK" : " Forbidden")
                    + "\r\nContent-Type: application/json\r\nContent-Length: " + ob.length
                    + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
            os.write(ob);
            os.flush();
        } catch (Exception ignored) {
        } finally {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    static String route(String method, String path, String body, String from) throws Exception {
        if (path.startsWith("/hello")) {
            return "{\"id\":" + Library.q(myId) + ",\"name\":" + Library.q(myName) + ",\"label\":" + Library.q(myLabel) + ",\"port\":" + myPort + "}";
        }
        if (path.startsWith("/state")) {
            int f = path.indexOf("f=");                  // who is asking - a remote following this device
            if (f > 0) {
                String id = path.substring(f + 2).replaceAll("[^A-Za-z0-9]", "");
                if (!id.isEmpty() && !id.equals(myId)) followers.put(id, System.currentTimeMillis());
            }
            return localState();
        }
        if (path.startsWith("/poke")) {                  // the device this one follows changed something - ask now
            final Peer p = remote;
            if (p != null) POOL.execute(new Runnable() {
                @Override
                public void run() {
                    fetch(p);
                }
            });
            return "{\"ok\":true}";
        }
        if (path.startsWith("/hand")) {                  // the other device takes the music: our queue + spot, and we stop
            final String[] out = {"{}"};
            onMain(new Runnable() {
                @Override
                public void run() {
                    PlayerService p = PlayerService.instance;
                    if (p != null) {
                        out[0] = p.handJson();
                        p.pause();
                    }
                }
            });
            return out[0];
        }
        if (path.startsWith("/take")) return "{\"ok\":" + takeHere(body) + "}";
        if (path.startsWith("/cmd")) return cmdHere(new JSONObject(body));
        if (path.startsWith("/playing")) return playingFrom(new JSONObject(body), from);
        if (path.startsWith("/peek")) return peek();
        if (path.startsWith("/songs")) return Songs.list(app);
        return "{\"ok\":false}";
    }

    /**
     * The bars on the remote: it has no sound of its own to read, so this device sends it the ring's readings
     * (Viz - its own player's sound) as they come: one line every 30 ms, for as long as the remote keeps the line open.
     */
    private static void vizStream(Socket s) {
        try {
            OutputStream os = s.getOutputStream();
            os.write("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nConnection: close\r\n\r\n".getBytes("UTF-8"));
            boolean mic = app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
            long end = System.currentTimeMillis() + 3 * 3600 * 1000L;
            while (System.currentTimeMillis() < end) {
                os.write(((mic ? Viz.read() : "x") + "\n").getBytes("UTF-8"));
                os.flush();
                pause(30);
            }
        } catch (Exception ignored) {                   // the remote closed it
        } finally {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    /** what this device is playing, with its name */
    private static String localState() {
        final String[] out = {"{}"};
        onMain(new Runnable() {
            @Override
            public void run() {
                PlayerService p = PlayerService.instance;
                if (p != null) out[0] = p.stateJson();
            }
        });
        String s = out[0];
        return s.length() > 2 ? "{\"dev\":" + Library.q(myName) + "," + s.substring(1) : "{\"dev\":" + Library.q(myName) + "}";
    }

    /** the music comes to this device: the queue + the spot another device handed over */
    private static boolean takeHere(final String json) {
        if (remote != null) {                            // it was the remote of another device - now it plays itself
            remote = null;
            remoteState = "{}";
            gone();
            info();
        }
        if (PlayerService.instance == null) {
            try {
                app.startService(new Intent(app, PlayerService.class));
            } catch (Exception e) {
                return false;                            // Android does not let it start now (app closed in the background)
            }
            for (int i = 0; i < 40 && PlayerService.instance == null; i++) pause(100);
            if (PlayerService.instance == null) return false;
        }
        final boolean[] ok = {false};
        onMain(new Runnable() {
            @Override
            public void run() {
                PlayerService p = PlayerService.instance;
                if (p != null) ok[0] = p.takeHand(json);
            }
        });
        return ok[0];
    }


    private static void pushOwn() {
        onMain(new Runnable() {
            @Override
            public void run() {
                PlayerService p = PlayerService.instance;
                if (p != null) push(p.stateJson());
            }
        });
    }

    /** a button pressed on the remote */
    private static String cmdHere(final JSONObject o) {
        String c = o.optString("c");
        if (c.equals("fav")) {                          // hearted on the remote - hearted here too
            Favs.set(app, o.optString("key"), o.optBoolean("on"));
            MainActivity.page("window.loadFavs&&loadFavs()");
            favChanged();                                // any other device following this one
            return "{\"ok\":true}";
        }
        if (c.equals("ring")) {
            RingClock.set(o.optString("clock"));
            pushOwn();
            return "{\"ok\":true}";
        }
        if (c.equals("vol")) {
            AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return "{\"ok\":false}";
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    o.optInt("d") > 0 ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, 0);
            return "{\"ok\":true,\"vol\":" + am.getStreamVolume(AudioManager.STREAM_MUSIC)
                    + ",\"max\":" + am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) + "}";
        }
        PlayerService.run(app, new PlayerService.Job() {
            @Override
            public void run(PlayerService p) {
                String c = o.optString("c");
                switch (c) {
                    case "toggle": p.toggle(); break;
                    case "pause": p.pause(); break;
                    case "resume": p.play(); break;
                    case "next": p.next(false); break;
                    case "prev": p.prev(); break;
                    case "seek": p.seek(o.optInt("ms")); break;
                    case "shuffle": p.setShuffle(o.optBoolean("on")); break;
                    case "repeat": p.setRepeat(o.optString("r", "off")); break;
                    case "unqueue": p.unqueue(o.optInt("n", -1)); break;
                    case "jump": p.jump(o.optInt("n", -1), o.optString("key")); break;
                    case "enqueue": p.enqueue(o.optString("key"), o.optBoolean("first")); break;
                    case "play": {
                        JSONArray a = o.optJSONArray("keys");
                        List<String> keys = new ArrayList<>();
                        if (a != null) for (int i = 0; i < a.length(); i++) keys.add(a.optString(i));
                        if (!keys.isEmpty()) p.setQueue(keys, o.optInt("i"), o.optBoolean("shuffle"));
                        break;
                    }
                    default: break;
                }
            }
        });
        return "{\"ok\":true}";
    }

    // ---------------------------------------------------------------- finding the other devices

    /** look for the other devices (the list sheet is open); answers come in through info() */
    static void scan() {
        if (app == null) return;
        if (scanning) {
            info();
            return;
        }
        scanning = true;
        info();
        for (final Peer p : new ArrayList<>(seen.values())) {     // the ones seen before: asked straight away
            POOL.execute(new Runnable() {
                @Override
                public void run() {
                    if (!probe(p.host, p.port)) {
                        Peer now = seen.get(p.id);
                        if (now != null && now.host.equals(p.host) && (remote == null || !remote.id.equals(p.id)))
                            seen.remove(p.id);
                        info();
                    }
                }
            });
        }
        POOL.execute(new Runnable() {             // and every address on this Wi-Fi, in case Android's discovery misses it
            @Override
            public void run() {
                sweep();
            }
        });
        final NsdManager m = nsd();
        final NsdManager.DiscoveryListener dl = new NsdManager.DiscoveryListener() {
            @Override public void onStartDiscoveryFailed(String t, int e) { }
            @Override public void onStopDiscoveryFailed(String t, int e) { }
            @Override public void onDiscoveryStarted(String t) { }
            @Override public void onDiscoveryStopped(String t) { }
            @Override public void onServiceLost(NsdServiceInfo si) { }
            @Override
            public void onServiceFound(NsdServiceInfo si) {
                if (si.getServiceName() != null && si.getServiceName().endsWith(" " + myId.substring(0, 4))) return;   // itself
                synchronized (toResolve) {
                    toResolve.add(si);
                }
                resolveNext();
            }
        };
        try {
            m.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, dl);
        } catch (Exception ignored) {
        }
        MAIN.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    m.stopServiceDiscovery(dl);
                } catch (Exception ignored) {
                }
                scanning = false;
                info();
            }
        }, 6000);
    }

    /**
     * the backup way to find the other device: knock on port 47067 of every address next to this one on the Wi-Fi
     * (x.x.x.1 - .254, 32 at a time, 0.4 s each - about 3 s); the ones that answer are asked who they are (/hello)
     */
    private static void sweep() {
        List<String> bases = new ArrayList<>();
        final List<String> mine = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || !a.isSiteLocalAddress()) continue;
                    String ip = a.getHostAddress();
                    mine.add(ip);
                    String base = ip.substring(0, ip.lastIndexOf('.') + 1);
                    if (!bases.contains(base)) bases.add(base);
                }
            }
        } catch (Exception ignored) {
        }
        ExecutorService knock = Executors.newFixedThreadPool(32);
        for (String base : bases) {
            for (int i = 1; i < 255; i++) {
                final String host = base + i;
                if (mine.contains(host)) continue;
                knock.execute(new Runnable() {
                    @Override
                    public void run() {
                        Socket s = new Socket();
                        boolean open = false;
                        try {
                            s.connect(new InetSocketAddress(host, PORT), 400);
                            open = true;
                        } catch (Exception ignored) {
                        } finally {
                            try {
                                s.close();
                            } catch (IOException ignored) {
                            }
                        }
                        if (open) probe(host, PORT);
                    }
                });
            }
        }
        knock.shutdown();
    }

    /** Android resolves one found device at a time */
    private static void resolveNext() {
        final NsdServiceInfo si;
        synchronized (toResolve) {
            if (resolving || toResolve.isEmpty()) return;
            resolving = true;
            si = toResolve.remove(0);
        }
        try {
            nsd().resolveService(si, new NsdManager.ResolveListener() {
                @Override
                public void onResolveFailed(NsdServiceInfo i, int e) {
                    done();
                }

                @Override
                public void onServiceResolved(final NsdServiceInfo i) {
                    final InetAddress a = i.getHost();
                    final int port = i.getPort();
                    if (a != null) POOL.execute(new Runnable() {
                        @Override
                        public void run() {
                            probe(a.getHostAddress(), port);
                        }
                    });
                    done();
                }

                private void done() {
                    synchronized (toResolve) {
                        resolving = false;
                    }
                    resolveNext();
                }
            });
        } catch (Exception e) {
            synchronized (toResolve) {
                resolving = false;
            }
        }
    }

    /** is Carmen Musicum (signed with the same key) answering there? */
    private static boolean probe(String host, int port) {
        if (host == null || host.isEmpty()) return false;
        Peer t = new Peer();
        t.host = host;
        t.port = port;
        String r = call(t, "GET", "/hello", null, 1500);
        if (r == null) {
            Pair.knock(host, port);       // not paired with this one: is its "Pair a device" window open?
            return false;
        }
        try {
            JSONObject o = new JSONObject(r);
            t.id = o.optString("id");
            t.name = o.optString("name", "Device");
            t.label = o.optString("label");
            if (t.id.isEmpty() || t.id.equals(myId)) return false;
            seen.put(t.id, t);
            savePeers();
            info();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** pairing done: that device joins the list; with a new key the ones known before are gone (pair them again) */
    static void pairedWith(String id, String name, String label, String host, int port, boolean newKey) {
        if (newKey) seen.clear();
        Peer p = new Peer();
        p.id = id;
        p.name = name;
        p.label = label;
        p.host = host;
        p.port = port;
        seen.put(id, p);
        savePeers();
        info();
    }

    /** unpaired from everything */
    static void forgetAll() {
        seen.clear();
        savePeers();
        info();
    }

    static void savePeers() {
        try {
            JSONArray a = new JSONArray();
            for (Peer p : seen.values()) {
                JSONObject o = new JSONObject();
                o.put("id", p.id);
                o.put("name", p.name);
                o.put("label", p.label);
                o.put("host", p.host);
                o.put("port", p.port);
                a.put(o);
            }
            app.getSharedPreferences("connect", Context.MODE_PRIVATE).edit().putString("peers", a.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    /** the list for the page: this device, the ones found, which one plays */
    static String infoJson() {
        StringBuilder b = new StringBuilder("{\"me\":").append(Library.q(myName))
                .append(",\"remote\":").append(Library.q(remote == null ? "" : remote.id))
                .append(",\"scanning\":").append(scanning).append(",\"devs\":[");
        boolean first = true;
        for (Peer p : seen.values()) {
            if (!first) b.append(',');
            first = false;
            b.append("{\"id\":").append(Library.q(p.id)).append(",\"name\":").append(Library.q(p.name)).append(",\"label\":").append(Library.q(p.label)).append('}');
        }
        return b.append("]}").toString();
    }

    private static void info() {
        MainActivity.page("window.onConnect&&onConnect(" + infoJson() + ")");
    }

    private static void note(String text) {
        LinkLog.add(text);
        MainActivity.page("typeof toast==='function'&&toast(" + Library.q(text) + ")");
    }

    // ---------------------------------------------------------------- this device as the remote

    /** play on another device (id), or here again (id empty) */
    static void use(final String id) {
        if (app == null) return;
        CMD.execute(new Runnable() {
            @Override
            public void run() {
                if (id == null || id.isEmpty()) {
                    here();
                    return;
                }
                final Peer p = seen.get(id);
                if (p == null) {
                    note("Can't see that device now - open Carmen Musicum on it");
                    return;
                }
                Peer was = remote;
                if (was != null && was.id.equals(p.id)) {
                    info();
                    return;
                }
                String hand = was != null ? call(was, "GET", "/hand", null, 4000) : localHand();
                boolean give = hand != null && hasSong(hand);
                /* this device paused and the other one already playing - just become its remote (its music stays) */
                if (give && was == null && !playingIn(hand)) {
                    String there = call(p, "GET", "/state", null, 2500);
                    if (there != null && there.contains("\"playing\":true")) give = false;
                }
                if (give) {
                    String r = call(p, "POST", "/take", hand, 6000);
                    if (r == null || !r.contains("\"ok\":true")) {
                        note("The " + p.name.toLowerCase(Locale.ROOT) + " didn't take it - is Carmen Musicum open on it?");
                        if (was != null) call(was, "POST", "/cmd", "{\"c\":\"toggle\"}", 2500);   // the one that stopped plays on
                        return;
                    }
                    if (was == null) onMain(new Runnable() {     // it plays there now - this device goes quiet
                        @Override
                        public void run() {
                            PlayerService s = PlayerService.instance;
                            if (s != null) s.pause();
                        }
                    });
                }
                byItself = false;                        // picked in the Play on sheet - a real remote
                remote = p;
                fails = 0;
                followAt = System.currentTimeMillis();
                remoteState = "{\"remote\":" + Library.q(p.name) + "}";
                info();
                fetch(p);
                poll(p);
                note("Playing on the " + p.name.toLowerCase(Locale.ROOT));
            }
        });
    }

    /** A press on THIS device's own buttons (widget, lock screen, headphones, the app) while it follows the other one
     *  by itself. false = not that case - the press goes on as before. c = "toggle" / "resume" / "next" / "prev": music
     *  PAUSED there comes here (its song + spot) and plays; music PLAYING there - the press works it there, as before (the
     *  pause button pauses it there). c = "song" (a song tapped here): it plays here and the other one stops. here = what
     *  this device does after (play, next, back, the tapped song). */
    static boolean ownPress(final String c, final Runnable here) {
        final Peer p = remote;
        if (p == null || !byItself) return false;
        CMD.execute(new Runnable() {
            @Override
            public void run() {
                if (remote != p) return;
                boolean song = c.equals("song");
                if (!song) {
                    String st = call(p, "GET", "/state", null, 2500);     // asked now - never an old answer
                    if (st != null && st.contains("\"playing\":true")) {
                        if (!c.equals("resume")) cmd(c);
                        return;
                    }
                }
                String hand = call(p, "GET", "/hand", null, 4000);       // it stops there and hands over its song + spot
                if (remote != p) return;
                remote = null;
                remoteState = "{}";
                gone();
                boolean took = false;
                if (!song && hand != null && hasSong(hand)) {
                    try {
                        JSONObject o = new JSONObject(hand);
                        if (c.equals("toggle") || c.equals("resume")) o.put("playing", true);
                        took = takeHere(o.toString());
                    } catch (Exception ignored) {
                    }
                }
                LinkLog.add("pressed here (" + c + ") - the " + p.name.toLowerCase(Locale.ROOT) + "'s music " + (took ? "came here" : "stopped there"));
                boolean played = took && (c.equals("toggle") || c.equals("resume"));
                if (here != null && !played) onMain(here);
                pushLocal();
                info();
            }
        });
        return true;
    }

    /** the music comes back to this device from the one it was the remote of */
    private static void here() {
        final Peer p = remote;
        if (p == null) {
            info();
            return;
        }
        String hand = call(p, "GET", "/hand", null, 4000);
        remote = null;
        remoteState = "{}";
        gone();
        if (hand != null && hasSong(hand)) takeHere(hand);
        pushLocal();
        info();
        note("Playing on this " + myName.toLowerCase(Locale.ROOT));
    }

    private static String localHand() {
        final String[] out = {null};
        onMain(new Runnable() {
            @Override
            public void run() {
                PlayerService p = PlayerService.instance;
                if (p != null) out[0] = p.handJson();
            }
        });
        return out[0];
    }

    private static boolean playingIn(String hand) {
        try {
            return new JSONObject(hand).optBoolean("playing");
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean hasSong(String hand) {
        try {
            JSONObject o = new JSONObject(hand);
            JSONArray order = o.optJSONArray("order");
            return (order != null && order.length() > 0) || !o.optString("extra").isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    /** the page asks "what is playing?" - on the remote, the other device answers (comes in through onNative) */
    static void ask() {
        final Peer p = remote;
        if (p == null || asking) return;
        asking = true;
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    fetch(p);
                } finally {
                    asking = false;
                }
            }
        });
    }

    private static void fetch(Peer p) {
        String r = call(p, "GET", "/state?f=" + myId, null, 2500);   // + who asks, so it can poke this device
        if (remote != p) return;
        if (r == null) {
            if (++fails >= 4) {                          // ~8 s without an answer: the music is lost - back to this device
                remote = null;
                remoteState = "{}";
                gone();
                note("Lost the " + p.name.toLowerCase(Locale.ROOT) + " - back on this " + myName.toLowerCase(Locale.ROOT));
                pushLocal();
                info();
            }
            return;
        }
        fails = 0;
        String s = r.trim();
        if (noSong(s) && System.currentTimeMillis() - followAt > 15000) {
            remote = null;
            remoteState = "{}";
            gone();
            note("The " + p.name.toLowerCase(Locale.ROOT) + " has no song open - back on this " + myName.toLowerCase(Locale.ROOT));
            pushLocal();
            info();
            return;
        }
        takeFav(s);                                      // the playing device's heart
        try { RingClock.follow(new JSONObject(s)); } catch (Exception e) { }
        remoteState = "{\"remote\":" + Library.q(p.name) + ",\"gotAt\":" + System.currentTimeMillis() + (s.length() > 2 ? "," + s.substring(1) : "}");
        push(remoteState);
        final String st = s;
        MAIN.post(new Runnable() {                       // this device's notification, lock screen and widget show it
            @Override
            public void run() {
                PlayerService ps = PlayerService.instance;
                if (ps != null && remote != null) ps.remoteState(st);
            }
        });
    }

    /** the playing device's heart for its song - this remote shows (and keeps) the same */

    private static boolean noSong(String s) {
        try {
            return new JSONObject(s).optString("key").isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    private static void takeFav(String s) {
        try {
            JSONObject o = new JSONObject(s);
            String k = o.optString("key");
            if (k.isEmpty() || !o.has("fav")) return;   // an older version there - no heart in its answer
            boolean on = o.optBoolean("fav");
            if (on == Favs.has(app, k)) {
                if (k.equals(favHoldKey)) favHoldUntil = 0;   // they agree - the hold is done
                return;
            }
            if (k.equals(favHoldKey) && System.currentTimeMillis() < favHoldUntil) return;   // this remote's own tap, not there yet
            Favs.set(app, k, on);
            MainActivity.page("window.loadFavs&&loadFavs()");
        } catch (Exception ignored) {
        }
    }

    /** a heart tapped on this remote - the other device's next answer may still be from before it */
    static void heldFav(String key) {
        favHoldKey = key == null ? "" : key;
        favHoldUntil = System.currentTimeMillis() + 4000;
    }

    /** this device's heart changed - the devices that asked /state in the last 20 s ask again now */
    static void favChanged() {
        long now = System.currentTimeMillis();
        for (Map.Entry<String, Long> e : followers.entrySet()) {
            if (now - e.getValue() > 20000) {
                followers.remove(e.getKey());
                continue;
            }
            final Peer p = seen.get(e.getKey());
            if (p == null || p.host.isEmpty()) continue;
            POOL.execute(new Runnable() {
                @Override
                public void run() {
                    call(p, "POST", "/poke", "{}", 1500);
                }
            });
        }
    }

    /** back to this device's own song on its notification, lock screen and widget */
    private static void gone() {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                PlayerService ps = PlayerService.instance;
                if (ps != null) ps.remoteGone();
            }
        });
    }

    /** while this device is the remote, it asks the other one what is playing every 2.5 s - with the app off screen too,
     *  so the widget and the lock screen keep up */
    private static void poll(final Peer p) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                while (remote == p) {
                    pause(remoteState.contains("\"playing\":true") ? 2500 : 10000);
                    if (remote == p) fetch(p);
                }
            }
        }, "connect-poll");
        t.setDaemon(true);
        t.start();
    }

    // ---------------------------------------------------------------- the ring's readings from the other device

    private static volatile String remoteViz = "";
    private static volatile long vizAskedAt;
    private static volatile Thread vizThread;

    /** the page's ring asks for a reading (on the remote): the newest from the other device; "" = none yet */
    static String viz() {
        vizAskedAt = System.currentTimeMillis();
        final Peer p = remote;
        if (p == null) return "x";
        if (vizThread == null) {
            synchronized (Connect.class) {
                if (vizThread == null) {
                    Thread t = new Thread(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                vizRead(p);
                            } finally {
                                vizThread = null;
                            }
                        }
                    }, "connect-viz");
                    t.setDaemon(true);
                    vizThread = t;
                    t.start();
                }
            }
        }
        return remoteViz;
    }

    /** one open line to the other device's /vizstream while the ring is asking (stops 3 s after the last ask) */
    private static void vizRead(Peer p) {
        while (remote == p && System.currentTimeMillis() - vizAskedAt < 3000) {
            Socket s = new Socket();
            try {
                s.setTcpNoDelay(true);
                s.connect(new InetSocketAddress(p.host, p.port), 2500);
                s.setSoTimeout(4000);
                OutputStream os = s.getOutputStream();
                os.write(("GET /vizstream HTTP/1.1\r\nHost: " + p.host + "\r\nX-Carmen: " + Pair.auth("GET", "/vizstream")
                        + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                os.flush();
                InputStream in = new BufferedInputStream(s.getInputStream());
                String status = readLine(in), h;
                if (status == null || !status.contains(" 200")) throw new IOException("refused");
                while ((h = readLine(in)) != null && !h.isEmpty()) { }
                String line;
                while ((line = readLine(in)) != null && remote == p && System.currentTimeMillis() - vizAskedAt < 3000) remoteViz = line;
            } catch (Exception e) {
                pause(1000);                             // lost for a moment - try again while still asked
            } finally {
                try {
                    s.close();
                } catch (IOException ignored) {
                }
            }
        }
        remoteViz = "";
    }

    /** a button on this remote: sent to the device that plays, then its new state is shown (as JSON - every call goes
     *  through cmd(c, extras...), so a one-word button like "toggle" is never sent as a bare word) */
    private static void cmdJson(final String json) {
        final Peer p = remote;
        if (p == null) return;
        CMD.execute(new Runnable() {
            @Override
            public void run() {
                String r = call(p, "POST", "/cmd", json, 2500);
                if (r != null && json.contains("\"vol\"")) {
                    try {
                        JSONObject o = new JSONObject(r);
                        note(p.name + " volume " + o.optInt("vol") + " of " + o.optInt("max"));
                    } catch (Exception ignored) {
                    }
                    return;
                }
                pause(180);                              // the player there catches up first
                fetch(p);
            }
        });
    }

    static void cmd(String c, Object... kv) {
        try {
            JSONObject o = new JSONObject();
            o.put("c", c);
            for (int i = 0; i + 1 < kv.length; i += 2) o.put(String.valueOf(kv[i]), kv[i + 1]);
            cmdJson(o.toString());
        } catch (Exception ignored) {
        }
    }

    private static void push(String json) {
        PlayerService.Listener l = PlayerService.listener;
        if (l != null) l.onState(json);
    }

    private static void pushLocal() {
        onMain(new Runnable() {
            @Override
            public void run() {
                PlayerService p = PlayerService.instance;
                push(p != null ? p.stateJson() : "{}");
            }
        });
    }

    private static volatile boolean opening;
    private static volatile long lastScanAt;
    private static String lastKey = "";
    private static boolean lastPlaying;
    private static long lastT, lastPos;
    private static final ExecutorService NPIO = Executors.newSingleThreadExecutor();

    private static SharedPreferences cp() {
        return app.getSharedPreferences("connect", Context.MODE_PRIVATE);
    }

    /** when this device last did something with its own music (ms) */
    private static long myT() {
        return cp().getLong("np_t", 0);
    }

    /** PlayerService.changed() - this device's own music; a play, pause, seek or new song while playing counts as using it */
    static void localChanged(String key, boolean playing, int pos) {
        if (app == null) return;
        long now = System.currentTimeMillis();
        if (remote != null) {
            lastPlaying = false;
            lastKey = "";
            return;
        }
        boolean act;
        if (playing != lastPlaying) act = true;
        else if (playing && key != null && !key.equals(lastKey)) act = true;
        else act = key != null && key.equals(lastKey) && Math.abs(pos - (lastPos + (lastPlaying ? now - lastT : 0))) > 4000;
        boolean started = playing && !lastPlaying;
        lastKey = key == null ? "" : key;
        lastPlaying = playing;
        lastPos = pos;
        lastT = now;
        if (!act || key == null) return;
        cp().edit().putLong("np_t", now).apply();
        MAIN.removeCallbacks(WRITE_NOW);
        MAIN.postDelayed(WRITE_NOW, 1500);
        favChanged();                                    // the devices following this one ask now - their play / pause shows at once
        if (started) announce();
    }

    /** tell the others this device is playing now */
    private static void announce() {
        if (myPort <= 0) return;
        final String body = "{\"id\":" + Library.q(myId) + ",\"name\":" + Library.q(myName) + ",\"label\":" + Library.q(myLabel) + ",\"port\":" + myPort + "}";
        for (final Peer p : new ArrayList<>(seen.values())) {
            POOL.execute(new Runnable() {
                @Override
                public void run() {
                    LinkLog.add("told the " + p.name.toLowerCase(Locale.ROOT) + " this one plays: " + call(p, "POST", "/playing", body, 1500));
                }
            });
        }
    }

    /** another device started playing: if this one plays nothing (and follows nothing), it becomes that one's remote */
    private static String playingFrom(JSONObject o, String from) {
        String id = o.optString("id");
        if (id.isEmpty() || id.equals(myId) || from == null || from.isEmpty()) return "{\"ok\":false}";
        Peer p = seen.get(id);
        if (p == null) {
            p = new Peer();
            p.id = id;
            seen.put(id, p);
        }

        p.name = o.optString("name", p.name.isEmpty() ? "Device" : p.name);
        p.label = o.optString("label", p.label);
        // through the away door the address stays as it was
        LinkLog.add("the " + p.name.toLowerCase(Locale.ROOT) + " says it plays (" + from + ")");
        if (!from.equals("away")) p.host = from;
        p.port = o.optInt("port", PORT);
        if (remote != null && remote.id.equals(id) && remote != p) { remote.host = p.host; remote.port = p.port; }
        savePeers();
        final Peer fp = p;
        CMD.execute(new Runnable() {
            @Override
            public void run() {
                if (remote == null && !localPlaying()) attach(fp);
                else LinkLog.add("not following it - " + (remote != null ? "already following the " + remote.name.toLowerCase(Locale.ROOT) : "playing here"));
            }
        });
        return "{\"ok\":true}";
    }

    /** "what was this device last on?" - its queue and spot, and when; nothing while it is itself a remote */
    private static String peek() {
        if (remote != null) return "{\"t\":0}";
        String hand = localHand();
        return "{\"t\":" + myT() + ",\"hand\":" + (hand == null ? "{}" : hand) + "}";
    }

    private static boolean localPlaying() {
        final boolean[] out = {false};
        onMain(new Runnable() {
            @Override
            public void run() {
                PlayerService p = PlayerService.instance;
                out[0] = p != null && p.stateJson().contains("\"playing\":true");
            }
        });
        return out[0];
    }

    /** this device becomes the remote of p (the music stays there) */
    private static void attach(Peer p) {
        if (remote != null) return;
        byItself = true;                                 // by itself - play here still plays here (ownPress)
        remote = p;
        Link.remoteOn();
        fails = 0;
        followAt = System.currentTimeMillis();
        remoteState = "{\"remote\":" + Library.q(p.name) + "}";
        info();
        fetch(p);
        poll(p);
        note("Playing on the " + p.name.toLowerCase(Locale.ROOT));
    }

    /** MainActivity.onResume: the app came on screen */
    static void opened() {
        if (app == null || opening || remote != null) return;
        opening = true;
        CMD.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    openCheck(true);
                } catch (Exception ignored) {
                } finally {
                    opening = false;
                }
            }
        });
    }

    private static void openCheck(boolean mayScan) {
        if (remote != null || localPlaying()) return;
        boolean answered = false;
        String best = null;
        long bestT = 0;
        for (Peer p : new ArrayList<>(seen.values())) {
            String st = call(p, "GET", "/state", null, 1500);
            if (st == null) continue;
            answered = true;
            if (st.contains("\"playing\":true")) {
                attach(p);
                return;
            }
            String pk = call(p, "GET", "/peek", null, 3000);
            try {
                JSONObject o = new JSONObject(pk);
                long t = o.optLong("t");
                if (t > bestT && o.optJSONObject("hand") != null) {
                    bestT = t;
                    best = o.getJSONObject("hand").toString();
                }
            } catch (Exception ignored) {
            }
        }
        long now = System.currentTimeMillis();
        if (!answered && mayScan && !seen.isEmpty() && now - lastScanAt > 5 * 60000L) {   // its address may have changed
            lastScanAt = now;
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    scan();
                }
            });
            pause(6500);
            openCheck(false);
            return;
        }
        String[] file = newestFile();
        if (file != null) {
            try {
                long t = Long.parseLong(file[0]);
                if (t > bestT) {
                    bestT = t;
                    best = file[1];
                }
            } catch (Exception ignored) {
            }
        }
        if (best != null && bestT > myT() + 1000) adopt(best, bestT);
    }

    /** the most recent song, here, paused at its spot (where it would be now if it was still playing there) */
    private static void adopt(String hand, long t) {
        try {
            JSONObject o = new JSONObject(hand);
            if (!hasSong(hand)) return;
            JSONArray order = o.optJSONArray("order");
            int i = o.optInt("i", 0);
            String extra = o.optString("extra"), key = !extra.isEmpty() ? extra : order != null && i >= 0 && i < order.length() ? order.optString(i) : "";
            Library.Song s = Library.get(app).byKey.get(key);
            if (s == null) return;
            long pos = o.optLong("pos");
            if (o.optBoolean("playing")) {
                long est = pos + (System.currentTimeMillis() - t);
                if (s.durMs <= 0 || est < s.durMs - 3000) pos = est;
            }
            o.put("pos", Math.max(0, pos));
            o.put("playing", false);
            String here = localHand();
            if (here != null) {
                JSONObject h = new JSONObject(here);
                JSONArray ho = h.optJSONArray("order");
                int hi = h.optInt("i", 0);
                String hx = h.optString("extra"), hk = !hx.isEmpty() ? hx : ho != null && hi >= 0 && hi < ho.length() ? ho.optString(hi) : "";
                if (hk.equals(key) && Math.abs(h.optLong("pos") - pos) < 5000) {
                    cp().edit().putLong("np_t", t).apply();     // already on it
                    return;
                }
            }
            if (takeHere(o.toString())) {
                cp().edit().putLong("np_t", t).apply();
                pushLocal();
            }
        } catch (Exception ignored) {
        }
    }

    private static String npName() {
        return ".nowplaying-" + myName.toLowerCase(Locale.ROOT) + "-" + myId.substring(0, 4) + ".txt";
    }

    /** this device's ".nowplaying" file - its queue and spot, and when (written 1.5 s after a play, pause, seek or new song) */
    private static final Runnable WRITE_NOW = new Runnable() {
        @Override
        public void run() {
            PlayerService p = PlayerService.instance;
            if (p == null || remote != null) return;
            final String text = "{\"t\":" + myT() + ",\"dev\":" + Library.q(myName) + ",\"id\":" + Library.q(myId) + ",\"hand\":" + p.handJson() + "}\n";
            NPIO.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        Uri tree = Importer.tree(app);
                        if (tree == null) return;
                        ContentResolver r = app.getContentResolver();
                        String name = npName(), doc = Importer.names(app, tree, Importer.rootDoc(app)).get(name);
                        Uri target = doc != null ? DocumentsContract.buildDocumentUriUsingTree(tree, doc)
                                : DocumentsContract.createDocument(r, DocumentsContract.buildDocumentUriUsingTree(tree, Importer.rootDoc(app)), "text/plain", name);
                        if (target == null) return;
                        OutputStream o = r.openOutputStream(target, "wt");
                        try {
                            o.write(text.getBytes("UTF-8"));
                        } finally {
                            o.close();
                        }
                    } catch (Exception ignored) {
                    }
                }
            });
        }
    };

    /** the newest of the OTHER devices' ".nowplaying" files: {time, hand}, or null */
    private static String[] newestFile() {
        try {
            Uri tree = Importer.tree(app);
            if (tree == null) return null;
            ContentResolver r = app.getContentResolver();
            String mine = npName(), best = null;
            long bestT = 0;
            for (Map.Entry<String, String> e : Importer.names(app, tree, Importer.rootDoc(app)).entrySet()) {
                String n = e.getKey();
                if (!n.startsWith(".nowplaying-") || !n.endsWith(".txt") || n.equals(mine)) continue;
                try {
                    InputStream in = r.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, e.getValue()));
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    try {
                        byte[] buf = new byte[65536];
                        int k;
                        while ((k = in.read(buf)) > 0) bo.write(buf, 0, k);
                    } finally {
                        in.close();
                    }
                    JSONObject o = new JSONObject(bo.toString("UTF-8").trim());
                    long t = o.optLong("t");
                    if (t > bestT && o.optJSONObject("hand") != null) {
                        bestT = t;
                        best = o.getJSONObject("hand").toString();
                    }
                } catch (Exception ignored) {
                }
            }
            return best == null ? null : new String[]{String.valueOf(bestT), best};
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- plumbing

    static String call(Peer p, String method, String path, String body, int ms) {
        if (Away.skip(p)) return Away.call(p, method, path, body, ms);
        Socket s = new Socket();
        boolean reached = false;
        try {
            s.setTcpNoDelay(true);
            s.connect(new InetSocketAddress(p.host, p.port), ms);
            s.setSoTimeout(ms + 2000);
            reached = true;
            byte[] b = body == null ? new byte[0] : body.getBytes("UTF-8");
            OutputStream os = s.getOutputStream();
            os.write((method + " " + path + " HTTP/1.1\r\nHost: " + p.host + "\r\nX-Carmen: " + Pair.auth(method, path)
                    + "\r\nX-Id: " + myId + "\r\nContent-Type: application/json\r\nContent-Length: " + b.length
                    + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
            os.write(b);
            os.flush();
            InputStream in = new BufferedInputStream(s.getInputStream());
            String status = readLine(in);
            if (status == null || !status.contains(" 200")) return null;
            int len = -1;
            String h;
            while ((h = readLine(in)) != null && !h.isEmpty()) {
                if (h.toLowerCase(Locale.ROOT).startsWith("content-length:")) len = Integer.parseInt(h.substring(15).trim());
            }
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((len < 0 || bo.size() < len) && (n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        } catch (Exception e) {
            // it opened the door - only slow, not gone: no detour
            if (reached) return null;
            LinkLog.lanFailed(p, path);
            return Away.after(p, method, path, body, ms);
        } finally {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
            if (b.size() > 8192) break;
        }
        if (c < 0 && b.size() == 0) return null;
        return b.toString("UTF-8");
    }

    /** run on the main thread (where the player lives) and wait for it, up to 3 s */
    private static void onMain(final Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            r.run();
            return;
        }
        final CountDownLatch done = new CountDownLatch(1);
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                try {
                    r.run();
                } finally {
                    done.countDown();
                }
            }
        });
        try {
            done.await(3, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        }
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }
}
