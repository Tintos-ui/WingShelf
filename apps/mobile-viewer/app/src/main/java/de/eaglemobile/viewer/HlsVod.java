package de.eaglemobile.viewer;

import java.io.*;
import java.net.URI;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import javax.net.ssl.HttpsURLConnection;

/** Small finite media playlists only. Validate the entire list before fetching any segment. */
final class HlsVod {
    private static final int MAX_LIST=65536, MAX_PARTS=48;
    private static final String LIMIT="Use one complete, unencrypted HLS video (AVC with optional AAC, up to 5 minutes, 48 TS parts and 128 MiB). Adaptive, live and protected streams are unsupported.";
    final List<URI> parts=new ArrayList<>();
    long milliseconds;

    static boolean playlist(URI uri){
        return uri.getPath().toLowerCase(Locale.ROOT).endsWith(".m3u8")&&!CaptureSource.partial(uri);
    }

    static HlsVod parse(URI page,String text)throws CaptureSource.Problem {
        HlsVod plan=new HlsVod();
        boolean pending=false,ended=false;
        double duration=0;
        String[] lines=text.split("\\r?\\n");
        if(lines.length==0||!lines[0].equals("#EXTM3U"))throw new CaptureSource.Problem(LIMIT);
        for(int i=1;i<lines.length;i++){
            String row=lines[i].trim();
            if(row.isEmpty())continue;
            if(ended||row.length()>4096)throw new CaptureSource.Problem(LIMIT);
            if(row.equals("#EXT-X-ENDLIST")){ended=true;continue;}
            if(row.startsWith("#EXTINF:")){
                if(pending||!row.matches("#EXTINF:[0-9]{1,3}(\\.[0-9]{1,9})?,.*"))throw new CaptureSource.Problem(LIMIT);
                double seconds=Double.parseDouble(row.substring(8,row.indexOf(',')));
                duration+=seconds;
                if(seconds<=0||duration>300)throw new CaptureSource.Problem(LIMIT);
                pending=true;
            }else if(row.startsWith("#")){
                if(row.startsWith("#EXT")&&!row.matches("#EXT-X-((VERSION|TARGETDURATION|MEDIA-SEQUENCE):[0-9]+|PLAYLIST-TYPE:VOD|INDEPENDENT-SEGMENTS)"))
                    throw new CaptureSource.Problem(LIMIT);
            }else{
                if(!pending||plan.parts.size()>=MAX_PARTS||row.contains("#"))throw new CaptureSource.Problem(LIMIT);
                URI part;
                try{part=CaptureSource.checked(page.resolve(row).toASCIIString());}
                catch(IllegalArgumentException e){throw new CaptureSource.Problem(LIMIT);}
                if(!part.getHost().equalsIgnoreCase(page.getHost())||!part.getPath().toLowerCase(Locale.ROOT).endsWith(".ts")
                        ||CaptureSource.partial(part)||plan.parts.contains(part))throw new CaptureSource.Problem(LIMIT);
                plan.parts.add(part);
                pending=false;
            }
        }
        plan.milliseconds=Math.round(duration*1000);
        if(!ended||pending||plan.parts.isEmpty()||plan.milliseconds<1)throw new CaptureSource.Problem(LIMIT);
        return plan;
    }

    interface Fetch {
        int get(URI uri,OutputStream out,int max,BooleanSupplier stop,IntConsumer progress)throws IOException;
    }
    static long pull(URI page,File transport,BooleanSupplier cancel,IntConsumer progress,Fetch fetch)throws IOException{
        long start=System.nanoTime();
        BooleanSupplier stop=()->cancel.getAsBoolean()||System.nanoTime()-start>180_000_000_000L;
        if(stop.getAsBoolean())throw new InterruptedIOException();
        ByteArrayOutputStream list=new ByteArrayOutputStream();
        fetch.get(page,list,MAX_LIST,stop,n->{});
        HlsVod plan=parse(page,list.toString("UTF-8"));
        int total=0;
        try(OutputStream out=new BufferedOutputStream(new FileOutputStream(transport))){
            for(URI part:plan.parts){
                if(stop.getAsBoolean())throw new InterruptedIOException();
                final int offset=total;
                int size=fetch.get(part,out,CaptureSource.MAX_BYTES-total,stop,n->progress.accept(offset+n));
                if(size<=0||size%188!=0||size>CaptureSource.MAX_BYTES-total)throw new CaptureSource.Problem(LIMIT);
                total+=size;
            }
        }
        if(stop.getAsBoolean())throw new InterruptedIOException();
        return plan.milliseconds;
    }

    static int copy(HttpsURLConnection c,boolean playlist,OutputStream out,int max,BooleanSupplier stop,IntConsumer progress)throws IOException{
        if(c.getResponseCode()!=200||c.getHeaderField("Content-Range")!=null)
            throw new CaptureSource.Problem("The playlist or a part was unavailable. Redirects and partial segments are unsupported.");
        String type=String.valueOf(c.getContentType()).split(";",2)[0].trim().toLowerCase(Locale.ROOT);
        if(!(playlist?type.matches("application/(vnd\\.apple\\.mpegurl|x-mpegurl)|audio/(x-)?mpegurl"):
                type.equals("video/mp2t")||type.equals("application/octet-stream")))throw new CaptureSource.Problem(LIMIT);
        long expected=c.getContentLengthLong();
        if(expected>max)throw new CaptureSource.Problem(LIMIT);
        byte[] buf=new byte[32768];
        int total=0,last=0;
        try(InputStream in=new BufferedInputStream(c.getInputStream())){
            while(true){
                if(stop.getAsBoolean())throw new InterruptedIOException();
                int n=in.read(buf);
                if(n<0)break;
                if(n>max-total)throw new CaptureSource.Problem(LIMIT);
                out.write(buf,0,n);
                total+=n;
                if(total-last>=524288){progress.accept(total);last=total;}
            }
        }
        if(expected>=0&&total!=expected)throw new CaptureSource.Problem("Incomplete download. Try again.");
        progress.accept(total);
        return total;
    }
}
