package lab.resolver;

import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Worker entry only. Never handles commands, cookies, arbitrary URIs or local paths. */
public final class Resolver {
    public static final String BASE="https://raw.githubusercontent.com/Tintos-ui/WingShelf/f3dc65e271e52745fdeb5b641cd9732637590c7e/vod/";
    public static final String HLS=BASE+"count.m3u8", DASH=BASE+"count.mpd";
    private static final ExecutorService WORKER=new ThreadPoolExecutor(1,1,20,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1),new ThreadPoolExecutor.AbortPolicy());
    private static final long BUDGET=15000;

    public static final class Token {
        private final AtomicBoolean stopped=new AtomicBoolean();
        private final long deadline=SystemClock.elapsedRealtime()+BUDGET;
        public boolean isCancelled(){return stopped.get()||SystemClock.elapsedRealtime()>=deadline;}
        public void cancel(){stopped.set(true);}
        void check() throws InterruptedIOException {
            if(isCancelled()||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
        }
    }

    public static JSONObject review(Context context,String url,boolean selected,Token token)throws Exception{
        return review(canonical(context),url,selected,token,null);
    }

    private static Context canonical(Context c){return c.getApplicationContext();}

    public static JSONObject reviewResponse(Context c,String url,boolean selected,Token token,byte[] bytes)throws Exception{
        if(!selected||!DASH.equals(url)||bytes==null||bytes.length!=1871)
            throw new IOException("Missing or unapproved response");
        return review(canonical(c),url,true,token,bytes.clone());
    }

    private static JSONObject review(Context context,String url,boolean selected,Token token,byte[] response)throws Exception{
        if(Looper.myLooper()==Looper.getMainLooper())throw new IllegalStateException("Worker required");
        if(!selected||(!HLS.equals(url)&&!DASH.equals(url)))throw new IOException("Select a known test manifest");
        token.check();
        Future<JSONObject> result=WORKER.submit(()->parse(context,url,token,response));
        try{
            while(true){
                token.check();
                try{
                    JSONObject choice=result.get(50,TimeUnit.MILLISECONDS);
                    token.check();
                    return choice;
                }catch(TimeoutException waiting){ /* cooperative poll, including interpreter start */ }
            }
        }finally{
            token.cancel();
            result.cancel(true);
        }
    }

    private static JSONObject parse(Context c,String url,Token token,byte[] response)throws Exception{
        token.check();
        boolean dash=DASH.equals(url);
        ByteArrayOutputStream body=new ByteArrayOutputStream();
        try(InputStream in=response!=null?new ByteArrayInputStream(response):c.getAssets().open(dash?"count.mpd":"count.m3u8")){
            byte[] b=new byte[4096];
            for(int n;(n=in.read(b))!=-1;){
                token.check();
                if(body.size()+n>65536)throw new IOException("Invalid size");
                body.write(b,0,n);
            }
        }
        if(!Python.isStarted())Python.start(new AndroidPlatform(c));
        token.check();
        String raw=Python.getInstance().getModule("resolver").callAttr("resolve",url,
                new String(body.toByteArray(),StandardCharsets.US_ASCII),true,token,
                token.deadline-SystemClock.elapsedRealtime()).toJava(String.class);
        token.check();
        if(raw==null||raw.length()>2048)throw new IOException("Invalid metadata size");
        JSONObject info=new JSONObject(raw);
        JSONArray choices=info.getJSONArray("choices");
        JSONObject choice=choices.getJSONObject(0);
        StringBuilder digest=new StringBuilder();
        for(byte b:MessageDigest.getInstance("SHA-256").digest(body.toByteArray()))
            digest.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
        if(info.length()!=5||info.getInt("schema")!=1||!"2026.12.12".equals(info.getString("engine"))
                ||info.getLong("durationMs")!=8000||!info.getString("sha256").equals(digest.toString())
                ||choices.length()!=1||choice.length()!=4||!choice.getString("id").equals(dash?"dash-0+1":"hls-0")
                ||!choice.getString("protocol").equals(dash?"dash":"hls")
                ||!choice.getString("audio").equals(dash?"required":"unknown")
                ||choice.getJSONArray("tracks").length()!=(dash?2:0))throw new IOException("Unexpected choice");
        if(dash){
            JSONObject v=choice.getJSONArray("tracks").getJSONObject(0),a=choice.getJSONArray("tracks").getJSONObject(1);
            if(v.length()!=4||a.length()!=3||!v.getString("id").equals("0")||!a.getString("id").equals("1")
                    ||!v.getString("codec").equals("avc1.42c00b")||!a.getString("codec").equals("mp4a.40.2")
                    ||a.getInt("sampleRate")!=48000||v.getInt("width")!=320||v.getInt("height")!=180)
                throw new IOException("Unexpected tracks");
        }
        return info;
    }
    public static String publicPage(Context context,String url,byte[] body,Token token)throws Exception{
        if(Looper.myLooper()==Looper.getMainLooper()||body.length>65536)throw new IOException();
        token.check();
        String text=StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(body)).toString();
        Future<String> task=WORKER.submit(()->{
            token.check();
            if(!Python.isStarted())Python.start(new AndroidPlatform(context.getApplicationContext()));
            return Python.getInstance().getModule("public_media").callAttr("resolve_page",url,text).toJava(String.class);
        });
        try{
            while(true){
                token.check();
                try{String choice=task.get(100,TimeUnit.MILLISECONDS);token.check();return choice;}
                catch(TimeoutException wait){ /* poll cancellation and deadline */ }
            }
        }finally{token.cancel();task.cancel(true);}
    }
    private Resolver(){}
}
