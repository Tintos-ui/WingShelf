package de.eaglemobile.viewer;

import java.io.*;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.math.BigDecimal;
import java.util.Locale;

/** Millisecond range, end exclusive. Decode only inside the source. */
final class VideoSelection {
    final int start,end,duration;

    VideoSelection(int duration,int start,int end){
        if(start<0||end>duration||start>=end)throw new IllegalArgumentException();
        this.duration=duration;this.start=start;
        this.end=end;
    }

    static int parse(String text,int duration){
        String value=text.trim().replace(',','.');
        if(!value.matches("[0-9]{1,7}([.][0-9]{1,3})?"))throw new IllegalArgumentException();
        long ms=new BigDecimal(value).movePointRight(3).longValueExact();
        if(ms>duration)throw new IllegalArgumentException();
        return (int)ms;
    }

    static String seconds(int ms){return String.format(Locale.ROOT,"%.3f",ms/1000d);}

    static VideoSelection window(int duration,int at,boolean fine){
        if(at<0||at>=duration)throw new IllegalArgumentException();
        int width=fine?Math.min(duration,2000):duration;
        int left=Math.max(0,Math.min(at-width/2,duration-width));
        return new VideoSelection(duration,left,left+width);
    }

    static int step(int at,int delta,int duration){
        return (int)Math.max(0,Math.min(duration-1L,(long)at+delta));
    }

    int sample(int index,int count){
        if(index<0||index>=count||count<2)throw new IllegalArgumentException();
        return start+(int)((end-start-1L)*index/(count-1));
    }

    VideoSelection withEdge(boolean first,int ms){
        int gap=Math.min(100,end-start);
        return first?new VideoSelection(duration,Math.max(0,Math.min(ms,end-gap)),end)
            :new VideoSelection(duration,start,Math.min(duration,Math.max(ms,start+gap)));
    }

    boolean canGif(){return end-start>=100&&end-start<=VideoGif.MAX_MS;}
    boolean canTrim(){return end-start>=100&&end-start<=120000;}

    long trimTimeUs(long firstSyncUs,long presentationUs){
        if(firstSyncUs<start*1000L||firstSyncUs>=end*1000L)throw new IllegalArgumentException();
        return presentationUs<firstSyncUs||presentationUs>=end*1000L?-1:presentationUs-firstSyncUs;
    }

    static final class Marker {
        final String name;
        final int start,end;
        Marker(String text,int start,int end,int duration){
            name=text.trim();
            if(name.isEmpty()||name.length()>60||start<0||start>=duration||end<start||end>duration)
                throw new IllegalArgumentException();
            this.start=start;this.end=end;
        }
        @Override public String toString(){
            return name+" · "+seconds(start)+(start==end?"":" – "+seconds(end))+" s";
        }
    }

    /** Per-library metadata keyed by item and immutable revision. Never change the catalog. */
    static final class Markers {
        private static final Object lock=new Object();
        private final File file;
        private final int duration;
        Markers(File library,String original,int duration){
            if(!original.matches("[A-Za-z0-9_-]{1,100}-[a-f0-9]{64}\\.bin"))throw new IllegalArgumentException();
            file=new File(new File(library,"video-markers"),original+".v1");
            this.duration=duration;
        }
        List<Marker> list()throws IOException{
            List<Marker> values=new ArrayList<>();
            synchronized(lock){
                if(!file.exists())return values;
                if(file.length()>16384)throw new IOException();
                try(DataInputStream input=new DataInputStream(new BufferedInputStream(new FileInputStream(file)))){
                    int count=input.readUnsignedByte();
                    if(count>48)throw new IOException();
                    for(int i=0;i<count;i++)
                        values.add(new Marker(input.readUTF(),input.readInt(),input.readInt(),duration));
                    if(input.read()!=-1)throw new IOException();
                }
            }
            return values;
        }
        void add(String name,int start,int end)throws IOException{
            synchronized(lock){
                List<Marker> values=list();
                if(values.size()>=48)throw new IOException();
                values.add(new Marker(name,start,end,duration));
                save(values);
            }
        }
        void remove(Marker marker)throws IOException{
            synchronized(lock){
                List<Marker> values=list();
                for(Marker value:values){
                    if(value.start==marker.start&&value.end==marker.end&&value.name.equals(marker.name)){
                        values.remove(value);save(values);return;
                    }
                }
                throw new IOException();
            }
        }
        private void save(List<Marker> values)throws IOException{
            File dir=file.getParentFile();
            if(!dir.isDirectory()&&!dir.mkdir())throw new IOException();
            File temp=File.createTempFile("marker-",".part",dir);
            try{
                try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(temp)))){
                    out.writeByte(values.size());
                    for(Marker value:values){
                        out.writeUTF(value.name);out.writeInt(value.start);out.writeInt(value.end);
                    }
                }
                Files.move(temp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            }finally{temp.delete();}
        }
    }
}
