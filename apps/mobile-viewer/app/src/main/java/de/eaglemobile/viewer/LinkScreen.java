package de.eaglemobile.viewer;

import android.app.*;
import android.content.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.*;

/** Manual, review-first two-way sync. The original pairing stays in its own library. */
final class LinkScreen {
    private final DeviceLibraries ui;
    private final MainActivity a;
    private final Connection owner;
    private final OfflineStore local;
    private final SharedPreferences prefs;
    private Connection peer;
    private String folder,folderName;
    private LibraryLink link;
    private final SyncClient.Cancel cancel=new SyncClient.Cancel();
    LinkScreen(DeviceLibraries ui){
        this.ui=ui;a=ui.a;owner=a.activeLibrary();local=a.activeStorage();
        prefs=a.getSharedPreferences("eagle-link-"+owner.deviceId,Context.MODE_PRIVATE);
    }
    void open(){
        try{
            List<Connection> entries=new Connection.Store(a).list();
            entries.removeIf(c->c.disconnected||!Connection.secret(c.libraryId));
            String remembered=prefs.getString("device","");
            for(Connection entry:entries)if(entry.deviceId.equals(remembered)){
                peer=entry;folder=prefs.getString("folder","");folderName=prefs.getString("name","");
                new AlertDialog.Builder(a).setTitle("Sync with Eagle")
                    .setMessage(path()+"\n\nReview changes before every sync. Removing the link keeps both libraries. No deletions are synchronized.")
                    .setPositiveButton("Review changes",(d,w)->catalog(true))
                    .setNegativeButton("Cancel",null).setNeutralButton("Manage link",(d,w)->
                        new AlertDialog.Builder(a).setTitle("Manage link")
                            .setItems(new String[]{"Choose another folder or library","Unlink without deleting media"},(d2,i)->{
                                if(i==0)choose(entries);else{prefs.edit().clear().apply();ui.notice("Link removed. Media kept.");}
                            }).show()).show();
                return;
            }
            choose(entries);
        }catch(Exception e){ui.notice("Could not read paired libraries.");}
    }
    private boolean importing;
    void importFromEagle(){
        importing=true;
        try{
            List<Connection> entries=new Connection.Store(a).list();
            entries.removeIf(c->c.disconnected||!Connection.secret(c.libraryId));
            if(entries.size()==1){peer=entries.get(0);catalog(false);}
            else choose(entries);
        }catch(Exception e){ui.notice("Could not read paired libraries.");}
    }

    void continueWith(Connection paired,boolean readOnly){
        peer=paired;
        importing=readOnly;
        catalog(false);
    }
    private void choose(List<Connection> entries){
        List<String> options=new ArrayList<>();
        for(Connection entry:entries)options.add(entry.displayName()+" · "+entry.deviceId.substring(0,6));
        options.add("Connect Eagle…");
        new AlertDialog.Builder(a).setTitle("Choose an Eagle library")
            .setItems(options.toArray(new String[0]),(d,n)->{
                if(n==entries.size()){a.connectSource(importing);return;}
                peer=entries.get(n);catalog(false);
            }).setNegativeButton("Cancel",null).show();
    }
    private String path(){return owner.displayName()+"  ↔  "+peer.displayName()+" / "+folderName;}
    private void validate()throws Exception{
        if(!a.onLan())throw new IOException("Connect to your PC’s local network first.");
        boolean paired=false;
        for(Connection c:new Connection.Store(a).list())if(!c.disconnected&&c.samePairing(peer)&&peer.libraryId.equals(c.libraryId))paired=true;
        if(!paired||owner!=a.activeLibrary())throw new IOException("Library changed. Review again.");
        JSONObject caps=peer.check();
        if(importing)return; // A read-only authorization suffices, even if uploads are disabled.
        if(!caps.optBoolean("metadataEditing")||!caps.optBoolean("importSupported")||!caps.optBoolean("metadataSync"))
            throw new IOException("Enable mobile editing in the paired WingShelf Connect library.");
    }
    private void catalog(boolean previous){
        ui.task("Checking Eagle library",()->{
            validate();
            return new SyncClient.WebTransport(peer).get("/api/mobile/sync/catalog",4*1024*1024,cancel).getJSONArray("folders");
        },rows->{
            List<String> labels=new ArrayList<>();int prior=-1;
            for(int i=0;i<rows.length();i++){
                JSONObject row=rows.getJSONObject(i);
                if(row.getString("id").equals(folder))prior=i;
                int depth=Math.max(0,Math.min(8,row.optInt("depth")));
                labels.add("                ".substring(0,depth*2)+row.getString("name")+" · "+row.optInt("count")+" items");
            }
            if(importing){
                labels.add(0,"All authorized items");
                new AlertDialog.Builder(a).setTitle("Import from "+peer.displayName())
                    .setItems(labels.toArray(new String[0]),(d,i)->previewImport(i==0?Collections.emptySet():
                        Collections.singleton(rows.optJSONObject(i-1).optString("id"))))
                    .setNegativeButton("Cancel",null).show();
                return;
            }
            if(previous&&prior>=0){select(rows.getJSONObject(prior));return;}
            if(labels.isEmpty()){ui.notice("Create a destination folder in Eagle first.");return;}
            new AlertDialog.Builder(a).setTitle("Choose a folder in "+peer.displayName())
                .setItems(labels.toArray(new String[0]),(d,i)->select(rows.optJSONObject(i))).setNegativeButton("Cancel",null).show();
        });
    }
    private void previewImport(Set<String> selectedFolders){
        TextView progress=ui.progress();
        ui.task("Checking Eagle items",()->{
            validate();
            EagleImport read=new EagleImport(local,peer,new SyncClient.WebTransport(peer),cancel);
            read.preview(selectedFolders,text->a.runOnUiThread(()->progress.setText(text)));
            return read;
        },this::reviewImport,cancel::cancel,progress);
    }

    private void reviewImport(EagleImport read){
        int count=read.choices.size();
        String summary=read.present+" already here · "+read.skipped+" unavailable";
        if(count==0){ui.notice("No new items. "+summary);return;}
        String[] names=new String[count];boolean[] checked=new boolean[count];
        for(int i=0;i<count;i++){
            EagleImport.Choice c=read.choices.get(i);
            names[i]=c.item.optString("name")+" · "+OfflineStore.human(c.file.size);
        }
        TextView heading=ui.progress();
        heading.setText("Import into "+owner.displayName()+"?\n"+summary+"\nOnly selected originals are downloaded. Eagle stays unchanged.");
        AlertDialog dialog=new AlertDialog.Builder(a).setCustomTitle(heading)
            .setMultiChoiceItems(names,checked,(d,i,on)->checked[i]=on)
            .setNeutralButton("Select all",null).setNegativeButton("Cancel",null).setPositiveButton("Import",null).show();
        Button all=dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        all.setOnClickListener(v->{
            boolean select=false;for(boolean value:checked)if(!value)select=true;
            for(int i=0;i<count;i++){checked[i]=select;dialog.getListView().setItemChecked(i,select);}
            all.setText(select?"Clear all":"Select all");
        });
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            List<EagleImport.Choice> selected=new ArrayList<>();
            for(int i=0;i<count;i++)if(checked[i])selected.add(read.choices.get(i));
            if(selected.isEmpty()){ui.notice("Select items to import.");return;}
            dialog.dismiss();
            TextView progress=ui.progress();
            ui.task("Importing from Eagle",()->{
                validate();
                try{
                    int added=read.apply(selected,text->a.runOnUiThread(()->progress.setText(text)));
                    return added+" added · "+read.duplicates+" exact duplicates skipped";
                }catch(Exception stopped){
                    return "Import stopped. Completed originals kept. "+(stopped instanceof IOException?stopped.getMessage():"Verify the selection.");
                }
            },result->{a.refreshDeviceGallery();ui.notice(result);},cancel::cancel,progress);
        });
    }

    private void select(JSONObject row){
        folder=row.optString("id");folderName=row.optString("name");
        new AlertDialog.Builder(a).setTitle("Compare libraries?")
            .setMessage(path()+"\n\nWingShelf temporarily downloads the selected folder and its subfolders to compare originals. Only items you select in the review will be saved or uploaded.")
            .setNegativeButton("Cancel",null).setPositiveButton("Compare",(d,w)->preview()).show();
    }
    private void preview(){
        TextView progress=ui.progress();
        ui.task("Comparing originals",()->{
            validate();
            link=new LibraryLink(a.getFilesDir(),local,peer,folder,folderName,new SyncClient.WebTransport(peer),cancel);
            try{link.preview(text->a.runOnUiThread(()->progress.setText(text)));return true;}
            catch(Exception e){link.clearPreview();throw e;}
        },unused->review(),cancel::cancel,progress);
    }
    private void clear(){if(!a.deviceExecutor().isShutdown())a.deviceExecutor().execute(link::clearPreview);}
    private String summary(){
        return path()+"\n"+link.duplicates+" exact matches · "+link.unchanged+" unchanged · "+link.skipped+" skipped";
    }
    private void remember(){
        prefs.edit().putString("device",peer.deviceId).putString("folder",folder).putString("name",folderName).apply();
    }
    private void review(){
        if(link.changes.isEmpty()){
            clear();
            new AlertDialog.Builder(a).setTitle("No transferable changes").setMessage(summary())
                .setPositiveButton("Remember link",(d,w)->remember()).setNegativeButton("Close",null).show();return;
        }
        int count=link.changes.size();
        String[] names=new String[count];boolean[] checked=new boolean[count];
        for(int i=0;i<count;i++){
            LibraryLink.Change c=link.changes.get(i);
            names[i]=c.label()+" · "+c.name()+"\n"+OfflineStore.human((c.phone==null?c.eagle:c.phone).optLong("size"));
            if(!c.conflicts.isEmpty())names[i]+=" · "+String.join(", ",c.conflicts);
        }
        TextView heading=ui.progress();heading.setText(summary());
        AlertDialog dialog=new AlertDialog.Builder(a).setCustomTitle(heading)
            .setMultiChoiceItems(names,checked,(d,i,on)->checked[i]=on)
            .setNeutralButton("Select all",null).setNegativeButton("Cancel",(d,w)->clear())
            .setOnCancelListener(d->clear()).setPositiveButton("Continue",null).show();
        Button all=dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        all.setOnClickListener(v->{
            boolean select=false;for(boolean value:checked)if(!value)select=true;
            for(int i=0;i<count;i++){checked[i]=select;dialog.getListView().setItemChecked(i,select);}
            all.setText(select?"Clear all":"Select all");
        });
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            List<LibraryLink.Change> selected=new ArrayList<>();
            for(int i=0;i<count;i++)if(checked[i])selected.add(link.changes.get(i));
            if(selected.isEmpty()){ui.notice("Select items to sync.");return;}
            dialog.dismiss();resolve(selected);
        });
    }
    private void resolve(List<LibraryLink.Change> selected){
        for(LibraryLink.Change c:selected)if(!c.conflicts.isEmpty()){
            String key=c.conflicts.get(0);
            new AlertDialog.Builder(a).setTitle(c.name()+" · "+key)
                .setMessage("On this device\n"+c.phone.optString(key)+"\n\nIn Eagle\n"+c.eagle.optString(key))
                .setPositiveButton("Keep device",(d,w)->decide(selected,c,key,true))
                .setNegativeButton("Keep Eagle",(d,w)->decide(selected,c,key,false))
                .setNeutralButton("Cancel",(d,w)->clear()).setOnCancelListener(d->clear()).show();
            return;
        }
        int sends=0,pulls=0,edits=0;
        for(LibraryLink.Change c:selected){
            if(c.kind==LibraryLink.Kind.SEND)sends++;
            if(c.kind==LibraryLink.Kind.RECEIVE)pulls++;
            if(c.toEagle.length()>0||c.toPhone.length()>0)edits++;
        }
        new AlertDialog.Builder(a).setTitle("Sync "+selected.size()+" selected items?")
            .setMessage(path()+"\n\n"+sends+" uploads · "+pulls+" downloads · "+edits+" metadata updates\n\nTitles, tags, ratings, descriptions and source links are shared. Folder structures and deletions stay separate. Do not switch libraries in Eagle until sync finishes.")
            .setPositiveButton("Sync now",(d,w)->apply(selected)).setNegativeButton("Cancel",(d,w)->clear()).setOnCancelListener(d->clear()).show();
    }
    private void decide(List<LibraryLink.Change> selected,LibraryLink.Change c,String key,boolean device){
        try{c.resolve(key,device);resolve(selected);}catch(Exception e){clear();ui.notice("Review this conflict again.");}
    }
    private void apply(List<LibraryLink.Change> selected){
        remember();
        TextView progress=ui.progress();
        ui.task("Syncing selected items",()->{
            try{
                validate();
                int n=link.apply(selected,text->a.runOnUiThread(()->progress.setText(text)));
                return n+" items synchronized.";
            }catch(Exception e){
                return "Sync stopped. Completed changes are kept. Review again before retrying. "+
                    (e instanceof IOException?e.getMessage():"Verify access and file formats.");
            }finally{link.clearPreview();}
        },result->{a.refreshDeviceGallery();ui.notice(result);},cancel::cancel,progress);
    }
}
