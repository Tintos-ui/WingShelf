package de.eaglemobile.viewer;

import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Private per-pairing Trash. Its immutable index and files are separate from sync snapshots. */
final class LocalTrashStore {
    static final int MAX_HIDDEN=5000;
    final OfflineStore storage;
    LocalTrashStore(File base,String deviceId)throws Exception{storage=new OfflineStore(base,deviceId);}
    private JSONObject empty()throws Exception{
        return new JSONObject().put("schema",1).put("deviceId",storage.deviceId).put("time",System.currentTimeMillis())
            .put("skipped",0).put("items",new JSONArray()).put("folders",new JSONArray()).put("hidden",new JSONArray());
    }
    private JSONObject doc()throws Exception{
        if(!storage.loadWarning.isEmpty())throw new IOException("Local Trash is unreadable. Existing files were retained.");
        JSONObject d=storage.document();return d==null?empty():d;
    }
    synchronized Set<String> hidden()throws Exception{return hidden(doc());}
    private static Set<String> hidden(JSONObject d)throws Exception{
        Set<String> ids=new LinkedHashSet<>();JSONArray a=d.optJSONArray("hidden");
        if(a!=null)for(int i=0;i<a.length();i++){String id=a.getString(i);if(!OfflineStore.id(id)||!ids.add(id)||ids.size()>MAX_HIDDEN)throw new IOException("Invalid Trash exclusions.");}
        return ids;
    }
    static JSONArray mergedFolders(JSONArray a,JSONArray b)throws Exception{
        Map<String,JSONObject> byId=new LinkedHashMap<>();
        for(JSONArray source:Arrays.asList(a,b))for(int i=0;i<source.length();i++){JSONObject f=source.getJSONObject(i);byId.put(f.getString("id"),f);}
        return new JSONArray(byId.values());
    }
    static JSONObject emptyOffline(OfflineStore target,JSONArray folders)throws Exception{
        return new JSONObject().put("schema",1).put("deviceId",target.deviceId).put("time",0L)
            .put("skipped",0).put("items",new JSONArray()).put("folders",folders);
    }
    static JSONObject copyRow(OfflineStore from,OfflineStore to,JSONObject row)throws Exception{
        String id=row.getString("id");JSONObject files=row.getJSONObject("offlineFiles");
        for(String variant:Arrays.asList("media","thumb","poster"))if(files.has(variant)){
            OfflineStore.Ref ref=new OfflineStore.Ref(id,files.getJSONObject(variant));
            if(!from.complete(ref))throw new IOException("Local source file unavailable.");
            if(!to.complete(ref)){
                // Where supported, safely share immutable bytes until each store prunes its own link.
                File part=new File(to.media,ref.name+".trash-part");Files.deleteIfExists(part.toPath());
                try{
                    try{Files.createLink(part.toPath(),from.target(ref).toPath());}
                    catch(IOException|UnsupportedOperationException|SecurityException e){
                        if(ref.size>Math.max(0,to.freeBytes()-OfflineStore.RESERVE))throw new IOException("Not enough space for Trash. Nothing was moved.");
                        Files.copy(from.target(ref).toPath(),part.toPath());
                        try(RandomAccessFile file=new RandomAccessFile(part,"rw")){file.getFD().sync();}
                    }
                    to.finalizeFile(part,ref);
                }finally{Files.deleteIfExists(part.toPath());}
            }
        }
        return new JSONObject(row.toString());
    }
    static Map<String,JSONObject> rows(JSONObject d)throws Exception{
        Map<String,JSONObject> out=new LinkedHashMap<>();JSONArray a=d.getJSONArray("items");
        for(int i=0;i<a.length();i++){JSONObject row=a.getJSONObject(i);out.put(row.getString("id"),row);}return out;
    }
    private void save(JSONObject d,Map<String,JSONObject> rows,Set<String> hidden)throws Exception{
        d.put("items",new JSONArray(rows.values())).put("hidden",new JSONArray(hidden)).put("time",System.currentTimeMillis());
        storage.commit(d);storage.prune(null);
    }
    synchronized void move(OfflineStore source,Set<String> ids,boolean sendDesktop)throws Exception{
        if(ids.isEmpty()||ids.size()>100||!storage.deviceId.equals(source.deviceId))throw new IOException("Invalid Trash selection.");
        JSONObject d=doc(),src=source.document();if(src==null)throw new IOException("Local media is unavailable.");
        Set<String> h=hidden();Map<String,JSONObject> old=rows(d),available=rows(src);
        for(String id:ids)if(!OfflineStore.id(id)||h.contains(id)||!available.containsKey(id))throw new IOException("Selection changed. Nothing was moved.");
        h.addAll(ids);if(h.size()>MAX_HIDDEN)throw new IOException("Trash exclusion limit reached. Restore or re-include items first.");
        try{
            for(String id:ids){
                JSONObject row=copyRow(source,storage,available.get(id));row.remove("localRestored");
                row.put("trashedAt",System.currentTimeMillis()).put("desktopTrash",sendDesktop?"unconfirmed":"local-only");
                old.put(id,row);
            }
            if(src.optBoolean("localLibrary"))d.put("localTrash",true);
            d.put("folders",mergedFolders(d.getJSONArray("folders"),src.getJSONArray("folders")));
            save(d,old,h);
        }catch(Exception e){storage.prune(null);throw e;}
    }
    synchronized void markDesktop(Set<String> ids)throws Exception{
        JSONObject d=doc();Map<String,JSONObject> rows=rows(d);for(String id:ids)if(rows.containsKey(id))rows.get(id).put("desktopTrash","confirmed");save(d,rows,hidden());
    }
    synchronized void restore(OfflineStore target,Set<String> ids)throws Exception{
        if(!storage.deviceId.equals(target.deviceId))throw new IOException("Library changed.");
        JSONObject d=doc();Map<String,JSONObject> local=rows(d);validateSelection(local,ids);
        JSONObject dest=target.document();
        if(d.optBoolean("localTrash")&&(dest==null||!dest.optBoolean("localLibrary")))
            throw new IOException("Local library unavailable. Existing files retained.");
        if(dest==null)dest=emptyOffline(target,d.getJSONArray("folders"));
        Map<String,JSONObject> active=rows(dest);
        // Commit restored files before removing the protected copy. A crash before
        // the second commit leaves the item safely in Trash, not lost.
        boolean standalone=dest.optBoolean("localLibrary");
        Map<String,String> savedTags=new LinkedHashMap<>();
        if(standalone)for(String tag:TagLibrary.values(dest.getJSONArray("savedTags")))savedTags.put(TagLibrary.key(tag),tag);
        for(String id:ids){
            JSONObject row=copyRow(storage,target,local.get(id));
            row.remove("trashedAt");row.remove("desktopTrash");
            if(!standalone)row.put("localRestored",true);
            else {
                JSONArray original=row.getJSONArray("tags"),restored=new JSONArray();
                for(int i=0;i<original.length();i++){
                    String tag=original.getString(i),key=TagLibrary.key(tag);
                    savedTags.putIfAbsent(key,tag);
                    restored.put(savedTags.get(key));
                }
                row.put("tags",restored);
            }
            active.put(id,row);
        }
        dest.put("items",new JSONArray(active.values()));
        // Folder names and descriptions may have been edited since the item was trashed.
        if(!standalone)dest.put("folders",mergedFolders(dest.getJSONArray("folders"),d.getJSONArray("folders")));
        else dest.put("savedTags",new JSONArray(savedTags.values()));
        target.commit(dest);
        Set<String> h=hidden();for(String id:ids){local.remove(id);h.remove(id);}save(d,local,h);
    }
    synchronized void delete(Set<String> ids,boolean all)throws Exception{
        JSONObject d=doc();Map<String,JSONObject> local=rows(d);Set<String> h=hidden();
        if(all){local.clear();}else{validateSelection(local,ids);for(String id:ids)local.remove(id);}
        // Retain exclusion tombstones after deleting the local files: sync must not redownload them.
        if(d.optBoolean("localTrash"))h.retainAll(local.keySet());
        save(d,local,h);
    }
    synchronized void reinclude(Set<String> ids)throws Exception{
        JSONObject d=doc();Map<String,JSONObject> local=rows(d);Set<String> h=hidden();
        for(String id:ids){if(local.containsKey(id))throw new IOException("Restore the item from Trash first.");h.remove(id);}save(d,local,h);
    }
    synchronized void resetDeleted()throws Exception{
        JSONObject d=doc();Map<String,JSONObject> local=rows(d);save(d,local,new LinkedHashSet<>(local.keySet()));
    }
    private static void validateSelection(Map<String,JSONObject> local,Set<String> ids)throws Exception{
        if(ids.isEmpty()||ids.size()>100||!local.keySet().containsAll(ids))throw new IOException("Trash selection changed. Refresh first.");
    }
    synchronized Set<String> deletedIds()throws Exception{
        JSONObject d=doc();Set<String> result=hidden(d);result.removeAll(rows(d).keySet());return result;
    }
    synchronized JSONObject page(int offset)throws Exception{return page(offset,"","all","deleted-desc");}
    synchronized JSONObject page(int offset,String query,String type,String sort)throws Exception{
        if(offset<0||offset>MAX_HIDDEN||query.length()>1024||!Arrays.asList("all","image","gif","video").contains(type)
            ||!Arrays.asList("deleted-desc","deleted-asc","name-asc","name-desc","size-desc","size-asc").contains(sort))throw new IOException("Invalid Trash filter.");
        JSONObject d=doc();Map<String,JSONObject> entries=rows(d);List<JSONObject> all=new ArrayList<>();
        String q=query.trim().toLowerCase(Locale.ROOT);
        for(JSONObject row:entries.values()){
            String ext=row.optString("ext").toLowerCase(Locale.ROOT);String kind="gif".equals(ext)?"gif":Arrays.asList("mp4","webm","m4v","mov","ogv","mkv","avi","flv","3gp","3g2").contains(ext)?"video":"image";
            if(!"all".equals(type)&&!type.equals(kind))continue;
            String text=(row.optString("name")+" "+row.optString("annotation")+" "+row.optString("tags")+" "+row.optString("url")).toLowerCase(Locale.ROOT);
            if(!text.contains(q))continue;all.add(row);
        }
        Comparator<JSONObject> cmp;
        if(sort.startsWith("name"))cmp=Comparator.comparing(r->r.optString("name").toLowerCase(Locale.ROOT));
        else if(sort.startsWith("size"))cmp=Comparator.comparingLong(r->r.optLong("size"));
        else cmp=Comparator.comparingLong(r->r.optLong("trashedAt"));
        if(sort.endsWith("desc"))cmp=cmp.reversed();all.sort(cmp.thenComparing(r->r.optString("id")));
        JSONArray page=new JSONArray();long bytes=0;
        for(int i=offset;i<Math.min(all.size(),offset+120);i++)page.put(publicRow(all.get(i)));
        OfflineStore.Snapshot snap=storage.current;if(snap!=null)bytes=snap.bytes;
        return new JSONObject().put("items",page).put("total",all.size()).put("trashTotal",entries.size()).put("bytes",bytes).put("offset",offset).put("more",offset+120<all.size()).put("local",true).put("deletedExclusions",Math.max(0,hidden(d).size()-entries.size()));
    }
    static JSONObject publicRow(JSONObject row)throws Exception{JSONObject copy=new JSONObject(row.toString());copy.remove("offlineFiles");copy.remove("localRestored");return copy;}
    synchronized JSONObject item(String id)throws Exception{JSONObject row=storage.row(id);if(row==null)throw new IOException("Trash item unavailable.");return publicRow(row);}
    synchronized void reconcile(OfflineStore active)throws Exception{
        Set<String> h=hidden();if(h.isEmpty())return;
        if(active.current==null&&doc().optBoolean("localTrash"))throw new IOException("Local library unavailable. Existing files retained.");
        if(active.current==null)active.commit(emptyOffline(active,doc().getJSONArray("folders")));
        else if(!Collections.disjoint(active.current.index.keySet(),h))active.remove(h,null,false,Collections.emptySet(),Collections.emptySet(),Collections.emptySet(),Collections.emptySet());
    }
    synchronized boolean hasData(){return storage.current!=null&&storage.current.count>0;}
}
