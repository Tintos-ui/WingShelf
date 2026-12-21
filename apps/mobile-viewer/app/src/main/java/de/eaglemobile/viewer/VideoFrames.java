package de.eaglemobile.viewer;

import android.graphics.Bitmap;
import android.media.MediaDataSource;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.webkit.WebResourceResponse;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** A real still independent of WebView's ability to decode a paused video.
 * Never writes a media file or exposes an arbitrary URL. Online retrieval uses
 * only the paired server, authenticated/range-bounded reads, no redirects.
 * Cache is small, private to this process, and scoped to the authorized source.
 */
final class VideoFrames {
    private static final int SIDE=640, MAX_FRAME=512*1024;
    private static final int CACHE_BYTES=8*1024*1024;
    private final Semaphore decoder=new Semaphore(1);
    private final LinkedHashMap<String,byte[]> cache=new LinkedHashMap<>(16,.75f,true);
    private int cachedBytes=0;
    synchronized void clear(){cache.clear();cachedBytes=0;}
    private synchronized byte[] cached(String key){return key==null?null:cache.get(key);}
    private synchronized void put(String key,byte[] jpg){
        if(key==null||jpg.length>MAX_FRAME)return;
        byte[] old=cache.put(key,jpg);cachedBytes+=jpg.length-(old==null?0:old.length);
        while(cachedBytes>CACHE_BYTES){Iterator<Map.Entry<String,byte[]>> it=cache.entrySet().iterator();cachedBytes-=it.next().getValue().length;it.remove();}
    }
    WebResourceResponse serve(Connection bound,OfflineStore store,OfflineStore.Snapshot snapshot,String id,boolean local,BooleanSupplier active){
        if(!active.getAsBoolean()||!OfflineStore.id(id))return OfflineResources.error(403,"Blocked");
        try{if(!decoder.tryAcquire(3,TimeUnit.SECONDS))return OfflineResources.error(503,"Preview busy");}catch(InterruptedException e){Thread.currentThread().interrupt();return OfflineResources.error(503,"Preview cancelled");}
        MediaMetadataRetriever retriever=null;VideoRangeSource remote=null;Bitmap frame=null;
        try{
            String key;File file=null;
            if(local){
                OfflineStore.Ref ref=snapshot==null?null:snapshot.ref(id,"media");
                if(store==null||ref==null||!ref.type.startsWith("video/")||!store.complete(ref))return OfflineResources.error(404,"Video unavailable");
                key=bound.deviceId+"/offline/"+ref.name;file=store.target(ref);
            }else{
                // HEAD still performs the server's current pairing/library/locked-folder
                // checks. No stale cache entry can bypass access revocation.
                remote=new VideoRangeSource(bound,id,active);
                key=remote.etag==null?null:bound.deviceId+"/live/"+id+"/"+remote.etag;
            }
            byte[] jpg=cached(key);
            if(jpg==null){
                retriever=new MediaMetadataRetriever();
                if(file!=null)retriever.setDataSource(file.getAbsolutePath());else {
                    final VideoRangeSource source=remote;
                    retriever.setDataSource(new MediaDataSource(){
                        @Override public int readAt(long pos,byte[] buffer,int offset,int size)throws IOException{return source.readAt(pos,buffer,offset,size);}
                        @Override public long getSize(){return source.getSize();}
                        @Override public void close(){source.close();}
                    });
                }
                int width=number(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
                int height=number(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
                if(width<=0||height<=0)return OfflineResources.error(415,"Video preview unsupported");
                int rotation=number(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
                if(rotation==90||rotation==270){int t=width;width=height;height=t;}
                int duration=number(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
                long timeUs=Math.min(250,Math.max(0,duration/3))*1000L;
                double ratio=Math.min(1.0,(double)SIDE/Math.max(width,height));
                int w=Math.max(1,(int)Math.round(width*ratio)),h=Math.max(1,(int)Math.round(height*ratio));
                if(Build.VERSION.SDK_INT>=27){
                    frame=retriever.getScaledFrameAtTime(timeUs,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,w,h);
                    if(frame==null)frame=retriever.getScaledFrameAtTime(-1,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,w,h);
                }else if((long)width*height<=16_000_000L){
                    frame=retriever.getFrameAtTime(timeUs,MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                    if(frame!=null&&(frame.getWidth()>SIDE||frame.getHeight()>SIDE)){
                        Bitmap scaled=Bitmap.createScaledBitmap(frame,w,h,true);if(scaled!=frame){frame.recycle();frame=scaled;}
                    }
                }
                if(frame==null)return OfflineResources.error(415,"Video preview unsupported");
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                if(!frame.compress(Bitmap.CompressFormat.JPEG,82,out)||out.size()>MAX_FRAME)return OfflineResources.error(415,"Preview unavailable");
                jpg=out.toByteArray();if(active.getAsBoolean())put(key,jpg);
            }
            if(!active.getAsBoolean())return OfflineResources.error(403,"Blocked");
            Map<String,String> headers=OfflineResources.headers();headers.put("Content-Length",Integer.toString(jpg.length));
            return new WebResourceResponse("image/jpeg",null,200,"OK",headers,new ByteArrayInputStream(jpg));
        }catch(Exception e){return OfflineResources.error(404,"Video preview unavailable");}
        finally{
            if(frame!=null)frame.recycle();
            if(retriever!=null)try{retriever.release();}catch(Exception ignored){}
            if(remote!=null)remote.close();
            decoder.release();
        }
    }
    private static int number(String value){try{return Integer.parseInt(value);}catch(Exception e){return 0;}}

}
