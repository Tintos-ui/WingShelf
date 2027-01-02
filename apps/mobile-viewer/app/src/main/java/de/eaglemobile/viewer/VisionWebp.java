package de.eaglemobile.viewer;

import android.graphics.*;
import java.io.*;
import java.nio.*;
import java.nio.file.Files;
import java.util.*;

/** Bounded animation review. Decode individual WebP patches and compose on one canvas. */
final class VisionWebp {
    private static int u24(byte[] b,int p){
        return (b[p]&255)|((b[p+1]&255)<<8)|((b[p+2]&255)<<16);
    }
    private static void put(byte[] b,int i,int n){
        for(int k=0;k<4;k++)b[i+k]=(byte)(n>>>(8*k));
    }
    private static void check(boolean ok)throws IOException{if(!ok)throw new IOException();}
    private static int four(byte[] b,int p){return ByteBuffer.wrap(b,p,4).getInt();}
    private static int length(byte[] b,int p){
        return ByteBuffer.wrap(b,p+4,4).order(ByteOrder.LITTLE_ENDIAN).getInt();
    }
    static boolean animation(File file,VisionFrames out)throws IOException{
        byte[] header=new byte[30];
        try(DataInputStream in=new DataInputStream(new FileInputStream(file))){
            if(file.length()<30)return false;
            in.readFully(header);
        }
        if(four(header,12)!=0x56503858||(header[20]&2)==0)return false;
        check(file.length()<=GifFrames.BYTES&&length(header,12)==10);
        byte[] b=Files.readAllBytes(file.toPath());
        check(length(b,0)==b.length-8);
        int w=u24(b,24)+1,h=u24(b,27)+1;
        check((long)w*h<=2097152&&w<=2048&&h<=2048);
        List<Integer> indices=new ArrayList<>();
        boolean anim=false;
        long work=0;
        for(int p=30;p<b.length;){
            check(p+8<=b.length);
            int kind=four(b,p),n=length(b,p);
            check(n>=0&&n+(long)p+8+(n&1)<=b.length);
            if(kind==0x414e494d){check(n==6&&!anim);anim=true;}
            else if(kind==0x414e4d46){
                check(anim&&n>=24&&indices.size()<240);
                int fw=u24(b,p+14)+1,fh=u24(b,p+17)+1;
                check(2*u24(b,p+8)+fw<=w&&2*u24(b,p+11)+fh<=h&&(b[p+23]&252)==0);
                work+=(long)fw*fh;
                check(work<=48000000);indices.add(p);
            }
            p+=8+n+(n&1);
        }
        check(!indices.isEmpty());
        Bitmap canvas=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(canvas);
        Paint erase=new Paint();erase.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        long time=0;
        try{
            for(int i=0;i<indices.size();i++){
                check(!Thread.currentThread().isInterrupted());
                int p=indices.get(i),x=2*u24(b,p+8),y=2*u24(b,p+11);
                int fw=u24(b,p+14)+1,fh=u24(b,p+17)+1,flags=b[p+23];
                int size=length(b,p)-16;
                boolean alpha=four(b,p+24)==0x414c5048;
                byte[] riff=new byte[(alpha?30:12)+size];
                System.arraycopy(b,0,riff,0,12);put(riff,4,riff.length-8);
                if(alpha){
                    System.arraycopy(b,12,riff,12,18);
                    riff[20]=16;
                    System.arraycopy(b,p+14,riff,24,6);
                }
                System.arraycopy(b,p+24,riff,riff.length-size,size);
                BitmapFactory.Options bounds=new BitmapFactory.Options();
                bounds.inJustDecodeBounds=true;
                BitmapFactory.decodeByteArray(riff,0,riff.length,bounds);
                check(bounds.outWidth==fw&&bounds.outHeight==fh);
                Bitmap part=BitmapFactory.decodeByteArray(riff,0,riff.length);
                check(part!=null);
                try{
                    if((flags&2)!=0)c.drawRect(x,y,x+fw,y+fh,erase);
                    c.drawBitmap(part,x,y,null);
                }finally{part.recycle();}
                if(i==0||i==indices.size()/2||i==indices.size()-1){
                    Bitmap flat=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
                    flat.eraseColor(Color.WHITE);
                    new Canvas(flat).drawBitmap(canvas,0,0,null);
                    out.add(flat,"Frame "+(i+1)+" · "+time+" ms");
                }
                if((flags&1)!=0)c.drawRect(x,y,x+fw,y+fh,erase);
                time+=u24(b,p+20);
            }
        }finally{canvas.recycle();}
        return true;
    }
}
