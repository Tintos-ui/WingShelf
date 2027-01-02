package de.eaglemobile.viewer;

import android.content.Context;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import lab.resolver.Resolver;
import org.json.*;
import static de.eaglemobile.viewer.PublicFixture.*;

/** Single-worker transaction. cancel() may also run from the UI thread. */
final class ReviewedImport implements AutoCloseable {
    private final PublicFixture network=new PublicFixture();
    private final Resolver.Token metadata=new Resolver.Token();
    private final Context context;
    private final OfflineStore library;
    private final OfflineStore.Snapshot snapshot;
    private final File scratch;
    private byte[] manifest;
    private String choice,source;
    private boolean direct;
    private File preview;
    private CaptureSource.Preview ready;
    private boolean consumed;

    ReviewedImport(Context context, OfflineStore library, File scratch){
        this.context=context;
        this.library=library;
        this.snapshot=library.current;
        this.scratch=scratch;
    }
    int requests(){return network.count();}
    int bytes(){return network.bytes();}
    private void active()throws IOException{
        network.poll();
        check(!consumed&&library.current==snapshot&&snapshot.localLibrary);
    }
    String review(String selected,boolean userSelected)throws Exception{
        active();
        check(userSelected&&source==null&&requests()==0);
        if(!PAGE.equals(selected)){
            choice=network.select(context,selected,true,metadata);
            active();
            direct=true;
            source=selected;
            return choice;
        }
        source=selected;
        String html=new String(network.get(selected),StandardCharsets.UTF_8);
        CaptureSource.Preview page=CaptureSource.videoPage(URI.create(selected),html);
        check(page.links.equals(Collections.singletonList(URI.create(Resolver.DASH))));
        manifest=network.get(page.links.get(0).toASCIIString());
        DashVod nativePlan=DashVod.parse(page.links.get(0),new String(manifest,StandardCharsets.UTF_8));
        check(nativePlan.ms==8000&&nativePlan.video.size()==3&&nativePlan.audio.size()==3);
        JSONObject result=Resolver.reviewResponse(context,Resolver.DASH,true,metadata,manifest);
        JSONObject item=result.getJSONArray("choices").getJSONObject(0);
        check(result.getLong("durationMs")==nativePlan.ms&&"required".equals(item.getString("audio")));
        active();
        choice=item.getString("id");
        return choice;
    }
    String preview(String accepted)throws Exception{
        active();
        check(choice!=null&&choice.equals(accepted)&&preview==null);
        if(!direct)network.confirm();
        preview=File.createTempFile("review-", ".mp4",scratch);
        try{
            if(direct){
                byte[] clip=network.preview(accepted);
                ready=CaptureSource.read(URI.create(accepted),"video/mp4",clip.length,
                        new ByteArrayInputStream(clip),preview,network::stopped);
                active();
                WebVideo.verify(preview,network::stopped);
                String details=WebVideo.details(preview,0,false);
                check(ready.digest.equals(ImportQueue.digest(preview,new SyncClient.Cancel())));
                return details;
            }
            ready=WebVideo.stage(URI.create(Resolver.DASH),preview,network::stopped,n->{},
                (uri,out,max,stop,progress)->{
                    network.poll();
                    byte[] b=Resolver.DASH.equals(uri.toASCIIString())?manifest:network.get(uri.toASCIIString());
                    check(b.length<=max);
                    out.write(b);progress.accept(b.length);return b.length;
                },null,()->{});
            active();
            check(requests()==8&&bytes()==66390&&"video/mp4".equals(ready.mime));
            WebVideo.verify(preview,network::stopped);
            String details=WebVideo.details(preview,8000,true);
            check(ready.digest.equals(ImportQueue.digest(preview,new SyncClient.Cancel())));
            return details;
        }catch(Exception failure){close();throw failure;}
    }
    String digest(){return ready==null?null:ready.digest;}
    JSONObject save(boolean explicit)throws Exception{
        active();
        check(explicit&&ready!=null);
        String name=direct?choice.substring(choice.lastIndexOf('/')+1,choice.length()-4):"Countdown";
        JSONObject data=new JSONObject().put("name",name).put("url",source)
            .put("tags",new JSONArray()).put("annotation","");
        synchronized(library){
            active();
            consumed=true;
            try(InputStream in=new FileInputStream(preview)){
                return LocalLibrary.add(library,in,name+".mp4","video/mp4",data,
                        preview.length(),ready.digest,network::stopped);
            }finally{close();}
        }
    }
    void cancel(){metadata.cancel();network.close();}
    @Override public void close()throws IOException{
        cancel();
        if(preview!=null)Files.deleteIfExists(preview.toPath());
    }
}
