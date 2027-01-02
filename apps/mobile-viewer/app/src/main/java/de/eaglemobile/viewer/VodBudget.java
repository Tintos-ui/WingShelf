package de.eaglemobile.viewer;

import java.io.*;
import java.net.URI;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.LongSupplier;

/** Single worker, one explicit VOD review. No persistent jobs, retries or publication. */
final class VodBudget {
    private static final HlsVod.Profile LIMIT=HlsVod.Profile.LONG_VOD;
    private static final long OUTPUT=ClearFragments.MAX_BYTES;
    private final File file;
    private final HlsVod.Fetch fetch;
    private final LongSupplier free,clock;
    private final BooleanSupplier cancel;
    private final IntConsumer progress;
    private final Set<URI> seen=new HashSet<>();
    private final long started;
    private int total,reported;
    private boolean used;

    interface Finish {
        CaptureSource.Preview make(File video,File audio,long ms,boolean needAudio,BooleanSupplier stop)throws IOException;
    }

    VodBudget(File file,BooleanSupplier cancel,IntConsumer progress,HlsVod.Fetch fetch){
        this(file,cancel,progress,fetch,()->file.getParentFile().getUsableSpace(),System::nanoTime);
    }
    VodBudget(File file,BooleanSupplier cancel,IntConsumer progress,HlsVod.Fetch fetch,LongSupplier free,LongSupplier clock){
        this.file=file;this.cancel=cancel;this.progress=progress;this.fetch=fetch;
        this.free=free;this.clock=clock;started=clock.getAsLong();
    }

    private boolean stopped(){
        return cancel.getAsBoolean()||Thread.currentThread().isInterrupted()||clock.getAsLong()-started>=LIMIT.timeout;
    }
    private void poll()throws IOException{
        if(stopped())throw new InterruptedIOException("VOD cancelled or timed out.");
    }
    private void capacity(long written)throws IOException{
        // Peak = max(input+output, preview+save). Inputs are removed before Save.
        CaptureSource.requireSpace(free.getAsLong(),2*OUTPUT-total-written);
    }
    private boolean muxStopped(){
        if(stopped())return true;
        long written=file.length();
        if(written>OUTPUT)return true;
        try{capacity(written);return false;}catch(IOException low){return true;}
    }
    private int get(URI uri,OutputStream out,int max,BooleanSupplier stop,IntConsumer ignored)throws IOException{
        poll();
        boolean index=HlsVod.playlist(uri)||DashVod.manifest(uri);
        if(!seen.add(uri.normalize())||seen.size()>LIMIT.parts+4||max<=0||
                (index?max>65536:max>LIMIT.bytes-total))throw new IOException("Invalid VOD resource budget.");
        if(!index)capacity(0);
        class Sink extends OutputStream {
            int count;
            public void write(int b)throws IOException{write(new byte[]{(byte)b},0,1);}
            public void write(byte[] b,int off,int len)throws IOException{
                poll();
                if(len<=0||len>max-count)throw new IOException("Invalid VOD response length.");
                if(!index)capacity(0);
                out.write(b,off,len);
                count+=len;
                if(!index){
                    total+=len;
                    if(total-reported>=524288){progress.accept(total);reported=total;}
                }
            }
        }
        Sink sink=new Sink();
        int n=fetch.get(uri,sink,max,stop,bytes->{});
        poll();
        if(n<=0||n!=sink.count)throw new IOException("Incomplete VOD resource.");
        return n;
    }

    CaptureSource.Preview stage(URI address,HlsVod.Variant choice,Finish finish)throws IOException{
        if(used||!file.isFile()||file.length()!=0)throw new IOException("Expected a fresh review file.");
        used=true;
        File video=null,audio=null;
        boolean ready=false;
        try{
            poll();
            boolean dash=DashVod.manifest(address);
            if(dash&&choice!=null)throw new IOException("Unexpected HLS selection.");
            video=File.createTempFile("vod-video-",".part",file.getParentFile());
            if(dash||(choice!=null&&choice.audioLink!=null))
                audio=File.createTempFile("vod-audio-",".part",file.getParentFile());
            long ms;
            if(dash)ms=DashVod.pull(address,video,audio,this::stopped,progress,this::get,LIMIT);
            else{
                HlsVod plan=HlsVod.pull(address,video,this::stopped,progress,this::get,choice,audio,LIMIT);
                if(!plan.choices.isEmpty())return CaptureSource.Preview.qualities(plan);
                ms=plan.milliseconds;
            }
            if(total!=video.length()+(audio==null?0:audio.length()))throw new IOException("Changed VOD scratch files.");
            if(total!=reported)progress.accept(total);
            poll();
            capacity(0);
            CaptureSource.Preview result=finish.make(video,audio,ms,dash||(choice!=null&&choice.audio),this::muxStopped);
            poll();
            if(file.length()<=0||file.length()>OUTPUT)throw new IOException("Invalid VOD output size.");
            Files.delete(video.toPath());video=null;
            if(audio!=null){Files.delete(audio.toPath());audio=null;}
            CaptureSource.requireSpace(free.getAsLong(),file.length());
            poll();
            ready=true;
            return result;
        }finally{
            try{if(video!=null)Files.deleteIfExists(video.toPath());}
            finally{
                try{if(audio!=null)Files.deleteIfExists(audio.toPath());}
                finally{if(!ready)Files.deleteIfExists(file.toPath());}
            }
        }
    }
}
