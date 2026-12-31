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
        StringBuilder many=new StringBuilder();
        for(int i=0;i<500;i++)many.append("<img src='/").append(i).append(".jpg'>");
        assert CaptureSource.candidates(uri,many.toString()).size()==CaptureSource.MAX_CHOICES;
        File file=Files.createTempFile("capture-test",".part").toFile();
        try{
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
