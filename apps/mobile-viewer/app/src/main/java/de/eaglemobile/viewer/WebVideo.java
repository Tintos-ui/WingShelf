package de.eaglemobile.viewer;

import android.media.MediaMetadataRetriever;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import java.nio.ByteBuffer;
import java.io.*;
import java.net.URI;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** Stage locally. The library never sees a playlist, transport stream or incomplete MP4. */
final class WebVideo {
    // Apply the same admission check to text shares, deep links and downloader previews.
    static void verify(File file,BooleanSupplier stop)throws IOException{
        MediaExtractor reader=new MediaExtractor();
        try{
            reader.setDataSource(file.getAbsolutePath());
            int tracks=reader.getTrackCount();
            if(tracks<1||tracks>32||reader.getDrmInitData()!=null)throw new IOException();
            boolean video=false;
            boolean[] pending=new boolean[tracks];
            for(int i=0;i<tracks;i++){
                MediaFormat format=reader.getTrackFormat(i);
                String mime=format.getString(MediaFormat.KEY_MIME);
                if(mime==null)throw new IOException();
                if(mime.startsWith("video/")){
                    if(format.getInteger(MediaFormat.KEY_WIDTH)<=0||format.getInteger(MediaFormat.KEY_HEIGHT)<=0)
                        throw new IOException();
                    video=true;
                }else if(!mime.startsWith("audio/"))continue;
                reader.selectTrack(i);
                pending[i]=true;
            }
            if(!video)throw new IOException();
            ByteBuffer buffer=ByteBuffer.allocateDirect(ClearFragments.MAX_SAMPLE);
            int count=0;
            for(int track;(track=reader.getSampleTrackIndex())>=0;){
                if(stop.getAsBoolean())throw new InterruptedIOException();
                if(++count>1000000||(reader.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_ENCRYPTED)!=0)
                    throw new IOException();
                long expected=android.os.Build.VERSION.SDK_INT>=28?reader.getSampleSize():-1;
                if(expected>buffer.capacity())throw new IOException();
                buffer.clear();
                int size=reader.readSampleData(buffer,0);
                if(size<=0||size>buffer.capacity()||(expected>=0&&expected!=size))throw new IOException();
                pending[track]=false;
                if(!reader.advance())break;
            }
            for(boolean missing:pending)if(missing)throw new IOException();
        }catch(RuntimeException e){throw new IOException(e);}
        finally{reader.release();}
    }

    static String details(File file,long expected)throws IOException{
        return details(file,expected,false);
    }
    static String details(File file,long expected,boolean requireAudio)throws IOException{
        MediaMetadataRetriever metadata=new MediaMetadataRetriever();
        try{
            metadata.setDataSource(file.getAbsolutePath());
            int w=Integer.parseInt(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            int h=Integer.parseInt(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            long ms=Long.parseLong(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            if(w<=0||h<=0||ms<=0)throw new IOException();
            if(expected>0&&Math.abs(ms-expected)>Math.min(1000,Math.max(150,expected/50)))
                throw new CaptureSource.Problem("The MP4 duration differs from the manifest. Nothing was imported.");
            boolean audio="yes".equals(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO));
            if(requireAudio&&!audio)throw new CaptureSource.Problem("The selected video is missing its advertised audio track. Try another quality.");
            return String.format(Locale.ROOT,"%d × %d · %d:%02d.%03d · %s",w,h,ms/60000,(ms/1000)%60,ms%1000,
                    audio?"Audio track":"No audio track detected");
        }catch(RuntimeException e){throw new IOException(e);}
        finally{metadata.release();}
    }

    static CaptureSource.Preview stage(URI address,File file,BooleanSupplier stop,IntConsumer progress,
                                       HlsVod.Fetch fetch,HlsVod.Variant choice,Runnable converting)throws IOException{
        File transport=File.createTempFile("video-", ".ts",file.getParentFile());
        File audio=null;
        try{
            boolean dash=DashVod.manifest(address);
            if(dash||(choice!=null&&choice.audioLink!=null))
                audio=File.createTempFile("audio-", ".mp4",file.getParentFile());
            long duration;
            if(dash)duration=DashVod.pull(address,transport,audio,stop,progress,fetch);
            else{
                HlsVod plan=HlsVod.pull(address,transport,stop,progress,fetch,choice,audio);
                if(!plan.choices.isEmpty())return CaptureSource.Preview.qualities(plan);
                duration=plan.milliseconds;
            }
            return finish(transport,audio,file,duration,dash||(choice!=null&&choice.audio),stop,converting,CaptureSource.MAX_BYTES);
        }finally{transport.delete();if(audio!=null)audio.delete();}
    }

    // Opt in only from an explicit extended VOD review action with matching UI limits.
    static CaptureSource.Preview stageExtended(URI address,File file,BooleanSupplier stop,IntConsumer progress,
            HlsVod.Fetch source,HlsVod.Variant choice,Runnable converting)throws IOException{
        return new VodBudget(file,stop,progress,source).stage(address,choice,
                (video,audio,ms,needAudio,guard)->finish(video,audio,file,ms,needAudio,guard,converting,ClearFragments.MAX_BYTES));
    }
    private static CaptureSource.Preview finish(File transport,File audio,File file,long duration,
            boolean requireAudio,BooleanSupplier stop,Runnable converting,long limit)throws IOException{
        converting.run();
        try{
            if(audio!=null)SplitTrackJoin.join(transport,audio,file,duration,stop);
            else StreamMux.convert(transport,file,stop);
            if(file.length()<=0||file.length()>limit)throw new IOException();
            details(file,duration,requireAudio);
        }catch(CaptureSource.Problem|InterruptedIOException e){throw e;}
        catch(Exception e){throw new CaptureSource.Problem("Cannot create a complete MP4. Use continuous AVC video with optional AAC audio.");}
        MessageDigest hash;
        try{hash=MessageDigest.getInstance("SHA-256");}
        catch(java.security.NoSuchAlgorithmException e){throw new IOException(e);}
        try(InputStream in=new FileInputStream(file)){
            byte[] buffer=new byte[32768];
            for(int n;(n=in.read(buffer))!=-1;){
                if(stop.getAsBoolean())throw new InterruptedIOException();
                hash.update(buffer,0,n);
            }
        }
        return new CaptureSource.Preview("video/mp4",Collections.emptyList(),"","","",Collections.emptyMap(),ImportQueue.digest(hash));
    }
}
