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
        return prepare(store,snap,selection,null);
    }
    static List<VisionFrames> prepare(OfflineStore store,OfflineStore.Snapshot snap,List<String> selection,List<String> skipped)throws Exception{
        VisionLink.require(snap.localLibrary&&store.current==snap&&selection.size()<=4&&
                new HashSet<>(selection).size()==selection.size());
        List<VisionFrames> out=new ArrayList<>();
        if(selection.isEmpty())return out;
        Map<String,JSONObject> rows=LocalTrashStore.rows(LocalLibrary.document(store));
        for(String id:selection){
            OfflineStore.Ref ref=snap.ref(id,"media");
            VisionLink.require(rows.containsKey(id)&&ref!=null&&!snap.restored.contains(id)
                    &&store.current==snap&&!Thread.currentThread().isInterrupted());
            VisionFrames sample=new VisionFrames(id,rows.get(id));
            try{
                File file=store.target(ref);
                if(!Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS)||!store.complete(ref))
                    throw new Unsupported("Original unavailable or incomplete.");
                sample.decode(file);
                VisionLink.require(!sample.frames.isEmpty()&&store.complete(ref));
                out.add(sample);
            }catch(Exception problem){
                if(skipped==null||Thread.currentThread().isInterrupted()||problem instanceof InterruptedException)throw problem;
                skipped.add(sample.original.optString("name")+" · "+(problem instanceof Unsupported?
                        problem.getMessage():"Cannot decode this file. Check its format or file integrity."));
            }
            VisionLink.require(store.current==snap&&!Thread.currentThread().isInterrupted());
        }
        return out;
    }
    private static final class Unsupported extends IOException{
        Unsupported(String reason){super(reason);}
    }
    void decode(File file)throws Exception{
        BitmapFactory.Options probe=new BitmapFactory.Options();
        probe.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(file.getPath(),probe);
        if(probe.outWidth<1||probe.outHeight<1){video(file);return;}
        if("image/gif".equals(probe.outMimeType)){
            if(file.length()>GifFrames.BYTES)throw new Unsupported("Animation exceeds the 8 MiB preview buffer.");
            GifFrames gif=new GifFrames(Files.readAllBytes(file.toPath()));
            int n=gif.frames.size();
            for(int i:new LinkedHashSet<>(Arrays.asList(0,n/2,n-1)))
                add(ImageSearch.composite(gif,i,()->Thread.currentThread().isInterrupted()),"Frame "+(i+1));
        }else if(!"image/webp".equals(probe.outMimeType)||!VisionWebp.animation(file,this)){
            if(file.length()>64L*1024*1024)throw new Unsupported("Image exceeds the 64 MiB preview budget.");
            add(ImageSearch.encode(file),"Still");
        }
    }
    private void video(File file)throws Exception{
        android.media.MediaExtractor tracks=new android.media.MediaExtractor();
        MediaMetadataRetriever retriever=new MediaMetadataRetriever();
        try{
            tracks.setDataSource(file.getPath());
            int index=-1;
            for(int i=0;i<tracks.getTrackCount();i++){
                String type=tracks.getTrackFormat(i).getString(android.media.MediaFormat.KEY_MIME);
                if(type!=null&&type.startsWith("video/")){index=i;break;}
            }
            if(index<0)throw new Unsupported("No video track. Audio alone cannot be analyzed.");
            if(tracks.getDrmInitData()!=null)throw new Unsupported("Protected video cannot be analyzed.");
            tracks.selectTrack(index);
            retriever.setDataSource(file.getPath());
            long duration=Long.parseLong(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            int w=Integer.parseInt(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            int h=Integer.parseInt(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            if(duration<1||duration>Integer.MAX_VALUE||w<1||h<1||(long)w*h>9000000)
                throw new Unsupported("Video dimensions or duration exceed decoder limits.");
            Set<Long> seen=new HashSet<>();
            for(int at:new int[]{10,50,90}){
                VisionLink.require(!Thread.currentThread().isInterrupted());
                long aim=duration*at*10;
                tracks.seekTo(aim,android.media.MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                long pts=tracks.getSampleTime();
                for(int n=0;n<512&&pts>=0&&pts<aim;n++){
                    VisionLink.require(!Thread.currentThread().isInterrupted());
                    if(!tracks.advance())break;
                    pts=tracks.getSampleTime();
                }
                if(pts<0||pts+250000<aim)throw new Unsupported("Cannot locate a frame near the selected time.");
                if(!seen.add(pts))continue;
                Bitmap b=retriever.getScaledFrameAtTime(pts,MediaMetadataRetriever.OPTION_CLOSEST,512,512);
                if(b==null)throw new Unsupported("No decodable picture for this video codec.");
                add(b,"~"+(pts/1000)+" ms");
            }
        }finally{try{tracks.release();}finally{retriever.release();}}
    }
    private void add(byte[] jpeg,String label)throws IOException{
        add(BitmapFactory.decodeByteArray(jpeg,0,jpeg.length),label);
    }
    void add(Bitmap bitmap,String label)throws IOException{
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
