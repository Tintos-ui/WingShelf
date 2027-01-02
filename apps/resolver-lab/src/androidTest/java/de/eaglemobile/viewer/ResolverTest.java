package de.eaglemobile.viewer;

import android.content.Context;
import android.os.Build;
import android.system.Os;
import android.system.OsConstants;
import android.app.Instrumentation;
import android.os.Bundle;
import java.io.*;
import java.nio.file.Files;
import lab.resolver.Resolver;
import org.json.JSONObject;


public final class ResolverTest extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            result.putString("pages",""+Os.sysconf(OsConstants._SC_PAGESIZE));
            result.putString("samples",explicitReviewAndMux());
            result.putString("review","PASS resolver and joined AVC/AAC");
            finish(android.app.Activity.RESULT_OK,result);
        }catch(Throwable e){
            result.putString("review","FAIL "+android.util.Log.getStackTraceString(e));
            finish(android.app.Activity.RESULT_CANCELED,result);
        }
    }
    private static void fail(){throw new AssertionError();}
    private static void assertTrue(boolean ok){if(!ok)fail();}
    private static void assertEquals(Object a,Object b){if(!a.equals(b))throw new AssertionError(a+" != "+b);}
    public String explicitReviewAndMux()throws Exception{
        Context c=getTargetContext();
        assertEquals(37,Build.VERSION.SDK_INT);
        assertEquals(16384L,Os.sysconf(OsConstants._SC_PAGESIZE));
        assertEquals(android.content.pm.PackageManager.PERMISSION_DENIED,c.checkSelfPermission("android.permission.INTERNET"));
        Resolver.Token cancelled=new Resolver.Token();
        cancelled.cancel();
        try{Resolver.review(c,Resolver.HLS,true,cancelled);fail();}catch(InterruptedIOException expected){}
        try{Resolver.review(c,Resolver.HLS,false,new Resolver.Token());fail();}catch(IOException expected){}
        try{Resolver.review(c,Resolver.DASH+"?test",true,new Resolver.Token());fail();}catch(IOException expected){}
        JSONObject hls=Resolver.review(c,Resolver.HLS,true,new Resolver.Token());
        assertEquals("unknown",hls.getJSONArray("choices").getJSONObject(0).getString("audio"));
        JSONObject dash=Resolver.review(c,Resolver.DASH,true,new Resolver.Token());
        assertEquals("dash-0+1",dash.getJSONArray("choices").getJSONObject(0).getString("id"));
        // A separate explicit acceptance step in this test only. No catalog.
        File video=File.createTempFile("fixture",".mp4",c.getCacheDir());
        File audio=File.createTempFile("fixture",".m4a",c.getCacheDir());
        File out=File.createTempFile("preview",".mp4",c.getCacheDir());
        try{
            append(video,0);append(audio,1);
            long ms=dash.getLong("durationMs");
            int[] checks={0};
            assertEquals(96,ClearFragments.inspect(video,true,ms,()->{checks[0]++;return false;}));
            assertEquals(376,ClearFragments.inspect(audio,false,ms,()->{checks[0]++;return false;}));
            int[] calls={0};
            // One initial poll, both input inspections and 32 iterations of the mux loop.
            try {
                SplitTrackJoin.join(video,audio,out,ms,()->++calls[0]>checks[0]+33);
                fail();
            } catch(InterruptedIOException expected) {
                assertEquals("MP4 join cancelled",expected.getMessage());
                assertTrue(!out.exists());
            }
            SplitTrackJoin.join(video,audio,out,ms,()->false);
            assertTrue(out.length()>0);
            android.media.MediaExtractor reopened=new android.media.MediaExtractor();
            int[] samples={0,0};
            try {
                reopened.setDataSource(out.getAbsolutePath());
                assertEquals(2,reopened.getTrackCount());
                reopened.selectTrack(0);
                reopened.selectTrack(1);
                while(reopened.getSampleTrackIndex()>=0){
                    int i=reopened.getSampleTrackIndex();
                    assertTrue(reopened.getSampleSize()>0 && ++samples[i]<=376);
                    if(!reopened.advance())break;
                }
                assertEquals(96,samples[0]);
                assertTrue(samples[1]==375 || samples[1]==376);
            } finally { reopened.release(); }
            android.util.Log.i("ResolverLab",Build.SUPPORTED_ABIS[0]+" "+hls+" "+dash+" output="+out.length());
            return "AVC="+samples[0]+" AAC="+samples[1]+" cancel=clean";
        }finally{
            for(File f:new File[]{video,audio,out})Files.deleteIfExists(f.toPath());
        }
    }
    private void append(File target,int i)throws Exception{
        try(OutputStream out=new FileOutputStream(target)){
            for(String part:new String[]{"init-"+i,"p-"+i+"-1","p-"+i+"-2"}){
                try(InputStream in=getContext().getAssets().open(part+".m4s")){
                    byte[] buf=new byte[8192];
                    for(int n;(n=in.read(buf))!=-1;)out.write(buf,0,n);
                }
            }
        }
    }
}
