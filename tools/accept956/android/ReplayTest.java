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

import java.net.URI;
import java.util.function.BooleanSupplier;
import javax.net.ssl.HttpsURLConnection;
import android.media.MediaMetadataRetriever;
public final class ReplayTest {
    private final Instrumentation ins=InstrumentationRegistry.getInstrumentation();
    private static final URI ADDRESS=URI.create("https://example.org/test.mp4");
    private static final String TYPE="video/mp4";
    private static final BooleanSupplier GO=()->false;
    private static final class Fixture extends HttpsURLConnection {
        final File source;
        String encoding,transfer;
        int status=200,opens;
        Fixture(File source)throws Exception{super(ADDRESS.toURL());this.source=source;}
        public int getResponseCode(){return status;}
        public String getHeaderField(String name){return "Transfer-Encoding".equalsIgnoreCase(name)?transfer:null;}
        public String getContentType(){return "application/mp4";}
        public String getContentEncoding(){return encoding;}
        public long getContentLengthLong(){return source.length();}
        public InputStream getInputStream()throws IOException{opens++;return new FileInputStream(source);}
        public void connect(){throw new AssertionError();}
        public boolean usingProxy(){return false;}
        public void disconnect(){}
        public String getCipherSuite(){throw new AssertionError();}
        public java.security.cert.Certificate[] getLocalCertificates(){throw new AssertionError();}
        public java.security.cert.Certificate[] getServerCertificates(){throw new AssertionError();}
    }
    private void mark(String stage){Bundle b=new Bundle();b.putString("step",stage);ins.sendStatus(2,b);}
    @Test public void libraryPreview()throws Exception{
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
        String[] expected={"6b5f18e959e34b93d4d5c17f7d89aa2f91296bf5ba75929112f21f0a70f9286c","450584736b1f51d45075aef64d2cb726ab67acdebeb31a4a42088f08fc0fae58","a4d71f1e7128e07af623282f40fb3cea58274a28e8f14ab6b3e249ec36d9e6fb"};
        int i=0;
        for(VisionFrames v:VisionFrames.prepare(store,store.current,Arrays.asList(still,motion)))for(byte[] jpeg:v.frames){
            assertEquals(expected[i], hex(java.security.MessageDigest.getInstance("SHA-256").digest(jpeg)));
            mark("neutral"+i+"="+android.util.Base64.encodeToString(jpeg,android.util.Base64.NO_WRAP));i++;
        }
        assertEquals(3,i);
    }
    static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.ROOT,"%02x",x&255));return s.toString();}
    static String hash(File f)throws Exception{
        java.security.MessageDigest d=java.security.MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(f)){byte[] buf=new byte[65536];for(int n;(n=in.read(buf))!=-1;)d.update(buf,0,n);}
        return hex(d.digest());
    }
    private void stage(String stage){mark(stage+" elapsedMs="+SystemClock.elapsedRealtime()+" heapBytes="+(Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory())+" nativeBytes="+Debug.getNativeHeapAllocatedSize());}
    @Test public void longClip()throws Exception{
        File root=Files.createTempDirectory(ins.getTargetContext().getCacheDir().toPath(),"synthetic").toFile();
        Connection c=LocalLibrary.create(root,"Test pattern","");
        OfflineStore store=LocalLibrary.storage(root,c.deviceId);
        File source=new File(root,"source.mp4");
        try(InputStream in=ins.getContext().getAssets().open("source.mp4")){Files.copy(in,source.toPath());}
        long size=source.length();
        assertTrue(size>128L*1024*1024);
        String original=hash(source);
        assertEquals(InstrumentationRegistry.getArguments().getString("fixtureSha","591cb26a6349940b9868309e6c4cbc3d1b2be4e275576eeb9fb4e73bcc25b1a6"),original);
        stage("fixture "+size+" "+original);
        Fixture response=new Fixture(source);
        File preview=File.createTempFile("preview",".part",root);
        try{ CaptureSource.response(response,ADDRESS,preview,GO,n->{},true);fail(); }catch(CaptureSource.ApprovalRequired expected){}
        assertEquals(0,response.opens);
        CaptureSource.Preview staged=CaptureSource.response(response,ADDRESS,preview,GO,n->{},true,size);
        assertEquals(original,hash(preview));WebVideo.verify(preview,GO);
        stage("MP4 explicit size gate, validated preview, both tracks");
        assertEquals(0,store.current.count);
        String id;
        try(InputStream in=new FileInputStream(preview)){
            id=LocalLibrary.add(store,in,"pattern.mp4",TYPE,null,size,staged.digest).getString("id");
        }
        OfflineStore reopened=LocalLibrary.storage(root,c.deviceId);
        File saved=reopened.target(reopened.current.ref(id,"media"));
        assertEquals(original,hash(saved));assertEquals(1,reopened.current.count);
        stage("import reopened byteequal");
        stage("begin cleanup");
        assertTrue(preview.delete());assertTrue(source.delete());
        stage("cleanup complete");
        VideoSelection range=new VideoSelection(300000,5200,293000);
        File out=File.createTempFile("cut",".mp4",root);
        int[] prev={-1};
        stage("begin trim");
        VideoCopies.Trim result=VideoCopies.trim(saved,out,range,false,(n,total)->{assertEquals(100,total);assertTrue(n>prev[0]);prev[0]=n;if(n%10==0||n==95)stage("progress="+n+" bytes="+out.length()+" free="+root.getUsableSpace());},GO);
        stage("trim returned");
        assertEquals(100,prev[0]);assertTrue(result.audio);assertEquals(6400000L,result.startUs);
        stage("begin cut verification");
        WebVideo.verify(out,GO);
        stage("cut verified");
        String cutHash=hash(out);
        stage("start cut save");
        try(InputStream in=new FileInputStream(out)){id=LocalLibrary.add(reopened,in,"cut.mp4",TYPE,null).getString("id");}
        stage("cut saved, reopening");
        OfflineStore end=LocalLibrary.storage(root,c.deviceId);
        assertEquals(2,end.current.count);
        File cut=end.target(end.current.ref(id,"media"));
        stage("checking reopened copy and original hashes");
        assertEquals(cutHash,hash(cut));assertEquals(original,hash(saved));
        stage("hashes matched, decoding");
        MediaMetadataRetriever r=new MediaMetadataRetriever();
        try{
            r.setDataSource(cut.getPath());
            long ms=Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            assertTrue(Math.abs(ms-286600)<=110);
            assertEquals("yes",r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO));
            for(long t:new long[]{0,ms/2,ms-200}){
                stage("decode frame"+t);
                Bitmap frame=r.getFrameAtTime(t*1000,MediaMetadataRetriever.OPTION_CLOSEST);
                assertNotNull(frame);frame.recycle();
            }
            assertTrue(cut.length()>128L*1024*1024);
            stage("cut reopened "+ms+" ms + audio "+cut.length()+" "+cutHash+" original intact");
        }finally{r.release();}
        String cached=ins.getTargetContext().getCacheDir().getCanonicalPath()+File.separator;
        assertTrue(cut.getCanonicalPath().startsWith(cached));
        stage("synthetic cache relative output="+cut.getCanonicalPath().substring(cached.length()));
    }
}
