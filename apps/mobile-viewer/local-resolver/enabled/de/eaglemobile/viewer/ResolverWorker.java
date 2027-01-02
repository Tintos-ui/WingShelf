package de.eaglemobile.viewer;

import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;

import java.io.*;
import java.nio.charset.StandardCharsets;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Worker entry only. Never handles commands, cookies, arbitrary URIs or local paths. */
final class ResolverWorker {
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

    public static String publicPage(Context context,String url,byte[] body,Token token)throws Exception{
        if(Looper.myLooper()==Looper.getMainLooper()||body.length>65536)throw new IOException();
        token.check();
        String text=StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(body)).toString();
        Future<String> task=WORKER.submit(()->{
            token.check();
            if(!Python.isStarted())Python.start(new AndroidPlatform(context.getApplicationContext()));
            token.check();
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
    private ResolverWorker(){}
}
