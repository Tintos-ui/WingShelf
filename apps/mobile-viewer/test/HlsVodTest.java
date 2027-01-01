package de.eaglemobile.viewer;

import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;

public class HlsVodTest {
    static final URI page=URI.create("https://media.example/a/video.m3u8");
    static final String list="#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:1.25,\na.ts\n#EXTINF:2.5,\nb.ts\n#EXT-X-ENDLIST\n";
    static void refused(String text)throws Exception {
        try { HlsVod.parse(page,text); throw new AssertionError(text); }
        catch(CaptureSource.Problem expected){}
    }
    static final class Reply extends javax.net.ssl.HttpsURLConnection {
        int code=200;
        String mime="video/mp2t";
        long bytes=188;
        Reply()throws Exception{super(page.toURL());}
        public int getResponseCode(){return code;}
        public String getContentType(){return mime;}
        public long getContentLengthLong(){return bytes;}
        public String getHeaderField(String name){return null;}
        public InputStream getInputStream(){return new ByteArrayInputStream(new byte[188]);}
        public String getCipherSuite(){return null;}
        public java.security.cert.Certificate[] getServerCertificates(){return null;}
        public java.security.cert.Certificate[] getLocalCertificates(){return null;}
        public void connect(){}
        public void disconnect(){}
        public boolean usingProxy(){return false;}
    }
    static int read(Reply r,int max)throws IOException{
        return HlsVod.copy(r,false,new ByteArrayOutputStream(),max,()->false,n->{});
    }
    static void blocked(Reply r,int max)throws IOException{
        try{read(r,max);throw new AssertionError();}
        catch(CaptureSource.Problem expected){}
    }
    public static void main(String[] args)throws Exception{
        assert HlsVod.parse(page,list).milliseconds==3750;
        assert HlsVod.parse(page,list).parts.get(1).equals(page.resolve("b.ts"));
        for(String tag:new String[]{"KEY:METHOD=AES-128","KEY:METHOD=NONE","SESSION-KEY","STREAM-INF","MAP","DISCONTINUITY","BYTERANGE","GAP","PART"})
            refused(list.replace("a.ts","#EXT-X-"+tag+"\na.ts"));
        for(String bad:new String[]{"https://other.example/a.ts","http://media.example/a.ts","//other.example/b.ts","a.m4s","b.ts","a.ts?range=1-3","file:///a.ts","a.ts#x"})
            refused(list.replace("a.ts",bad));
        refused(list.replace("#EXT-X-ENDLIST",""));
        refused(list+"#EXTINF:1,\nc.ts\n");
        refused(list.replace("1.25","NaN"));
        refused(list.replace("1.25","301"));
        refused(list.replace("#EXTINF:1.25,",""));
        refused(list.replace("a.ts","a.ts\n#EXTINF:2,"));
        String html="<video poster='still.jpg'><source src='video.m3u8'></video><a href='test.mp4'>Film</a>";
        CaptureSource.Preview choices=CaptureSource.videoPage(page.resolve("index.html"),html);
        assert choices.links.size()==2 && choices.links.get(0).equals(page);
        assert choices.label(page).contains("HLS");
        assert !choices.links.contains(page.resolve("still.jpg"));
        Reply r=new Reply();
        assert read(r,188)==188;
        blocked(r,187);
        r.bytes=-1;blocked(r,187);
        assert read(r,188)==188;
        r.bytes=190;blocked(r,200);
        r.bytes=188;r.mime="text/html";blocked(r,188);
        r.mime="video/mp2t";
        for(int code:new int[]{206,302,401,403,500}){r.code=code;blocked(r,188);}
        File temp=File.createTempFile("vod-test",".ts");
        try {
            byte[] index=list.getBytes(StandardCharsets.UTF_8);
            HlsVod.Fetch fake=(uri,target,max,cancel,progress)->{
                byte[] bytes=uri.equals(page)?index:new byte[188];
                target.write(bytes);
                return bytes.length;
            };
            assert HlsVod.pull(page,temp,()->false,n->{},fake)==3750;
            assert temp.length()==376;
            try { HlsVod.pull(page,temp,()->true,n->{},fake); throw new AssertionError(); }
            catch(InterruptedIOException expected){}
        } finally {temp.delete();}
        System.out.println("HLS finite media, origin, limits, cancellation and page selection OK");
    }
}
