package app.koko.vpn;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only facts reported by the control socket and the TUN forwarder count as connected. */
final class RoutePolicy {
    static final int DIRECT = 0, SNOW = 1, OBFS = 2, CUSTOM = 3;
    private static final Pattern PROGRESS = Pattern.compile("(?:^|\\s)PROGRESS=(\\d{1,3})(?:\\s|$)");
    private static final Pattern LISTENER = Pattern.compile("\"127\\.0\\.0\\.1:(\\d{1,5})\"");
    private int peak;
    private long lastChange;
    private boolean hadNetwork;
    private int route;

    RoutePolicy(int initialRoute, long now) {
        select(initialRoute, now);
    }

    void select(int route, long now) {
        this.route = route;
        this.peak = 0;
        this.lastChange = now;
        this.hadNetwork = false;
    }

    int route() { return route; }

    int next() {
        switch (route) {
            case SNOW: return OBFS;
            case OBFS: return DIRECT;
            case DIRECT:
            case CUSTOM:
            default: return SNOW;
        }
    }

    static int progress(String status) {
        if (status == null) return 0;
        Matcher m = PROGRESS.matcher(status);
        return m.find() ? Math.min(100, Integer.parseInt(m.group(1))) : 0;
    }

    static int socksPort(String value) {
        if (value == null) return -1;
        Matcher m = LISTENER.matcher(value);
        if (!m.find()) return -1;
        int n = Integer.parseInt(m.group(1));
        return n > 0 && n <= 65535 ? n : -1;
    }

    static boolean ready(boolean network, boolean circuit, boolean forwarder, int progress) {
        return network && circuit && forwarder && progress == 100;
    }

    boolean stalled(long now, boolean network, int progress, boolean ready) {
        return stalled(now, network, progress, ready, false);
    }

    boolean stalled(long now, boolean network, int progress, boolean ready, boolean transportFailed) {
        // A confirmed transport failure should trigger failover after 3 seconds.
        if (transportFailed && network && !ready && now - lastChange >= 3_000L) {
            return true;
        }
        // Ignore early bootstrap/cache progress below 30% when deciding whether
        // meaningful transport progress has occurred.
        if (!network || !hadNetwork || ready || (progress >= 30 && progress > peak)) {
            lastChange = now;
            peak = progress;
        }
        hadNetwork = network;
        long wait;
        if (route == DIRECT) wait = 15_000L;
        else if (route == OBFS) wait = 35_000L;
        else wait = 45_000L; // SNOW and CUSTOM
        // Grant grace time only after real network progress (past local cache stages).
        if (progress >= 30 && progress < 100) wait += 20_000L;
        return network && !ready && now - lastChange >= wait;
    }
}
