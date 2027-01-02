package de.eaglemobile.viewer;

import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class DashVodTest {
    static final URI URL=URI.create("https://photos.example/path/test.mpd");
    static String track(String type,String codec){
        return "<AdaptationSet mimeType='"+type+"/mp4'><Representation id='"+type+"' codecs='"+codec+"'>"
            +"<SegmentTemplate timescale='1000' initialization='$RepresentationID$.mp4' media='$RepresentationID$-$Number$.m4s'>"
            +"<SegmentTimeline><S t='0' d='1000' r='1'/></SegmentTimeline></SegmentTemplate></Representation></AdaptationSet>";
    }
    static final String MPD="<MPD xmlns='urn:mpeg:dash:schema:mpd:2011' type='static' mediaPresentationDuration='PT2S'><Period>"
            +track("video","avc1.42c01e")+track("audio","mp4a.40.2")+"</Period></MPD>";
    static void reject(String xml)throws Exception{
        try{DashVod.parse(URL,xml);throw new AssertionError(xml);}
        catch(CaptureSource.Problem ok){}
    }
    public static void main(String[] args)throws Exception{
        assert CaptureSource.shared("Watch blob:https://photos.example/tmp").isEmpty();
        assert CaptureSource.shared("data:text/plain,https://photos.example/tmp").isEmpty();
        assert CaptureSource.shared("URL: "+URL).equals(URL.toString());
        assert CaptureSource.videoPage(URL.resolve("index"),"<a href='test.mpd'>Video</a>").links.equals(List.of(URL));
        HlsVodTest.Reply reply=new HlsVodTest.Reply(URL);
        reply.mime="application/dash+xml";
        assert HlsVodTest.read(reply,65536)==188;
        for(int status:new int[]{401,403,206,302}){
            reply.code=status;
            HlsVodTest.blocked(reply,65536);
        }
        reply.code=200;reply.mime="text/html";
        HlsVodTest.blocked(reply,65536);
        DashVod plan=DashVod.parse(URL,MPD);
        assert plan.ms==2000 && plan.video.equals(List.of(URL.resolve("video.mp4"),URL.resolve("video-1.m4s"),URL.resolve("video-2.m4s")));
        assert DashVod.parse(URL,MPD.replace("><SegmentTimeline><S t='0' d='1000' r='1'/></SegmentTimeline>", " duration='1000'>")).audio.size()==3;
        reject(MPD.replace("static","dynamic"));
        reject(MPD.replace("<Period>","<Period><ContentProtection/>"));
        reject("<!DOCTYPE MPD SYSTEM 'https://example.org/evil'>"+MPD);
        reject(MPD.replace("r='1'","r='-1'"));
        reject(MPD.replace("r='1'","r='999999999'"));
        reject(MPD.replace("t='0'","t='500'"));
        reject(MPD.replace("media='","media='https://other.example/"));
        reject(MPD.replace("avc1","hvc1"));
        reject(MPD.replace("PT2S","PT301S"));
        reject(MPD.replace("PT2S","PT3S"));
        reject(MPD.replace("mp4a.40.2","encv"));
        reject(MPD.replace("initialization='","presentationTimeOffset='1' initialization='"));
        reject(MPD.replace("<Period>","<Period><BaseURL>/other/</BaseURL>"));
        File v=File.createTempFile("vid",".part"),a=File.createTempFile("aud",".part");
        try{
            List<URI> calls=new ArrayList<>();
            HlsVod.Fetch fetch=(uri,out,max,stop,progress)->{
                calls.add(uri);
                byte[] data=uri.equals(URL)?MPD.getBytes(StandardCharsets.UTF_8):new byte[]{1};
                out.write(data);return data.length;
            };
            URI fixture=URL.resolve("example.mpd");
            assert DashVod.pull(fixture,v,a,()->false,n->{},(uri,out,max,stop,progress)->{
                String name=uri.getPath().substring(uri.getPath().lastIndexOf('/')+1);
                byte[] data=java.nio.file.Files.readAllBytes(ClearFragmentsTest.source.resolve(name));
                assert data.length<=max;
                out.write(data);return data.length;
            })==2000;
            assert ClearFragments.inspect(v,true,2000,()->false)==24;
            assert ClearFragments.inspect(a,false,2000,()->false)==94;
            assert DashVod.pull(URL,v,a,()->false,n->{},fetch)==2000;
            assert calls.size()==7 && v.length()==3 && a.length()==3;
            try{DashVod.pull(URL,v,a,()->true,n->{},fetch);throw new AssertionError();}
            catch(InterruptedIOException expected){assert calls.size()==7;}
        }finally{v.delete();a.delete();}
    }
}
