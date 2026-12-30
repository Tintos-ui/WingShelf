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
            byte[] sample=avc.clone();
            System.arraycopy("qt  ".getBytes("US-ASCII"),0,sample,8,4);
            Files.write(part.toPath(),sample);
            assert MediaFormats.matches(part,"mov");
            assert MediaFormats.matches(part,"mp4");
            assert MediaFormats.local(part,"clip.mp4","video/mp4").equals("mp4");
            Connection c=LocalLibrary.create(root,"Attachments","");
            OfflineStore off=LocalLibrary.storage(root,c.deviceId);
            byte[] page="<p>Kept as original</p>".getBytes("UTF-8");
            rejected(()->LocalLibrary.add(off,new ByteArrayInputStream(page),"note.html","text/html",null,page.length+1));
            assert off.current.count==0;
            JSONObject saved=LocalLibrary.add(off,new ByteArrayInputStream(page),"note.html","text/html",null);
            assert saved.getString("ext").equals("html");
            String id=saved.getString("id");
            assert off.current.ref(id,"media").type.equals(MediaFormats.BINARY);
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            LocalLibrary.export(root,c,out);
            Connection other=LocalLibrary.restore(root,new ByteArrayInputStream(out.toByteArray()));
            OfflineStore copy=LocalLibrary.storage(root,other.deviceId);
            assert Arrays.equals(page,Files.readAllBytes(copy.target(copy.current.ref(id,"media")).toPath()));
        } finally {
            try(java.util.stream.Stream<Path> files=Files.walk(root.toPath())){
                for(Path f:(Iterable<Path>)files.sorted(Comparator.reverseOrder())::iterator)Files.delete(f);
            }
        }
    }
}
