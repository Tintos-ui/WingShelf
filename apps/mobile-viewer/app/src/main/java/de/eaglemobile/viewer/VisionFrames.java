package de.eaglemobile.viewer;

import android.graphics.*;
import android.media.MediaMetadataRetriever;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;

/** Generated in memory. Preview and transport reference the exact same JPEGs. */
final class VisionFrames {
    final String id;
    final JSONObject original;
    final List<byte[]> frames=new ArrayList<>();
    final List<String> labels=new ArrayList<>();
    JSONObject proposal;

    VisionFrames(String id,JSONObject row){this.id=id;original=row;}
    static List<VisionFrames> prepare(OfflineStore store,OfflineStore.Snapshot snap,List<String> selection)throws Exception{
        VisionLink.require(snap.localLibrary&&store.current==snap&&selection.size()<=4&&
                new HashSet<>(selection).size()==selection.size());
        List<VisionFrames> out=new ArrayList<>();
        if(selection.isEmpty())return out;
        Map<String,JSONObject> rows=LocalTrashStore.rows(LocalLibrary.document(store));
        for(String id:selection){
            OfflineStore.Ref ref=snap.ref(id,"media");
            VisionLink.require(rows.containsKey(id)&&ref!=null&&!snap.restored.contains(id)
                    &&store.complete(ref)&&store.current==snap&&!Thread.currentThread().isInterrupted());
            File file=store.target(ref);
            VisionLink.require(Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS));
            VisionFrames sample=new VisionFrames(id,rows.get(id));
            switch(ref.type){
                case "image/jpeg": case "image/png":
                    VisionLink.require(ref.size<=64L*1024*1024);
                    sample.add(ImageSearch.encode(file),"Still");break;
                case "image/gif":
                    VisionLink.require(ref.size<=GifFrames.BYTES);
                    GifFrames gif=new GifFrames(Files.readAllBytes(file.toPath()));
                    int n=gif.frames.size();
                    VisionLink.require(n>=1&&n<=240);
                    for(int i:new LinkedHashSet<>(Arrays.asList(0,n/2,n-1)))
                        sample.add(ImageSearch.composite(gif,i,()->Thread.currentThread().isInterrupted()),"Frame "+(i+1));
                    break;
                case "video/mp4":case "video/webm":case "video/quicktime":
                    VisionLink.require(ref.size<=512L*1024*1024);
                    sample.video(file);break;
                default:throw new IOException();
            }
            VisionLink.require(store.current==snap&&store.complete(ref));
            out.add(sample);
        }
        return out;
    }
    private void video(File file)throws Exception{
        MediaMetadataRetriever retriever=new MediaMetadataRetriever();
        try{
            retriever.setDataSource(file.getPath());
            long duration=Long.parseLong(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            int w=Integer.parseInt(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            int h=Integer.parseInt(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            VisionLink.require(duration>=100&&duration<=7200000&&w>0&&h>0&&(long)w*h<=9000000);
            for(int at:new int[]{10,50,90}){
                VisionLink.require(!Thread.currentThread().isInterrupted());
                long time=duration*at/100;
                Bitmap b=retriever.getScaledFrameAtTime(time*1000,MediaMetadataRetriever.OPTION_CLOSEST,512,512);
                add(b,"~"+time+" ms");
            }
        }finally{retriever.release();}
    }
    private void add(byte[] jpeg,String label)throws IOException{
        add(BitmapFactory.decodeByteArray(jpeg,0,jpeg.length),label);
    }
    private void add(Bitmap bitmap,String label)throws IOException{
        VisionLink.require(bitmap!=null);
        Bitmap scaled=bitmap;
        try{
            int w=bitmap.getWidth(),h=bitmap.getHeight(),edge=Math.max(w,h);
            if(edge>512)scaled=Bitmap.createScaledBitmap(bitmap,Math.max(1,w*512/edge),Math.max(1,h*512/edge),true);
            ByteArrayOutputStream stream=new ByteArrayOutputStream();
            VisionLink.require(scaled.compress(Bitmap.CompressFormat.JPEG,82,stream)&&stream.size()<=240000);
            frames.add(stream.toByteArray());labels.add(label);
        }finally{if(scaled!=bitmap)scaled.recycle();bitmap.recycle();}
    }
}
