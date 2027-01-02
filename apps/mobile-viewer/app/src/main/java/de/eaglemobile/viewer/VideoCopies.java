package de.eaglemobile.viewer;

import android.graphics.*;
import android.media.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Work only on scratch files. Callers decide whether to commit the result. */
final class VideoCopies {
    interface Progress { void report(int done,int total)throws IOException; }

    static void sequence(File source,File target,VideoSelection range,boolean zip,Progress progress)throws Exception{
        MediaMetadataRetriever reader=new MediaMetadataRetriever();
        Bitmap sheet=null;
        try{
            reader.setDataSource(source.getAbsolutePath());
            sheet=zip?null:Bitmap.createBitmap(960,960,Bitmap.Config.ARGB_8888);
            Canvas canvas=zip?null:new Canvas(sheet);
            if(canvas!=null)canvas.drawColor(Color.BLACK);
            Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
            paint.setColor(Color.WHITE);paint.setTextSize(24);
            try(OutputStream out=new BufferedOutputStream(new FileOutputStream(target));
                ZipOutputStream frames=zip?new ZipOutputStream(out):null){
                for(int i=0;i<6;i++){
                    progress.report(i,6);
                    int time=range.sample(i,6);
                    Bitmap frame=VideoTools.extract(reader,time,zip?1920:480);
                    try{
                        if(zip){
                            frames.putNextEntry(new ZipEntry(String.format(Locale.ROOT,"%02d-%dms.jpg",i+1,time)));
                            if(!frame.compress(Bitmap.CompressFormat.JPEG,94,frames))throw new IOException();
                            frames.closeEntry();
                        }else{
                            int x=i%2*480,y=i/2*320;
                            RectF area=new RectF(x+4,y+4,x+476,y+278);
                            Matrix matrix=new Matrix();
                            matrix.setRectToRect(new RectF(0,0,frame.getWidth(),frame.getHeight()),area,Matrix.ScaleToFit.CENTER);
                            canvas.drawBitmap(frame,matrix,paint);
                            canvas.drawText(VideoSelection.seconds(time)+" s",x+12,y+306,paint);
                        }
                    }finally{frame.recycle();}
                }
                progress.report(6,6);
                if(!zip&&!sheet.compress(Bitmap.CompressFormat.JPEG,94,out))throw new IOException();
            }
        }finally{
            if(sheet!=null)sheet.recycle();
            reader.release();
        }
    }

    private static String[] types(MediaExtractor extractor){
        String[] result=new String[extractor.getTrackCount()];
        for(int i=0;i<result.length;i++)
            result[i]=extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
        return result;
    }

    static final class Trim {
        final long startUs;
        final boolean audio;
        Trim(long startUs,boolean audio){this.startUs=startUs;this.audio=audio;}
    }

    static long trim(File source,File target,VideoSelection range,Progress progress)throws IOException{
        return trim(source,target,range,false,progress).startUs;
    }

    /** Only write to a fresh scratch file. Keep the original stream timestamps relative to the first sync frame. */
    static Trim trim(File source,File target,VideoSelection range,boolean removeAudio,Progress progress)throws IOException{
        return trim(source,target,range,removeAudio,progress,()->false);
    }

    private static void poll(BooleanSupplier cancelled)throws InterruptedIOException{
        if(cancelled.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
    }

    static Trim trim(File source,File target,VideoSelection range,boolean removeAudio,
                     Progress progress,BooleanSupplier cancelled)throws IOException{
        if(!range.canTrim()||target.length()!=0||source.getCanonicalFile().equals(target.getCanonicalFile()))
            throw new IOException();
        boolean finished=false;
        try{
            poll(cancelled);
            Trim result=remux(source,target,range,removeAudio,progress,cancelled);
            poll(cancelled);
            MediaFormats.verifyMovie(target);
            progress.report(100,100);
            poll(cancelled);
            finished=true;
            return result;
        }finally{if(!finished)target.delete();}
    }

    private static Trim remux(File source,File target,VideoSelection range,boolean removeAudio,
                              Progress progress,BooleanSupplier cancelled)throws IOException{
        File dir=target.getAbsoluteFile().getParentFile();
        Mp4Tracks.Budget budget=new Mp4Tracks.Budget(LocalLibrary.MAX_MEDIA,dir.getUsableSpace(),OfflineStore.RESERVE);
        long[] counts={0,0},latest={-1,-1};
        MediaExtractor audioReader=null;
        MediaExtractor extractor=new MediaExtractor();
        MediaMuxer mux=null;
        Mp4Tracks tracks;
        long base;
        try{
            extractor.setDataSource(source.getAbsolutePath());
            tracks=Mp4Tracks.select(removeAudio,types(extractor));
            int video=tracks.video,audio=tracks.audio;
            extractor.selectTrack(video);
            extractor.seekTo(range.start*1000L,MediaExtractor.SEEK_TO_NEXT_SYNC);
            base=extractor.getSampleTime();
            if(base<range.start*1000L||base>=range.end*1000L||
                    (extractor.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_SYNC)==0)throw new IOException();
            if(audio>=0){
                audioReader=new MediaExtractor();
                audioReader.setDataSource(source.getAbsolutePath());
                audioReader.selectTrack(audio);
                audioReader.seekTo(base,MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            }
            poll(cancelled);
            mux=new MediaMuxer(target.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            MediaFormat format=extractor.getTrackFormat(video);
            if(format.containsKey(MediaFormat.KEY_ROTATION))mux.setOrientationHint(format.getInteger(MediaFormat.KEY_ROTATION));
            int picture=mux.addTrack(format);
            int sound=audio<0?-1:mux.addTrack(extractor.getTrackFormat(audio));
            mux.start();
            ByteBuffer data=ByteBuffer.allocateDirect(8*1024*1024);
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            int previous=-1;
            long untilCheck=0,endUs=range.end*1000L;
            // Separate cursors keep decode order within each track and interleave
            // audio with video without staging an entire track in memory.
            while(true){
                poll(cancelled);
                long vt=nextTime(extractor,endUs),at=nextTime(audioReader,endUs);
                if(vt==endUs&&at==endUs)break;
                int slot=vt<=at?0:1;
                MediaExtractor reader=slot==0?extractor:audioReader;
                long pts=range.trimTimeUs(base,reader.getSampleTime());
                if(pts>=0){
                    int flags=reader.getSampleFlags();
                    if((flags&(MediaExtractor.SAMPLE_FLAG_ENCRYPTED|MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME))!=0)
                        throw new IOException();
                    data.clear();
                    long expected=android.os.Build.VERSION.SDK_INT>=28?reader.getSampleSize():-1;
                    if(expected>data.capacity())throw new IOException();
                    int size=reader.readSampleData(data,0);
                    if(size>data.capacity()||expected>=0&&expected!=size)throw new IOException();
                    budget.add(size);
                    if(untilCheck<size){
                        long free=dir.getUsableSpace()-OfflineStore.RESERVE;
                        if(free<size)throw new IOException("Trim space");
                        untilCheck=Math.min(free,8L<<20);
                    }
                    untilCheck-=size;
                    info.set(0,size,pts,(flags&MediaExtractor.SAMPLE_FLAG_SYNC)!=0?MediaCodec.BUFFER_FLAG_KEY_FRAME:0);
                    mux.writeSampleData(slot==0?picture:sound,data,info);
                    counts[slot]++;
                    latest[slot]=Math.max(latest[slot],pts);
                    int percent=(int)(95*pts/(endUs-base));
                    if(percent>previous){progress.report(percent,100);previous=percent;}
                }
                reader.advance();
            }
            if(counts[0]==0||audio>=0&&counts[1]==0)throw new IOException();
            poll(cancelled);
            mux.stop();
        }finally{
            extractor.release();
            if(audioReader!=null)audioReader.release();
            if(mux!=null)mux.release();
        }
        budget.finish(target.length());
        if(dir.getUsableSpace()<OfflineStore.RESERVE)throw new IOException("Trim space");
        progress.report(95,100);
        poll(cancelled);
        MediaExtractor copy=new MediaExtractor();
        try{
            copy.setDataSource(target.getAbsolutePath());
            String[] output=types(copy);
            tracks.verify(output);
            for(int i=0;i<output.length;i++){
                int slot=output[i].startsWith("video/")?0:1;
                copy.selectTrack(i);
                copy.seekTo(0,MediaExtractor.SEEK_TO_NEXT_SYNC);
                if(copy.getSampleTrackIndex()!=i||copy.getSampleTime()<0)throw new IOException();
                if(slot==0&&(copy.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_SYNC)==0)throw new IOException();
                long count=0,last=-1;
                do{
                    poll(cancelled);
                    if(copy.getSampleTrackIndex()!=i||copy.getSampleTime()<0)throw new IOException();
                    last=Math.max(last,copy.getSampleTime());
                    count++;
                }while(copy.advance());
                // Allow timescale rounding and small AAC edit-list offsets.
                if(count!=counts[slot]||Math.abs(last-latest[slot])>100000L)
                    throw new IOException("Incomplete MP4 track");
                copy.unselectTrack(i);
            }
        }finally{copy.release();}
        return new Trim(base,tracks.audio>=0);
    }

    private static long nextTime(MediaExtractor reader,long endUs){
        return reader==null||reader.getSampleTrackIndex()<0?endUs:Math.min(endUs,reader.getSampleTime());
    }
}
