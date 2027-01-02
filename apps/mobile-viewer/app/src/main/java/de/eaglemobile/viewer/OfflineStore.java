package de.eaglemobile.viewer;

import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Callable;

final class OfflineStore {
    // Two Activity instances can briefly share a store during configuration changes.
    private static final Object LOCAL_PUBLICATION=new Object();
    static final int MAX_ITEMS=50_000, MAX_JSON=32*1024*1024;
    static final long RESERVE=64L*1024*1024;
    final File root,media;
    final String deviceId;
    volatile Snapshot current;
    String loadWarning="";
    // Only an already committed, otherwise valid local catalog may enter recovery.
    // The catalog remains read-only until reopened after verified file replacement.
    private volatile int missingOriginals;
    int missingOriginals(){return missingOriginals;}
    OfflineStore(File base,String deviceId)throws Exception{
        if(!Connection.secret(deviceId))throw new IOException("Invalid device.");
        this.deviceId=deviceId;root=new File(base,deviceId);media=new File(root,"media");
        if(!media.isDirectory()&&!media.mkdirs())throw new IOException("Offline storage is unavailable.");
        File pointer=new File(root,"current");
        if(pointer.isFile())try{
            String name=new String(Files.readAllBytes(pointer.toPath()),StandardCharsets.UTF_8).trim();
            if(!name.matches("snapshot-[a-f0-9]{32}\\.json"))throw new IOException("Corrupt offline file.");
            current=readSnapshot(new File(root,name),true);
        }catch(Exception e){loadWarning="Offline copy is corrupt or incomplete. Please sync again.";current=null;}
    }
    static boolean id(String s){return s!=null&&s.matches("[a-zA-Z0-9_-]{1,100}");}
    static boolean type(String s){return MediaFormats.accepts(s);}
    static final class Ref {
        final String name,revision,type;final long size;
        Ref(String id,JSONObject json)throws Exception{
            revision=json.getString("revision");size=json.getLong("size");type=json.getString("type");
            if(!OfflineStore.id(id)||!Connection.secret(revision)||size<=0||!OfflineStore.type(type))throw new IOException("Invalid media file.");
            name=id+"-"+revision+".bin";
        }
    }
    static final class Snapshot {
        final File file;final int count,skipped;final long time,bytes;
        final boolean localLibrary,localTrash;
        final Map<String,Map<String,Ref>> index;final Set<String> names,restored;final Map<String,Integer> folderCounts;
        Snapshot(File file,int count,int skipped,long time,long bytes,Map<String,Map<String,Ref>> index,Set<String> names,Set<String> restored,Map<String,Integer> counts,boolean localLibrary,boolean localTrash){
            this.file=file;this.count=count;this.skipped=skipped;this.time=time;this.bytes=bytes;this.index=Collections.unmodifiableMap(index);this.names=Collections.unmodifiableSet(names);this.restored=Collections.unmodifiableSet(restored);this.folderCounts=Collections.unmodifiableMap(counts);
            this.localLibrary=localLibrary;this.localTrash=localTrash;
        }
        Ref ref(String id,String variant){Map<String,Ref> refs=index.get(id);return refs==null?null:refs.get(variant);}
    }
    File target(Ref ref){return new File(media,ref.name);}
    boolean complete(Ref ref){File f=target(ref);return f.isFile()&&f.length()==ref.size;}
    private static boolean recoveryIdentity(JSONObject row,Ref ref)throws Exception{
        String digest=row.optString("sha256");
        if(!Connection.secret(digest)||row.getLong("size")!=ref.size
                ||!MediaFormats.compatible(row.getString("ext"),ref.type))return false;
        // Phone imports and restored backups use the hash itself as the revision.
        // Old Eagle downloads can retain a separate revision, but never a partial identity.
        if(!row.has("eagleSource")&&!row.has("eagleRevision")&&!row.has("eagleId"))return ref.revision.equals(digest);
        return Connection.secret(row.optString("eagleSource"))&&Connection.secret(row.optString("eagleRevision"))
                &&OfflineStore.id(row.optString("eagleId"))
                &&(ref.revision.equals(digest)||ref.revision.equals(row.getString("eagleRevision")));
    }
    private Snapshot readSnapshot(File file,boolean reopening)throws Exception{
        if(!file.isFile()||file.length()<=0||file.length()>MAX_JSON)throw new IOException("Offline index is missing or too large.");
        JSONObject doc=new JSONObject(new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));
        if(doc.getInt("schema")!=1||!deviceId.equals(doc.getString("deviceId")))throw new IOException("Offline index does not match this device.");
        JSONArray rows=doc.getJSONArray("items");if(rows.length()>MAX_ITEMS)throw new IOException("Offline index is too large.");
        boolean recoverable=reopening&&Boolean.TRUE.equals(doc.opt("localLibrary"))&&!doc.optBoolean("localTrash");
        int incomplete=0;
        Map<String,String> parents=parents(doc);Map<String,Integer> counts=new HashMap<>();
        Map<String,Map<String,Ref>> index=new HashMap<>();Set<String> names=new HashSet<>(),restored=new HashSet<>();long bytes=0;
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.getJSONObject(i),files=row.getJSONObject("offlineFiles");String id=row.getString("id");
            if(!OfflineStore.id(id)||index.containsKey(id))throw new IOException("Offline index contains invalid media.");
            Map<String,Ref> refs=new HashMap<>();
            for(String variant:Arrays.asList("media","thumb","poster"))if(files.has(variant)){
                Ref ref=new Ref(id,files.getJSONObject(variant));
                if(!complete(ref)){
                    Ref original=refs.get("media");
                    boolean sameAsOriginal=original!=null&&original.name.equals(ref.name)&&original.size==ref.size;
                    if(!recoverable||(!"media".equals(variant)&&!sameAsOriginal)||!recoveryIdentity(row,ref))
                        throw new IOException("Offline file is missing. Please sync again.");
                    if("media".equals(variant))incomplete++;
                }
                refs.put(variant,ref);if(names.add(ref.name))bytes=Math.addExact(bytes,ref.size);
            }
            if(!refs.containsKey("media"))throw new IOException("Original file is missing.");
            index.put(id,Collections.unmodifiableMap(refs));if(row.optBoolean("localRestored"))restored.add(id);
            for(String folder:ancestors(row,parents))counts.put(folder,counts.getOrDefault(folder,0)+1);
        }
        Snapshot snapshot=new Snapshot(file,rows.length(),doc.optInt("skipped"),doc.getLong("time"),bytes,index,names,restored,counts,
                doc.optBoolean("localLibrary"),doc.optBoolean("localTrash"));
        if(incomplete>0){
            LocalLibraryOrganization.validate(doc);
            missingOriginals=incomplete;
        }
        return snapshot;
    }
    static Map<String,String> parents(JSONObject doc)throws JSONException{
        Map<String,String> result=new HashMap<>();JSONArray folders=doc.getJSONArray("folders");
        for(int i=0;i<folders.length();i++){JSONObject f=folders.getJSONObject(i);result.put(f.getString("id"),f.isNull("parentId")?"":f.optString("parentId",""));}
        return result;
    }
    static Set<String> ancestors(JSONObject row,Map<String,String> parents){
        Set<String> result=new HashSet<>();JSONArray fs=row.optJSONArray("folders");
        if(fs!=null)for(int i=0;i<fs.length();i++){String id=fs.optString(i);
            while(!id.isEmpty()&&parents.containsKey(id)&&result.add(id))id=parents.getOrDefault(id,"");
        }return result;
    }
    static boolean selected(JSONObject row,Map<String,String> parents,boolean all,Set<String> folders,Set<String> items,Set<String> excludeFolders,Set<String> excludeItems){
        String id=row.optString("id");if(excludeItems.contains(id))return false;if(items.contains(id))return true;
        JSONArray fs=row.optJSONArray("folders");if(fs==null||fs.length()==0)return all;
        for(int i=0;i<fs.length();i++){String f=fs.optString(i);Set<String> seen=new HashSet<>();
            while(!f.isEmpty()&&parents.containsKey(f)&&seen.add(f)){
                if(excludeFolders.contains(f))break;if(folders.contains(f))return true;
                String parent=parents.getOrDefault(f,"");if(parent.isEmpty()&&all)return true;f=parent;
            }
        }return false;
    }
    synchronized Snapshot remove(Set<String> ids,String folder,boolean all,Set<String> folders,Set<String> items,Set<String> excludeFolders,Set<String> excludeItems)throws Exception{
        if(current==null)return null;
        if(current.localLibrary&&folder!=null)throw new IOException("Local originals are not removable downloads.");
        JSONObject doc=new JSONObject(new String(Files.readAllBytes(current.file.toPath()),StandardCharsets.UTF_8));
        JSONArray rows=doc.getJSONArray("items"),keep=new JSONArray();Map<String,String> parents=parents(doc);
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.getJSONObject(i);
            if(ids.contains(row.getString("id")))continue;
            if(folder!=null&&ancestors(row,parents).contains(folder)&&!selected(row,parents,all,folders,items,excludeFolders,excludeItems))continue;
            keep.put(row);
        }
        if(current.localLibrary&&ids.contains(doc.optString("coverId")))doc.put("coverId","");
        doc.put("items",keep);return commit(doc);
    }
    synchronized JSONObject document()throws Exception{
        if(current==null)return null;
        return new JSONObject(new String(Files.readAllBytes(current.file.toPath()),StandardCharsets.UTF_8));
    }
    synchronized JSONObject row(String id)throws Exception{
        JSONObject doc=document();if(doc==null)return null;
        JSONArray rows=doc.getJSONArray("items");
        for(int i=0;i<rows.length();i++){JSONObject x=rows.getJSONObject(i);if(id.equals(x.getString("id")))return x;}
        return null;
    }
    synchronized int updateMetadata(Map<String,JSONObject> fresh,JSONArray freshFolders)throws Exception{
        JSONObject doc=document();if(doc==null)return 0;
        JSONArray rows=doc.getJSONArray("items");int changed=0;
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.getJSONObject(i),next=fresh.get(row.getString("id"));if(next==null)continue;
            boolean different=false;
            for(String k:EditJournal.FIELDS)if(next.has(k)&&!EditJournal.equal(row.opt(k),next.get(k))){row.put(k,next.get(k));different=true;}
            if(different)changed++;
        }
        boolean folderChanged=false;
        if(freshFolders!=null){
            // Preserve the locally available media and navigation, while refreshing
            // folder names/ancestry and adding destinations of moved items.
            Map<String,JSONObject> byId=new LinkedHashMap<>();
            JSONArray old=doc.getJSONArray("folders");Set<String> keep=new HashSet<>();
            for(int i=0;i<old.length();i++){JSONObject f=old.getJSONObject(i);byId.put(f.getString("id"),f);keep.add(f.getString("id"));}
            for(int i=0;i<freshFolders.length();i++){JSONObject f=freshFolders.getJSONObject(i);byId.put(f.getString("id"),f);}
            for(int i=0;i<rows.length();i++){JSONArray fs=rows.getJSONObject(i).getJSONArray("folders");for(int j=0;j<fs.length();j++)keep.add(fs.getString(j));}
            for(String id:new ArrayList<>(keep)){Set<String> seen=new HashSet<>();while(byId.containsKey(id)&&seen.add(id)){keep.add(id);id=byId.get(id).optString("parentId","");}}
            JSONArray next=new JSONArray();for(Map.Entry<String,JSONObject> e:byId.entrySet())if(keep.contains(e.getKey()))next.put(e.getValue());
            folderChanged=!old.toString().equals(next.toString());if(folderChanged)doc.put("folders",next);
        }
        if(changed>0||folderChanged){commit(doc);}
        return changed;
    }
    static boolean sameMedia(Snapshot a,Snapshot b){
        if(a==b)return a!=null;
        if(a==null||b==null||!a.names.equals(b.names)||!a.index.keySet().equals(b.index.keySet()))return false;
        for(String id:a.index.keySet()){
            Map<String,Ref> x=a.index.get(id),y=b.index.get(id);
            if(!x.keySet().equals(y.keySet()))return false;
            for(String variant:x.keySet()){Ref l=x.get(variant),r=y.get(variant);if(!l.name.equals(r.name)||l.size!=r.size||!l.type.equals(r.type))return false;}
        }
        return true;
    }
    private static void writeAtomic(File target,byte[] content)throws IOException{
        File tmp=new File(target.getParentFile(),target.getName()+".tmp");
        try{
            try(FileOutputStream out=new FileOutputStream(tmp)){out.write(content);out.getFD().sync();}
            Files.move(tmp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{if(tmp.exists())tmp.delete();}
    }
    private File tagFile(){return new File(root,"tag-library.json");}
    synchronized List<String> tags(){
        try{
            if(current!=null&&current.localLibrary)return TagLibrary.values(document().getJSONArray("savedTags"));
            File f=tagFile();if(!f.isFile()||f.length()>TagLibrary.MAX_BYTES)return Collections.emptyList();
            return TagLibrary.values(new JSONArray(new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8)));
        }catch(Exception e){return Collections.emptyList();}
    }
    synchronized void saveTags(JSONArray tags)throws Exception{
        byte[] content=new JSONArray(TagLibrary.values(tags)).toString().getBytes(StandardCharsets.UTF_8);
        if(content.length>TagLibrary.MAX_BYTES)throw new IOException("Tag catalog exceeds 4 MiB.");
        writeAtomic(tagFile(),content);
    }
    synchronized void clearTags()throws IOException{File f=tagFile();if(f.exists()&&!f.delete())throw new IOException("Could not remove cached tags.");}
    static final class StaleCatalog extends IOException {
        StaleCatalog(){super("Library changed. Reopen it before retrying.");}
    }
    private boolean latest()throws IOException{
        File pointer=new File(root,"current");
        return current==null?!pointer.exists():pointer.isFile()&&pointer.length()<=80&&current.file.getName().equals(
            new String(Files.readAllBytes(pointer.toPath()),StandardCharsets.UTF_8).trim());
    }
    synchronized void requireCurrent(Snapshot expected)throws IOException{
        if(current!=expected||!latest())throw new StaleCatalog();
    }
    interface LabelAction {void apply()throws Exception;}
    synchronized void withLocalLabels(Snapshot expected,LabelAction action)throws Exception{
        synchronized(LOCAL_PUBLICATION){
            requireCurrent(expected);
            if(expected==null||!expected.localLibrary)throw new StaleCatalog();
            action.apply();
        }
    }
    // Labels for a downloaded subset are private to this snapshot's device namespace.
    // Never use the paired metadata journal, local backup or trash for these changes.
    synchronized void withDeviceLabels(Snapshot expected,LabelAction action)throws Exception{
        if(expected==null||expected.localTrash||missingOriginals!=0)throw new StaleCatalog();
        if(expected.localLibrary){withLocalLabels(expected,action);return;}
        requireCurrent(expected);
        action.apply();
    }
    synchronized Snapshot commit(JSONObject doc)throws Exception{
        if(missingOriginals>0)throw new IOException("Repair incomplete originals before editing this library.");
        if(current!=null&&current.localLibrary&&!doc.optBoolean("localLibrary"))
            throw new IOException("An Eagle download cannot replace a local library.");
        if(doc.optBoolean("localLibrary")||doc.optBoolean("localTrash")){
            synchronized(LOCAL_PUBLICATION){
                if(!latest())throw new StaleCatalog();
                return publish(doc);
            }
        }
        return publish(doc);
    }
    private Snapshot publish(JSONObject doc)throws Exception{
        byte[] content=doc.toString().getBytes(StandardCharsets.UTF_8);
        if(content.length>MAX_JSON)throw new IOException("Offline catalog exceeds 32 MiB. Use a smaller selection.");
        // Unique immutable index. Atomic pointer swap is the only commit point.
        String name="snapshot-"+UUID.randomUUID().toString().replace("-","")+".json";File file=new File(root,name);
        writeAtomic(file,content);
        try{
            Snapshot next=readSnapshot(file,false);
            writeAtomic(new File(root,"current"),name.getBytes(StandardCharsets.UTF_8));
            current=next;
            return next;
        }catch(Exception e){file.delete();throw e;}
    }
    interface RecoveryGuard {void check()throws Exception;}
    void restoreMissing(Snapshot expected,String id,Callable<InputStream> source,RecoveryGuard guard)throws Exception{
        restoreOriginal(expected,id,source,guard,false);
    }
    void restoreDamaged(Snapshot expected,String id,Callable<InputStream> source,RecoveryGuard guard)throws Exception{
        restoreOriginal(expected,id,source,guard,true);
    }
    // Never infer the target from the selected file's name, MIME type or URI.
    private void restoreOriginal(Snapshot expected,String id,Callable<InputStream> source,RecoveryGuard guard,boolean damaged)throws Exception{
        Ref ref;
        String digest;
        synchronized(this){
            if(expected==null||expected!=current||!expected.localLibrary||expected.localTrash||!OfflineStore.id(id))
                throw new IOException("Library changed. Check this item again.");
            ref=expected.ref(id,"media");
            JSONObject item=row(id);
            if(ref==null||complete(ref)!=damaged||item==null||!recoveryIdentity(item,ref))
                throw new IOException("Original changed. Check this item again.");
            digest=item.getString("sha256");
        }
        guard.check();
        String previous=damaged?ImportQueue.digest(target(ref),new SyncClient.Cancel()):null;
        if(digest.equals(previous))throw new IOException("Original already matches.");
        File incoming=new File(root,"incoming");
        Files.createDirectories(incoming.toPath());
        File part=File.createTempFile("restore-", ".part",incoming);
        try{
            String actual;
            try(InputStream input=source.call()){actual=LocalLibrary.copy(input,part,ref.size);}
            if(part.length()!=ref.size||!digest.equals(actual))throw new IOException("The original bytes do not match.");
            guard.check();
            replaceVerified(expected,id,part,()->{
                // A second Activity can repair this file without changing the catalog.
                if(complete(ref)!=damaged||(damaged&&!previous.equals(ImportQueue.digest(target(ref),new SyncClient.Cancel()))))
                    throw new IOException("Original changed. Check this item again.");
            });
        }finally{part.delete();incoming.delete();}
    }
    void replaceVerified(Snapshot expected,String id,File partial)throws Exception{
        replaceVerified(expected,id,partial,()->{});
    }
    private synchronized void replaceVerified(Snapshot expected,String id,File partial,RecoveryGuard beforeWrite)throws Exception{
        synchronized(LOCAL_PUBLICATION){
            if(current!=expected||current==null||!current.localLibrary||current.ref(id,"media")==null||!latest())
                throw new IOException("Library changed. Check this item again.");
            beforeWrite.check();
            finalizeFile(partial,current.ref(id,"media"));
        }
    }
    void finalizeFile(File partial,Ref ref)throws IOException{
        if(partial.length()!=ref.size)throw new IOException("Incomplete file.");
        Files.move(partial.toPath(),target(ref).toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
    long storedBytes(){long total=0;File[] files=media.listFiles();if(files!=null)for(File f:files)if(f.isFile())total+=f.length();File[] indexes=root.listFiles();if(indexes!=null)for(File f:indexes)if(f.isFile()&&!f.getName().equals("tag-library.json"))total+=f.length();return total;}
    long freeBytes(){return root.getUsableSpace();}
    static String human(long size){if(size>=1024L*1024*1024)return String.format(Locale.GERMAN,"%.2f GB",size/(1024.0*1024*1024));if(size>=1024L*1024)return String.format(Locale.GERMAN,"%.1f MB",size/(1024.0*1024));if(size>=1024)return String.format(Locale.GERMAN,"%.0f KB",size/1024.0);return size+" B";}
    synchronized void prune(Snapshot retained){
        if(missingOriginals>0)return;
        if(current==null&&(!loadWarning.isEmpty()||new File(root,"current").exists()))return;
        if(current!=null&&(current.localLibrary||current.localTrash)){
            synchronized(LOCAL_PUBLICATION){
                try{if(latest())removeUnused(retained);}catch(IOException ignored){}
            }
        }else removeUnused(retained);
    }
    private void removeUnused(Snapshot retained){
        Snapshot active=current;Set<String> keep=new HashSet<>();if(active!=null)keep.addAll(active.names);if(retained!=null)keep.addAll(retained.names);
        File[] files=media.listFiles();if(files!=null)for(File f:files)if(f.isFile()&&!keep.contains(f.getName()))f.delete();
        File[] index=root.listFiles();if(index!=null)for(File f:index)if(f.isFile()&&!f.getName().equals("current")&&!f.getName().equals("tag-library.json")&&(active==null||!f.equals(active.file))&&(retained==null||!f.equals(retained.file)))f.delete();
    }
    synchronized void clear()throws IOException{
        if(current!=null&&current.localLibrary)throw new IOException("Local originals are not removable downloads.");
        File pointer=new File(root,"current");
        if(pointer.exists()&&!pointer.delete())throw new IOException("Could not remove the offline copy.");
        current=null;prune(null);
        if(storedBytes()!=0)throw new IOException("Could not delete some offline files. Please try again.");
    }
}
