package de.eaglemobile.viewer;

import java.io.*;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Stream one opaque video frame at a time to GIF89a. The per-frame palette
 * uses weighted median cuts over occupied 5-bit RGB bins. The encoder has
 * no Android dependencies so the lab can decode its output independently.
 */
final class VideoGif {
    static final int MAX_SIDE=480, MAX_MS=60000, MAX_FPS=12;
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
                throw new IllegalArgumentException("Select between 0.1 and 60 seconds.");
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

    interface Source {void read(int ms,int[] pixels)throws Exception;}

    /** Optional lab-only, monotonic phase totals. No paths, pixels or logging. */
    static final class Cost {
        long setup,source,extract,scale,copy,quantize,lzw,replay,output,total,bytes;
        int reused,decoded;
        String report(){
            return "ns total="+total+" setup="+setup+" source="+source+" seekDecodeNativeScale="+extract+
                " fallbackScale="+scale+" pixels="+copy+" quantize="+quantize+" lzw="+lzw+
                " replay="+replay+" writes="+output+" decoded="+decoded+" reused="+reused+" bytes="+bytes;
        }
    }
    private Cost cost;

    // Count only actual writes below the buffer. Capture offsets without flushing per frame.
    private static final class Sink extends OutputStream {
        final FileOutputStream file;
        final Cost cost;
        long written;
        Sink(FileOutputStream file,Cost cost){this.file=file;this.cost=cost;}
        @Override public void write(int value)throws IOException{
            file.write(value);written++;
        }
        @Override public void write(byte[] b,int off,int len)throws IOException{
            long start=cost==null?0:System.nanoTime();
            file.write(b,off,len);
            written+=len;
            if(cost!=null)cost.output+=System.nanoTime()-start;
        }
    }
    private static final class Buffer extends BufferedOutputStream {
        Buffer(Sink sink){super(sink,16384);}
        long position(){return ((Sink)out).written+count;}
    }
    private static void check(BooleanSupplier canceled)throws InterruptedIOException{
        if(canceled.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
    }
    // Each frame has its own opaque palette and LZW dictionary. Reuse the exact
    // encoded block at the same timestamp, replacing only the little-endian delay.
    private void replay(RandomAccessFile input,long start,long end,int delay,byte[] scratch,
                        BooleanSupplier canceled)throws IOException{
        if(start<0||end-start<8||end>input.length())throw new IOException("Invalid GIF range");
        input.seek(start);
        for(long offset=start;offset<end;){
            check(canceled);
            int n=(int)Math.min(scratch.length,end-offset);
            input.readFully(scratch,0,n);
            if(offset==start){
                if(scratch[0]!=0x21||scratch[1]!=(byte)0xf9||scratch[2]!=4||scratch[3]!=4)
                    throw new IOException("Invalid GIF frame control");
                scratch[4]=(byte)delay;scratch[5]=(byte)(delay>>>8);
            }
            out.write(scratch,0,n);
            offset+=n;
        }
        frames++;
    }
    /** Writes a new private scratch file. The caller owns the source. */
    static void render(File temp,Clip clip,int width,int height,Source source,BooleanSupplier canceled,
                       IntConsumer progress,long reserve,Cost cost,boolean reuse)throws Exception{
        boolean complete=false;
        long begin=cost==null?0:System.nanoTime();
        int unique=reuse&&clip.mode==Clip.BOUNCE?clip.count/2+1:clip.count;
        long[] offsets=unique<clip.count?new long[unique+1]:null;
        try{
            try(FileOutputStream file=new FileOutputStream(temp)){
                Sink sink=new Sink(file,cost);
                try(Buffer out=new Buffer(sink)){
                    VideoGif writer=new VideoGif(out,width,height);
                    writer.cost=cost;
                    int[] pixels=new int[width*height];
                    for(int i=0;i<unique;i++){
                        check(canceled);
                        if(i%8==0&&temp.getUsableSpace()<reserve)throw new IOException("GIF space");
                        if(offsets!=null)offsets[i]=out.position();
                        long start=cost==null?0:System.nanoTime();
                        source.read(clip.timeMs(i),pixels);
                        if(cost!=null){cost.source+=System.nanoTime()-start;cost.decoded++;}
                        check(canceled);
                        writer.frame(pixels,clip.delayCs(i));
                        progress.accept(i+1);
                    }
                    if(offsets!=null){
                        check(canceled);
                        offsets[unique]=out.position();
                        out.flush();
                        byte[] scratch=new byte[16384];
                        try(RandomAccessFile input=new RandomAccessFile(temp,"r")){
                            for(int i=unique;i<clip.count;i++){
                                check(canceled);
                                if(i%8==0&&temp.getUsableSpace()<reserve)throw new IOException("GIF space");
                                int original=clip.count-i;
                                if(clip.timeMs(original)!=clip.timeMs(i))throw new IOException("Unexpected GIF time");
                                long before=cost==null?0:System.nanoTime()-cost.output;
                                writer.replay(input,offsets[original],offsets[original+1],clip.delayCs(i),scratch,canceled);
                                if(cost!=null){cost.replay+=System.nanoTime()-cost.output-before;cost.reused++;}
                                progress.accept(i+1);
                            }
                        }
                    }
                    check(canceled);
                    writer.finish();
                }
                if(cost!=null)cost.bytes=sink.written;
            }
            check(canceled);
            complete=true;
        }finally{
            if(!complete)temp.delete();
            if(cost!=null)cost.total=System.nanoTime()-begin+cost.setup;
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
        long start=cost==null?0:System.nanoTime();
        quantize(pixels);
        if(cost!=null)cost.quantize+=System.nanoTime()-start;
        out.write(new byte[]{0x21,(byte)0xf9,4,4});
        word(delayCs);
        out.write(new byte[]{0,0,0x2c,0,0,0,0});
        word(width);word(height);out.write(0x87); // local, 256 colors
        out.write(palette);
        long before=cost==null?0:System.nanoTime()-cost.output;
        encode(pixels);
        if(cost!=null)cost.lzw+=System.nanoTime()-cost.output-before;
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

    private final int[] cumulative=new int[32];
    private final Box[] boxes=new Box[256];
    private final class Box {
        int first,end,axis,weight;
        double score;
        void set(int lo,int hi){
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
            Arrays.fill(cumulative,0);
            for(int i=first;i<end;i++)cumulative[(keys[i]>>>axis)&31]+=freq[keys[i]];
            int sum=0,best=weight,cut=0;
            for(int a=0;a<31;a++){
                sum+=cumulative[a];
                int delta=Math.abs(weight-2*sum);
                if(delta<best){best=delta;cut=a;}
            }
            // The lookup table is built only after all splits. Reuse it as
            // scratch space to partition bins without branching on color.
            // Child bin order does not affect the next cut or the palette.
            int low=0,high=end-first-1;
            for(int i=first;i<end;i++){
                int key=keys[i];
                table[low]=table[high]=key;
                // Both ends hold this key. Advance only the matching end.
                int right=(cut-((key>>>axis)&31))>>>31;
                high-=right;
                low+=1-right;
            }
            System.arraycopy(table,0,keys,first,end-first);
            return first+low;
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
        int length=1;
        if(boxes[0]==null)boxes[0]=new Box();
        boxes[0].set(0,n);
        while(length<Math.min(256,n)){
            int biggest=0;
            for(int i=1;i<length;i++)if(boxes[i].score>boxes[biggest].score)biggest=i;
            Box box=boxes[biggest];
            int split=box.split();
            if(boxes[length]==null)boxes[length]=new Box();
            boxes[length++].set(split,box.end);
            box.set(box.first,split);
        }
        for(int i=0;i<length;i++){
            int red=0,green=0,blue=0;
            Box box=boxes[i];
            for(int j=box.first;j<box.end;j++){
                int k=keys[j];table[k]=i;
                red+=r[k];green+=g[k];blue+=b[k];
            }
            palette[i*3]=(byte)(red/box.weight);
            palette[i*3+1]=(byte)(green/box.weight);
            palette[i*3+2]=(byte)(blue/box.weight);
        }
    }

    // 20-bit (prefix, palette index) and 12-bit code. No entry has code zero.
    private final int[] dictionary=new int[8192];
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
        Arrays.fill(dictionary,0);
        int next=258,width=9,prefix=table[bin(pixels[0])];
        bits=used=0;
        code(256,width);
        for(int i=1;i<pixels.length;i++){
            int c=table[bin(pixels[i])],key=(prefix<<8)|c;
            int slot=(key*0x9e3779b9)>>>19;
            int entry;
            while((entry=dictionary[slot])!=0&&(entry>>>12)!=key)slot=(slot+1)&8191;
            if(entry!=0){prefix=entry&4095;continue;}
            code(prefix,width);
            // The decoder builds the matching dictionary one entry later.
            if(next==(1<<width)&&width<12)width++;
            if(next<4096){dictionary[slot]=(key<<12)|next++;}
            else{code(256,width);Arrays.fill(dictionary,0);next=258;width=9;}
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
