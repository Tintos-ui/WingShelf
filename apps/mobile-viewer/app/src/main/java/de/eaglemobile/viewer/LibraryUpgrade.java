package de.eaglemobile.viewer;

import org.json.*;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import static de.eaglemobile.viewer.LocalLibrary.require;

/** One restartable transition per device pairing. The old source owns its journal and receipts. */
final class LibraryUpgrade {
    private LibraryUpgrade() {}

    static String key(String text) {
        try {
            MessageDigest sha=MessageDigest.getInstance("SHA-256");
            sha.update(text.getBytes(StandardCharsets.UTF_8));
            return ImportQueue.digest(sha);
        } catch(NoSuchAlgorithmException unavailable){throw new IllegalStateException(unavailable);}
    }

    static String copyId(Connection peer) {
        return key("wingshelf:local:1:"+peer.serverId+":"+peer.deviceId);
    }

    static List<Connection> pending(List<Connection> entries) {
        Set<String> ready=new HashSet<>();
        for(Connection entry:entries)if(entry.local())ready.add(entry.deviceId);
        List<Connection> result=new ArrayList<>();
        for(Connection entry:entries)if(!entry.local()&&!ready.contains(entry.attachedTo)&&!ready.contains(copyId(entry)))result.add(entry);
        return result;
    }

    static Connection counterpart(List<Connection> entries,Connection selected) {
        for(Connection entry:entries)if(entry.local()!=selected.local()&&
                (entry.local()?entry.deviceId.equals(copyId(selected))||entry.deviceId.equals(selected.attachedTo):
                    selected.deviceId.equals(copyId(entry))||selected.deviceId.equals(entry.attachedTo)))return entry;
        return null;
    }

    static void normalize(JSONObject row,String source,String id,OfflineStore.Ref ref,String digest)throws Exception {
        String ext=row.optString("ext","").toLowerCase(Locale.ROOT);
        require(ext.matches("[a-z0-9]{1,24}"),"Invalid Eagle file extension.");
        JSONObject fields=EditJournal.fields(row);
        for(String field:EditJournal.FIELDS)row.put(field,fields.get(field));
        long modified=Math.max(0,row.optLong("mtime"));
        row.put("size",ref.size).put("sha256",digest).put("ext",ext)
           .put("width",Math.max(0,row.optInt("width"))).put("height",Math.max(0,row.optInt("height")))
           .put("mtime",modified).put("importedAt",Math.max(0,row.optLong("importedAt",modified)))
           .put("modifiedAt",Math.max(0,row.optLong("modifiedAt",modified)))
           .put("eagleSource",source).put("eagleId",id).put("eagleRevision",ref.revision);
        row.remove("localRestored");
    }

    static JSONArray tags(JSONArray input,Map<String,String> catalog)throws Exception {
        Set<String> out=new LinkedHashSet<>();
        if(input!=null)for(int i=0;i<input.length();i++){
            String name=input.getString(i);
            String key=TagLibrary.key(name);
            catalog.putIfAbsent(key,name);
            out.add(catalog.get(key));
        }
        return new JSONArray(out);
    }

    // Some old downloads only contained a selected sub-tree. Keep unavailable parent
    // IDs and restored item assignments addressable, even while the PC is offline.
    static JSONArray folders(JSONArray raw,Collection<JSONObject> items)throws Exception {
        Map<String,JSONObject> entries=new LinkedHashMap<>();
        for(int i=0;i<raw.length();i++){
            JSONObject row=raw.getJSONObject(i);
            String id=row.getString("id");
            require(OfflineStore.id(id),"Invalid Eagle folder.");
            entries.put(id,row);
        }
        for(JSONObject item:items){
            JSONArray ids=item.getJSONArray("folders");
            for(int i=0;i<ids.length();i++){
                String id=ids.getString(i);
                require(OfflineStore.id(id),"Invalid folder assignment.");
                entries.putIfAbsent(id,new JSONObject().put("id",id).put("name",id));
            }
        }
        Map<String,JSONObject> ordered=new LinkedHashMap<>();
        for(String id:entries.keySet()){
            Deque<JSONObject> path=new ArrayDeque<>();
            String parent=id;
            while(entries.containsKey(parent)&&!ordered.containsKey(parent)){
                require(path.size()<=64,"Invalid folder tree.");
                JSONObject row=entries.get(parent);path.push(row);
                parent=row.isNull("parentId")?"":row.getString("parentId");
            }
            if(!ordered.containsKey(parent))parent="";
            int depth=parent.isEmpty()?0:ordered.get(parent).getInt("depth")+1;
            while(!path.isEmpty()){
                JSONObject row=path.pop();
                row.put("depth",depth++).put("parentId",parent.isEmpty()?JSONObject.NULL:parent)
                   .put("description",row.isNull("description")?"":row.getString("description"));
                parent=row.getString("id");
                ordered.put(parent,row);
            }
        }
        return new JSONArray(ordered.values());
    }

    private static void adopt(OfflineStore source,OfflineStore dest,Collection<JSONObject> rows,String sourceKey,
                              EditJournal journal,Map<String,String> catalog)throws Exception {
        SyncClient.Cancel cancel=new SyncClient.Cancel();
        for(JSONObject row:rows){
            String id=row.getString("id");
            OfflineStore.Ref original=source.current.ref(id,"media");
            if(journal!=null){
                JSONObject edit=journal.entry(id);
                if(edit!=null){
                    JSONObject patch=edit.getJSONObject("patch");
                    for(String field:EditJournal.FIELDS)if(patch.has(field))row.put(field,patch.get(field));
                }
            }
            LocalTrashStore.copyRow(source,dest,row);
            String hash=ImportQueue.digest(dest.target(original),cancel);
            if(!java.nio.file.Files.isSameFile(source.target(original).toPath(),dest.target(original).toPath()))
                require(hash.equals(ImportQueue.digest(source.target(original),cancel)),"Could not verify an original.");
            normalize(row,sourceKey,id,original,hash);
            row.put("tags",tags(row.getJSONArray("tags"),catalog));
        }
    }

    /** The verified active index is published last. Until registration, nobody browses the destination. */
    static synchronized Connection build(File files,Connection peer)throws Exception {
        require(!peer.local()&&Connection.secret(peer.deviceId),"Invalid source pairing.");
        String key=copyId(peer);
        Connection local=new Connection("","","",key,key,peer.displayName(),"",false,true);
        OfflineStore active=LocalLibrary.storage(files,key),source=LocalLibrary.storage(files,peer.deviceId);
        File bins=new File(files,"trash"),profiles=new File(files,"organization");
        LocalTrashStore bin=new LocalTrashStore(bins,key),old=new LocalTrashStore(bins,peer.deviceId);
        require(active.loadWarning.isEmpty()&&active.missingOriginals()==0&&bin.storage.loadWarning.isEmpty(),"Cannot open the local copy. Existing data kept.");
        if(active.current!=null){
            require(key.equals(LocalLibrary.document(active).optString("upgradedFrom")),"Unexpected local library.");
            return local; // Restart between completing the catalog and registering the new entry.
        }
        require(source.loadWarning.isEmpty()&&old.storage.loadWarning.isEmpty(),"Cannot read an existing library. Your files have been kept.");
        JSONObject doc=source.current==null?LocalTrashStore.emptyOffline(source,new JSONArray()):source.document();
        JSONObject deleted=old.storage.current==null?LocalTrashStore.emptyOffline(old.storage,new JSONArray()):old.storage.document();
        Map<String,JSONObject> items=LocalTrashStore.rows(doc),trash=LocalTrashStore.rows(deleted);
        items.keySet().removeAll(old.hidden());
        require(Collections.disjoint(items.keySet(),trash.keySet()),"Check local Trash before upgrading.");
        OrganizationStore earlier=new OrganizationStore(profiles,peer.deviceId),now=new OrganizationStore(profiles,key);
        JSONObject org=earlier.catalog();
        Map<String,String> names=new LinkedHashMap<>();
        tags(new JSONArray(source.tags()),names);
        tags(org.optJSONArray("tags"),names);
        JSONArray groups=org.optJSONArray("groups");
        if(groups==null)groups=new JSONArray();
        for(int i=0;i<groups.length();i++){
            JSONObject group=groups.getJSONObject(i);
            group.put("tags",tags(group.getJSONArray("tags"),names));
            group.remove("restricted");
            if(!Arrays.asList("red","orange","yellow","green","aqua","blue","purple","pink").contains(group.optString("color")))
                group.put("color","blue");
        }
        EditJournal journal=new EditJournal(new File(files,"edits"),peer.deviceId);
        adopt(source,active,items.values(),key,journal,names);
        adopt(old.storage,bin.storage,trash.values(),key,null,names);
        List<JSONObject> all=new ArrayList<>(items.values());all.addAll(trash.values());
        JSONArray folders=folders(LocalTrashStore.mergedFolders(deleted.getJSONArray("folders"),doc.getJSONArray("folders")),all);
        doc.put("deviceId",key).put("upgradedFrom",key).put("localLibrary",true)
            .put("folders",folders).put("items",new JSONArray(items.values())).put("groups",groups)
            .put("merged",org.optJSONArray("merged")==null?new JSONArray():org.getJSONArray("merged"))
            .put("savedTags",new JSONArray(names.values())).put("description","").put("coverId","");
        LocalLibraryOrganization.validate(doc);
        now.saveSearches(earlier.searches());now.saveFavorites(earlier.favorites());
        JSONObject decorations=earlier.folderDecorations();
        for(String id:OfflineStore.parents(doc).keySet())
            if(decorations.has(id))now.saveFolderAppearance(id,decorations.getJSONObject(id));
        if(!trash.isEmpty()||bin.storage.current!=null){
            deleted.put("localTrash",true).put("deviceId",key).put("folders",folders)
                .put("hidden",new JSONArray(trash.keySet())).put("items",new JSONArray(trash.values()));
            bin.storage.commit(deleted);
        }
        active.commit(doc);
        require(active.current.index.keySet().equals(items.keySet())&&bin.hidden().equals(trash.keySet()),
            "Local catalog verification failed.");
        return local;
    }
}
