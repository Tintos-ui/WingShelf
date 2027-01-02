package de.eaglemobile.viewer;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

public final class ClearFragmentsTest {
    static final Path source=Paths.get("docs/spikes/split_tracks/fixture");
    static int inspect(Path temp,byte[] bytes,boolean video,long duration,boolean stop)throws Exception{
        Files.write(temp,bytes);
        return ClearFragments.inspect(temp.toFile(),video,duration,()->stop);
    }
    static void reject(Path temp,byte[] bytes,boolean video,long duration,boolean stop)throws Exception{
        try{inspect(temp,bytes,video,duration,stop);throw new AssertionError("Invalid track accepted");}
        catch(IOException expected){assert !stop||expected instanceof InterruptedIOException;}
    }
    public static void main(String[] args)throws Exception{
        Path temp=Files.createTempFile("clear-track-",".mp4");
        try{
            for(int i=0;i<2;i++){
                boolean video=i==0;
                ByteArrayOutputStream track=new ByteArrayOutputStream();
                for(String key:new String[]{"init-"+i,"part-"+i+"-1","part-"+i+"-2"})
                    Files.copy(source.resolve(key+".m4s"),track);
                byte[] bytes=track.toByteArray();
                assert inspect(temp,bytes,video,2000,false)==(video?24:94);
                reject(temp,bytes,!video,2000,false);
                reject(temp,bytes,video,2000,true);
                reject(temp,bytes,video,5000,false);
                reject(temp,java.util.Arrays.copyOf(bytes,bytes.length-1),video,2000,false);
                for(String box:new String[]{"tfdt","trun",video?"avc1":"mp4a"}){
                    int offset=new String(bytes,StandardCharsets.ISO_8859_1).lastIndexOf(box);
                    assert offset>0;
                    byte[] damaged=bytes.clone();
                    System.arraycopy((box.equals("avc1")?"encv":box.equals("mp4a")?"enca":"senc").getBytes(StandardCharsets.US_ASCII),0,damaged,offset,4);
                    reject(temp,damaged,video,2000,false);
                }
            }
        }finally{Files.deleteIfExists(temp);}
    }
}
