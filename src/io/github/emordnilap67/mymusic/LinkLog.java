package io.github.emordnilap67.mymusic;

import java.net.InetAddress;
import java.net.Socket;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/**
 * THE LINK'S OWN RECORD + FRESH ADDRESSES. The last 200 things the link did - who it told it was playing, what it
 * heard, what it followed, when the Wi-Fi way failed - kept in memory, read at /linklog (the app's key needed). And every call
 * from the other device says who it is (X-Id), so this device always has that device's current Wi-Fi address.
 */
final class LinkLog {
    private static final ArrayDeque<String> LINES = new ArrayDeque<>();

    static synchronized void add(String what) {
        String t = new SimpleDateFormat("MMM d h:mm:ss a", Locale.ROOT).format(new Date());
        LINES.addLast(t + "  " + what);
        while (LINES.size() > 200) LINES.removeFirst();
    }

    static synchronized String all() {
        StringBuilder b = new StringBuilder("#linklog ").append(Connect.myName).append('\n');
        for (String l : LINES) b.append(l).append('\n');
        return b.toString();
    }

    // Connect.handle: a call from the other device over the Wi-Fi - it says where that device is now
    static void heard(String id, Socket s) {
        InetAddress a = s.getInetAddress();
        if (id == null || id.isEmpty() || a == null || !a.isSiteLocalAddress()) return;
        Connect.Peer p = Connect.seen.get(id);
        String now = a.getHostAddress();
        if (p == null || now.equals(p.host)) return;
        add("the " + p.name.toLowerCase(Locale.ROOT) + " is at " + now + " now (was " + p.host + ")");
        p.host = now;
        Connect.savePeers();
    }

    // Connect.call: the Wi-Fi way could not reach the other device - noted (the call then tries through home's address)
    static void lanFailed(Connect.Peer p, String path) {
        add("couldn't reach the " + p.name.toLowerCase(Locale.ROOT) + " at " + p.host + " (" + cut(path) + ")");
    }

    private static String cut(String path) {
        int q = path.indexOf('?');
        return q < 0 ? path : path.substring(0, q);
    }
}