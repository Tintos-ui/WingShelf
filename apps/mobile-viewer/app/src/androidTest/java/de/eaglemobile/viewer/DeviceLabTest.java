package de.eaglemobile.viewer;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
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
import org.json.JSONArray;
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

    private static boolean near(int color, int r, int g, int b) {
        return Math.abs(Color.red(color) - r) <= 8 && Math.abs(Color.green(color) - g) <= 8
            && Math.abs(Color.blue(color) - b) <= 8;
    }

    private void captureMedia(String label, boolean detail) {
        // The WebView can report a decoded image before Android has drawn the frame.
        // Check the actual saved PNG. The gallery must also include the Coast palette,
        // so an old gallery frame cannot be mistaken for the open Mountain original.
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 8;
        long end = SystemClock.elapsedRealtime() + 30000;
        File png = directory(label + ".png");
        do {
            assertTrue("Screenshot failed", device.takeScreenshot(png));
            Bitmap image = BitmapFactory.decodeFile(png.getPath(), options);
            assertNotNull("Invalid screenshot", image);
            int sky = 0, sun = 0, coast = 0;
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int pixel = image.getPixel(x, y);
                    if (near(pixel, 88, 124, 146)) sky++;
                    if (near(pixel, 232, 206, 169)) sun++;
                    if (near(pixel, 214, 167, 123)) coast++;
                }
            }
            image.recycle();
            if (sky >= 100 && sun >= 20 && (detail ? coast < 20 : coast >= 100)) return;
            SystemClock.sleep(300);
        } while (SystemClock.elapsedRealtime() < end);
        fail("No rendered fixture at " + label);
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
        assertEquals(5, result.snapshot.index.size());
        assertTrue(result.snapshot.index.containsKey("MOUNTAIN"));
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
        fail("WebView timeout at " + label);
    }

    // Native action links require a real Android touch, not a script-dispatched click.
    private void tapWebAction(ActivityScenario<MainActivity> activity, String selector) throws Exception {
        String element = "document.querySelector(" + JSONObject.quote(selector) + ")";
        // Scroll first, then wait for the real Android frame to settle. On a
        // slower emulator, tapping during the first scroll frame can hit a
        // different control even though its DOM position is already updated.
        CountDownLatch scrolled = new CountDownLatch(1);
        activity.onActivity(a -> {
            WebView view = web(a.getWindow().getDecorView());
            if (view == null) { scrolled.countDown(); return; }
            view.evaluateJavascript(element+".scrollIntoView({block:'center',inline:'center',behavior:'instant'})", value -> scrolled.countDown());
        });
        assertTrue("Scroll did not settle: " + selector, scrolled.await(5, TimeUnit.SECONDS));
        device.waitForIdle(1500);
        waitForPage(activity, "action hit target " + selector,
            "(()=>{const e="+element+";if(!e)return false;const r=e.getBoundingClientRect();return e.contains(document.elementFromPoint(r.x+r.width/2,r.y+r.height/2));})()");
        SystemClock.sleep(350);
        CountDownLatch ready = new CountDownLatch(1);
        int[] point = {-1,-1};
        activity.onActivity(a -> {
            WebView view = web(a.getWindow().getDecorView());
            if (view == null) { ready.countDown(); return; }
            view.evaluateJavascript("(()=>{const e=document.querySelector("+JSONObject.quote(selector)+");"
                + "if(!e)return null;"
                + "const r=e.getBoundingClientRect(),x=r.x+r.width/2,y=r.y+r.height/2;if(!e.contains(document.elementFromPoint(x,y)))return null;return [x,y,innerWidth];})()", value -> {
                    try {
                        org.json.JSONArray result = new org.json.JSONArray(value);
                        int[] location = new int[2]; view.getLocationOnScreen(location);
                        double scale = view.getWidth()/result.getDouble(2);
                        point[0] = location[0]+(int)Math.round(result.getDouble(0)*scale);
                        point[1] = location[1]+(int)Math.round(result.getDouble(1)*scale);
                    } catch(Exception ignored) { }
                    finally { ready.countDown(); }
                });
        });
        assertTrue("Action position not available: " + selector, ready.await(5, TimeUnit.SECONDS) && point[0]>=0 && point[1]>=0);
        assertTrue("Native tap failed: " + selector, device.click(point[0],point[1]));
    }

    private void confirmNativeDialog(String title) {
        long end = SystemClock.elapsedRealtime() + 15000;
        while (SystemClock.elapsedRealtime() < end) {
            // Distinguish the native dialog from identically named WebView links.
            if (device.hasObject(By.text(title))) {
                UiObject2 positive = device.findObject(By.res("android", "button1").enabled(true));
                if (positive != null) {
                    try {
                        android.graphics.Point center = positive.getVisibleCenter();
                        if (device.click(center.x, center.y)) return;
                    } catch (androidx.test.uiautomator.StaleObjectException stale) {
                        // The dialog accessibility tree is still changing; resolve it again.
                    }
                }
            }
            SystemClock.sleep(150);
        }
        fail("Native confirmation not available: " + title);
    }

    private void waitForConnection(boolean online) {
        long end = SystemClock.elapsedRealtime() + 45000;
        while (SystemClock.elapsedRealtime() < end) {
            // A cold Google APIs image can display a launcher ANR above our activity.
            // Never dismiss a WingShelf ANR or an unidentified system dialog.
            if (device.hasObject(By.pkg("android").textContains("Pixel Launcher isn"))) {
                UiObject2 close = device.findObject(By.pkg("android").text("Close app"));
                if (close != null) {
                    android.util.Log.w("TestRunner", "Cold boot: dismissing Pixel Launcher ANR");
                    close.click();
                    continue;
                }
            }
            if (device.wait(Until.hasObject(By.pkg(app.getPackageName()).textContains(
                    online ? "Connected to Eagle" : "Available offline")), 1000)) return;
        }
        fail("Connection status " + (online ? "live" : "offline") + ", foreground " + device.getCurrentPackageName());
    }

    private void browse(boolean online) throws Exception {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            try {
                waitForConnection(online);
                exerciseUi(scenario, online);
                android.util.Log.i("TestRunner", "Closing completed WingShelf scenario");
            } catch (Exception | AssertionError failure) {
                // Capture before close() returns to the launcher. Keep the primary failure.
                try { capture("failed"); }
                catch (Exception | AssertionError secondary) { failure.addSuppressed(secondary); }
                throw failure;
            }
        }
    }

    private void exerciseUi(ActivityScenario<MainActivity> scenario, boolean online) throws Exception {
        String mode = online ? "live" : "offline";
        UiObject2 open = device.wait(Until.findObject(By.text("Open library").enabled(true)), 15000);
        assertNotNull("Open library missing", open);
        open.click();
        String origin = online ? "location.hostname==='10.0.2.2'" : "location.hostname.endsWith('.eagle.invalid')";
        String tile = "#gallery [data-item-id=MOUNTAIN] .tile-hit";
        waitForPage(scenario, mode + " gallery", origin + " && document.querySelector('" + tile +
            " img')?.naturalWidth>0 && document.querySelectorAll('#gallery .tile-hit').length===5");
        captureMedia(mode, false);
        onWebView().withElement(findElement(Locator.CSS_SELECTOR, tile)).perform(webClick());
        waitForPage(scenario, mode + " original", "document.querySelector('#detail').open && " +
            "document.querySelector('#media[data-item-id=MOUNTAIN] img[data-original=true]')?.naturalWidth>0");
        captureMedia(mode + "-detail", true);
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
                waitForPage(scenario, "landscape", "innerWidth > innerHeight && document.querySelector('#settings-dialog').open && document.querySelector('#settings-dialog .settings-body').clientHeight >= 72");
                SystemClock.sleep(350);
                capture("landscape");
            } finally {
                device.setOrientationNatural();
            }
            waitForPage(scenario, "portrait restored",
                "innerHeight > innerWidth && document.querySelector('#settings-dialog').open");
            device.pressBack();
            waitForPage(scenario, "return to gallery",
                "!document.querySelector('#settings-dialog').open && document.querySelector('" + tile +
                " img')?.naturalWidth>0");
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
    /** Release-specific connected move/restore: the original reported omission was in the live gallery. */
    @Test public void localTrashConnected() throws Exception {
        Connection connection = retained();
        EditJournal journal = new EditJournal(directory("edits"), connection.deviceId);
        journal.clear();
        String tile = "#gallery [data-item-id=MOUNTAIN] .tile-hit";
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            try {
                waitForConnection(true);
                UiObject2 open = device.wait(Until.findObject(By.text("Open library").enabled(true)), 15000);
                assertNotNull(open); open.click();
                waitForPage(scenario, "connected source", "location.hostname==='10.0.2.2' && document.querySelector('"+tile+" img')?.naturalWidth>0");
                onWebView().withElement(findElement(Locator.CSS_SELECTOR, tile)).perform(webClick());
                waitForPage(scenario, "authorized Trash action", "document.querySelector('#detail').open && !document.querySelector('#trash-item').hidden");
                tapWebAction(scenario, "#trash-item");
                confirmNativeDialog("Move to Trash?");
                waitForPage(scenario, "removed from live gallery", "document.querySelectorAll('#gallery .tile-hit').length===4 && !document.querySelector('"+tile+"') && !document.querySelector('#detail').open");
                LocalTrashStore trash = new LocalTrashStore(directory("trash"), connection.deviceId);
                // Native operation completed; independently inspect the live server and local copy.
                assertEquals("confirmed",trash.item("MOUNTAIN").getString("desktopTrash"));
                assertEquals(0,new SyncClient.WebTransport(connection).post("/api/mobile/sync/metadata",new JSONObject().put("ids",new JSONArray().put("MOUNTAIN")).put("refresh",true),65536,new SyncClient.Cancel()).getJSONArray("items").length());
                onWebView().withElement(findElement(Locator.CSS_SELECTOR, "#open-sidebar")).perform(webClick());
                onWebView().withElement(findElement(Locator.CSS_SELECTOR, "#library-links button:last-child")).perform(webClick());
                waitForPage(scenario, "local Trash preview", "document.querySelector('#trash-dialog').open && document.querySelector('.trash-card img')?.naturalWidth>0");
                scenario.onActivity(a->web(a.getWindow().getDecorView()).evaluateJavascript("document.querySelector('#trash-search').value='No matching fixture';document.querySelector('#trash-search').dispatchEvent(new Event('input'))",null));
                waitForPage(scenario,"empty Trash search","document.querySelector('#trash-status').textContent.includes('0 matching') && document.querySelectorAll('.trash-card').length===0");
                scenario.onActivity(a->web(a.getWindow().getDecorView()).evaluateJavascript("document.querySelector('#trash-search').value='Mountain';document.querySelector('#trash-search').dispatchEvent(new Event('input'))",null));
                waitForPage(scenario,"filtered Trash","document.querySelector('#trash-search').value==='Mountain' && document.querySelectorAll('.trash-card').length===1 && document.querySelector('.trash-card img')?.naturalWidth>0");
                onWebView().withElement(findElement(Locator.CSS_SELECTOR, ".trash-card")).perform(webClick());
                waitForPage(scenario,"Trash detail restore","document.querySelector('#detail').open && !document.querySelector('#trash-detail-actions').hidden && document.querySelector('#media img[data-original=true]')?.naturalWidth>0");
                tapWebAction(scenario, "#trash-detail-restore");
                confirmNativeDialog("Restore on this device?");
                waitForPage(scenario, "restored item visible in connected All Media", "location.hostname==='10.0.2.2' && document.querySelectorAll('#gallery .tile-hit').length===5 && document.querySelector('"+tile+" img')?.naturalWidth>0 && document.querySelector('"+tile+" img').src.includes('/__eagle_mobile/restored/thumb/') && document.querySelector('"+tile+" .restored-badge')");
                onWebView().withElement(findElement(Locator.CSS_SELECTOR, "#trash-close")).perform(webClick());
                waitForPage(scenario, "close Trash", "!document.querySelector('#trash-dialog').open");
                captureMedia("connected-restore",false);
                onWebView().withElement(findElement(Locator.CSS_SELECTOR, tile)).perform(webClick());
                waitForPage(scenario,"restored original in live detail","document.querySelector('#detail').open && document.querySelector('#media[data-item-id=MOUNTAIN] img[data-original=true]')?.naturalWidth>0 && document.querySelector('#media img[data-original=true]').src.includes('/__eagle_mobile/restored/media/')");
                device.pressBack();
                waitForPage(scenario,"return to live gallery","!document.querySelector('#detail').open");
                assertEquals(0,new LocalTrashStore(directory("trash"),connection.deviceId).page(0).getInt("total"));
                assertEquals(0,new SyncClient.WebTransport(connection).post("/api/mobile/sync/metadata",new JSONObject().put("ids",new JSONArray().put("MOUNTAIN")).put("refresh",true),65536,new SyncClient.Cancel()).getJSONArray("items").length());
                android.util.Log.i("TestRunner", "Closing completed WingShelf scenario");
            } catch (Exception | AssertionError failure) {
                try { capture("failed"); } catch (Exception | AssertionError secondary) { failure.addSuppressed(secondary); }
                throw failure;
            }
        }
        // Actual media sync with Eagle still missing the restored item must retain its local original.
        OfflineStore store = new OfflineStore(directory("offline"), connection.deviceId);
        SyncClient.sync(new SyncClient.WebTransport(connection),store,SyncClient.selection(true,Collections.emptySet()),new SyncClient.Cancel(),(a,b,c,d,e)->{});
        assertEquals(5,store.current.count);
        assertTrue(store.current.restored.contains("MOUNTAIN"));
        assertTrue(store.complete(store.current.ref("MOUNTAIN","media")));
        // Keep the baseline retention fixture available for the disconnected smoke scenario.
        journal.stage("MOUNTAIN",new JSONObject().put("rating",2),new JSONObject().put("rating",5));
    }

    private void tapNativeText(String text) throws Exception {
        UiObject2 target=device.findObject(By.text(text).enabled(true));
        if(target==null){
            try{new androidx.test.uiautomator.UiScrollable(new androidx.test.uiautomator.UiSelector().scrollable(true)).scrollIntoView(new androidx.test.uiautomator.UiSelector().text(text));}catch(Exception ignored){}
            target=device.wait(Until.findObject(By.text(text).enabled(true)),10000);
        }
        assertNotNull("Missing native action: "+text,target);target.click();
    }
    /** Release-specific management screens and durable individual allowances. */
    @Test public void managementConnected() throws Exception {
        Connection connection=retained();String prefix="sync."+connection.deviceId+".";
        SharedPreferences settings=prefs("offline-settings");
        java.util.Set<String> old=new java.util.LinkedHashSet<>(settings.getStringSet(prefix+"excludeItems",Collections.emptySet()));
        boolean auto=settings.getBoolean(prefix+"auto",false);
        assertTrue(settings.edit().putBoolean(prefix+"auto",false).putStringSet(prefix+"excludeItems",new java.util.LinkedHashSet<>(java.util.Arrays.asList("COAST","FOREST"))).commit());
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            try{
                waitForConnection(true);tapNativeText("Manage synchronization  ›");tapNativeText("Manage download exclusions");
                assertTrue("Authenticated name missing",device.wait(Until.hasObject(By.text("Coastal Light")),20000));
                assertTrue("Authenticated thumbnail missing",device.wait(Until.hasObject(By.desc("Preview of Coastal Light")),15000));
                capture("exclusions");tapNativeText("Allow again");confirmNativeDialog("Allow downloads again?");
                assertTrue("Other exclusion must remain",device.wait(Until.hasObject(By.text("1 media exclusions · 1–1")),15000));
                assertEquals(Collections.singleton("FOREST"),settings.getStringSet(prefix+"excludeItems",Collections.emptySet()));
                device.pressBack();tapNativeText("Storage overview");
                assertTrue("Storage summary not ready",device.wait(Until.hasObject(By.textContains("· app files")),15000));
                assertTrue(device.hasObject(By.text("Offline media")));assertTrue(device.hasObject(By.text("Local Trash")));capture("storage");
                tapNativeText("Clear temporary previews");confirmNativeDialog("Clear preview cache?");
                assertTrue(device.wait(Until.hasObject(By.textContains("· app files")),15000));
                OfflineStore store=new OfflineStore(directory("offline"),connection.deviceId);
                assertEquals(5,store.current.count);assertTrue(store.complete(store.current.ref("MOUNTAIN","media")));
                android.util.Log.i("TestRunner","Closing completed WingShelf scenario");
            }catch(Exception|AssertionError failure){try{capture("failed");}catch(Exception|AssertionError secondary){failure.addSuppressed(secondary);}throw failure;}
        }finally{settings.edit().putBoolean(prefix+"auto",auto).putStringSet(prefix+"excludeItems",old).commit();}
    }

    /** Actual native confirmation, local file interception, detail and independent restore. */
    @Test public void localTrashOffline() throws Exception {
        Connection connection = retained();
        new EditJournal(directory("edits"), connection.deviceId).clear();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            try {
                waitForConnection(false);
                UiObject2 open = device.wait(Until.findObject(By.text("Open library").enabled(true)), 15000);
                assertNotNull(open); open.click();
                String tile = "#gallery [data-item-id=MOUNTAIN] .tile-hit";
                waitForPage(scenario, "Trash source", "document.querySelector('" + tile + " img')?.naturalWidth>0");
                onWebView().withElement(findElement(Locator.CSS_SELECTOR, tile)).perform(webClick());
                waitForPage(scenario, "move action", "document.querySelector('#detail').open && !document.querySelector('#trash-item').hidden");
                tapWebAction(scenario, "#trash-item");
                confirmNativeDialog("Move to Trash?");
                waitForPage(scenario, "item excluded", "document.querySelectorAll('#gallery .tile-hit').length===4 && !document.querySelector('" + tile + "') && !document.querySelector('#detail').open");
                onWebView().withElement(findElement(Locator.CSS_SELECTOR, "#open-sidebar")).perform(webClick());
                onWebView().withElement(findElement(Locator.CSS_SELECTOR, "#library-links button:last-child")).perform(webClick());
                waitForPage(scenario, "local thumbnail", "document.querySelector('#trash-dialog').open && document.querySelector('.trash-entry .trash-card img')?.naturalWidth>0");
                onWebView().withElement(findElement(Locator.CSS_SELECTOR, ".trash-entry .trash-card")).perform(webClick());
                waitForPage(scenario, "local original", "document.querySelector('#media[data-item-id=MOUNTAIN] img[data-original=true]')?.naturalWidth>0 && document.querySelector('#media img[data-original=true]').src.includes('/api/trash/media/')");
                captureMedia("local-trash-detail", true);
                device.pressBack();
                waitForPage(scenario, "return to local Trash", "document.querySelector('#trash-dialog').open && document.querySelector('.trash-check')!==null");
                onWebView().withElement(findElement(Locator.CSS_SELECTOR, ".trash-check")).perform(webClick());
                tapWebAction(scenario, "#trash-restore");
                confirmNativeDialog("Restore on this device?");
                waitForPage(scenario, "restored local original", "document.querySelectorAll('#gallery .tile-hit').length===5 && document.querySelector('" + tile + " img')?.naturalWidth>0");
                LocalTrashStore trash = new LocalTrashStore(directory("trash"), connection.deviceId);
                assertEquals(0, trash.page(0).getInt("total"));
                assertFalse(trash.hidden().contains("MOUNTAIN"));
                OfflineStore store = new OfflineStore(directory("offline"), connection.deviceId);
                assertTrue(store.complete(store.current.ref("MOUNTAIN", "media")));
                android.util.Log.i("TestRunner", "Closing completed WingShelf scenario");
            } catch (Exception | AssertionError failure) {
                try { capture("failed"); } catch (Exception | AssertionError secondary) { failure.addSuppressed(secondary); }
                throw failure;
            }
        }
    }

}
