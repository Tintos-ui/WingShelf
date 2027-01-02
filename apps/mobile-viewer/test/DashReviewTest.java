package de.eaglemobile.viewer;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class DashReviewTest {
    interface Operation { void run()throws Exception; }
    static void deny(Operation op)throws Exception{
        try{op.run();throw new AssertionError("unexpected stream approval");}
        catch(IOException expected){}
    }
    static final URI URL=DashVodTest.URL;
    static final class Source implements HlsVod.Fetch {
        boolean live=true;
        long tick=10;
        String xml=DashVodTest.MPD;
        List<URI> requests=new ArrayList<>();
        DashReview read()throws IOException{return new DashReview(URL,this,()->live,()->tick);}
        public int get(URI path,OutputStream out,int max,java.util.function.BooleanSupplier stop,
                       java.util.function.IntConsumer progress)throws IOException{
            if(stop.getAsBoolean())throw new InterruptedIOException();
            requests.add(path);
            byte[] data=path.equals(URL)?xml.getBytes(StandardCharsets.UTF_8):new byte[]{1,2,3};
            if(data.length>max)throw new IOException();
            out.write(data);return data.length;
        }
    }
    static void read(HlsVod.Fetch f,URI path)throws IOException{
        f.get(path,new ByteArrayOutputStream(),65536,()->false,n->{});
    }
    public static void main(String[] a)throws Exception{
        Source s=new Source();
        DashReview plan=s.read();
        assert s.requests.equals(List.of(URL))&&plan.durationMs==2000&&plan.segments==4;
        assert plan.sha256.equals(java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(s.xml.getBytes(StandardCharsets.UTF_8))));
        s.xml="<changed/>";
        HlsVod.Fetch parts=plan.approve(URL);
        assert s.requests.size()==1;
        deny(()->plan.approve(URL));
        Path dir=Files.createTempDirectory("mpd-review");
        File v=dir.resolve("v").toFile(),audio=dir.resolve("a").toFile();
        try{
            assert DashVod.pull(URL,v,audio,()->false,n->{},parts)==2000;
            assert v.length()==9&&audio.length()==9;
            assert s.requests.size()==7;
            deny(()->read(parts,URL.resolve("extra.m4s")));
            assert s.requests.size()==7;
        }finally{Files.deleteIfExists(v.toPath());Files.deleteIfExists(audio.toPath());Files.delete(dir);}
        Source edited=new Source();
        DashReview stale=edited.read();
        deny(()->stale.approve(URL.resolve("other.mpd")));deny(()->stale.approve(URL));
        DashReview expired=edited.read();edited.tick+=120000000000L;
        deny(()->expired.approve(URL));
        DashReview changed=edited.read();edited.live=false;
        deny(()->changed.approve(URL));
        Source redirect=new Source();
        HlsVod.Fetch f=redirect.read().approve(URL);
        read(f,URL);
        deny(()->read(f,URL.resolve("https://elsewhere.example/video.mp4")));
        deny(()->read(f,URL.resolve("video.mp4")));
        assert redirect.requests.size()==1;
        Source switched=new Source();
        HlsVod.Fetch g=switched.read().approve(URL);
        read(g,URL);switched.live=false;
        deny(()->read(g,URL.resolve("video.mp4")));
        assert switched.requests.size()==1;
        Source broken=new Source();
        broken.xml=broken.xml.replace("static","dynamic");deny(broken::read);
        broken.xml=DashVodTest.MPD.replace("<Period>","<Period><ContentProtection/>");deny(broken::read);
        broken.xml=DashVodTest.MPD.replace("initialization='","initialization='https://private.local/");deny(broken::read);
        assert broken.requests.equals(List.of(URL,URL,URL));
    }
}
