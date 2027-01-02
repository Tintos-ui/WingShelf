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
        Reply()throws Exception{this(page);}
        Reply(URI uri)throws Exception{super(uri.toURL());}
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
    static final String quality="#EXT-X-STREAM-INF:BANDWIDTH=1950000,RESOLUTION=1280x720,CODECS=\"avc1.4d401f,mp4a.40.2\",FRAME-RATE=24.000";
    static final String master="#EXTM3U\n#EXT-X-VERSION:3\n"+quality+"\nsmaller/q.m3u8?sig=x%2By&b=2\n"
            +"#EXT-X-STREAM-INF:BANDWIDTH=4000000\nlarge.m3u8\n";
    static void selection(File temp)throws Exception{
        URI address=URI.create(page+"?access=only-for-index");
        for(String bad:new String[]{
            master.replace("smaller/q.m3u8","https://other.example/q.m3u8"),
            master.replace("large.m3u8","video.m3u8"),
            master.replace("large.m3u8","large.m3u8?%72ange=1-3"),
            master.replace("large.m3u8","large.m3u8#conflict"),
            master.replace("large.m3u8","https://a:b@media.example/l.m3u8"),
            master.replace("large.m3u8","large.m4s"),
            master.replace("large.m3u8","smaller/q.m3u8?sig=x%2By&b=2"),
            master.replace("large.m3u8",""),
            master.replace("BANDWIDTH=4000000","BANDWIDTH=0"),
            master.replace("BANDWIDTH=4000000","BANDWIDTH=1,BANDWIDTH=2"),
            master.replace("BANDWIDTH=4000000","BANDWIDTH=2,AUDIO=\"other\""),
            master.replace("1280x720","0x1"),
            master.replace("mp4a.40.2","ac-3"),
            master.replace("avc1.4d401f","hev1"),
            master.replace("avc1.4d401f,",""),
            master.replace("avc1.4d401f,mp4a.40.2\"","avc1.4d401f"),
            master+"#EXT-X-SESSION-KEY:METHOD=AES-128\n",
            master+"#EXT-X-MEDIA:TYPE=AUDIO\n",master+"#EXT-X-ENDLIST\n",
            master+list,master+"#EXT-X-MAP:URI=init.mp4\n"}){
            try{HlsVod.master(address,bad);throw new AssertionError(bad);}
            catch(CaptureSource.Problem expected){}
        }
        String many="#EXTM3U\n";
        for(int i=0;i<13;i++)many+=quality+"\n"+i+".m3u8\n";
        try{HlsVod.master(address,many);throw new AssertionError();}
        catch(CaptureSource.Problem expected){}
        java.util.List<URI> seen=new java.util.ArrayList<>();
        HlsVod.Fetch fixture=(uri,out,max,cancel,progress)->{
            seen.add(uri);
            byte[] bytes=uri.equals(address)?master.getBytes(StandardCharsets.UTF_8):
                uri.getPath().endsWith(".m3u8")?list.getBytes(StandardCharsets.UTF_8):new byte[188];
            out.write(bytes);return bytes.length;
        };
        HlsVod result=HlsVod.pull(address,temp,()->false,n->{},fixture,null);
        assert seen.equals(java.util.Collections.singletonList(address));
        assert temp.length()==0 && result.choices.size()==2;
        HlsVod.Variant selected=result.choices.get(0);
        assert selected.label.contains("1280 × 720") && selected.label.contains("1950000") && selected.label.contains("mp4a.40.2");
        assert !selected.label.contains("sig=") && selected.audio;
        CaptureSource.Preview options=CaptureSource.Preview.qualities(result);
        assert options.links.size()==2 && options.label(selected.link).equals(selected.label);
        assert options.source.isEmpty();
        try{options.selected(new boolean[]{true,true},"");throw new AssertionError();}
        catch(CaptureSource.Problem expected){}
        assert result.choices.get(1).label.contains("not declared");
        URI child=page.resolve("smaller/q.m3u8?sig=x%2By&b=2");
        assert child.equals(selected.link);
        try{HlsVod.pull(page,temp,()->false,n->{},fixture,selected);throw new AssertionError();}
        catch(CaptureSource.Problem expected){}
        assert seen.size()==1;
        try{HlsVod.pull(address,temp,()->true,n->{},fixture,selected);throw new AssertionError();}
        catch(InterruptedIOException expected){}
        assert seen.size()==1;
        for(String invalid:new String[]{master,list.replace("#EXT-X-ENDLIST",""),list.replace("a.ts","a.ts?range=5"),list.replace("a.ts","a.m4s")}){
            try{
                HlsVod.pull(address,temp,()->false,n->{},(uri,out,max,stop,progress)->{
                    assert uri.equals(child);
                    byte[] bytes=invalid.getBytes(StandardCharsets.UTF_8);
                    out.write(bytes);return bytes.length;
                },selected);
                throw new AssertionError();
            }catch(CaptureSource.Problem expected){}
        }
        HlsVod completed=HlsVod.pull(address,temp,()->false,n->{},fixture,selected);
        assert completed.milliseconds==3750 && temp.length()==376;
        assert seen.equals(java.util.Arrays.asList(address,child,child.resolve("a.ts"),child.resolve("b.ts")));
    }
    static void split(File video)throws Exception{
        String group="#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"aac\",NAME=\"Main\",DEFAULT=YES,AUTOSELECT=YES,URI=\"audio.m3u8\"\n";
        String index="#EXTM3U\n"+group+quality+",AUDIO=\"aac\"\nclip.m3u8\n";
        for(String bad:new String[]{index.replace(group,group+group),index.replace(group,""),
            index.replace("audio.m3u8","https://cdn.example/audio.m3u8"),index.replace("audio.m3u8","clip.m3u8"),
            index.replace("audio.m3u8","audio.m3u8?range=1-"),index.replace("TYPE=AUDIO","TYPE=VIDEO"),
            index.replace("mp4a.40.2","ec-3"),index.replace(",mp4a.40.2",""),index.replace("audio.m3u8","audio.mp4")}){
            try{HlsVod.master(page,bad);throw new AssertionError(bad);}catch(CaptureSource.Problem expected){}
        }
        String english=group.replace("Main","English").replace("DEFAULT=YES","LANGUAGE=\"en\",DEFAULT=YES")
                .replace("audio.m3u8","unused.m3u8?sig=SECRET");
        String german=group.replace("Main","Deutsch").replace("DEFAULT=YES","LANGUAGE=\"de\",DEFAULT=NO");
        String bilingual=index.replace(group,english+german);
        HlsVod both=HlsVod.master(page,bilingual);
        assert both.choices.size()==2;
        CaptureSource.Preview menu=CaptureSource.Preview.qualities(both);
        assert menu.links.size()==2 && menu.optionLabel(0).contains("AAC · en") && menu.optionLabel(1).contains("AAC · de");
        assert menu.qualities.get(1).audioLink.equals(page.resolve("audio.m3u8"));
        assert !menu.label(menu.links.get(0)).contains("AAC");
        assert both.choices.get(0).link.equals(both.choices.get(1).link);
        assert both.choices.get(0).label.contains("AAC · en")&&!both.choices.get(0).label.contains("SECRET");
        assert both.choices.get(1).label.contains("AAC · de");
        for(String malformed:new String[]{bilingual.replace("Deutsch","English"),bilingual.replace("\"de\"","\"EN\""),
                bilingual.replace("DEFAULT=NO","DEFAULT=YES"),bilingual.replace("unused.m3u8?sig=SECRET","audio.m3u8"),
                bilingual.replace("LANGUAGE=\"de\",",""),bilingual.replace("audio.m3u8","//other.example/a.m3u8"),
                bilingual.replace("\"de\"","\"de?secret\""),bilingual.replace("GROUP-ID=\"aac\",NAME=\"Deutsch","GROUP-ID=\"unused\",NAME=\"Deutsch")}){
            try{HlsVod.master(page,malformed);throw new AssertionError(malformed);}catch(CaptureSource.Problem expected){}
        }
        String expanded=bilingual;
        for(int number=2;number<=6;number++)expanded+=quality+",AUDIO=\"aac\"\nclip"+number+".m3u8\n";
        assert HlsVod.master(page,expanded).choices.size()==12;
        try{HlsVod.master(page,expanded+quality+"\nextra.m3u8\n");throw new AssertionError();}
        catch(CaptureSource.Problem expected){}
        HlsVod.Variant choice=HlsVod.master(page,index).choices.get(0);
        assert choice.audio && choice.label.contains("Separate AAC");
        String picture="#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-TARGETDURATION:2\n#EXT-X-MAP:URI=\"v.mp4\"\n#EXTINF:2,\nv.m4s\n#EXT-X-ENDLIST\n";
        String sound=picture.replace("v.","a.");
        Reply fragment=new Reply(page.resolve("v.m4s"));
        for(String type:new String[]{"video/mp4","audio/mp4","video/iso.segment","application/octet-stream"}){
            fragment.mime=type;assert read(fragment,188)==188;
        }
        fragment.mime="text/html";blocked(fragment,188);
        fragment.mime="video/mp2t";blocked(fragment,188);
        File audio=File.createTempFile("sound",".mp4");
        java.util.List<String> seen=new java.util.ArrayList<>();
        String[] lists={picture,sound};
        HlsVod.Fetch fixture=(uri,out,max,stop,progress)->{
            String name=uri.getPath().substring(3);
            seen.add(name);
            byte[] payload=(name.equals("clip.m3u8")?lists[0]:name.equals("audio.m3u8")?lists[1]:name).getBytes(StandardCharsets.UTF_8);
            if(!name.endsWith(".m3u8"))assert max==CaptureSource.MAX_BYTES-(seen.size()-3)*5;
            out.write(payload);
            return payload.length;
        };
        try{
            for(String bad:new String[]{list,sound.replace("#EXT-X-ENDLIST",""),sound.replace("a.mp4","//other.example/a.mp4"),
                    sound.replace("a.m4s","a.ts"),sound.replace("a.m4s","a.m4s?range=0-5"),
                    sound.replace("a.m4s","v.m4s"),sound.replace("a.mp4","v.mp4"),
                    sound.replace("#EXTINF:2","#EXTINF:4"),sound.replace("#EXTINF","#EXT-X-KEY:METHOD=SAMPLE-AES\n#EXTINF"),
                    sound.replace("#EXTINF","#EXT-X-MAP:URI=\"a.mp4\"\n#EXTINF"),
                    sound.replace("a.mp4\"","a.mp4\",BYTERANGE=\"100@0\""),index}){
                lists[1]=bad;seen.clear();
                try{HlsVod.pull(page,video,()->false,n->{},fixture,choice,audio);throw new AssertionError(bad);}
                catch(CaptureSource.Problem expected){assert seen.size()==2;}
            }
            lists[1]=sound;
            StringBuilder many=new StringBuilder();
            for(int i=0;i<25;i++)many.append("#EXTINF:0.08,\nv").append(i).append(".m4s\n");
            lists[0]=picture.replace("#EXTINF:2,\nv.m4s\n",many.toString());
            lists[1]=lists[0].replace('v','a');
            seen.clear();
            try{HlsVod.pull(page,video,()->false,n->{},fixture,choice,audio);throw new AssertionError();}
            catch(CaptureSource.Problem expected){assert seen.size()==2;}
            lists[0]=picture;lists[1]=sound;
            seen.clear();
            try{HlsVod.pull(page,video,()->seen.size()>=4,n->{},fixture,choice,audio);throw new AssertionError();}
            catch(InterruptedIOException expected){assert seen.size()==4;}
            seen.clear();
            assert HlsVod.pull(page,video,()->false,n->{},fixture,choice,audio).milliseconds==2000;
            assert seen.equals(java.util.Arrays.asList("clip.m3u8","audio.m3u8","v.mp4","v.m4s","a.mp4","a.m4s"));
            seen.clear();
            assert HlsVod.pull(page,video,()->false,n->{},fixture,both.choices.get(1),audio).milliseconds==2000;
            assert seen.equals(java.util.Arrays.asList("clip.m3u8","audio.m3u8","v.mp4","v.m4s","a.mp4","a.m4s"));
            assert "v.mp4v.m4s".equals(new String(java.nio.file.Files.readAllBytes(video.toPath()),StandardCharsets.UTF_8));
            assert "a.mp4a.m4s".equals(new String(java.nio.file.Files.readAllBytes(audio.toPath()),StandardCharsets.UTF_8));
        }finally{audio.delete();}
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
            selection(temp);
            split(temp);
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
