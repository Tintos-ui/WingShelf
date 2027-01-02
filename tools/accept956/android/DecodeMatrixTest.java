package de.eaglemobile.viewer;

import android.graphics.*;
import android.content.Context;
import android.os.Bundle;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public final class DecodeMatrixTest {
    private final android.app.Instrumentation ins=InstrumentationRegistry.getInstrumentation();
    private final Context app=ins.getTargetContext();
    private void report(String s){Bundle b=new Bundle();b.putString("step",s);ins.sendStatus(2,b);}
    private File input(String name)throws Exception{
        File f=File.createTempFile("neutral",".bin",app.getCacheDir());
        try(InputStream in=ins.getContext().getAssets().open(name);OutputStream out=new FileOutputStream(f)){
            byte[] b=new byte[8192];for(int n;(n=in.read(b))>0;)out.write(b,0,n);
        }
        return f;
    }
    private VisionFrames read(String name)throws Exception{
        File f=input(name);
        try{
            VisionFrames v=new VisionFrames("test",new JSONObject());
            byte[] bytes=Files.readAllBytes(f.toPath());
            v.decode(f);
            assertArrayEquals(bytes,Files.readAllBytes(f.toPath()));
            return v;
        }finally{assertTrue(f.delete());}
    }
    @Test public void decode()throws Exception{
        List<String> failed=new ArrayList<>();
        for(String file:new String[]{"still.jpg","still.png","still.webp","portrait.jpg","motion.gif","motion.webp",
                "lossy.webp","vp8.webm","vp9.webm","av1.webm","avc.mp4","hevc.mp4","portrait.mp4"}){
            try{
                VisionFrames v=read(file);
                int count=file.startsWith("still")||file.equals("portrait.jpg")?1:3;
                assertEquals(count,v.frames.size());
                for(int i=0;i<count;i++){
                    byte[] bytes=v.frames.get(i);
                    Bitmap b=BitmapFactory.decodeByteArray(bytes,0,bytes.length);
                    assertNotNull(b);
                    int rgb=b.getPixel(b.getWidth()/2,b.getHeight()/2);
                    assertEquals(file.startsWith("portrait"),b.getHeight()>b.getWidth());
                    b.recycle();
                    int[] channels={Color.red(rgb),Color.green(rgb),Color.blue(rgb)};
                    for(int j=0;j<3;j++)assertTrue(i==j?channels[j]>170:channels[j]<90);
                }
                report("decoded "+file+" "+v.labels);
            }catch(Exception|AssertionError problem){
                report("unverified "+file+" "+problem.getClass().getSimpleName()+" "+java.util.Arrays.toString(problem.getStackTrace()).substring(0,110));
                failed.add(file);
            }
        }
        for(String file:new String[]{"tone.mp4","broken.webm"}){
            try{read(file);fail(file+" unexpectedly accepted");}catch(Exception ok){report("rejected "+file);}
        }
        assertTrue("Decoder failures "+failed,failed.isEmpty());
    }
    @Test public void sparseVideo()throws Exception{
        for(String file:new String[]{"Sparse8.webm","Sparse9.webm","Control.mp4"}){
            VisionFrames v=read(file);
            assertEquals(file,Arrays.asList("900 ms","4500 ms","8100 ms"),v.labels);
            assertEquals(3,v.frames.size());
            for(int i=0;i<3;i++){
                byte[] sample=v.frames.get(i);
                Bitmap frame=BitmapFactory.decodeByteArray(sample,0,sample.length);
                assertNotNull(frame);
                int pixel=frame.getPixel(frame.getWidth()/2,frame.getHeight()/2);
                frame.recycle();
                int[] rgb={Color.red(pixel),Color.green(pixel),Color.blue(pixel)};
                report(file+" "+v.labels.get(i)+" RGB "+Arrays.toString(rgb));
                for(int c=0;c<3;c++)assertTrue(file,c==i?rgb[c]>170:rgb[c]<90);
            }
        }
    }
    @Test public void mixedBatch()throws Exception{
        File root=Files.createTempDirectory(app.getCacheDir().toPath(),"neutral").toFile();
        Connection c=LocalLibrary.create(root,"Mixed","");
        OfflineStore store=LocalLibrary.storage(root,c.deviceId);
        List<String> ids=new ArrayList<>();
        for(String file:new String[]{"still.png","still.jpg","vp9.webm","motion.webp"}){
            try(InputStream in=ins.getContext().getAssets().open(file)){
                ids.add(LocalLibrary.add(store,in,file,MediaFormats.mime(file.substring(file.indexOf('.')+1)),null).getString("id"));
            }
        }
        assertEquals(4,VisionPicker.eligible(store,store.current,Collections.emptySet()).size());
        // Damage only a disposable test copy, keeping size and catalog unchanged.
        File bad=store.target(store.current.ref(ids.get(1),"media"));
        Files.write(bad.toPath(),new byte[(int)bad.length()]);
        List<String> skipped=new ArrayList<>();
        List<VisionFrames> valid=VisionFrames.prepare(store,store.current,ids,skipped);
        assertEquals(1,skipped.size());assertEquals(3,valid.size());
        assertEquals(ids.get(2),valid.get(1).id);assertEquals(ids.get(3),valid.get(2).id);
        assertEquals(3,valid.get(1).frames.size());assertEquals(3,valid.get(2).frames.size());
        report("picker selected four; one explicit error; later WebM and WebP retained");
    }
}
