package de.eaglemobile.viewer;
import java.io.*;
import java.util.regex.*;

final class ByteRange {
    final long start,end;final boolean partial;
    ByteRange(long start,long end,boolean partial){this.start=start;this.end=end;this.partial=partial;}
    long length(){return end-start+1;}
    static ByteRange parse(String range,long size){
        if(size<=0)return null;if(range==null)return new ByteRange(0,size-1,false);
        Matcher m=Pattern.compile("^bytes=([0-9]*)-([0-9]*)$").matcher(range);
        if(!m.matches()||m.group(1).isEmpty()&&m.group(2).isEmpty())return null;
        try{
            long start,end=size-1;
            if(m.group(1).isEmpty()){long suffix=Long.parseLong(m.group(2));if(suffix<=0)return null;start=Math.max(0,size-suffix);}
            else{start=Long.parseLong(m.group(1));if(!m.group(2).isEmpty())end=Math.min(end,Long.parseLong(m.group(2)));}
            if(start<0||start>=size||start>end)return null;
            return new ByteRange(start,end,true);
        }catch(NumberFormatException e){return null;}
    }
    InputStream open(File file)throws IOException{
        RandomAccessFile in=new RandomAccessFile(file,"r");try{in.seek(start);}catch(IOException e){in.close();throw e;}
        return new InputStream(){
            long remaining=length();
            @Override public int read()throws IOException{if(remaining<=0)return -1;int v=in.read();if(v>=0)remaining--;return v;}
            @Override public int read(byte[] b,int off,int len)throws IOException{if(len==0)return 0;if(remaining<=0)return -1;int n=in.read(b,off,(int)Math.min(remaining,len));if(n>0)remaining-=n;return n;}
            @Override public void close()throws IOException{in.close();}
            @Override public int available(){return (int)Math.min(Integer.MAX_VALUE,remaining);}
        };
    }
}
