package de.eaglemobile.viewer;

import android.content.*;
import android.net.Uri;
import android.view.accessibility.AccessibilityNodeInfo;
import android.os.SystemClock;
import android.provider.MediaStore;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.regex.Pattern;
import org.junit.Test;
import static org.junit.Assert.*;

/** Separate control for the real system picker on a disposable Android image. */
public class VideoFilesTest {
    private UiDevice device;
    private void tap(String label)throws Exception{
        UiObject2 item=device.wait(Until.findObject(By.text(label).enabled(true)),12000);
        if(item==null){
            new UiScrollable(new UiSelector().scrollable(true)).scrollIntoView(new UiSelector().text(label));
            item=device.wait(Until.findObject(By.text(label).enabled(true)),10000);
        }
        assertNotNull("Missing "+label,item);
        // Resolve the text again at dispatch. The picker replaces its RecyclerView
        // nodes when the drawer animates and when the row gets its thumbnail.
        device.waitForIdle(2000);
        assertTrue("Cannot tap "+label,device.findObject(new UiSelector().text(label).enabled(true)).click());
    }
    // DocumentsUI can insert/remove roots while the drawer is visible. Dispatch
    // to the named row itself, never to a screen coordinate from a previous frame.
    private void chooseDownloads(){
        assertTrue("Missing roots drawer",device.wait(Until.hasObject(By.text("Open from")),10000));
        long until=SystemClock.elapsedRealtime()+12000;
        while(SystemClock.elapsedRealtime()<until){
            AccessibilityNodeInfo root=InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .getRootInActiveWindow();
            if(root!=null && !root.findAccessibilityNodeInfosByText("Open from").isEmpty()){
                for(AccessibilityNodeInfo label:root.findAccessibilityNodeInfosByText("Downloads")){
                    if(!"Downloads".contentEquals(String.valueOf(label.getText())) ||
                            !label.isVisibleToUser() || !label.isEnabled())continue;
                    AccessibilityNodeInfo row=label;
                    while(row!=null && !row.isClickable())row=row.getParent();
                    if(row!=null && row.isEnabled() && row.isVisibleToUser() &&
                            !row.findAccessibilityNodeInfosByText("Downloads").isEmpty() &&
                            row.performAction(AccessibilityNodeInfo.ACTION_CLICK))return;
                }
            }
            SystemClock.sleep(100);
        }
        fail("No actionable Downloads root");
    }

    @Test public void chooseFile()throws Exception{
        org.junit.Assume.assumeTrue("yes".equals(InstrumentationRegistry.getArguments().getString("disposable")));
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
        Connection.Store registry=new Connection.Store(app);
        if(registry.list().isEmpty())registry.save(LocalLibrary.create(app.getFilesDir(),"Video Lab",""));
        Connection c=registry.load();
        assertEquals(1,registry.list().size());
        assertTrue(c.local()&&"Video Lab".equals(c.displayName()));
        int before=LocalLibrary.storage(app.getFilesDir(),c.deviceId).current.count;
        ContentResolver resolver=app.getContentResolver();
        ContentValues fields=new ContentValues();
        String name="WingShelfFixture.mp4";
        fields.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
        fields.put(MediaStore.MediaColumns.MIME_TYPE,"video/mp4");
        fields.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri uri=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,fields);
        assertNotNull(uri);
        try{
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            try(InputStream in=app.getAssets().open("diagnostics/avc.mp4");OutputStream out=resolver.openOutputStream(uri)){
                byte[] buffer=new byte[4096];int n;
                while((n=in.read(buffer))!=-1){out.write(buffer,0,n);bytes.write(buffer,0,n);}
            }
            fields.clear();fields.put(MediaStore.MediaColumns.IS_PENDING,0);
            assertEquals(1,resolver.update(uri,fields,null,null));
            Intent link=new Intent(app,MainActivity.class).setAction(Intent.ACTION_SEND)
                .setType("text/plain").putExtra(Intent.EXTRA_TEXT,"https://unreachable.example/movie.mp4")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try(ActivityScenario<MainActivity> activity=ActivityScenario.launch(link)){
                assertTrue(device.wait(Until.hasObject(By.text("Load preview")),60000));
                tap("Load preview");
                assertTrue(device.wait(Until.hasObject(By.textContains("No file imported")),60000));
                // A legacy UiObject.click can return false after DocumentsUI has
                // already replaced the window. Activate the native app button once
                // and require the system picker and byte proof below.
                String choose="Choose a downloaded file";
                BySelector fallback=By.pkg(app.getPackageName()).text(choose).enabled(true).clickable(true);
                if(!device.wait(Until.hasObject(fallback),12000))
                    new UiScrollable(new UiSelector().scrollable(true)).scrollIntoView(new UiSelector().text(choose));
                assertTrue("Missing fallback",device.wait(Until.hasObject(fallback),10000));
                device.waitForIdle(2000);
                AccessibilityNodeInfo root=InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation().getRootInActiveWindow();
                assertNotNull(root);
                AccessibilityNodeInfo target=null;
                for(AccessibilityNodeInfo n:root.findAccessibilityNodeInfosByText(choose)){
                    if(choose.contentEquals(String.valueOf(n.getText())) &&
                        app.getPackageName().contentEquals(String.valueOf(n.getPackageName())) &&
                        n.isVisibleToUser() && n.isClickable() && n.isEnabled()){
                        assertNull("Ambiguous fallback",target);
                        target=n;
                    }
                }
                assertNotNull("No visible fallback button",target);
                assertTrue("Could not activate fallback",target.performAction(AccessibilityNodeInfo.ACTION_CLICK));
                // AOSP and Google APIs images ship DocumentsUI under different package names.
                UiObject2 picker=device.wait(Until.findObject(By.pkg(Pattern.compile(
                    "com[.](google[.])?android[.]documentsui"))),60000);
                if(picker==null){
                    activity.onActivity(a->android.util.Log.e("VideoLab","Picker missing, sheet="+MediaSheet.showing(a)
                            +" ready="+a.libraryReady()+" finishing="+a.isFinishing()));
                    fail("Expected the system document picker, current package "+device.getCurrentPackageName()
                            +", retry visible "+device.hasObject(By.text("Retry preview")));
                }
                android.util.Log.i("VideoLab","Document picker "+picker.getApplicationPackage());
                // Recent is asynchronously rebuilt while MediaStore publishes the thumbnail.
                // Navigate to the known directory, then resolve the row after the drawer closes.
                UiObject2 roots=device.wait(Until.findObject(By.desc("Show roots")),10000);
                assertNotNull("No Downloads drawer",roots);
                roots.click();
                chooseDownloads();
                assertTrue("Downloads drawer still open",device.wait(Until.gone(By.text("Open from")),10000));
                assertTrue("Downloads not showing fixture",device.wait(Until.hasObject(By.text(name)),20000));
                tap(name);
                // Single-open pickers return immediately. Multi-select needs an enabled Open.
                UiObject2 open=device.wait(Until.findObject(By.text(Pattern.compile("(?i)open")).enabled(true)),4000);
                if(open!=null)open.click();
                assertTrue("DocumentsUI did not return the selected MP4 for review",
                    device.wait(Until.hasObject(By.text("Import into Video Lab?")),30000));
                assertEquals(before,LocalLibrary.storage(app.getFilesDir(),c.deviceId).current.count);
                device.findObject(By.res("android","button1")).click();
                for(int i=0;i<240;i++){
                    OfflineStore store=LocalLibrary.storage(app.getFilesDir(),c.deviceId);
                    if(store.current.count==before+1){
                        for(String id:store.current.index.keySet()){
                            OfflineStore.Ref r=store.current.ref(id,"media");
                            if("video/mp4".equals(r.type)&&Arrays.equals(bytes.toByteArray(),Files.readAllBytes(store.target(r).toPath()))){
                                android.util.Log.i("VideoLab","Files picker verified "+bytes.size()+" bytes");
                                return;
                            }
                        }
                        fail("Unexpected content");
                    }
                    SystemClock.sleep(250);
                }
                fail("Missing imported copy");
            }
        }finally{resolver.delete(uri,null,null);}
    }
}
