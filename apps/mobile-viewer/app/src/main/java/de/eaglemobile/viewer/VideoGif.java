package de.eaglemobile.viewer;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;

/**
 * Stream one opaque video frame at a time to GIF89a. The per-frame palette
 * uses weighted median cuts over occupied 5-bit RGB bins. The encoder has
 * no Android dependencies so the lab can decode its output independently.
 */
final class VideoGif {
    static final int MAX_SIDE=480, MAX_MS=12000, MAX_FPS=12;
    static final class Clip {
        final int start,end,count,lastSample;
        static final int FORWARD=0,REVERSE=1,BOUNCE=2;
        final int mode;

        Clip(int duration,int start,int end,int fps){
            this(duration,start,end,fps,FORWARD);
        }
        Clip(int duration,int start,int end,int fps,int mode){
            if(mode<FORWARD||mode>BOUNCE)throw new IllegalArgumentException();
            this.mode=mode;
            if(start<0 || end>duration || end-start<100 || end-start>MAX_MS || fps<1 || fps>MAX_FPS)
                throw new IllegalArgumentException("Select between 0.1 and 12 seconds.");
            this.start=start;
            this.end=end;
            int frames=Math.max(2,Math.round((end-start)*fps/1000f));
            // Keep the same headroom as forward playback before the exclusive cut.
            lastSample=(int)Math.round((end-start)*(frames-1d)/frames);
            count=mode==BOUNCE?frames-frames%2:frames;
        }
        // Round absolute presentation times so fractional rates do not drift.
        private int elapsed(int index){return (int)Math.round((end-start)*(double)index/count);}
        int timeMs(int index){
            if(mode==REVERSE)return start+elapsed(count-1-index);
            if(mode==BOUNCE){
                // Each endpoint occurs once. The return leg shares the original loop budget.
                int distance=Math.min(index,count-index);
                return start+(int)Math.round((double)lastSample*distance/(count/2));
            }
            return start+elapsed(index);
        }
        int delayCs(int index){
            return Math.round(elapsed(index+1)/10f)-Math.round(elapsed(index)/10f);
        }
    }

    private final OutputStream out;
    private final int width,height;
    private final int[] freq=new int[32768],keys=new int[32768],table=new int[32768];
    private final int[] r=new int[32768],g=new int[32768],b=new int[32768];
    private final byte[] palette=new byte[768];
    private boolean ended;
    private int frames;

    VideoGif(OutputStream out,int width,int height)throws IOException {
        if(width<1 || height<1 || width>MAX_SIDE || height>MAX_SIDE)
            throw new IllegalArgumentException("Invalid GIF dimensions.");
        this.width=width;this.height=height;this.out=out;
        out.write("GIF89a".getBytes(StandardCharsets.US_ASCII));
        word(width);word(height);
        out.write(new byte[]{0x70,0,0,0x21,(byte)0xff,11});
        out.write("NETSCAPE2.0".getBytes(StandardCharsets.US_ASCII));
        out.write(new byte[]{3,1,0,0,0});
    }
    void frame(int[] pixels,int delayCs)throws IOException {
        if(ended || pixels.length!=width*height || delayCs<1 || delayCs>65535 || frames>=MAX_MS*MAX_FPS/1000)
            throw new IllegalArgumentException("Invalid GIF frame.");
        quantize(pixels);
        out.write(new byte[]{0x21,(byte)0xf9,4,4});
        word(delayCs);
        out.write(new byte[]{0,0,0x2c,0,0,0,0});
        word(width);word(height);out.write(0x87); // local, 256 colors
        out.write(palette);
        encode(pixels);
        frames++;
    }
    void finish()throws IOException {
        if(ended || frames<1)throw new IllegalStateException("No GIF to finish.");
        out.write(0x3b);
        ended=true;
    }
    private void word(int n)throws IOException{out.write(n&255);out.write(n>>>8);}
    private static int bin(int color){
        return ((color>>>9)&0x7c00)|((color>>>6)&0x03e0)|((color>>>3)&31);
    }

    private final class Box {
        final int first,end,axis,weight;
        final double score;
        Box(int lo,int hi){
            first=lo;end=hi;
            int lr=31,lg=31,lb=31,hr=0,hg=0,hb=0,n=0;
            for(int i=lo;i<hi;i++){
                int k=keys[i],x=k>>>10,y=(k>>>5)&31,z=k&31;
                lr=Math.min(lr,x);hr=Math.max(hr,x);
                lg=Math.min(lg,y);hg=Math.max(hg,y);
                lb=Math.min(lb,z);hb=Math.max(hb,z);
                n+=freq[k];
            }
            weight=n;
            int range=Math.max(hr-lr,Math.max(hg-lg,hb-lb));
            axis=range==hg-lg?5:range==hr-lr?10:0;
            score=range*Math.sqrt(n);
        }
        int split(){
            int[] cumulative=new int[32];
            for(int i=first;i<end;i++)cumulative[(keys[i]>>>axis)&31]+=freq[keys[i]];
            int sum=0,best=weight,cut=0;
            for(int a=0;a<31;a++){
                sum+=cumulative[a];
                int delta=Math.abs(weight-2*sum);
                if(delta<best){best=delta;cut=a;}
            }
            int pivot=first;
            for(int i=first;i<end;i++)if(((keys[i]>>>axis)&31)<=cut){
                int swap=keys[pivot];keys[pivot++]=keys[i];keys[i]=swap;
            }
            return pivot;
        }
    }
    private void quantize(int[] pixels){
        Arrays.fill(freq,0);
        Arrays.fill(palette,(byte)0);
        int n=0;
        for(int p:pixels){
            int k=bin(p);
            if(freq[k]++==0){keys[n++]=k;r[k]=g[k]=b[k]=0;}
            r[k]+=(p>>>16)&255;g[k]+=(p>>>8)&255;b[k]+=p&255;
        }
        ArrayList<Box> boxes=new ArrayList<>(256);
        boxes.add(new Box(0,n));
        while(boxes.size()<Math.min(256,n)){
            int biggest=0;
            for(int i=1;i<boxes.size();i++)if(boxes.get(i).score>boxes.get(biggest).score)biggest=i;
            Box box=boxes.get(biggest);
            int split=box.split();
            boxes.set(biggest,new Box(box.first,split));
            boxes.add(new Box(split,box.end));
        }
        for(int i=0;i<boxes.size();i++){
            int red=0,green=0,blue=0;
            Box box=boxes.get(i);
            for(int j=box.first;j<box.end;j++){
                int k=keys[j];table[k]=i;
                red+=r[k];green+=g[k];blue+=b[k];
            }
            palette[i*3]=(byte)(red/box.weight);
            palette[i*3+1]=(byte)(green/box.weight);
            palette[i*3+2]=(byte)(blue/box.weight);
        }
    }

    private final int[] dictionary=new int[8192],codes=new int[8192];
    private final byte[] block=new byte[255];
    private int bits,used,size;
    private void flush()throws IOException {
        if(size>0){out.write(size);out.write(block,0,size);size=0;}
    }
    private void code(int value,int width)throws IOException {
        bits|=value<<used;used+=width;
        while(used>=8) {
            block[size++]=(byte)bits;
            if(size==255)flush();
            bits>>>=8;used-=8;
        }
    }
    private void encode(int[] pixels)throws IOException {
        out.write(8);
        Arrays.fill(dictionary,-1);
        int next=258,width=9,prefix=table[bin(pixels[0])];
        bits=used=0;
        code(256,width);
        for(int i=1;i<pixels.length;i++){
            int c=table[bin(pixels[i])],key=(prefix<<8)|c;
            int slot=(key*0x9e3779b9)>>>19;
            while(dictionary[slot]!=-1&&dictionary[slot]!=key)slot=(slot+1)&8191;
            if(dictionary[slot]==key){prefix=codes[slot];continue;}
            code(prefix,width);
            // The decoder builds the matching dictionary one entry later.
            if(next==(1<<width)&&width<12)width++;
            if(next<4096){dictionary[slot]=key;codes[slot]=next++;}
            else{code(256,width);Arrays.fill(dictionary,-1);next=258;width=9;}
            prefix=c;
        }
        code(prefix,width);
        if(next==(1<<width)&&width<12)width++;
        code(257,width);
        if(used>0)code(0,8-used);
        flush();
        out.write(0);
    }
}
