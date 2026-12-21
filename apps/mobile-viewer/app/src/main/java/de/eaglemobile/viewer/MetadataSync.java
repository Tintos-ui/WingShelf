package de.eaglemobile.viewer;

import org.json.*;
import java.util.*;
import java.io.IOException;

final class MetadataSync {
    static final String PREFIX="/api/mobile/sync/";
    static final class Result {int sent,conflicts,pulled;String warning="";}
    static Result run(SyncClient.Transport transport,EditJournal journal,OfflineStore store,boolean allowWrite,SyncClient.Cancel cancel)throws Exception{
        return run(transport,journal,store,allowWrite,cancel,()->{});
    }
    // The durable journal is exclusively owned by the push phase. The subsequent
    // read-only pull can run while new edits are staged for the next sync.
    static Result run(SyncClient.Transport transport,EditJournal journal,OfflineStore store,boolean allowWrite,SyncClient.Cancel cancel,Runnable writesFinished)throws Exception{
        Result r=new Result();
        if(allowWrite){
            Map<String,JSONObject> saved=new LinkedHashMap<>();
            for(String id:journal.ids()){
                cancel.check();JSONObject e=journal.entry(id);if(e==null||e.has("conflict"))continue;
                JSONObject response;
                try{response=transport.post(PREFIX+"edit",new JSONObject().put("id",id).put("base",e.getJSONObject("base")).put("patch",e.getJSONObject("patch")),1024*1024,cancel);}
                catch(Connection.HttpError ex){
                    if(ex.status==401)throw ex;
                    // Permission, deleted item or server-side validation can be resolved
                    // later; keep the exact local draft and continue with other items.
                    r.warning=ex.getMessage();journal.failed(id,r.warning);if(ex.status>=500||ex.status==429)break;continue;
                }
                String status=response.getString("status");
                if("conflict".equals(status)){journal.conflict(id,response);r.conflicts++;}
                else if("saved".equals(status)){
                    // Update the immutable offline catalog before acknowledging.
                    // A crash before acknowledgement safely retries the same patch.
                    saved.put(id,response.getJSONObject("current"));
                }else throw new IOException("Unexpected edit response.");
            }
            if(!saved.isEmpty()){
                if(store!=null)store.updateMetadata(saved,null);
                journal.acknowledgeAll(saved.keySet());r.sent=saved.size();
            }
        }else if(journal.count()>0)r.warning="Editing is disabled on Eagle. Local changes are retained.";
        writesFinished.run();
        if(store!=null&&store.current!=null){
            List<String> ids=new ArrayList<>(store.current.index.keySet());Collections.sort(ids);
            Map<String,JSONObject> fresh=new HashMap<>();JSONArray folders=null;
            for(int i=0;i<ids.size();i+=100){
                cancel.check();
                List<String> batch=ids.subList(i,Math.min(ids.size(),i+100));
                JSONObject body=new JSONObject().put("ids",new JSONArray(batch)).put("refresh",i==0).put("folders",i==0);
                JSONObject result=transport.post(PREFIX+"metadata",body,24*1024*1024,cancel);
                if(i==0)folders=result.getJSONArray("folders");
                JSONArray rows=result.getJSONArray("items");Set<String> expected=new HashSet<>(batch);
                for(int j=0;j<rows.length();j++){JSONObject row=rows.getJSONObject(j);String id=row.getString("id");if(!expected.remove(id))throw new IOException("Unexpected metadata response.");fresh.put(id,row);}
            }
            cancel.check();r.pulled=store.updateMetadata(fresh,folders);
        }
        return r;
    }
}
