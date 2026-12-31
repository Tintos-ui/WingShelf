package de.eaglemobile.viewer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Index only. Android decodes one compressed rectangle at a time. */
final class GifFrames {
    static final int BYTES=8*1024*1024;
    static final class Frame {
        final int x,y,width,height,disposal,start,end,control;
        Frame(int x,int y,int w,int h,int disposal,int start,int end,int control){
            this.x=x;this.y=y;width=w;height=h;this.disposal=disposal;
            this.start=start;this.end=end;this.control=control;
        }
    }
    final List<Frame> frames=new ArrayList<>();
    final int width,height;
    private final byte[] data;
    private final int header;
    private int pos;

    GifFrames(byte[] bytes)throws IOException{
        data=bytes;
        check(bytes.length>=14&&bytes.length<=BYTES);
        String signature=new String(data,0,6,StandardCharsets.US_ASCII);
        check(signature.equals("GIF89a")||signature.equals("GIF87a"));
        pos=6;width=word();height=word();
        check(width>0&&height>0&&width<=2048&&height<=2048&&(long)width*height<=2097152);
        int flags=read();skip(2);palette(flags);header=pos;
        int control=-1,disposal=0;
        long work=0;
        while(true){
            int start=pos,marker=read();
            if(marker==0x3b)break;
            if(marker==0x21){
                int kind=read();
                if(kind==0xf9){
                    check(control<0&&read()==4);
                    control=start;disposal=(read()>>2)&7;
                    skip(3);check(disposal<=3&&read()==0);
                }else{
                    check(kind==0xfe||kind==0xff);
                    blocks();
                }
                continue;
            }
            check(marker==0x2c&&frames.size()<240);
            int x=word(),y=word(),w=word(),h=word();
            check(w>0&&h>0&&x+w<=width&&y+h<=height);
            int packed=read();
            check(((packed|flags)&128)!=0);
            palette(packed);
            int bits=read();check(bits>=2&&bits<=8);
            int payload=pos;
            blocks();check(pos-payload>1);
            work+=(long)w*h;
            check(work<=48000000);
            frames.add(new Frame(x,y,w,h,disposal,start,pos,control));
            control=-1;disposal=0;
        }
        check(!frames.isEmpty()&&control<0);
    }

    // Match the viewer compositor. Transparent pixels flatten onto white.
    int background(Frame frame){
        if(frame.control>=0&&(data[frame.control+3]&1)!=0)return 0xffffffff;
        int offset=13+3*(data[11]&255);
        if(offset+3>header)return 0xffffffff;
        return 0xff000000|((data[offset]&255)<<16)|((data[offset+1]&255)<<8)|(data[offset+2]&255);
    }

    private static void check(boolean ok)throws IOException{
        if(!ok)throw new IOException("Frame selection unavailable");
    }
    private int read()throws IOException{check(pos<data.length);return data[pos++]&255;}
    private int word()throws IOException{return read()|(read()<<8);}
    private void skip(int size)throws IOException{check(size<=data.length-pos);pos+=size;}
    private void palette(int flags)throws IOException{if((flags&128)!=0)skip(6<<(flags&7));}
    private void blocks()throws IOException{for(int n=read();n!=0;n=read())skip(n);}

    // Preserve local/global palettes, interlacing and transparency. Move the
    // rectangle to (0,0) in a standalone GIF before decoding the patch.
    byte[] single(int index){
        Frame f=frames.get(index);
        int at=header+(f.control<0?0:8);
        byte[] out=new byte[at+f.end-f.start+1];
        System.arraycopy(data,0,out,0,header);
        if(f.control>=0)System.arraycopy(data,f.control,out,header,8);
        System.arraycopy(data,f.start,out,at,f.end-f.start);
        System.arraycopy(data,f.start+5,out,6,4);
        java.util.Arrays.fill(out,at+1,at+5,(byte)0);
        out[out.length-1]=0x3b;
        return out;
    }
}
