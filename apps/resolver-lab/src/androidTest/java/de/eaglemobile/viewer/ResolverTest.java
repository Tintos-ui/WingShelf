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
    private Bundle input;
    @Override public void onCreate(Bundle args){super.onCreate(args);input=args;start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            result.putString("pages",""+Os.sysconf(OsConstants._SC_PAGESIZE));
            if(input!=null && input.containsKey("phase")){
                String phase=input.getString("phase");
                assertEquals(Resolver.DASH,input.getString("selected"));
                assertEquals(37,Build.VERSION.SDK_INT);
                assertEquals(16384L,Os.sysconf(OsConstants._SC_PAGESIZE));
                Context c=getTargetContext();
                assertEquals(android.content.pm.PackageManager.PERMISSION_DENIED,c.checkSelfPermission("android.permission.INTERNET"));
                byte[] mpd=decode("mpd",1871);
                JSONObject plan=Resolver.reviewResponse(c,Resolver.DASH,true,new Resolver.Token(),mpd);
                String id=plan.getJSONArray("choices").getJSONObject(0).getString("id");
                assertEquals("dash-0+1",id);
                if("review".equals(phase)){
                    assertTrue(!input.containsKey("video")&&!input.containsKey("audio")&&!input.containsKey("choice"));
                    result.putString("choice",id+" "+plan.getString("sha256")+" AVC320x180 AAC48000");
                    finish(android.app.Activity.RESULT_OK,result);
                    return;
                }
                assertEquals("preview",phase);
                assertEquals(id,input.getString("choice"));
                File packet=new File(c.getCacheDir(),"resolver-preview.bin");
                byte[] video=new byte[12664],audio=new byte[51560];
                try {
                    assertTrue(!Files.isSymbolicLink(packet.toPath()) && packet.length()==64224);
                    try(DataInputStream stream=new DataInputStream(new FileInputStream(packet))){
                        stream.readFully(video);
                        stream.readFully(audio);
                        assertEquals(-1,stream.read());
                    }
                } finally {
                    Files.deleteIfExists(packet.toPath());
                }
                assertTrue(!packet.exists());
                result.putString("samples",mux(c,plan,video,audio));
                result.putString("transport","HTTPS fixture discard=clean");
            }else result.putString("samples",explicitReviewAndMux());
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
        return mux(c,dash,null,null);
    }

    private byte[] decode(String key,int size){
        String value=input.getString(key);
        assertTrue(value!=null && value.length()<90000);
        byte[] bytes=android.util.Base64.decode(value,android.util.Base64.URL_SAFE|android.util.Base64.NO_WRAP);
        assertEquals(size,bytes.length);
        return bytes;
    }

    private void verify(byte[] bytes,String digest)throws Exception{
        StringBuilder got=new StringBuilder();
        for(byte b:java.security.MessageDigest.getInstance("SHA-256").digest(bytes))
            got.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
        assertEquals(digest,got.toString());
    }

    private String mux(Context c,JSONObject dash,byte[] pictures,byte[] sound)throws Exception{
        // A separate explicit acceptance step in this test only. No catalog.
        File video=File.createTempFile("fixture",".mp4",c.getCacheDir());
        File audio=File.createTempFile("fixture",".m4a",c.getCacheDir());
        File out=File.createTempFile("preview",".mp4",c.getCacheDir());
        try{
            if(pictures==null){append(video,0);append(audio,1);}
            else{
                verify(pictures,"79c65a6753a321c3e1261f9c215e0df44ebb45071e45c45e79aa41fede401e6b");
                verify(sound,"65fe3f9eefee87e66608938efffd97a40907ed12bcf022144d77634aad81248b");
                Files.write(video.toPath(),pictures);
                Files.write(audio.toPath(),sound);
            }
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
            return "AVC="+samples[0]+" AAC="+samples[1]+" cancel=clean";
        }finally{
            for(File f:new File[]{video,audio,out}){
                Files.deleteIfExists(f.toPath());
                assertTrue(!f.exists());
            }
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
