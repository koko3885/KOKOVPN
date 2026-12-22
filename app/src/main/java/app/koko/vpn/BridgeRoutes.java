package app.koko.vpn;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

import IPtProxy.Controller;
import IPtProxy.IPtProxy;
import IPtProxy.OnTransportEvents;
import net.freehaven.tor.control.TorControlConnection;

/** Client-only transports with clean Tor reset, failure detection, and custom bridge support. */
final class BridgeRoutes {
    private final Context app;
    private static Controller controller; // Go expects one controller per process
    private static final AtomicBoolean transportErrored = new AtomicBoolean(false);
    private String running;

    BridgeRoutes(Context context) { app = context.getApplicationContext(); }

    boolean consumeTransportError() {
        return transportErrored.getAndSet(false);
    }

    private Controller getController() throws Exception {
        if (controller == null) {
            File dir = new File(app.getNoBackupFilesDir(), "relay");
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Relay dir failed");
            go.Seq.setContext(app);
            controller = new Controller(dir.getAbsolutePath(), false, false, "ERROR",
                    new OnTransportEvents() {
                        public void connected(String name) { transportErrored.set(false); }
                        public void error(String name, Exception e) { transportErrored.set(true); }
                        public void stopped(String name, Exception e) {
                            if (e != null) transportErrored.set(true);
                        }
                    });
        }
        return controller;
    }

    private List<String> bundledEntries(String transport) throws Exception {
        StringBuilder json = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                app.getAssets().open("transports.json"), StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null;) json.append(line);
        }
        JSONArray arr = new JSONObject(json.toString()).getJSONArray(transport);
        ArrayList<String> list = new ArrayList<>(arr.length());
        for (int i = 0; i < arr.length(); i++) list.add(arr.getString(i));
        return list;
    }

    private static String optionOrEmpty(String line, String field) {
        String prefix = field + "=";
        for (String part : line.split("\\s+")) {
            if (part.startsWith(prefix)) return part.substring(prefix.length());
        }
        return "";
    }

    private static String detectMethod(String bridgeLine) {
        String first = bridgeLine.trim().split("\\s+")[0].toLowerCase(Locale.US);
        if (first.matches("[a-z][a-z0-9_\\-]{1,20}")) return first;
        return ""; // Plain vanilla bridge (IP:port)
    }

    void select(TorControlConnection connection, int mode) throws Exception {
        transportErrored.set(false);
        // Pause Tor networking briefly so stale circuits/bootstrap state flush immediately.
        connection.setConf(Collections.singletonList("DisableNetwork 1"));
        try {
            if (mode == RoutePolicy.DIRECT) {
                connection.resetConf(Arrays.asList("UseBridges", "ClientTransportPlugin", "Bridge"));
                stop();
                return;
            }

            final String method;
            final List<String> lines;
            if (mode == RoutePolicy.CUSTOM) {
                List<String> custom = KokoPrefs.parsedCustomBridges(app);
                if (custom.isEmpty()) throw new IOException("No custom bridges configured");
                method = detectMethod(custom.get(0));
                lines = new ArrayList<>();
                for (String b : custom) {
                    if (method.isEmpty() || detectMethod(b).equals(method)) lines.add(b);
                }
                if (lines.isEmpty()) lines.add(custom.get(0));
            } else {
                method = mode == RoutePolicy.SNOW ? IPtProxy.Snowflake : IPtProxy.Obfs4;
                lines = bundledEntries(method);
            }

            if (method.isEmpty()) {
                // Vanilla bridges without pluggable transport
                stop();
                ArrayList<String> config = new ArrayList<>();
                config.add("UseBridges 1");
                for (String line : lines) config.add("Bridge " + line);
                connection.resetConf(Collections.singletonList("ClientTransportPlugin"));
                connection.setConf(config);
                return;
            }

            Controller c = getController();
            if (IPtProxy.Snowflake.equals(method)) {
                String options = lines.get(0);
                c.setSnowflakeBrokerUrl(optionOrEmpty(options, "url"));
                c.setSnowflakeIceServers(optionOrEmpty(options, "ice"));
                c.setSnowflakeFrontDomains(optionOrEmpty(options, "fronts"));
                c.setSnowflakeAmpCacheUrl(optionOrEmpty(options, "ampcache"));
                c.setSnowflakeSqsUrl(optionOrEmpty(options, "sqs"));
                c.setSnowflakeSqsCreds(optionOrEmpty(options, "sqscreds"));
            }

            if (method.equals(running)) stop();
            c.start(method, "");
            try {
                long port = c.port(method);
                if (port <= 0 || port > 65535) throw new IOException("Invalid transport port");
                ArrayList<String> config = new ArrayList<>();
                config.add("UseBridges 1");
                config.add("ClientTransportPlugin " + method + " socks5 127.0.0.1:" + port);
                for (String line : lines) config.add("Bridge " + line);
                connection.setConf(config);
            } catch (Exception ex) {
                try { c.stop(method); } catch (Exception ignored) {}
                throw ex;
            }
            stop();
            running = method;
        } finally {
            try {
                connection.setConf(Collections.singletonList("DisableNetwork 0"));
            } catch (Exception ignored) {}
        }
    }

    void stop() {
        if (running != null && controller != null) {
            try {
                controller.stop(running);
            } catch (Exception ignored) {}
            running = null;
        }
    }
}
