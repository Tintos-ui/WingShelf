package de.eaglemobile.viewer;

import java.io.*;
import java.util.*;
import java.nio.file.*;
import org.json.*;

public final class MediaFormatsTest {
    private interface Step { void run() throws Exception; }
    private static void rejected(Step op) throws Exception {
        try { op.run(); throw new AssertionError("Unexpectedly accepted a broken file"); }
        catch (IOException expected) { }
    }
    public static void main(String[] args) throws Exception {
        File root=Files.createTempDirectory("media-formats").toFile();
        try {
            File fixtures=new File("apps/mobile-viewer/app/src/main/assets/diagnostics");
            File mp4=new File(fixtures,"avc.mp4");
            for (String file:Arrays.asList("avc.mp4","hevc.mp4","av1.mkv","vp9.webm","pulse.gif")) {
                File sample=new File(fixtures,file);
                String ext=file.substring(file.lastIndexOf('.')+1);
                assert MediaFormats.matches(sample,ext):file;
                assert ext.equals(MediaFormats.local(sample,file,MediaFormats.mime(ext)));
                assert MediaFormats.accepts(MediaFormats.mime(ext));
            }
            assert MediaFormats.local(mp4,"clip.m4v","video/x-m4v").equals("m4v");
            assert MediaFormats.local(mp4,"clip.mov","video/quicktime").equals("mov");
            assert MediaFormats.matches(mp4,"mov");
            byte[] avc=Files.readAllBytes(mp4.toPath());
            File part=new File(root,"part");
            for(int n:new int[]{4,16,4096,avc.length-1}) {
                Files.write(part.toPath(),Arrays.copyOf(avc,n));
                rejected(()->MediaFormats.local(part,"clip.mp4","video/mp4"));
            }
            rejected(()->MediaFormats.local(mp4,"photo.png","image/png"));
            rejected(()->MediaFormats.mime("../zip"));
            for(String file:Arrays.asList("av1.mkv","vp9.webm")){
                byte[] bytes=Files.readAllBytes(new File(fixtures,file).toPath());
                for(int n:new int[]{48,bytes.length/2,bytes.length-1}){
                    Files.write(part.toPath(),Arrays.copyOf(bytes,n));
                    rejected(()->MediaFormats.local(part,file,"application/octet-stream"));
                }
            }
            // Declared cluster fits but the second block runs beyond it.
            byte[] torn={0x1a,0x45,(byte)0xdf,(byte)0xa3,(byte)0x87,0x42,(byte)0x82,(byte)0x84,119,101,98,109,
                0x18,0x53,(byte)0x80,0x67,(byte)0xff,
                0x16,0x54,(byte)0xae,0x6b,(byte)0x82,(byte)0xae,(byte)0x80,
                0x1f,0x43,(byte)0xb6,0x75,(byte)0x8a,(byte)0xa3,(byte)0x85,(byte)0x81,0,0,0,1,
                (byte)0xa3,(byte)0x85,1};
            Files.write(part.toPath(),torn);
            rejected(()->MediaFormats.local(part,"short.webm","video/webm"));
            byte[] sample=avc.clone();
            System.arraycopy("qt  ".getBytes("US-ASCII"),0,sample,8,4);
            Files.write(part.toPath(),sample);
            assert MediaFormats.matches(part,"mov");
            assert MediaFormats.matches(part,"mp4");
            assert MediaFormats.local(part,"clip.mp4","video/mp4").equals("mp4");
            Connection c=LocalLibrary.create(root,"Attachments","");
            OfflineStore off=LocalLibrary.storage(root,c.deviceId);
            Map<String,byte[]> originals=new HashMap<>();
            for(String file:Arrays.asList("av1.mkv","vp9.webm")){
                byte[] bytes=Files.readAllBytes(new File(fixtures,file).toPath());
                String mime=file.endsWith("mkv")?"video/mkv":"video/webm";
                java.net.URI uri=java.net.URI.create("https://media.example/"+file);
                CaptureSource.Preview preview=CaptureSource.read(uri,mime,-1,new ByteArrayInputStream(bytes),part,()->false);
                byte[] changed=bytes.clone();changed[changed.length-1]^=1;
                int count=off.current.count;
                rejected(()->LocalLibrary.add(off,new ByteArrayInputStream(changed),file,mime,null,bytes.length,preview.digest));
                rejected(()->LocalLibrary.add(off,new ByteArrayInputStream(bytes,0,bytes.length/2),file,mime,null));
                rejected(()->LocalLibrary.add(off,new ByteArrayInputStream(bytes,0,bytes.length/2),"download","application/octet-stream",null));
                assert off.current.count==count&&!new File(off.root,"incoming").exists();
                String key=LocalLibrary.add(off,new ByteArrayInputStream(bytes),file,mime,null,bytes.length,preview.digest).getString("id");
                originals.put(key,bytes);
            }
            byte[] page="<p>Kept as original</p>".getBytes("UTF-8");
            rejected(()->LocalLibrary.add(off,new ByteArrayInputStream(page),"note.html","text/html",null,page.length+1));
            assert off.current.count==originals.size();
            JSONObject saved=LocalLibrary.add(off,new ByteArrayInputStream(page),"note.html","text/html",null);
            assert saved.getString("ext").equals("html");
            String id=saved.getString("id");
            assert off.current.ref(id,"media").type.equals(MediaFormats.BINARY);
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            LocalLibrary.export(root,c,out);
            Connection other=LocalLibrary.restore(root,new ByteArrayInputStream(out.toByteArray()));
            OfflineStore copy=LocalLibrary.storage(root,other.deviceId);
            for(String key:originals.keySet())
                assert Arrays.equals(originals.get(key),Files.readAllBytes(copy.target(copy.current.ref(key,"media")).toPath()));
            assert Arrays.equals(page,Files.readAllBytes(copy.target(copy.current.ref(id,"media")).toPath()));
        } finally {
            try(java.util.stream.Stream<Path> files=Files.walk(root.toPath())){
                for(Path f:(Iterable<Path>)files.sorted(Comparator.reverseOrder())::iterator)Files.delete(f);
            }
        }
    }
}
