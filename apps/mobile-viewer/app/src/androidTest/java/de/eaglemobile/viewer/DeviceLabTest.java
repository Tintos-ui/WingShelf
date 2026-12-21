package de.eaglemobile.viewer;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.espresso.web.webdriver.Locator;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;
import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import static androidx.test.espresso.web.sugar.Web.onWebView;
import static androidx.test.espresso.web.webdriver.DriverAtoms.findElement;
import static androidx.test.espresso.web.webdriver.DriverAtoms.webClick;
import static org.junit.Assert.*;

/** Run each stage in a fresh process, in the order enforced by android-device.sh. */
@RunWith(AndroidJUnit4.class)
public final class DeviceLabTest {
    private final Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final UiDevice device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());

    private SharedPreferences prefs(String name) {
        return app.getSharedPreferences(name, Context.MODE_PRIVATE);
    }

    private File directory(String name) {
        return new File(app.getFilesDir(), name);
    }

    private void capture(String label) {
        device.waitForIdle(1000);
        assertTrue("Screenshot failed", device.takeScreenshot(directory(label + ".png")));
    }

    @Test public void seedPrevious() throws Exception {
        File input = directory("lab-pair");
        String url = new String(Files.readAllBytes(input.toPath()), StandardCharsets.UTF_8).trim();
        Files.delete(input.toPath());
        assertTrue(url.startsWith("eaglemobile://pair?host=10.0.2.2&"));
        Connection.Pair pair = Connection.Pair.parse(url);
        // Android may report boot completion before the emulator network is ready.
        // Probe only TCP readiness. Never retry a one-time pairing request.
        InetSocketAddress endpoint = new InetSocketAddress("10.0.2.2", URI.create(pair.base).getPort());
        long deadline = SystemClock.elapsedRealtime() + 45000;
        while (true) {
            try (Socket probe = new Socket()) {
                probe.connect(endpoint, 1500);
                break;
            } catch (IOException error) {
                if (SystemClock.elapsedRealtime() >= deadline) throw error;
                SystemClock.sleep(500);
            }
        }
        Connection connection = Connection.pair(pair, "Lab Android");
        new Connection.Store(app).save(connection);
        String id = connection.deviceId;
        // Suppress unrelated update traffic and automatic submission of the pending edit.
        assertTrue(prefs("software-updates").edit().putLong("checked.stable", System.currentTimeMillis()).commit());
        assertTrue(prefs("offline-settings").edit().putBoolean("sync." + id + ".autoMetadata", false).commit());
        OfflineStore store = new OfflineStore(directory("offline"), id);
        SyncClient.Result result = SyncClient.sync(new SyncClient.WebTransport(connection), store,
            SyncClient.selection(true, Collections.emptySet()), new SyncClient.Cancel(),
            (done, total, bytes, reused, skipped) -> {});
        assertTrue("No files transferred", result.transferred > 0);
        assertEquals(0, result.snapshot.skipped);
        assertTrue(result.snapshot.index.containsKey("MOUNTAIN"));
        assertFalse(result.snapshot.index.containsKey("LOCKED"));
        new EditJournal(directory("edits"), id).stage("MOUNTAIN",
            new JSONObject().put("rating", 2), new JSONObject().put("rating", 5));
    }

    private Connection retained() throws Exception {
        Connection connection = new Connection.Store(app).load();
        assertNotNull("Lost encrypted pairing", connection);
        String id = connection.deviceId;
        assertFalse("Lost sync preference", prefs("offline-settings").getBoolean("sync." + id + ".autoMetadata", true));
        EditJournal edits = new EditJournal(directory("edits"), id);
        assertEquals(1, edits.count());
        assertEquals(5, edits.entry("MOUNTAIN").getJSONObject("patch").getInt("rating"));
        OfflineStore store = new OfflineStore(directory("offline"), id);
        assertNotNull("Lost offline snapshot", store.current);
        assertTrue("Incomplete original", store.complete(store.current.ref("MOUNTAIN", "media")));
        return connection;
    }

    private static WebView web(View v) {
        if (v instanceof WebView) return (WebView)v;
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)v;
            for (int i = 0; i < group.getChildCount(); i++) {
                WebView child = web(group.getChildAt(i));
                if (child != null) return child;
            }
        }
        return null;
    }

    private void waitForPage(ActivityScenario<MainActivity> activity, String label, String predicate) throws Exception {
        long end = SystemClock.elapsedRealtime() + 45000;
        while (SystemClock.elapsedRealtime() < end) {
            CountDownLatch ready = new CountDownLatch(1);
            AtomicBoolean matched = new AtomicBoolean();
            activity.onActivity(a -> {
                WebView view = web(a.getWindow().getDecorView());
                if (view == null) { ready.countDown(); return; }
                view.evaluateJavascript("Boolean(" + predicate + ")", value -> {
                    matched.set("true".equals(value));
                    ready.countDown();
                });
            });
            if (ready.await(2, TimeUnit.SECONDS) && matched.get()) return;
            SystemClock.sleep(150);
        }
        capture("failed");
        fail("WebView timeout at " + label);
    }

    private void browse(boolean online) throws Exception {
        String mode = online ? "live" : "offline";
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            assertTrue("Connection status " + mode, device.wait(Until.hasObject(
                By.textContains(online ? "Connected to Eagle" : "Available offline")), 30000));
            UiObject2 open = device.wait(Until.findObject(By.text("Open library").enabled(true)), 15000);
            assertNotNull("Open library missing", open);
            open.click();
            String origin = online ? "location.hostname==='10.0.2.2'" : "location.hostname.endsWith('.eagle.invalid')";
            String tile = "#gallery [data-item-id=MOUNTAIN] .tile-hit";
            waitForPage(scenario, mode + " gallery", origin + " && document.querySelector('" + tile +
                " img')?.naturalWidth>0 && !document.querySelector('[data-item-id=LOCKED]')");
            capture(mode);
            onWebView().withElement(findElement(Locator.CSS_SELECTOR, tile)).perform(webClick());
            waitForPage(scenario, mode + " original", "document.querySelector('#detail').open && " +
                "document.querySelector('#media[data-item-id=MOUNTAIN] img[data-original=true]')?.naturalWidth>0");
            capture(mode + "-detail");
            // UI Automator may report no accessibility event for a DOM-only change.
            device.pressBack();
            waitForPage(scenario, mode + " back", "!document.querySelector('#detail').open");
            if (online) {
                UiObject2 settings = device.wait(Until.findObject(By.desc("Settings")), 10000);
                assertNotNull("Native settings missing", settings);
                settings.click();
                waitForPage(scenario, "native settings bridge", "document.querySelector('#settings-dialog').open");
                try {
                    device.setOrientationLeft();
                    waitForPage(scenario, "landscape", "innerWidth > innerHeight && document.querySelector('#settings-dialog').open");
                    capture("landscape");
                } finally {
                    device.setOrientationNatural();
                }
            }
        }
    }

    @Test public void upgradedLive() throws Exception {
        retained().check();
        browse(true);
    }

    @Test public void disconnectedOffline() throws Exception {
        Connection connection = retained();
        try {
            connection.check();
            fail("Backend still reachable during offline test");
        } catch (Connection.HttpError unexpected) {
            throw unexpected;
        } catch (java.io.IOException expected) {
            // The test runner has shut down the backend.
        }
        browse(false);
    }
}
