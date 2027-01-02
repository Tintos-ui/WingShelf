package de.eaglemobile.viewer;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

public final class CaptureSourceTest {
    private static void invalid(String text)throws Exception{
        try{CaptureSource.checked(text);throw new AssertionError("Unexpected address accepted");}
        catch(CaptureSource.Problem expected){}
    }
    private static void reject(URI uri,String mime,long size,File file,boolean cancel)throws Exception{
        try{
            CaptureSource.read(uri,mime,size,new ByteArrayInputStream(new byte[24]),file,()->cancel);
            throw new AssertionError("Unexpected preview accepted");
        }catch(IOException expected){}
    }
    public static void main(String[] args)throws Exception{
        String mdn="https://interactive-examples.mdn.mozilla.net/pages/tabbed/video.html";
        URI sharedPage=CaptureSource.checked(CaptureSource.shared(mdn));
        assert sharedPage.toASCIIString().equals(mdn);
        String example="<div id=\"html-editor\"><pre><code>&lt;video controls>&lt;source src=\"/media/cc0-videos/flower.mp4\" type=\"video/mp4\" />&lt;/video></code></pre></div>";
        CaptureSource.Preview videoLinks=CaptureSource.videoPage(sharedPage,example);
        for(String broken:new String[]{example+example,example.replace("flower","../flower"),example.replace("flower","%2e%2e/flower"),
                example.replace("video/mp4","video/webm"),example.replace("/media/","https://elsewhere.example/media/"),
                example.replace(".mp4",".mp4?session=test"),example.replace("&lt;/video>","&lt;script>&lt;/video>"),example+"x".repeat(65536)})
            assert CaptureSource.videoPage(sharedPage,broken).links.isEmpty();
        assert CaptureSource.videoPage(URI.create(mdn+"?key=test"),example).links.isEmpty();
        assert CaptureSource.videoPage(URI.create(mdn.replace("net/","net.example/")),example).links.isEmpty();
        assert videoLinks.links.equals(Collections.singletonList(sharedPage.resolve("/media/cc0-videos/flower.mp4")));
        assert CaptureSource.videoPage(sharedPage,"<video poster='/poster.png' src='blob:sample'></video>").links.isEmpty();
        String fixture="https://cdn.jsdelivr.net/gh/Tintos-ui/WingShelf@f3dc65e271e52745fdeb5b641cd9732637590c7e/vod/count.mpd";
        URI direct=CaptureSource.checked(" "+fixture+"\n");
        assert fixture.equals(direct.toASCIIString())&&direct.getRawUserInfo()==null&&DashVod.manifest(direct);
        for(String bad:new String[]{" ","\n","\r","\t","\u00a0","\u200b","\ufeff"}){
            try{CaptureSource.checked(fixture.replace("vod/","vod"+bad+"/"));throw new AssertionError("Hidden separator accepted");}
            catch(CaptureSource.Problem expected){assert expected.getMessage().contains("position "+(fixture.indexOf("/count")+1));}
        }
        invalid(fixture.replace("cdn.","name@cdn."));
        invalid(fixture.replace(".net/",".net:8443/"));
        invalid(fixture.replace("cdn.jsdelivr.net","192.168.1.1"));
        invalid(fixture.replace("vod/","vod%0a/"));
        assert CaptureSource.checked(fixture.replace("vod/","vod%20/")).getRawPath().endsWith("vod%20/count.mpd");
        // Two links are skipped around one successful save. Never replay that save.
        List<CaptureSource.Item> sequence=CaptureSource.lines(
            "https://a.example/1.png\nhttps://a.example/2.gif\nhttps://a.example/3.mp4\nhttps://a.example/4.mp4","Batch");
        CaptureSource.Deferred skipped=new CaptureSource.Deferred();
        skipped.add(sequence.get(0));skipped.add(sequence.get(2));
        assert skipped.size()==2;
        List<CaptureSource.Item> resumed=skipped.resume(sequence,3);
        assert resumed.equals(List.of(sequence.get(0),sequence.get(2),sequence.get(3)));
        assert skipped.size()==0 && resumed.get(2).tags.equals("Batch");
        skipped.add(resumed.get(0));
        assert skipped.resume(resumed,1).equals(resumed);
        assert new CaptureSource.Deferred().size()==0;
        try{skipped.resume(sequence,0);throw new AssertionError("Empty retry");}
        catch(IllegalStateException expected){}
        File stage=File.createTempFile("public-video",".part");
        try{
            byte[] movie=Files.readAllBytes(new File("plugins/mobile-connect/viewer/test/fixtures/clip.mp4").toPath());
            URI link=CaptureSource.checked("https://cdn.example/asset?id=2");
            assert movie.length==53848;
            for(String type:List.of("application/mp4","video/mp4","application/octet-stream","binary/octet-stream")){
                CaptureSource.Preview result=CaptureSource.read(link,type,-1,new ByteArrayInputStream(movie),stage,()->false);
                assert result.digest.equals("918d62d6574a5fc8ae20ab733f27324e8031b325ae66f754702b278add8155b4");
                assert ImportQueue.format(stage,result.mime).equals("mp4");
                assert Arrays.equals(movie,Files.readAllBytes(stage.toPath()));
                if("application/mp4".equals(type)){
                    File root=Files.createTempDirectory("synthetic-capture").toFile();
                    Connection local=LocalLibrary.create(root,"Private lab","");
                    OfflineStore store=LocalLibrary.storage(root,local.deviceId);
                    byte[] changed=movie.clone();changed[changed.length-1]^=1;
                    try{
                        LocalLibrary.add(store,new ByteArrayInputStream(changed),"clip.mp4","video/mp4",null,changed.length,result.digest);
                        throw new AssertionError("Changed payload accepted");
                    }catch(LocalLibrary.ChangedPreview expected){}
                    assert store.current.count==0;
                    try(InputStream in=new FileInputStream(stage)){
                        LocalLibrary.add(store,in,"clip.mp4","video/mp4",null,movie.length,result.digest);
                    }
                    OfflineStore reopened=LocalLibrary.storage(root,local.deviceId);
                    assert reopened.current.count==1;
                    String key=reopened.current.index.keySet().iterator().next();
                    assert Arrays.equals(movie,Files.readAllBytes(reopened.target(reopened.current.ref(key,"media")).toPath()));
                }
                CaptureSource.read(link,type,-1,new ByteArrayInputStream(movie,0,2048),stage,()->false);
                try{ImportQueue.format(stage,result.mime);throw new AssertionError("partial clip");}catch(IOException ok){}
            }
            byte[] fake="<html>not a movie, permission required</html>".getBytes(StandardCharsets.UTF_8);
            CaptureSource.Preview wrong=CaptureSource.read(link,"application/mp4",fake.length,new ByteArrayInputStream(fake),stage,()->false);
            try{ImportQueue.format(stage,wrong.mime);throw new AssertionError("fake clip");}catch(IOException ok){}
        }finally{stage.delete();}
        for(String bad:new String[]{"file:///a","javascript:void(0)","content://a/b","https://user@a.example/v",
                "http://a.example/","https://a.example:4242","https://localhost/", "https://a.local/",
                "https://127.0.0.1/p","https://[::1]/","https://a.example/%0a","https://a.example\\@evil.example/"})
            invalid(bad);
        String url="https://photos.example/docs/album?id=42&token=TEMP";
        assert CaptureSource.shared("An album\n"+url+"\nmore text").equals(url);
        assert CaptureSource.shared("not a link").isEmpty();
        assert !CaptureSource.multiple("A title\n"+url);
        assert CaptureSource.multiple(url+"\nhttps://example.org/b");
        assert CaptureSource.multiple(url+" http://example.org/b");
        assert CaptureSource.multiple("•https://a.example/\n•https://b.example/");
        String other="https://example.org/clip.mp4?x=1&y=2";
        List<CaptureSource.Item> shared=CaptureSource.lines(" "+url+"#a \r\n\n"+other+"\n","Trip, Sky");
        assert shared.size()==2&&shared.get(0).url.equals(url)&&shared.get(1).url.equals(other);
        for(CaptureSource.Item item:shared)assert item.tags.equals("Trip, Sky")&&item.source.isEmpty()&&item.title.isEmpty();
        StringBuilder dozen=new StringBuilder();
        for(int i=0;i<12;i++)dozen.append("https://example.org/").append(i).append('\n');
        assert CaptureSource.lines(dozen.toString(),"").size()==12;
        for(String bad:new String[]{"",url+"\nhttp://bad.example",url+"\n"+url+"#same",url+" "+other,
                url+"\nhttps://user@example.org/a",url+"\nhttps://localhost/a",dozen.toString()+url,
                url+String.join("",Collections.nCopies(16384," "))}){
            try{CaptureSource.lines(bad,"");throw new AssertionError("Bad batch accepted");}
            catch(CaptureSource.Problem expected){}
        }
        URI uri=CaptureSource.checked(url+"#preview");
        assert url.equals(uri.toString());
        assert CaptureSource.publicSource(uri).equals("https://photos.example/docs/album");
        for(String ip:new String[]{"0.0.0.0","127.0.0.1","172.16.0.2","100.65.0.1","192.168.10.1","10.0.0.4",
                "169.254.1.2","224.0.0.1","::1","fc00::1","fd00:1111::1","fe80::1","::ffff:127.0.0.1"})
            assert !CaptureSource.external(InetAddress.getByName(ip));
        assert CaptureSource.external(InetAddress.getByName("93.184.216.34"));
        List<String> batch=Arrays.asList(url,"https://photos.example/clip.mp4#preview");
        List<CaptureSource.Item> reviewed=CaptureSource.selection(batch,Arrays.asList("Album","Clip"),url,"Notes");
        assert reviewed.size()==2&&reviewed.get(1).url.equals("https://photos.example/clip.mp4");
        assert reviewed.get(1).source.equals("https://photos.example/docs/album");
        assert reviewed.get(1).description.equals("Notes")&&reviewed.get(1).title.equals("Clip");
        for(List<String> invalid:Arrays.asList(Collections.nCopies(13,url),Arrays.asList(url,"http://a.example/"),
                Arrays.asList(url,url),Collections.<String>emptyList())){
            try{
                CaptureSource.selection(invalid,Collections.nCopies(invalid.size(),"Name"),url,"");
                throw new AssertionError("Accepted invalid batch");
            }catch(CaptureSource.Problem expected){}
        }
        String html="<meta content='/media/one.jpg?q=1&amp;size=2' property='og:image'>"
                +"<IMG SRC='/media/one.jpg?q=1&amp;size=2'><img src='http://a.example/a'>"
                +"<meta NAME='twitter:image' content='https://cdn.example/three.png'>"
                +"<video src=\"two.mp4\"></video><source src=//cdn.example/two.webm>"
                +"<img src='file:///storage/secret'><img src='https://127.0.0.1/data'>";
        List<URI> links=CaptureSource.candidates(uri,html);
        assert links.equals(Arrays.asList(URI.create("https://photos.example/media/one.jpg?q=1&size=2"),
                URI.create("https://cdn.example/three.png"),URI.create("https://photos.example/docs/two.mp4"),
                URI.create("https://cdn.example/two.webm"))):links;
        String reel="<video src='blob:https://photos.example/reel' poster='still.jpg'></video>"
                +"<source src='/playlist.m3u8?track=1'><source src='/clip.mpd'>"
                +"<a href='https://cdn.example/movie.MP4?x=1&amp;v=2#t=4'>Download</a>"
                +"<a href='https://cdn.example/movie.MP4?x=1&amp;v=2'>Mirror</a>"
                +"<a href='http://cdn.example/a.mp4'>HTTP</a><a href='https://home.local/b.mp4'>Local</a>"
                +"<a href='foo.mp4?bytestart=40&amp;byteend=50'>Partial</a><source src='chunk.m4s'>"
                +"<a href='/watch?id=movie.mp4'>Player</a><meta name='twitter:player:stream' content='/direct.webm'>";
        assert CaptureSource.candidates(uri,reel).equals(Arrays.asList(uri.resolve("still.jpg"),
                URI.create("https://cdn.example/movie.MP4?x=1&v=2"),uri.resolve("/direct.webm"))):CaptureSource.candidates(uri,reel);
        StringBuilder dense=new StringBuilder();
        for(int i=0;i<60;i++)dense.append("<img src='").append(i).append(".png'>");
        for(int i=0;i<10;i++)dense.append("<a href='").append(i).append(".mp4'>Movie</a>");
        List<URI> mixed=CaptureSource.candidates(uri,dense.toString());
        assert mixed.size()==24&&mixed.get(17).equals(uri.resolve("17.png"))&&mixed.get(23).equals(uri.resolve("5.mp4")):mixed;
        assert CaptureSource.candidates(uri,"<video src='movie.mp4?range=0-17'><img srcset='/index.m3u8 2x'>").isEmpty();
        assert CaptureSource.candidates(uri,"<img src='/photo.jpg?segment=cover'><img src='/hero?range=week'>")
                .equals(Arrays.asList(uri.resolve("/photo.jpg?segment=cover"),uri.resolve("/hero?range=week")));
        assert CaptureSource.candidates(uri,"<meta property='og:video' content='/video?id=1'>")
                .equals(Collections.singletonList(uri.resolve("/video?id=1")));
        String partial=String.join("",Collections.nCopies(2048,"<a"));
        assert CaptureSource.candidates(uri,partial+"<img src='next.jpg'>").equals(Collections.singletonList(uri.resolve("next.jpg")));
        String decoys="<div title=\"<img src='fake.jpg'>\"><!-- <img src='comment.jpg'> -->"
                +"<script>let s=\"<img src='script.jpg'>\";</script>"
                +"<style>/* <img src='style.jpg'> */</style><img src='real.jpg'></div>";
        assert CaptureSource.candidates(uri,decoys).equals(Collections.singletonList(uri.resolve("real.jpg")));
        String quoted="<img alt=\"see srcset='other.jpg 2x'\" data-src='ignore.jpg' disabled src='real.jpg'>";
        assert CaptureSource.candidates(uri,quoted).equals(Collections.singletonList(uri.resolve("real.jpg")));
        String comparison="<img alt=\"A > B\" src='real.jpg'><img title='x > y' srcset='large.jpg 2x'>";
        assert CaptureSource.candidates(uri,comparison).equals(Arrays.asList(uri.resolve("real.jpg"),uri.resolve("large.jpg")));
        assert CaptureSource.candidates(uri,"<img alt=\"unfinished > <img src='ignored.jpg'>").isEmpty();
        String flood=String.join("",Collections.nCopies(300,"<img srcset='repeat.png 1x'>"))
                +"<img srcset='over-budget.jpg 2x' src='fallback.jpg'>";
        assert CaptureSource.candidates(uri,flood).equals(Arrays.asList(uri.resolve("fallback.jpg"),uri.resolve("repeat.png")));
        String responsive="<picture><source srcset='wide.jpg?w=480 480w, wide.jpg?w=960&amp;v=1 960w'>"
                +"<img src='thumb.jpg' srcset='thumb.jpg 1x, photo,a.jpg 2x, photo.jpg 1.5x'></picture>";
        List<URI> variants=CaptureSource.candidates(uri,responsive);
        assert variants.equals(Arrays.asList(uri.resolve("thumb.jpg"),uri.resolve("wide.jpg?w=480"),
                uri.resolve("wide.jpg?w=960&v=1"),uri.resolve("photo,a.jpg"),uri.resolve("photo.jpg"))):variants;
        String unsafe="<img srcset='data:image/png;base64,AAAA 1x, file:///test.jpg 2x, http://a.example/a 2x,"
                +" https://127.0.0.1/b 3x, bad.jpg 0w, bad.jpg 100w 2x, bad.jpg -1x, bad.jpg 0.0x, ok.jpg 2x'>";
        assert CaptureSource.candidates(uri,unsafe).equals(Collections.singletonList(uri.resolve("ok.jpg")));
        StringBuilder crowded=new StringBuilder("<img srcset='");
        for(int i=0;i<200;i++)crowded.append(i).append(".jpg 2x, ");
        crowded.append("'><meta property='og:image' content='priority.png'>");
        List<URI> limited=CaptureSource.candidates(uri,crowded.toString());
        assert limited.size()==24&&limited.get(0).equals(uri.resolve("priority.png"));
        StringBuilder many=new StringBuilder();
        for(int i=0;i<500;i++)many.append("<img src='/").append(i).append(".jpg'>");
        assert CaptureSource.candidates(uri,many.toString()).size()==CaptureSource.MAX_CHOICES;
        File file=Files.createTempFile("capture-test",".part").toFile();
        try{
            byte[] mixedBytes=reel.getBytes(StandardCharsets.UTF_8);
            CaptureSource.Preview reels=CaptureSource.read(uri,"text/html",mixedBytes.length,new ByteArrayInputStream(mixedBytes),file,()->false);
            assert reels.embedded&&reels.label(reels.links.get(0)).startsWith("Poster image");
            assert reels.label(reels.links.get(1)).startsWith("Video link")&&!reels.label(reels.links.get(1)).contains("?x=");
            assert reels.selected(new boolean[]{false,true,false},"").get(0).url.endsWith("movie.MP4?x=1&v=2");
            for(String mime:Arrays.asList("application/vnd.apple.mpegurl","application/dash+xml","video/mp2t")){
                try{CaptureSource.read(uri,mime,0,new ByteArrayInputStream(new byte[0]),file,()->false);
                    throw new AssertionError("Accepted stream");}
                catch(CaptureSource.Problem expected){assert expected.getMessage().contains("complete public video");}
            }
            byte[] picture=responsive.getBytes(StandardCharsets.UTF_8);
            CaptureSource.Preview sizes=CaptureSource.read(uri,"text/html",picture.length,
                    new ByteArrayInputStream(picture),file,()->false);
            assert sizes.label(variants.get(2)).equals("photos.example · page says 960w\n/docs/wide.jpg");
            assert sizes.label(variants.get(4)).contains("1.5x");
            boolean[] checked=new boolean[variants.size()];
            checked[1]=checked[3]=true;
            List<CaptureSource.Item> group=sizes.selected(checked,"Sky, Trips");
            assert group.size()==2&&group.get(0).url.equals(variants.get(1).toString());
            assert group.get(1).url.equals(variants.get(3).toString());
            for(CaptureSource.Item item:group)assert item.tags.equals("Sky, Trips")&&item.source.equals("https://photos.example/docs/album")&&
                    item.description.isEmpty()&&item.title.isEmpty();
            for(boolean[] invalid:new boolean[][]{new boolean[0],new boolean[variants.size()]})try{
                sizes.selected(invalid,"");throw new AssertionError("Empty or stale choices");
            }catch(CaptureSource.Problem expected){}
            boolean[] all=new boolean[limited.size()];Arrays.fill(all,true);
            try{new CaptureSource.Preview("text/html",limited,"","","https://photos.example/").selected(all,"");
                throw new AssertionError("Overlong group");}catch(CaptureSource.Problem expected){}
            byte[] page=("<meta property='og:title' content='My &amp; your album'>"
                    +"<meta name='description' content='Source notes'>"
                    +"<meta property='og:url' content='https://unrelated.example/'>"+html).getBytes(StandardCharsets.UTF_8);
            CaptureSource.Preview list=CaptureSource.read(uri,"text/html",page.length,new ByteArrayInputStream(page),file,()->false);
            assert list.links.equals(links);
            assert list.title.equals("My & your album")&&list.description.equals("Source notes");
            assert list.source.equals("https://photos.example/docs/album");
            assert file.length()==0;
            reject(uri,"image/svg+xml",24,file,false);
            reject(uri,"text/javascript",24,file,false);
            reject(uri,"video/mp4",CaptureSource.MAX_BYTES+1L,file,false);
            reject(uri,"video/mp4",24,file,true);
            reject(uri,"text/html",24,file,false);
            reject(uri,"image/jpeg",25,file,false);
            byte[] content=new byte[68000];new Random(10).nextBytes(content);
            List<Integer> progress=new ArrayList<>();
            try{
                CaptureSource.read(uri,"video/mp4",content.length,new ByteArrayInputStream(content),file,
                        ()->!progress.isEmpty(),progress::add);
                throw new AssertionError("Cancellation ignored");
            }catch(InterruptedIOException expected){}
            assert progress.size()==1&&progress.get(0)<content.length;
            progress.clear();
            try{
                CaptureSource.read(uri,"video/mp4",content.length,new ByteArrayInputStream(content),file,
                        ()->progress.contains(content.length),progress::add);
                throw new AssertionError("Late cancellation ignored");
            }catch(InterruptedIOException expected){}
            progress.clear();
            CaptureSource.Preview retry=CaptureSource.read(uri,"video/mp4",content.length,
                    new ByteArrayInputStream(content),file,()->false,progress::add);
            assert retry.mime.equals("video/mp4")&&retry.links.isEmpty();
            assert progress.get(progress.size()-1)==content.length&&Arrays.equals(content,Files.readAllBytes(file.toPath()));
            CaptureSource.Preview media=CaptureSource.read(uri,"image/png",-1,new ByteArrayInputStream(content),file,()->false);
            assert media.links.isEmpty()&&media.mime.equals("image/png");
            assert Arrays.equals(content,Files.readAllBytes(file.toPath()));
        }finally{Files.deleteIfExists(file.toPath());}
    }
}
