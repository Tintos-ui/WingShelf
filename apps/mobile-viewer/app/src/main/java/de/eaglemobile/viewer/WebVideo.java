package de.eaglemobile.viewer;

import android.media.MediaMetadataRetriever;
import java.io.*;
import java.net.URI;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** Stage locally. The library never sees a playlist, transport stream or incomplete MP4. */
final class WebVideo {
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
                throw new CaptureSource.Problem("The MP4 duration differs from the playlist. Nothing was imported.");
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
            if(choice!=null&&choice.audioLink!=null)audio=File.createTempFile("audio-", ".mp4",file.getParentFile());
            HlsVod plan=HlsVod.pull(address,transport,stop,progress,fetch,choice,audio);
            if(!plan.choices.isEmpty())return CaptureSource.Preview.qualities(plan);
            converting.run();
            try{
                if(audio!=null)SplitTrackJoin.join(transport,audio,file,plan.milliseconds,stop);
                else StreamMux.convert(transport,file,stop);
                if(file.length()>CaptureSource.MAX_BYTES)throw new IOException();
                details(file,plan.milliseconds,choice!=null&&choice.audio);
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
        }finally{transport.delete();if(audio!=null)audio.delete();}
    }
}
