package app.koko.vpn;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.VpnService;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;

import net.freehaven.tor.control.TorControlConnection;
import org.torproject.jni.TorService;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import hev.htproxy.TProxyService;

public final class KokoService extends VpnService {
    static final String START = "app.koko.vpn.CONNECT", STOP = "app.koko.vpn.DISCONNECT";
    static final int OFF = 0, STARTING = 1, CONNECTED = 2, OFFLINE = 3, STOPPING = 4,
            ERROR = 5, RETRYING = 6;
    private static final String CHANNEL = "koko_vpn";
    private static final int NOTICE = 124;
    private static final String LOCAL4 = "198.18.0.1", LOCAL6 = "fdc4:4b4f:4b4f::1", DNS = "198.18.0.2";
    private static final int MTU = 1500;
    private static final ScheduledThreadPoolExecutor IO = new ScheduledThreadPoolExecutor(1);
    static { IO.setRemoveOnCancelPolicy(true); }

    static final class State {
        final int phase, route, progress;
        final long since, rx, tx;
        final String detail;
        State(int phase, int route, int progress, long since, long rx, long tx, String detail) {
            this.phase = phase; this.route = route; this.progress = progress;
            this.since = since; this.rx = rx; this.tx = tx; this.detail = detail;
        }
        State(int phase, String detail) { this(phase, 0, 0, 0, 0, 0, detail); }
        boolean active() { return phase != OFF && phase != ERROR; }
    }

    static volatile State state = new State(OFF, "");
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean stopping = new AtomicBoolean();
    private final AtomicBoolean networkSwitched = new AtomicBoolean();
    private final Set<Network> physicalNetworks =
            Collections.newSetFromMap(new ConcurrentHashMap<>());

    private volatile TorService tor;
    private volatile boolean destroyed;
    private volatile boolean forwarding;
    private volatile int forwardedPort = -1;
    private boolean bound, started, activated, retried, callbackRegistered;
    private int preferredMode = KokoPrefs.MODE_AUTO;
    private ScheduledFuture<?> timer;
    private ParcelFileDescriptor tun;
    private BridgeRoutes bridges;
    private RoutePolicy policy;
    private long startedAt, firstReady;
    private int failedReads, lastNoticePhase = -1, lastNoticeRoute = -1;

    private final ConnectivityManager.NetworkCallback netCallback =
            new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network network) {
                    boolean hadAny = !physicalNetworks.isEmpty();
                    physicalNetworks.add(network);
                    // Let Android follow the active default physical network cleanly.
                    try { setUnderlyingNetworks(null); } catch (RuntimeException ignored) {}
                    if (hadAny) networkSwitched.set(true);
                }

                @Override public void onLost(Network network) {
                    physicalNetworks.remove(network);
                    try { setUnderlyingNetworks(null); } catch (RuntimeException ignored) {}
                    networkSwitched.set(true);
                }
            };

    private final ServiceConnection binding = new ServiceConnection() {
        public void onServiceConnected(ComponentName name, IBinder binder) {
            tor = ((TorService.LocalBinder) binder).getService();
        }
        public void onServiceDisconnected(ComponentName name) {
            tor = null;
            end("سرویس شبکه متوقف شد. دوباره وصل شو.");
        }
    };

    private static long now() { return SystemClock.elapsedRealtime(); }

    private static String pickSocksBind() {
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            int p = s.getLocalPort();
            if (p > 0 && p <= 65535) return "127.0.0.1:" + p;
        } catch (IOException ignored) {}
        return "auto";
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (STOP.equals(action)) {
            if (started) end(""); else stopSelf();
            return START_NOT_STICKY;
        }
        boolean validStart = action == null || START.equals(action)
                || VpnService.SERVICE_INTERFACE.equals(action);
        if (!validStart) {
            if (started) end(""); else stopSelf();
            return START_NOT_STICKY;
        }
        if (started || stopping.get()) return START_NOT_STICKY;
        started = true;
        preferredMode = KokoPrefs.getPreferredMode(this);
        int initialRoute = resolveInitialRoute();
        state = new State(STARTING, initialRoute, 0, 0, 0, 0, "");
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                NotificationChannel channel = new NotificationChannel(CHANNEL, "اتصال وی‌پی‌ان",
                        NotificationManager.IMPORTANCE_LOW);
                channel.setShowBadge(false);
                nm.createNotificationChannel(channel);
            }
            startForeground(NOTICE, buildNotice(STARTING, initialRoute));
            lastNoticePhase = STARTING;
            lastNoticeRoute = initialRoute;
            IO.execute(() -> openTunnel(initialRoute));
        } catch (RuntimeException e) {
            end("اندروید اجازهٔ اجرای سرویس را نداد.");
        }
        return START_NOT_STICKY;
    }

    private int resolveInitialRoute() {
        if (preferredMode == RoutePolicy.CUSTOM) {
            return KokoPrefs.parsedCustomBridges(this).isEmpty()
                    ? RoutePolicy.SNOW : RoutePolicy.CUSTOM;
        }
        if (preferredMode != KokoPrefs.MODE_AUTO) return preferredMode;
        return KokoPrefs.getLastWorkingRoute(this);
    }

    private PendingIntent showApp() {
        return PendingIntent.getActivity(this, 1, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static String routeLabel(int route) {
        switch (route) {
            case RoutePolicy.SNOW: return "Snowflake";
            case RoutePolicy.OBFS: return "obfs4";
            case RoutePolicy.CUSTOM: return "پل شخصی";
            default: return "مستقیم Tor";
        }
    }

    private Notification buildNotice(int phase, int route) {
        PendingIntent stop = PendingIntent.getService(this, 2,
                new Intent(this, KokoService.class).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String msg;
        if (phase == CONNECTED) {
            msg = "متصل • مسیر: " + routeLabel(route);
        } else if (phase == OFFLINE) {
            msg = "در انتظار اینترنت";
        } else {
            msg = "در حال اتصال • " + routeLabel(route);
        }
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.notice).setColor(0xff32bbae)
                .setCategory(Notification.CATEGORY_SERVICE).setOnlyAlertOnce(true)
                .setOngoing(true).setShowWhen(false).setContentTitle("Koko VPN")
                .setContentText(msg).setContentIntent(showApp())
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .addAction(new Notification.Action.Builder(
                        android.graphics.drawable.Icon.createWithResource(this, R.drawable.notice),
                        "قطع اتصال", stop).build()).build();
    }

    private void registerNetworkMonitor() {
        try {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            if (cm != null && !callbackRegistered) {
                NetworkRequest req = new NetworkRequest.Builder()
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                        .build();
                cm.registerNetworkCallback(req, netCallback);
                callbackRegistered = true;
            }
        } catch (RuntimeException ignored) {}
    }

    private void openTunnel(int initialRoute) {
        if (stopping.get()) return;
        try {
            if (VpnService.prepare(this) != null) {
                end("مجوز اتصال وی‌پی‌ان تأیید نشد.");
                return;
            }
            registerNetworkMonitor();
            Builder builder = new Builder()
                    .setSession("Koko VPN")
                    .setMtu(MTU)
                    .setConfigureIntent(showApp())
                    .addAddress(LOCAL4, 32)
                    .addAddress(LOCAL6, 128)
                    .addRoute("0.0.0.0", 0)
                    .addRoute("::", 0)
                    .addDnsServer(DNS)
                    .addDisallowedApplication(getPackageName())
                    .setMetered(false)
                    .setBlocking(false);

            // Apply user split-tunneling exclusions (local/banking apps bypass Tor).
            for (String pkg : KokoPrefs.getExcludedApps(this)) {
                if (pkg == null || pkg.equals(getPackageName())) continue;
                try {
                    builder.addDisallowedApplication(pkg);
                } catch (PackageManager.NameNotFoundException ignored) {}
            }

            tun = builder.establish();
            if (tun == null) throw new IOException("TUN establish returned null");

            // Use a fixed free loopback port so DisableNetwork 1/0 route switches keep the same port.
            String socksBind = pickSocksBind();
            String torrc = "ClientOnly 1\nSocksPort " + socksBind + " IPv6Traffic IsolateDestAddr\n"
                    + "HTTPTunnelPort 0\nSocksPolicy accept 127.0.0.1\nSocksPolicy reject *\n"
                    + "SafeLogging 1\nAvoidDiskWrites 1\nLog err stderr\n";
            Files.write(TorService.getTorrc(this).toPath(), torrc.getBytes(StandardCharsets.UTF_8));
            bridges = new BridgeRoutes(this);
            startedAt = now();
            policy = new RoutePolicy(initialRoute, startedAt);
            main.post(() -> {
                if (stopping.get()) return;
                try {
                    bound = bindService(new Intent(this, TorService.class), binding, Context.BIND_AUTO_CREATE);
                    if (!bound) end("سرویس Tor شروع نشد.");
                } catch (RuntimeException ex) { end("اجرای سرویس Tor ممکن نشد."); }
            });
            timer = IO.scheduleWithFixedDelay(this::tick, 350, 1000, TimeUnit.MILLISECONDS);
        } catch (Exception | LinkageError e) {
            end("راه‌اندازی وی‌پی‌ان ممکن نشد. مجوز اتصال را بررسی کن.");
        }
    }

    private void forward(int port) throws IOException {
        File file = new File(getCacheDir(), "forward.yml");
        String yaml = "misc:\n  log-level: error\n  task-stack-size: 98304\n"
                + "  connect-timeout: 30000\n  udp-new-timeout: 250\n"
                + "tunnel:\n  mtu: " + MTU + "\n  ipv4: " + LOCAL4 + "\n  ipv6: '" + LOCAL6 + "'\n"
                + "socks5:\n  address: 127.0.0.1\n  port: " + port + "\n  udp: 'udp'\n"
                + "mapdns:\n  address: " + DNS + "\n  port: 53\n"
                + "  network: 100.64.0.0\n  netmask: 255.192.0.0\n  cache-size: 16384\n";
        Files.write(file.toPath(), yaml.getBytes(StandardCharsets.UTF_8));
        forwarding = TProxyService.TProxyStartService(file.getAbsolutePath(), tun.getFd());
        if (!forwarding) throw new IOException("TProxyStartService failed");
        forwardedPort = port;
    }

    private void ensureForwarding(int port) throws IOException {
        if (forwarding && forwardedPort == port && TProxyService.TProxyIsRunning()) return;
        if (forwarding) {
            try { TProxyService.TProxyStopService(); } catch (RuntimeException | LinkageError ignored) {}
            forwarding = false;
            forwardedPort = -1;
        }
        forward(port);
    }

    private boolean networkPresent() {
        if (!physicalNetworks.isEmpty()) return true;
        ConnectivityManager manager = getSystemService(ConnectivityManager.class);
        if (manager == null) return false;
        Network active = manager.getActiveNetwork();
        if (active == null) return false;
        NetworkCapabilities caps = manager.getNetworkCapabilities(active);
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    private void changeRoute(TorControlConnection control, int route) {
        if (preferredMode != KokoPrefs.MODE_AUTO) {
            try {
                bridges.select(control, route);
                policy.select(route, now());
                return;
            } catch (Exception | LinkageError e) {
                if (!stopping.get()) {
                    end("اتصال با مسیر انتخابی (" + routeLabel(route) + ") ممکن نشد.");
                }
                return;
            }
        }
        int candidate = route;
        for (int i = 0; i < 3 && !stopping.get(); i++) {
            try {
                bridges.select(control, candidate);
                policy.select(candidate, now());
                return;
            } catch (Exception | LinkageError ignored) {
                candidate = (candidate == RoutePolicy.SNOW) ? RoutePolicy.OBFS
                        : (candidate == RoutePolicy.OBFS) ? RoutePolicy.DIRECT
                        : RoutePolicy.SNOW;
            }
        }
        if (!stopping.get()) end("مسیر جایگزین در دسترس نبود. دوباره وصل شو.");
    }

    private void tick() {
        if (stopping.get()) return;
        try {
            TorService service = tor;
            TorControlConnection ctl = service == null ? null : service.getTorControlConnection();
            if (ctl == null) {
                if (now() - startedAt > 35_000) end("راه‌اندازی شبکه طول کشید. دوباره وصل شو.");
                return;
            }
            if (service.getSocksPort() <= 0 && now() - startedAt < 12_000) return;

            // Configure initial bridge route BEFORE starting TProxyService so SOCKS port is final.
            if (!activated) {
                activated = true;
                int target = policy.route();
                if (target != RoutePolicy.DIRECT) {
                    changeRoute(ctl, target);
                    publish(new State(STARTING, policy.route(), 0, 0, 0, 0, ""));
                    return;
                }
            }

            Map<String, String> info = ctl.getInfo(Arrays.asList(
                    "status/bootstrap-phase", "status/circuit-established", "net/listeners/socks"));
            int port = RoutePolicy.socksPort(info.get("net/listeners/socks"));
            if (port < 1) {
                // Listener may be briefly reopening right after DisableNetwork 0; wait a tick.
                return;
            }
            if (stopping.get()) return;

            ensureForwarding(port);
            boolean live = TProxyService.TProxyIsRunning();
            if (!live) { end("انتقال ترافیک متوقف شد. دوباره وصل شو."); return; }

            if (networkSwitched.getAndSet(false) && networkPresent()) {
                try { ctl.signal("NEWNYM"); } catch (Exception ignored) {}
            }

            failedReads = 0;
            int progress = RoutePolicy.progress(info.get("status/bootstrap-phase"));
            boolean internet = networkPresent();
            boolean ready = RoutePolicy.ready(internet,
                    "1".equals(info.get("status/circuit-established")), live, progress);
            boolean transportFailed = bridges.consumeTransportError();

            if (policy.stalled(now(), internet, progress, ready, transportFailed)) {
                retried = true;
                int nextRoute = preferredMode == KokoPrefs.MODE_AUTO ? policy.next() : policy.route();
                changeRoute(ctl, nextRoute);
                publish(new State(RETRYING, policy.route(), 0, 0, 0, 0, ""));
                return;
            }

            long[] totals = TProxyService.TProxyGetStats();
            if (ready) {
                if (firstReady == 0) firstReady = now();
                if (preferredMode == KokoPrefs.MODE_AUTO) {
                    KokoPrefs.setLastWorkingRoute(this, policy.route());
                }
            } else {
                firstReady = 0;
            }
            int phase = ready ? CONNECTED : !internet ? OFFLINE : retried ? RETRYING : STARTING;
            publish(new State(phase, policy.route(), progress, firstReady, totals[3], totals[1], ""));
        } catch (Exception | LinkageError e) {
            firstReady = 0;
            if (++failedReads >= 8) end("ارتباط با سرویس شبکه قطع شد. دوباره وصل شو.");
            else publish(new State(STARTING, policy != null ? policy.route() : 0, 0, 0, 0, 0, ""));
        }
    }

    private void publish(State update) {
        if (stopping.get()) return;
        state = update;
        if (lastNoticePhase != update.phase || lastNoticeRoute != update.route) {
            lastNoticePhase = update.phase;
            lastNoticeRoute = update.route;
            try {
                NotificationManager nm = getSystemService(NotificationManager.class);
                if (!stopping.get() && nm != null) {
                    nm.notify(NOTICE, buildNotice(update.phase, update.route));
                }
            } catch (RuntimeException ignored) {}
        }
    }

    private void end(String message) {
        if (!stopping.compareAndSet(false, true)) return;
        state = new State(STOPPING, "");
        if (timer != null) timer.cancel(true);
        new Thread(() -> {
            if (callbackRegistered) {
                try {
                    ConnectivityManager cm = getSystemService(ConnectivityManager.class);
                    if (cm != null) cm.unregisterNetworkCallback(netCallback);
                } catch (RuntimeException ignored) {}
                callbackRegistered = false;
            }
            physicalNetworks.clear();
            try { if (forwarding) TProxyService.TProxyStopService(); }
            catch (RuntimeException | LinkageError ignored) {}
            forwarding = false;
            forwardedPort = -1;
            try { if (tun != null) tun.close(); } catch (IOException ignored) {}
            tun = null;
            try { if (bridges != null) bridges.stop(); } catch (RuntimeException | LinkageError ignored) {}
            main.post(() -> {
                if (bound) {
                    try { unbindService(binding); } catch (IllegalArgumentException ignored) {}
                    bound = false;
                }
                tor = null;
                started = false;
                if (!destroyed) {
                    stopForeground(STOP_FOREGROUND_REMOVE);
                    stopSelf();
                }
                state = new State(message.isEmpty() ? OFF : ERROR, message);
            });
        }, "koko-stop").start();
    }

    @Override public void onRevoke() { end("اندروید اتصال وی‌پی‌ان را لغو کرد."); }

    @Override public void onDestroy() {
        destroyed = true;
        if (started) end("");
        super.onDestroy();
    }
}
