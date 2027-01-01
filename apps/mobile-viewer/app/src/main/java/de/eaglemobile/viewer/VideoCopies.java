package de.eaglemobile.viewer;

import android.graphics.*;
import android.media.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.Locale;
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
        if(!range.canTrim()||target.length()!=0||source.getCanonicalFile().equals(target.getCanonicalFile()))
            throw new IOException();
        boolean finished=false;
        try{
            Trim result=remux(source,target,range,removeAudio,progress);
            MediaFormats.verifyMovie(target);
            progress.report(100,100);
            finished=true;
            return result;
        }finally{if(!finished)target.delete();}
    }

    private static Trim remux(File source,File target,VideoSelection range,boolean removeAudio,Progress progress)throws IOException{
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
            mux=new MediaMuxer(target.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            MediaFormat format=extractor.getTrackFormat(video);
            if(format.containsKey(MediaFormat.KEY_ROTATION))mux.setOrientationHint(format.getInteger(MediaFormat.KEY_ROTATION));
            int picture=mux.addTrack(format);
            int sound=audio<0?-1:mux.addTrack(extractor.getTrackFormat(audio));
            mux.start();
            ByteBuffer data=ByteBuffer.allocateDirect(8*1024*1024);
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            long written=0;
            int previous=-1;
            for(int pass=0;pass<(audio<0?1:2);pass++){
                if(pass==1){
                    extractor.unselectTrack(video);
                    extractor.selectTrack(audio);
                    extractor.seekTo(base,MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                }
                int count=0;
                // Keep decode order for B frames. Stop before the first excluded reference frame.
                while(extractor.getSampleTrackIndex()>=0){
                    long time=extractor.getSampleTime();
                    if(time>=range.end*1000L)break;
                    long pts=range.trimTimeUs(base,time);
                    if(pts>=0){
                        int flags=extractor.getSampleFlags();
                        if((flags&(MediaExtractor.SAMPLE_FLAG_ENCRYPTED|MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME))!=0)
                            throw new IOException();
                        data.clear();
                        int size=extractor.readSampleData(data,0);
                        written+=size;
                        if(size<=0||size>data.capacity()||written>256L*1024*1024)throw new IOException();
                        info.set(0,size,pts,(flags&MediaExtractor.SAMPLE_FLAG_SYNC)!=0?MediaCodec.BUFFER_FLAG_KEY_FRAME:0);
                        mux.writeSampleData(pass==0?picture:sound,data,info);
                        int percent=(int)(100*pts/(range.end*1000L-base));
                        if(audio>=0)percent=pass*50+percent/2;
                        if(percent>previous){progress.report(percent,100);previous=percent;}
                        count++;
                    }
                    if(!extractor.advance())break;
                }
                if(count==0)throw new IOException();
            }
            mux.stop();

        }finally{
            extractor.release();
            if(mux!=null)mux.release();
        }
        MediaExtractor copy=new MediaExtractor();
        try{
            copy.setDataSource(target.getAbsolutePath());
            tracks.verify(types(copy));
            for(int i=0;i<copy.getTrackCount();i++){
                copy.selectTrack(i);
                copy.seekTo(0,MediaExtractor.SEEK_TO_NEXT_SYNC);
                if(copy.getSampleTrackIndex()!=i||copy.getSampleTime()<0)throw new IOException();
                copy.unselectTrack(i);
            }
        }finally{copy.release();}
        return new Trim(base,tracks.audio>=0);
    }
}
