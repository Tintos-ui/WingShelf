package de.eaglemobile.viewer;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static de.eaglemobile.viewer.VectorIndex.*;

/** Standalone synthetic structure test. Never connect a provider or read an existing library. */
public final class CaptionDeviceTest {
    private static final String DIGEST=String.join("",Collections.nCopies(64,"a"));
    private static final Model TEST=new Model("synthetic:structure",DIGEST,3,DIGEST);
    private static final float[] Q={1,0,0};
    private static final String QUERY="query.embed",ROLE="embedding";
    private final Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
    private File ledger(){return new File(app.getCacheDir(),"caption-contract.bin");}
    private File db(String lib){return new File(app.getNoBackupFilesDir(),"descriptions-"+lib+".db");}
    private File frames(){return new File(app.getNoBackupFilesDir(),"test-frame-contract.db");}
    private void mark(String s){Bundle b=new Bundle();b.putString("step",s);InstrumentationRegistry.getInstrumentation().sendStatus(2,b);}
    private void guard(){assertTrue(BuildConfig.DEBUG&&!BuildConfig.USB_REVIEW&&Build.FINGERPRINT.contains("sdk"));}
    private LocalTrashStore trash(String lib)throws Exception{return new LocalTrashStore(new File(app.getFilesDir(),"trash"),lib);}
    private OfflineStore store(String lib)throws Exception{return LocalLibrary.storage(app.getFilesDir(),lib);}
    private interface Task {void check()throws Exception;}
    private void stale(Task action)throws Exception{
        try{action.check();fail("Accepted superseded evidence");}
        catch(IOException|IllegalStateException expected){}
    }
    private String seed(Connection owner,byte[] png)throws Exception{
        String lib=owner.deviceId;
        OfflineStore off=store(lib);
        String id=LocalLibrary.add(off,new ByteArrayInputStream(png),"Neutral.png","image/png",
            new JSONObject().put("annotation","Blue rectangle").put("tags",new JSONArray().put("test"))).getString("id");
        assertFalse(db(lib).exists());
        LibraryDraft d=new LibraryDraft(off,trash(lib));DeviceVectorStore.checkExisting(app,d);
        assertTrue(d.stored.isEmpty());assertFalse(db(lib).exists());
        try(DeviceVectorStore adapter=new DeviceVectorStore(db(lib))){
            CaptionRevision r=new CaptionCatalog(d,adapter.index).rows.get(id);
            assertNotNull(r);adapter.index.track(r.indexed,null);
            new CaptionSpace(adapter.index,lib,TEST).store(ROLE,"caption.embed",TEST,r,Collections.singletonMap(WHOLE,Q));
            assertEquals(1,adapter.index.size());
        }
        return id;
    }
    @Test public void seedCatalog()throws Exception{
        guard();assertFalse(ledger().exists());
        Bitmap b=Bitmap.createBitmap(72,48,Bitmap.Config.ARGB_8888);b.eraseColor(0xff1144cc);
        ByteArrayOutputStream stream=new ByteArrayOutputStream();
        assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,stream));b.recycle();
        Connection a=LocalLibrary.create(app.getFilesDir(),"Caption A","");
        Connection bLib=LocalLibrary.create(app.getFilesDir(),"Caption B","");
        assertNotEquals(a.deviceId,bLib.deviceId);
        String first=seed(a,stream.toByteArray()),second=seed(bLib,stream.toByteArray());
        assertEquals(store(a.deviceId).current.ref(first,"media").revision,store(bLib.deviceId).current.ref(second,"media").revision);
        try(DeviceVectorStore frameDb=new DeviceVectorStore(frames())){
            Item clip=new Item(a.deviceId,"sample",DIGEST,Kind.VIDEO);
            frameDb.index.track(clip,null);
            Map<Long,float[]> values=new LinkedHashMap<>();
            values.put(900L,new float[]{0,1,0});values.put(4500L,Q);values.put(8100L,new float[]{0,0,1});
            frameDb.index.upsertBatch(TEST,clip,values);
        }
        new Connection.Store(app).save(a);
        try(DataOutputStream o=new DataOutputStream(new FileOutputStream(ledger()))){
            o.writeInt(android.os.Process.myPid());o.writeUTF(a.deviceId);o.writeUTF(first);o.writeUTF(bLib.deviceId);o.writeUTF(second);
        }
        mark("SYNTHETIC ONLY two libraries, identical PNG, three frame offsets, pid="+android.os.Process.myPid());
    }
    @Test public void afterProcessRestart()throws Exception{
        guard();String a,b,x,y;
        try(DataInputStream in=new DataInputStream(new FileInputStream(ledger()))){
            assertNotEquals(in.readInt(),android.os.Process.myPid());
            a=in.readUTF();x=in.readUTF();b=in.readUTF();y=in.readUTF();assertEquals(-1,in.read());
        }
        assertEquals(a,new Connection.Store(app).load().deviceId);
        try(DeviceVectorStore adapter=new DeviceVectorStore(frames())){
            VectorIndex index=adapter.index;
            List<Hit> hits=index.assets(TEST,Q,a,Kind.VIDEO,3,()->false,h->true);
            assertEquals(1,hits.size());assertEquals(4500L,hits.get(0).frameMs);
            assertEquals(8100L,index.assets(TEST,new float[]{0,0,1},a,Kind.VIDEO,1,()->false,h->true).get(0).frameMs);
            assertTrue(index.search(TEST,Q,Collections.singleton(b),null,1).isEmpty());
        }
        mark("SYNTHETIC ONLY process restart pid="+android.os.Process.myPid()+" best frames 4500 and 8100 ms");
        OfflineStore off=store(a);LocalTrashStore bin=trash(a);
        byte[] original=Files.readAllBytes(off.target(off.current.ref(x,"media")).toPath());
        Set<String> only=Collections.singleton(x);
        try(DeviceVectorStore adapter=new DeviceVectorStore(db(a))){
            VectorIndex index=adapter.index;
            LibraryDraft old=new LibraryDraft(off,bin);
            CaptionCatalog prior=new CaptionCatalog(old,index);
            assertEquals(only,prior.stored);
            assertEquals(x,prior.find(index,TEST,TEST,ROLE,QUERY,Q,2,only).get(0).item.id);
            old.include(old.search("rectangle",1).get(0),false,true,false);
            LocalLibrary.edit(off,x,new JSONObject().put("annotation","New description"));
            stale(()->old.preview("Question"));
            stale(()->prior.find(index,TEST,TEST,ROLE,QUERY,Q,2,only));
            CaptionCatalog edited=new CaptionCatalog(new LibraryDraft(off,bin),index);
            assertTrue(edited.stored.isEmpty());assertEquals(0,index.size());
            CaptionRevision revision=edited.rows.get(x);
            index.track(revision.indexed,null);
            stale(()->prior.rows.get(x).replace(index,TEST,Collections.singletonMap(WHOLE,Q)));
            revision.replace(index,TEST,Collections.singletonMap(WHOLE,Q));
            LocalLibrary.edit(off,x,new JSONObject().put("tags",new JSONArray().put("manual")));
            CaptionCatalog tags=new CaptionCatalog(new LibraryDraft(off,bin),index);
            assertEquals(only,tags.stored);
            bin.move(off,only,false);bin.reconcile(off);
            stale(()->tags.find(index,TEST,TEST,ROLE,QUERY,Q,1,only));
            assertTrue(new CaptionCatalog(new LibraryDraft(off,bin),index).rows.isEmpty());
            assertEquals(0,index.size());
            bin.restore(off,only);
            CaptionCatalog restored=new CaptionCatalog(new LibraryDraft(off,bin),index);
            assertTrue(restored.rows.containsKey(x));assertTrue(restored.stored.isEmpty());
            assertArrayEquals(original,Files.readAllBytes(off.target(off.current.ref(x,"media")).toPath()));
            assertEquals("New description",off.row(x).getString("annotation"));
            assertEquals("manual",off.row(x).getJSONArray("tags").getString(0));
        }
        LibraryDraft other=new LibraryDraft(store(b),trash(b));DeviceVectorStore.checkExisting(app,other);
        assertEquals(Collections.singleton(y),other.stored);
        assertEquals(y,other.search("rectangle",1,LibraryDraft.Filter.STORED).get(0).id);
        assertEquals("Blue rectangle",store(b).row(y).getString("annotation"));
        mark("description invalidated, late answer and draft rejected, tags kept, trash/restore byte-equal and B unaffected");
    }
}
