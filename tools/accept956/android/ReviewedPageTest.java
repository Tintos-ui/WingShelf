package de.eaglemobile.viewer;

import android.app.Instrumentation;
import android.webkit.WebView;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.*;
import android.view.*;
import android.view.inspector.WindowInspector;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public final class ReviewedPageTest {
    private final Instrumentation ins=InstrumentationRegistry.getInstrumentation();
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

    private View search(View v,String key){
        if(!v.isShown())return null; if(v instanceof EditText && key.equals(((EditText)v).getHint()))return v;
        if((key.equals("Apply")||key.equals("Undo"))&&v instanceof TextView&&!(v instanceof Button))return null;
        if(key.equals(v.getContentDescription()))return v;
        if(v instanceof TextView && ((TextView)v).getText().toString().toLowerCase(Locale.ROOT).startsWith(key.toLowerCase(Locale.ROOT)))return v;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){View r=search(g.getChildAt(i),key);if(r!=null)return r;}
        }
        return null;
    }
    private void use(String text,java.util.function.Consumer<View> action){
        long end=SystemClock.elapsedRealtime()+45000;
        do{
            boolean[] ok={false};
            ins.runOnMainSync(()->{
                for(View root:WindowInspector.getGlobalWindowViews()){
                    if(!root.hasWindowFocus())continue;
                    View found=search(root,text);
                    if(found!=null&&found.isEnabled()){action.accept(found);ok[0]=true;return;}
                }
            });
            if(ok[0])return;
            SystemClock.sleep(250);
        }while(SystemClock.elapsedRealtime()<end);
        throw new AssertionError("Missing UI: "+text);
    }
    private void click(String text){use(text,v->{
        if(v.getParent() instanceof ListView){
            ListView l=(ListView)v.getParent();int i=l.getPositionForView(v);
            assertTrue(l.performItemClick(v,i,l.getItemIdAtPosition(i)));
        }else assertTrue(v.performClick());
    });}
    private void seen(String text){use(text,v->{});}
    private void mark(String stage){Bundle b=new Bundle();b.putString("step",stage);ins.sendStatus(2,b);}
    @Test public void sharePageToVideo()throws Exception{
        Context app=ins.getTargetContext();
        Connection owner=LocalLibrary.create(app.getFilesDir(),"Page handoff","");
        new Connection.Store(app).save(owner);
        String page="https://interactive-examples.mdn.mozilla.net/pages/tabbed/video.html";
        android.content.Intent share=new android.content.Intent(android.content.Intent.ACTION_SEND)
                .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT,page)
                .setClass(app,MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(share)){
            String link="HTTPS page or media link";
            seen("Review link in Web video downloader");
            use(link,v->assertEquals(page,((EditText)v).getText().toString()));
            click("Review link in Web video downloader");
            seen("Paste a public page");
            use(link,v->assertEquals(page,((EditText)v).getText().toString()));
            seen("Load preview");
            click("Close");
            seen("Add media");
            scenario.onActivity(a->assertFalse(MediaSheet.showing(a)));
            mark("shared page retained for explicit review and closed without saving");
        }
    }
    @Test public void editAcrossSwitch() throws Exception { editDraft(false); }
    @Test public void editAcrossRecreation() throws Exception { editDraft(true); }

    private void editDraft(boolean recreate) throws Exception {
        Context app=ins.getTargetContext();
        Connection owner=LocalLibrary.create(app.getFilesDir(),"Transient draft","");
        new Connection.Store(app).save(owner);
        String field="HTTPS page or media link";
        String page="https://interactive-examples.mdn.mozilla.net/pages/tabbed/video.html";
        String neutral="https://cdn.jsdelivr.net/gh/Tintos-ui/WingShelf@f3dc65e271e52745fdeb5b641cd9732637590c7e/vod/count.mpd";
        android.content.Intent share=new android.content.Intent(android.content.Intent.ACTION_SEND)
                .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT,page)
                .setClass(app,MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(share)){
            click("Review link in Web video downloader");
            seen("Paste a public page");
            seen("Load preview");
            // Emulate STOP/START while visiting the source, then paste using Android's actual edit action.
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED);
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
            use(field,v->{
                EditText e=(EditText)v;
                assertEquals(page,e.getText().toString());
                assertTrue(e.requestFocus());
                android.content.ClipboardManager clipboard=app.getSystemService(android.content.ClipboardManager.class);
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Public fixture",neutral+"x"));
                e.selectAll();
                assertTrue(e.onTextContextMenuItem(android.R.id.paste));
                assertEquals(neutral+"x",e.getText().toString());
                e.getText().delete(neutral.length(),neutral.length()+1);
                e.setSelection(neutral.indexOf("count"));
            });
            seen("Download DASH for review");
            if(recreate) scenario.recreate();
            else {
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED);
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
            }
            seen("Download DASH for review");
            use(field,v->{
                EditText e=(EditText)v;
                assertEquals(neutral,e.getText().toString());
                assertEquals(neutral.indexOf("count"),e.getSelectionStart());
                assertEquals(e.getSelectionStart(),e.getSelectionEnd());
            });
            click("Close");
            seen("Add media");
            mark(recreate?"Draft retained on Activity recreation":"Draft retained after two STOP/START cycles");
        }
    }
    @Test public void optionalMdnSave()throws Exception{
        String page="https://interactive-examples.mdn.mozilla.net/pages/tabbed/video.html";
        assertTrue(LocalResolver.supports(page));
        assertFalse(LocalResolver.supports(page+"?session=abc"));
        assertFalse(LocalResolver.supports("https://example.org/pages/tabbed/video.html"));
        Context app=ins.getTargetContext();
        Connection owner=LocalLibrary.create(app.getFilesDir(),"MDN sample","");
        new Connection.Store(app).save(owner);
        android.content.Intent share=new android.content.Intent(android.content.Intent.ACTION_SEND)
                .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT,page)
                .setClass(app,MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(share)){
            click("Review link in Web video downloader");
            click("Inspect MDN page with local resolver");seen("Review public MP4");click("Cancel");
            seen("Inspect MDN page with local resolver");
            assertEquals(0,LocalLibrary.storage(app.getFilesDir(),owner.deviceId).current.count);
            mark("cancelled proposal, empty library");
            click("Inspect MDN page with local resolver");seen("Review public MP4");
            use(page,v->assertTrue(((TextView)v).getText().toString().contains("/media/cc0-videos/flower.mp4")));
            click("Download MP4 preview");
            seen("File downloaded for review");
            assertEquals(0,LocalLibrary.storage(app.getFilesDir(),owner.deviceId).current.count);
            click("Save to MDN sample");
            // A non-empty library transitions to the WebView, away from the native empty state.
            waitForPage(scenario,"saved CC0 gallery","location.origin==="+JSONObject.quote(OfflineResources.origin(owner.deviceId))+
                " && document.querySelectorAll('#gallery .tile-hit').length===1");
            scenario.onActivity(a->assertFalse(MediaSheet.showing(a)));
            OfflineStore store=LocalLibrary.storage(app.getFilesDir(),owner.deviceId);
            assertEquals(1,store.current.count);
            String id=store.current.index.keySet().iterator().next();
            waitForPage(scenario,"exact saved tile","Array.from(document.querySelectorAll('#gallery [data-item-id]')).some(t=>"+
                    "t.dataset.itemId==="+JSONObject.quote(id)+" && t.getClientRects().length>0 && t.querySelector('.tile-hit'))");
            File saved=store.target(store.current.ref(id,"media"));
            assertEquals(1128375L,saved.length());
            byte[] hash=java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(saved.toPath()));
            StringBuilder digest=new StringBuilder();
            for(byte b:hash)digest.append(String.format(Locale.ROOT,"%02x",b&255));
            assertEquals("0cd83d944a6ca7822b4a8306cecc60a36e859b041f6702c6a1ad9ead78924451",digest.toString());
            WebVideo.verify(saved,()->false);
            mark("one saved CC0 MP4 with verified track and exact bytes");
        }
    }
}
