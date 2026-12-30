package de.eaglemobile.viewer;

import org.json.*;
import java.util.*;
import java.io.*;
import java.nio.file.*;
import static de.eaglemobile.viewer.LocalLibrary.require;

/** The preview asks for metadata only. Only a reviewed original may be downloaded. */
final class EagleImport {
    static final class Choice {
        final JSONObject item;
        final OfflineStore.Ref file;
        final String id;
        Choice(JSONObject row)throws Exception{
            item=row.getJSONObject("item");
            id=item.getString("id");
            file=new OfflineStore.Ref(id,row.getJSONObject("files").getJSONObject("media"));
        }
    }
    private final String source;
    private final OfflineStore local;
    private final SyncClient.Transport transport;
    private final SyncClient.Cancel cancel;
    private static final String API="/api/mobile/sync/";
    private final Map<String,JSONObject> folders=new LinkedHashMap<>();
    private final Set<String> digests=new HashSet<>();
    final List<Choice> choices=new ArrayList<>();
    private String plan;
    private OfflineStore.Snapshot reviewed;
    int present,skipped,duplicates;

    EagleImport(OfflineStore local,Connection peer,SyncClient.Transport transport,SyncClient.Cancel cancel)throws Exception{
        require(!peer.disconnected&&Connection.secret(peer.libraryId)&&Connection.secret(peer.deviceId),
            "Check the Eagle connection.");
        this.source=LibraryUpgrade.copyId(peer);
        this.local=local;this.transport=transport;this.cancel=cancel;
    }

    void preview(Collection<String> selectedFolders,LibraryLink.Progress progress)throws Exception{
        require(plan==null,"Review this selection again.");
        Set<String> known=new HashSet<>(),seen=new HashSet<>();
        synchronized(local){
            reviewed=local.current;
            JSONArray current=LocalLibrary.document(local).getJSONArray("items");
            for(int i=0;i<current.length();i++){
                JSONObject row=current.getJSONObject(i);
                digests.add(row.getString("sha256"));
                if(source.equals(row.optString("eagleSource")))known.add(row.getString("eagleId")+":"+row.getString("eagleRevision"));
            }
        }
        JSONObject selection=SyncClient.selection(selectedFolders.isEmpty(),selectedFolders);
        JSONObject request=transport.post(API+"plan",selection,4*1024*1024,cancel);
        plan=request.getString("planId");
        int total=request.getInt("total");
        require(plan.matches("[a-f0-9]{48}")&&total>=0&&total<=OfflineStore.MAX_ITEMS,"Invalid Eagle import plan.");
        JSONArray tree=LibraryUpgrade.folders(request.getJSONArray("folders"),Collections.emptyList());
        for(int i=0;i<tree.length();i++){
            JSONObject row=tree.getJSONObject(i);folders.put(row.getString("id"),row);
        }
        long metadata=0;
        for(int offset=0;offset<total;){
            cancel.check();
            progress.update("Checking Eagle items · "+offset+" / "+total);
            JSONObject response=transport.get(API+"page?plan="+plan+"&offset="+offset,16*1024*1024,cancel);
            JSONArray rows=response.getJSONArray("rows"),bad=response.getJSONArray("skipped");
            int next=response.getInt("next");
            require(response.getInt("total")==total&&next>offset&&next<=total&&next-offset<=20
                &&next-offset==rows.length()+bad.length(),"Eagle selection changed. Review again.");
            skipped+=bad.length();
            for(int i=0;i<rows.length();i++){
                Choice choice=new Choice(rows.getJSONObject(i));
                require(seen.add(choice.id),"Duplicate Eagle item ID.");
                if(known.contains(choice.id+":"+choice.file.revision)){present++;continue;}
                metadata+=choice.item.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
                require(metadata<=OfflineStore.MAX_JSON,"Choose a smaller folder.");
                choices.add(choice);
            }
            offset=next;
        }
    }

    // Preserve full paths, even for an individual item. A foreign folder identifier
    // must not acquire the meaning of an existing local folder with the same ID.
    private String mapped(String id){
        return source.equals(local.deviceId)?id:LibraryUpgrade.key(source+":"+id);
    }
    private void fileInFolders(JSONObject doc,JSONObject row)throws Exception{
        JSONArray assignments=row.getJSONArray("folders"),out=new JSONArray(),target=doc.getJSONArray("folders");
        Set<String> include=OfflineStore.ancestors(row,OfflineStore.parents(new JSONObject()
            .put("folders",new JSONArray(folders.values()))));
        Set<String> existing=OfflineStore.parents(doc).keySet();
        for(String id:include)require(folders.containsKey(id),"Eagle folder unavailable.");
        for(String id:folders.keySet()){
            if(!include.contains(id)||existing.contains(mapped(id)))continue;
            JSONObject folder=EditJournal.copy(folders.get(id)).put("id",mapped(id));
            if(!folder.isNull("parentId"))folder.put("parentId",mapped(folder.getString("parentId")));
            target.put(folder);
        }
        for(int i=0;i<assignments.length();i++){
            String id=assignments.getString(i);
            if(include.contains(id))out.put(mapped(id));
        }
        row.put("folders",out);
    }

    /** Re-fetch a single pinned original. A newer desktop revision is a different import. */
    static void repair(OfflineStore local,Connection peer,String id,SyncClient.Transport transport,
                       SyncClient.Cancel cancel,LibraryLink.Progress progress)throws Exception{
        OfflineStore.Snapshot expected;
        OfflineStore.Ref original;
        JSONObject row;
        synchronized(local){
            expected=local.current;
            require(expected!=null&&expected.localLibrary&&OfflineStore.id(id),"Open an on-device library.");
            original=expected.ref(id,"media");
            row=local.row(id);
            require(original!=null&&row!=null&&peer!=null&&!peer.disconnected&&Connection.secret(peer.deviceId)
                &&Connection.secret(peer.libraryId)&&LibraryUpgrade.copyId(peer).equals(row.optString("eagleSource")),
                "Original Eagle source unavailable.");
        }
        String remote=row.optString("eagleId"),revision=row.optString("eagleRevision"),digest=row.optString("sha256");
        require(OfflineStore.id(remote)&&Connection.secret(revision)&&Connection.secret(digest),"Missing original identity.");
        cancel.check();
        progress.update("Checking the original in Eagle…");
        JSONObject selection=SyncClient.selection(false,Collections.emptySet(),Collections.singleton(remote),
            Collections.emptySet(),Collections.emptySet());
        JSONObject request=transport.post(API+"plan",selection,4*1024*1024,cancel);
        String plan=request.getString("planId");
        require(plan.matches("[a-f0-9]{48}")&&request.getInt("total")==1,"Eagle original unavailable.");
        JSONObject response=transport.get(API+"page?plan="+plan+"&offset=0",16*1024*1024,cancel);
        JSONArray rows=response.getJSONArray("rows");
        require(response.getInt("total")==1&&response.getInt("next")==1&&rows.length()==1
            &&response.getJSONArray("skipped").length()==0,"Eagle original unavailable.");
        Choice choice=new Choice(rows.getJSONObject(0));
        String ext=row.getString("ext");
        require(remote.equals(choice.id)&&revision.equals(choice.file.revision)&&choice.file.size==original.size
            &&original.type.equals(choice.file.type)&&ext.equalsIgnoreCase(choice.item.optString("ext")),
            "Eagle original changed. Import it separately to keep both versions.");
        require(original.size<=local.freeBytes()-OfflineStore.RESERVE,"Not enough space for a verified replacement.");
        File incoming=new File(local.root,"incoming");
        Files.createDirectories(incoming.toPath());
        File part=File.createTempFile("repair-", ".part",incoming);
        try{
            cancel.check();
            progress.update("Downloading one original · "+OfflineStore.human(original.size));
            transport.download(API+"file?plan="+plan+"&id="+SyncClient.enc(remote)+"&variant=media&revision="+revision,
                part,choice.file,cancel,bytes->{});
            cancel.check();
            progress.update("Verifying original bytes…");
            require(part.length()==original.size&&digest.equals(ImportQueue.digest(part,cancel))&&MediaFormats.matches(part,ext),
                "Downloaded file does not match the stored original. No files replaced.");
            cancel.check();
            local.replaceVerified(expected,id,part);
        }finally{part.delete();incoming.delete();}
    }

    int apply(List<Choice> selected,LibraryLink.Progress progress)throws Exception{
        Set<Choice> allowed=new HashSet<>(choices);
        require(reviewed!=null&&!selected.isEmpty(),"Select media to import.");
        for(Choice choice:selected)require(allowed.remove(choice),"Review this import again.");
        int n=0,added=0;
        for(Choice choice:selected){
            cancel.check();
            require(local.current==reviewed,"Library changed. Review again.");
            require(choice.file.size<=Math.min(LocalLibrary.MAX_MEDIA,local.freeBytes()-OfflineStore.RESERVE),
                "Not enough space or file exceeds import limit.");
            progress.update("Importing · "+(++n)+" / "+selected.size()+" · "+choice.item.optString("name"));
            // Never place a temporary download where snapshot pruning can see it.
            File dir=new File(local.root,"incoming");
            Files.createDirectories(dir.toPath());
            File part=File.createTempFile("eagle-", ".part",dir);
            try{
                transport.download(API+"file?plan="+plan+"&id="+SyncClient.enc(choice.id)
                    +"&variant=media&revision="+choice.file.revision,part,choice.file,cancel,bytes->{});
                cancel.check();
                require(part.length()==choice.file.size,"Incomplete Eagle original.");
                String extension=choice.item.getString("ext").toLowerCase(Locale.ROOT);
                require(MediaFormats.compatible(extension,choice.file.type)&&MediaFormats.matches(part,extension),
                    "The Eagle original does not match the reported format.");
                String digest=ImportQueue.digest(part,cancel);
                if(digests.contains(digest)){duplicates++;continue;}
                synchronized(local){
                    require(local.current==reviewed,"Library changed. Review again.");
                    JSONObject doc=LocalLibrary.document(local),row=EditJournal.copy(choice.item);
                    JSONArray items=doc.getJSONArray("items");
                    require(items.length()<OfflineStore.MAX_ITEMS,"This library is full.");
                    String id=LocalLibrary.id();
                    LibraryUpgrade.normalize(row,source,choice.id,choice.file,digest);
                    fileInFolders(doc,row);
                    Map<String,String> labels=LocalLibraryOrganization.tagMap(doc.getJSONArray("savedTags"));
                    row.put("tags",LibraryUpgrade.tags(row.getJSONArray("tags"),labels));
                    doc.put("savedTags",new JSONArray(labels.values()));
                    JSONObject ref=new JSONObject().put("revision",digest).put("type",choice.file.type).put("size",choice.file.size);
                    row.put("id",id).put("offlineFiles",new JSONObject().put("media",ref));
                    items.put(row);
                    LocalLibraryOrganization.validate(doc);
                    OfflineStore.Ref dest=new OfflineStore.Ref(id,ref);
                    require(!local.target(dest).exists(),"Original already exists.");
                    cancel.check();
                    local.finalizeFile(part,dest);
                    try{LocalLibrary.save(local,doc);}
                    catch(Exception failure){if(!local.current.index.containsKey(id))local.target(dest).delete();throw failure;}
                    reviewed=local.current;
                    added++;digests.add(digest);
                }
            }finally{part.delete();dir.delete();}
        }
        return added;
    }
}
