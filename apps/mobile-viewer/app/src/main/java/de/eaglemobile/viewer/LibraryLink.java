package de.eaglemobile.viewer;

import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** A link maps one local library to one authorized Eagle folder. No delete operation exists here. */
final class LibraryLink {
    private static final String[] FIELDS={"name","annotation","tags","rating","url"};
    private final File ledger;
    private final JSONObject state,links,pending;
    private final OfflineStore local;
    private final Connection peer;
    private final String folder,title;
    private final ImportQueue queue;
    private final ImportClient.Transport uploader;
    private final SyncClient.Transport transport;
    private final SyncClient.Cancel cancel;
    private final OfflineStore staged;
    private String reviewed;
    interface Progress {void update(String text);}
    enum Kind {SEND,RECEIVE,MERGE,RESUME}
    static final class Change {
        final Kind kind;
        final JSONObject phone,eagle;
        final JSONObject toPhone=new JSONObject(),toEagle=new JSONObject();
        final List<String> conflicts=new ArrayList<>();
        Change(Kind kind,JSONObject phone,JSONObject eagle){this.kind=kind;this.phone=phone;this.eagle=eagle;}
        String name(){return (phone!=null?phone:eagle).optString("name","Untitled");}
        void resolve(String field,boolean keepPhone)throws Exception{
            if(!conflicts.remove(field))throw new IOException("Conflict changed.");
            if(keepPhone)toEagle.put(field,fields(phone).get(field));
            else toPhone.put(field,fields(eagle).get(field));
        }
        String label(){
            switch(kind){
                case SEND:return "To Eagle";
                case RECEIVE:return "To device";
                case RESUME:return "Verify earlier transfer";
                default:return !conflicts.isEmpty()?"Review conflicts":toPhone.length()+toEagle.length()==0?"Link identical originals":
                    toPhone.length()>0&&toEagle.length()>0?"Merge metadata":toPhone.length()>0?"Update device":"Update Eagle";
            }
        }
    }
    final List<Change> changes=new ArrayList<>();
    int skipped,duplicates,unchanged;
    static JSONObject fields(JSONObject row)throws Exception{
        JSONObject obj=EditJournal.fields(row);obj.remove("folders");return obj;
    }
    static Change compare(JSONObject phone,JSONObject eagle,JSONObject base)throws Exception{
        Change change=new Change(Kind.MERGE,phone,eagle);
        JSONObject a=fields(phone),b=fields(eagle);
        for(String key:FIELDS){
            Object left=a.get(key),right=b.get(key);
            if(EditJournal.equal(left,right))continue;
            if(base!=null&&base.has(key)&&EditJournal.equal(base.get(key),left))change.toPhone.put(key,right);
            else if(base!=null&&base.has(key)&&EditJournal.equal(base.get(key),right))change.toEagle.put(key,left);
            else change.conflicts.add(key);
        }
        return change;
    }
    LibraryLink(File files,OfflineStore local,Connection peer,String folder,String title,
                SyncClient.Transport transport,SyncClient.Cancel cancel)throws Exception{
        this(files,local,peer,folder,title,transport,cancel,new ImportClient.Web(peer,cancel));
    }
    LibraryLink(File files,OfflineStore local,Connection peer,String folder,String title,
                SyncClient.Transport transport,SyncClient.Cancel cancel,ImportClient.Transport uploader)throws Exception{
        this.uploader=uploader;
        if(!OfflineStore.id(folder)||!Connection.secret(peer.deviceId)||!Connection.secret(peer.libraryId)
                ||peer.disconnected||local.current==null||!local.current.localLibrary)throw new IOException("Choose a paired Eagle folder.");
        this.folder=folder;this.title=title;this.peer=peer;this.local=local;this.transport=transport;this.cancel=cancel;
        File dir=new File(new File(new File(files,"library-links"),local.deviceId),peer.deviceId);
        Files.createDirectories(dir.toPath());
        ledger=new File(dir,folder+".json");
        if(ledger.exists()){
            if(ledger.length()>OfflineStore.MAX_JSON)throw new IOException("Link history is too large.");
            state=new JSONObject(new String(Files.readAllBytes(ledger.toPath()),StandardCharsets.UTF_8));
            if(!local.deviceId.equals(state.getString("owner"))||!peer.libraryId.equals(state.getString("library"))
                    ||!peer.serverId.equals(state.getString("server"))||!folder.equals(state.getString("folder")))
                throw new IOException("This link does not match the paired library.");
        }else state=new JSONObject().put("owner",local.deviceId).put("library",peer.libraryId).put("folder",folder)
                .put("server",peer.serverId).put("links",new JSONObject()).put("pending",new JSONObject());
        links=state.getJSONObject("links");pending=state.getJSONObject("pending");
        queue=new ImportQueue(new File(dir,"outbox-"+folder),peer);
        staged=new OfflineStore(new File(dir,"preview"),peer.deviceId);
    }
    private void save()throws Exception{
        byte[] bytes=state.toString().getBytes(StandardCharsets.UTF_8);
        if(bytes.length>OfflineStore.MAX_JSON)throw new IOException("Link history is too large.");
        File part=File.createTempFile("link-", ".part", ledger.getParentFile());
        try{
            try(FileOutputStream file=new FileOutputStream(part)){file.write(bytes);file.getFD().sync();}
            Files.move(part.toPath(),ledger.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{part.delete();}
    }
    void clearPreview(){try{staged.clear();}catch(Exception ignored){}}
    void preview(Progress progress)throws Exception{
        reviewed=local.current.file.getName();
        JSONObject selection=SyncClient.selection(false,Collections.singleton(folder));
        staged.clear();
        SyncClient.sync(transport,staged,selection,cancel,(done,total,bytes,reused,bad)->
            progress.update("Checking Eagle originals · "+done+" / "+total+" · "+OfflineStore.human(bytes)));
        cancel.check();
        Map<String,JSONObject> remote=new LinkedHashMap<>();
        JSONArray incoming=staged.document().getJSONArray("items");
        skipped=staged.current.skipped;
        for(int i=0;i<incoming.length();i++){
            JSONObject row=incoming.getJSONObject(i);
            String id=row.getString("id");
            String digest=ImportQueue.digest(staged.target(staged.current.ref(id,"media")),cancel);
            remote.put(id,row.put("sha256",digest));
        }
        plan(local.document().getJSONArray("items"),remote);
    }
    void plan(JSONArray originals,Map<String,JSONObject> remote)throws Exception{
        Set<String> reserved=new HashSet<>(),unique=new HashSet<>();
        Map<String,JSONObject> byHash=new LinkedHashMap<>();
        for(Iterator<String> it=links.keys();it.hasNext();)reserved.add(links.getJSONObject(it.next()).getString("id"));
        for(JSONObject row:remote.values()){
            String digest=row.getString("sha256");
            if(!unique.add(digest)){duplicates++;continue;}
            if(!reserved.contains(row.getString("id")))byHash.put(digest,row);
        }
        for(int i=0;i<originals.length();i++){
            cancel.check();
            JSONObject phone=originals.getJSONObject(i);
            String id=phone.getString("id"),hash=phone.getString("sha256");
            JSONObject pair=links.optJSONObject(id);
            if(pair!=null){
                JSONObject eagle=remote.get(pair.getString("id"));
                // Disappearance, refile and content replacement are never treated as mutations to propagate.
                if(eagle==null||!hash.equals(eagle.getString("sha256"))){skipped++;continue;}
                Change change=compare(phone,eagle,pair.getJSONObject("base"));
                if(change.conflicts.isEmpty()&&change.toPhone.length()+change.toEagle.length()==0
                        &&same(fields(phone),pair.getJSONObject("base")))unchanged++;
                else changes.add(change);
                continue;
            }
            JSONObject equivalent=byHash.remove(hash);
            if(pending.has(id)){
                changes.add(new Change(Kind.RESUME,phone,equivalent));
            }else if(equivalent!=null){
                duplicates++;changes.add(compare(phone,equivalent,null));
            }else if(unique.contains(hash)||phone.optLong("size")>ImportQueue.MAX_BYTES)skipped++;
            else changes.add(new Change(Kind.SEND,phone,null));
        }
        for(JSONObject eagle:byHash.values())changes.add(new Change(Kind.RECEIVE,null,eagle));
    }
    static boolean same(JSONObject a,JSONObject b){
        for(String field:FIELDS)if(!EditJournal.equal(a.opt(field),b.opt(field)))return false;
        return true;
    }
    private void record(String id,String remoteId,JSONObject base)throws Exception{
        if(!OfflineStore.id(remoteId))throw new IOException("Unverified media ID.");
        links.put(id,new JSONObject().put("id",remoteId).put("base",base));
        pending.remove(id);save();
    }
    private void upload(JSONObject row,boolean resume)throws Exception{
        String id=row.getString("id");ImportQueue.Entry item;
        if(resume){
            item=queue.get(pending.getString(id));
            if(!item.sha256.equals(row.getString("sha256")))throw new IOException("Original changed.");
            if(ImportQueue.UNCERTAIN.equals(item.state))item=ImportClient.transfer(peer,queue,item,false,true,cancel,null,uploader);
            if(item.editable()){
                pending.remove(id);save();queue.remove(item.id);
                throw new IOException("No completed upload. Review again before sending.");
            }
        }else{
            OfflineStore.Ref ref=local.current.ref(id,"media");
            if(ref==null)throw new IOException("Original no longer available.");
            List<String> tags=new ArrayList<>();JSONArray values=row.getJSONArray("tags");
            for(int i=0;i<values.length();i++){
                String tag=values.getString(i);
                if(tag.contains(","))throw new IOException("Rename tags containing commas before uploading.");
                tags.add(tag);
            }
            try(InputStream in=new FileInputStream(local.target(ref))){
                item=queue.stage(in,row.getString("name")+"."+row.getString("ext"),ref.type,ref.size,row.optString("url"),null,cancel,null);
            }
            try{
                if(!row.getString("sha256").equals(item.sha256))throw new IOException("Original changed.");
                item=queue.edit(item.id,row.getString("name"),folder,title,row.optString("url"),String.join(", ",tags),row.optString("annotation"));
                pending.put(id,item.id);save();
            }catch(Exception e){queue.remove(item.id);throw e;}
            item=ImportClient.transfer(peer,queue,item,true,false,cancel,null,uploader);
        }
        if(!ImportQueue.IMPORTED.equals(item.state))throw new IOException("Check the outstanding receipt before trying again.");
        JSONObject baseline=new JSONObject().put("name",item.name).put("tags",new JSONArray(ImportQueue.tags(item.tags)))
            .put("annotation",item.description).put("url",item.url).put("rating",0);
        record(id,item.itemId,baseline);
        Files.deleteIfExists(queue.file(item).toPath());
        if(!resume&&row.optInt("rating")!=0){
            JSONObject patch=new JSONObject().put("rating",row.getInt("rating"));
            patchRemote(item.itemId,baseline,patch,new JSONArray().put(folder));
            record(id,item.itemId,baseline.put("rating",row.getInt("rating")));
        }
    }
    private void patchRemote(String id,JSONObject remote,JSONObject delta,JSONArray expectedFolders)throws Exception{
        JSONObject base=new JSONObject();
        for(Iterator<String> it=delta.keys();it.hasNext();){String field=it.next();base.put(field,remote.get(field));}
        JSONObject response=transport.post(MetadataSync.PREFIX+"edit",new JSONObject().put("id",id)
            .put("base",base).put("patch",delta).put("expectedFolders",expectedFolders),1024*1024,cancel);
        if(!"saved".equals(response.optString("status")))throw new IOException("Eagle changed. Review the conflict again.");
        JSONObject saved=response.getJSONObject("current");
        if(saved.has("id")&&!id.equals(saved.getString("id")))throw new IOException("Unexpected edit receipt.");
        for(Iterator<String> it=delta.keys();it.hasNext();){
            String key=it.next();
            if(!EditJournal.equal(fields(saved).get(key),delta.get(key)))throw new IOException("Verify the change in Eagle.");
        }
    }
    private void recheck(List<Change> chosen)throws Exception{
        Map<String,JSONObject> expected=new LinkedHashMap<>();
        for(Change c:chosen){
            if(!c.conflicts.isEmpty())throw new IOException("Resolve conflicts first.");
            if(c.eagle!=null)expected.put(c.eagle.getString("id"),c.eagle);
        }
        List<String> ids=new ArrayList<>(expected.keySet());
        for(int n=0;n<ids.size();n+=60){
            List<String> page=ids.subList(n,Math.min(n+60,ids.size()));
            JSONObject body=new JSONObject().put("ids",new JSONArray(page)).put("refresh",n==0);
            JSONArray results=transport.post(MetadataSync.PREFIX+"metadata",body,20*1024*1024,cancel).getJSONArray("items");
            Set<String> waiting=new HashSet<>(page);
            for(int i=0;i<results.length();i++){
                JSONObject current=results.getJSONObject(i);String id=current.getString("id");
                JSONObject prior=expected.get(id);
                if(!waiting.remove(id)||!same(fields(prior),fields(current))
                        ||!EditJournal.equal(prior.opt("folders"),current.opt("folders"))
                        ||prior.has("size")&&current.has("size")&&prior.optLong("size")!=current.optLong("size")
                        ||prior.has("mtime")&&current.has("mtime")&&prior.optLong("mtime")!=current.optLong("mtime"))throw new IOException("Eagle changed. Review again.");
            }
            if(!waiting.isEmpty())throw new IOException("Eagle items unavailable. Review again.");
        }
    }
    int apply(List<Change> chosen,Progress progress)throws Exception{
        if(!local.current.file.getName().equals(reviewed))throw new IOException("Local library changed. Review again.");
        recheck(chosen);
        int completed=0;
        for(Change change:chosen){
            cancel.check();progress.update("Applying "+(completed+1)+" / "+chosen.size()+" · "+change.name());
            if(change.kind==Kind.SEND||change.kind==Kind.RESUME)upload(change.phone,change.kind==Kind.RESUME);
            else {
                String remoteId=change.eagle.getString("id");
                if(change.kind==Kind.RECEIVE){
                    OfflineStore.Ref ref=staged.current.ref(remoteId,"media");
                    JSONObject values=fields(change.eagle);
                    try(InputStream in=new FileInputStream(staged.target(ref))){
                        JSONObject saved=LocalLibrary.add(local,in,change.name()+"."+change.eagle.optString("ext"),ref.type,values);
                        record(saved.getString("id"),remoteId,values);
                    }
                }else{
                    String id=change.phone.getString("id");
                    if(change.toEagle.length()>0)patchRemote(remoteId,fields(change.eagle),change.toEagle,change.eagle.getJSONArray("folders"));
                    JSONObject row=change.toPhone.length()>0?LocalLibrary.edit(local,id,change.toPhone):change.phone;
                    record(id,remoteId,fields(row));
                }
            }
            completed++;
        }
        return completed;
    }
}
