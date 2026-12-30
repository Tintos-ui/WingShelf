package de.eaglemobile.viewer;

import android.app.*;
import android.content.*;
import android.media.*;
import android.net.Uri;
import android.webkit.MimeTypeMap;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.*;

/** Inspects only a selected local library. A scan is read-only and cancellable. */
final class MediaHealth extends MediaSheet {
    private final MainActivity a;
    private final SyncClient.Cancel cancel=new SyncClient.Cancel();
    private final String selected;
    private JSONObject row;
    private OfflineStore.Ref original;
    private boolean repaired;

    MediaHealth(MainActivity a,String selected) {
        super(a,a.activeStorage(),true,a.deviceExecutor(),a::refreshDeviceGallery,
            selected==null?"Media health":"Original file");
        this.a=a;this.selected=selected;
        if(selected==null){
            message.setText("Check file sizes, file signatures and video containers in this library. A full check also compares the saved SHA-256 digests. Nothing leaves the phone.");
            button("Quick check",()->scan(false));
            button("Verify all bytes",()->scan(true));
        }else inspect();
    }
    @Override void release(){cancel.cancel();if(repaired&&!a.isDestroyed())saved.run();}
    private String check(JSONObject item,OfflineStore.Ref ref,boolean deep)throws Exception{
        if(ref==null||!store.complete(ref))return "Missing or incomplete file";
        File source=store.target(ref);
        if(deep&&!ImportQueue.digest(source,cancel).equals(item.optString("sha256")))return "Original bytes changed";
        if(!MediaFormats.BINARY.equals(ref.type)){
            try{
                if(!MediaFormats.matches(source,item.getString("ext")))return "Format mismatch";
            }catch(IOException invalid){return "Unrecognized or incomplete container";}
        }
        return "";
    }
    private void scan(boolean deep){
        working(true,false);message.setText("Checking originals…");
        while(body.getChildCount()>3)body.removeViewAt(3);
        io.execute(()->{
            try{
                requireActive();
                JSONArray items=LocalLibrary.document(store).getJSONArray("items");
                List<String[]> issues=new ArrayList<>();
                int attachments=0;
                for(int i=0;i<items.length();i++){
                    cancel.check();
                    JSONObject item=items.getJSONObject(i);
                    String id=item.getString("id");
                    OfflineStore.Ref ref=store.current.ref(id,"media");
                    if(ref!=null&&MediaFormats.BINARY.equals(ref.type))attachments++;
                    if(i%10==0){final int n=i+1;ui(()->message.setText("Checking "+n+" of "+items.length()));}
                    String problem=check(item,ref,deep);
                    if(!problem.isEmpty())issues.add(new String[]{id,item.optString("name"),problem});
                }
                final int files=attachments;
                ui(()->{
                    working(false,false);
                    message.setText(items.length()+" checked  ·  "+issues.size()+" need review\n"+files+
                        " stored without a built-in viewer. "+(deep?"Original digests compared. ":"")+
                        "A file check cannot guarantee playback of every track.");
                    page(issues,0);
                });
            }catch(Exception e){failure("Could not check the current library.");}
        });
    }
    private void page(List<String[]> items,int start){
        while(body.getChildCount()>3)body.removeViewAt(3);
        for(int i=start;i<Math.min(start+20,items.size());i++){
            String[] entry=items.get(i);
            button(entry[1]+" · "+entry[2],()->{dialog.dismiss();new MediaHealth(a,entry[0]);});
        }
        if(start>0)button("Previous",()->page(items,start-20));
        if(start+20<items.size())button("Next",()->page(items,start+20));
    }
    private void failure(String reason){ui(()->{working(false,false);message.setText(reason);});}
    private String tracks(File source){
        MediaExtractor extractor=new MediaExtractor();
        try{
            extractor.setDataSource(source.getPath());
            List<String> info=new ArrayList<>();
            for(int i=0;i<Math.min(extractor.getTrackCount(),8);i++){
                MediaFormat track=extractor.getTrackFormat(i);
                String mime=track.getString(MediaFormat.KEY_MIME);
                if(mime!=null&&(mime.startsWith("audio/")||mime.startsWith("video/"))){
                    String decoder=new MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(track);
                    info.add(mime+" · "+(decoder==null?"No matching system decoder reported":decoder));
                }
            }
            return info.isEmpty()?"No audio or video tracks reported.":String.join("\n",info);
        }catch(Exception e){return "Android could not inspect the tracks. Try playback or Open with.";}
        finally{extractor.release();}
    }
    private void inspect(){
        working(true,false);message.setText("Checking the original…");
        io.execute(()->{
            try{
                requireActive();row=store.row(selected);
                original=store.current.ref(selected,"media");
                String issue=check(row,original,false);
                String tracks=original!=null&&original.type.startsWith("video/")&&issue.isEmpty()?tracks(store.target(original)):"";
                ui(()->{
                    working(false,false);
                    message.setText(name()+"  ·  "+OfflineStore.human(row.optLong("size"))+"\n"+
                        (issue.isEmpty()?"File size and format checked.":issue)+"\n"+tracks);
                    if(original!=null&&store.complete(original)){
                        button("Verify original bytes",this::verify);
                        button("Open with…",this::open);
                        button("Export original",()->{dialog.dismiss();a.deviceLibrariesForExport().exportOriginal(selected,name(),type());});
                    }
                    if(row.has("eagleSource"))button("Download again from Eagle",this::confirmRepair);
                });
            }catch(Exception e){failure("This original is unavailable.");}
        });
    }
    private String name(){return row.optString("name","Original").replaceAll("[^\\p{L}\\p{N} _.-]","_")+"."+row.optString("ext","bin");}
    private String type(){
        if(!MediaFormats.BINARY.equals(original.type))return original.type;
        String t=MimeTypeMap.getSingleton().getMimeTypeFromExtension(row.optString("ext"));
        return t==null?MediaFormats.BINARY:t;
    }
    private void verify(){
        working(true,false);message.setText("Comparing original bytes…");
        io.execute(()->{
            try{
                requireActive();String result=check(row,original,true);
                ui(()->{working(false,false);message.setText(result.isEmpty()?"Original bytes match the saved copy.":result);});
            }catch(Exception e){failure("Could not read the file.");}
        });
    }
    private void open(){
        try{
            Uri uri=OriginalProvider.issue(a,store.target(original),name(),type());
            Intent intent=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,type()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            a.startActivity(Intent.createChooser(intent,"Open original with"));
        }catch(Exception failure){message.setText("No compatible app found. You can still export the original.");}
    }
    private void confirmRepair(){
        new AlertDialog.Builder(a).setTitle("Download this original again?")
            .setMessage("Open the matching library in Eagle. WingShelf will replace only the local file if the new copy matches the original saved digest. Your tags and edits stay unchanged.")
            .setNegativeButton("Cancel",null).setPositiveButton("Download",(d,w)->{
                working(true,true);message.setText("Verifying the source…");
                io.execute(()->{
                    try{
                        requireActive();
                        if(!a.onLan())throw new IOException("Connect to your PC’s local network first.");
                        for(Connection peer:new Connection.Store(a).list()){
                            if(peer.disconnected||peer.local()||!LibraryUpgrade.copyId(peer).equals(row.optString("eagleSource")))continue;
                            peer.check();
                            EagleImport.repair(store,peer,selected,new SyncClient.WebTransport(peer),cancel,
                                text->ui(()->message.setText(text)));
                            ui(()->{working(false,false);repaired=true;message.setText("Verified copy restored. Close to reload.");});
                            return;
                        }
                        failure("Reconnect the original Eagle library first.");
                    }catch(Exception e){failure("Could not verify a matching replacement. Check the original Eagle source. Local data was kept.");}
                });
            }).show();
    }
}
