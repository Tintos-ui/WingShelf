package de.eaglemobile.viewer;

import android.app.Instrumentation;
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

public final class DownloadInputTest {
    private final Instrumentation ins=InstrumentationRegistry.getInstrumentation();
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
    private static void edit(EditText field,boolean keyboard,boolean insert){
        if(keyboard){
            android.view.inputmethod.InputConnection input=field.onCreateInputConnection(
                    new android.view.inputmethod.EditorInfo());
            assertNotNull(input);
            try{
                if(insert)assertTrue(input.commitText(" ",1));
                else assertTrue(input.deleteSurroundingText(1,0));
            }finally{input.closeConnection();}
        }else{
            int key=insert?KeyEvent.KEYCODE_SPACE:KeyEvent.KEYCODE_DEL;
            assertTrue(field.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,key)));
            field.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,key));
        }
    }
    private static final String URL="https://cdn.jsdelivr.net/gh/Tintos-ui/WingShelf@f3dc65e271e52745fdeb5b641cd9732637590c7e/vod/count.mpd";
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
            seen("Add media");
            OfflineStore store=LocalLibrary.storage(app.getFilesDir(),owner.deviceId);
            assertEquals(1,store.current.count);
            String id=store.current.index.keySet().iterator().next();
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
    @Test public void downloadInput()throws Exception{
        Context app=ins.getTargetContext();
        Connection owner=LocalLibrary.create(app.getFilesDir(),"Downloader lab","");
        new Connection.Store(app).save(owner);
        assertEquals(URL,CaptureSource.checked(URL).toASCIIString());mark("exact validator accepted @ in path");
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
            click("Add media");click("Web video downloader");
            String hint="HTTPS page or media link";
            int[] point=new int[2];boolean[] blocked={false},visible={false};
            use(hint,v->{
                blocked[0]=((((WindowManager.LayoutParams)v.getRootView().getLayoutParams()).flags&WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)!=0);
                v.getLocationOnScreen(point);point[0]+=v.getWidth()/2;point[1]+=v.getHeight()/2;
            });
            mark("ALT_FOCUSABLE_IM="+blocked[0]);
            long now=SystemClock.uptimeMillis();
            for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
                MotionEvent motion=MotionEvent.obtain(now,SystemClock.uptimeMillis(),action,point[0],point[1],0);
                motion.setSource(InputDevice.SOURCE_TOUCHSCREEN);ins.sendPointerSync(motion);motion.recycle();
            }
            for(int i=0;i<50&&!visible[0];i++){SystemClock.sleep(300);use(hint,v->visible[0]=v.hasFocus()&&v.getRootWindowInsets().isVisible(WindowInsets.Type.ime()));}
            mark("imeVisible="+visible[0]);
            use(hint,v->{
                EditText field=(EditText)v;
                android.content.ClipboardManager clipboard=app.getSystemService(android.content.ClipboardManager.class);
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("fixture",URL));
                assertTrue(field.onTextContextMenuItem(android.R.id.paste));assertEquals(URL,field.getText().toString());
            });
            seen("Request to cdn.jsdelivr.net");seen("Download DASH for review");mark("context paste exact DASH target");
            if(visible[0]){
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
                for(int i=0;i<40&&visible[0];i++){SystemClock.sleep(250);use(hint,v->visible[0]=v.getRootWindowInsets().isVisible(WindowInsets.Type.ime()));}
                assertFalse(visible[0]);
                use(hint,v->assertEquals(URL,((EditText)v).getText().toString()));
                mark("Back hid keyboard, retained URL and sheet");
            }else fail("No soft keyboard on touch device");
            // Back just dismissed the IME. Global hardware injections can be consumed
            // before reaching the editor. Exercise both editor input routes directly.
            int cursor=URL.indexOf("/count");
            for(boolean keyboard:new boolean[]{true,false}){
                use(hint,v->{
                    EditText field=(EditText)v;
                    assertTrue("The URL must remain focused after Back",field.hasFocus());
                    field.setSelection(cursor);
                    assertEquals(cursor,field.getSelectionStart());
                    edit(field,keyboard,true);
                    assertEquals(URL.replace("vod/","vod /"),field.getText().toString());
                    assertEquals(cursor+1,field.getSelectionStart());
                });
                seen("Remove the space or line break at position 93");
                use(hint,v->{
                    EditText field=(EditText)v;
                    edit(field,keyboard,false);
                    assertEquals(URL,field.getText().toString());
                    assertEquals(cursor,field.getSelectionStart());
                });
                seen("Download DASH for review");
                mark(keyboard?"IME connection insertion and deletion":"editor hardware insertion and deletion");
            }
            click("Review longer stream…");
            seen("Download a longer stream?");
            click("Cancel");
            use(hint,v->assertEquals(URL,((EditText)v).getText().toString()));
            seen("Download DASH for review");mark("extended consent cancelled, URL retained");
            use(hint,v->{((EditText)v).getText().clear();assertEquals(0,((EditText)v).length());});
            assertFalse(blocked[0]);mark("cleared");
            use(hint,v->{
                EditText field=(EditText)v;
                app.getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("fixture",URL.replace("vod/","vod\n/")));
                assertTrue(field.onTextContextMenuItem(android.R.id.paste));
            });
            seen("Remove the space or line break at position 93");mark("line break blocked before network");
            if("true".equals(InstrumentationRegistry.getArguments().getString("publicDash"))){
                use(hint,v->{EditText f=(EditText)v;f.selectAll();
                    app.getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("fixture",URL));
                    assertTrue(f.onTextContextMenuItem(android.R.id.paste));assertEquals(URL,f.getText().toString());
                });
                mark("external fixture requested");click("Download DASH for review");
                seen("Download this video with audio?");
                seen("cdn.jsdelivr.net · 8.00 s");
                click("Download for review");
                seen("File downloaded for review");mark("verified video ready to save");
            }
        }
    }
}
