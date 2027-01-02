package de.eaglemobile.viewer;

import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.FileInputStream;
import java.io.InterruptedIOException;
import java.security.MessageDigest;
import org.junit.Test;
import static org.junit.Assert.*;

/** Opt-in test for oracle.py fixtures in a disposable debug installation. */
public final class LongTrimTest {
    private static byte[] hash(File f)throws Exception{
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        try(FileInputStream in=new FileInputStream(f)){
            byte[] buf=new byte[65536];
            for(int n;(n=in.read(buf))!=-1;)digest.update(buf,0,n);
        }
        return digest.digest();
    }

    @Test public void trimsWithAudioAndWithout()throws Exception{
        File dir=new File(InstrumentationRegistry.getInstrumentation().getTargetContext().getFilesDir(),"long-trim");
        for(int seconds:new int[]{300,600}){
            File source=new File(dir,"source-"+seconds+".mp4");
            assertTrue("Stage the synthetic fixture first",source.isFile());
            byte[] before=hash(source);
            VideoSelection range=new VideoSelection(seconds*1000,5200,seconds*1000-7000);
            File aborted=File.createTempFile("aborted-", ".mp4",dir);
            int[] polls={0};
            try{
                VideoCopies.trim(source,aborted,range,false,(n,total)->{},()->++polls[0]>=500);
                fail("Cancellation ignored");
            }catch(InterruptedIOException expected){
                assertFalse(aborted.exists());
            }
            for(boolean mute:new boolean[]{false,true}){
                File out=new File(dir,(mute?"silent-":"keep-")+seconds+".mp4");
                assertTrue("Use a clean run directory",out.createNewFile());
                int[] previous={-1};
                VideoCopies.Trim result=VideoCopies.trim(source,out,range,mute,(n,total)->{
                    assertEquals(100,total);
                    assertTrue(n>previous[0]);
                    previous[0]=n;
                });
                assertEquals(100,previous[0]);
                assertEquals(6400000L,result.startUs);
                assertEquals(!mute,result.audio);
                if(seconds==600)assertTrue(out.length()>(256L<<20));
                MediaMetadataRetriever r=new MediaMetadataRetriever();
                try{
                    r.setDataSource(out.getPath());
                    long ms=Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
                    assertTrue(Math.abs(ms-(range.end-6400L))<=110);
                    assertEquals(!mute,"yes".equals(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)));
                    for(long t:new long[]{0,ms/2,ms-200}){
                        Bitmap frame=r.getFrameAtTime(t*1000,MediaMetadataRetriever.OPTION_CLOSEST);
                        assertNotNull(frame);
                        frame.recycle();
                    }
                }finally{r.release();}
            }
            assertArrayEquals(before,hash(source));
        }
    }
}
