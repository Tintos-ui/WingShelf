package de.eaglemobile.viewer;

import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

final class SyncClient {
    interface Progress {void update(int completed,int total,long transferred,long reused,int skipped);}
    interface Transport {
        JSONObject get(String route,int maxBytes,Cancel cancel)throws Exception;
        JSONObject post(String route,JSONObject body,int maxBytes,Cancel cancel)throws Exception;
        void download(String route,File partial,OfflineStore.Ref ref,Cancel cancel,ByteProgress progress)throws Exception;
    }
    interface ByteProgress {void bytes(long n);}
    static final class Cancel {
        private final AtomicBoolean cancelled=new AtomicBoolean();
        volatile HttpURLConnection active;
        void check()throws IOException{if(cancelled.get()||Thread.currentThread().isInterrupted())throw new IOException("Sync cancelled.");}
        boolean isCancelled(){return cancelled.get();}
        void cancel(){cancelled.set(true);HttpURLConnection c=active;if(c!=null){Thread closer=new Thread(c::disconnect,"sync-cancel");closer.setDaemon(true);closer.start();}}
        void attach(HttpURLConnection c)throws IOException{active=c;check();}
        void detach(HttpURLConnection c){if(active==c)active=null;}
    }
    static final class WebTransport implements Transport {
        final Connection connection;
        WebTransport(Connection connection){this.connection=connection;}
        private HttpURLConnection open(String route,Cancel cancel,int readTimeout)throws Exception{
            cancel.check();
            if(!Connection.validBase(connection.base)||!route.startsWith("/api/mobile/sync/"))throw new IOException("Invalid sync address.");
            HttpURLConnection c=(HttpURLConnection)new URL(connection.base+route).openConnection(Proxy.NO_PROXY);
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(3500);c.setReadTimeout(readTimeout);c.setUseCaches(false);
            c.setRequestProperty("Authorization","Bearer "+connection.token);c.setRequestProperty("Accept-Encoding","identity");
            try{cancel.attach(c);}catch(Exception e){c.disconnect();cancel.detach(c);throw e;}return c;
        }
        private void checkStatus(HttpURLConnection c)throws Exception{
            int status=c.getResponseCode();
            if(status!=200){
                String detail="";
                if(c.getURL().getPath().contains("/api/mobile/sync/edit")||c.getURL().getPath().endsWith("/metadata")||c.getURL().getPath().contains("/organization"))try(InputStream in=c.getErrorStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                    if(in!=null){byte[] b=new byte[1024];int n;while((n=in.read(b))!=-1&&out.size()+n<=8192)out.write(b,0,n);detail=new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8)).optString("error","");}
                }catch(Exception ignored){}
                if(!detail.isEmpty())throw new Connection.HttpError(status,detail);
                throw new Connection.HttpError(status,status==401?"Pairing is no longer valid.":status==404?"Sync is no longer available. Start again.":status==409?"A file changed during sync. Start again.":status==413?"Selection is too large. Choose smaller folders.":"Connection service returned HTTP "+status+".");}
        }
        JSONObject json(String route,JSONObject body,int maxBytes,Cancel cancel)throws Exception{
            HttpURLConnection c=open(route,cancel,120000);try{
                c.setRequestProperty("Accept","application/json");
                if(body!=null){byte[] data=body.toString().getBytes(StandardCharsets.UTF_8);c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");c.setFixedLengthStreamingMode(data.length);try(OutputStream out=c.getOutputStream()){out.write(data);}}
                checkStatus(c);
                try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                    byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1){cancel.check();if(out.size()+n>maxBytes)throw new IOException("Catalog response is too large. Use a smaller selection.");out.write(b,0,n);}return new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));
                }
            }finally{cancel.detach(c);c.disconnect();}
        }
        public JSONObject get(String route,int maxBytes,Cancel cancel)throws Exception{return json(route,null,maxBytes,cancel);}
        public JSONObject post(String route,JSONObject body,int maxBytes,Cancel cancel)throws Exception{return json(route,body,maxBytes,cancel);}
        public void download(String route,File partial,OfflineStore.Ref ref,Cancel cancel,ByteProgress progress)throws Exception{
            HttpURLConnection c=open(route,cancel,12000);
            try{
                checkStatus(c);
                if(c.getContentLengthLong()!=ref.size||!("\""+ref.revision+"\"").equals(c.getHeaderField("ETag")))throw new IOException("File version mismatch.");
                try(InputStream in=c.getInputStream();FileOutputStream out=new FileOutputStream(partial)){
                    byte[] b=new byte[65536];int n;long written=0;
                    while((n=in.read(b))!=-1){cancel.check();written+=n;if(written>ref.size)throw new IOException("File is larger than expected.");out.write(b,0,n);progress.bytes(n);}
                    if(written!=ref.size)throw new IOException("Incomplete transfer.");
                    out.getFD().sync();
                }
            }finally{cancel.detach(c);c.disconnect();}
        }
    }
    static final class Result {final OfflineStore.Snapshot snapshot;final long transferred,reused;Result(OfflineStore.Snapshot s,long t,long r){snapshot=s;transferred=t;reused=r;}}
    static String enc(String s)throws Exception{return URLEncoder.encode(s,"UTF-8");}
    static JSONObject selection(boolean all,Collection<String> folders)throws JSONException{
        return selection(all,folders,Collections.emptySet(),Collections.emptySet(),Collections.emptySet());
    }
    static JSONObject selection(boolean all,Collection<String> folders,Collection<String> items,Collection<String> excludeFolders,Collection<String> excludeItems)throws JSONException{
        return new JSONObject().put("all",all).put("folders",new JSONArray(folders)).put("items",new JSONArray(items)).put("excludeFolders",new JSONArray(excludeFolders)).put("excludeItems",new JSONArray(excludeItems));
    }
    static Result sync(Transport transport,OfflineStore store,JSONObject selection,Cancel cancel,Progress progress)throws Exception{
        String base="/api/mobile/sync/";
        JSONObject plan=transport.post(base+"plan",selection,4*1024*1024,cancel);
        String planId=plan.getString("planId");if(!planId.matches("[a-f0-9]{48}"))throw new IOException("Invalid sync plan.");
        int total=plan.getInt("total");if(total<0||total>OfflineStore.MAX_ITEMS)throw new IOException("Too many media items selected.");
        JSONArray folders=plan.getJSONArray("folders"),rows=new JSONArray();Set<String> ids=new HashSet<>();Set<String> seenFiles=new HashSet<>();
        long[] transferred={0},reused={0};int completed=0,skipped=0;long jsonSize=folders.toString().getBytes(StandardCharsets.UTF_8).length+1024;
        progress.update(0,total,0,0,0);
        while(completed<total){
            cancel.check();
            JSONObject page=transport.get(base+"page?plan="+planId+"&offset="+completed,16*1024*1024,cancel);
            JSONArray items=page.getJSONArray("rows"),bad=page.getJSONArray("skipped");int next=page.getInt("next");
            if(page.getInt("total")!=total||next<=completed||next>total||next-completed!=items.length()+bad.length()||next-completed>20)throw new IOException("Invalid catalog page.");
            for(int i=0;i<bad.length();i++){String id=bad.getString(i);if(!OfflineStore.id(id)||!ids.add(id))throw new IOException("Duplicate media ID.");skipped++;completed++;}
            for(int i=0;i<items.length();i++){
                cancel.check();
                JSONObject row=items.getJSONObject(i),meta=row.getJSONObject("item"),files=row.getJSONObject("files");String id=meta.getString("id");
                if(!OfflineStore.id(id)||!ids.add(id)||!files.has("media"))throw new IOException("Invalid media item.");
                meta.getJSONArray("folders");meta.getJSONArray("tags");
                JSONObject refs=new JSONObject();
                for(String variant:Arrays.asList("media","thumb","poster")){
                    if(!files.has(variant))continue;
                    OfflineStore.Ref ref=new OfflineStore.Ref(id,files.getJSONObject(variant));refs.put(variant,files.getJSONObject(variant));
                    if(!seenFiles.add(ref.name))continue; // original and thumbnail may be identical
                    if(store.complete(ref)){reused[0]+=ref.size;continue;}
                    if(ref.size>Math.max(0,store.freeBytes()-OfflineStore.RESERVE))throw new IOException("Not enough free storage. Existing offline copy is retained.");
                    File partial=new File(store.media,ref.name+".part");if(partial.exists())partial.delete();
                    final int done=completed,missing=skipped;
                    try{
                        transport.download(base+"file?plan="+planId+"&id="+enc(id)+"&variant="+variant+"&revision="+ref.revision,partial,ref,cancel,n->{transferred[0]+=n;progress.update(done,total,transferred[0],reused[0],missing);});
                        cancel.check();store.finalizeFile(partial,ref);
                    }finally{if(partial.exists())partial.delete();}
                }
                meta.put("offlineFiles",refs);jsonSize+=meta.toString().getBytes(StandardCharsets.UTF_8).length+1;if(jsonSize>OfflineStore.MAX_JSON)throw new IOException("Offline catalog exceeds 32 MiB. Use a smaller selection.");rows.put(meta);completed++;progress.update(completed,total,transferred[0],reused[0],skipped);
            }
            if(completed!=next)throw new IOException("Incomplete catalog.");
            progress.update(completed,total,transferred[0],reused[0],skipped);
        }
        cancel.check();
        JSONObject old=store.document();
        if(old!=null){
            Set<String> excluded=new HashSet<>();JSONArray ex=selection.optJSONArray("excludeItems");
            if(ex!=null)for(int i=0;i<ex.length();i++)excluded.add(ex.getString(i));
            boolean retainedRestored=false;Set<String> downloaded=new HashSet<>();for(int i=0;i<rows.length();i++)downloaded.add(rows.getJSONObject(i).getString("id"));JSONArray previous=old.getJSONArray("items");
            for(int i=0;i<previous.length();i++){JSONObject row=previous.getJSONObject(i);String id=row.getString("id");
                if(row.optBoolean("localRestored")&&!downloaded.contains(id)&&!excluded.contains(id)){
                    if(rows.length()>=OfflineStore.MAX_ITEMS)throw new IOException("Offline catalog exceeds the item limit.");
                    rows.put(row);retainedRestored=true;
                }
            }
            if(retainedRestored)folders=LocalTrashStore.mergedFolders(old.getJSONArray("folders"),folders);
        }
        JSONObject snapshot=new JSONObject().put("schema",1).put("deviceId",store.deviceId).put("time",System.currentTimeMillis()).put("skipped",skipped).put("folders",folders).put("items",rows);
        OfflineStore.Snapshot s=store.commit(snapshot);
        return new Result(s,transferred[0],reused[0]);
    }
}
