package de.eaglemobile.viewer;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

/** Check container boundaries before admitting new MKV/WebM imports. No codec claims. */
final class MatroskaInput {
    private final RandomAccessFile in;
    private int remaining=1000000;
    private final byte[] buffer=new byte[4096];
    private long base=-1,position;
    private int available;

    private int next()throws IOException{
        if(position<base||position>=base+available){
            in.seek(position);
            base=position;
            available=in.read(buffer);
            require(available>0);
        }
        return buffer[(int)(position++-base)]&255;
    }
    private static final int SEGMENT=0x18538067, TRACKS=0x1654ae6b, CLUSTER=0x1f43b675;
    private static final class Element {
        final int id;
        final long start,end;
        final boolean open;
        Element(int id,long start,long end,boolean open){
            this.id=id;this.start=start;this.end=end;this.open=open;
        }
    }
    private MatroskaInput(RandomAccessFile in){this.in=in;}
    private static void require(boolean ok)throws IOException{
        if(!ok)throw new IOException("Incomplete or unsupported Matroska video. Check the original file.");
    }

    // EBML identifiers keep the marker bit. Lengths omit it and reserve all ones.
    private long number(boolean id)throws IOException{
        int first=next();
        require(first!=0);
        int extra=Integer.numberOfLeadingZeros(first)-24;
        require(!id||extra<4);
        long value=id?first:first&(127>>extra);
        for(int i=0;i<extra;i++)value=(value<<8)|next();
        return !id&&value==(1L<<(7*(extra+1)))-1?-1:value;
    }

    private Element element(long offset,long limit)throws IOException{
        require(--remaining>=0&&limit-offset>=2&&!Thread.currentThread().isInterrupted());
        position=offset;
        int id=(int)number(true);
        long length=number(false),start=position;
        require(start<=limit&&length<=limit-start);
        if(length<0)require(id==SEGMENT||id==CLUSTER);
        return new Element(id,start,length<0?limit:start+length,length<0);
    }

    static void verify(File file,String extension)throws IOException{
        try(RandomAccessFile in=new RandomAccessFile(file,"r")){
            new MatroskaInput(in).verify("webm".equals(extension)?"webm":"matroska");
        }
    }
    private void verify(String expected)throws IOException{
        long length=in.length();
        Element header=element(0,length);
        require(header.id==0x1a45dfa3&&header.end<=4096);
        boolean type=false;
        for(long p=header.start;p<header.end;){
            Element field=element(p,header.end);
            if(field.id==0x4282){
                require(!type&&field.end-field.start==expected.length());
                byte[] name=new byte[expected.length()];
                for(int i=0;i<name.length;i++)name[i]=(byte)next();
                require(expected.equals(new String(name,StandardCharsets.US_ASCII)));
                type=true;
            }
            p=field.end;
        }
        require(type);
        boolean tracks=false,media=false;
        for(long p=header.end;p<length;){
            Element segment=element(p,length);
            p=segment.end;
            if(segment.id==0xec||segment.id==0xbf)continue; // Void or CRC
            require(segment.id==SEGMENT);
            for(long q=segment.start;q<segment.end;){
                Element section=element(q,segment.end);
                q=section.end;
                if(section.id==TRACKS&&section.end-section.start>=2)tracks=true;
                if(section.id!=CLUSTER)continue;
                // A live cluster can end at the next top-level element.
                for(long r=section.start;r<section.end;){
                    Element block=element(r,section.end);
                    if(section.open&&(block.id==CLUSTER||block.id==TRACKS)){
                        q=r;break;
                    }
                    r=block.end;
                    if((block.id==0xa3||block.id==0xa0)&&block.end-block.start>=5){
                        media=true;
                    }
                }
            }
        }
        require(tracks&&media);
    }
}
