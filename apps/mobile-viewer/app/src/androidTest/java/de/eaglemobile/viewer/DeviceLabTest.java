package de.eaglemobile.viewer;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.CheckBox;
import android.widget.EditText;
import androidx.test.core.app.ActivityScenario;
import androidx.test.espresso.web.webdriver.Locator;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;
import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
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

    // Test-only cumulative timings. Keep elapsed values in seconds so the log
    // sanitizer need not expose long numeric identifiers or user-facing strings.
    private long measureStart,webIdleMs,nativeTapMs,webTapMs;
    private int webTaps,nativeTaps,settledTaps;
    private void checkpoint(String stage) {
        if(measureStart==0)return;
        android.util.Log.i("WingShelfViewer","Bench "+stage+
            " elapsedS="+((SystemClock.elapsedRealtime()-measureStart)/1000.0)+
            " web="+webTaps+" webS="+(webTapMs/1000.0)+" idleS="+(webIdleMs/1000.0)+
            " native="+nativeTaps+" nativeS="+(nativeTapMs/1000.0)+" settled="+settledTaps);
    }

    private void capture(String label) {
        checkpoint(label);
        android.util.Log.i("TestRunner", "Capture " + label);
        device.waitForIdle(1000);
        assertTrue("Screenshot failed", device.takeScreenshot(directory(label + ".png")));
    }

    // ActivityScenario.onActivity from the instrumentation thread first waits for
    // process-wide idle, which can starve while an animated gallery is rendering.
    // Only for capture/restore, post a FIFO barrier to the real main queue. Run
    // the same scenario lifecycle checks there and propagate every assertion.
    private boolean capturePhase;
    private void captureUi(ActivityScenario<MainActivity> scenario,
            ActivityScenario.ActivityAction<MainActivity> action) throws Exception {
        if (!capturePhase) {
            scenario.onActivity(action);
            return;
        }
        java.util.concurrent.FutureTask<Void> task = new java.util.concurrent.FutureTask<>(() -> {
            scenario.onActivity(action);
            return null;
        });
        long start = SystemClock.elapsedRealtime();
        assertTrue(new android.os.Handler(android.os.Looper.getMainLooper()).post(task));
        try {
            task.get(5, TimeUnit.SECONDS);
        } finally {
            task.cancel(false);
            long ms = SystemClock.elapsedRealtime() - start;
            if (ms >= 500) checkpoint("capture-main-ms-" + ms);
        }
    }

    // DOM availability precedes the Android render. Wait for the compositor
    // and a submitted Android frame after scrolling or opening a new dialog.
    private void waitForWebFrame(ActivityScenario<MainActivity> scenario, String label) throws Exception {
        CountDownLatch submitted = new CountDownLatch(1);
        captureUi(scenario, activity -> {
            WebView view = web(activity.getWindow().getDecorView());
            assertNotNull("Missing WebView at " + label, view);
            view.postVisualStateCallback(1, new WebView.VisualStateCallback() {
                @Override public void onComplete(long id) {
                    if (android.os.Build.VERSION.SDK_INT >= 29 && view.isHardwareAccelerated()) {
                        view.getViewTreeObserver().registerFrameCommitCallback(submitted::countDown);
                        view.invalidate();
                    } else {
                        view.postOnAnimation(() -> view.postOnAnimation(submitted::countDown));
                    }
                }
            });
        });
        assertTrue("No rendered frame at " + label, submitted.await(15, TimeUnit.SECONDS));
    }

    private static boolean near(int color, int r, int g, int b) {
        return Math.abs(Color.red(color) - r) <= 8 && Math.abs(Color.green(color) - g) <= 8
            && Math.abs(Color.blue(color) - b) <= 8;
    }

    private enum FixtureView { GALLERY, MOUNTAIN, COAST }

    private void captureMedia(String label, FixtureView expected) {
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
            boolean visible;
            switch (expected) {
                case COAST: visible = coast >= 100 && sky < 20; break;
                case MOUNTAIN: visible = sky >= 100 && coast < 20; break;
                case GALLERY: visible = sky >= 100 && coast >= 100; break;
                default: throw new AssertionError(expected);
            }
            if (sun >= 20 && visible) return;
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
        if (directory("lab-development-seed").exists()) seedImportApproval(connection);
        if (directory("lab-library-seed").exists()) {
            // These APIs and records already exist in the previous APK.
            OrganizationStore org = new OrganizationStore(directory("organization"), id);
            org.saveSearches(new JSONArray().put(new JSONObject().put("id", "alpine")
                .put("name", "Alpine picks").put("sort", "import-desc").put("favorite", true)
                .put("filter", new JSONObject().put("q", "Mountain").put("include", new JSONArray())
                    .put("exclude", new JSONArray()))));
            org.saveFolderAppearance("NATURE", new JSONObject().put("pinned", true)
                .put("color", "blue").put("symbol", "star"));
            assertTrue(prefs("offline-settings").edit()
                .putStringSet("sync." + id + ".excludeItems", Collections.singleton("FOREST")).commit());
            LocalTrashStore trash = new LocalTrashStore(directory("trash"), id);
            trash.move(store, Collections.singleton("FOREST"), false);
            trash.reconcile(store);
            assertFalse(store.current.index.containsKey("FOREST"));
        }
    }

    private static byte[] upgradeGif() {
        return android.util.Base64.decode("R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==", 0);
    }

    private void seedImportApproval(Connection owner) throws Exception {
        byte[] image = upgradeGif();
        ImportQueue queue = new ImportQueue(directory("imports"), owner);
        ImportQueue.Entry draft = queue.stage(new java.io.ByteArrayInputStream(image), "Retained.gif",
            "image/gif", image.length, "", null, new SyncClient.Cancel(), null);
        queue.save(draft, "Retained", "NATURE", "Nature", "", "Lab", "Do not send on upgrade", true);
    }

    // Upgrades land in the writable local copy. Explicitly open the retained source
    // for the original online/offline and pending-queue regression scenarios.
    private void verifyUpgradedCopy(ActivityScenario<MainActivity> scenario,Connection peer)throws Exception{
        assertTrue("Local migration did not complete",device.wait(Until.hasObject(By.text("Add media")),45000));
        Connection.Store registry=new Connection.Store(app);
        Connection local=registry.load();
        assertTrue(local.local());
        assertEquals(LibraryUpgrade.copyId(peer),local.deviceId);
        assertTrue(LibraryUpgrade.counterpart(registry.list(),local).samePairing(peer));
        waitForLibrary(scenario,local,false);
        OfflineStore old=new OfflineStore(directory("offline"),peer.deviceId);
        OfflineStore copy=new OfflineStore(directory("offline"),local.deviceId);
        assertTrue(copy.current.localLibrary);
        assertEquals(old.current.index.keySet(),copy.current.index.keySet());
        assertEquals(5,copy.row("MOUNTAIN").getInt("rating"));
        assertArrayEquals(Files.readAllBytes(old.target(old.current.ref("MOUNTAIN","media")).toPath()),
            Files.readAllBytes(copy.target(copy.current.ref("MOUNTAIN","media")).toPath()));
        assertEquals(1,new EditJournal(directory("edits"),peer.deviceId).count());
        assertEquals(0,new EditJournal(directory("edits"),local.deviceId).count());
        tapNativeText("Eagle connection");
    }

    @Test public void directDevelopmentUpgrade() throws Exception {
        assertTrue(directory("lab-development-seed").exists());
        Connection owner = retained();
        owner.check();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            verifyUpgradedCopy(scenario,owner);
            waitForConnection(true);
            waitForLibrary(scenario, owner, true);
            android.util.Log.i("TestRunner", "Closing completed WingShelf scenario");
        }
        retained();
        ImportQueue queue = new ImportQueue(directory("imports"), owner);
        assertEquals(1, queue.list().size());
        assertEquals(1, queue.confirmed().size());
        ImportQueue.Entry pending = queue.confirmed().get(0);
        assertEquals(owner.libraryId, pending.libraryId);
        assertEquals("NATURE", pending.folderId);
        assertEquals("Do not send on upgrade", pending.description);
        assertArrayEquals(upgradeGif(), Files.readAllBytes(queue.file(pending).toPath()));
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

    // A global idle wait can block before the first JS evaluation, even
    // beyond the page deadline. Observe idle independently of the UI handoff.
    private void waitForGalleryReturn(ActivityScenario<MainActivity> scenario,
            String label, String predicate) throws Exception {
        long start = SystemClock.elapsedRealtime();
        boolean previous = capturePhase;
        capturePhase = true;
        try {
            captureUi(scenario, a -> {
                android.util.Log.i("WingShelfViewer", label + " dispatched ms=" +
                        (SystemClock.elapsedRealtime() - start));
                android.os.Looper.myQueue().addIdleHandler(() -> {
                    android.util.Log.i("WingShelfViewer", label + " first idle ms=" +
                            (SystemClock.elapsedRealtime() - start));
                    return false;
                });
            });
            waitForPage(scenario, label, predicate, start + 45000);
            android.util.Log.i("WingShelfViewer", label + " matched ms=" +
                    (SystemClock.elapsedRealtime() - start));
        } finally {
            capturePhase = previous;
        }
    }

    private void waitForPage(ActivityScenario<MainActivity> activity, String label, String predicate) throws Exception {
        waitForPage(activity, label, predicate, SystemClock.elapsedRealtime() + 45000);
    }

    private void waitForPage(ActivityScenario<MainActivity> activity, String label, String predicate,
            long end) throws Exception {
        while (SystemClock.elapsedRealtime() < end) {
            CountDownLatch ready = new CountDownLatch(1);
            AtomicBoolean matched = new AtomicBoolean();
            captureUi(activity, a -> {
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
        long tapStart=SystemClock.elapsedRealtime();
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
        long idleStart=SystemClock.elapsedRealtime();
        device.waitForIdle(1500);
        webIdleMs+=SystemClock.elapsedRealtime()-idleStart;
        waitForPage(activity, "action hit target " + selector,
            "(()=>{const e="+element+";if(!e)return false;const r=e.getBoundingClientRect();return e.contains(document.elementFromPoint(r.x+r.width/2,r.y+r.height/2));})()");
        waitForWebFrame(activity, "scrolled action " + selector);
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
        // Waiting for DOWN to finish before sending UP can select text on a
        // busy WebView. Queue both events as one short tap via Android input.
        android.app.UiAutomation input = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        long start = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, point[0], point[1], 0);
        MotionEvent up = MotionEvent.obtain(start, start, MotionEvent.ACTION_UP, point[0], point[1], 0);
        try {
            down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            assertTrue("Native touch rejected: " + selector, input.injectInputEvent(down, false));
            assertTrue("Native release rejected: " + selector, input.injectInputEvent(up, true));
        } finally {
            down.recycle();
            up.recycle();
        }
        webTapMs+=SystemClock.elapsedRealtime()-tapStart;webTaps++;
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
        waitForConnection(online, false);
    }

    private void waitForConnection(boolean online, boolean coldBoot) {
        java.util.Set<String> recovered = new java.util.HashSet<>();
        long end = SystemClock.elapsedRealtime() + 45000;
        while (SystemClock.elapsedRealtime() < end) {
            // Only the first upgraded launch may close these known emulator ANRs.
            // Reject other titles, ambiguous dialogs and repeated failures.
            if ("android".equals(device.getCurrentPackageName())) {
                java.util.List<UiObject2> buttons = device.findObjects(By.pkg("android").text("Close app"));
                if (buttons.isEmpty()) { SystemClock.sleep(150); continue; }
                assertTrue("Unexpected system error dialog", coldBoot && buttons.size() == 1
                    && device.hasObject(By.pkg("android").text("Wait")));
                java.util.List<UiObject2> titles = device.findObjects(By.pkg("android")
                    .text(java.util.regex.Pattern.compile("(?s).+isn['’]t responding")));
                assertEquals("Unidentified ANR dialog", 1, titles.size());
                String originalTitle = titles.get(0).getText();
                String title = originalTitle.replace('’', '\'').replaceAll("\\s+", " ");
                String owner;
                if (title.equals("Pixel Launcher isn't responding")) owner = "Pixel Launcher";
                else if (title.equals("com.google.android.googlesdksetup isn't responding")) owner = "Google SDK Setup";
                else throw new AssertionError("WingShelf or unknown application ANR");
                assertTrue("Repeated emulator ANR", recovered.add(owner));
                android.util.Log.w("TestRunner", "Cold boot: dismissing " + owner + " ANR");
                buttons.get(0).click();
                assertTrue("System ANR did not close", device.wait(Until.gone(By.pkg("android")
                    .text(originalTitle)), 5000));
                continue;
            }
            if (device.wait(Until.hasObject(By.pkg(app.getPackageName()).textContains(
                    online ? "Connected to Eagle" : "Available offline")), 1000)
                    && app.getPackageName().equals(device.getCurrentPackageName())) return;
        }
        fail("Connection status " + (online ? "live" : "offline") + ", foreground " + device.getCurrentPackageName());
    }

    private void browse(boolean online) throws Exception {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            try {
                if(online){
                    Connection peer=null;
                    for(Connection entry:new Connection.Store(app).list())if(!entry.local())peer=entry;
                    assertNotNull(peer);
                    verifyUpgradedCopy(scenario,peer);
                }
                waitForConnection(online, online);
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
        captureMedia(mode, FixtureView.GALLERY);
        if(!online){
            tapWebAction(scenario,"#open-sidebar");
            waitForPage(scenario,"offline PC library status","document.querySelector('#device-ai').getAttribute('aria-label')==='Local AI · PC offline'");
            tapWebAction(scenario,"#device-ai");
            assertTrue(device.wait(Until.hasObject(By.textStartsWith("PC offline")),10000));
            assertFalse(device.hasObject(By.text("Find local models")));
            device.pressBack();
            waitForPage(scenario,"gallery after offline status",origin+" && document.hasFocus()");
        }
        onWebView().withElement(findElement(Locator.CSS_SELECTOR, tile)).perform(webClick());
        waitForPage(scenario, mode + " original", "document.querySelector('#detail').open && " +
            "document.querySelector('#media[data-item-id=MOUNTAIN] img[data-original=true]')?.naturalWidth>0");
        captureMedia(mode + "-detail", FixtureView.MOUNTAIN);
        if(online){
            waitForPage(scenario,"no labels on live catalog","document.querySelector('#people-item').hidden");
        }else{
            waitForPage(scenario,"manual labels for download","document.querySelector('#people-item')?.offsetWidth>0");
            tapWebAction(scenario,"#people-item");
            assertTrue(device.wait(Until.hasObject(By.textContains("Offline copies only.")),10000));
            capture("eagle-labels");
            tapNativeText("New label");
            UiObject2 entry=device.wait(Until.findObject(By.desc("Name")),5000);
            assertNotNull(entry);
            entry.setText("Atlas");
            tapNativeText("Create and link");
            assertTrue(device.wait(Until.hasObject(By.text("Unlink Atlas")),10000));
            tapNativeText("Undo last change");
            assertTrue(device.wait(Until.hasObject(By.text("No labels yet.")),10000));
            device.pressBack();
            waitForPage(scenario,"download detail after local undo","document.querySelector('#detail').open && document.hasFocus()");
        }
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
        Connection connection = retained();
        connection.check();
        if (directory("lab-library-seed").exists()) {
            // Confirm the migrated pairing still owns both a pending change and
            // the old Trash. Restore the fixture before the five-tile smoke test.
            LocalTrashStore trash = new LocalTrashStore(directory("trash"), connection.deviceId);
            OfflineStore offline = new OfflineStore(directory("offline"), connection.deviceId);
            assertTrue(trash.hidden().contains("FOREST"));
            assertFalse(offline.current.index.containsKey("FOREST"));
            assertEquals("Forest Study", trash.item("FOREST").getString("name"));
            trash.restore(offline, Collections.singleton("FOREST"));
            assertTrue(offline.current.restored.contains("FOREST"));
            assertTrue(offline.complete(offline.current.ref("FOREST", "media")));
            Files.delete(directory("lab-library-seed").toPath());
        }
        browse(true);
    }

    /** Independent jump from the Stable APK before the regular previous-Beta upgrade. */
    @Test public void directStableUpgrade() throws Exception {
        assertTrue(directory("lab-library-seed").exists());
        Connection.Store registry = new Connection.Store(app);
        Connection old = retained();
        assertTrue("Stable pairing was not migrated", old.legacy);
        assertEquals(1, registry.list().size());
        registry.rememberStatus(old, old.check());
        Connection migrated = retained();
        assertEquals(old.deviceId, migrated.deviceId);
        assertTrue(Connection.secret(migrated.libraryId));
        assertPrimaryOrganization(migrated);
        LocalTrashStore trash = new LocalTrashStore(directory("trash"), migrated.deviceId);
        OfflineStore offline = new OfflineStore(directory("offline"), migrated.deviceId);
        assertTrue(trash.hidden().contains("FOREST"));
        assertEquals("Forest Study", trash.item("FOREST").getString("name"));
        assertFalse(offline.current.index.containsKey("FOREST"));
        assertTrue(new ImportQueue(directory("imports"), migrated).list().isEmpty());
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            verifyUpgradedCopy(scenario,migrated);
            waitForLibrary(scenario,migrated,true);
            String replica=LibraryUpgrade.copyId(migrated);
            assertEquals("Forest Study",new LocalTrashStore(directory("trash"),replica).item("FOREST").getString("name"));
            assertEquals("Alpine picks",new OrganizationStore(directory("organization"),replica).searches().getJSONObject(0).getString("name"));
        }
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
                captureMedia("connected-restore", FixtureView.GALLERY);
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

    private void confirmVerifiedTestPeer() throws Exception {
        // A TLS handshake replaces the entire panel. Scrolling the outgoing
        // screen cannot reveal this action and may consume the grant lifetime.
        checkpoint("peer-wait");
        assertTrue("Missing verified peer and library consent",
            device.wait(Until.hasObject(By.textContains("Test peer verified via mutual TLS. Allow this library only?")),10000));
        tapNativeText("Confirm test peer");
        assertTrue("Missing generated sample review",
            device.wait(Until.hasObject(By.textStartsWith("Review: two generated pixels")),5000));
        checkpoint("peer-reviewed");
    }

    // Test driver only. Simulate typing an invitation from the separate runner display.
    private void enterRunnerInvitation() throws Exception {
        tapNativeText("Pair test runner");
        java.nio.file.Path display=directory("bridge-reply").toPath();
        Files.deleteIfExists(display);
        Files.write(directory("bridge-offer").toPath(),"ready".getBytes(StandardCharsets.US_ASCII));
        for(int i=0;i<150&&!Files.exists(display);i++)Thread.sleep(100);
        String code=new String(Files.readAllBytes(display),StandardCharsets.US_ASCII);
        Files.delete(display);
        UiObject2 entry=device.wait(Until.findObject(By.desc("Test invitation")),5000);
        assertNotNull(entry);
        entry.setText(code);
        tapNativeText("Check invitation");
        assertTrue(device.wait(Until.hasObject(By.textContains(code.split(":")[1])),5000));
        tapNativeText("Fingerprint matches");
    }

    // The underlying screen is visible even while the departing review still owns input.
    private void openFieldNotesImport(ActivityScenario<MainActivity> scenario) throws Exception {
        assertTrue(device.wait(Until.gone(By.text("Import into Field notes?")),5000));
        AtomicBoolean focused=new AtomicBoolean();
        long end=SystemClock.elapsedRealtime()+5000;
        do {
            scenario.onActivity(a->focused.set(a.hasWindowFocus()));
            if(focused.get())break;
            SystemClock.sleep(50);
        } while(SystemClock.elapsedRealtime()<end);
        assertTrue("Library did not regain input after Cancel",focused.get());
        assertTrue(device.wait(Until.hasObject(By.text("Field notes")),5000));
        tapNativeText("Add media");
        assertTrue("Import menu did not open",device.wait(Until.hasObject(By.text("Import into Field notes")),5000));
    }

    private void tapNativeText(String text) throws Exception {
        long tapStart=SystemClock.elapsedRealtime();
        // A dialog can still be replacing its controls. Never swipe the
        // outgoing screen simply because the first lookup missed a button.
        UiObject2 target=device.findObject(By.text(text).enabled(true));
        if(target==null && measureStart!=0){
            target=device.wait(Until.findObject(By.text(text).enabled(true)),750);
            if(target!=null)settledTaps++;
        }
        if(target==null){
            try{new androidx.test.uiautomator.UiScrollable(new androidx.test.uiautomator.UiSelector().scrollable(true)).scrollIntoView(new androidx.test.uiautomator.UiSelector().text(text));}catch(Exception ignored){}
            target=device.wait(Until.findObject(By.text(text).enabled(true)),measureStart!=0?9250:10000);
        }
        assertNotNull("Missing native action: "+text,target);target.click();
        long spent=SystemClock.elapsedRealtime()-tapStart;
        if(measureStart!=0 && spent>1500)
            android.util.Log.i("WingShelfViewer","Slow tap "+(nativeTaps+1)+" seconds="+(spent/1000.0));
        nativeTapMs+=spent;nativeTaps++;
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

    // Keep deterministic timing checks in the instrumentation APK. The regular
    // app has no test bridge. These helpers are never called on the old build.
    private static java.lang.reflect.Field activityField(String name) throws ReflectiveOperationException {
        java.lang.reflect.Field field = MainActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Object state(MainActivity app, String name) {
        try {
            return activityField(name).get(app);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError("Missing state: " + name, error);
        }
    }

    private static Object invoke(MainActivity app, String name, Class<?>[] types, Object... args) {
        try {
            java.lang.reflect.Method method = MainActivity.class.getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method.invoke(app, args);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError("Action failed: " + name, error);
        }
    }

    private static boolean current(MainActivity app, Connection connection, int epoch) {
        return (boolean)invoke(app, "currentLibrary", new Class<?>[]{Connection.class, int.class}, connection, epoch);
    }

    private void waitForLibrary(ActivityScenario<MainActivity> scenario, Connection expected, boolean online) {
        long end = SystemClock.elapsedRealtime() + 45000;
        AtomicBoolean ready = new AtomicBoolean();
        while (SystemClock.elapsedRealtime() < end) {
            scenario.onActivity(a -> {
                Connection c = (Connection)state(a, "connection");
                ready.set(c != null && c.deviceId.equals(expected.deviceId)
                    && (boolean)state(a, "online") == online && (boolean)state(a, "offlineReady")
                    && !(boolean)invoke(a, "librarySwitchBlocked", new Class<?>[0]));
            });
            if (ready.get()) return;
            SystemClock.sleep(150);
        }
        fail("Selected library did not become ready");
    }

    private void manage(String selected, String other, String image) throws Exception {
        tapNativeText("Manage libraries  ›");
        assertTrue("Missing selected library",
            device.wait(Until.hasObject(By.desc("Selected library: Eagle connection: " + selected)), 12000));
        assertTrue("Missing second library",
            device.wait(Until.hasObject(By.desc("Switch to Eagle connection: " + other).enabled(true)), 12000));
        capture(image);
    }

    private void assertPrimaryOrganization(Connection first) throws Exception {
        OrganizationStore org = new OrganizationStore(directory("organization"), first.deviceId);
        assertTrue(org.folderDecorations().getJSONObject("NATURE").getBoolean("pinned"));
        JSONObject search = org.searches().getJSONObject(0);
        assertTrue(search.getBoolean("favorite"));
        assertEquals("Alpine picks", search.getString("name"));
        assertEquals(Collections.singleton("FOREST"), prefs("offline-settings").getStringSet(
            "sync." + first.deviceId + ".excludeItems", Collections.emptySet()));
    }

    @Test public void multiLibraryConnected() throws Exception {
        Connection.Store registry = new Connection.Store(app);
        Connection first = retained();
        assertPrimaryOrganization(first);
        registry.rename(first.deviceId, "Alpine");
        File input = directory("lab-secondary");
        String url = new String(Files.readAllBytes(input.toPath()), StandardCharsets.UTF_8).trim();
        Files.delete(input.toPath());
        assertTrue(url.startsWith("eaglemobile://pair?host=10.0.2.2&"));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            try {
                waitForConnection(true);
                waitForLibrary(scenario, first, true);
                Connection[] previous = new Connection[1];
                int[] epoch = new int[1];
                scenario.onActivity(a -> {
                    previous[0] = (Connection)state(a, "connection");
                    epoch[0] = (int)state(a, "generation");
                    assertTrue(current(a, previous[0], epoch[0]));
                    assertTrue("First library should allow edits", (boolean)state(a, "editingAllowed"));
                });
                tapNativeText("Manage libraries  ›");
                tapNativeText("Connect Eagle");
                assertTrue(device.wait(Until.hasObject(By.text("Scan QR code")), 10000));
                // Submit the same synthetic one-time URL the QR decoder passes
                // to the activity without placing it on the clipboard or screen.
                scenario.onActivity(a -> invoke(a, "pair", new Class<?>[]{String.class, String.class}, url, "Lab Android"));
                assertTrue(device.wait(Until.hasObject(By.text("Add media")),20000));
                tapNativeText("Eagle connection");
                waitForConnection(true);
                assertEquals(4, registry.list().size());
                Connection second = registry.load();
                assertFalse("Pairing was replaced", first.deviceId.equals(second.deviceId));
                assertFalse("The new endpoint must be read only", second.check().getBoolean("metadataEditing"));
                waitForLibrary(scenario, second, true);
                scenario.onActivity(a -> {
                    assertFalse("Stale callback accepted", current(a, previous[0], epoch[0]));
                    assertFalse("Permission leaked", (boolean)state(a, "editingAllowed"));
                    assertTrue("Exclusions leaked", ((java.util.Set<?>)state(a, "excludedItems")).isEmpty());
                    assertEquals(0, ((EditJournal)state(a, "editJournal")).count());
                    assertNull("Downloads leaked", ((OfflineStore)state(a, "offlineStore")).current);
                    // Start a real download. Switch in the same main thread turn
                    // so even a fast loopback transfer cannot finish first.
                    try {
                        activityField("syncAll").setBoolean(a, true);
                    } catch (ReflectiveOperationException error) {
                        throw new AssertionError(error);
                    }
                    invoke(a, "startSync", new Class<?>[]{boolean.class}, true);
                    assertTrue("Sync did not start", (boolean)state(a, "syncing"));
                    assertTrue("Switch permitted during sync", (boolean)invoke(a, "librarySwitchBlocked", new Class<?>[0]));
                    invoke(a, "switchLibrary", new Class<?>[]{Connection.class}, previous[0]);
                    assertTrue("Switched with a transfer pending",
                        second.deviceId.equals(((Connection)state(a, "connection")).deviceId));
                });
                waitForLibrary(scenario, second, true);
                OfflineStore downloads = new OfflineStore(directory("offline"), second.deviceId);
                assertNotNull("Second download failed", downloads.current);
                assertEquals(5, downloads.current.count);
                assertEquals("Second Library", downloads.row("MOUNTAIN").getString("name"));
                assertTrue(downloads.complete(downloads.current.ref("MOUNTAIN", "media")));
                manage(second.displayName(), "Alpine", "libraries-live");
                device.findObject(By.desc("Switch to Eagle connection: Alpine")).click();
                waitForLibrary(scenario, first, true);
                scenario.onActivity(a -> {
                    // The ID matches again after A -> B -> A; the old result
                    // must still be rejected, even against today's connection.
                    assertFalse(current(a, (Connection)state(a, "connection"), epoch[0]));
                    assertEquals(1, ((EditJournal)state(a, "editJournal")).count());
                    assertTrue((boolean)state(a, "editingAllowed"));
                });
                assertEquals("Alpine", retained().displayName());
                assertPrimaryOrganization(first);
                registry.rename(second.deviceId, "Archive");
                // Leave a deletion in the inactive fixture for the next process.
                LocalTrashStore trash = new LocalTrashStore(directory("trash"), second.deviceId);
                trash.move(downloads, Collections.singleton("FOREST"), false);
                trash.reconcile(downloads);
                waitForPage(scenario, "primary live catalog after switch",
                    "location.hostname==='10.0.2.2' && document.querySelector('#gallery [data-item-id=MOUNTAIN] .tile-hit')?.getAttribute('aria-label')==='Mountain Study' && document.querySelector('#quick-access')?.textContent.includes('Alpine picks')");
                onWebView().withElement(findElement(Locator.CSS_SELECTOR, "#open-sidebar")).perform(webClick());
                waitForPage(scenario, "selected library in navigation",
                    "document.querySelector('#library-switcher')?.textContent.includes('Alpine') && document.querySelector('#library-switcher').getBoundingClientRect().x>=0");
                capture("library-navigation");
                tapWebAction(scenario, "#library-switcher");
                assertTrue("Drawer did not open the manager",
                    device.wait(Until.hasObject(By.desc("Selected library: Eagle connection: Alpine")), 15000));
                android.util.Log.i("TestRunner", "Closing completed WingShelf scenario");
            } catch (Exception | AssertionError failure) {
                try { capture("failed"); } catch (Exception | AssertionError secondary) { failure.addSuppressed(secondary); }
                throw failure;
            }
        }
    }

    @Test public void multiLibraryOffline() throws Exception {
        Connection.Store registry = new Connection.Store(app);
        assertEquals(4, registry.list().size());
        Connection first = registry.load(), second = registry.list().stream().filter(c->!c.local()&&!c.deviceId.equals(first.deviceId)).findFirst().get();
        assertEquals("Alpine", first.displayName());
        assertEquals("Archive", second.displayName());
        assertPrimaryOrganization(first);
        assertTrue(new OfflineStore(directory("offline"), first.deviceId).current.restored.contains("MOUNTAIN"));
        assertTrue(new LocalTrashStore(directory("trash"), first.deviceId).hidden().isEmpty());
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            try {
                waitForConnection(false);
                waitForLibrary(scenario, first, false);
                manage("Alpine", "Archive", "libraries-offline");
                device.findObject(By.desc("Switch to Eagle connection: Archive")).click();
                waitForLibrary(scenario, second, false);
                assertEquals("Archive", registry.load().displayName());
                assertTrue(new LocalTrashStore(directory("trash"), second.deviceId).hidden().contains("FOREST"));
                OrganizationStore org = new OrganizationStore(directory("organization"), second.deviceId);
                assertEquals(0, org.searches().length());
                assertEquals(0, org.folderDecorations().length());
                scenario.onActivity(a -> {
                    OfflineStore offline = (OfflineStore)state(a,"offlineStore");
                    assertTrue(offline.current.restored.isEmpty());
                    assertFalse(offline.current.index.containsKey("FOREST"));
                    assertTrue((boolean)state(a, "syncAll"));
                    assertTrue(((java.util.Set<?>)state(a, "excludedItems")).isEmpty());
                    assertFalse((boolean)state(a, "editingAllowed"));
                });
                waitForPage(scenario, "secondary offline gallery",
                    "location.hostname.endsWith('.eagle.invalid') && document.querySelectorAll('#gallery .tile-hit').length===4 && !document.querySelector('#gallery [data-item-id=FOREST]') && document.querySelector('#gallery [data-item-id=MOUNTAIN] .tile-hit')?.getAttribute('aria-label')==='Second Library' && document.querySelector('#library-switcher')?.textContent.includes('Archive') && !document.querySelector('#quick-access').textContent.includes('Alpine picks')");
                captureMedia("library-secondary", FixtureView.GALLERY);
                android.util.Log.i("TestRunner", "Closing completed WingShelf scenario");
            } catch (Exception | AssertionError failure) {
                try { capture("failed"); } catch (Exception | AssertionError secondary) { failure.addSuppressed(secondary); }
                throw failure;
            }
        }
    }

    @Test public void localAiConnected() throws Exception {
        Connection owner=retained();
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            try{
                waitForConnection(true);
                waitForLibrary(scenario,owner,true);
                tapNativeText("Manage libraries  ›");
                // Run in one UI turn so the real check cannot complete before Back.
                scenario.onActivity(a->{
                    if(!(boolean)state(a,"checking"))invoke(a,"check",new Class<?>[]{boolean.class},true);
                    assertTrue((boolean)state(a,"checking"));
                    a.switchLibrary((Connection)state(a,"connection"));
                    assertNotNull(state(a,"openAfterSwitch"));
                    a.onBackPressed();
                    assertNull(state(a,"openAfterSwitch"));
                    assertEquals("libraries",state(a,"screen"));
                });
                String selected="Selected library: Eagle connection: "+owner.displayName();
                if(!device.hasObject(By.desc(selected)))
                    new androidx.test.uiautomator.UiScrollable(new androidx.test.uiautomator.UiSelector().scrollable(true))
                        .scrollIntoView(new androidx.test.uiautomator.UiSelector().description(selected));
                UiObject2 entry=device.wait(Until.findObject(By.desc(selected).enabled(true)),10000);
                assertNotNull(entry);
                assertTrue(device.hasObject(By.desc("Manage "+owner.displayName())));
                capture("library-picker");
                entry.click();
                waitForPage(scenario,"live local AI entry","location.hostname==='10.0.2.2' && document.querySelectorAll('#gallery .tile-hit').length===5");
                tapWebAction(scenario,"#open-sidebar");
                waitForPage(scenario,"PC library menu","document.querySelector('#device-ai').getAttribute('aria-label')==='Local AI · PC library'");
                tapWebAction(scenario,"#device-ai");
                assertTrue(device.wait(Until.hasObject(By.textStartsWith("PC library only")),10000));
                capture("pc-ai-access");
                device.pressBack();
                waitForPage(scenario,"gallery after PC status","document.querySelectorAll('#gallery .tile-hit').length===5");
                UiObject2 settings=device.wait(Until.findObject(By.desc("Settings")),10000);
                assertNotNull(settings);
                settings.click();
                waitForPage(scenario,"settings","document.querySelector('#settings-dialog').open");
                tapWebAction(scenario,"[data-settings-tab=playback]");
                waitForPage(scenario,"playback settings","!document.querySelector('#settings-playback').hidden && document.querySelector('#pref-gif-detail').checked");
                tapWebAction(scenario,"#quiet-playback");
                waitForPage(scenario,"quiet preset","!document.querySelector('#pref-gif-detail').checked && document.querySelector('#pref-video-muted').checked && document.querySelector('#pref-gallery-video').value==='static'");
                capture("quiet-playback");
                tapWebAction(scenario,"#undo-setting");
                waitForPage(scenario,"restore playback settings","document.querySelector('#pref-gif-detail').checked && document.querySelector('#undo-setting').hidden");
                tapWebAction(scenario,"#find-setting");
                waitForPage(scenario,"find settings","document.querySelector('#setting-finder').open");
                scenario.onActivity(a->web(a.getWindow().getDecorView()).evaluateJavascript(
                    "(()=>{let q=document.querySelector('#setting-query');q.value='no such option';q.dispatchEvent(new Event('input'))})()",null));
                waitForPage(scenario,"empty results","!document.querySelector('#setting-hits button')");
                scenario.onActivity(a->web(a.getWindow().getDecorView()).evaluateJavascript(
                    "(()=>{let q=document.querySelector('#setting-query');q.value='haptic';q.dispatchEvent(new Event('input'))})()",null));
                waitForPage(scenario,"only feedback","document.querySelectorAll('#setting-hits button').length===1");
                capture("find-settings");
                tapWebAction(scenario,"#setting-hits button");
                waitForPage(scenario,"focus without activation","document.activeElement.id==='pref-haptics' && !document.activeElement.checked && !document.querySelector('#settings-interaction').hidden");
                waitForPage(scenario,"Android feedback hook ready","typeof window.eagleMobileNativeHaptic==='function'");
                tapWebAction(scenario,"#pref-haptics");
                waitForPage(scenario,"feedback enabled","document.querySelector('#pref-haptics').checked");
                tapWebAction(scenario,"#try-haptic");
                waitForPage(scenario,"native haptic response","/^Android (accepted|declined)/.test(document.querySelector('#haptic-result').textContent)");
                capture("touch-response");
                tapWebAction(scenario,"#pref-haptics");
                tapWebAction(scenario,"[data-settings-tab=privacy]");
                tapWebAction(scenario,"#local-ai");
                tapNativeText("Find local models");
                tapNativeText("lab:vision · 111111111111");
                UiObject2 prompt=device.wait(Until.findObject(By.clazz("android.widget.EditText")),10000);
                assertNotNull(prompt);
                prompt.setText("lab question");
                tapNativeText("Send text to PC");
                assertTrue("Missing fixture answer",device.wait(Until.hasObject(By.textContains("Synthetic answer")),15000));
                tapNativeText("Clear chat");
                assertTrue(device.wait(Until.gone(By.textContains("Synthetic answer")),5000));
                tapNativeText("Find local models");
                tapNativeText("lab:vision · 111111111111");
                prompt=device.wait(Until.findObject(By.clazz("android.widget.EditText")),10000);
                assertNotNull(prompt);
                prompt.setText("lab cancel");
                tapNativeText("Send text to PC");
                assertTrue(device.wait(Until.hasObject(By.textContains("Waiting for the paired PC")),10000));
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED);
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
                scenario.onActivity(a->assertNull("Abandoned AI dialog",state(a,"localAI")));
                waitForPage(scenario,"settings still open","document.querySelector('#settings-dialog').open");
                tapWebAction(scenario,"#close-settings");
                tapWebAction(scenario,"[data-item-id=MOUNTAIN] .tile-hit");
                waitForPage(scenario,"suggestions available","document.querySelector('#detail').open && !document.querySelector('#ai-suggest').hidden");
                tapWebAction(scenario,"#ai-suggest");
                tapNativeText("Find local models");
                tapNativeText("lab:vision · 111111111111");
                tapNativeText("Load PC image");
                tapNativeText("Analyze this image");
                assertTrue("Missing fixture suggestions",device.wait(Until.hasObject(By.textContains("Synthetic peaks")),15000));
                capture("local-ai");
                device.pressBack();
                waitForPage(scenario,"no automatic edit","document.querySelector('#detail').open && !document.querySelector('#detail').textContent.includes('Synthetic peaks')");
                device.pressBack();
                waitForPage(scenario,"gallery again","!document.querySelector('#detail').open && document.querySelectorAll('#gallery .tile-hit').length===5");
                tapWebAction(scenario,"#gallery-menu-open");
                tapWebAction(scenario,"#edit-gallery");
                tapWebAction(scenario,"[data-item-id=MOUNTAIN] .tile-hit");
                tapWebAction(scenario,"[data-item-id=COAST] .tile-hit");
                tapWebAction(scenario,"#selection-more");
                waitForPage(scenario,"two eligible PC images","!document.querySelector('#ai-review').hidden");
                tapWebAction(scenario,"#ai-review");
                tapNativeText("Find local models");
                tapNativeText("lab:vision · 111111111111");
                tapNativeText("Review selected images");
                assertTrue(device.wait(Until.hasObject(By.textContains("Preview 1 of 2")),15000));
                tapNativeText("Include image");
                assertTrue(device.wait(Until.hasObject(By.textContains("Preview 2 of 2")),15000));
                tapNativeText("Include image");
                assertTrue(device.wait(Until.hasObject(By.textContains("2 approved")),10000));
                assertFalse(device.hasObject(By.textContains("Synthetic peaks")));
                tapNativeText("Analyze approved images");
                assertTrue(device.wait(Until.hasObject(By.textContains("Review suggestions")),20000));
                assertTrue(device.wait(Until.hasObject(By.textContains("MOUNTAIN · lab:vision")),10000));
                assertTrue(device.wait(Until.hasObject(By.textContains("COAST · lab:vision")),10000));
                capture("reviewed-images");
                waitForPage(scenario,"selection retained without edits","document.querySelector('#selection-count').textContent==='2 selected' && !document.querySelector('#gallery').textContent.includes('Synthetic peaks')");
                // Rebind the disposable connection through the same teardown used by library switches.
                scenario.onActivity(a->{
                    assertNotNull(state(a,"localAI"));
                    invoke(a,"activateLibrary",new Class<?>[]{Connection.class},a.activeLibrary());
                    assertNull(state(a,"localAI"));
                });
                assertTrue(device.wait(Until.gone(By.textContains("Review suggestions")),5000));
                waitForLibrary(scenario,owner,true);
            }catch(Exception|AssertionError failure){
                try{capture("failed");}catch(Exception|AssertionError e){failure.addSuppressed(e);}
                throw failure;
            }
        }
    }

    @Test public void feedConnected() throws Exception { reviewFeed(true); }
    @Test public void feedOffline() throws Exception { reviewFeed(false); }

    private static final String FEED_GALLERY =
        "JSON.stringify([Array.from(document.querySelectorAll('#gallery [data-item-id]'),e=>e.dataset.itemId)," +
        "document.querySelector('#heading').textContent,document.querySelector('#search').value," +
        "document.querySelector('#filters .selected')?.dataset.type,document.querySelector('#sort-select').value," +
        "document.querySelector('#shuffle-gallery').getAttribute('aria-pressed'),Math.round(scrollY)])";

    // Dedicated entry for a clean disposable emulator, independent of a paired server.
    @Test public void selectedFeedSandbox() throws Exception {
        Connection.Store registry=new Connection.Store(app);
        assertTrue(registry.list().isEmpty());
        Connection local=LocalLibrary.create(app.getFilesDir(),"Feed study","");
        OfflineStore store=LocalLibrary.storage(app.getFilesDir(),local.deviceId);
        String image=stripedStudy(store,70,false,false);
        for(int i=0;i<6;i++)stripedStudy(store,71+i,true,false);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        VideoGif animation=new VideoGif(bytes,64,48);
        int[] pixels=new int[64*48];
        java.util.Arrays.fill(pixels,0xffff0000);animation.frame(pixels,11);
        java.util.Arrays.fill(pixels,0xff0000ff);animation.frame(pixels,29);animation.finish();
        String gif=LocalLibrary.add(store,new ByteArrayInputStream(bytes.toByteArray()),"Two colors.gif","image/gif",null).getString("id");
        for(int i=0;i<5;i++)stripedStudy(store,90+i,false,false);
        String clip;
        try(java.io.InputStream video=app.getAssets().open("diagnostics/avc.mp4")){
            clip=LocalLibrary.add(store,video,"Motion.mp4","video/mp4",null).getString("id");
        }
        stripedStudy(store,96,true,false);
        registry.save(local);
        device.wakeUp();
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->a.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
            try{
                waitForLibrary(scenario,local,false);
                assertTrue("Missing library entry",device.wait(Until.hasObject(By.text("Open library").enabled(true)),15000));
                device.waitForIdle(1500);
                tapNativeText("Open library");
                waitForPage(scenario,"offline document","location.hostname.endsWith('.eagle.invalid') && document.readyState==='complete'");
                reviewSelectedFeed(scenario,local,image,gif,clip);
            }catch(AssertionError failure){
                capture("feed-start-failed");
                throw failure;
            }
        }
    }

    private void reviewSelectedFeed(ActivityScenario<MainActivity> scenario,Connection local,String image,String gif,String clip)throws Exception{
        String key="'eagle-mobile-viewer.feed.v1:last:"+local.deviceId+"'";
        waitForPage(scenario,"mixed gallery","document.querySelectorAll('#gallery .tile-hit').length>3 && !document.querySelector('#feed-open').disabled");
        tapWebAction(scenario,"#gallery-menu-open");
        tapWebAction(scenario,"#edit-gallery");
        for(String id:new String[]{gif,clip,image}){
            String tile="#gallery [data-item-id='"+id+"'] .tile-hit";
            tapWebAction(scenario,tile);
            waitForPage(scenario,"picked tile","document.querySelector("+JSONObject.quote(tile)+").getAttribute('aria-pressed')==='true'");
        }
        waitForPage(scenario,"freeze selected order","(()=>{const rows=[...document.querySelectorAll('#gallery [data-item-id]')];"+
            "window.__picks=rows.filter(r=>r.querySelector('.tile-hit[aria-pressed=true]')).map(r=>r.dataset.itemId);"+
            "const other=rows.find(r=>!__picks.includes(r.dataset.itemId));if(!other||__picks.length!==3)return false;"+
            "window.__oldBookmark=localStorage.getItem("+key+");localStorage.setItem("+key+",other.dataset.itemId);window.__keep=other.dataset.itemId;"+
            "document.querySelector('#feed-selection').addEventListener('click',()=>window.__atPick=Math.round(scrollY),{once:true});return true})()");
        tapWebAction(scenario,"#feed-selection");
        String dialog="document.querySelector('#feed-dialog')";
        waitForPage(scenario,"first pick",dialog+".open && "+dialog+".dataset.active===__picks[0] && document.querySelector('#feed-position').textContent==='1 / 3'");
        capture("feed-selected");
        tapWebAction(scenario,"#feed-auto");
        waitForPage(scenario,"second pick",dialog+".dataset.active===__picks[1]");
        waitForPage(scenario,"stop at last pick",dialog+".dataset.active===__picks[2] && "+dialog+".dataset.auto==='false' && document.querySelector('#feed-next').disabled");
        device.pressBack();
        waitForPage(scenario,"return to selected tiles","!"+dialog+".open && Math.abs(scrollY-__atPick)<2 && localStorage.getItem("+key+")===__keep && "+
            "JSON.stringify([...document.querySelectorAll('#gallery .tile-hit[aria-pressed=true]')].map(e=>e.closest('[data-item-id]').dataset.itemId))===JSON.stringify(__picks)");
        // Save the explicit temporary gallery, then play it outside that gallery.
        tapWebAction(scenario,"#open-selection");
        waitForPage(scenario,"ordered temporary gallery","!document.querySelector('#return-gallery').hidden && "+
            "JSON.stringify([...document.querySelectorAll('#gallery [data-item-id]')].map(e=>e.dataset.itemId))===JSON.stringify(__picks)");
        tapWebAction(scenario,"#gallery-menu-open");
        tapWebAction(scenario,"#fixed-open");
        waitForPage(scenario,"fixed feed name","(()=>{const e=document.querySelector('#fixed-name');if(!e.offsetWidth)return false;e.value='Neutral trio';return true})()");
        tapWebAction(scenario,"#fixed-save");
        waitForPage(scenario,"new feed without position","document.querySelector('#fixed-list .fixed-start') && !document.querySelector('#fixed-list .fixed-resume')");
        tapWebAction(scenario,"#fixed-list .fixed-start");
        waitForPage(scenario,"fixed first",dialog+".open && "+dialog+".dataset.active===__picks[0]");
        awaitFeedWindow(scenario);
        int cx=device.getDisplayWidth()/2,h=device.getDisplayHeight();
        assertTrue(device.swipe(cx,h*3/4,cx,h/5,45));
        waitForPage(scenario,"fixed second",dialog+".dataset.active===__picks[1] && document.querySelector('#feed-position').textContent==='2 / 3'");
        device.pressBack();
        waitForPage(scenario,"back to fixed source","!"+dialog+".open && !document.querySelector('#return-gallery').hidden && localStorage.getItem("+key+")===__keep");
        device.pressBack();
        waitForPage(scenario,"fixed selection restored","document.querySelector('#return-gallery').hidden && document.querySelectorAll('#gallery .tile-hit[aria-pressed=true]').length===3");
        tapWebAction(scenario,"#selection-done");
        tapWebAction(scenario,"#gallery-menu-open");
        tapWebAction(scenario,"#fixed-open");
        waitForPage(scenario,"fixed resume available","document.querySelector('#fixed-editor').hidden && !!document.querySelector('#fixed-list .fixed-resume')");
        capture("feed-fixed");
        tapWebAction(scenario,"#fixed-list .fixed-resume");
        waitForPage(scenario,"resume exact media",dialog+".open && "+dialog+".dataset.active===__picks[1] && document.querySelector('#feed-position').textContent==='2 / 3'");
        device.pressBack();
        waitForPage(scenario,"normal position unchanged","!"+dialog+".open && localStorage.getItem("+key+")===__keep");
        waitForPage(scenario,"restore fixture position","(()=>{if(__oldBookmark===null)localStorage.removeItem("+key+");else localStorage.setItem("+key+",__oldBookmark);return true})()");
        waitForPage(scenario,"leave selection","document.querySelector('#selection-bar').hidden");
    }

    private void reviewSavedPosition(ActivityScenario<MainActivity> scenario) throws Exception {
        tapWebAction(scenario,"#filter-open");
        tapWebAction(scenario,"#filter-saved-open");
        waitForPage(scenario,"save feed profile","document.querySelector('#saved-dialog').open");
        scenario.onActivity(a->web(a.getWindow().getDecorView()).evaluateJavascript("document.querySelector('#saved-name').value='Study pair'",null));
        tapWebAction(scenario,"#saved-add");
        waitForPage(scenario,"profile saved","document.querySelector('#saved-list .org-row-name')?.textContent==='Study pair'");
        tapWebAction(scenario,"#saved-list .saved-feed");
        String active="document.querySelector('#feed-dialog').open && document.querySelector('#feed-stream .feed-item[data-active=true] img')?.naturalWidth>0";
        waitForPage(scenario,"profile first item",active+" && document.querySelector('#feed-position').textContent==='1 / 2'");
        awaitFeedWindow(scenario);
        int x=device.getDisplayWidth()/2,h=device.getDisplayHeight();
        assertTrue(device.swipe(x,h*3/4,x,h/5,45));
        waitForPage(scenario,"remember second card",active+" && document.querySelector('#feed-position').textContent==='2 / 2' && (window.__profileItem=document.querySelector('#feed-dialog').dataset.active)");
        device.pressBack();
        waitForPage(scenario,"profile gallery","!document.querySelector('#feed-dialog').open && document.querySelectorAll('#gallery .tile-hit').length===2");
        tapWebAction(scenario,"#filter-open");
        tapWebAction(scenario,"#filter-saved-open");
        waitForPage(scenario,"resume choice","document.querySelector('#saved-list .saved-resume')?.offsetWidth>0");
        waitForWebFrame(scenario,"resume choice ready");
        capture("profile-resume");
        tapWebAction(scenario,"#saved-list .saved-resume");
        waitForPage(scenario,"resume same ID",active+" && document.querySelector('#feed-dialog').dataset.active===window.__profileItem && document.querySelector('#feed-position').textContent==='2 / 2' && document.querySelector('#feed-dialog').dataset.auto==='false'");
        awaitFeedWindow(scenario);
        device.pressBack();
        waitForPage(scenario,"profile return","!document.querySelector('#feed-dialog').open && document.querySelectorAll('#gallery .tile-hit').length===2");
    }

    private void waitForFeed(ActivityScenario<MainActivity> scenario, String id, String check) throws Exception {
        waitForPage(scenario, "active feed item " + id, "(()=>{" +
            "const d=document.querySelector('#feed-dialog'),stream=document.querySelector('#feed-stream')," +
            "active=stream.querySelectorAll('.feed-item[data-active=true]'),card=active[0];" +
            "if(!d.open||d.dataset.active!=='" + id + "'||active.length!==1||card.dataset.itemId!==d.dataset.active)return false;" +
            "const r=card.getBoundingClientRect(),s=stream.getBoundingClientRect(),mid=s.top+s.height/2;" +
            "return r.top<mid&&r.bottom>mid&&stream.querySelectorAll('.feed-item').length<=5" +
            "&&!stream.querySelector('.feed-item:not([data-active=true]) :is(video,[data-native-video])')" +
            "&&!document.querySelector('#gallery video')&&(" + check + ")})()");
    }

    /** The first immersive window can be covered by Android's own gesture tutorial. */
    private void awaitFeedWindow(ActivityScenario<MainActivity> scenario) {
        long end = SystemClock.elapsedRealtime() + 15000;
        boolean acknowledged = false;
        AtomicBoolean focused = new AtomicBoolean();
        while (SystemClock.elapsedRealtime() < end) {
            if (!acknowledged && device.hasObject(By.text("Viewing full screen"))
                    && device.hasObject(By.textContains("swipe down from the top"))) {
                UiObject2 button = device.findObject(By.text(java.util.regex.Pattern.compile("(?i)Got it")));
                assertNotNull("Fullscreen tutorial button missing",button);
                String source = button.getApplicationPackage();
                assertTrue("Unexpected fullscreen tutorial owner: " + source,
                    "android".equals(source) || "com.android.systemui".equals(source));
                button.click();
                acknowledged = true;
                android.util.Log.i("WingShelfLab","Acknowledged Android fullscreen tutorial");
                assertTrue("Fullscreen tutorial still visible",device.wait(Until.gone(By.text("Viewing full screen")),5000));
            }
            scenario.onActivity(a -> focused.set(a.hasWindowFocus() && (boolean)state(a, "nativeFocus")));
            if (focused.get()) return;
            SystemClock.sleep(120);
        }
        fail("The immersive feed must own window focus before a playback gesture");
    }

    private void repairMusic(ActivityScenario<MainActivity> scenario)throws Exception{
        android.content.SharedPreferences prefs=app.getSharedPreferences("feed-playlist",0);
        assertEquals(0,new JSONArray(prefs.getString("tracks","[]")).length());
        JSONArray missing=new JSONArray().put("content://missing.invalid/a").put("content://missing.invalid/b");
        prefs.edit().putString("tracks",missing.toString()).apply();
        try{
            tapWebAction(scenario,"#feed-music");

            assertTrue(device.wait(Until.hasObject(By.text("2. Missing permission")),5000));
            device.waitForIdle(1000);
            capture("music-repair");
            tapNativeText("2. Missing permission");
            assertFalse(device.hasObject(By.text("Play from here · mute video")));
            tapNativeText("Move up");
            assertTrue(device.wait(Until.hasObject(By.res("android","button2")),5000));
            assertEquals(missing.getString(1),new JSONArray(prefs.getString("tracks","[]")).getString(0));
            tapNativeText("1. Missing permission");
            tapNativeText("Remove from playlist");
            assertTrue(device.wait(Until.hasObject(By.res("android","button2")),5000));
            JSONArray remaining=new JSONArray(prefs.getString("tracks","[]"));
            assertEquals(1,remaining.length());assertEquals(missing.getString(0),remaining.getString(0));
            device.pressBack();
            assertTrue(device.wait(Until.gone(By.res("android","button2")),5000));
            tapWebAction(scenario,"#feed-music");
            tapNativeText("Play");
            device.pressBack();
            assertTrue(device.wait(Until.gone(By.res("android","button2")),5000));
            checkMusic(scenario,false);
            prefs.edit().putString("tracks",missing.toString()).apply();
            verifyTrackRepair(scenario,prefs,missing);
        }finally{prefs.edit().remove("tracks").apply();}
    }

    private void verifyTrackRepair(ActivityScenario<MainActivity> scenario,android.content.SharedPreferences prefs,JSONArray missing)throws Exception{
        String file="WingShelfTone.wav";
        Uri fixture=tone(file);
        try{
            tapWebAction(scenario,"#feed-music");
            for(int pass=0;pass<2;pass++){
                assertTrue(device.wait(Until.hasObject(By.text("2. Missing permission")),10000));
                // The returning picker animates over a scrolling sheet. Activate
                // the actual accessible queue button, never stale screen coordinates.
                device.waitForIdle(2000);
                boolean activated=false;
                long until=SystemClock.elapsedRealtime()+5000;
                while(!activated&&SystemClock.elapsedRealtime()<until){
                    android.view.accessibility.AccessibilityNodeInfo root=InstrumentationRegistry.getInstrumentation().getUiAutomation().getRootInActiveWindow();
                    if(root!=null)for(android.view.accessibility.AccessibilityNodeInfo node:root.findAccessibilityNodeInfosByText("2. Missing permission")){
                        if(node.isVisibleToUser()&&node.isEnabled()&&node.isClickable()&&"2. Missing permission".contentEquals(node.getText())){
                            activated=node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK);
                            break;
                        }
                    }
                    if(!activated)SystemClock.sleep(100);
                }
                assertTrue("Inaccessible second row on pass "+pass,activated);
                assertTrue("Missing repair action on pass "+pass,device.wait(Until.hasObject(By.text("Choose file for this track…")),5000));
                device.waitForIdle(1500);
                tapNativeText("Choose file for this track…");
                assertTrue("Expected DocumentsUI",device.wait(Until.hasObject(By.pkg(
                    java.util.regex.Pattern.compile("com[.](google[.])?android[.]documentsui"))),20000));
                if(pass==0){
                    device.pressBack();
                    assertTrue("No return after cancel",device.wait(Until.hasObject(By.textContains("Selection canceled")),10000));
                    assertEquals(missing.toString(),prefs.getString("tracks",""));
                }
            }
            if(!device.wait(Until.hasObject(By.text(file)),5000)){
                UiObject2 roots=device.wait(Until.findObject(By.desc("Show roots")),10000);
                assertNotNull("Missing Downloads drawer",roots);roots.click();
                // The drawer replaces its accessibility nodes while sliding in.
                assertTrue(device.wait(Until.hasObject(By.text("Open from")),5000));
                device.waitForIdle(2000);
                android.graphics.Point center=null;
                long deadline=SystemClock.elapsedRealtime()+5000;
                while(center==null&&SystemClock.elapsedRealtime()<deadline){
                    try{
                        UiObject2 downloads=device.findObject(By.text("Downloads").enabled(true));
                        if(downloads!=null)center=downloads.getVisibleCenter();
                    }catch(androidx.test.uiautomator.StaleObjectException changed){/* Read again before the only tap. */}
                    if(center==null)SystemClock.sleep(100);
                }
                assertNotNull("Missing Downloads root",center);
                assertTrue(device.click(center.x,center.y));
                assertTrue(device.wait(Until.gone(By.text("Open from")),5000));
            }
            UiObject2 audio=device.wait(Until.findObject(By.text(file)),12000);
            assertNotNull("Synthetic WAV absent",audio);audio.click();
            UiObject2 open=device.wait(Until.findObject(By.text(java.util.regex.Pattern.compile("(?i)open"))),2000);
            if(open!=null)open.click();
            assertTrue("Track did not return to queue",device.wait(Until.hasObject(By.text("2. "+file)),15000));
            JSONArray repaired=new JSONArray(prefs.getString("tracks","[]"));
            assertEquals(2,repaired.length());assertEquals(missing.getString(0),repaired.getString(0));
            Uri linked=Uri.parse(repaired.getString(1));
            assertTrue(app.getContentResolver().getPersistedUriPermissions().stream().anyMatch(g->g.isReadPermission()&&linked.equals(g.getUri())));
            checkMusic(scenario,false);
            device.waitForIdle(1500);
            tapNativeText("Play");
            checkMusic(scenario,true);
            assertTrue(device.wait(Until.hasObject(By.textStartsWith("Playing · "+file)),10000));
            assertFalse(device.hasObject(By.textContains("Tap Play to listen.")));
            capture("music-linked");
            tapNativeText("Pause");
            assertTrue(device.wait(Until.hasObject(By.textStartsWith("Paused · "+file)),8000));
            UiObject2 entry=device.wait(Until.findObject(By.textEndsWith("2. "+file)),5000);
            assertNotNull(entry);entry.click();
            assertTrue(device.wait(Until.hasObject(By.text("Remove from playlist")),5000));
            tapNativeText("Remove from playlist");
            assertTrue(device.wait(Until.hasObject(By.text("1. Missing permission")),8000));
            checkMusic(scenario,false);
            assertFalse(app.getContentResolver().getPersistedUriPermissions().stream().anyMatch(g->linked.equals(g.getUri())));
            assertEquals(new JSONArray().put(missing.getString(0)).toString(),prefs.getString("tracks",""));
            device.pressBack();
            assertTrue(device.wait(Until.gone(By.res("android","button2")),5000));
        }finally{app.getContentResolver().delete(fixture,null,null);}
    }

    // A synthetic MediaStore row owned by this test exercises the actual audio
    // player independently of third-party picker UI and persisted SAF grants.
    private Uri tone()throws Exception{return tone(null);}
    private Uri tone(String download)throws Exception{
        android.content.ContentValues values=new android.content.ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME,download!=null?download:"WingShelf lab "+System.nanoTime()+".wav");
        values.put(MediaStore.MediaColumns.MIME_TYPE,"audio/wav");
        values.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri uri=app.getContentResolver().insert(download==null?MediaStore.Audio.Media.EXTERNAL_CONTENT_URI:MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
        assertNotNull(uri);
        try{
            int samples=8000*60;
            java.nio.ByteBuffer b=java.nio.ByteBuffer.allocate(44+2*samples).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            b.putInt(0x46464952).putInt(36+2*samples).putInt(0x45564157).putInt(0x20746d66).putInt(16);
            b.putShort((short)1).putShort((short)1).putInt(8000).putInt(16000).putShort((short)2).putShort((short)16);
            b.putInt(0x61746164).putInt(2*samples);
            for(int i=0;i<samples;i++)b.putShort((short)(256*Math.sin(i*Math.PI/10)));
            try(OutputStream out=app.getContentResolver().openOutputStream(uri)){out.write(b.array());}
            values.clear();values.put(MediaStore.MediaColumns.IS_PENDING,0);
            assertEquals(1,app.getContentResolver().update(uri,values,null,null));
            return uri;
        }catch(Exception|AssertionError failure){app.getContentResolver().delete(uri,null,null);throw failure;}
    }

    private void startTone(ActivityScenario<MainActivity> scenario,Uri uri)throws Exception{
        java.lang.reflect.Method play=FeedMusic.class.getDeclaredMethod("play",List.class,int.class);
        play.setAccessible(true);
        scenario.onActivity(a->{
            FeedMusic music=((NativeVideo)state(a,"videoPlayer")).music;
            try{play.invoke(music,Collections.singletonList(uri.toString()),0);}
            catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
        });
        checkMusic(scenario,true);
    }

    private void checkMusic(ActivityScenario<MainActivity> scenario,boolean playing)throws Exception{
        java.lang.reflect.Field field=FeedMusic.class.getDeclaredField("player");
        field.setAccessible(true);
        AtomicBoolean ok=new AtomicBoolean();
        long deadline=SystemClock.elapsedRealtime()+10000;
        do{
            scenario.onActivity(a->{
                try{
                    FeedMusic music=((NativeVideo)state(a,"videoPlayer")).music;
                    androidx.media3.common.Player player=(androidx.media3.common.Player)field.get(music);
                    ok.set(playing?player!=null&&player.isPlaying()&&player.getCurrentPosition()>100:player==null);
                }catch(ReflectiveOperationException error){throw new AssertionError(error);}
            });
            if(ok.get())return;
            SystemClock.sleep(150);
        }while(SystemClock.elapsedRealtime()<deadline);
        fail("Expected music playback="+playing);
    }

    private void reviewFeed(boolean live) throws Exception {
        Connection owner = new Connection.Store(app).load();
        assertNotNull(owner);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            try {
                waitForConnection(live);
                waitForLibrary(scenario, owner, live);
                tapNativeText("Open library");
                String origin = live ? "location.hostname==='10.0.2.2'" : "location.hostname.endsWith('.eagle.invalid')";
                waitForPage(scenario, "default gallery before feed", origin +
                    " && document.querySelectorAll('#gallery .tile-hit').length===5 && !document.querySelector('#feed-dialog').open");
                onWebView().withElement(findElement(Locator.CSS_SELECTOR, "#open-sidebar")).perform(webClick());
                waitForPage(scenario,"open coverage","document.querySelector('#open-insights')?.offsetWidth>0");
                tapWebAction(scenario,"#open-insights");
                waitForPage(scenario,"coverage loaded","document.querySelector('#insights-dialog').dataset.state==='ready'"+
                        "&&document.querySelector('#coverage-report').value.includes('Visible items: 5')"+
                        "&&!document.querySelector('#coverage-report').value.includes('MOUNTAIN')");
                if(live){
                    waitForPage(scenario,"known live coverage","document.querySelector('#coverage-groups [data-key=downloaded] [data-count]')?.dataset.count==='5'"+
                            "&&document.querySelector('#coverage-groups [data-key=missing]')?.disabled");
                    waitForWebFrame(scenario,"live coverage");
                    capture("coverage-live");
                    tapWebAction(scenario,"#coverage-groups [data-key=downloaded]");
                    waitForPage(scenario,"downloaded group","!document.querySelector('#insights-dialog').open&&"+
                            "document.querySelectorAll('#gallery .tile-hit').length===5&&!document.querySelector('#return-gallery').hidden");
                }else{
                    waitForPage(scenario,"offline boundary","document.querySelector('#coverage-report').value.includes('Downloaded subset')"+
                            "&&!document.querySelector('#coverage-report').value.includes('Not downloaded')"+
                            "&&!document.querySelector('#coverage-groups button')");
                    tapWebAction(scenario,"#coverage-details summary");
                    waitForPage(scenario,"reveal report","(document.querySelector('#coverage-report').scrollIntoView({block:'center',behavior:'instant'}),document.querySelector('#coverage-details').open)");
                    waitForWebFrame(scenario,"offline report");
                    capture("coverage-offline");
                    tapWebAction(scenario,"#coverage-select");
                    waitForPage(scenario,"report text selected","(()=>{const r=document.querySelector('#coverage-report');"+
                            "return document.activeElement===r&&r.selectionStart===0&&r.selectionEnd===r.value.length&&r.value.length>0})()");
                    waitForPage(scenario,"release selection","(document.querySelector('#coverage-report').blur(),true)");
                }
                device.pressBack();
                waitForPage(scenario,"leave coverage","!document.querySelector('#insights-dialog').open&&document.querySelector('#return-gallery').hidden&&document.querySelectorAll('#gallery .tile-hit').length===5");
                if (live) {
                    directVideo(scenario,"CLIP","Eagle live");
                    device.pressBack();
                    waitForPage(scenario,"leave live video","!document.querySelector('#detail').open");
                    UiObject2 settings = device.wait(Until.findObject(By.desc("Settings")), 10000);
                    assertNotNull("Native settings missing", settings);
                    settings.click();
                    waitForPage(scenario, "playback preferences", "document.querySelector('#settings-dialog').open");
                    onWebView().withElement(findElement(Locator.CSS_SELECTOR, "[data-settings-tab=playback]")).perform(webClick());
                    waitForPage(scenario, "playback tab visible",
                        "document.querySelector('#settings-playback').offsetWidth>0");
                    waitForWebFrame(scenario, "playback settings panel");
                    // Use Espresso-Web for the HTML checkbox in the nested scrolling panel.
                    // Exercise the normal change handler and verify each setting independently.
                    for (String key : new String[]{"autoplay", "muted", "loop"}) {
                        String selector = "#pref-video-" + key;
                        onWebView().withElement(findElement(Locator.CSS_SELECTOR, selector)).perform(webClick());
                        waitForPage(scenario, selector, "document.querySelector('" + selector + "').checked");
                    }
                    waitForWebFrame(scenario, "saved playback preferences");
                    device.pressBack();
                    waitForPage(scenario, "playback settings closed", "!document.querySelector('#settings-dialog').open");
                } else {
                    tapWebAction(scenario, "#filter-open");
                    tapWebAction(scenario, "#filters [data-type=image]");
                    waitForPage(scenario, "downloaded images", "document.querySelectorAll('#gallery .tile-hit').length===3");
                    scenario.onActivity(a->web(a.getWindow().getDecorView()).evaluateJavascript(
                        "(()=>{const f=document.querySelector('#filter-field');f.value='description';f.dispatchEvent(new Event('change'));"+
                        "const q=document.querySelector('#search');q.value='palette';q.dispatchEvent(new Event('input'))})()",null));
                    waitForPage(scenario,"search descriptions offline","document.querySelectorAll('#gallery .tile-hit').length===1 && !!document.querySelector('#gallery [data-item-id=FOREST]')");
                    scenario.onActivity(a->web(a.getWindow().getDecorView()).evaluateJavascript(
                        "(()=>{const f=document.querySelector('#filter-field');f.value='title';f.dispatchEvent(new Event('change'))})()",null));
                    waitForPage(scenario,"titles exclude description matches","document.querySelector('#status').textContent==='No matching media found.' && document.querySelectorAll('#gallery .tile-hit').length===0");
                    scenario.onActivity(a->web(a.getWindow().getDecorView()).evaluateJavascript(
                        "(()=>{const f=document.querySelector('#filter-field');f.value='';f.dispatchEvent(new Event('change'));document.querySelector('#search-clear').click()})()",null));
                    waitForPage(scenario,"clear scoped text only","document.querySelectorAll('#gallery .tile-hit').length===3 && !document.querySelector('#search').value");
                    scenario.onActivity(a->web(a.getWindow().getDecorView()).evaluateJavascript(
                        "(()=>{const q=document.querySelector('#filter-tag-search');q.value='missing-fixture-tag';q.dispatchEvent(new Event('input'))})()",null));
                    waitForPage(scenario,"no matching suggestions preserve gallery","document.querySelector('#tag-summary').textContent==='No matching tags' && document.querySelectorAll('#gallery .tile-hit').length===3");
                    scenario.onActivity(a->web(a.getWindow().getDecorView()).evaluateJavascript(
                        "(()=>{const q=document.querySelector('#filter-tag-search');q.value='';q.dispatchEvent(new Event('input'))})()",null));
                    waitForPage(scenario,"restore offline tag choices","document.querySelectorAll('#filter-tags button').length>0 && document.querySelectorAll('#gallery .tile-hit').length===3");

                    tapWebAction(scenario, "#filter-section-properties");
                    tapWebAction(scenario, "#filter-missingDescription");
                    waitForPage(scenario, "all downloaded images have descriptions",
                            "document.querySelector('#filter-missingDescription').checked&&document.querySelector('#status').textContent==='No matching media found.'&&document.querySelectorAll('#gallery .tile-hit').length===0");
                    tapWebAction(scenario, "#filter-missingDescription");
                    waitForPage(scenario, "clear only the metadata condition", "document.querySelectorAll('#gallery .tile-hit').length===3");
                    tapWebAction(scenario, "#filter-section-properties");
                    // Use the ordinary select change handler. The Android system
                    // picker for an HTML select varies with WebView version.
                    waitForPage(scenario, "name order", "(()=>{const s=document.querySelector('#sort-select');" +
                        "if(s.value!=='name-asc'){s.value='name-asc';s.dispatchEvent(new Event('change'))}" +
                        "return Array.from(document.querySelectorAll('#gallery [data-item-id]'),e=>e.dataset.itemId).join()==='COAST,FOREST,MOUNTAIN'})()");
                    tapWebAction(scenario, "#filter-done");
                }
                // A closed dialog in the DOM can still cover the previous Android frame.
                // Confirm that a single physical tap reaches the button, then check its effect.
                waitForPage(scenario, "gallery ready after settings or filter", "(()=>{" +
                    "if(document.querySelector('dialog[open]')||document.querySelector('#feed-open').disabled)return false;" +
                    "window.__labFeedGallery=" + FEED_GALLERY + ";window.__labMenuClick=false;" +
                    "document.querySelector('#gallery-menu-open').addEventListener('click'," +
                    "e=>{window.__labMenuClick=e.isTrusted},{capture:true,once:true});return true})()");
                waitForWebFrame(scenario, "restored gallery controls");
                tapWebAction(scenario, "#gallery-menu-open");
                waitForPage(scenario, "gallery actions tap received", "window.__labMenuClick===true");
                waitForPage(scenario, "gallery actions open", "document.querySelector('#gallery-dialog').open && " +
                    "!document.querySelector('#feed-open').disabled && window.__labFeedGallery===" + FEED_GALLERY);
                waitForWebFrame(scenario, "gallery actions");
                android.util.Log.i("WingShelfLab", "feed menu");
                tapWebAction(scenario, "#feed-open");
                waitForPage(scenario, "feed defaults", "document.querySelector('#feed-dialog[open][data-snap=false]" +
                    "[data-fit=contain][data-auto=false] #feed-close')?.offsetWidth>0");
                waitForPage(scenario, "idle feed hides its controls", "document.querySelector('#feed-dialog').dataset.controls==='hidden'" +
                    " && getComputedStyle(document.querySelector('#feed-close').parentElement).visibility==='hidden'");
                awaitFeedWindow(scenario);
                waitForWebFrame(scenario, "immersive feed");
                tapWebAction(scenario, "#feed-stream");
                waitForPage(scenario, "single tap reveals controls", "document.querySelector('#feed-dialog').dataset.controls==='visible'");
                onWebView().withElement(findElement(Locator.CSS_SELECTOR, "#feed-more")).perform(webClick());
                tapWebAction(scenario, "#feed-keep-visible");
                waitForPage(scenario, "persist visible controls", "document.querySelector('#feed-keep-visible').checked && "+
                    "localStorage.getItem('eagle-mobile-viewer.feed.v1:pin')==='true'");
                waitForWebFrame(scenario, "feed options ready");
                capture("feed-options");
                tapWebAction(scenario, "#feed-music");
                assertTrue("Native music chooser unavailable", device.wait(
                        Until.hasObject(By.res("android","button2")), 8000));
                UiObject2 addMusic=device.wait(Until.findObject(By.res("android","button1")),5000);
                assertNotNull(addMusic);
                assertTrue("Add music".equalsIgnoreCase(addMusic.getText()));
                device.pressBack();
                assertTrue(device.wait(Until.gone(By.res("android","button2")), 5000));
                if(!live)repairMusic(scenario);
                tapWebAction(scenario, "#feed-done");
                Uri syntheticTone=live?null:tone();
                try{
                if (live) reviewLiveFeed(scenario);
                else{
                    startTone(scenario,syntheticTone);
                    reviewOfflineFeed(scenario, owner);
                    checkMusic(scenario,true);
                }
                waitForWebFrame(scenario, "before leaving feed");
                android.util.Log.i("WingShelfLab", "feed return");
                device.pressBack();
                waitForPage(scenario, "restore exact gallery and release feed", origin +
                    " && !document.querySelector('#feed-dialog').open && !document.querySelector('#feed-stream .feed-item')" +
                    " && !document.querySelector('#detail').open && !document.querySelector('#wall-dialog').open" +
                    " && window.__labFeedGallery===" + FEED_GALLERY);
                if(!live)checkMusic(scenario,false);
                }finally{
                    if(syntheticTone!=null)app.getContentResolver().delete(syntheticTone,null,null);
                }
                reviewComparison(scenario,live);
                android.util.Log.i("TestRunner", "Closing completed WingShelf scenario");
            } catch (Exception | AssertionError failure) {
                try { capture("failed"); } catch (Exception | AssertionError secondary) { failure.addSuppressed(secondary); }
                throw failure;
            }
        }
    }

    private void reviewComparison(ActivityScenario<MainActivity> scenario, boolean live) throws Exception {
        waitForWebFrame(scenario, "restored comparison gallery");
        tapWebAction(scenario, "#gallery-menu-open");
        tapWebAction(scenario, "#edit-gallery");
        for (String id : new String[]{"MOUNTAIN", "COAST"}) {
            String selector = "#gallery [data-item-id=" + id + "] .tile-hit";
            tapWebAction(scenario, selector);
            waitForPage(scenario, "selected " + id,
                "document.querySelector('" + selector + "').getAttribute('aria-pressed')==='true'");
        }
        tapWebAction(scenario, "#wall-selection");
        waitForPage(scenario, "comparison originals loaded", "document.querySelector('#wall-compare').offsetWidth>0");
        tapWebAction(scenario, "#wall-compare");
        tapWebAction(scenario, "#wall-tones");
        waitForPage(scenario, "paired tone samples",
            "document.querySelectorAll('#wall-charts .tone-bars i').length===64 && " +
            "document.querySelector('#wall-slider').value==='50'");
        waitForWebFrame(scenario, "comparison divider");
        capture(live ? "compare-live" : "compare-offline");
        device.pressBack();
        waitForPage(scenario, "Back restores wall",
            "document.querySelector('#wall-dialog').open && document.querySelector('#wall-split').hidden && " +
            "!document.querySelector('#wall-charts .tone-bars')");
        device.pressBack();
        waitForPage(scenario, "Back preserves selected photos",
            "!document.querySelector('#wall-dialog').open && !document.querySelector('#wall-grid img') && " +
            "document.querySelectorAll('#gallery .tile-hit[aria-pressed=true]').length===2");
        tapWebAction(scenario, "#selection-done");
    }

    private void reviewLiveFeed(ActivityScenario<MainActivity> scenario) throws Exception {
        String mountain = "card.querySelector('img')?.naturalWidth===480";
        waitForFeed(scenario, "MOUNTAIN", mountain);
        tapWebAction(scenario, "#feed-snap");
        waitForFeed(scenario, "MOUNTAIN", mountain +
            " && d.dataset.snap==='true' && getComputedStyle(stream).scrollSnapType.includes('mandatory')");
        waitForWebFrame(scenario, "full-page image");
        captureMedia("feed-image", FixtureView.MOUNTAIN);
        android.util.Log.i("WingShelfLab", "feed image");
        tapWebAction(scenario, "#feed-fit");
        waitForFeed(scenario, "MOUNTAIN", "d.dataset.fit==='cover' && getComputedStyle(card.querySelector('img')).objectFit==='cover'");
        try {
            device.setOrientationLeft();
            waitForFeed(scenario, "MOUNTAIN", "innerWidth>innerHeight && d.dataset.fit==='cover' && " + mountain);
            waitForWebFrame(scenario, "landscape feed");
            capture("feed-landscape");
            android.util.Log.i("WingShelfLab", "feed landscape");
        } finally {
            device.setOrientationNatural();
        }
        waitForFeed(scenario, "MOUNTAIN", "innerHeight>innerWidth && d.dataset.snap==='true' && " + mountain);
        android.util.Log.i("WingShelfLab", "feed portrait");
        tapWebAction(scenario, "#feed-fit");
        waitForFeed(scenario, "MOUNTAIN", "d.dataset.fit==='contain'");
        tapWebAction(scenario, "#feed-more");
        tapWebAction(scenario, "#feed-nav-toggle");tapWebAction(scenario, "#feed-next");
        waitForFeed(scenario, "COAST", "card.querySelector('img')?.naturalWidth===640");
        tapWebAction(scenario, "#feed-more");
        tapWebAction(scenario, "#feed-nav-toggle");tapWebAction(scenario, "#feed-next");
        waitForFeed(scenario, "MOTION", "card.querySelector('canvas')?.width===320 && card.querySelector('.feed-gif-toggle')?.textContent==='Pause GIF'");
        waitForWebFrame(scenario, "moving GIF");
        captureAnimatedFeed();
        android.util.Log.i("WingShelfLab", "feed gif");
        tapWebAction(scenario, "#feed-more");
        tapWebAction(scenario, "#feed-nav-toggle");tapWebAction(scenario, "#feed-next");
        android.util.Log.i("WingShelfLab", "feed selected");
        waitForFeed(scenario, "CLIP", "(()=>{const v=card.querySelector('[data-native-video]');" +
            "return stream.querySelectorAll('[data-native-video]').length===1 && v && v.dataset.muted==='true'" +
            " && v.dataset.loop==='true' && v.dataset.playing==='true' && v.dataset.frame==='true'" +
            " && +v.dataset.width===320 && +v.dataset.height===240 && +v.dataset.position>50" +
            " && (window.__labFeedVideo=v,window.__labFirstFrame=+v.dataset.frames,true)})()");
        android.util.Log.i("WingShelfLab", "feed playing");
        waitForFeed(scenario, "CLIP", "window.__labFeedVideo.isConnected && " +
            "+window.__labFeedVideo.dataset.frames>window.__labFirstFrame");
        scenario.onActivity(a->assertTrue("Feed decoder did not advance",a.videoPlayer.renderedFrames()>1));
        verifyVideoBars();
        android.util.Log.i("WingShelfLab", "feed presented");
        waitForWebFrame(scenario, "playing video");
        android.util.Log.i("WingShelfLab", "feed capture");
        capture("feed-video");
        android.util.Log.i("WingShelfLab", "feed video");
        tapWebAction(scenario, "#feed-auto");
        waitForFeed(scenario, "FOREST", "card.querySelector('img')?.naturalWidth===420 && d.dataset.auto==='false'" +
            " && document.querySelector('#feed-next').disabled && window.__labFeedVideo.dataset.playing==='false' && !window.__labFeedVideo.isConnected");
        android.util.Log.i("WingShelfLab", "feed advance");
    }

    // Verify movement of the bright disk in motion.gif, not just a loaded
    // image or a static thumbnail. Compare frames in the central media area.
    private void captureAnimatedFeed() {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 8;
        File png = directory("feed-gif.png");
        long end = SystemClock.elapsedRealtime() + 15000;
        int previous = -1;
        do {
            assertTrue("GIF screenshot failed", device.takeScreenshot(png));
            Bitmap image = BitmapFactory.decodeFile(png.getPath(), options);
            assertNotNull("Invalid GIF capture", image);
            int blue = 0, count = 0, total = 0;
            for (int y = image.getHeight()/4; y < image.getHeight()*3/4; y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int color = image.getPixel(x,y);
                    if (near(color, 28, 52, 75)) blue++;
                    if (near(color, 169, 197, 255)) { count++; total += x; }
                }
            }
            image.recycle();
            if (blue > 500 && count > 60) {
                int center = total / count;
                if (previous >= 0 && Math.abs(center - previous) > 3) return;
                previous = center;
            }
            SystemClock.sleep(125);
        } while (SystemClock.elapsedRealtime() < end);
        fail("No rendered GIF movement");
    }

    private void reviewOfflineFeed(ActivityScenario<MainActivity> scenario, Connection owner) throws Exception {
        waitForFeed(scenario, "COAST", "card.querySelector('img')?.naturalWidth===640");
        waitForWebFrame(scenario, "offline image");
        captureMedia("feed-offline", FixtureView.COAST);
        // Temporarily move one disposable original after loading the snapshot.
        // Leave the index, URI, server state and the other downloads untouched.
        OfflineStore store = new OfflineStore(directory("offline"), owner.deviceId);
        OfflineStore.Ref original = store.current.ref("FOREST", "media");
        File file = store.target(original), held = directory("lab-forest-original");
        Files.move(file.toPath(), held.toPath());
        try {
            tapWebAction(scenario, "#feed-more");
            tapWebAction(scenario, "#feed-nav-toggle");tapWebAction(scenario, "#feed-next");
            waitForFeed(scenario, "FOREST", "card.querySelector('.feed-message')?.textContent.includes('Media unavailable')" +
                " && card.querySelector('.feed-retry')?.offsetWidth>0");
            waitForWebFrame(scenario, "unavailable offline media");
            int x = device.getDisplayWidth()/2, h = device.getDisplayHeight();
            assertTrue("Feed swipe failed", device.swipe(x, h*3/4, x, h/4, 60));
            waitForFeed(scenario, "MOUNTAIN", "card.querySelector('img')?.naturalWidth===480 && document.querySelector('#feed-next').disabled");
        } finally {
            Files.move(held.toPath(), file.toPath());
        }
        assertTrue("Missing restored test original", store.complete(original));
        tapWebAction(scenario, "#feed-more");
        tapWebAction(scenario, "#feed-nav-toggle");tapWebAction(scenario, "#feed-prev");
        waitForFeed(scenario, "FOREST", "card.querySelector('img')?.naturalWidth===420");
        waitForPage(scenario, "long interval for manual interaction", "(()=>{const s=document.querySelector('#feed-interval');" +
            "s.value='30';s.dispatchEvent(new Event('change'));return s.value==='30'})()");
        tapWebAction(scenario, "#feed-auto");
        waitForFeed(scenario, "FOREST", "d.dataset.auto==='true'");
        tapWebAction(scenario, "#feed-more");
        tapWebAction(scenario, "#feed-nav-toggle");tapWebAction(scenario, "#feed-prev");
        waitForFeed(scenario, "COAST", "card.querySelector('img')?.naturalWidth===640");
    }

    // Intercept the chooser before dispatch. No external app receives even the synthetic copy.
    private void reviewImageSearch(ActivityScenario<MainActivity> scenario,String id,boolean animation)throws Exception{
        Instrumentation instrumentation=InstrumentationRegistry.getInstrumentation();
        java.util.concurrent.atomic.AtomicReference<Intent> chooser=new java.util.concurrent.atomic.AtomicReference<>();
        Instrumentation.ActivityMonitor monitor=new Instrumentation.ActivityMonitor(){
            @Override public Instrumentation.ActivityResult onStartActivity(Intent intent){
                if(!Intent.ACTION_CHOOSER.equals(intent.getAction()))return null;
                chooser.set(intent);
                return new Instrumentation.ActivityResult(Activity.RESULT_CANCELED,null);
            }
        };
        instrumentation.addMonitor(monitor);
        try{
            tapWebAction(scenario,"#gallery [data-item-id='"+id+"'] .tile-hit");
            waitForPage(scenario,"search available in image details","document.querySelector('#image-search')?.offsetWidth>0");
            tapWebAction(scenario,"#image-search");
            assertTrue(device.wait(Until.hasObject(By.desc("JPEG to share")),10000));
            assertNull(chooser.get());
            device.pressBack();
            assertTrue(device.wait(Until.gone(By.desc("JPEG to share")),5000));
            assertNull(chooser.get());
            tapWebAction(scenario,"#image-search");
            assertTrue(device.wait(Until.hasObject(By.desc("JPEG to share")),10000));
            if(animation){
                assertTrue(device.wait(Until.hasObject(By.text("Frame 1 of 2")),5000));
                tapNativeText("Next frame");
                assertTrue(device.wait(Until.hasObject(By.text("Frame 2 of 2")),5000));
                tapNativeText("Previous frame");
                assertTrue(device.wait(Until.hasObject(By.text("Frame 1 of 2")),5000));
                tapNativeText("Next frame");
                assertTrue(device.wait(Until.hasObject(By.text("Frame 2 of 2")),5000));
                device.waitForIdle(1500);
                capture("search-frame");
                assertNull(chooser.get());
            }
            tapNativeText("Choose search app…");
            long chooserDeadline=SystemClock.elapsedRealtime()+8000;
            while(chooser.get()==null&&SystemClock.elapsedRealtime()<chooserDeadline)SystemClock.sleep(50);
            assertNotNull(chooser.get());
            Intent send=chooser.get().getParcelableExtra(Intent.EXTRA_INTENT);
            assertEquals(Intent.ACTION_SEND,send.getAction());
            assertEquals("image/jpeg",send.getType());
            assertEquals(0,send.getFlags()&Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            assertTrue((send.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION)!=0);
            Uri uri=send.getParcelableExtra(Intent.EXTRA_STREAM);
            assertEquals("search.jpg",uri.getLastPathSegment());
            assertEquals(uri,send.getClipData().getItemAt(0).getUri());
            try(InputStream source=app.getContentResolver().openInputStream(uri)){
                Bitmap copy=BitmapFactory.decodeStream(source);
                assertNotNull(copy);
                if(animation){
                    assertEquals(96,copy.getWidth());
                    assertTrue(android.graphics.Color.red(copy.getPixel(80,16))>200);
                    int rgb=copy.getPixel(16,16);
                    assertTrue(android.graphics.Color.blue(rgb)>200&&android.graphics.Color.red(rgb)<50);
                }
                assertTrue(Math.max(copy.getWidth(),copy.getHeight())<=1024);
                copy.recycle();
            }
            // The monitor sees startActivity before ImageSearch dismisses its dialog.
            // Wait until Back will actually reach the viewer window.
            assertTrue(device.wait(Until.gone(By.desc("JPEG to share")),5000));
            instrumentation.waitForIdleSync();
            waitForPage(scenario,"viewer regained focus after chooser",
                    "document.hasFocus()&&document.querySelector('#detail').open");
            waitForWebFrame(scenario,"image search dismissed");
            device.pressBack();
            waitForPage(scenario,"leave image search","!document.querySelector('#detail').open");
        }finally{instrumentation.removeMonitor(monitor);}
    }

    /** A disposable MediaStore source and a real picker request, after the paired offline checks. */
    // Repeat the synthetic IDR sample with alternating 100/200 ms gaps.
    // Exercise window bounds, not perceptual motion or exact frame identity.
    private String variableClip(OfflineStore store,File source)throws Exception{
        File file=File.createTempFile("timing-", ".mp4",app.getCacheDir());
        try{
            timedSource(source,file,40,true);
            try(InputStream data=Files.newInputStream(file.toPath())){
                return LocalLibrary.add(store,data,"Window test.mp4","video/mp4",null,file.length()).getString("id");
            }
        }finally{file.delete();}
    }

    private void timedSource(File source,File file,int samples,boolean withAudio)throws Exception{
        android.media.MediaExtractor input=new android.media.MediaExtractor();
        try{
            input.setDataSource(source.getPath());
            int track=0;
            while(track<input.getTrackCount()&&!input.getTrackFormat(track).getString("mime").startsWith("video/"))track++;
            input.selectTrack(track);
            assertTrue((input.getSampleFlags()&android.media.MediaExtractor.SAMPLE_FLAG_SYNC)!=0);
            java.nio.ByteBuffer frame=java.nio.ByteBuffer.allocateDirect(1024*1024);
            int size=input.readSampleData(frame,0);
            assertTrue(size>0);
            android.media.MediaMuxer mux=new android.media.MediaMuxer(file.getPath(),
                android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            try{
                int out=mux.addTrack(input.getTrackFormat(track));
                int audio=-1;
                if(withAudio){
                    android.media.MediaFormat format=android.media.MediaFormat.createAudioFormat("audio/mp4a-latm",48000,1);
                    format.setByteBuffer("csd-0",java.nio.ByteBuffer.wrap(new byte[]{0x11,(byte)0x88}));
                    audio=mux.addTrack(format);
                }
                mux.start();
                android.media.MediaCodec.BufferInfo info=new android.media.MediaCodec.BufferInfo();
                for(int i=0;i<samples;i++){
                    info.set(0,size,300000L*(i/2)+100000L*(i%2),android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME);
                    frame.rewind();mux.writeSampleData(out,frame,info);
                }
                if(withAudio){
                    // One synthetic silent AAC-LC access unit (48 kHz mono, 1024 samples).
                    java.nio.ByteBuffer silent=java.nio.ByteBuffer.allocateDirect(4);
                    silent.put(new byte[]{1,24,32,7});
                    for(int i=0;i<280;i++){
                        info.set(0,4,i*1024000000L/48000,android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME);
                        silent.rewind();mux.writeSampleData(audio,silent,info);
                    }
                }
                mux.stop();
            }finally{mux.release();}
        }finally{input.release();}
    }

    private void verifyTrim(File file,boolean keep)throws Exception{
        android.media.MediaExtractor check=new android.media.MediaExtractor();
        try{
            check.setDataSource(file.getPath());
            assertEquals(keep?2:1,check.getTrackCount());
            for(int track=0;track<check.getTrackCount();track++){
                android.media.MediaFormat format=check.getTrackFormat(track);
                String mime=format.getString("mime");
                assertTrue(track==0?("video/avc".equals(mime)||"video/hevc".equals(mime)):"audio/mp4a-latm".equals(mime));
                check.selectTrack(track);
                check.seekTo(0,android.media.MediaExtractor.SEEK_TO_NEXT_SYNC);
                int samples=0;
                long first=check.getSampleTime(),last=-1;
                do{
                    long pts=check.getSampleTime();
                    assertTrue(pts>=0&&pts>last&&pts<1801000);
                    last=pts;
                    if(track==1){
                        java.nio.ByteBuffer bytes=java.nio.ByteBuffer.allocate(64);
                        assertEquals(4,check.readSampleData(bytes,0));
                        assertArrayEquals(new byte[]{1,24,32,7},Arrays.copyOf(bytes.array(),4));
                    }
                    samples++;
                }while(check.advance());
                if(track==0){
                    assertEquals(12,samples);assertEquals(0L,first);
                    assertTrue(Math.abs(last-1600000L)<=1000);
                }else assertTrue(samples>=82&&first<22000&&last>1750000);
                android.util.Log.i("WingShelfLab","MP4 copy "+mime+" samples="+samples+" firstUs="+first+" lastUs="+last);
                check.unselectTrack(track);
            }
        }finally{check.release();}
        android.media.MediaMetadataRetriever reader=new android.media.MediaMetadataRetriever();
        try{
            reader.setDataSource(file.getPath());
            long length=Long.parseLong(reader.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION));
            assertTrue("MP4 duration "+length,length>=1690&&length<=1830);
            Bitmap poster=reader.getFrameAtTime(0);assertNotNull(poster);poster.recycle();
            android.util.Log.i("WingShelfLab","MP4 copy keep="+keep+" measuredMs="+length);
        }finally{reader.release();}
    }

    private void reviewMp4(ActivityScenario<MainActivity> scenario,Connection local,String longer,byte[] sourceVideo)throws Exception{
        OfflineStore before=new OfflineStore(directory("offline"),local.deviceId);
        File source=before.target(before.current.ref(longer,"media"));
        VideoSelection range=new VideoSelection(6000,200,2100);
        File temp=File.createTempFile("policy-",".mp4",app.getCacheDir());
        try{
            int[] progress={-1};
            assertEquals(300000L,VideoCopies.trim(source,temp,range,(n,total)->{
                assertEquals(100,total);assertTrue(n>progress[0]);progress[0]=n;
            }));
            assertEquals(100,progress[0]);
            verifyTrim(temp,true);
        }finally{temp.delete();}
        File aborted=File.createTempFile("cancel-",".mp4",app.getCacheDir());
        try{
            VideoCopies.trim(source,aborted,range,true,(n,total)->{
                if(n>=20)throw new java.io.InterruptedIOException();
            });
            fail("Cancelled MP4 continued");
        }catch(java.io.InterruptedIOException expected){assertFalse(aborted.exists());}
        File invalid=File.createTempFile("no-sync-",".mp4",app.getCacheDir());
        try{
            VideoCopies.trim(source,invalid,new VideoSelection(6000,130,250),true,(n,total)->{});
            fail("Range contains no sync sample");
        }catch(IOException expected){assertFalse(invalid.exists());}
        String tile="#gallery [data-item-id='"+longer+"'] .tile-hit";
        tapWebAction(scenario,tile);
        waitForPage(scenario,"MP4 tools","document.querySelector('#media-tools')?.offsetWidth>0");
        tapWebAction(scenario,"#media-tools");
        assertTrue(device.wait(Until.hasObject(By.desc("Selected video frame")),30000));
        assertTrue("GIF mode before Trim",device.wait(Until.hasObject(By.text("Create GIF preview").enabled(true)),5000));
        tapNativeText("Trim");
        // UiObject2.click can return before the new accessibility tree is published.
        // Require the new state before checking for stale controls. Never retry the tap.
        assertTrue("Trim action did not become available",device.wait(Until.hasObject(By.text("Prepare MP4 trim").enabled(true)),5000));
        assertTrue("Missing Trim range hint",device.hasObject(By.textContains("Keyframe cut")));
        assertFalse(device.hasObject(By.text("Create GIF preview")));
        assertFalse(device.hasObject(By.text("Save frame to library")));
        tapNativeText("Range…");
        device.wait(Until.findObject(By.desc("Start in seconds")),5000).setText("0.2");
        device.findObject(By.desc("End in seconds (exclusive)")).setText("2.1");
        device.findObject(By.res("android","button1")).click();
        assertTrue(device.wait(Until.hasObject(By.textStartsWith("0.200 – 2.100 s")),5000));
        // A real local decoder must render and finish the requested interval.
        tapNativeText("Play range");
        assertTrue(device.wait(Until.hasObject(By.textStartsWith("Preview finished")),20000));
        assertTrue(device.hasObject(By.textStartsWith("0.200 – 2.100 s")));
        tapNativeText("Frames");
        assertTrue(device.wait(Until.hasObject(By.text("Save frame to library")),5000));
        assertTrue(device.hasObject(By.textStartsWith("0.200 – 2.100 s")));
        assertFalse(device.hasObject(By.text("Prepare MP4 trim")));
        androidx.test.uiautomator.UiScrollable editor=new androidx.test.uiautomator.UiScrollable(
            new androidx.test.uiautomator.UiSelector().scrollable(true));
        editor.scrollToEnd(3);
        assertTrue(device.hasObject(By.text("Save storyboard to library")));
        assertTrue(device.hasObject(By.text("Export 6 JPEG frames as ZIP…")));
        capture("editor-frames");
        editor.scrollToBeginning(3);
        tapNativeText("Trim");
        editor.scrollToEnd(3);
        assertTrue(device.wait(Until.hasObject(By.text("Prepare MP4 trim")),5000));
        assertFalse(device.hasObject(By.text("Save frame to library")));
        assertTrue(device.hasObject(By.textContains("first keyframe in the range")));
        capture("editor-trim");
        tapNativeText("Prepare MP4 trim");
        assertTrue(device.wait(Until.hasObject(By.textStartsWith("AAC audio included")),20000));
        assertTrue(device.hasObject(By.desc("First frame of MP4 copy")));
        capture("mp4-audio");
        device.findObject(By.res("android","button2")).click();
        assertTrue(device.wait(Until.gone(By.text("Save MP4 copy?")),5000));
        assertEquals(before.current.file.getName(),new OfflineStore(directory("offline"),local.deviceId).current.file.getName());
        tapNativeText("Remove audio from MP4 copy");
        tapNativeText("Prepare MP4 trim");
        assertTrue(device.wait(Until.hasObject(By.textStartsWith("No audio track")),20000));
        assertTrue(device.hasObject(By.textContains("Keyframe start 0.300000 s")));
        assertTrue(device.hasObject(By.textContains("before or after the requested cut")));
        capture("mp4-silent");
        confirmNativeDialog("Save MP4 copy?");
        long deadline=SystemClock.elapsedRealtime()+20000;
        AtomicBoolean visible=new AtomicBoolean(true);
        while(visible.get()&&SystemClock.elapsedRealtime()<deadline){
            scenario.onActivity(a->visible.set(MediaSheet.showing(a)));
            if(visible.get())SystemClock.sleep(100);
        }
        assertFalse("MP4 save did not finish",visible.get());
        OfflineStore after=new OfflineStore(directory("offline"),local.deviceId);
        java.util.Set<String> added=new java.util.HashSet<>(after.current.index.keySet());
        added.removeAll(before.current.index.keySet());
        assertEquals(before.current.count+1,after.current.count);assertEquals(1,added.size());
        String id=added.iterator().next();
        OfflineStore.Ref ref=after.current.ref(id,"media");
        assertEquals("video/mp4",ref.type);
        verifyTrim(after.target(ref),false);
        // The same silent file is unacceptable when a playlist promises AAC.
        try{
            WebVideo.details(after.target(ref),0,true);
            fail("Missing advertised AAC was accepted");
        }catch(CaptureSource.Problem expected){assertTrue(expected.getMessage().contains("advertised audio"));}
        assertArrayEquals(sourceVideo,Files.readAllBytes(after.target(after.current.ref(longer,"media")).toPath()));
        waitForPage(scenario,"new silent MP4 visible","document.querySelector(\"#gallery [data-item-id='"+id+"'] .tile-hit\")?.offsetWidth>0");
    }

    @Test public void longGifOffline()throws Exception{
        Connection c=new Connection.Store(app).load();
        assertNotNull(c);assertFalse(c.local());
        OfflineStore store=new OfflineStore(directory("offline"),c.deviceId);
        File source=store.target(store.current.ref("CLIP","media"));
        byte[] before=Files.readAllBytes(source.toPath());
        File temp=File.createTempFile("long-", ".mp4",app.getCacheDir());
        File result=File.createTempFile("duration-", ".gif",app.getCacheDir());
        android.media.MediaMetadataRetriever reader=new android.media.MediaMetadataRetriever();
        StringBuilder report=new StringBuilder();
        try{
            timedSource(source,temp,404,false);
            reader.setDataSource(temp.getPath());
            int duration=Integer.parseInt(reader.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION));
            assertTrue(duration>=60000);
            // Same synthetic timestamps, both paths. Compare the entire short GIF, including delays.
            VideoGif.Clip bounce=new VideoGif.Clip(duration,0,2000,12,VideoGif.Clip.BOUNCE);
            String baseline=null;
            for(boolean reuse:new boolean[]{false,true}){
                VideoGif.Cost phases=new VideoGif.Cost();
                VideoTools.encode(reader,result,bounce,240,()->false,i->{},phases,reuse);
                assertEquals(reuse?13:24,phases.decoded);
                assertEquals(reuse?11:0,phases.reused);
                assertEquals(result.length(),phases.bytes);
                String digest=fixtureDigest(Files.readAllBytes(result.toPath()));
                if(!reuse)baseline=digest;
                else assertEquals(baseline,digest);
                report.append("phases bounce 2 reuse="+reuse+" "+phases.report()+"\n");
            }
            for(int seconds:new int[]{30,60}){
                VideoGif.Clip clip=new VideoGif.Clip(duration,0,seconds*1000,seconds==30?6:12);
                int[] done={0};
                long start=SystemClock.elapsedRealtime();
                long[] heap={0,0};
                VideoGif.Cost phases=new VideoGif.Cost();
                VideoTools.encode(reader,result,clip,seconds==30?240:480,()->false,i->{
                    assertEquals(++done[0],i);
                    Runtime rt=Runtime.getRuntime();
                    heap[0]=Math.max(heap[0],rt.totalMemory()-rt.freeMemory());
                    heap[1]=Math.max(heap[1],android.os.Debug.getNativeHeapAllocatedSize());
                },phases,true);
                assertEquals(clip.count,phases.decoded);
                assertEquals(result.length(),phases.bytes);
                long elapsed=SystemClock.elapsedRealtime()-start;
                assertEquals(clip.count,done[0]);
                assertTrue(result.length()>0);
                android.graphics.drawable.Drawable decoded=android.graphics.ImageDecoder.decodeDrawable(
                    android.graphics.ImageDecoder.createSource(result));
                assertTrue(decoded instanceof android.graphics.drawable.AnimatedImageDrawable);
                assertEquals(seconds==30?240:320,decoded.getIntrinsicWidth());
                report.append(seconds+" "+done[0]+" "+elapsed+" "+result.length()+" "+heap[0]+" "+heap[1]+"\n");
                report.append("phases forward "+seconds+" "+phases.report()+"\n");
                done[0]=0;
                try{
                    VideoTools.encode(reader,result,clip,240,()->done[0]>=4,i->done[0]=i);
                    fail("Cancellation ignored");
                }catch(java.io.InterruptedIOException expected){}
                assertFalse(result.exists());
                assertEquals(4,done[0]);
            }
            assertArrayEquals(before,Files.readAllBytes(source.toPath()));
            Files.write(new File(app.getFilesDir(),"gif-cost.txt").toPath(),report.toString().getBytes(StandardCharsets.UTF_8));
        }finally{
            reader.release();temp.delete();result.delete();
        }
    }
    // Substitute only the network transfer. Exercise review, destination,
    // retry and the real Save action with an unknown-length synthetic response.
    private void webVideoReview(ActivityScenario<MainActivity> scenario,Connection local)throws Exception{
        byte[] clip;
        try(InputStream input=InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("stream-lab.ts")){
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            byte[] block=new byte[4096];
            for(int n;(n=input.read(block))!=-1;)bytes.write(block,0,n);
            clip=bytes.toByteArray();
        }
        OfflineStore old=new OfflineStore(directory("offline"),local.deviceId);
        int before=old.current.count;
        java.util.Set<String> existing=new java.util.HashSet<>(old.current.index.keySet());
        CountDownLatch saved=new CountDownLatch(1);
        WebCapture[] sheet=new WebCapture[1];
        for(boolean commit:new boolean[]{false,true}){
        checkpoint("hls-begin");
            java.util.concurrent.atomic.AtomicInteger requests=new java.util.concurrent.atomic.AtomicInteger();
            captureUi(scenario, a->{
                sheet[0]=WebCapture.video(a,a.activeStorage(),a.deviceExecutor(),()->{
                    a.refreshDeviceGallery();saved.countDown();
                },(uri,out,max,stop,progress)->{
                    int i=requests.getAndIncrement();
                    if(commit&&i==0){
                        assertEquals("https://media.example/master.m3u8?scope=demo",uri.toASCIIString());
                        byte[] master=("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=2800000\nunused.m3u8\n"+
                            "#EXT-X-STREAM-INF:BANDWIDTH=1950000,RESOLUTION=160x96,CODECS=\"avc1.42c00a,mp4a.40.2\"\n"+
                            "clip.m3u8?sig=x%2By&b=2\n").getBytes("UTF-8");
                        out.write(master);
                        return master.length;
                    }
                    if(commit){
                        i--;
                        assertEquals(i==0?"sig=x%2By&b=2":null,uri.getRawQuery());
                    }
                    assertEquals(Arrays.asList("/clip.m3u8","/one.ts","/two.ts").get(i),uri.getPath());
                    byte[] response=i==0?"#EXTM3U\n#EXT-X-TARGETDURATION:1\n#EXTINF:1,\none.ts\n#EXTINF:1,\ntwo.ts\n#EXT-X-ENDLIST\n".getBytes("UTF-8"):
                            i==1?Arrays.copyOfRange(clip,0,188*134):Arrays.copyOfRange(clip,188*134,clip.length);
                    out.write(response);
                    progress.accept(response.length);
                    return response.length;
                });
                assertNotNull(sheet[0]);
                ((android.widget.EditText)sheet[0].body.getChildAt(1)).setText(commit?
                    "https://media.example/master.m3u8?scope=demo":"https://media.example/clip.m3u8");
            });
            tapNativeText("Download HLS for review");
            checkpoint("hls-tap");
            if(commit){
                assertTrue(device.wait(Until.hasObject(By.textContains("1950000 bit/s")),8000));
                assertEquals(1,requests.get());
                device.pressBack();
                assertTrue(device.wait(Until.gone(By.text("Choose video quality")),5000));
                tapNativeText("Choose video quality · 2");
                UiObject2 variant=device.wait(Until.findObject(By.textContains("1950000 bit/s")),5000);
                assertNotNull(variant);
                assertTrue(variant.getText().contains("mp4a.40.2"));
                variant.click();
                assertTrue(device.wait(Until.hasObject(By.text("Download selected quality")),5000));
                assertEquals(1,requests.get());
                tapNativeText("Download selected quality");
            }
            assertTrue("MP4 review with audio",device.wait(Until.hasObject(By.textContains("Audio track")),15000));
            assertEquals(commit?4:3,requests.get());
            checkpoint("hls-preview");
            assertTrue(device.hasObject(By.textContains("160 × 96")));
            if(!commit){
                device.pressBack();
                assertTrue(device.wait(Until.gone(By.text("Web video downloader")),5000));
                checkpoint("hls-cancelled");
                // Wait for this dialog's actual OnDismiss and release, not global idle.
                long deadline=SystemClock.elapsedRealtime()+5000;
                while(!sheet[0].closed && SystemClock.elapsedRealtime()<deadline)SystemClock.sleep(20);
                captureUi(scenario,a->{
                    assertTrue(sheet[0].closed);
                    assertFalse(sheet[0].dialog.isShowing());
                    assertFalse(MediaSheet.showing(a));
                    assertNull(a.videoEditor);
                    // Observe the first idle pass independently of UI progress.
                    long start=SystemClock.elapsedRealtime();
                    android.os.Looper.myQueue().addIdleHandler(()->{
                        android.util.Log.i("WingShelfViewer","Capture queue idle after seconds="+
                            ((SystemClock.elapsedRealtime()-start)/1000.0));
                        return false;
                    });
                });
                checkpoint("hls-released");
                assertEquals(before,new OfflineStore(directory("offline"),local.deviceId).current.count);
            }else{
                capture("video-download");
                tapNativeText("Save to "+local.displayName());
                assertTrue(saved.await(15,TimeUnit.SECONDS));
                OfflineStore after=new OfflineStore(directory("offline"),local.deviceId);
                assertEquals(before+1,after.current.count);
                java.util.Set<String> added=new java.util.HashSet<>(after.current.index.keySet());
                added.removeAll(existing);
                assertEquals(1,added.size());
                String addedId=added.iterator().next();
                assertEquals("https://media.example/master.m3u8",after.row(addedId).getString("url"));
                OfflineStore.Ref ref=after.current.ref(addedId,"media");
                assertEquals("video/mp4",ref.type);
                String meta=WebVideo.details(after.target(ref),2000);
                assertTrue(meta.contains("160 × 96")&&meta.contains("Audio track"));
            }
        }
    }

    // Only the test transport maps media.example to a disposable HTTPS origin.
    // Default TLS hostname checks remain active. No production trust or DNS changes.
    private void splitVideoReview(ActivityScenario<MainActivity> scenario,Connection local)throws Exception{
        File ticket=new File(app.getFilesDir(),"stream-tls");
        java.security.KeyStore anchors=java.security.KeyStore.getInstance(java.security.KeyStore.getDefaultType());
        anchors.load(null,null);
        int port;
        try(java.io.DataInputStream in=new java.io.DataInputStream(new java.io.FileInputStream(ticket))){
            port=in.readInt();
            anchors.setCertificateEntry("test",java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(in));
        }
        assertTrue(ticket.delete());
        javax.net.ssl.TrustManagerFactory tm=javax.net.ssl.TrustManagerFactory.getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm());
        tm.init(anchors);
        javax.net.ssl.SSLContext tls=javax.net.ssl.SSLContext.getInstance("TLS");
        tls.init(null,tm.getTrustManagers(),null);
        OfflineStore old=new OfflineStore(directory("offline"),local.deviceId);
        int before=old.current.count;
        java.util.Set<String> existing=new java.util.HashSet<>(old.current.index.keySet());
        CountDownLatch saved=new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger requests=new java.util.concurrent.atomic.AtomicInteger();
        captureUi(scenario, a->{
            WebCapture sheet=WebCapture.video(a,a.activeStorage(),a.deviceExecutor(),()->{
                a.refreshDeviceGallery();saved.countDown();
            },(uri,out,max,stop,progress)->{
                assertEquals("media.example",uri.getHost());
                assertTrue(uri.getPath().matches("/[a-z0-9.-]+"));
                requests.incrementAndGet();
                URL origin=new URL("https","10.0.2.2",port,uri.getPath());
                javax.net.ssl.HttpsURLConnection c=(javax.net.ssl.HttpsURLConnection)origin.openConnection(java.net.Proxy.NO_PROXY);
                try{
                    c.setSSLSocketFactory(tls.getSocketFactory());
                    c.setConnectTimeout(5000);c.setReadTimeout(5000);
                    c.setInstanceFollowRedirects(false);c.setUseCaches(false);
                    return HlsVod.copy(c,HlsVod.playlist(uri),out,max,stop,progress);
                }finally{c.disconnect();}
            });
            assertNotNull(sheet);
            ((android.widget.EditText)sheet.body.getChildAt(1)).setText("https://media.example/master.m3u8");
        });
        tapNativeText("Download HLS for review");
        assertTrue(device.wait(Until.hasObject(By.textContains("Separate AAC · en")),10000));
        UiObject2 variant=device.wait(Until.findObject(By.textContains("Separate AAC · de")),10000);
        assertNotNull("Missing separate audio quality",variant);
        assertTrue(variant.getText().contains("1999000 bit/s"));
        assertTrue(variant.getText().contains("Separate AAC"));
        capture("video-quality");
        variant.click();
        assertTrue(device.wait(Until.hasObject(By.text("Download selected quality")),5000));
        assertEquals(1,requests.get());
        tapNativeText("Download selected quality");
        assertTrue("Missing split MP4 review",device.wait(Until.hasObject(By.textContains("Audio track")),25000));
        assertEquals(9,requests.get());
        assertTrue(device.hasObject(By.textContains("160 × 96")));
        capture("video-split");
        tapNativeText("Save to "+local.displayName());
        assertTrue(saved.await(15,TimeUnit.SECONDS));
        OfflineStore after=new OfflineStore(directory("offline"),local.deviceId);
        assertEquals(before+1,after.current.count);
        java.util.Set<String> added=new java.util.HashSet<>(after.current.index.keySet());
        added.removeAll(existing);assertEquals(1,added.size());
        OfflineStore.Ref ref=after.current.ref(added.iterator().next(),"media");
        assertEquals("video/mp4",ref.type);
        File output=after.target(ref);
        assertTrue(WebVideo.details(output,2000).contains("Audio track"));
        StreamMuxLab.decode(output,"video/avc");
        StreamMuxLab.decode(output,"audio/mp4a-latm");
        StringBuilder proof=new StringBuilder();
        for(String mime:new String[]{"video/avc","audio/mp4a-latm"}){
            android.media.MediaExtractor ex=new android.media.MediaExtractor();
            try{
                ex.setDataSource(output.getPath());
                int track=mime.equals(ex.getTrackFormat(0).getString("mime"))?0:1;
                ex.selectTrack(track);
                long first=ex.getSampleTime(),last=-1;
                int count=0;
                java.security.MessageDigest audio=java.security.MessageDigest.getInstance("SHA-256");
                java.nio.ByteBuffer sample=java.nio.ByteBuffer.allocate(4096);
                do{
                    if(mime.startsWith("audio")){
                        sample.clear();
                        int size=ex.readSampleData(sample,0);
                        assertTrue(size>0&&size<=sample.capacity());
                        audio.update(sample.array(),0,size);
                    }
                    assertTrue(ex.getSampleTime()>last);
                    last=ex.getSampleTime();count++;
                }while(ex.advance());
                String payload="-";
                if(mime.startsWith("video"))assertEquals(24,count);
                else{
                    // The fixture contains 94 packets including one negative-time encoder priming packet.
                    payload=ImportQueue.digest(audio);
                    assertEquals(93,count);
                    assertEquals("26445edc5cb13b0c600bb0f8e76da1e3f1e56bbaa2ca61ea9df89b28713648ab",payload);
                }
                assertTrue(first>=0&&first<=30000);
                assertTrue(Math.abs(last+(count==24?83333:21333)-2000000)<=50000);
                proof.append(mime+" "+count+" "+first+" "+last+" "+payload+"\n");
            }finally{ex.release();}
        }
        Files.write(new File(app.getFilesDir(),"split-timing.txt").toPath(),proof.toString().getBytes(StandardCharsets.UTF_8));
        // The save callback can precede the new gallery's first frame. Match the
        // newly saved ID rather than a toolbar on the outgoing activity view.
        String savedId=JSONObject.quote(added.iterator().next());
        waitForPage(scenario,"current device library after split save",
            "location.origin==="+JSONObject.quote(OfflineResources.origin(local.deviceId))+
            " && document.querySelectorAll('#gallery .tile-hit').length>0");
        checkpoint("split-gallery");
        String tile="Array.from(document.querySelectorAll('#gallery [data-item-id]')).some(t=>"+
            "t.dataset.itemId==="+savedId+" && t.getClientRects().length>0 && t.querySelector('.tile-hit'))";
        waitForPage(scenario,"saved split video tile in current library",tile);
        waitForWebFrame(scenario,"saved split video gallery");
        checkpoint("split-tile");
        // WebView was replaced during save. A rendered gallery need not own
        // keyboard focus until focus is moved from the native toolbar.
        captureUi(scenario, activity->{
            WebView gallery=web(activity.getWindow().getDecorView());
            assertNotNull(gallery);
            assertTrue(gallery.hasWindowFocus());
            assertTrue(gallery.requestFocus());
            checkpoint("split-focus-main");
        });
        checkpoint("split-focus-return");
        waitForPage(scenario,"saved split video tile with gallery focus","document.hasFocus() && "+tile);
    }

    private void retryVideoCapture(ActivityScenario<MainActivity> scenario,Connection local)throws Exception{
        byte[] bytes;
        try(InputStream asset=app.getAssets().open("diagnostics/vp9.webm")){
            ByteArrayOutputStream buffer=new ByteArrayOutputStream();
            byte[] block=new byte[4096];
            for(int n;(n=asset.read(block))!=-1;)buffer.write(block,0,n);
            bytes=buffer.toByteArray();
        }
        int before=new OfflineStore(directory("offline"),local.deviceId).current.count;
        List<CaptureSource.Item> links=CaptureSource.lines("https://album.example/synthetic.webm","");
        CountDownLatch saved=new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicReference<File> scratch=new java.util.concurrent.atomic.AtomicReference<>();
        WebCapture[] sheet=new WebCapture[1];
        java.util.concurrent.atomic.AtomicInteger requests=new java.util.concurrent.atomic.AtomicInteger();
        scenario.onActivity(a->{
            sheet[0]=WebCapture.review(a,a.activeStorage(),a.deviceExecutor(),()->{
                a.refreshDeviceGallery();saved.countDown();
            },links,0,(address,file,cancelled,progress)->{
                int count=requests.getAndIncrement()==0?bytes.length/2:bytes.length;
                scratch.set(file);
                return CaptureSource.read(address,"video/webm",-1,
                    new java.io.ByteArrayInputStream(bytes,0,count),file,cancelled,progress);
            });
            assertNotNull(sheet[0]);
        });
        for(int attempt=0;attempt<3;attempt++){
            tapNativeText(attempt==0?"Load preview":"Retry preview");
            int expected=attempt+1;
            long end=SystemClock.elapsedRealtime()+15000;
            AtomicBoolean done=new AtomicBoolean();
            do{
                scenario.onActivity(a->done.set(requests.get()==expected&&!sheet[0].busy));
                if(done.get())break;
                SystemClock.sleep(100);
            }while(SystemClock.elapsedRealtime()<end);
            assertTrue(done.get());
            if(attempt==0){
                assertTrue(device.wait(Until.hasObject(By.text("Retry preview")),5000));
                assertFalse(scratch.get().exists());
                continue;
            }
            if(attempt==1){
                try(java.io.RandomAccessFile changed=new java.io.RandomAccessFile(scratch.get(),"rw")){
                    changed.seek(bytes.length-1);changed.write(bytes[bytes.length-1]^1);
                }
            }else{
                assertTrue(device.wait(Until.hasObject(By.desc("Media preview")),5000));
                capture("capture-retry");
            }
            tapNativeText("Save to "+local.displayName());
            if(attempt==1){
                assertTrue(device.wait(Until.hasObject(By.text("Retry preview")),8000));
                assertEquals(before,new OfflineStore(directory("offline"),local.deviceId).current.count);
                assertEquals(1,saved.getCount());
            }
        }
        assertTrue(saved.await(15,TimeUnit.SECONDS));
        OfflineStore after=new OfflineStore(directory("offline"),local.deviceId);
        assertEquals(before+1,after.current.count);
        boolean found=false;
        for(String key:after.current.index.keySet()){
            OfflineStore.Ref ref=after.current.ref(key,"media");
            if("video/webm".equals(ref.type)&&Arrays.equals(bytes,Files.readAllBytes(after.target(ref).toPath())))found=true;
        }
        assertTrue(found);
    }

    // Comparable vertical stripes in PNG and resized JPEG, plus a same-color
    // horizontal distractor. No source media or network is involved.
    private String stripedStudy(OfflineStore store,int side,boolean horizontal,boolean jpeg)throws Exception{
        Bitmap image=Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888);
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        try{
            for(int y=0;y<side;y++)for(int x=0;x<side;x++){
                int band=(horizontal?y:x)*9/side;
                image.setPixel(x,y,band%2==0?Color.rgb(215,68,42):Color.rgb(90,25,15));
            }
            assertTrue(image.compress(jpeg?Bitmap.CompressFormat.JPEG:Bitmap.CompressFormat.PNG,85,out));
        }finally{image.recycle();}
        return LocalLibrary.add(store,new ByteArrayInputStream(out.toByteArray()),
                horizontal?"Other.png":jpeg?"Study resized.jpg":"Study reference.png",
                jpeg?"image/jpeg":"image/png",null).getString("id");
    }

    // The OS picker alone is substituted. Provider reads, dialogs and storage are real.
    private byte[] labelBackupFlow(byte[] source,Connection.Store registry)throws Exception{
        android.content.ContentValues fields=new android.content.ContentValues();
        fields.put(MediaStore.MediaColumns.DISPLAY_NAME,"WingShelf-lab-"+System.nanoTime()+".zip");
        fields.put(MediaStore.MediaColumns.MIME_TYPE,"application/zip");
        fields.put(MediaStore.MediaColumns.IS_PENDING,1);
        ContentResolver resolver=app.getContentResolver();
        Uri target=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,fields);
        assertNotNull(target);
        Instrumentation instrumentation=InstrumentationRegistry.getInstrumentation();
        Instrumentation.ActivityMonitor picker=new Instrumentation.ActivityMonitor(){
            @Override public Instrumentation.ActivityResult onStartActivity(Intent intent){
                if(!(source==null?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT).equals(intent.getAction()))return null;
                return new Instrumentation.ActivityResult(Activity.RESULT_OK,new Intent().setData(target));
            }
        };
        instrumentation.addMonitor(picker);
        try{
            // A pending MediaStore row may not have backing bytes until opened for writing.
            // Match CREATE_DOCUMENT by returning an existing, empty file to the exporter.
            try(OutputStream stream=resolver.openOutputStream(target,"wt")){
                assertNotNull(stream);
                if(source!=null)stream.write(source);
            }
            int before=registry.list().size();
            String title=source==null?"Export library backup?":"Restore as a new library?";
            String action=source==null?"Export backup":"Restore backup";
            for(int attempt=0;attempt<2;attempt++){
                tapNativeText(action);
                assertTrue(title,device.wait(Until.hasObject(By.text(title)),15000));
                assertTrue(device.hasObject(By.textContains("2 labels, 2 links")));
                assertTrue(device.hasObject(By.textContains("1 saved combination")));
                if(attempt==1)capture(source==null?"labels-export":"labels-restore");
                UiObject2 press=device.wait(Until.findObject(By.res("android",attempt==0?"button2":"button3").enabled(true)),5000);
                assertNotNull(press);
                if(attempt==1)assertTrue("Include labels".equalsIgnoreCase(press.getText()));
                press.click();
                assertTrue(device.wait(Until.gone(By.text(title)),5000));
                if(attempt==0)assertEquals(before,registry.list().size());
            }
            long deadline=SystemClock.elapsedRealtime()+20000;
            if(source!=null){
                while(registry.list().size()==before&&SystemClock.elapsedRealtime()<deadline)SystemClock.sleep(200);
                assertEquals(before+1,registry.list().size());
                Connection restored=registry.load();
                assertTrue(restored.local());
                People p=People.open(LocalLibrary.storage(app.getFilesDir(),restored.deviceId));
                assertEquals(1,p.find("Star").size());
                assertEquals(1,p.find("Mica").size());
                assertEquals(1,p.assigned().size());
                assertEquals(1,p.rules().size());
                assertEquals("Nova and Mica",p.rules().get(0).label(p));
                return null;
            }
            while(SystemClock.elapsedRealtime()<deadline){
                try(InputStream in=resolver.openInputStream(target)){
                    byte[] archive=labelBytes(in);
                    if(archive.length>22&&archive[archive.length-22]==80&&archive[archive.length-21]==75){
                        assertEquals(2,LocalLibraryArchive.review(new ByteArrayInputStream(archive)).links);
                        return archive;
                    }
                }
                SystemClock.sleep(200);
            }
            throw new AssertionError("Backup was not written");
        }finally{
            instrumentation.removeMonitor(picker);
            resolver.delete(target,null,null);
        }
    }

    private byte[] labelBytes(InputStream stream)throws Exception{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        byte[] block=new byte[4096];
        for(int n;(n=stream.read(block))!=-1;){
            assertTrue(bytes.size()+n<1024*1024);
            bytes.write(block,0,n);
        }
        return bytes.toByteArray();
    }

    private void fixtureGrant(boolean allow)throws Exception{
        String response=device.executeShellCommand("am broadcast --user current --include-stopped-packages -n "+
            "de.eaglemobile.viewer.test/de.eaglemobile.viewer.RichFixtureAccess -a "+(allow?"grant":"revoke"));
        assertTrue(response,response.contains("result=71"));
        for(Uri uri:new Uri[]{RichFixture.GIF,RichFixture.PNG}){
            assertEquals(allow,app.checkUriPermission(uri,android.os.Process.myPid(),android.os.Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION)==android.content.pm.PackageManager.PERMISSION_GRANTED);
            assertFalse(app.checkUriPermission(uri,android.os.Process.myPid(),android.os.Process.myUid(),
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION)==android.content.pm.PackageManager.PERMISSION_GRANTED);
            if(!allow)try(java.io.InputStream denied=app.getContentResolver().openInputStream(uri)){
                fail("Source still readable after revoke");
            }catch(SecurityException|java.io.FileNotFoundException expected){}
        }
    }

    private void richCopies(Connection.Store registry,Connection previous)throws Exception{
        Connection local=LocalLibrary.create(app.getFilesDir(),"Motion study","");
        registry.save(local);
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            waitForLibrary(scenario,local,false);
            // Check actual menu wiring first, without giving an external host any test traffic.
            tapNativeText("Add media");
            tapNativeText("Web video downloader");
            assertTrue(device.wait(Until.hasObject(By.text("Load preview")),5000));
            device.pressBack();
            assertTrue(device.wait(Until.gone(By.text("Web video downloader")),5000));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            for(boolean commit:new boolean[]{false,true}){
                tapNativeText("Add media");
                tapNativeText("Paste media");
                assertTrue(device.wait(Until.hasObject(By.clazz("android.widget.EditText")),10000));
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                fixtureGrant(true);
                try{
                    scenario.onActivity(a->{
                        View input=null;
                        for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){
                            View focus=root.findFocus();
                            if(focus instanceof EditText && focus.getReceiveContentMimeTypes()!=null)input=focus;
                        }
                        assertNotNull(input);
                        ClipData clip=ClipData.newUri(a.getContentResolver(),"Motion",RichFixture.GIF);
                        clip.addItem(a.getContentResolver(),new ClipData.Item(RichFixture.PNG));
                        assertNull(input.performReceiveContent(new android.view.ContentInfo.Builder(
                            clip,android.view.ContentInfo.SOURCE_INPUT_METHOD).build()));
                    });
                    assertTrue("Missing type breakdown",device.wait(Until.hasObject(By.textContains("1 GIF · 1 other image")),10000));
                    assertEquals(0,new OfflineStore(directory("offline"),local.deviceId).current.count);
                    if(commit){
                        capture("rich-import");
                        confirmNativeDialog("Import into Motion study?");
                        waitForPage(scenario,"both pasted originals","document.querySelectorAll('#gallery .tile-hit').length===2");
                    }else{
                        device.wait(Until.findObject(By.res("android","button2").enabled(true)),5000).click();
                        assertTrue(device.wait(Until.gone(By.text("Import into Motion study?")),5000));
                    }
                }finally{fixtureGrant(false);}
                assertEquals(commit?2:0,new OfflineStore(directory("offline"),local.deviceId).current.count);
            }
            scenario.recreate();
            waitForLibrary(scenario,local,false);
            tapNativeText("Open library");
            waitForPage(scenario,"reopened after revoke","document.querySelectorAll('#gallery .tile-hit img').length===2 && "+
                "[...document.querySelectorAll('#gallery .tile-hit img')].every(i=>i.naturalWidth>0)");
            OfflineStore saved=new OfflineStore(directory("offline"),local.deviceId);
            java.util.Set<String> types=new java.util.HashSet<>();
            for(String id:saved.current.index.keySet()){
                OfflineStore.Ref media=saved.current.ref(id,"media");
                assertTrue(types.add(media.type));
                assertArrayEquals(RichFixture.original("image/gif".equals(media.type)?RichFixture.GIF:RichFixture.PNG),
                    Files.readAllBytes(saved.target(media).toPath()));
            }
            assertTrue(types.contains("image/gif") && types.contains("image/png"));
            android.util.Log.i("TestRunner","Rich import: cancel zero, revoked, reopened GIF + PNG byte equal");
        }finally{registry.select(previous.deviceId);}
    }

    @Test public void standaloneOffline() throws Exception {
        long offlineStart=SystemClock.elapsedRealtime();measureStart=offlineStart;
        byte[] backup;
        Connection.Store registry = new Connection.Store(app);
        Connection previous = registry.load();
        assertNotNull(previous);
        assertFalse(previous.local());
        int libraries = registry.list().size();
        int edits = new EditJournal(directory("edits"), previous.deviceId).count();
        OfflineStore old = new OfflineStore(directory("offline"), previous.deviceId);
        String mountain = old.current.ref("MOUNTAIN","media").revision;
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            try {
                waitForConnection(false);
                waitForLibrary(scenario, previous, false);
                tapNativeText("Manage libraries  ›");
                tapNativeText("Create library");
                UiObject2 field = device.wait(Until.findObject(By.clazz("android.widget.EditText")),15000);
                assertNotNull("No library name field",field);
                field.setText("Field notes");
                assertTrue(device.wait(Until.hasObject(By.text("Field notes")),5000));
                confirmNativeDialog("Create library");
                assertTrue("Local library not ready",device.wait(Until.hasObject(By.text("Add media")),20000));
                Connection local = registry.load();
                assertTrue(local.local() && local.token.isEmpty() && local.base.isEmpty());
                assertEquals("Field notes",local.displayName());
                assertEquals(libraries+1,registry.list().size());
                waitForLibrary(scenario,local,false);
                assertEquals(0,new OfflineStore(directory("offline"),local.deviceId).current.count);

                java.util.concurrent.atomic.AtomicReference<OfflineStore> targetStore=new java.util.concurrent.atomic.AtomicReference<>();
                scenario.onActivity(a->targetStore.set(a.activeStorage()));
                assertEquals(local.deviceId,targetStore.get().deviceId);
                LocalLibrary.command(targetStore.get(),new JSONObject().put("op","folder-create")
                        .put("name","Reference photos"),false);

                // Both public browser entry points must stop at a local review, even on a cold library.
                String address="https://gallery.example/sunset.jpg";
                Uri extension=new Uri.Builder().scheme("wingshelf").authority("capture")
                    .appendQueryParameter("url",address).appendQueryParameter("source","https://gallery.example/album")
                    .appendQueryParameter("title","Sunset").build();
                String second="https://video.example/clip.mp4?width=720&height=400";
                Uri batch=extension.buildUpon().appendQueryParameter("url",second)
                    .appendQueryParameter("title","Sample clip").build();
                for(Intent request:new Intent[]{
                    new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,address),
                    new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,address+"\n"+second),
                    new Intent(Intent.ACTION_VIEW,extension).addCategory(Intent.CATEGORY_BROWSABLE),
                    new Intent(Intent.ACTION_VIEW,batch).addCategory(Intent.CATEGORY_BROWSABLE)
                }){
                    request.setPackage(app.getPackageName());
                    assertEquals(MainActivity.class.getName(),request.resolveActivity(app.getPackageManager()).getClassName());
                    scenario.onActivity(a->a.startActivity(request));
                    assertTrue(device.wait(Until.hasObject(By.text("Collect in library")),15000));
                    UiObject2 destination=device.wait(Until.findObject(By.textStartsWith("Field notes  ·  ")),5000);
                    assertNotNull(destination);destination.click();
                    boolean sharedList=Intent.ACTION_SEND.equals(request.getAction())&&request.getStringExtra(Intent.EXTRA_TEXT).contains("\n");
                    if(sharedList){
                        assertTrue(device.wait(Until.hasObject(By.text("Collect links")),10000));
                        assertFalse(device.hasObject(By.text("Load preview")));
                        tapNativeText("Review links");
                    }
                    assertTrue("Shared address not reviewed",device.wait(Until.hasObject(By.text(address)),15000));
                    assertTrue(device.wait(Until.hasObject(By.text("Request to gallery.example")),10000));
                    assertTrue(device.hasObject(By.text("Load preview").enabled(true)));
                    assertTrue(device.wait(Until.hasObject(By.text("Choose folder (optional)")),5000));
                    if(sharedList){
                        tapNativeText("Choose folder (optional)");
                        tapNativeText("Reference photos");
                        assertTrue(device.wait(Until.hasObject(By.text("Folder · Reference photos")),5000));
                    }
                    if(sharedList||batch.equals(request.getData())){
                        tapNativeText("Skip this link");
                        assertTrue(device.wait(Until.hasObject(By.text(second)),10000));
                        assertTrue(device.wait(Until.hasObject(By.text("Request to video.example")),10000));
                        if(sharedList){
                            tapNativeText("Review skipped (1)");
                            assertTrue(device.wait(Until.hasObject(By.text(address)),10000));
                            assertFalse(device.hasObject(By.text("Review skipped (1)")));
                            assertTrue(device.hasObject(By.text("Load preview").enabled(true)));
                            assertTrue(device.hasObject(By.text("Folder · Reference photos")));
                            tapNativeText("Skip this link");
                            assertTrue(device.wait(Until.hasObject(By.text(second)),10000));
                            assertTrue(device.wait(Until.hasObject(By.text("Folder · Reference photos")),5000));
                            tapNativeText("Folder · Reference photos");
                            UiObject2 clear=device.wait(Until.findObject(By.res("android","button3")),5000);
                            assertNotNull(clear);clear.click();
                            assertTrue(device.wait(Until.hasObject(By.text("Choose folder (optional)")),5000));
                        }
                        assertFalse(device.hasObject(By.text("Skip this link")));
                        assertTrue(device.hasObject(By.text("Load preview").enabled(true)));
                    }
                    UiObject2 close=device.wait(Until.findObject(By.res("android","button2").enabled(true)),5000);
                    assertNotNull(close);close.click();
                    assertTrue(device.wait(Until.gone(By.text("Load preview")),10000));
                    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                    assertEquals(local.deviceId,registry.load().deviceId);
                    assertEquals(0,new OfflineStore(directory("offline"),local.deviceId).current.count);
                }

                // Exact batchIntent output from Capture 0.10.5 and 0.10.6. Do not request a preview.
                Intent handoff=Intent.parseUri("intent://capture?source=https%3A%2F%2Falbum.example%2F&description=Demo&url=https%3A%2F%2Falbum.example%2Fone.gif&title=Art%200&url=https%3A%2F%2Falbum.example%2Ftwo.mp4&title=Art%201#Intent;scheme=wingshelf;package=de.eaglemobile.viewer;end",Intent.URI_INTENT_SCHEME);
                assertEquals(app.getPackageName(),handoff.getPackage());
                assertTrue(WebCapture.accepts(handoff));
                Uri data=handoff.getData();
                java.util.List<CaptureSource.Item> links=CaptureSource.selection(data.getQueryParameters("url"),
                        data.getQueryParameters("title"),data.getQueryParameter("source"),data.getQueryParameter("description"));
                assertEquals(2,links.size());
                assertEquals("https://album.example/one.gif",links.get(0).url);
                assertEquals("https://album.example/two.mp4",links.get(1).url);
                assertEquals("Art 0",links.get(0).title);assertEquals("Art 1",links.get(1).title);
                assertEquals("Demo",links.get(1).description);
                assertEquals("https://album.example/",links.get(1).source);
                // Inject the same parsed page result as Load preview without network access.
                URI landing=URI.create("https://album.example/page?test=1");
                byte[] html=("<video src='blob:https://album.example/id' poster='cover.jpg'></video>"+
                        "<a href='movie.mp4?x=1&amp;v=2'>Clip</a><source src='playlist.m3u8'>"+
                        "<img srcset='photo.jpg?size=1 320w, photo.jpg?size=2 640w'>").getBytes(java.nio.charset.StandardCharsets.UTF_8);
                CaptureSource.Preview sizes=CaptureSource.read(landing,"text/html",html.length,
                        new java.io.ByteArrayInputStream(html),new File(app.getCacheDir(),"unused-page.part"),()->false);
                List<CaptureSource.Item> pageItems=CaptureSource.lines(landing.toString(),"");
                java.util.concurrent.atomic.AtomicInteger requested=new java.util.concurrent.atomic.AtomicInteger();
                scenario.onActivity(a->{
                    WebCapture capture=WebCapture.review(a,a.activeStorage(),a.deviceExecutor(),
                            ()->{throw new AssertionError("No item should be saved");},pageItems,0,
                            (candidateAddress,file,cancelled,progress)->{
                                assertEquals("https://album.example/movie.mp4?x=1&v=2",candidateAddress.toASCIIString());
                                requested.incrementAndGet();
                                return new CaptureSource.Preview("redirect",java.util.Collections.singletonList(
                                        URI.create("https://cdn.example/redirected.mp4")));
                            });
                    assertNotNull(capture);
                    capture.showChoices(landing,sizes);
                });
                UiObject2 videoChoice=device.wait(Until.findObject(By.textContains("Video link ·")),10000);
                assertNotNull(videoChoice);
                assertTrue(device.hasObject(By.textContains("Poster image ·")));
                assertFalse(device.hasObject(By.textContains("playlist.m3u8")));
                assertEquals(0,requested.get());
                capture("capture-choices");
                videoChoice.click();
                assertTrue(device.wait(Until.hasObject(By.text("https://album.example/movie.mp4?x=1&v=2")),5000));
                tapNativeText("Load preview");
                UiObject2 returnLinks=device.wait(Until.findObject(By.res("android","button1").enabled(true)),10000);
                assertNotNull(returnLinks);
                assertTrue("Page links".equalsIgnoreCase(returnLinks.getText()));
                returnLinks.click();
                assertTrue(device.wait(Until.hasObject(By.textContains("Video link ·")),10000));
                assertEquals(1,requested.get());
                UiObject2 several=device.wait(Until.findObject(By.res("android","button3").enabled(true)),10000);
                assertNotNull(several);several.click();
                assertTrue(device.wait(Until.hasObject(By.text("Choose links to review")),10000));
                for(String size:new String[]{"320w","640w"}){
                    UiObject2 option=device.wait(Until.findObject(By.textContains(size)),5000);
                    assertNotNull(option);option.click();
                }
                UiObject2 startReview=device.wait(Until.findObject(By.res("android","button1").enabled(true)),5000);
                assertNotNull(startReview);startReview.click();
                assertTrue(device.wait(Until.hasObject(By.text("https://album.example/photo.jpg?size=1")),10000));
                tapNativeText("Skip this link");
                assertTrue(device.wait(Until.hasObject(By.text("https://album.example/photo.jpg?size=2")),10000));
                UiObject2 endReview=device.wait(Until.findObject(By.res("android","button2")),5000);
                assertNotNull(endReview);endReview.click();
                assertTrue(device.wait(Until.gone(By.text("Load preview")),10000));
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                assertEquals(0,targetStore.get().current.count);

                byte[] original;
                String gallery = "location.origin===" + JSONObject.quote(OfflineResources.origin(local.deviceId)) +
                    " && document.querySelectorAll('#gallery .tile-hit').length===1" +
                    " && document.querySelector('#gallery .tile-hit img')?.naturalWidth===240" +
                    " && document.querySelector('#library-switcher')?.dataset.state==='On this device'" +
                    " && document.querySelector('#library-switcher')?.textContent.includes('Field notes')";
                try (ImportLab fixture = new ImportLab(scenario,previous,false)) {
                    Uri item=fixture.fixture(6,"png");
                    original=fixture.bytes(app.getContentResolver().openInputStream(item));
                    // Standard Android file contracts, independently of browser support.
                    Uri other=fixture.fixture(7,"jpg"),movie=fixture.fixture(9,"mp4");
                    for(Intent shared:new Intent[]{
                        fixture.selection(item).setAction(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM,item),
                        fixture.selection(movie).setAction(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM,movie),
                        fixture.selection(item,other).setAction(Intent.ACTION_SEND_MULTIPLE).setType("image/*")
                            .putParcelableArrayListExtra(Intent.EXTRA_STREAM,new ArrayList<>(Arrays.asList(item,other)))
                    }){
                        shared.setPackage(app.getPackageName());
                        assertEquals(MainActivity.class.getName(),shared.resolveActivity(app.getPackageManager()).getClassName());
                        scenario.onActivity(a->a.startActivity(shared));
                        assertTrue(device.wait(Until.hasObject(By.text("Collect in library")),15000));
                        device.wait(Until.findObject(By.textStartsWith("Field notes  ·  ")),5000).click();
                        String quantity=Intent.ACTION_SEND_MULTIPLE.equals(shared.getAction())?"2 files":
                                shared.getType().startsWith("video")?"1 video":"1 image";
                        assertTrue(device.wait(Until.hasObject(By.textStartsWith(quantity+" selected")),15000));
                        device.wait(Until.findObject(By.res("android","button2").enabled(true)),5000).click();
                        assertTrue(device.wait(Until.gone(By.text("Import into Field notes?")),10000));
                        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                        assertEquals(0,new OfflineStore(directory("offline"),local.deviceId).current.count);
                    }
                    Intent selected=fixture.selection(item).setData(item);
                    Instrumentation instrumentation=InstrumentationRegistry.getInstrumentation();
                    CountDownLatch request=new CountDownLatch(1);
                    Instrumentation.ActivityMonitor monitor=new Instrumentation.ActivityMonitor() {
                        @Override public Instrumentation.ActivityResult onStartActivity(Intent intent) {
                            if (!Intent.ACTION_OPEN_DOCUMENT.equals(intent.getAction())) return null;
                            request.countDown();
                            return new Instrumentation.ActivityResult(Activity.RESULT_OK,selected);
                        }
                    };
                    // Deliver the original URI through Android's rich input contract. No keyboard
                    // or personal clipboard is needed. Cancelling review must leave the library empty.
                    openFieldNotesImport(scenario);
                    tapNativeText("Paste media");
                    assertTrue(device.wait(Until.hasObject(By.clazz("android.widget.EditText")),10000));
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        View input=null;
                        for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){
                            View candidate=root.findFocus();
                            if(candidate instanceof EditText && candidate.getReceiveContentMimeTypes()!=null)input=candidate;
                        }
                        assertNotNull("Missing Android media input",input);
                        ClipData clip=ClipData.newUri(a.getContentResolver(),"Test image",item);
                        android.view.ContentInfo payload=new android.view.ContentInfo.Builder(
                            clip,android.view.ContentInfo.SOURCE_INPUT_METHOD).build();
                        assertNull("Rich input declined",input.performReceiveContent(payload));
                    });
                    assertTrue(device.wait(Until.hasObject(By.text("Import into Field notes?")),10000));
                    UiObject2 cancel=device.wait(Until.findObject(By.res("android","button2").enabled(true)),5000);
                    assertNotNull(cancel);cancel.click();instrumentation.waitForIdleSync();
                    assertEquals(0,new OfflineStore(directory("offline"),local.deviceId).current.count);
                    openFieldNotesImport(scenario);
                    instrumentation.addMonitor(monitor);
                    try {
                        tapNativeText("Choose files");
                        assertTrue("File picker not requested",request.await(5,TimeUnit.SECONDS));
                        instrumentation.waitForIdleSync();
                    } finally { instrumentation.removeMonitor(monitor); }
                    confirmNativeDialog("Import into Field notes?");
                    waitForPage(scenario,"standalone gallery after import",gallery);
                }
                // The picker source is now gone. Reopen to exclude a surviving in-memory image.
                scenario.recreate();
                waitForLibrary(scenario,local,false);
                OfflineStore localStore = new OfflineStore(directory("offline"),local.deviceId);
                assertTrue(localStore.current.localLibrary);
                assertEquals(1,localStore.current.count);
                String id=localStore.current.index.keySet().iterator().next();
                assertArrayEquals(original,Files.readAllBytes(localStore.target(localStore.current.ref(id,"media")).toPath()));
                tapNativeText("Open library");
                waitForPage(scenario,"standalone gallery after recreation",gallery);
                waitForWebFrame(scenario,"standalone gallery");
                tapWebAction(scenario,"#filter-open");
                tapWebAction(scenario,"#filter-section-rating");
                tapWebAction(scenario,"#import-window [data-days='7']");
                waitForPage(scenario,"rolling dates","document.querySelector('#filter-from').disabled && document.querySelector('#window-fixed').offsetWidth>0");
                tapWebAction(scenario,"#filter-saved-open");
                waitForPage(scenario,"rolling preview","document.querySelector('#saved-preview').textContent.includes('Last 7 days')");
                scenario.onActivity(a->web(a.getWindow().getDecorView()).evaluateJavascript("document.querySelector('#saved-name').value='Fresh imports'",null));
                tapWebAction(scenario,"#saved-add");
                waitForPage(scenario,"created rolling search","document.querySelector('#saved-list .org-row-name')?.textContent==='Fresh imports' && !document.querySelector('#saved-undo').hidden");
                waitForWebFrame(scenario,"rolling rule stored");
                capture("rolling-search");
                tapWebAction(scenario,"#saved-close");
                tapWebAction(scenario,"#filter-open");
                tapWebAction(scenario,"#clear");
                waitForPage(scenario,"dates cleared","!document.querySelector('#filter-from').disabled");
                tapWebAction(scenario,"#filter-saved-open");
                tapWebAction(scenario,"#saved-list .org-row-name");
                waitForPage(scenario,"loaded recent imports","!document.querySelector('#saved-dialog').open && document.querySelector('#filter-from').disabled && ("+gallery+")");
                tapWebAction(scenario,"#filter-open");
                tapWebAction(scenario,"#filter-saved-open");
                tapWebAction(scenario,"#saved-undo");
                waitForPage(scenario,"undo rolling rule","!document.querySelector('#saved-list .org-row-name') && document.querySelector('#saved-undo').hidden");
                tapWebAction(scenario,"#saved-close");
                tapWebAction(scenario,"#filter-open");
                tapWebAction(scenario,"#clear");
                tapWebAction(scenario,"#filter-done");
                waitForPage(scenario,"gallery after undo",gallery);
                tapWebAction(scenario,"#gallery .tile-hit");
                waitForPage(scenario,"on-device names","document.querySelector('#people-item')?.offsetWidth>0");
                tapWebAction(scenario,"#people-item");
                tapNativeText("New label");
                device.wait(Until.findObject(By.desc("Name")),5000).setText("Nova");
                device.findObject(By.desc("Aliases, separated by commas")).setText("Star");
                tapNativeText("Create and link");
                assertTrue(device.wait(Until.hasObject(By.text("Unlink Nova · Star")),10000));
                tapNativeText("Unlink Nova · Star");
                assertTrue(device.wait(Until.hasObject(By.text("Link Nova · Star")),10000));
                tapNativeText("Undo last change");
                assertTrue(device.wait(Until.hasObject(By.text("Unlink Nova · Star")),10000));
                tapNativeText("New label");
                tapNativeText("Cancel");
                tapNativeText("New label");
                device.wait(Until.findObject(By.desc("Name")),5000).setText("Mica");
                tapNativeText("Create and link");
                assertTrue(device.wait(Until.hasObject(By.text("Unlink Mica")),10000));
                assertTrue(device.hasObject(By.text("Unlink Nova · Star")));
                // Move one explicit membership to a new label without altering Nova.
                tapNativeText("Move or split links…");
                tapNativeText("Choose Mica");
                tapNativeText("Split into a new label…");
                device.wait(Until.findObject(By.desc("New label name")),5000).setText("Orbit");
                tapNativeText("Create label and move");
                assertTrue(device.wait(Until.hasObject(By.text("Moved 1 from Mica")),10000));
                tapNativeText("Undo last change");
                assertTrue(device.wait(Until.hasObject(By.text("Unlink Mica")),10000));
                assertTrue(device.hasObject(By.text("Unlink Nova · Star")));
                UiObject2 finishLabels=device.wait(Until.findObject(By.res("android","button2").enabled(true)),5000);
                assertNotNull("Missing label dialog close action",finishLabels);
                assertTrue("Unexpected label dialog action","Done".equalsIgnoreCase(finishLabels.getText()));
                finishLabels.click();
                assertTrue(device.wait(Until.gone(By.text("Unlink Nova · Star")),5000));
                scenario.recreate();
                waitForLibrary(scenario,local,false);
                tapNativeText("Open library");
                waitForPage(scenario,"gallery with persistent names",gallery);
                scenario.onActivity(a->web(a.getWindow().getDecorView()).evaluateJavascript(
                    "(()=>{const q=document.querySelector('#search');q.value='absent937';q.dispatchEvent(new Event('input'))})()",null));
                String excluded="document.querySelector('#search').value==='absent937' && !document.querySelector('#gallery .tile-hit') && document.querySelector('#status').textContent==='No matching media found.'";
                waitForPage(scenario,"exclude label by search",excluded);
                tapWebAction(scenario,"#open-sidebar");
                waitForPage(scenario,"organization entry","document.querySelector('#open-organization')?.offsetWidth>0");
                tapWebAction(scenario,"#open-organization");
                waitForPage(scenario,"name search entry","document.querySelector('#people-library')?.offsetWidth>0");
                tapWebAction(scenario,"#people-library");
                assertTrue(device.wait(Until.hasObject(By.text("View Mica")),10000));
                tapNativeText("Merge labels…");
                tapNativeText("Choose Nova");
                tapNativeText("Choose Mica");
                assertTrue(device.wait(Until.hasObject(By.textContains("1 distinct links (1 overlaps)")),5000));
                capture("people-merge");
                tapNativeText("Confirm merge");
                assertTrue(device.wait(Until.hasObject(By.text("Merged into Nova")),10000));
                tapNativeText("Undo last change");
                assertTrue(device.wait(Until.hasObject(By.text("View Mica")),10000));
                device.wait(Until.findObject(By.desc("Find a name or alias")),10000).setText("Star");
                assertTrue(device.wait(Until.gone(By.text("View Mica")),5000));
                assertTrue(device.wait(Until.hasObject(By.text("Unassigned (0)")),5000));
                device.waitForIdle(1000);
                capture("people");
                tapNativeText("Combine labels");
                tapNativeText("Choose Nova");
                // Each choice replaces the search field. Typing rebuilds every row,
                // including an already visible Mica, so wait for the new view state.
                assertTrue(device.wait(Until.hasObject(By.text("First: Nova · Choose a different label")),5000));
                device.wait(Until.findObject(By.desc("Find a name or alias")),10000).setText("Mica");
                assertTrue(device.wait(Until.hasObject(By.desc("Find a name or alias").text("Mica")),5000));
                device.waitForIdle(1000);
                tapNativeText("Choose Mica");
                assertTrue(device.wait(Until.hasObject(By.text("Both (1)")),5000));
                tapNativeText("First without second (0)");
                assertTrue(device.wait(Until.hasObject(By.text("No matching items in this library.")),5000));
                capture("labels-combine");
                tapNativeText("Save combination…");
                tapNativeText("Save Both");
                tapNativeText("Saved combinations (1)");
                tapNativeText("Nova and Mica");
                capture("saved-combination");
                tapNativeText("Cancel");
                tapNativeText("Cancel");
                device.wait(Until.findObject(By.desc("Find a name or alias")),10000).setText("Star");
                tapNativeText("View Nova · Star");
                waitForPage(scenario,"alias respects current search","!document.querySelector('#return-gallery').hidden && "+excluded);
                tapWebAction(scenario,"#search-clear");
                waitForPage(scenario,"alias result","!document.querySelector('#return-gallery').hidden && document.querySelectorAll('#gallery .tile-hit').length===1");
                tapWebAction(scenario,"#return-gallery");
                waitForPage(scenario,"restore original search after label view",excluded+" && document.querySelector('#return-gallery').hidden");
                tapWebAction(scenario,"#search-clear");
                waitForPage(scenario,"leave name results",gallery+" && document.querySelector('#return-gallery').hidden");
                tapWebAction(scenario,"#open-sidebar");
                tapWebAction(scenario,"#open-organization");
                tapWebAction(scenario,"#people-library");
                tapNativeText("Saved combinations (1)");
                tapNativeText("Nova and Mica");
                tapNativeText("Show matches");
                waitForPage(scenario,"live combination from disk","!document.querySelector('#return-gallery').hidden && document.querySelectorAll('#gallery .tile-hit').length===1");
                tapWebAction(scenario,"#return-gallery");
                waitForPage(scenario,"leave saved combination",gallery+" && document.querySelector('#return-gallery').hidden");
                device.wait(Until.findObject(By.desc("App menu")),10000).click();
                tapNativeText("Library & backup");
                assertTrue(device.wait(Until.hasObject(By.text("Open library")),10000));
                backup=labelBackupFlow(null,registry);
                android.util.Log.i("WingShelfViewer","Offline through backup ms="+(SystemClock.elapsedRealtime()-offlineStart));
                assertTrue(device.wait(Until.gone(By.text("Exporting library")),5000));
                device.pressBack();
                assertTrue(device.wait(Until.gone(By.text("Open library")),5000));
                assertEquals(local.deviceId,registry.load().deviceId);
                waitForPage(scenario,"leave label export",gallery+" && document.querySelector('#open-sidebar').getClientRects().length>0");
                assertArrayEquals(original,Files.readAllBytes(localStore.target(localStore.current.ref(id,"media")).toPath()));
                tapWebAction(scenario,"#open-sidebar");
                DeviceAiStatus.labEnabled=true;
                waitForPage(scenario,"Local AI status entry", "!document.querySelector('#device-ai').hidden");
                tapWebAction(scenario,"#device-ai");
                UiObject2 aiLibraries=device.wait(Until.findObject(By.res("android","button3").enabled(true)),10000);
                assertNotNull("Missing Libraries dialog action",aiLibraries);
                assertTrue("Unexpected neutral action","Libraries".equalsIgnoreCase(aiLibraries.getText()));
                aiLibraries.click();
                assertTrue(device.wait(Until.hasObject(By.text("Switch library")),10000));
                device.pressBack();
                waitForPage(scenario,"library unchanged after AI shortcut",gallery+" && document.querySelector('#open-sidebar').getClientRects().length>0");
                assertEquals(local.deviceId,registry.load().deviceId);
                tapWebAction(scenario,"#open-sidebar");
                tapWebAction(scenario,"#device-ai");
                enterRunnerInvitation();
                assertTrue(device.wait(Until.hasObject(By.textContains("Pairing rejected or connection lost. No fallback.")),20000));
                enterRunnerInvitation();
                assertTrue(device.wait(Until.hasObject(By.textContains("Pairing rejected or connection lost. No fallback.")),20000));
                enterRunnerInvitation();
                confirmVerifiedTestPeer();
                tapNativeText("Cancel transfer");
                enterRunnerInvitation();
                confirmVerifiedTestPeer();
                tapNativeText("Send eight bytes once");
                assertTrue(device.wait(Until.hasObject(By.textStartsWith("TLS 1.3 confirmed")),15000));
                capture("paired-runner");
                tapNativeText("Remember test peer for 5 minutes");
                assertTrue(device.wait(Until.hasObject(By.text("Reconnect test runner")),10000));
                assertTrue(RunnerLink.known(app,local.deviceId));
                assertFalse(RunnerLink.known(app,"unrelated-synthetic-library"));
                assertFalse(RunnerLink.validAt(100,2,300100,2));
                assertFalse(RunnerLink.validAt(100,2,110,3));
                assertFalse(RunnerLink.validAt(100,2,90,2));
                scenario.recreate();
                waitForLibrary(scenario,local,false);
                tapNativeText("Open library");
                waitForPage(scenario,"reopen scoped peer",gallery);
                tapWebAction(scenario,"#open-sidebar");
                tapWebAction(scenario,"#device-ai");
                tapNativeText("Reconnect test runner");
                assertTrue(device.wait(Until.hasObject(By.textContains("Pairing rejected or connection lost. No fallback.")),20000));
                tapNativeText("Reconnect test runner");
                confirmVerifiedTestPeer();
                tapNativeText("Send eight bytes once");
                assertTrue(device.wait(Until.hasObject(By.textStartsWith("TLS 1.3 confirmed")),15000));
                tapNativeText("Revoke test grant");
                tapNativeText("Forget test runner");
                assertTrue(device.wait(Until.hasObject(By.text("Pair test runner")),10000));
                assertFalse(RunnerLink.known(app,local.deviceId));
                enterRunnerInvitation();
                confirmVerifiedTestPeer();
                tapNativeText("Send eight bytes once");
                assertTrue(device.wait(Until.hasObject(By.textStartsWith("TLS 1.3 confirmed")),15000));
                tapNativeText("Revoke test grant");
                DeviceAiStatus.labEnabled=false;
                int sentBefore=DeviceAiStatus.dispatches.get();
                tapNativeText("Review sample");
                assertTrue(device.wait(Until.hasObject(By.textStartsWith("Sample.rgba")),5000));
                tapNativeText("Cancel review");
                tapNativeText("Review sample");
                tapNativeText("Run sample once");
                tapNativeText("Cancel test");
                assertEquals(sentBefore,DeviceAiStatus.dispatches.get());
                tapNativeText("Review sample");
                tapNativeText("Run sample once");
                assertTrue(device.wait(Until.hasObject(By.textStartsWith("Verified 8 bytes")),15000));
                capture("sample-review");
                tapNativeText("Merge into sample");
                assertTrue(device.wait(Until.hasObject(By.textStartsWith("Temporary tags: Sample, red, blue")),5000));
                tapNativeText("Undo sample merge");
                assertTrue(device.wait(Until.hasObject(By.textStartsWith("Verified 8 bytes")),5000));
                tapNativeText("Discard suggestions");
                assertTrue(device.wait(Until.hasObject(By.textContains("Suggestions discarded")),5000));
                device.pressBack();
                waitForPage(scenario,"gallery after isolated test",gallery+" && document.hasFocus()");
                assertEquals(sentBefore+1,DeviceAiStatus.dispatches.get());
                tapWebAction(scenario,"#open-sidebar");
                waitForPage(scenario,"sample tagger entry","!document.querySelector('#tagger-lab').hidden");
                tapWebAction(scenario,"#tagger-lab");
                tapNativeText("Select six");
                tapNativeText("Preview selection");
                // The lab WebView replaces its live status several times while decoding.
                // Read a fresh accessibility tree under the same 30 s deadline.
                long reviewDeadline=SystemClock.elapsedRealtime()+30000;
                boolean sampleReviewed=false;
                do {
                    if(android.os.Build.VERSION.SDK_INT>=33)
                        InstrumentationRegistry.getInstrumentation().getUiAutomation().clearCache();
                    sampleReviewed=device.hasObject(By.textStartsWith("6 / 6 processed"));
                    if(!sampleReviewed)SystemClock.sleep(200);
                } while(!sampleReviewed && SystemClock.elapsedRealtime()<reviewDeadline);
                if(!sampleReviewed){
                    for(UiObject2 row:device.findObjects(By.pkg(app.getPackageName()))){
                        String label=row.getText();
                        if(label!=null && (label.contains("processed") || label.contains("selected") || label.contains("locally")))
                            android.util.Log.i("WingShelfViewer","Lab status: "+label);
                    }
                }
                assertTrue("Missing sample review",sampleReviewed);
                for(String name:new String[]{"A.png","B.jpg","pulse.gif","loop.webp","avc.mp4","vp9.webm"}){
                    assertFalse("Decoder error for "+name,device.hasObject(By.text(name+" · error")));
                }
                tapNativeText("Measure 6 locally");
                assertTrue(device.wait(Until.hasObject(By.textStartsWith("A.png · review")),10000));
                device.pressBack();
                waitForPage(scenario,"gallery after scratch catalog",gallery+" && document.hasFocus()");
                OfflineStore reopenedSample=new OfflineStore(directory("offline"),local.deviceId);
                assertEquals(1,reopenedSample.current.count);
                assertArrayEquals(original,Files.readAllBytes(reopenedSample.target(reopenedSample.current.ref(id,"media")).toPath()));
                BitmapFactory.Options options=new BitmapFactory.Options();
                options.inSampleSize=8;
                int colored=0;
                long deadline=SystemClock.elapsedRealtime()+15000;
                do {
                    capture("standalone-gallery");
                    Bitmap image=BitmapFactory.decodeFile(directory("standalone-gallery.png").getPath(),options);
                    assertNotNull(image);
                    colored=0;
                    for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++)
                        if(near(image.getPixel(x,y),168,100,145))colored++;
                    image.recycle();
                    if(colored>=100)break;
                    SystemClock.sleep(250);
                }while(SystemClock.elapsedRealtime()<deadline);
                assertTrue("Local image was not rendered",colored>=100);
                reviewImageSearch(scenario,id,false);
                assertArrayEquals(original,Files.readAllBytes(localStore.target(localStore.current.ref(id,"media")).toPath()));

                tapWebAction(scenario,"#gallery .tile-hit");
                waitForPage(scenario,"image tools action","document.querySelector('#detail').open"+
                        " && document.querySelector('#media-tools')?.textContent.includes('Image tools')"+
                        " && document.querySelector('#media-tools')?.offsetWidth>0");
                // Use only a disposable, app-owned MediaStore destination.
                try(ImportLab exportLab=new ImportLab(scenario,previous,false)){
                    Instrumentation instrumentation=InstrumentationRegistry.getInstrumentation();
                    Uri destination=exportLab.fixture(3,"png");
                    assertFalse(Arrays.equals(original,exportLab.bytes(app.getContentResolver().openInputStream(destination))));
                    CountDownLatch picked=new CountDownLatch(1);
                    Instrumentation.ActivityMonitor exportPicker=new Instrumentation.ActivityMonitor(){
                        @Override public Instrumentation.ActivityResult onStartActivity(Intent intent){
                            if(!Intent.ACTION_CREATE_DOCUMENT.equals(intent.getAction()))return null;
                            assertEquals("image/png",intent.getType());
                            picked.countDown();
                            return new Instrumentation.ActivityResult(Activity.RESULT_OK,new Intent().setData(destination));
                        }
                    };
                    instrumentation.addMonitor(exportPicker);
                    try{
                        tapWebAction(scenario,"#original-file");
                        tapNativeText("Export original");
                        assertTrue("No export document request",picked.await(10,TimeUnit.SECONDS));
                        long exportDeadline=SystemClock.elapsedRealtime()+10000;
                        byte[] result;
                        do{
                            SystemClock.sleep(150);
                            result=exportLab.bytes(app.getContentResolver().openInputStream(destination));
                        }while(!Arrays.equals(original,result)&&SystemClock.elapsedRealtime()<exportDeadline);
                        assertArrayEquals(original,result);
                        assertTrue(device.wait(Until.gone(By.text("Verifying and exporting original")),5000));
                        waitForPage(scenario,"focus after export","document.hasFocus()&&document.querySelector('#detail').open");
                        assertEquals(localStore.current.file.getName(),new OfflineStore(directory("offline"),local.deviceId).current.file.getName());
                    }finally{instrumentation.removeMonitor(exportPicker);}
                }
                tapWebAction(scenario,"#media-tools");
                assertTrue(device.wait(Until.hasObject(By.desc("Image preview · 240 × 150")),15000));
                tapNativeText("Rotate 90°");
                assertTrue(device.wait(Until.hasObject(By.desc("Image preview · 150 × 240")),5000));
                try(ImportLab jpegLab=new ImportLab(scenario,previous,false)){
                    Instrumentation instrumentation=InstrumentationRegistry.getInstrumentation();
                    long jpegStart=SystemClock.elapsedRealtime();
                    java.util.List<String> states=new java.util.concurrent.CopyOnWriteArrayList<>();
                    java.util.List<Long> times=new java.util.concurrent.CopyOnWriteArrayList<>();
                    scenario.onActivity(a->{
                        android.widget.TextView status=null;
                        for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){
                            android.widget.TextView found=root.findViewById(R.id.image_export_status);
                            if(found!=null)status=found;
                        }
                        assertNotNull("Missing image tools status",status);
                        // Observe even transient states without sleeps or delaying the encoder.
                        status.addTextChangedListener(new android.text.TextWatcher(){
                            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                            public void onTextChanged(CharSequence s,int start,int before,int count){
                                times.add(SystemClock.elapsedRealtime());
                                states.add(s.toString());
                            }
                            public void afterTextChanged(android.text.Editable s){}
                        });
                    });
                    Uri target=jpegLab.fixture(7,"jpg");
                    byte[] priorBytes=jpegLab.bytes(app.getContentResolver().openInputStream(target));
                    java.util.concurrent.atomic.AtomicInteger requests=new java.util.concurrent.atomic.AtomicInteger();
                    Instrumentation.ActivityMonitor picker=new Instrumentation.ActivityMonitor(){
                        @Override public Instrumentation.ActivityResult onStartActivity(Intent intent){
                            if(!Intent.ACTION_CREATE_DOCUMENT.equals(intent.getAction()))return null;
                            assertEquals("image/jpeg",intent.getType());
                            assertTrue(intent.getStringExtra(Intent.EXTRA_TITLE).endsWith(".jpg"));
                            if(requests.incrementAndGet()==1)return new Instrumentation.ActivityResult(Activity.RESULT_CANCELED,null);
                            return new Instrumentation.ActivityResult(Activity.RESULT_OK,new Intent().setData(target));
                        }
                    };
                    instrumentation.addMonitor(picker);
                    try{
                        for(int attempt=0;attempt<2;attempt++){
                            states.clear();times.clear();
                            tapNativeText("Export JPEG copy…");
                            UiObject2 edge=device.wait(Until.findObject(By.desc("Long edge in pixels (1–240)")),5000);
                            assertNotNull(edge);
                            if(attempt==0){
                                edge.setText("241");
                                device.findObject(By.res("android","button1")).click();
                                assertTrue(device.wait(Until.hasObject(By.textStartsWith("Enter whole numbers.")),5000));
                            }
                            edge.setText("128");
                            device.findObject(By.desc("JPEG quality (1–100)")).setText("78");
                            device.findObject(By.res("android","button1")).click();
                            assertTrue(device.wait(Until.hasObject(By.textStartsWith("80 × 128 · Quality 78 · ")),10000));
                            assertTrue(device.hasObject(By.desc("Encoded JPEG preview")));
                            assertEquals(java.util.Arrays.asList("Rendering JPEG …","JPEG preview ready."),states);
                            android.util.Log.i("WingShelfViewer","JPEG render to preview ms="+(times.get(1)-times.get(0)));
                            if(attempt==0)capture("jpeg-review");
                            device.findObject(By.res("android","button1")).click();
                            assertTrue(device.wait(Until.hasObject(By.text(attempt==0?"Export cancelled.":"JPEG copy exported.")),15000));
                            assertEquals("Choose a destination for the JPEG copy.",states.get(2));
                            assertEquals(attempt==1,states.contains("Exporting JPEG …"));
                            assertFalse(states.contains("Exporting PNG …"));
                            if(attempt==0)assertArrayEquals(priorBytes,jpegLab.bytes(app.getContentResolver().openInputStream(target)));
                        }
                        android.util.Log.i("WingShelfViewer","JPEG two UI attempts ms="+(SystemClock.elapsedRealtime()-jpegStart));
                        assertEquals(2,requests.get());
                        byte[] jpeg=jpegLab.bytes(app.getContentResolver().openInputStream(target));
                        assertEquals(255,jpeg[0]&255);assertEquals(216,jpeg[1]&255);
                        Bitmap decoded=BitmapFactory.decodeByteArray(jpeg,0,jpeg.length);
                        assertNotNull(decoded);assertEquals(80,decoded.getWidth());assertEquals(128,decoded.getHeight());
                        assertTrue(near(decoded.getPixel(40,64),168,100,145));decoded.recycle();
                        assertArrayEquals(original,Files.readAllBytes(localStore.target(localStore.current.ref(id,"media")).toPath()));
                        assertEquals(localStore.current.file.getName(),new OfflineStore(directory("offline"),local.deviceId).current.file.getName());
                    }finally{instrumentation.removeMonitor(picker);}
                }
                tapNativeText("Crop…");
                tapNativeText("1:1");
                assertTrue(device.wait(Until.hasObject(By.text("1:1 · 150 × 150 px · Center")),5000));
                device.findObject(By.res("android","button2")).click();
                assertTrue(device.wait(Until.hasObject(By.desc("Image preview · 150 × 240")),5000));
                assertEquals(1,new OfflineStore(directory("offline"),local.deviceId).current.count);
                tapNativeText("Crop…");
                tapNativeText("4:5");
                tapNativeText("Align bottom");
                assertTrue(device.wait(Until.hasObject(By.text("4:5 · 148 × 185 px · Bottom")),5000));
                capture("crop-position");
                UiObject2 previewCrop=device.wait(Until.findObject(By.res("android","button1").enabled(true)),5000);
                assertNotNull("Crop dialog positive action",previewCrop);
                assertTrue("Expected Preview", "Preview".equalsIgnoreCase(previewCrop.getText()));
                previewCrop.click();
                assertTrue(device.wait(Until.hasObject(By.desc("Image preview · 148 × 185")),5000));
                tapNativeText("Save PNG copy to library");
                waitForPage(scenario,"image copy in gallery","document.querySelectorAll('#gallery .tile-hit').length===2");
                localStore=new OfflineStore(directory("offline"),local.deviceId);
                assertEquals(2,localStore.current.count);
                assertArrayEquals(original,Files.readAllBytes(localStore.target(localStore.current.ref(id,"media")).toPath()));
                for(String copyId:localStore.current.index.keySet())if(!id.equals(copyId)){
                    Bitmap copy=BitmapFactory.decodeFile(localStore.target(localStore.current.ref(copyId,"media")).getPath());
                    assertNotNull(copy);assertEquals(148,copy.getWidth());assertEquals(185,copy.getHeight());
                    Bitmap raw=BitmapFactory.decodeByteArray(original,0,original.length);
                    assertEquals(240,raw.getWidth());assertEquals(150,raw.getHeight());
                    for(int y=0;y<185;y+=11)for(int x=0;x<148;x+=13)
                        assertEquals(raw.getPixel(y+55,148-x),copy.getPixel(x,y));
                    raw.recycle();copy.recycle();
                }

                reviewSavedPosition(scenario);
                // Use the WebView selection and apply controls, then the native review dialog.
                java.util.Map<String,JSONObject> prior=LocalTrashStore.rows(LocalLibrary.document(localStore));
                tapWebAction(scenario,"#gallery-menu-open");
                tapWebAction(scenario,"#edit-gallery");
                tapWebAction(scenario,"#selection-more");
                tapWebAction(scenario,"#select-all");
                waitForPage(scenario,"both selected","document.querySelector('#selection-count').textContent==='2 selected'");
                waitForPage(scenario,"batch label entry","document.querySelector('#people-selection')?.offsetWidth>0");
                android.util.Log.i("WingShelfViewer","Offline before label batches ms="+(SystemClock.elapsedRealtime()-offlineStart));
                for(boolean landscape:new boolean[]{false,true}){
                    try{
                        if(landscape){
                            device.setOrientationLeft();
                            waitForPage(scenario,"landscape selection","innerWidth>innerHeight && document.querySelector('#selection-count').textContent==='2 selected'");
                        }
                        long startBatch=SystemClock.elapsedRealtime();
                        tapWebAction(scenario,"#people-selection");
                        tapNativeText("Nova · Star");
                        tapNativeText("Mica");
                        tapNativeText("Review links");
                        assertTrue(device.wait(Until.hasObject(By.textStartsWith("2 new links")),5000));
                        device.waitForIdle(1000);
                        capture(landscape?"people-batch-landscape":"people-batch");
                        long reviewed=SystemClock.elapsedRealtime();
                        tapNativeText("Back to labels");
                        assertEquals(1,People.open(localStore).assigned().size());
                        tapNativeText("Review links");
                        long commitStart=SystemClock.elapsedRealtime();
                        tapNativeText("Add links");
                        assertTrue(device.wait(Until.hasObject(By.text("Added 2 links")),10000));
                        People mergedLabels=People.open(localStore);
                        assertEquals(2,mergedLabels.find("star").get(0).links.size());
                        assertEquals(2,mergedLabels.find("mica").get(0).links.size());
                        assertEquals(1,mergedLabels.rules().size());
                        long undoStart=SystemClock.elapsedRealtime();
                        tapNativeText("Undo last change");
                        assertTrue(device.wait(Until.hasObject(By.text("Assignment undone")),10000));
                        assertEquals(java.util.Collections.singleton(id+":"+localStore.current.ref(id,"media").revision),
                            People.open(localStore).assigned());
                        assertEquals(1,People.open(localStore).rules().size());
                        android.util.Log.i("WingShelfViewer","Label UI landscape="+landscape+" reviewMs="+(reviewed-startBatch)+
                            " retryMs="+(commitStart-reviewed)+" applyMs="+(undoStart-commitStart)+" undoMs="+(SystemClock.elapsedRealtime()-undoStart));
                        device.wait(Until.findObject(By.res("android","button2").enabled(true)),5000).click();
                        assertTrue(device.wait(Until.gone(By.text("Assignment undone")),5000));
                    }finally{
                        if(landscape)device.setOrientationNatural();
                    }
                }
                waitForPage(scenario,"return to portrait selection","innerWidth<innerHeight && document.querySelector('#selection-count').textContent==='2 selected'");
                android.util.Log.i("WingShelfViewer","Offline after label batches ms="+(SystemClock.elapsedRealtime()-offlineStart));
                String beforeNotes=new OfflineStore(directory("offline"),local.deviceId).current.file.getName();
                for(int pass=0;pass<2;pass++){
                    tapWebAction(scenario,"#bulk-metadata-open");
                    waitForPage(scenario,"append note preview","(()=>{const set=(id,v,e)=>{const el=document.getElementById(id);el.value=v;el.dispatchEvent(new Event(e))};"+
                        "if(!document.querySelector('#bulk-metadata-dialog').open)return false;document.querySelector('#bulk-choose-annotation').click();"+
                        "set('bulk-text-mode','append','change');set('bulk-annotation','Field study','input');return true})()");
                    waitForPage(scenario,"two reviewed notes","(()=>{const review=document.querySelector('#bulk-metadata-review');"+
                        "review.scrollIntoView({block:'center'});return review.textContent.includes('2 of 2')&&!document.querySelector('#bulk-metadata-apply').hidden})()");
                    if(pass==0){
                        waitForWebFrame(scenario,"note review ready");
                        capture("note-review");
                        tapWebAction(scenario,"#bulk-metadata-close");
                        waitForPage(scenario,"cancel notes","!document.querySelector('#bulk-metadata-dialog').open");
                        assertEquals(beforeNotes,new OfflineStore(directory("offline"),local.deviceId).current.file.getName());
                    }
                }
                tapWebAction(scenario,"#bulk-metadata-apply");
                waitForPage(scenario,"notes saved","!document.querySelector('#bulk-metadata-dialog').open&&!document.querySelector('#undo-batch').hidden");
                localStore=new OfflineStore(directory("offline"),local.deviceId);
                for(String key:prior.keySet()){
                    String priorNote=prior.get(key).getString("annotation");
                    assertEquals(priorNote.isEmpty()?"Field study":priorNote+"\nField study",localStore.row(key).getString("annotation"));
                    assertEquals(prior.get(key).getJSONArray("tags").toString(),localStore.row(key).getJSONArray("tags").toString());
                }
                tapWebAction(scenario,"#selection-done");
                tapWebAction(scenario,"#gallery-menu-open");
                tapWebAction(scenario,"#undo-batch");
                confirmNativeDialog("Undo last batch?");
                waitForPage(scenario,"notes restored","document.querySelector('#undo-batch').hidden&&!document.querySelector('#gallery-dialog').open");
                localStore=new OfflineStore(directory("offline"),local.deviceId);
                for(String key:prior.keySet())assertEquals(prior.get(key).getString("annotation"),localStore.row(key).getString("annotation"));
                tapWebAction(scenario,"#gallery-menu-open");
                tapWebAction(scenario,"#edit-gallery");
                tapWebAction(scenario,"#selection-more");
                tapWebAction(scenario,"#select-all");
                waitForPage(scenario,"restore selection","document.querySelector('#selection-count').textContent==='2 selected'");
                tapWebAction(scenario,"#bulk-metadata-open");
                tapWebAction(scenario,"#bulk-choose-rating");
                waitForPage(scenario,"review five stars","document.querySelector('#bulk-metadata-dialog').open && "+
                    "document.querySelector('#bulk-choose-rating').getAttribute('aria-pressed')==='true' && document.querySelector('#bulk-rating').value==='5'");
                tapWebAction(scenario,"#bulk-metadata-apply");
                waitForPage(scenario,"batch saved","!document.querySelector('#bulk-metadata-dialog').open&&!document.querySelector('#undo-batch').hidden");
                localStore=new OfflineStore(directory("offline"),local.deviceId);
                String reviewedVersion=localStore.current.file.getName();
                for(JSONObject item:LocalTrashStore.rows(LocalLibrary.document(localStore)).values())assertEquals(5,item.getInt("rating"));
                tapWebAction(scenario,"#selection-done");
                for(int attempt=0;attempt<2;attempt++){
                    tapWebAction(scenario,"#gallery-menu-open");
                    tapWebAction(scenario,"#undo-batch");
                    assertTrue(device.wait(Until.hasObject(By.text("Undo last batch?")),5000));
                    if(attempt==0){
                        capture("batch-undo");
                        device.pressBack();
                        assertTrue(device.wait(Until.gone(By.text("Undo last batch?")),5000));
                        assertEquals(reviewedVersion,new OfflineStore(directory("offline"),local.deviceId).current.file.getName());
                    }else{
                        UiObject2 undoButton=device.wait(Until.findObject(By.res("android","button1").enabled(true)),5000);
                        assertNotNull(undoButton);undoButton.click();
                    }
                }
                long undoDeadline=SystemClock.elapsedRealtime()+8000;
                do{
                    SystemClock.sleep(150);
                    localStore=new OfflineStore(directory("offline"),local.deviceId);
                }while(reviewedVersion.equals(localStore.current.file.getName())&&SystemClock.elapsedRealtime()<undoDeadline);
                assertFalse(reviewedVersion.equals(localStore.current.file.getName()));
                waitForPage(scenario,"receipt consumed","document.querySelector('#undo-batch').hidden&&!document.querySelector('#gallery-dialog').open");
                java.util.Map<String,JSONObject> restoredRatings=LocalTrashStore.rows(LocalLibrary.document(localStore));
                assertEquals(prior.keySet(),restoredRatings.keySet());
                for(String key:prior.keySet())assertEquals(prior.get(key).getInt("rating"),restoredRatings.get(key).getInt("rating"));
                assertArrayEquals(original,Files.readAllBytes(localStore.target(localStore.current.ref(id,"media")).toPath()));

                // Two synthetic titles differ only in the edited suffix.
                String copyKey=null;
                for(String key:prior.keySet())if(!key.equals(id))copyKey=key;
                assertNotNull(copyKey);
                String copyTitle=prior.get(copyKey).getString("name");
                String originalTitle=prior.get(id).getString("name");
                assertTrue(copyTitle.endsWith(" - edited"));
                tapWebAction(scenario,"#gallery-menu-open");
                tapWebAction(scenario,"#edit-gallery");
                tapWebAction(scenario,"#selection-more");
                tapWebAction(scenario,"#select-all");
                waitForPage(scenario,"select the pair","document.querySelector('#selection-count').textContent==='2 selected'");
                String beforePicking=localStore.current.file.getName();
                waitForPage(scenario,"no generic comparison action","document.querySelector('#shortlist-open').hidden");
                tapWebAction(scenario,"#open-sidebar");
                tapWebAction(scenario,"#open-organization");
                waitForPage(scenario,"manual duplicate review","!document.querySelector('#compare-selection').hidden&&document.querySelector('#insights-dialog').open");
                tapWebAction(scenario,"#compare-selection");
                waitForPage(scenario,"two bounded posters","document.querySelector('#shortlist').open&&document.querySelectorAll('#shortlist img').length===2&&Array.from(document.querySelectorAll('#shortlist img')).every(i=>i.complete&&i.naturalWidth>0)");
                tapWebAction(scenario,"#shortlist-pick-right");
                waitForPage(scenario,"one marked candidate","document.querySelector('#shortlist-pick-right').getAttribute('aria-pressed')==='true'&&!document.querySelector('#shortlist-apply').disabled");
                capture("shortlist");
                tapWebAction(scenario,"#shortlist-apply");
                waitForPage(scenario,"one selected","!document.querySelector('#shortlist').open&&document.querySelector('#selection-count').textContent==='1 selected'");
                tapWebAction(scenario,"#shortlist-undo");
                waitForPage(scenario,"pair restored","document.querySelector('#selection-count').textContent==='2 selected'&&document.querySelector('#shortlist-undo').hidden");
                assertEquals(beforePicking,new OfflineStore(directory("offline"),local.deviceId).current.file.getName());
                tapWebAction(scenario,"#bulk-metadata-open");
                waitForPage(scenario,"configure replacement","(()=>{const set=(id,v,e)=>{const el=document.getElementById(id);el.value=v;el.dispatchEvent(new Event(e))};"+
                    "if(!document.querySelector('#bulk-metadata-dialog').open)return false;document.querySelector('#bulk-choose-name').click();"+
                    "set('rename-mode','replace','change');set('rename-find',' - edited','input');return true})()");
                waitForPage(scenario,"protect unchanged title","document.querySelector('#bulk-metadata-apply').hidden&&document.querySelector('#bulk-metadata-review').textContent.includes('already in use')");
                waitForPage(scenario,"review replacement","(()=>{const el=document.querySelector('#rename-replacement');el.value=' - print';el.dispatchEvent(new Event('input'));"+
                    "document.querySelector('#bulk-metadata-review').scrollIntoView({block:'center'});return document.querySelector('#bulk-metadata-review').textContent.includes('1 of 2')})()");
                waitForWebFrame(scenario,"rename preview");
                capture("rename-review");
                tapWebAction(scenario,"#bulk-metadata-apply");
                waitForPage(scenario,"rename complete","!document.querySelector('#bulk-metadata-dialog').open&&!document.querySelector('#undo-batch').hidden");
                localStore=new OfflineStore(directory("offline"),local.deviceId);
                assertEquals(copyTitle.replace(" - edited"," - print"),localStore.row(copyKey).getString("name"));
                assertEquals(originalTitle,localStore.row(id).getString("name"));
                String renameVersion=localStore.current.file.getName();
                tapWebAction(scenario,"#selection-done");
                tapWebAction(scenario,"#gallery-menu-open");
                tapWebAction(scenario,"#undo-batch");
                assertTrue(device.wait(Until.hasObject(By.text("Undo last batch?")),5000));
                UiObject2 restoreTitles=device.wait(Until.findObject(By.res("android","button1").enabled(true)),5000);
                assertNotNull(restoreTitles);restoreTitles.click();
                long restoreDeadline=SystemClock.elapsedRealtime()+8000;
                do{
                    SystemClock.sleep(150);
                    localStore=new OfflineStore(directory("offline"),local.deviceId);
                }while(renameVersion.equals(localStore.current.file.getName())&&SystemClock.elapsedRealtime()<restoreDeadline);
                assertEquals(copyTitle,localStore.row(copyKey).getString("name"));
                assertEquals(originalTitle,localStore.row(id).getString("name"));
                assertArrayEquals(original,Files.readAllBytes(localStore.target(localStore.current.ref(id,"media")).toPath()));

                // Re-import the same bytes via the standalone library writer.
                // Recreate before opening to avoid a stale WebView or snapshot.
                OfflineStore.Ref clip=old.current.ref("CLIP","media");
                assertTrue(old.complete(clip));
                String clipId;
                try(InputStream video=Files.newInputStream(old.target(clip).toPath())){
                    clipId=LocalLibrary.add(localStore,video,"Synthetic clip.mp4","video/mp4",null,clip.size).getString("id");
                }
                java.io.ByteArrayOutputStream gifBytes=new java.io.ByteArrayOutputStream();
                VideoGif synthetic=new VideoGif(gifBytes,64,48);
                int[] solid=new int[64*48];
                java.util.Arrays.fill(solid,0xffff0000);synthetic.frame(solid,11);
                java.util.Arrays.fill(solid,0xff0000ff);synthetic.frame(solid,29);synthetic.finish();
                // Offset the red patch. Frame two must keep the right-hand red strip.
                byte[] animationBytes=gifBytes.toByteArray();
                animationBytes[6]=96;
                animationBytes[new GifFrames(animationBytes).frames.get(0).start+1]=32;
                String gifId=LocalLibrary.add(localStore,new java.io.ByteArrayInputStream(animationBytes),
                        "Two colors.gif","image/gif",null,gifBytes.size()).getString("id");
                String longer=variableClip(localStore,old.target(clip));
                String referenceId=stripedStudy(localStore,180,false,false);
                String similarId=stripedStudy(localStore,90,false,true);
                String controlId=stripedStudy(localStore,90,true,false);
                // Model migrated offlineFiles with a stored poster and a thumb fallback.
                // Tiny fixtures can share the same immutable bytes as their originals.
                JSONObject studies=localStore.document();
                JSONArray entries=studies.getJSONArray("items");
                for(int i=0;i<entries.length();i++){
                    JSONObject row=entries.getJSONObject(i);
                    String studyId=row.getString("id");
                    if(similarId.equals(studyId)||controlId.equals(studyId)){
                        JSONObject files=row.getJSONObject("offlineFiles");
                        files.put(similarId.equals(studyId)?"poster":"thumb",files.getJSONObject("media"));
                    }
                }
                LocalLibrary.save(localStore,studies);
                assertNotNull(localStore.current.ref(similarId,"poster"));
                assertNotNull(localStore.current.ref(controlId,"thumb"));
                String scanVersion=localStore.current.file.getName();
                scenario.recreate();
                waitForLibrary(scenario,local,false);
                tapNativeText("Open library");
                waitForPage(scenario,"GIF search fixture","document.querySelector(\"#gallery [data-item-id='"+gifId+"'] .tile-hit\")?.offsetWidth>0");
                reviewSelectedFeed(scenario,local,referenceId,gifId,clipId);
                String firstVideo="#gallery [data-item-id='"+clipId+"'] .tile-hit";
                String secondVideo="#gallery [data-item-id='"+longer+"'] .tile-hit";
                waitForPage(scenario,"video comparison fixtures","document.querySelector("+JSONObject.quote(firstVideo)+")&&!!document.querySelector("+JSONObject.quote(secondVideo)+")");
                waitForPage(scenario,"select two clips","(()=>{const click=s=>document.querySelector(s).click();"+
                        "click('#edit-gallery');click('#selection-more');click("+JSONObject.quote(firstVideo)+");click("+JSONObject.quote(secondVideo)+");return true})()");
                waitForPage(scenario,"no generic comparison action","document.querySelector('#shortlist-open').hidden");
                tapWebAction(scenario,"#open-sidebar");
                tapWebAction(scenario,"#open-organization");
                waitForPage(scenario,"manual duplicate review","!document.querySelector('#compare-selection').hidden&&document.querySelector('#insights-dialog').open");
                tapWebAction(scenario,"#compare-selection");
                waitForPage(scenario,"two local video frames","document.querySelectorAll('#shortlist img').length===2&&Array.from(document.querySelectorAll('#shortlist img')).every(i=>i.src.includes('/__eagle_mobile/frame/')&&i.complete&&i.naturalWidth>0)");
                device.pressBack();
                waitForPage(scenario,"discard video picks","!document.querySelector('#shortlist').open&&document.querySelector('#selection-count').textContent==='2 selected'");
                tapWebAction(scenario,"#selection-done");
                waitForPage(scenario,"read generated and stored preview headers","(()=>{"+
                        "if(!window.previewTypes)window.previewTypes=Promise.all(['"+referenceId+"','"+similarId+"','"+controlId+"'].map(async id=>{"+
                        "const response=await fetch('/api/poster/'+id,{credentials:'omit',mode:'same-origin',cache:'no-store',redirect:'error'});"+
                        "const type=response.headers.get('x-wingshelf-preview-type'),size=Number(response.headers.get('x-wingshelf-preview-bytes'));"+
                        "const blob=await response.blob();return response.ok&&['image/jpeg','image/png'].includes(type)&&size>0&&size===blob.size"+
                        "})).then(results=>window.previewReady=results.every(Boolean));return window.previewReady===true})()");
                String referenceTile="#gallery [data-item-id='"+referenceId+"'] .tile-hit";
                waitForPage(scenario,"choose visual reference","(()=>{const click=s=>document.querySelector(s).click();"+
                        "click('#edit-gallery');click('#selection-more');click("+JSONObject.quote(referenceTile)+");return true})()");
                tapWebAction(scenario,"#shortlist-open");
                waitForPage(scenario,"one visual candidate","document.querySelector('#shortlist').open&&"+
                        "!document.querySelector('#reference-review').hidden&&document.querySelector('#reference-review').textContent.includes('(2)')");
                tapWebAction(scenario,"#reference-review");
                waitForPage(scenario,"reference and resized copy","document.querySelector('#shortlist-left img')?.src.endsWith('/"+referenceId+"')&&"+
                        "document.querySelector('#shortlist-right img')?.src.endsWith('/"+similarId+"')&&"+
                        "Array.from(document.querySelectorAll('#shortlist img')).every(i=>i.naturalWidth>0)");
                waitForWebFrame(scenario,"visual comparison");
                capture("reference-match");
                tapWebAction(scenario,"#shortlist-pick-right");
                tapWebAction(scenario,"#shortlist-apply");
                waitForPage(scenario,"view picked result","document.querySelectorAll('#gallery .tile-hit').length===1&&"+
                        "document.querySelector('#gallery [data-item-id]')?.dataset.itemId==='"+similarId+"'");
                device.pressBack();
                waitForPage(scenario,"restore reference selection","document.querySelector("+JSONObject.quote(referenceTile)+")?.getAttribute('aria-pressed')==='true'");
                tapWebAction(scenario,"#selection-done");
                assertEquals(scanVersion,new OfflineStore(directory("offline"),local.deviceId).current.file.getName());
                reviewImageSearch(scenario,gifId,true);
                assertArrayEquals(animationBytes,Files.readAllBytes(localStore.target(localStore.current.ref(gifId,"media")).toPath()));
                directVideo(scenario,clipId,"local import");
                tapWebAction(scenario,"#zoom");
                awaitVideoScale(scenario,2.2f);
                waitForPage(scenario,"video transport remains available while zoomed",
                    "document.querySelector('#viewer.zoom-active #media .native-video-seek')?.disabled===false");
                tapWebAction(scenario,"#zoom");
                awaitVideoScale(scenario,1f);
                tapWebAction(scenario,"#original-file");
                tapNativeText("Verify original bytes");
                assertTrue("The managed clip did not match its saved digest",
                    device.wait(Until.hasObject(By.text("Original bytes match the saved copy.")),15000));
                UiObject2 done=device.wait(Until.findObject(By.res("android","button2").enabled(true)),5000);
                assertNotNull(done);done.click();
                assertTrue(device.wait(Until.gone(By.text("Verify original bytes")),5000));
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                device.pressBack();
                waitForPage(scenario,"leave local video","!document.querySelector('#detail').open");
                assertArrayEquals(Files.readAllBytes(old.target(clip).toPath()),
                    Files.readAllBytes(localStore.target(localStore.current.ref(clipId,"media")).toPath()));

                String timingTile="#gallery [data-item-id='"+longer+"'] .tile-hit";
                waitForPage(scenario,"variable clip available","document.querySelector("+JSONObject.quote(timingTile)+")?.offsetWidth>0");
                tapWebAction(scenario,timingTile);
                waitForPage(scenario,"variable clip tools","document.querySelector('#media-tools')?.offsetWidth>0");
                tapWebAction(scenario,"#media-tools");
                assertTrue(device.wait(Until.hasObject(By.desc("Selected video frame")),30000));
                assertTrue(device.wait(Until.hasObject(By.desc("Seek to 0.000 s")),30000));
                tapNativeText("Timing & markers");
                tapNativeText("Fine timing");
                assertTrue(device.wait(Until.hasObject(By.text("Fine timing · 0.000–2.000 s")),5000));
                UiObject2 last=device.wait(Until.findObject(By.desc(java.util.regex.Pattern.compile("Seek to [56][.][0-9]{3} s")).enabled(true)),15000);
                assertNotNull(last);last.click();
                assertTrue(device.wait(Until.hasObject(By.textStartsWith("Fine timing · 3.")),5000)
                        ||device.hasObject(By.textStartsWith("Fine timing · 4.")));
                capture("long-window");
                device.pressBack();
                assertTrue(device.wait(Until.gone(By.textStartsWith("Fine timing · ")),5000));
                device.pressBack();
                waitForPage(scenario,"leave long clip","!document.querySelector('#detail').open");
                // Same local clip, narrow range. Dropping a rendered preview must not import it.
                OfflineStore gifBefore=new OfflineStore(directory("offline"),local.deviceId);
                byte[] sourceVideo=Files.readAllBytes(gifBefore.target(gifBefore.current.ref(longer,"media")).toPath());
                tapWebAction(scenario,timingTile);
                waitForPage(scenario,"GIF from local clip","document.querySelector('#media-tools')?.offsetWidth>0");
                tapWebAction(scenario,"#media-tools");
                assertTrue(device.wait(Until.hasObject(By.desc("Selected video frame")),30000));
                tapNativeText("Range…");
                device.wait(Until.findObject(By.desc("Start in seconds")),5000).setText("0.2");
                device.findObject(By.desc("End in seconds (exclusive)")).setText("0.8");
                device.findObject(By.res("android","button1")).click();
                assertTrue(device.wait(Until.hasObject(By.textStartsWith("0.200 – 0.800 s")),5000));
                // Dispatch both native actions on one UI turn so a fast render cannot race Stop.
                // The retries, discard and final save below are real UiAutomator taps.
                scenario.onActivity(a->{
                    for(String action:new String[]{"Create GIF preview","Stop rendering"}){
                        java.util.ArrayList<View> views=new java.util.ArrayList<>();
                        for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())
                            root.findViewsWithText(views,action,View.FIND_VIEWS_WITH_TEXT);
                        views.removeIf(v->!(v instanceof android.widget.Button)||!v.isEnabled()
                            ||!action.contentEquals(((android.widget.Button)v).getText()));
                        assertEquals(action,1,views.size());
                        assertTrue(views.get(0).performClick());
                    }
                });
                assertTrue(device.wait(Until.hasObject(By.text("Rendering stopped. Nothing saved.")),15000));
                assertEquals(gifBefore.current.file.getName(),new OfflineStore(directory("offline"),local.deviceId).current.file.getName());
                tapNativeText("Retry GIF preview");
                for(int attempt=0;attempt<2;attempt++){
                    assertTrue(device.wait(Until.hasObject(By.textStartsWith("GIF ready · Not saved")),30000));
                    assertTrue(device.hasObject(By.desc("GIF preview. Tap to replay.")));
                    assertTrue(device.hasObject(By.text("Save & open GIF").enabled(true)));
                    if(attempt==0){
                        tapNativeText("Discard GIF preview");
                        assertTrue(device.wait(Until.hasObject(By.text("Retry GIF preview").enabled(true)),5000));
                        assertEquals(gifBefore.current.file.getName(),new OfflineStore(directory("offline"),local.deviceId).current.file.getName());
                        File[] abandoned=new File(app.getCacheDir(),"media-tools").listFiles((dir,name)->name.endsWith(".gif"));
                        assertNotNull(abandoned);assertEquals(0,abandoned.length);
                        tapNativeText("Retry GIF preview");
                    }
                }
                capture("gif-ready");
                tapNativeText("Save & open GIF");
                assertTrue(device.wait(Until.gone(By.text("Save & open GIF")),15000));
                OfflineStore gifAfter=new OfflineStore(directory("offline"),local.deviceId);
                java.util.Set<String> addedGif=new java.util.HashSet<>(gifAfter.current.index.keySet());
                addedGif.removeAll(gifBefore.current.index.keySet());
                assertEquals(gifBefore.current.count+1,gifAfter.current.count);assertEquals(1,addedGif.size());
                String newGif=addedGif.iterator().next();
                File savedGif=gifAfter.target(gifAfter.current.ref(newGif,"media"));
                assertEquals(6,new GifFrames(Files.readAllBytes(savedGif.toPath())).frames.size());
                assertTrue(android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(savedGif))
                    instanceof android.graphics.drawable.AnimatedImageDrawable);
                assertArrayEquals(sourceVideo,Files.readAllBytes(gifAfter.target(gifAfter.current.ref(longer,"media")).toPath()));
                waitForPage(scenario,"opened exact saved GIF","document.querySelector('#detail').open && document.querySelector('#media')?.dataset.itemId==="+JSONObject.quote(newGif));
                // A late gallery refresh must not replace the saved detail.
                waitForWebFrame(scenario,"saved GIF detail settled");
                waitForPage(scenario,"saved GIF remains open after startup","!location.hash && document.querySelector('#detail').open && document.querySelector('#media')?.dataset.itemId==="+JSONObject.quote(newGif));
                capture("gif-saved");
                device.pressBack();
                waitForPage(scenario,"leave saved GIF","!document.querySelector('#detail').open");
                reviewMp4(scenario,local,longer,sourceVideo);
                // Continue in a fresh process on the same disposable library. Only
                // synthetic test bytes and a one-way binding stay in app-private cache.
                File state=new File(app.getCacheDir(),"standalone.state");
                assertTrue(state.createNewFile());
                try(java.io.DataOutputStream out=new java.io.DataOutputStream(new java.io.FileOutputStream(state))){
                    out.writeUTF(local.deviceId);
                    out.writeInt(new OfflineStore(directory("offline"),local.deviceId).current.count);
                    out.writeUTF(previous.deviceId);
                    out.writeUTF(testPairBinding(previous));
                    out.writeInt(edits);
                    out.writeUTF(mountain);
                    out.writeUTF(id);
                    out.writeInt(old.current.count);
                    out.writeInt(backup.length);
                    out.write(backup);
                    out.writeUTF(fixtureDigest(backup));
                }
                checkpoint("local-saved");
                android.util.Log.i("TestRunner","Closing completed WingShelf scenario");
            } catch (Exception | AssertionError failure) {
                try { capture("failed"); } catch (Exception | AssertionError secondary) { failure.addSuppressed(secondary); }
                throw failure;
            }
        }
    }

    private static String fixtureDigest(byte[] bytes)throws Exception{
        java.security.MessageDigest md=java.security.MessageDigest.getInstance("SHA-256");
        md.update(bytes);
        return ImportQueue.digest(md);
    }
    private static String testPairBinding(Connection c)throws Exception{
        return fixtureDigest(new org.json.JSONArray().put(c.deviceId).put(c.serverId).put(c.base)
            .put(c.token).toString().getBytes(StandardCharsets.UTF_8));
    }

    @Test public void captureRestoreOffline()throws Exception{
        measureStart=SystemClock.elapsedRealtime();
        File state=new File(app.getCacheDir(),"standalone.state");
        Connection.Store registry=new Connection.Store(app);
        Connection local=registry.load();
        assertTrue(local!=null && local.local());
        Connection previous;
        int edits;
        String mountain,id;
        byte[] backup;
        OfflineStore old;
        try(java.io.DataInputStream in=new java.io.DataInputStream(new java.io.FileInputStream(state))){
            assertEquals(in.readUTF(),local.deviceId);
            OfflineStore saved=new OfflineStore(directory("offline"),local.deviceId);
            assertEquals(in.readInt(),saved.current.count);
            String peerId=in.readUTF();
            previous=registry.list().stream().filter(c->!c.local()&&peerId.equals(c.deviceId)).findFirst().get();
            assertEquals(in.readUTF(),testPairBinding(previous));
            edits=in.readInt();
            mountain=in.readUTF();
            id=in.readUTF();
            assertTrue(saved.current.index.containsKey(id));
            old=new OfflineStore(directory("offline"),previous.deviceId);
            assertEquals(in.readInt(),old.current.count);
            int n=in.readInt();
            assertTrue(n>0 && n<state.length());
            backup=new byte[n];
            in.readFully(backup);
            assertEquals(in.readUTF(),fixtureDigest(backup));
            assertEquals(-1,in.read());
        }
        assertTrue(state.delete());
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            try{
                waitForLibrary(scenario,local,false);
                retryVideoCapture(scenario,local);
                checkpoint("retry-saved");
                capturePhase=true;
                try {
                    webVideoReview(scenario,local);
                    checkpoint("hls-saved");
                    splitVideoReview(scenario,local);
                    checkpoint("split-saved");
                } finally { capturePhase=false; }

                androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withContentDescription("App menu"))
                    .check(androidx.test.espresso.assertion.ViewAssertions.matches(androidx.test.espresso.matcher.ViewMatchers.isDisplayed()))
                    .perform(androidx.test.espresso.action.ViewActions.click());
                checkpoint("backup-menu");
                assertTrue(device.wait(Until.hasObject(By.text("Library & backup")),5000));
                tapNativeText("Library & backup");
                checkpoint("backup-selected");
                assertTrue(device.wait(Until.hasObject(By.text("Open library")),10000));
                checkpoint("backup-open");
                device.pressBack();
                checkpoint("backup-back");
                waitForGalleryReturn(scenario,"Back from Library & backup restores local gallery",
                    "location.hostname.endsWith('.eagle.invalid') && document.querySelectorAll('#gallery .tile-hit').length>0");
                    checkpoint("backup-gallery");
                UiObject2 switcher=device.wait(Until.findObject(By.desc("Manage libraries")),10000);
                assertNotNull(switcher);
                switcher.click();
                checkpoint("backup-switcher");
                assertTrue(device.wait(Until.hasObject(By.text("Switch library")),10000));
                UiObject2 manageEntry=device.wait(Until.findObject(By.desc("Manage Field notes")),10000);
                assertNotNull(manageEntry);manageEntry.click();
                checkpoint("backup-manage");
                assertTrue(device.wait(Until.hasObject(By.text("Rename on this device")),5000));
                tapNativeText("Library & backup");
                assertTrue(device.wait(Until.hasObject(By.text("Open library")),10000));
                device.pressBack();
                assertTrue(device.wait(Until.hasObject(By.text("Switch library")),10000));
                assertEquals(local.deviceId,registry.load().deviceId);
                device.pressBack();
                waitForGalleryReturn(scenario,"Back from library picker restores local gallery",
                    "location.hostname.endsWith('.eagle.invalid') && document.querySelectorAll('#gallery .tile-hit').length>0");
                switcher=device.wait(Until.findObject(By.desc("Manage libraries")),10000);
                assertNotNull(switcher);
                switcher.click();
                String description="Switch to Eagle connection: "+previous.displayName();
                if (!device.wait(Until.hasObject(By.desc(description)),3000))
                    new androidx.test.uiautomator.UiScrollable(new androidx.test.uiautomator.UiSelector().scrollable(true))
                        .scrollIntoView(new androidx.test.uiautomator.UiSelector().description(description));
                UiObject2 target=device.wait(Until.findObject(By.desc(description).enabled(true)),10000);
                assertNotNull(target);
                target.click();
                waitForLibrary(scenario,previous,false);
                assertTrue(previous.samePairing(registry.load()));
                assertEquals(edits,new EditJournal(directory("edits"),previous.deviceId).count());
                OfflineStore restored=new OfflineStore(directory("offline"),previous.deviceId);
                assertEquals(mountain,restored.current.ref("MOUNTAIN","media").revision);
                assertFalse(restored.current.index.containsKey(id));
                waitForPage(scenario,"paired viewer ready","typeof window.eagleMobileHome==='function'" +
                    " && document.querySelector('#gallery .tile-hit img')?.naturalWidth>0");
                UiObject2 home=device.wait(Until.findObject(By.desc("All media")),10000);
                assertNotNull(home);
                home.click();
                waitForPage(scenario,"paired gallery after switching back",
                    "document.querySelector('#gallery [data-item-id=MOUNTAIN] .tile-hit img')?.naturalWidth>0" +
                    " && document.querySelectorAll('#gallery .tile-hit').length===" + old.current.count);
                android.util.Log.i("TestRunner","Closing completed WingShelf scenario");
            } catch (Exception | AssertionError failure) {
                try { capture("failed"); } catch (Exception | AssertionError secondary) { failure.addSuppressed(secondary); }
                throw failure;
            }
        }
        // Launch fresh activities with no existing MainActivity. No browser or external network.
        String pageUrl="https://gallery.example/post";
        for(Intent start:new Intent[]{
            new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,pageUrl),
            new Intent(Intent.ACTION_VIEW,Uri.parse("wingshelf://capture?source=https%3A%2F%2Fgallery.example%2Fpost&url=https%3A%2F%2Fgallery.example%2Fclip&title=Clip"))
                .addCategory(Intent.CATEGORY_BROWSABLE)
        }){
            start.setPackage(app.getPackageName());
            assertEquals(MainActivity.class.getName(),start.resolveActivity(app.getPackageManager()).getClassName());
            start.setClass(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK);
            try(ActivityScenario<MainActivity> fresh=ActivityScenario.launch(start)){
                assertTrue(device.wait(Until.hasObject(By.text("Collect in library")),15000));
                assertTrue(device.hasObject(By.textStartsWith("Field notes  ·  ")));
                device.wait(Until.findObject(By.res("android","button2").enabled(true)),5000).click();
                assertTrue(device.wait(Until.gone(By.text("Collect in library")),10000));
                assertTrue(previous.samePairing(registry.load()));
            }
        }
        try(ActivityScenario<MainActivity> last=ActivityScenario.launch(MainActivity.class)){
            waitForLibrary(last,previous,false);
            tapNativeText("Manage libraries  ›");
            labelBackupFlow(backup,registry);
        }finally{
            registry.select(previous.deviceId);
            assertTrue(previous.samePairing(registry.load()));
        }
        richCopies(registry,previous);
        checkpoint("complete");
    }

    @Test public void insightsConnected() throws Exception { reviewInsights(true); }
    @Test public void insightsOffline() throws Exception { reviewInsights(false); }

    private void reviewInsights(boolean live) throws Exception {
        Connection owner = new Connection.Store(app).load();
        assertNotNull(owner);
        ImportQueue queue = new ImportQueue(directory("imports"), owner);
        if (live) {
            assertTrue(queue.list().isEmpty());
            byte[] image = upgradeGif();
            ImportQueue.Entry draft = queue.stage(new java.io.ByteArrayInputStream(image), "Glimmer.gif",
                "image/gif", image.length, "", null, new SyncClient.Cancel(), null);
            queue.save(draft, "Evening light", "NATURE", "Nature", "", "", "", true);
            assertEquals(1, ImportClient.sendConfirmed(owner, queue, new SyncClient.Cancel(), null));
        }
        assertEquals(1, queue.list().size());
        ImportQueue.Entry receipt = queue.list().get(0);
        assertEquals(ImportQueue.IMPORTED, receipt.state);
        EditJournal journal = new EditJournal(directory("edits"), owner.deviceId);
        int pending = journal.count();
        int expected = live ? 6 : 5;
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            try {
                waitForConnection(live);
                waitForLibrary(scenario, owner, live);
                tapNativeText("Open library");
                String gallery = "document.querySelectorAll('#gallery .tile-hit').length===" + expected;
                waitForPage(scenario, "catalog before insights", gallery);
                String state = "JSON.stringify([Array.from(document.querySelectorAll('#gallery [data-item-id]')," +
                    "e=>e.dataset.itemId),document.querySelector('#heading').textContent,document.querySelector('#search').value])";
                waitForPage(scenario, "record gallery order", "(window.__labInitialGallery=" + state + ",true)");
                onWebView().withElement(findElement(Locator.CSS_SELECTOR, "#open-sidebar")).perform(webClick());
                waitForPage(scenario, "insights navigation", "document.querySelector('#open-insights')?.offsetWidth>0");
                tapWebAction(scenario, "#open-insights");
                String ready = "document.querySelector('#insights-dialog').open && document.querySelector('#insights-dialog').dataset.state==='ready'";
                waitForPage(scenario, "insights scope", ready + " && document.querySelector('#insights-total').textContent.trim()==='" + expected +
                    "' && document.querySelector('#insights-scope').textContent.includes('" +
                    (live ? "Authorized live catalog" : "Downloaded offline subset") + "')" +
                    " && document.querySelector('#insights-library').textContent.includes(" + JSONObject.quote(owner.displayName()) + ")" +
                    " && document.querySelector('#insights-types [data-key=image] [data-count]')?.textContent.trim()==='3'");
                waitForWebFrame(scenario, "insights overview");
                capture(live ? "insights-live" : "insights-offline");
                waitForPage(scenario, "scoped history", "document.querySelector('#insights-imports').textContent.trim()==='1' && " +
                    "document.querySelector('#insights-history').textContent.includes('Evening light')");
                if (live) {
                    waitForPage(scenario, "reveal history",
                        "(document.querySelector('#insights-history').scrollIntoView({block:'center',behavior:'instant'}),true)");
                    waitForPage(scenario, "history entry visible",
                        "(()=>{const r=document.querySelector('#insights-history article').getBoundingClientRect();" +
                        "return r.top>0 && r.bottom<innerHeight && r.height>0})()");
                    waitForWebFrame(scenario, "receipt in view");
                    capture("insights-history");
                    tapWebAction(scenario, "#insights-storage");
                    assertTrue(device.wait(Until.hasObject(By.text("Storage overview")), 10000));
                    assertTrue(device.wait(Until.hasObject(By.text("Offline media")), 10000));
                    capture("insights-storage");
                    device.pressBack();
                    waitForPage(scenario, "return to insights", ready);
                    tapWebAction(scenario,"#insights-close");
                    tapWebAction(scenario,"#open-sidebar");
                    tapWebAction(scenario,"#open-organization");
                    waitForPage(scenario,"organization actions",ready+" && !document.querySelector('#insights-review').hidden");
                    tapWebAction(scenario, "#insights-suggestions [data-key=untagged]");
                    waitForPage(scenario, "one untagged import", "document.querySelectorAll('#gallery .tile-hit').length===1 && " +
                        "document.querySelector('#gallery [data-item-id]')?.dataset.itemId===" + JSONObject.quote(receipt.itemId));
                } else {
                    tapWebAction(scenario, "#insights-types [data-key=image]");
                    waitForPage(scenario, "downloaded stills", "document.querySelectorAll('#gallery .tile-hit').length===3 && " +
                        "['MOUNTAIN','COAST','FOREST'].every(id=>document.querySelector('#gallery [data-item-id='+id+']'))");
                }
                if (live) {
                    waitForWebFrame(scenario, "untagged preview");
                    capture("insights-untagged");
                } else {
                    waitForPage(scenario, "downloaded previews rendered",
                        "['MOUNTAIN','COAST','FOREST'].every(id=>document.querySelector('#gallery [data-item-id='+id+'] img')?.naturalWidth>0)");
                    captureMedia("insights-stills", FixtureView.GALLERY);
                }
                device.pressBack();
                waitForPage(scenario, "original gallery after insights", gallery +
                    " && !document.querySelector('#insights-dialog').open && window.__labInitialGallery===" + state);
                android.util.Log.i("TestRunner", "Closing completed WingShelf scenario");
            } catch (Exception | AssertionError failure) {
                try { capture("failed"); } catch (Exception | AssertionError secondary) { failure.addSuppressed(secondary); }
                throw failure;
            }
        }
        assertEquals(1, queue.list().size());
        assertEquals(receipt.revision, queue.get(receipt.id).revision);
        assertEquals(pending, new EditJournal(directory("edits"), owner.deviceId).count());
        if (live) retained();
    }

    @Test public void inspectorConnected() throws Exception { inspectFile(true); }
    @Test public void inspectorOffline() throws Exception { inspectFile(false); }

    private void inspectFile(boolean live) throws Exception {
        Connection owner = new Connection.Store(app).load();
        assertNotNull(owner);
        EditJournal journal = new EditJournal(directory("edits"), owner.deviceId);
        if (!live) journal.stage("MOUNTAIN", new JSONObject().put("rating", 2), new JSONObject().put("rating", 5));
        retained();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class);
             ImportLab lab = new ImportLab(scenario, owner, live)) {
            try {
                waitForConnection(live);
                waitForLibrary(scenario, owner, live);
                tapNativeText("Open library");
                String tile = "#gallery [data-item-id=MOUNTAIN] .tile-hit";
                waitForPage(scenario, "inspector gallery", "document.querySelector('" + tile + " img')?.naturalWidth>0");
                onWebView().withElement(findElement(Locator.CSS_SELECTOR, tile)).perform(webClick());
                waitForPage(scenario, "inspector detail", "document.querySelector('#detail').open && " +
                    "document.querySelector('#media[data-item-id=MOUNTAIN] img[data-original=true]')?.naturalWidth>0");
                tapWebAction(scenario, "#metadata-toggle");
                waitForPage(scenario, "on-device XMP", "document.querySelector('#metadata-fields')?.innerText.includes('Summit at dusk') && " +
                    "document.querySelector('#metadata-fields').innerText.includes('XMP')");
                tapWebAction(scenario, "[data-metadata-use=name]");
                waitForPage(scenario, "field preview", "!document.querySelector('#metadata-preview').hidden");
                capture(live ? "inspector-live" : "inspector-offline");
                tapWebAction(scenario, "#metadata-cancel");
                waitForPage(scenario, "metadata cancellation", "document.querySelector('#metadata-preview').hidden");
                assertFalse(new EditJournal(directory("edits"), owner.deviceId).entry("MOUNTAIN")
                    .getJSONObject("patch").has("name"));
                retained();
                if (!live) {
                    tapWebAction(scenario, "[data-metadata-use=name]");
                    tapWebAction(scenario, "#metadata-apply");
                    long end = SystemClock.elapsedRealtime() + 12000;
                    JSONObject patch;
                    do {
                        patch = new EditJournal(directory("edits"), owner.deviceId).entry("MOUNTAIN").getJSONObject("patch");
                        if (patch.has("name")) break;
                        SystemClock.sleep(120);
                    } while (SystemClock.elapsedRealtime() < end);
                    assertEquals("Summit at dusk", patch.getString("name"));
                    assertEquals(5, patch.getInt("rating"));
                    assertEquals(2, patch.length());
                } else {
                    device.pressBack();
                    waitForPage(scenario, "exit inspector", "!document.querySelector('#detail').open");
                    device.pressBack();
                    waitForConnection(true);
                    lab.inspectImport();
                }
                android.util.Log.i("TestRunner", "Closing completed WingShelf scenario");
            } catch (Exception | AssertionError failure) {
                try { capture("failed"); } catch (Exception | AssertionError secondary) { failure.addSuppressed(secondary); }
                throw failure;
            }
        }
        retained();
    }

    @Test public void importConnected() throws Exception { exerciseImports(true); }
    @Test public void importOffline() throws Exception { exerciseImports(false); }

    private void exerciseImports(boolean live) throws Exception {
        Connection owner = live ? retained() : new Connection.Store(app).load();
        assertNotNull(owner);
        assertTrue(Connection.secret(owner.libraryId));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class);
             ImportLab lab = new ImportLab(scenario, owner, live)) {
            try {
                waitForConnection(live);
                waitForLibrary(scenario, owner, live);
                if (live) lab.connected(); else lab.offline();
                android.util.Log.i("TestRunner", "Closing completed WingShelf scenario");
            } catch (Exception | AssertionError failure) {
                try { capture("failed"); } catch (Exception | AssertionError secondary) { failure.addSuppressed(secondary); }
                throw failure;
            }
        }
        if (live) {
            // Manual sync really submitted the seed edit. Restore that synthetic
            // baseline through the authorized API, then create a fresh pending
            // edit for the independent disconnected persistence scenario.
            EditJournal edits = new EditJournal(directory("edits"), owner.deviceId);
            assertEquals(0, edits.count());
            JSONObject initial = new JSONObject().put("rating", 2);
            JSONObject changed = new JSONObject().put("rating", 5);
            edits.stage("MOUNTAIN", changed, initial);
            assertEquals(1, MetadataSync.run(new SyncClient.WebTransport(owner), edits,
                new OfflineStore(directory("offline"), owner.deviceId), true, new SyncClient.Cancel()).sent);
            assertEquals(0, edits.count());
            edits.stage("MOUNTAIN", initial, changed);
            retained();
        }
    }

    /** Keep types introduced by the candidate out of the test runner's old-APK method signatures. */
    private final class ImportLab implements AutoCloseable {
        private static final String SOURCE = "https://example.org/study";
        private static final String SAVED = "Offline study";
        private final ContentResolver resolver = app.getContentResolver();
        private final List<File> created = new ArrayList<>();
        private final ActivityScenario<MainActivity> scenario;
        private final Connection owner;
        private final ImportQueue queue;
        private final boolean live;

        ImportLab(ActivityScenario<MainActivity> scenario, Connection owner, boolean live) throws Exception {
            this.scenario = scenario;
            this.owner = owner;
            this.live = live;
            queue = new ImportQueue(directory("imports"), owner);
        }

        // Use the test app's own media directory. URI grants authorize reads,
        // and must never be treated as permission to delete shared originals.
        @SuppressWarnings("deprecation")
        private Uri fixture(int number, String ext) throws Exception {
            File dir = app.getExternalMediaDirs()[0];
            assertNotNull(dir);
            File file = new File(dir, "Study " + number + "." + ext);
            assertTrue("Fixture already exists", file.createNewFile());
            created.add(file);
            try (OutputStream out = Files.newOutputStream(file.toPath())) {
                if ("mp4".equals(ext)) {
                    OfflineStore source=new OfflineStore(directory("offline"),owner.deviceId);
                    OfflineStore.Ref clip=source.current.ref("CLIP","media");
                    assertTrue(source.complete(clip));
                    Files.copy(source.target(clip).toPath(),out);
                } else if ("gif".equals(ext)) {
                    out.write(android.util.Base64.decode("R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==", 0));
                } else {
                    Bitmap image = Bitmap.createBitmap(240, 150, Bitmap.Config.ARGB_8888);
                    image.eraseColor(Color.rgb(28 * number, 100, 145));
                    if(number==6&&"png".equals(ext)){
                        for(int y=10;y<40;y++)for(int x=60;x<90;x++)image.setPixel(x,y,Color.TRANSPARENT);
                        for(int y=72;y<98;y++)for(int x=175;x<228;x++)image.setPixel(x,y,Color.CYAN);
                    }
                    assertTrue(image.compress("png".equals(ext) ? Bitmap.CompressFormat.PNG :
                        Bitmap.CompressFormat.JPEG, 92, out));
                    image.recycle();
                }
            }
            if (number == 8 && "jpg".equals(ext)) {
                byte[] original = Files.readAllBytes(file.toPath());
                byte[] xmp = ("http://ns.adobe.com/xap/1.0/\0<x:xmpmeta xmlns:x=\"adobe:ns:meta/\">" +
                    "<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"><rdf:Description " +
                    "xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:title>Sunlit ridge</dc:title>" +
                    "<dc:description>Cloudless sky</dc:description></rdf:Description></rdf:RDF></x:xmpmeta>")
                    .getBytes(StandardCharsets.UTF_8);
                try (java.io.DataOutputStream out = new java.io.DataOutputStream(Files.newOutputStream(file.toPath()))) {
                    out.write(original, 0, 2);
                    out.writeShort(0xffe1);
                    out.writeShort(xmp.length + 2);
                    out.write(xmp);
                    out.write(original, 2, original.length - 2);
                }
            }
            CountDownLatch scanned = new CountDownLatch(1);
            java.util.concurrent.atomic.AtomicReference<Uri> result = new java.util.concurrent.atomic.AtomicReference<>();
            String mime = "mp4".equals(ext)?"video/mp4":"image/" + ("jpg".equals(ext) ? "jpeg" : ext);
            MediaScannerConnection.scanFile(app, new String[]{file.getPath()}, new String[]{mime}, (path, uri) -> {
                if (file.getPath().equals(path)) result.set(uri);
                scanned.countDown();
            });
            assertTrue("MediaStore did not finish indexing", scanned.await(15, TimeUnit.SECONDS));
            assertNotNull("Missing fixture URI", result.get());
            assertArrayEquals(Files.readAllBytes(file.toPath()), bytes(resolver.openInputStream(result.get())));
            return result.get();
        }

        @Override public void close() throws IOException {
            for (File file : created) {
                Files.delete(file.toPath());
                assertFalse(file.exists());
            }
        }

        private byte[] bytes(InputStream input) throws IOException {
            try (InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                assertNotNull(in);
                byte[] block = new byte[4096];
                for (int n; (n = in.read(block)) != -1; ) {
                    assertTrue("Unexpected fixture size", out.size() + n <= 1024 * 1024);
                    out.write(block, 0, n);
                }
                return out.toByteArray();
            }
        }

        private Intent selection(Uri... uris) {
            ClipData clip = ClipData.newUri(resolver, "Synthetic media", uris[0]);
            for (int i = 1; i < uris.length; i++) clip.addItem(new ClipData.Item(uris[i]));
            Intent result = new Intent().addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            result.setClipData(clip);
            return result;
        }

        private void share(Uri... uris) throws Exception {
            int before = queue.list().size();
            Intent intent = selection(uris).setType("image/*").setPackage(app.getPackageName());
            if (uris.length == 1) {
                intent.setAction(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
                    .putExtra(Intent.EXTRA_TEXT, SOURCE);
            } else {
                intent.setAction(Intent.ACTION_SEND_MULTIPLE)
                    .putParcelableArrayListExtra(Intent.EXTRA_STREAM, new ArrayList<>(Arrays.asList(uris)));
            }
            assertEquals(MainActivity.class.getName(), intent.resolveActivity(app.getPackageManager()).getClassName());
            scenario.onActivity(a -> a.startActivity(intent));
            staged(before, uris);
        }

        // Exercise the real picker buttons, requests and activity-result handling.
        // Supply MediaStore results in place of interacting with third-party picker UI.
        private void pick(boolean photos, Uri... uris) throws Exception {
            int before = queue.list().size();
            Intent result = selection(uris);
            if (uris.length == 1) result.setData(uris[0]);
            Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
            java.util.concurrent.atomic.AtomicReference<Intent> observed = new java.util.concurrent.atomic.AtomicReference<>();
            CountDownLatch requested = new CountDownLatch(1);
            Instrumentation.ActivityMonitor monitor = new Instrumentation.ActivityMonitor() {
                @Override public Instrumentation.ActivityResult onStartActivity(Intent request) {
                    observed.set(request);
                    requested.countDown();
                    return new Instrumentation.ActivityResult(Activity.RESULT_OK, result);
                }
            };
            instrumentation.addMonitor(monitor);
            try {
                tapNativeText(photos ? "Choose photos and videos" : "Choose files");
                assertTrue("No picker launch", requested.await(5, TimeUnit.SECONDS));
                instrumentation.waitForIdleSync();
                Intent request = observed.get();
                assertNotNull("Picker request missing", request);
                assertEquals(photos ? MediaStore.ACTION_PICK_IMAGES : Intent.ACTION_OPEN_DOCUMENT, request.getAction());
                assertTrue((request.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
                if (photos) assertTrue(request.getIntExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, 0) > 1);
                else assertTrue(request.hasCategory(Intent.CATEGORY_OPENABLE)
                    && request.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false));
            } finally {
                instrumentation.removeMonitor(monitor);
            }
            staged(before, uris);
        }

        private void staged(int before, Uri[] uris) throws Exception {
            long until = SystemClock.elapsedRealtime() + 20000;
            while (queue.list().size() != before + uris.length && SystemClock.elapsedRealtime() < until)
                SystemClock.sleep(120);
            queueReady(before + uris.length);
            for (Uri uri : uris) {
                byte[] original = bytes(resolver.openInputStream(uri));
                int matches = 0;
                for (ImportQueue.Entry item : queue.list()) {
                    if (!ImportQueue.DRAFT.equals(item.state)) continue;
                    if (Arrays.equals(original, Files.readAllBytes(queue.file(item).toPath()))) {
                        assertEquals(original.length, item.size);
                        assertEquals(owner.deviceId, item.deviceId);
                        assertEquals(owner.libraryId, item.libraryId);
                        matches++;
                    }
                }
                assertEquals("Missing or repeated private copy", 1, matches);
            }
        }

        private void queueReady(int expected) throws Exception {
            assertTrue("Queue not visible", device.wait(Until.hasObject(By.text("Choose files")), 20000));
            waitForLibrary(scenario, owner, live);
            assertEquals(expected, queue.list().size());
        }

        private void leaveDeclinedReview(String title, int expected) throws Exception {
            assertTrue(device.wait(Until.gone(By.text(title)), 5000));
            // Accessibility can lose the dialog title before the review owns input again.
            AtomicBoolean focused = new AtomicBoolean();
            long end = SystemClock.elapsedRealtime() + 5000;
            do {
                scenario.onActivity(a -> focused.set(a.hasWindowFocus()));
                if (focused.get()) break;
                SystemClock.sleep(50);
            } while (SystemClock.elapsedRealtime() < end);
            assertTrue("Review did not regain window focus", focused.get());
            assertTrue("Review missing after Cancel",
                device.wait(Until.hasObject(By.text("Send to Eagle").enabled(true)), 5000));
            tapNativeText("Back");
            queueReady(expected);
        }

        private void fields(View view, List<EditText> found) {
            if (view instanceof EditText) found.add((EditText)view);
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup)view;
                for (int i = 0; i < group.getChildCount(); i++) fields(group.getChildAt(i), found);
            }
        }

        private void review(ImportQueue.Entry item, String newTitle) throws Exception {
            tapNativeText("Review");
            assertTrue("Review not visible", device.wait(Until.hasObject(By.text("Choose library")), 10000));
            scenario.onActivity(a -> {
                List<EditText> edits = new ArrayList<>();
                fields(a.findViewById(android.R.id.content), edits);
                assertEquals(4, edits.size());
                assertEquals(item.name, edits.get(0).getText().toString());
                assertEquals(item.url, edits.get(1).getText().toString());
                assertTrue(edits.get(1).isEnabled());
                assertEquals(item.tags, edits.get(2).getText().toString());
                assertEquals(item.description, edits.get(3).getText().toString());
                if (newTitle != null) {
                    edits.get(0).setText(newTitle);
                    edits.get(2).setText("Lab");
                    edits.get(3).setText("A synthetic study");
                }
            });
            if (!item.folderId.isEmpty()) assertDestination();
        }

        private void assertDestination() {
            assertTrue("Wrong destination", device.wait(Until.hasObject(
                By.text(owner.displayName() + "  /  Nature")), 10000));
        }

        private ImportQueue.Entry save(String title) throws Exception {
            List<ImportQueue.Entry> records = queue.list();
            ImportQueue.Entry item = records.get(0);
            review(item, title);
            tapNativeText("Choose library");
            UiObject2 accept = device.wait(Until.findObject(By.res("android", "button1")), 10000);
            assertNotNull(accept);
            assertTrue("Library confirmation missing", "Use this library".equalsIgnoreCase(accept.getText()));
            accept.click();
            assertTrue(device.wait(Until.hasObject(By.text("Choose folder").enabled(true)), 10000));
            tapNativeText("Choose folder");
            UiObject2 nature = device.wait(Until.findObject(By.text("Nature")), 15000);
            assertNotNull("Expected folder missing", nature);
            nature.click();
            assertDestination();
            tapNativeText("Save changes");
            queueReady(records.size());
            ImportQueue.Entry draft = queue.get(item.id);
            assertEquals(ImportQueue.DRAFT, draft.state);
            assertEquals(title, draft.name);
            assertEquals("Lab", draft.tags);
            assertEquals("A synthetic study", draft.description);
            assertEquals(item.url, draft.url);
            assertEquals("NATURE", draft.folderId);
            assertEquals(owner.libraryId, draft.libraryId);
            return draft;
        }

        private JSONObject get(String route) throws Exception {
            return Connection.request(owner.base, "/api/" + route, owner.token, null);
        }

        private void verifyTransfer(String id, byte[] original, int total) throws Exception {
            ImportQueue.Entry item = queue.get(id);
            assertEquals(ImportQueue.IMPORTED, item.state);
            JSONObject receipt = get("mobile/import/status/" + item.transferId);
            assertEquals("complete", receipt.getString("state"));
            assertEquals(item.itemId, receipt.getString("itemId"));
            assertEquals(owner.libraryId, receipt.getString("libraryId"));
            assertEquals("NATURE", receipt.getString("folderId"));
            assertEquals(item.sha256, receipt.getString("sha256"));
            assertEquals(original.length, receipt.getLong("bytes"));
            assertEquals(total, get("catalog").getInt("total"));
            JSONObject row = get("item/" + item.itemId);
            assertEquals(item.name, row.getString("name"));
            assertEquals(item.description, row.getString("annotation"));
            assertEquals("Lab", row.getJSONArray("tags").getString(0));
            assertEquals(SOURCE, row.getString("url"));
            assertEquals("NATURE", row.getJSONArray("folders").getString(0));
            HttpURLConnection media = (HttpURLConnection)new URL(owner.base + "/api/media/" + item.itemId)
                .openConnection(java.net.Proxy.NO_PROXY);
            try {
                media.setInstanceFollowRedirects(false);
                media.setConnectTimeout(3500);
                media.setReadTimeout(5000);
                media.setRequestProperty("Authorization", "Bearer " + owner.token);
                assertEquals(200, media.getResponseCode());
                assertArrayEquals(original, bytes(media.getInputStream()));
            } finally { media.disconnect(); }
        }

        private void confirmForSync(ImportQueue.Entry item) throws Exception {
            int before = queue.list().size();
            review(item, null);
            tapNativeText("Confirm for sync");
            assertTrue(device.wait(Until.hasObject(By.text("Confirm import?")), 10000));
            assertTrue(device.hasObject(By.textContains(owner.displayName() + "  /  Nature")));
            confirmNativeDialog("Confirm import?");
            queueReady(before);
            ImportQueue.Entry approved = queue.get(item.id);
            assertEquals(ImportQueue.CONFIRMED, approved.state);
            assertEquals(item.sha256, approved.sha256);
            assertEquals(item.folderId, approved.folderId);
            assertEquals(owner.libraryId, approved.libraryId);
            assertEquals(1, queue.counts().confirmed);
        }

        private CheckBox option(View v, String text) {
            if (v instanceof CheckBox && text.contentEquals(((CheckBox)v).getText())) return (CheckBox)v;
            if (v instanceof ViewGroup) {
                ViewGroup group = (ViewGroup)v;
                for (int i = 0; i < group.getChildCount(); i++) {
                    CheckBox found = option(group.getChildAt(i), text);
                    if (found != null) return found;
                }
            }
            return null;
        }

        private void syncOptions(boolean onOpen) {
            assertTrue("Sync screen did not open", device.wait(Until.hasObject(By.text("Sync")), 10000));
            waitForLibrary(scenario, owner, live);
            scenario.onActivity(a -> {
                assertEquals("sync", state(a, "screen"));
                View content = a.findViewById(android.R.id.content);
                for (String label : new String[]{"Sync when opening app", "Sync when reconnecting",
                        "Continuous synchronization (Experimental)", "Download selected media during automatic sync"}) {
                    CheckBox trigger = option(content, label);
                    assertNotNull("Missing sync preference " + label, trigger);
                    assertEquals(label, onOpen && label.equals("Sync when opening app"), trigger.isChecked());
                }
            });
        }

        private UiObject2 syncToolbar(String count) {
            assertTrue("Missing pending badge " + count, device.wait(Until.hasObject(By.desc(count)), 15000));
            UiObject2 action = device.wait(Until.findObject(By.desc("Sync now").enabled(true)), 15000);
            assertNotNull("Gallery sync missing", action);
            return action;
        }

        // UiDevice.pressBack reports an accessibility event, which may lag or
        // never fire on WebView transitions. Assert actual injection and the
        // destination view separately on every single Back action.
        private void backKey() {
            android.app.UiAutomation automation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
            long start = SystemClock.uptimeMillis();
            for (int action : new int[]{android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP}) {
                android.view.KeyEvent event = new android.view.KeyEvent(start, SystemClock.uptimeMillis(),
                    action, android.view.KeyEvent.KEYCODE_BACK, 0);
                event.setSource(android.view.InputDevice.SOURCE_KEYBOARD);
                assertTrue("Android rejected Back", automation.injectInputEvent(event, true));
            }
        }

        private void manualSync() throws Exception {
            // All four other staged files must stay private, even with an edit
            // and an explicitly approved import in this same pairing.
            List<ImportQueue.Entry> untouched = queue.list();
            assertEquals(5, untouched.size());
            Uri source = fixture(7, "png");
            byte[] original = bytes(resolver.openInputStream(source));
            share(source);
            ImportQueue.Entry approved = save("Manual sync study");
            confirmForSync(approved);
            backKey();
            waitForConnection(true);
            tapNativeText("Open library");
            String gallery = "location.hostname==='10.0.2.2' && document.querySelectorAll('#gallery .tile-hit').length===6"
                + " && document.querySelector('#gallery [data-item-id=MOUNTAIN] img')?.naturalWidth>0";
            waitForPage(scenario, "before manual sync", gallery);
            syncToolbar("2 pending changes");
            captureMedia("sync-toolbar", FixtureView.GALLERY);
            // Exercise a physical hold across the device's configured timeout,
            // allowing for event delivery under concurrent WebView rendering.
            syncToolbar("2 pending changes").click(android.view.ViewConfiguration.getLongPressTimeout()+1000L);
            syncOptions(false);
            assertTrue(device.hasObject(By.text("Manual synchronization")));
            capture("sync-options");
            tapNativeText("Sync when opening app");
            String key = "sync." + owner.deviceId + ".syncOnOpen";
            long end = SystemClock.elapsedRealtime() + 5000;
            while (!prefs("offline-settings").getBoolean(key, false) && SystemClock.elapsedRealtime() < end)
                SystemClock.sleep(80);
            assertTrue("Sync trigger not saved", prefs("offline-settings").getBoolean(key, false));
            backKey();
            waitForPage(scenario, "same gallery after sync options", gallery);
            assertEquals(6, get("catalog").getInt("total"));
            assertEquals(2, get("item/MOUNTAIN").getInt("rating"));
            assertEquals(ImportQueue.CONFIRMED, queue.get(approved.id).state);
            retained();
            syncToolbar("2 pending changes").click();
            waitForPage(scenario, "gallery after manual sync", "document.querySelectorAll('#gallery .tile-hit').length===7");
            waitForLibrary(scenario, owner, true);
            assertTrue(device.wait(Until.gone(By.desc("2 pending changes")), 10000));
            assertEquals(5, get("item/MOUNTAIN").getInt("rating"));
            assertEquals(0, new EditJournal(directory("edits"), owner.deviceId).count());
            assertEquals(0, queue.counts().confirmed);
            verifyTransfer(approved.id, original, 7);
            assertArrayEquals(original, bytes(resolver.openInputStream(source)));
            String id = queue.get(approved.id).itemId;
            waitForPage(scenario, "synced import is visible",
                "Array.from(document.querySelectorAll('#gallery [data-item-id]')).some(e=>e.dataset.itemId==="
                + JSONObject.quote(id) + ")");
            for (ImportQueue.Entry item : untouched) {
                ImportQueue.Entry after = queue.get(item.id);
                assertEquals(item.state, after.state);
                assertEquals(item.revision, after.revision);
                assertEquals(item.transferId, after.transferId);
            }
            OfflineStore offline = new OfflineStore(directory("offline"), owner.deviceId);
            assertEquals("No download selection was made", 5, offline.current.count);
            assertFalse(offline.current.index.containsKey(id));
            backKey();
            waitForConnection(true);
            tapNativeText("Eagle upload queue");
            queueReady(6);
        }

        void inspectImport() throws Exception {
            Uri image = fixture(8, "jpg");
            byte[] original = bytes(resolver.openInputStream(image));
            share(image);
            ImportQueue.Entry draft = queue.list().get(0);
            review(draft, "User title");
            tapNativeText("Inspect metadata");
            assertTrue(device.wait(Until.hasObject(By.text("File metadata")), 10000));
            assertTrue(device.wait(Until.hasObject(By.res("android", "button1").enabled(false)), 5000));
            tapNativeText("Use title");
            UiObject2 apply = device.wait(Until.findObject(By.res("android", "button1").enabled(true)), 5000);
            assertNotNull(apply);
            capture("inspector-import");
            apply.click();
            assertTrue(device.wait(Until.gone(By.text("File metadata")), 5000));
            scenario.onActivity(a -> {
                List<EditText> edits = new ArrayList<>();
                fields(a.findViewById(android.R.id.content), edits);
                assertEquals("Sunlit ridge", edits.get(0).getText().toString());
                assertEquals(SOURCE, edits.get(1).getText().toString());
                assertEquals("Lab", edits.get(2).getText().toString());
                assertEquals("A synthetic study", edits.get(3).getText().toString());
            });
            assertEquals(draft.name, queue.list().get(0).name);
            assertTrue(queue.confirmed().isEmpty());
            assertArrayEquals(original, Files.readAllBytes(queue.file(draft).toPath()));
            assertArrayEquals(original, bytes(resolver.openInputStream(image)));
        }

        void connected() throws Exception {
            assertTrue(queue.list().isEmpty());
            // Compare the same live viewer before and after rejecting the
            // transfer. Verify that returning through Share preserves it.
            android.util.Log.i("TestRunner", "Open import baseline");
            tapNativeText("Open library");
            waitForPage(scenario, "baseline before share",
                "location.hostname==='10.0.2.2' && document.querySelectorAll('#gallery .tile-hit').length===5"
                + " && document.querySelector('#gallery [data-item-id=MOUNTAIN] img')?.naturalWidth>0");
            assertEquals(5, get("catalog").getInt("total"));
            captureMedia("import-baseline", FixtureView.GALLERY);
            backKey();
            waitForConnection(true);
            android.util.Log.i("TestRunner", "Stage first share");
            Uri image = fixture(1, "png");
            byte[] original = bytes(resolver.openInputStream(image));
            share(image);
            assertEquals(SOURCE, queue.list().get(0).url);
            ImportQueue.Entry draft = save("Alpine study");
            review(draft, null);
            capture("import-review");
            tapNativeText("Send to Eagle");
            assertTrue(device.wait(Until.hasObject(By.text("Import into Eagle?")), 10000));
            assertTrue(device.hasObject(By.textContains(owner.displayName() + "  /  Nature")));
            capture("import-confirm");
            UiObject2 cancel = device.findObject(By.res("android", "button2"));
            assertNotNull(cancel);
            cancel.click();
            leaveDeclinedReview("Import into Eagle?", 1);
            backKey();
            waitForConnection(true);
            android.util.Log.i("TestRunner", "Check declined import");
            tapNativeText("Open library");
            waitForPage(scenario, "gallery after declining import",
                "location.hostname==='10.0.2.2' && document.querySelectorAll('#gallery .tile-hit').length===5"
                + " && document.querySelector('#gallery [data-item-id=MOUNTAIN] img')?.naturalWidth>0");
            assertEquals(5, get("catalog").getInt("total"));
            assertEquals(ImportQueue.DRAFT, queue.get(draft.id).state);
            assertEquals(draft.revision, queue.get(draft.id).revision);
            retained();
            device.pressBack();
            waitForConnection(true);
            tapNativeText("Eagle upload queue");
            queueReady(1);
            review(draft, null);
            tapNativeText("Send to Eagle");
            android.util.Log.i("TestRunner", "Confirm single import");
            confirmNativeDialog("Import into Eagle?");
            queueReady(1);
            verifyTransfer(draft.id, original, 6);
            assertArrayEquals(original, bytes(resolver.openInputStream(image)));
            backKey();
            waitForConnection(true);
            tapNativeText("Open library");
            String importedId = queue.get(draft.id).itemId;
            assertTrue(OfflineStore.id(importedId));
            waitForPage(scenario, "imported item in the existing live gallery",
                "document.querySelectorAll('#gallery .tile-hit').length===6"
                + " && Array.from(document.querySelectorAll('#gallery [data-item-id]')).some(e=>e.dataset.itemId==="
                + JSONObject.quote(importedId) + ")");
            backKey();
            waitForConnection(true);
            tapNativeText("Eagle upload queue");
            queueReady(1);
            share(fixture(2, "jpg"), fixture(3, "gif"));
            pick(false, fixture(4, "png"), fixture(5, "jpg"));
            manualSync();
            pick(true, fixture(6, "jpg"));
            ImportQueue.Entry next = save(SAVED);
            capture("import-queue");
            confirmForSync(next);
            assertEquals(7, get("catalog").getInt("total"));
        }

        void offline() throws Exception {
            // The previous process and Virtual Eagle are both stopped, and all
            // original MediaStore fixtures have been removed by the test.
            List<ImportQueue.Entry> records = queue.list();
            assertEquals(7, records.size());
            int imported = 0;
            ImportQueue.Entry saved = records.get(0);
            for (ImportQueue.Entry entry : records) {
                assertEquals(owner.deviceId, entry.deviceId);
                assertEquals(owner.libraryId, entry.libraryId);
                if (ImportQueue.IMPORTED.equals(entry.state)) imported++;
                else {
                    assertEquals(entry.id.equals(saved.id) ? ImportQueue.CONFIRMED : ImportQueue.DRAFT, entry.state);
                    assertEquals(entry.sha256, ImportQueue.digest(queue.file(entry), new SyncClient.Cancel()));
                }
            }
            assertEquals(2, imported);
            assertEquals(SAVED, saved.name);
            assertEquals("NATURE", saved.folderId);
            tapNativeText("Open library");
            String gallery = "location.hostname.endsWith('.eagle.invalid') && document.querySelectorAll('#gallery .tile-hit').length===5";
            waitForPage(scenario, "offline gallery with confirmed import", gallery);
            syncToolbar("1 pending change").click();
            syncOptions(true);
            assertTrue(device.hasObject(By.text("Offline · Reconnect to the paired desktop to sync.")));
            assertTrue(device.hasObject(By.text("Sync now").enabled(false)));
            capture("sync-offline");
            assertEquals(ImportQueue.CONFIRMED, queue.get(saved.id).state);
            assertEquals(saved.revision, queue.get(saved.id).revision);
            backKey();
            waitForPage(scenario, "return from offline sync options", gallery);
            backKey();
            waitForConnection(false);
            tapNativeText("Eagle upload queue");
            queueReady(7);
            tapNativeText("Undo confirmation");
            assertTrue(device.wait(Until.gone(By.text("Undo confirmation")), 10000));
            queueReady(7);
            saved = queue.get(saved.id);
            assertEquals(ImportQueue.DRAFT, saved.state);
            assertEquals(0, queue.counts().confirmed);
            review(saved, null);
            capture("import-offline");
            tapNativeText("Send to Eagle");
            assertTrue(device.wait(Until.hasObject(By.text("Library offline")), 10000));
            device.findObject(By.res("android", "button2")).click();
            leaveDeclinedReview("Library offline", 7);
            share(fixture(8, "png"));
            assertEquals(ImportQueue.DRAFT, queue.get(saved.id).state);
            assertEquals(saved.revision, queue.get(saved.id).revision);
        }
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
                captureMedia("local-trash-detail", FixtureView.MOUNTAIN);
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

    /** Decode an offline original, encode a bounded GIF and discard the preview without exporting it. */
    // The test clip contains saturated RGB bars. Counting decoded buffers alone
    // would miss a rendered texture hidden behind an opaque WebView.
    private void verifyVideoBars() {
        long end=SystemClock.elapsedRealtime()+8000;
        while(SystemClock.elapsedRealtime()<end){
            Bitmap image=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
            if(image!=null&&image.getConfig()==Bitmap.Config.HARDWARE){
                Bitmap cpu=image.copy(Bitmap.Config.ARGB_8888,false);
                image.recycle();image=cpu;
            }
            if(image!=null){
                int red=0,green=0,blue=0;
                for(int y=0;y<image.getHeight();y+=12)for(int x=0;x<image.getWidth();x+=12){
                    int pixel=image.getPixel(x,y),r=Color.red(pixel),g=Color.green(pixel),b=Color.blue(pixel);
                    if(r>185&&g<65&&b<65)red++;
                    if(g>185&&r<65&&b<65)green++;
                    if(b>185&&r<65&&g<65)blue++;
                }
                image.recycle();
                if(Math.min(red,Math.min(green,blue))>=45)return;
            }
            SystemClock.sleep(150);
        }
        fail("Decoded video bars did not reach the display");
    }

    private static android.view.TextureView videoSurface(View view){
        if(view instanceof android.view.TextureView)return (android.view.TextureView)view;
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){
                android.view.TextureView surface=videoSurface(group.getChildAt(i));
                if(surface!=null)return surface;
            }
        }
        return null;
    }

    private void awaitVideoScale(ActivityScenario<MainActivity> scenario,float expected){
        long deadline=SystemClock.elapsedRealtime()+5000;
        AtomicBoolean matched=new AtomicBoolean();
        while(SystemClock.elapsedRealtime()<deadline){
            scenario.onActivity(a->{
                android.view.TextureView view=videoSurface(a.getWindow().getDecorView());
                matched.set(view!=null&&Math.abs(view.getScaleX()-expected)<.01f
                        &&Math.abs(view.getScaleY()-expected)<.01f);
            });
            if(matched.get())return;
            SystemClock.sleep(50);
        }
        fail("Video surface did not reach scale "+expected);
    }

    private void directVideo(ActivityScenario<MainActivity> scenario,String id,String source)throws Exception{
        String tile="#gallery [data-item-id='"+id+"'] .tile-hit";
        waitForPage(scenario,source+" video tile","document.querySelector("+JSONObject.quote(tile)+")?.offsetWidth>0");
        tapWebAction(scenario,tile);
        String video="document.querySelector('#media [data-native-video]')";
        waitForPage(scenario,source+" prepared frame",video+"?.dataset.frame==='true' && "+
            video+".dataset.playing==='false' && !document.querySelector('.native-video-seek').disabled");
        // Record the same three simultaneous playback conditions on the exact
        // surface before dispatching Play. A busy runner can otherwise resume
        // polling only after the two-second synthetic clip has already ended.
        waitForPage(scenario,source+" arm playback observation","(()=>{const v="+video+";"+
            "if(!v||v.dataset.playing!=='false')return false;"+
            "delete v.dataset.labMoving;const watch=new MutationObserver(()=>{"+
            "if(v.isConnected&&v.dataset.playing==='true'&&+v.dataset.frames>2&&+v.dataset.position>50){"+
            "watch.disconnect();v.dataset.labMoving='true'}});"+
            "watch.observe(v,{attributes:true,attributeFilter:['data-frames','data-position','data-playing']});"+
            "return true})()");
        tapWebAction(scenario,"#media .native-video-play");
        waitForPage(scenario,source+" moving frames",video+"?.dataset.labMoving==='true'");
        scenario.onActivity(a->assertTrue("No native frames",a.videoPlayer.renderedFrames()>2));
        verifyVideoBars();
        // Pause only if the two-second clip has not already finished.
        waitForPage(scenario,source+" manual seek","(()=>{const v="+video+";if(!v)return false;"+
            "if(!v.dataset.testSeek){v.dataset.testSeek='true';const b=v.querySelector('.native-video-play');"+
            "if(b.getAttribute('aria-label')==='Pause')b.click();const s=v.querySelector('input');"+
            "s.value='1000';s.dispatchEvent(new Event('change'));return false}"+
            "return v.dataset.playing==='false'&&Math.abs(+v.dataset.position-1000)<150})()");
        android.util.Log.i("WingShelfLab","Verified Play, rendered bars and seek for "+source);
    }

    @Test public void videoToolsOffline() throws Exception {
        StreamMuxLab.run(app);
        Connection c = new Connection.Store(app).load();
        assertNotNull(c);
        assertFalse(c.local());
        OfflineStore store = new OfflineStore(directory("offline"), c.deviceId);
        OfflineStore.Ref original = store.current.ref("CLIP", "media");
        assertNotNull("Missing downloaded video fixture", original);
        assertTrue(store.complete(original));
        byte[] before = Files.readAllBytes(store.target(original).toPath());
        File scratch = new File(app.getCacheDir(), "media-tools");
        assertTrue(scratch.isDirectory()||scratch.mkdirs());
        File sheet=File.createTempFile("check-", ".jpg",scratch);
        File zip=File.createTempFile("check-", ".zip",scratch);
        File mp4=File.createTempFile("check-", ".mp4",scratch);
        try{
            VideoSelection range=new VideoSelection(2000,0,1500);
            VideoCopies.Progress progress=(count,total)->assertTrue(count>=0&&count<=total);
            VideoCopies.sequence(store.target(original),sheet,range,false,progress);
            android.graphics.Bitmap contact=android.graphics.BitmapFactory.decodeFile(sheet.getPath());
            assertNotNull(contact);assertEquals(960,contact.getWidth());contact.recycle();
            VideoCopies.sequence(store.target(original),zip,range,true,progress);
            try(java.util.zip.ZipFile frames=new java.util.zip.ZipFile(zip)){
                assertEquals(6,frames.size());
                assertNotNull(frames.getEntry("01-0ms.jpg"));
                assertNotNull(frames.getEntry("06-1499ms.jpg"));
            }
            try{
                VideoCopies.sequence(store.target(original),sheet,range,false,(count,total)->{
                    if(count==2)throw new java.io.InterruptedIOException();
                });
                fail("Cancelled export continued");
            }catch(java.io.InterruptedIOException expected){}
            VideoCopies.trim(store.target(original),mp4,range,progress);
            android.media.MediaMetadataRetriever reader=new android.media.MediaMetadataRetriever();
            try{
                reader.setDataSource(mp4.getPath());
                android.graphics.Bitmap first=reader.getFrameAtTime(0);
                assertNotNull(first);first.recycle();
            }finally{reader.release();}
        }finally{sheet.delete();zip.delete();mp4.delete();}
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            try {
                waitForConnection(false);
                waitForLibrary(scenario, c, false);
                tapNativeText("Open library");
                directVideo(scenario,"CLIP","Eagle download");
                waitForPage(scenario, "video tools action", "document.querySelector('#detail').open" +
                    " && document.querySelector('#media[data-item-id=CLIP] [data-native-video]')" +
                    " && document.querySelector('#media-tools')?.offsetWidth>0");
                tapWebAction(scenario, "#media-tools");
                assertTrue("No video frame decoded", device.wait(Until.hasObject(By.desc("Selected video frame")), 30000));
                assertTrue("Missing thumbnail",device.wait(Until.hasObject(By.desc("Seek to 0.000 s")),30000));
                android.graphics.Rect first=device.wait(Until.findObject(By.desc("Trim start").enabled(true)),5000).getVisibleBounds();
                android.graphics.Rect last=device.wait(Until.findObject(By.desc("Trim end").enabled(true)),5000).getVisibleBounds();
                assertTrue(first.bottom<=last.top);
                device.swipe(first.left+4,first.centerY(),first.centerX(),first.centerY(),12);
                assertTrue(device.wait(Until.gone(By.textStartsWith("0.000 – ")),5000));
                device.swipe(last.right-4,last.centerY(),last.left+4,last.centerY(),12);
                assertTrue(device.wait(Until.hasObject(By.textContains("0.100 s selected")),5000));
                device.click(last.right-4,last.centerY());
                device.click(first.left+4,first.centerY());
                assertTrue(device.wait(Until.hasObject(By.textStartsWith("0.000 – ")),5000));
                assertTrue(device.wait(Until.hasObject(By.textStartsWith("Frame 0.000 /")),5000));
                tapNativeText("Timing & markers");
                tapNativeText("+100 ms");
                assertTrue(device.wait(Until.hasObject(By.textStartsWith("Frame 0.100 /")),5000));
                tapNativeText("−100 ms");
                assertTrue(device.wait(Until.hasObject(By.textStartsWith("Frame 0.000 /")),5000));
                tapNativeText("Fine timing");
                tapNativeText("+10 ms");
                assertTrue(device.wait(Until.hasObject(By.textStartsWith("Frame 0.010 /")),5000));
                tapNativeText("−10 ms");
                assertTrue(device.wait(Until.hasObject(By.textStartsWith("Frame 0.000 /")),5000));
                capture("fine-timing");
                new androidx.test.uiautomator.UiScrollable(new androidx.test.uiautomator.UiSelector().scrollable(true)).scrollToEnd(4);
                device.wait(Until.findObject(By.desc("GIF playback direction")),5000).click();
                tapNativeText("Ping-pong");
                assertTrue(device.wait(Until.hasObject(By.textContains("both ways in one loop")),5000));
                capture("loop-options");
                tapNativeText("Create GIF preview");
                assertTrue("No animated preview rendered", device.wait(Until.hasObject(By.desc("GIF preview. Tap to replay.")), 60000));
                File[] files = scratch.listFiles((dir, name) -> name.endsWith(".gif"));
                assertNotNull(files);
                assertEquals(1, files.length);
                android.graphics.drawable.Drawable decoded = android.graphics.ImageDecoder.decodeDrawable(
                    android.graphics.ImageDecoder.createSource(files[0]));
                assertTrue("Export is not animated", decoded instanceof android.graphics.drawable.AnimatedImageDrawable);
                assertEquals(320, decoded.getIntrinsicWidth());
                assertEquals(240, decoded.getIntrinsicHeight());
                capture("video-tools");
                device.pressBack();
                long deadline = SystemClock.elapsedRealtime() + 5000;
                while (files[0].exists() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100);
                assertFalse("Cancelled preview persisted", files[0].exists());
                waitForPage(scenario, "return to clip", "document.querySelector('#detail').open" +
                    " && document.querySelector('#media[data-item-id=CLIP] [data-native-video]')");
                device.pressBack();
                waitForPage(scenario, "return from clip to gallery", "!document.querySelector('#detail').open" +
                    " && document.querySelectorAll('#gallery .tile-hit').length===5");
                assertArrayEquals(before, Files.readAllBytes(store.target(original).toPath()));
                assertEquals(c.deviceId, new Connection.Store(app).load().deviceId);
                android.util.Log.i("TestRunner", "Closing completed WingShelf scenario");
            } catch (Exception | AssertionError failure) {
                try { capture("failed"); } catch (Exception | AssertionError secondary) { failure.addSuppressed(secondary); }
                throw failure;
            }
        }
    }

    private void connectVisionFixture()throws Exception{
            UiObject2 entry=device.wait(Until.findObject(By.desc("USB invitation")),10000);
            assertNotNull(entry);
            java.nio.file.Path invitation=directory("usb-ready").toPath();
            for(int i=0;i<100&&!Files.isRegularFile(invitation);i++)Thread.sleep(100);
            String code=new String(Files.readAllBytes(invitation),StandardCharsets.US_ASCII);
            Files.delete(invitation);
            entry.setText(code);
            tapNativeText("Connect and check models");
            tapNativeText("synthetic:vision · 888888888888");
    }

    private void reviewTap(String text){
        androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withText(text))
            .inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog())
            .perform(androidx.test.espresso.action.ViewActions.scrollTo(),
                     androidx.test.espresso.action.ViewActions.click());
    }

    /** Only generated samples and a disposable, single-use host invitation. */
    @Test public void usbVisionOffline() throws Exception {
        assertTrue(BuildConfig.USB_REVIEW);
        Connection.Store registry=new Connection.Store(app);
        Connection local=LocalLibrary.create(app.getFilesDir(),"USB study","");
        OfflineStore store=LocalLibrary.storage(app.getFilesDir(),local.deviceId);
        String image=stripedStudy(store,72,false,true);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        VideoGif animation=new VideoGif(bytes,64,48);
        int[] pixels=new int[64*48];
        java.util.Arrays.fill(pixels,0xffff0000);animation.frame(pixels,11);
        java.util.Arrays.fill(pixels,0xff0000ff);animation.frame(pixels,29);animation.finish();
        String gif=LocalLibrary.add(store,new ByteArrayInputStream(bytes.toByteArray()),"Two colors.gif","image/gif",null).getString("id");
        String clip;
        try(java.io.InputStream video=app.getAssets().open("diagnostics/avc.mp4")){
            clip=LocalLibrary.add(store,video,"Motion.mp4","video/mp4",null).getString("id");
        }
        List<String> ids=java.util.Arrays.asList(image,gif,clip);
        java.util.Map<String,byte[]> originals=new java.util.HashMap<>();
        for(String id:ids)originals.put(id,Files.readAllBytes(store.target(store.current.ref(id,"media")).toPath()));
        String before=store.current.file.getName();
        registry.save(local);
        device.wakeUp();
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->a.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
            waitForLibrary(scenario,local,false);
            assertTrue(device.wait(Until.hasObject(By.text("Open library").enabled(true)),15000));
            device.waitForIdle(1500);
            tapNativeText("Open library");
            waitForPage(scenario,"independent media","document.querySelectorAll('#gallery .tile-hit').length===3");
            assertFalse(DeviceAiStatus.labEnabled);
            tapWebAction(scenario,"#open-sidebar");
            tapWebAction(scenario,"#device-ai");
            assertTrue(device.wait(Until.hasObject(By.text("Local AI · On this device")),10000));
            assertTrue(device.hasObject(By.textContains("No library data is shared.")));
            assertTrue(device.hasObject(By.textContains("Auto Tagger for phone files is unavailable")));
            assertFalse(device.hasObject(By.text("Review sample")));
            capture("ai-availability");
            UiObject2 check=device.wait(Until.findObject(By.res("android","button1").enabled(true)),5000);
            assertNotNull(check);
            assertTrue("Test USB".equalsIgnoreCase(check.getText()));
            check.click();
            connectVisionFixture();
            assertTrue(device.wait(Until.hasObject(By.textContains("available. No image or prompt sent.")),20000));
            assertTrue(device.hasObject(By.textContains("This check does not verify inference or image quality.")));
            device.pressBack();
            waitForPage(scenario,"back from model check","document.querySelector('#gallery .tile-hit') && !document.querySelector('#gallery-dialog').open");
            assertEquals(before,new OfflineStore(directory("offline"),local.deviceId).current.file.getName());
            tapWebAction(scenario,"#gallery-menu-open");
            tapWebAction(scenario,"#edit-gallery");
            tapWebAction(scenario,"#selection-more");
            tapWebAction(scenario,"#select-all");
            waitForPage(scenario,"all three selected","document.querySelector('#selection-count').textContent==='3 selected'");
            waitForPage(scenario,"mixed selection","!document.querySelector('#ai-review').hidden");
            android.util.Log.i("VisionLab","selection");
            capture("vision-selection");
            tapWebAction(scenario,"#ai-review");
            connectVisionFixture();
            assertTrue("No review",device.wait(Until.hasObject(By.textContains("Review before sending")),20000));
            android.util.Log.i("VisionLab","paired");
            JSONArray hashes=new JSONArray();
            scenario.onActivity(activity->{
                try{
                    java.lang.reflect.Field f=VisionSheet.class.getDeclaredField("batch");
                    f.setAccessible(true);
                    for(Object value:(List<?>)f.get(state(activity,"vision"))){
                        JSONArray frames=new JSONArray();
                        for(byte[] jpeg:((VisionFrames)value).frames){
                            byte[] hash=java.security.MessageDigest.getInstance("SHA-256").digest(jpeg);
                            StringBuilder text=new StringBuilder();
                            for(byte v:hash)text.append(String.format(java.util.Locale.ROOT,"%02x",v&255));
                            frames.put(text.toString());
                        }
                        hashes.put(frames);
                    }
                }catch(Exception e){throw new AssertionError(e);}
            });
            assertEquals(3,hashes.length());
            Files.write(directory("usb-hashes").toPath(),hashes.toString().getBytes(StandardCharsets.US_ASCII));
            assertEquals(before,new OfflineStore(directory("offline"),local.deviceId).current.file.getName());
            reviewTap("Send 3 selected to this PC");
            assertTrue("No proposals",device.wait(Until.hasObject(By.textStartsWith("Review · synthetic:vision")),20000));
            android.util.Log.i("VisionLab","received");
            for(String id:ids){
                String label="Include "+store.row(id).getString("name");
                reviewTap(label);
                androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withText(label))
                    .check(androidx.test.espresso.assertion.ViewAssertions.matches(
                           androidx.test.espresso.matcher.ViewMatchers.isChecked()));
                android.util.Log.i("VisionLab","included");
            }
            reviewTap("Review changes");
            assertTrue(device.wait(Until.hasObject(By.text("Apply to 3 on this device?")),8000));
            assertEquals(before,new OfflineStore(directory("offline"),local.deviceId).current.file.getName());
            android.util.Log.i("VisionLab","summary");
            confirmNativeDialog("Apply to 3 on this device?");
            waitForPage(scenario,"review committed","!document.querySelector('#undo-batch').hidden");
            android.util.Log.i("VisionLab","committed");
            OfflineStore updated=new OfflineStore(directory("offline"),local.deviceId);
            for(String id:ids){
                assertEquals("fixture",updated.row(id).getJSONArray("tags").getString(0));
                assertEquals(store.row(id).getString("name"),updated.row(id).getString("name"));
            }
            tapWebAction(scenario,"#selection-done");
            tapWebAction(scenario,"#gallery-menu-open");
            capture("vision-applied");
            tapWebAction(scenario,"#undo-batch");
            confirmNativeDialog("Undo last batch?");
            waitForPage(scenario,"review undone","document.querySelector('#undo-batch').hidden&&!document.querySelector('#gallery-dialog').open");
            android.util.Log.i("VisionLab","undo");
            OfflineStore undone=new OfflineStore(directory("offline"),local.deviceId);
            for(String id:ids){
                assertEquals(0,undone.row(id).getJSONArray("tags").length());
                assertArrayEquals(originals.get(id),Files.readAllBytes(undone.target(undone.current.ref(id,"media")).toPath()));
            }
        }
    }
}
