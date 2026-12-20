package de.eaglemobile.viewer;

import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Durable, per-pairing queue. Only field deltas and their original baselines are stored. */
final class EditJournal {
    static final String[] FIELDS={"name","annotation","tags","rating","url","folders"};
    static final int MAX_BYTES=4*1024*1024,MAX_ENTRIES=500;
    final File file;
    private JSONObject entries;
    volatile long revision=0;
    EditJournal(File base,String deviceId)throws Exception{
        if(!Connection.secret(deviceId))throw new IOException("Invalid pairing.");
        if(!base.isDirectory()&&!base.mkdirs())throw new IOException("Could not open edit storage.");
        file=new File(base,deviceId+".json");
        entries=file.exists()?new JSONObject(new String(read(file),StandardCharsets.UTF_8)):new JSONObject();
    }
    private static byte[] read(File file)throws IOException{
        if(file.length()>MAX_BYTES)throw new IOException("Edit queue is too large.");
        return Files.readAllBytes(file.toPath());
    }
    static JSONObject copy(JSONObject o)throws JSONException{return new JSONObject(o.toString());}
    static boolean equal(Object a,Object b){
        if(a instanceof JSONArray&&b instanceof JSONArray){
            JSONArray x=(JSONArray)a,y=(JSONArray)b;ArrayList<String> l=new ArrayList<>(),r=new ArrayList<>();
            for(int i=0;i<x.length();i++)l.add(x.optString(i));for(int i=0;i<y.length();i++)r.add(y.optString(i));
            Collections.sort(l);Collections.sort(r);return l.equals(r);
        }
        return Objects.equals(a,b);
    }
    static JSONObject fields(JSONObject row)throws JSONException{
        JSONObject out=new JSONObject();
        for(String k:FIELDS){
            Object v=row.opt(k);
            if(v==null||v==JSONObject.NULL)v=k.equals("rating")?Integer.valueOf(0):k.equals("tags")||k.equals("folders")?new JSONArray():"";
            out.put(k,v);
        }return out;
    }
    static JSONObject overlay(JSONObject row,JSONObject patch)throws JSONException{
        JSONObject o=copy(row);for(String k:FIELDS)if(patch.has(k))o.put(k,patch.get(k));return o;
    }
    private synchronized void commit(JSONObject next)throws Exception{
        byte[] bytes=next.toString().getBytes(StandardCharsets.UTF_8);
        if(next.length()>MAX_ENTRIES||bytes.length>MAX_BYTES)throw new IOException("Too many pending changes. Sync or resolve some edits first.");
        File tmp=new File(file.getParentFile(),file.getName()+".tmp");
        try{
            try(FileOutputStream out=new FileOutputStream(tmp)){out.write(bytes);out.getFD().sync();}
            Files.move(tmp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            entries=next;revision++;
        }finally{if(tmp.exists())tmp.delete();}
    }
    synchronized int count(){return entries.length();}
    synchronized int conflicts(){int n=0;for(Iterator<String> it=entries.keys();it.hasNext();)if(entries.optJSONObject(it.next()).has("conflict"))n++;return n;}
    synchronized List<String> ids(){List<String> ids=new ArrayList<>();entries.keys().forEachRemaining(ids::add);Collections.sort(ids);return ids;}
    synchronized JSONObject entry(String id)throws JSONException{JSONObject e=entries.optJSONObject(id);return e==null?null:copy(e);}
    synchronized JSONObject overlays()throws JSONException{
        JSONObject out=new JSONObject();for(String id:ids()){JSONObject e=entries.getJSONObject(id);out.put(id,new JSONObject().put("patch",e.getJSONObject("patch")).put("conflict",e.has("conflict")));}return out;
    }
    synchronized void stage(String id,JSONObject observed,JSONObject desired)throws Exception{
        if(!OfflineStore.id(id))throw new IOException("Invalid item.");
        JSONObject next=copy(entries),prior=next.optJSONObject(id);
        if(prior!=null&&prior.has("conflict"))throw new IOException("Resolve the conflict before editing.");
        JSONObject base=prior==null?new JSONObject():prior.getJSONObject("base"),patch=prior==null?new JSONObject():prior.getJSONObject("patch");
        for(String k:FIELDS){
            if(!desired.has(k)||!observed.has(k)||equal(observed.get(k),desired.get(k)))continue;
            if(!base.has(k))base.put(k,observed.get(k));
            if(equal(base.get(k),desired.get(k))){base.remove(k);patch.remove(k);}else patch.put(k,desired.get(k));
        }
        put(next,id,base,patch);if(next.has(id))next.getJSONObject(id).put("label",observed.optString("name",id));commit(next);
    }
    private static void put(JSONObject next,String id,JSONObject base,JSONObject patch)throws JSONException{
        if(patch.length()==0)next.remove(id);
        else next.put(id,new JSONObject().put("id",id).put("base",base).put("patch",patch));
    }
    synchronized void acknowledge(String id)throws Exception{acknowledgeAll(Collections.singleton(id));}
    synchronized void acknowledgeAll(Collection<String> ids)throws Exception{JSONObject n=copy(entries);for(String id:ids)n.remove(id);commit(n);}
    synchronized void failed(String id,String error)throws Exception{
        JSONObject n=copy(entries),e=n.getJSONObject(id);String message=error==null?"Could not save this item.":error;
        if(!message.equals(e.optString("error"))){e.put("error",message);commit(n);}
    }
    synchronized void conflict(String id,JSONObject result)throws Exception{
        JSONObject n=copy(entries),e=n.getJSONObject(id);
        e.put("conflict",new JSONObject().put("current",fields(result.getJSONObject("current"))).put("fields",result.getJSONArray("fields")));commit(n);
    }
    synchronized void resolve(String id,String mode,JSONObject manual)throws Exception{
        JSONObject next=copy(entries),e=next.getJSONObject(id),conf=e.getJSONObject("conflict"),current=conf.getJSONObject("current"),original=e.getJSONObject("patch");
        JSONArray clashes=conf.getJSONArray("fields");Set<String> keys=new HashSet<>();for(int i=0;i<clashes.length();i++)keys.add(clashes.getString(i));
        JSONObject base=new JSONObject(),patch=new JSONObject();
        for(String k:FIELDS){
            Object v;
            if("manual".equals(mode)){if(!manual.has(k))continue;v=manual.get(k);}
            else {if(!original.has(k)||("desktop".equals(mode)&&keys.contains(k)))continue;v=original.get(k);}
            if(!equal(current.get(k),v)){base.put(k,current.get(k));patch.put(k,v);}
        }
        put(next,id,base,patch);if(next.has(id))next.getJSONObject(id).put("label",e.optString("label",id));commit(next);
    }
    synchronized void clear()throws Exception{commit(new JSONObject());}
}
