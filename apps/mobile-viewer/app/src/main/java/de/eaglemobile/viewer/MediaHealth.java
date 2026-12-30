package de.eaglemobile.viewer;

import android.app.*;
import android.content.*;
import android.media.*;
import android.net.Uri;
import android.webkit.MimeTypeMap;
import android.widget.*;
import java.io.*;
import java.lang.ref.WeakReference;
import java.util.*;
import org.json.*;

/** Inspects only a selected local library. A scan is read-only and cancellable. */
final class MediaHealth extends MediaSheet {
    private static final int PICK_ORIGINAL=4628;
    private static final WeakHashMap<Activity,WeakReference<MediaHealth>> pickers=new WeakHashMap<>();
    private final MainActivity a;
    private final SyncClient.Cancel cancel=new SyncClient.Cancel();
    private final String selected;
    private JSONObject row;
    private OfflineStore.Ref original;
    private OfflineStore.Snapshot inspected;
    private boolean repaired,exportRequested,damaged;
    private static final String CHANGED="Original bytes changed";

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
    @Override void release(){
        pickers.remove(a);
        cancel.cancel();
        if(a.isDestroyed()||a.isFinishing())return;
        if(repaired)saved.run();
        // Wait for the sheet to release the library before opening the export picker.
        else if(exportRequested&&a.activeStorage()==store&&store.current==inspected)
            a.deviceLibrariesForExport().exportOriginal(selected,name(),type());
    }
    private String check(JSONObject item,OfflineStore.Ref ref,boolean deep)throws Exception{
        if(ref==null||!store.complete(ref))return "Missing or incomplete file";
        File source=store.target(ref);
        if(deep&&!ImportQueue.digest(source,cancel).equals(item.optString("sha256")))return CHANGED;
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
                requireActive();
                synchronized(store){
                    inspected=store.current;
                    row=store.row(selected);
                    original=inspected.ref(selected,"media");
                }
                String issue=check(row,original,false);
                String tracks=original!=null&&original.type.startsWith("video/")&&issue.isEmpty()?tracks(store.target(original)):"";
                ui(()->{
                    working(false,false);
                    message.setText(name()+"  ·  "+OfflineStore.human(row.optLong("size"))+"\n"+
                        (issue.isEmpty()?"File size and format checked.":issue)+"\n"+tracks);
                    if(original!=null&&store.complete(original)){
                        button("Verify original bytes",this::verify);
                        button("Open with…",this::open);
                        button("Export original",()->{exportRequested=true;dialog.dismiss();});
                    }else if(original!=null){
                        offerRestore();
                    }
                    if(row.has("eagleSource"))button("Download again from Eagle",this::confirmRepair);
                    JSONObject archived=row.optJSONObject("archivedText");
                    if(archived!=null&&archived.length()>0)button("View archived text",()->showArchived(archived));
                });
            }catch(Exception e){failure("This original is unavailable.");}
        });
    }
    private void showArchived(JSONObject archived){
        StringBuilder text=new StringBuilder("These original values were outside the editable limits when the backup was created.");
        if(archived.has("name"))text.append("\n\nOriginal name\n").append(archived.optString("name"));
        if(archived.has("url"))text.append("\n\nOriginal source\n").append(archived.optString("url"));
        if(archived.has("annotation"))text.append("\n\nOriginal note\n").append(archived.optString("annotation"));
        AlertDialog view=new AlertDialog.Builder(a).setTitle("Archived text").setMessage(text.toString())
            .setPositiveButton("Close",null).show();
        TextView message=view.findViewById(android.R.id.message);
        if(message!=null){message.setLinksClickable(false);message.setTextIsSelectable(true);}
    }
    private void offerRestore(){
        label("Choose an exact copy of the original file. Size and SHA-256 must match. Your edits stay unchanged.");
        button("Restore from Files…",this::pickOriginal);
    }
    private void pickOriginal(){
        Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try{
            working(true,false);
            pickers.put(a,new WeakReference<>(this));
            a.startActivityForResult(pick,PICK_ORIGINAL);
        }catch(Exception e){
            pickers.remove(a);failure("No file picker is available.");
        }
    }
    static boolean result(Activity owner,int code,int result,Intent data){
        if(code!=PICK_ORIGINAL)return false;
        // Never resume a file selection in a different Activity or another library.
        WeakReference<MediaHealth> ref=pickers.remove(owner);
        MediaHealth sheet=ref==null?null:ref.get();
        if(sheet==null||sheet.closed||!sheet.dialog.isShowing()||sheet.store!=sheet.a.activeStorage()){
            Toast.makeText(owner,"Restore interrupted. Select the original again.",Toast.LENGTH_LONG).show();
        }else if(result!=Activity.RESULT_OK){
            sheet.working(false,false);
        }else if(data==null||data.getData()==null||!"content".equals(data.getData().getScheme())
                ||(data.getClipData()!=null&&data.getClipData().getItemCount()>1)){
            sheet.failure("Choose one file from Files.");
        }else sheet.restore(data.getData());
        return true;
    }
    private void restore(Uri uri){
        working(true,true);message.setText("Checking the selected file…");
        io.execute(()->{
            try{
                java.util.concurrent.Callable<InputStream> input=()->a.getContentResolver().openInputStream(uri);
                if(damaged)store.restoreDamaged(inspected,selected,input,this::requireActive);
                else store.restoreMissing(inspected,selected,input,this::requireActive);
                ui(this::restored);
            }catch(Exception e){failure("Could not verify an exact copy. Check the original file and free space, then try again.");}
        });
    }
    private void restored(){
        repaired=true;
        working(false,false);
        while(body.getChildCount()>1)body.removeViewAt(1);
        message.setText("Verified copy restored. Close to reload.");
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
                ui(()->{
                    working(false,false);
                    message.setText(result.isEmpty()?"Original bytes match the saved copy.":result);
                    if(!damaged&&CHANGED.equals(result)){
                        damaged=true;
                        offerRestore();
                    }
                });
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
                            ui(this::restored);
                            return;
                        }
                        failure("The original Eagle connection is unavailable. For a missing file, choose an exact copy from Files.");
                    }catch(Exception e){failure("Could not verify a matching replacement. Check the original Eagle source. Local data was kept.");}
                });
            }).show();
    }
}
