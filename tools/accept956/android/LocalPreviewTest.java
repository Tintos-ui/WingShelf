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

public final class LocalPreviewTest {
    private final Instrumentation ins=InstrumentationRegistry.getInstrumentation();
    private View search(View v,String key){
        if(!v.isShown())return null;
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
        ins.runOnMainSync(()->{
            for(View root:WindowInspector.getGlobalWindowViews())
                mark("focus="+root.hasWindowFocus()+" shown="+root.isShown()+
                     " library="+(search(root,"Shapes lab")!=null)+" opening="+(search(root,"Opening library")!=null)+
                     " locked="+(search(root,"Libraries unavailable")!=null)+" button="+(search(root,text)!=null));
        });
        throw new AssertionError("Missing UI: "+text);
    }
    private void click(String text){use(text,v->{
        if(v instanceof CheckedTextView){
            ListView l=(ListView)v.getParent();int i=l.getPositionForView(v);
            assertTrue(l.performItemClick(v,i,l.getItemIdAtPosition(i)));
        }else if(v instanceof CheckBox){
            // CompoundButton toggles even with no OnClickListener. Verify the actual selection.
            CheckBox box=(CheckBox)v;
            assertFalse(text+" preselected",box.isChecked());
            box.performClick();
            assertTrue(text+" not selected",box.isChecked());
        }else assertTrue(text,v.performClick());
    });}
    private void seen(String text){use(text,v->{});}
    private void mark(String stage){Bundle b=new Bundle();b.putString("step",stage);ins.sendStatus(2,b);}
    @Test public void sparseReview()throws Exception{
        assertTrue(BuildConfig.DEBUG&&!BuildConfig.USB_REVIEW&&Build.FINGERPRINT.contains("sdk"));
        Context app=ins.getTargetContext();
        Connection owner=LocalLibrary.create(app.getFilesDir(),"Sparse review","");
        OfflineStore store=LocalLibrary.storage(app.getFilesDir(),owner.deviceId);
        String bad=null;
        for(String file:new String[]{"Sparse8.webm","Sparse9.webm"}){
            try(InputStream in=ins.getContext().getAssets().open(file)){
                String id=LocalLibrary.add(store,in,file,"video/webm",null).getString("id");
                if(file.startsWith("Sparse8"))bad=id;
            }
        }
        File corrupt=store.target(store.current.ref(bad,"media"));
        Files.write(corrupt.toPath(),new byte[(int)corrupt.length()]);
        String baseline=store.current.file.getName();
        new Connection.Store(app).save(owner);
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
            seen("Auto Tagger · Local preview");
            click("Auto Tagger · Local preview");click("Sparse8 · WEBM");click("Sparse9 · WEBM");click("Preview (2/4)");
            seen("Local preview · 1 selected");
            seen("Skipped · Sparse8 · Cannot decode this file.");
            seen("3 JPEG previews");
            for(String label:new String[]{"900 ms","4500 ms","8100 ms"})
                use("Sparse9 · "+label,v->assertTrue(((CheckBox)v).isChecked()));
            seen("AI suggestions unavailable");
            mark("per-item Sparse8 decode error; Sparse9 in local review with 900/4500/8100 ms; transport unavailable");
            click("Close");
            assertEquals(baseline,LocalLibrary.storage(app.getFilesDir(),owner.deviceId).current.file.getName());
        }
    }
    @Test public void draftReview()throws Exception{
        assertTrue(BuildConfig.DEBUG&&!BuildConfig.USB_REVIEW);
        assertTrue(Build.FINGERPRINT.contains("sdk"));
        Context app=ins.getTargetContext();
        Connection owner=LocalLibrary.create(app.getFilesDir(),"Shapes lab","");
        OfflineStore store=LocalLibrary.storage(app.getFilesDir(),owner.deviceId);
        Bitmap source=Bitmap.createBitmap(64,48,Bitmap.Config.ARGB_8888);
        source.eraseColor(0xff0044ff);ByteArrayOutputStream png=new ByteArrayOutputStream();
        source.compress(Bitmap.CompressFormat.PNG,100,png);source.recycle();
        String still=LocalLibrary.add(store,new ByteArrayInputStream(png.toByteArray()),"Blue.png","image/png",
            new JSONObject().put("annotation","Blue rectangle").put("tags",new JSONArray().put("Manual"))).getString("id");
        ByteArrayOutputStream out=new ByteArrayOutputStream();VideoGif gif=new VideoGif(out,64,48);
        int[] pixels=new int[64*48];Arrays.fill(pixels,0xff0022ff);gif.frame(pixels,11);Arrays.fill(pixels,0xffff4400);gif.frame(pixels,29);gif.finish();
        String motion=LocalLibrary.add(store,new ByteArrayInputStream(out.toByteArray()),"Moving.gif","image/gif",null).getString("id");
        String baseline=store.current.file.getName();
        // The store prunes obsolete snapshot files on commit. Read the actual
        // expected rows now so Undo is compared with the pre-edit catalog.
        Map<String,JSONObject> before=new HashMap<>();
        for(String id:Arrays.asList(still,motion))before.put(id,new JSONObject(store.row(id).toString()));
        new Connection.Store(app).save(owner);
        assertEquals(owner.deviceId,new Connection.Store(app).load().deviceId);
        assertEquals(2,LocalLibrary.storage(app.getFilesDir(),owner.deviceId).current.count);
        mark("seeded two originals in active library");
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
            String entry="Library chat · Prepare sources";
            click(entry);
            seen("Metadata only · 2 local items");
            click("Model roles and availability");
            seen("No verified provider");seen("Chat · Review");seen("Text embedding · No caption index");
            click("Back to sources");
            click("With description (1)");seen("Filter · With description");seen("Showing 1 of 1");seen("Choose fields · Blue");
            click("Missing description (1)");seen("Filter · Missing description");seen("Showing 1 of 1");seen("Choose fields · Moving");
            click("Reset search");seen("Showing 2 of 2");
            use("Title, tag, description or ID",v->((EditText)v).setText("blue manual"));
            click("Search metadata");seen("Showing 1 of 1");
            click("Choose fields · Blue");click("Tags · Manual");click("Add selected fields");
            click("Reset search");seen("Showing 2 of 2");
            click("Choose fields · Moving");click("Title · Moving");click("Add selected fields");
            click("Review sources (2/4)");
            String ask="Which item has a tag?";
            use("Question for this draft",v->((EditText)v).setText(ask));
            click("Preview local draft");seen("Draft only · Nothing sent");
            use(ask,v->assertEquals(ask+"\n\nS1\nTags · Manual\n\nS2\nTitle · Moving",((TextView)v).getText().toString()));
            mark("verified exact selected fields only, two ordered sources");
            click("Edit draft");click("Remove S1");
            use("Question for this draft",v->assertEquals(ask,((EditText)v).getText().toString()));
            click("Preview local draft");seen("Draft only · Nothing sent");
            use(ask,v->assertEquals(ask+"\n\nS1\nTitle · Moving",((TextView)v).getText().toString()));
            click("Discard");click(entry);
            seen("Choose fields · Moving");seen("Choose fields · Blue");click("Discard");
            seen(entry);
            assertEquals(baseline,LocalLibrary.storage(app.getFilesDir(),owner.deviceId).current.file.getName());
            mark("roles unavailable, source removed and renumbered, draft discarded, catalog unchanged");
        }
    }
    @Test public void libraryPreview()throws Exception{
        assertTrue(BuildConfig.DEBUG&&BuildConfig.USB_REVIEW);
        assertTrue(Build.FINGERPRINT.contains("sdk"));
        Context app=ins.getTargetContext();
        Connection owner=LocalLibrary.create(app.getFilesDir(),"Shapes lab","");
        OfflineStore store=LocalLibrary.storage(app.getFilesDir(),owner.deviceId);
        Bitmap source=Bitmap.createBitmap(64,48,Bitmap.Config.ARGB_8888);
        source.eraseColor(0xff0044ff);ByteArrayOutputStream png=new ByteArrayOutputStream();
        source.compress(Bitmap.CompressFormat.PNG,100,png);source.recycle();
        String still=LocalLibrary.add(store,new ByteArrayInputStream(png.toByteArray()),"Blue.png","image/png",
            new JSONObject().put("tags",new JSONArray().put("Manual"))).getString("id");
        ByteArrayOutputStream out=new ByteArrayOutputStream();VideoGif gif=new VideoGif(out,64,48);
        int[] pixels=new int[64*48];Arrays.fill(pixels,0xff0022ff);gif.frame(pixels,11);Arrays.fill(pixels,0xffff4400);gif.frame(pixels,29);gif.finish();
        String motion=LocalLibrary.add(store,new ByteArrayInputStream(out.toByteArray()),"Moving.gif","image/gif",null).getString("id");
        String baseline=store.current.file.getName();
        // The store prunes obsolete snapshot files on commit. Read the actual
        // expected rows now so Undo is compared with the pre-edit catalog.
        Map<String,JSONObject> before=new HashMap<>();
        for(String id:Arrays.asList(still,motion))before.put(id,new JSONObject(store.row(id).toString()));
        new Connection.Store(app).save(owner);
        assertEquals(owner.deviceId,new Connection.Store(app).load().deviceId);
        assertEquals(2,LocalLibrary.storage(app.getFilesDir(),owner.deviceId).current.count);
        mark("seeded two originals in active library");
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
            seen("Auto Tagger · Local preview");mark("local home");SystemClock.sleep(1500);
            click("Auto Tagger · Local preview");click("Blue · PNG");click("Preview (1/4)");
            seen("1 JPEG preview");click("Close");
            assertEquals(baseline,LocalLibrary.storage(app.getFilesDir(),owner.deviceId).current.file.getName());
            mark("single preview cancelled without write");
            click("Auto Tagger · Local preview");click("Moving · GIF");click("Preview (1/4)");
            seen("2 JPEG previews");
            use("Moving · Frame 1",v->((CheckBox)v).performClick());
            seen("1 JPEG preview");click("Check USB runner");seen("Prepared on phone · 1 JPEG · Nothing sent");
            click("Close");assertEquals(baseline,LocalLibrary.storage(app.getFilesDir(),owner.deviceId).current.file.getName());
            mark("frozen one-frame review cancelled before invitation");
            click("Auto Tagger · Local preview");click("Blue · PNG");click("Moving · GIF");click("Preview (2/4)");
            seen("3 JPEG previews");mark("two local items, three samples");
            use("Moving · Frame 1",v->{CheckBox box=(CheckBox)v;assertTrue(box.isChecked());box.performClick();});
            seen("2 JPEG previews");
            use("Moving · Frame 1",v->{
                CheckBox box=(CheckBox)v;
                LinearLayout parent=(LinearLayout)box.getParent();
                CheckBox other=(CheckBox)parent.getChildAt(parent.indexOfChild(box)+1);
                assertTrue(other.isChecked());assertFalse(other.isEnabled());
                box.performClick();assertTrue(other.isEnabled());
            });
            seen("3 JPEG previews");mark("sample opt-out, last-frame guard and restoration");
            assertEquals(baseline,LocalLibrary.storage(app.getFilesDir(),owner.deviceId).current.file.getName());
            click("Check USB runner");seen("Prepared on phone · 3 JPEGs · Nothing sent");seen("USB invitation");
            try(Socket test=new Socket("127.0.0.1",49524)){
                test.setSoTimeout(8000);test.getOutputStream().write("neutral-lab".getBytes(StandardCharsets.US_ASCII));
                byte[] code=new byte[64];new DataInputStream(test.getInputStream()).readFully(code);
                use("USB invitation",v->((EditText)v).setText(new String(code,StandardCharsets.US_ASCII)));
            }
            click("Connect and check models");seen("Choose a vision model to check availability");click("synthetic:vision · 888888888888");seen("Review before sending");seen("Development build");
            click("Send 2 selected to this PC");seen("Review · synthetic:vision");mark("explicit consent, synthetic proposals");
            use("Suggested tags",v->assertEquals("fixture_color, fixture_shape",((EditText)v).getText().toString()));
            click("Include Blue");click("Edit title and description");
            click("Replace title");click("Replace description");
            use("Suggested title",v->((EditText)v).setText("Reviewed blue"));
            use("Suggested description",v->((EditText)v).setText("Blue square"));
            click("Include Moving");click("Review changes");seen("Apply to 2 on this device?");
            assertEquals(baseline,LocalLibrary.storage(app.getFilesDir(),owner.deviceId).current.file.getName());
            click("Back");click("Review changes");seen("Apply to 2 on this device?");
            use("Apply",v->{if(!(v instanceof Button))throw new AssertionError("Expected confirmation");v.performClick();});
            seen("Undo reviewed metadata");
            OfflineStore saved=LocalLibrary.storage(app.getFilesDir(),owner.deviceId);
            assertEquals("Reviewed blue",saved.row(still).getString("name"));
            assertEquals("Blue square",saved.row(still).getString("annotation"));
            assertEquals("[\"Manual\",\"fixture_color\",\"fixture_shape\"]",saved.row(still).getJSONArray("tags").toString());
            assertEquals("Moving",saved.row(motion).getString("name"));
            assertEquals("[\"fixture_color\",\"fixture_shape\"]",saved.row(motion).getJSONArray("tags").toString());
            mark("applied only reviewed fields");
            click("Undo reviewed metadata");seen("Undo last batch?");click("Undo");
            long end=SystemClock.elapsedRealtime()+30000;
            do{
                OfflineStore restored=LocalLibrary.storage(app.getFilesDir(),owner.deviceId);
                if(restored.row(still).getString("name").equals("Blue")){
                    for(String id:Arrays.asList(still,motion)){
                        for(String key:Arrays.asList("name","annotation","tags"))
                            assertEquals(before.get(id).get(key).toString(),restored.row(id).get(key).toString());
                        assertArrayEquals(id.equals(still)?png.toByteArray():out.toByteArray(),
                            Files.readAllBytes(restored.target(restored.current.ref(id,"media")).toPath()));
                    }
                    mark("undo restored both rows and original media bytes");return;
                }
                SystemClock.sleep(200);
            }while(SystemClock.elapsedRealtime()<end);
            fail("Undo failed");
        }
    }
}
