package de.eaglemobile.viewer;

import android.content.Context;
import android.os.SystemClock;
import android.widget.Button;
import android.view.View;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.net.*;
import java.nio.file.Files;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.net.ssl.*;
import org.junit.Test;
import static org.junit.Assert.*;

/** Disposable emulator only. The test CA is scoped to a single loopback connection. */
public class VideoTransferTest {
    private static final String HASH="918d62d6574a5fc8ae20ab733f27324e8031b325ae66f754702b278add8155b4";
    private static final String HOST="https://fixture.example";
    private SSLSocketFactory factory;
    private final AtomicReference<File> stage=new AtomicReference<>();
    private final AtomicInteger count=new AtomicInteger();
    private final CountDownLatch firstChunk=new CountDownLatch(1);
    private CaptureSource.Preview fetch(URI address,File target,java.util.function.BooleanSupplier cancelled,
            java.util.function.IntConsumer progress)throws IOException{
        assertEquals("fixture.example",address.getHost());
        stage.set(target);
        String path=address.getPath();
        HttpsURLConnection c=(HttpsURLConnection)new URL("https://127.0.0.1:18343"+path).openConnection(Proxy.NO_PROXY);
        c.setSSLSocketFactory(factory);
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(8500);c.setReadTimeout(12000);
        count.incrementAndGet();
        try{return CaptureSource.response(c,address,target,cancelled,n->{
            progress.accept(n);
            if(path.equals("/slow"))firstChunk.countDown();
        });}finally{c.disconnect();}
    }
    private WebCapture sheet;
    private ActivityScenario<MainActivity> activity;
    private final CountDownLatch saved=new CountDownLatch(1);
    private void open(String path)throws Exception{
        List<CaptureSource.Item> links=CaptureSource.lines(HOST+path,"");
        activity.onActivity(a->{
            sheet=WebCapture.review(a,a.activeStorage(),a.deviceExecutor(),saved::countDown,links,0,this::fetch);
            assertNotNull(sheet);
        });
    }
    private void click(String label){
        activity.onActivity(a->{
            for(int i=0;i<sheet.body.getChildCount();i++){
                View v=sheet.body.getChildAt(i);
                if(v instanceof Button&&v.isShown()&&v.isEnabled()&&label.contentEquals(((Button)v).getText())){
                    assertTrue(v.performClick());return;
                }
            }
            fail("Missing button "+label+" • "+sheet.message.getText());
        });
    }
    private void await(String expected){
        long until=SystemClock.elapsedRealtime()+60000;
        AtomicReference<String> message=new AtomicReference<>("");
        do{
            activity.onActivity(a->{if(!sheet.busy)message.set(sheet.message.getText().toString());});
            if(message.get().contains(expected))return;
            SystemClock.sleep(150);
        }while(SystemClock.elapsedRealtime()<until);
        fail("Expected "+expected+" saw "+message.get());
    }
    @Test public void importVideo()throws Exception{
        String cert=InstrumentationRegistry.getArguments().getString("fixtureCert");
        org.junit.Assume.assumeNotNull(cert);
        KeyStore keys=KeyStore.getInstance(KeyStore.getDefaultType());keys.load(null);
        keys.setCertificateEntry("lab",CertificateFactory.getInstance("X.509").generateCertificate(
            new ByteArrayInputStream(android.util.Base64.decode(cert,0))));
        TrustManagerFactory trust=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());trust.init(keys);
        SSLContext tls=SSLContext.getInstance("TLS");tls.init(null,trust.getTrustManagers(),null);factory=tls.getSocketFactory();
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        Connection.Store registry=new Connection.Store(app);
        assertTrue("Use a fresh disposable emulator",registry.list().isEmpty());
        Connection library=LocalLibrary.create(app.getFilesDir(),"Video Lab","");registry.save(library);
        File temp=File.createTempFile("control",".part",app.getCacheDir());
        try{
            CaptureSource.Preview redirect=fetch(URI.create(HOST+"/redirect"),temp,()->false,n->{});
            assertEquals(Collections.singletonList(URI.create(HOST+"/movie")),redirect.links);
            assertEquals(1,count.get());
            for(String path:new String[]{"/partial","/blocked","/stream"}){
                try{fetch(URI.create(HOST+path),temp,()->false,n->{});fail(path);}
                catch(CaptureSource.Problem expected){android.util.Log.i("VideoLab",path+" "+expected.getMessage());}
            }
        }finally{temp.delete();}
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            activity=scenario;
            AtomicBoolean ready=new AtomicBoolean();
            for(int i=0;i<240&&!ready.get();i++){
                scenario.onActivity(a->ready.set(a.activeStorage()!=null&&a.activeStorage().current!=null));
                if(!ready.get())SystemClock.sleep(250);
            }
            assertTrue(ready.get());
            open("/slow");click("Load preview");
            assertTrue(firstChunk.await(30,TimeUnit.SECONDS));
            scenario.onActivity(a->sheet.dialog.cancel());
            for(int i=0;i<120&&stage.get().exists();i++)SystemClock.sleep(150);
            assertFalse(stage.get().exists());
            assertEquals(0,LocalLibrary.storage(app.getFilesDir(),library.deviceId).current.count);
            open("/wrong");click("Load preview");await("No file imported");
            assertFalse(stage.get().exists());
            scenario.onActivity(a->sheet.dialog.dismiss());
            open("/movie");click("Load preview");await("File downloaded for review");
            assertEquals(0,LocalLibrary.storage(app.getFilesDir(),library.deviceId).current.count);
            assertEquals(53848,stage.get().length());
            byte[] expected=Files.readAllBytes(stage.get().toPath());
            java.security.MessageDigest hash=java.security.MessageDigest.getInstance("SHA-256");hash.update(expected);
            assertEquals(HASH,ImportQueue.digest(hash));
            click("Save to Video Lab");assertTrue(saved.await(60,TimeUnit.SECONDS));
            OfflineStore stored=LocalLibrary.storage(app.getFilesDir(),library.deviceId);
            assertEquals(1,stored.current.count);
            OfflineStore.Ref item=stored.current.ref(stored.current.index.keySet().iterator().next(),"media");
            assertEquals("video/mp4",item.type);
            assertArrayEquals(expected,Files.readAllBytes(stored.target(item).toPath()));
            android.util.Log.i("VideoLab","Reviewed and saved one MP4 53848 SHA256 "+HASH);
        }
    }
}
