package app.koko.vpn;

import static org.junit.Assert.*;
import org.junit.Test;

public class RoutePolicyTest {
    @Test public void needsLiveTransportCircuitAndNetwork() {
        for (int i = 0; i < 16; i++) {
            assertEquals(i == 15, RoutePolicy.ready((i & 1) != 0, (i & 2) != 0, (i & 4) != 0,
                    (i & 8) != 0 ? 100 : 95));
        }
    }

    @Test public void usesActualBootstrapReport() {
        assertEquals(0, RoutePolicy.progress(null));
        assertEquals(5, RoutePolicy.progress("NOTICE BOOTSTRAP PROGRESS=5 TAG=conn"));
        assertEquals(100, RoutePolicy.progress("NOTICE BOOTSTRAP PROGRESS=100 TAG=done"));
        assertEquals(0, RoutePolicy.progress("PROGRESS=1foo"));
    }

    @Test public void rejectsExternalProxyListeners() {
        assertEquals(41611, RoutePolicy.socksPort("\"127.0.0.1:41611\""));
        assertEquals(-1, RoutePolicy.socksPort("\"127.0.0.1:65536\""));
        assertEquals(-1, RoutePolicy.socksPort("\"0.0.0.0:1080\""));
        assertEquals(-1, RoutePolicy.socksPort(null));
    }

    @Test public void fastDirectFailoverAndOfflineStability() {
        RoutePolicy p = new RoutePolicy(RoutePolicy.DIRECT, 0);
        assertFalse(p.stalled(100_000, false, 0, false));
        assertFalse(p.stalled(150_000, true, 0, false));
        assertFalse(p.stalled(164_900, true, 15, false));
        assertTrue(p.stalled(165_500, true, 15, false));
        assertEquals(RoutePolicy.SNOW, p.next());
    }

    @Test public void transportFailureTriggersEarlySwitch() {
        RoutePolicy p = new RoutePolicy(RoutePolicy.SNOW, 0);
        assertFalse(p.stalled(2_000, true, 5, false, true));
        assertTrue(p.stalled(5_000, true, 5, false, true));
    }

    @Test public void recoveryTimerAndCycle() {
        RoutePolicy p = new RoutePolicy(RoutePolicy.SNOW, 0);
        assertFalse(p.stalled(500, true, 10, false));
        assertFalse(p.stalled(40_000, true, 10, false));
        assertTrue(p.stalled(45_600, true, 10, false));
        p.select(p.next(), 45_600);
        assertEquals(RoutePolicy.OBFS, p.route());
        assertEquals(RoutePolicy.DIRECT, p.next());
        // Progress >= 30 grants +20s grace window (35s + 20s = 55s)
        assertFalse(p.stalled(90_000, true, 40, false));
        assertTrue(p.stalled(146_000, true, 40, false));
        // Ready resets stall timer
        assertFalse(p.stalled(200_000, true, 100, true));
        assertFalse(p.stalled(220_000, true, 100, false));
        assertTrue(p.stalled(240_000, true, 100, false));
    }
}
