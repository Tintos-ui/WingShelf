package de.eaglemobile.viewer;

import android.graphics.*;
import android.media.*;
import android.os.SystemClock;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;

/** Read real decoder output PTS. Container seeking alone can return the next WebM cluster. */
final class VisionVideo {
    static void sample(MediaExtractor source,MediaFormat format,long duration,int rotation,VisionFrames result)throws IOException{
        String mime=format.getString(MediaFormat.KEY_MIME);
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
        format.setInteger(MediaFormat.KEY_ROTATION,0); // CPU output below applies the track transform once.
        MediaCodec codec=MediaCodec.createDecoderByType(mime);
        long until=SystemClock.elapsedRealtime()+30000;
        try{
            codec.configure(format,null,null,0);
            codec.start();
            Set<Long> seen=new HashSet<>();
            for(int percent:new int[]{10,50,90}){
                long target=duration*percent*10;
                if(percent!=10)codec.flush();
                source.seekTo(Math.max(0,target-1000000),MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                if(source.getSampleTime()>target)source.seekTo(0,MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                boolean eos=false;
                MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
                int inputs=0;
                Bitmap last=null;
                long stamp=-1;
                try{
                    while(true){
                        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                        if(SystemClock.elapsedRealtime()>until||inputs>1024)throw new IOException("Decoder budget exceeded");
                        int in=eos?-1:codec.dequeueInputBuffer(2000);
                        if(in>=0){
                            long pts=source.getSampleTime();
                            if(pts<0){
                                codec.queueInputBuffer(in,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                                eos=true;
                            }else{
                                if((source.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_ENCRYPTED)!=0)throw new IOException("Protected track");
                                ByteBuffer data=codec.getInputBuffer(in);
                                data.clear();
                                int size=source.readSampleData(data,0);
                                if(size<=0)throw new IOException("Invalid sample");
                                codec.queueInputBuffer(in,0,size,pts,0);
                                source.advance();
                                inputs++;
                            }
                        }
                        int out=codec.dequeueOutputBuffer(info,5000);
                        if(out<0)continue;
                        try{
                            if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0&&
                                    info.presentationTimeUs>=Math.max(0,target-250000)){
                                if(last!=null)last.recycle();
                                try(Image image=codec.getOutputImage(out)){
                                    last=convert(image,rotation,codec.getOutputFormat(out));
                                }
                                stamp=info.presentationTimeUs;
                                if(stamp>=target)break;
                            }
                            if((info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0)break;
                        }finally{codec.releaseOutputBuffer(out,false);}
                    }
                    if(last==null||stamp>target+1000000)throw new IOException("Frame unavailable near requested time");
                    if(seen.add(stamp))result.add(last,(stamp/1000)+" ms");
                }finally{if(last!=null&&!last.isRecycled())last.recycle();}
            }
        }finally{codec.release();}
    }
    private static Bitmap convert(Image image,int rotation,MediaFormat format)throws IOException{
        if(image==null||image.getFormat()!=ImageFormat.YUV_420_888)throw new IOException("Unsupported decoder pixels");
        Rect r=image.getCropRect();
        if(r.isEmpty()||(long)r.width()*r.height()>9000000)throw new IOException("Invalid output size");
        int max=Math.max(512,Math.max(r.width(),r.height()));
        int w=Math.max(1,r.width()*512/max),h=Math.max(1,r.height()*512/max);
        Image.Plane[] planes=image.getPlanes();
        ByteBuffer[] data={planes[0].getBuffer(),planes[1].getBuffer(),planes[2].getBuffer()};
        int[] pixels=new int[w*h],v=new int[3];
        boolean full=format.containsKey(MediaFormat.KEY_COLOR_RANGE)&&format.getInteger(MediaFormat.KEY_COLOR_RANGE)==MediaFormat.COLOR_RANGE_FULL;
        boolean hd=format.containsKey(MediaFormat.KEY_COLOR_STANDARD)&&format.getInteger(MediaFormat.KEY_COLOR_STANDARD)==MediaFormat.COLOR_STANDARD_BT709;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int xx=r.left+x*r.width()/w,yy=r.top+y*r.height()/h;
            for(int i=0;i<3;i++){
                int shift=i==0?0:1;
                v[i]=data[i].get(data[i].position()+(yy>>shift)*planes[i].getRowStride()+(xx>>shift)*planes[i].getPixelStride())&255;
            }
            double l=full?v[0]:(v[0]-16)*255./219,u=(v[1]-128)*(full?1:255./224),cr=(v[2]-128)*(full?1:255./224);
            pixels[y*w+x]=Color.rgb(clamp(l+(hd?1.575:1.402)*cr),clamp(l-(hd?.187:.344)*u-(hd?.468:.714)*cr),clamp(l+(hd?1.856:1.772)*u));
        }
        Bitmap b=Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888);
        if(rotation==0)return b;
        Matrix m=new Matrix();m.postRotate(rotation);
        Bitmap rotated=Bitmap.createBitmap(b,0,0,w,h,m,true);
        if(rotated!=b)b.recycle();
        return rotated;
    }
    private static int clamp(double x){return Math.min(255,Math.max(0,(int)Math.round(x)));}
}
