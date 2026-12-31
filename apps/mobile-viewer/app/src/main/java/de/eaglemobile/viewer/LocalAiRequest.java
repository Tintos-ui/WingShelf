package de.eaglemobile.viewer;

import org.json.JSONException;
import org.json.JSONObject;

/** Construct only explicit inputs. Never forward a server object or the viewer state. */
final class LocalAiRequest {
    static JSONObject inspect(JSONObject model)throws JSONException {
        String name=model.getString("name"),digest=model.getString("digest");
        if(!name.matches("[a-zA-Z0-9][a-zA-Z0-9_./:-]{0,159}")||name.contains("..")||
                name.toLowerCase(java.util.Locale.ROOT).contains("cloud")||!digest.matches("[a-f0-9]{64}"))
            throw new IllegalArgumentException();
        return new JSONObject().put("op","inspect").put("name",name).put("digest",digest);
    }
    static JSONObject chat(JSONObject model,String prompt)throws JSONException {
        if(prompt.trim().isEmpty()||prompt.length()>4096)throw new IllegalArgumentException();
        return inspect(model).put("op","chat").put("text",prompt);
    }
    static JSONObject preview(String id)throws JSONException {
        if(!id.matches("[a-zA-Z0-9_-]{1,100}"))throw new IllegalArgumentException();
        return new JSONObject().put("op","preview").put("id",id);
    }
    static JSONObject suggest(JSONObject model,String id,String revision)throws JSONException {
        if(!revision.matches("[a-f0-9]{64}"))throw new IllegalArgumentException();
        return inspect(model).put("op","suggest").put("id",preview(id).getString("id"))
            .put("revision",revision).put("reviewed",true);
    }

    /** Activity thread only. Unreviewed entries have no authority to start inference. */
    static final class Queue {
        private final String[] ids,revisions,results;
        private final boolean[] skipped;
        Queue(org.json.JSONArray selection)throws JSONException {
            int size=selection.length();
            if(size<2||size>4)throw new IllegalArgumentException();
            ids=new String[size];revisions=new String[size];results=new String[size];skipped=new boolean[size];
            java.util.Set<String> seen=new java.util.HashSet<>();
            for(int i=0;i<size;i++){
                if(!(selection.get(i) instanceof String))throw new IllegalArgumentException();
                ids[i]=preview(selection.getString(i)).getString("id");
                if(!seen.add(ids[i]))throw new IllegalArgumentException();
            }
        }
        int size(){return ids.length;}
        String id(int i){return ids[i];}
        String result(int i){return results[i];}
        int pending(){
            for(int i=0;i<size();i++)if(!skipped[i]&&results[i]==null&&revisions[i]==null)return i;
            return -1;
        }
        void review(int i,String revision){
            if(i<0||i!=pending()||!revision.matches("[a-f0-9]{64}"))throw new IllegalStateException();
            revisions[i]=revision;
        }
        void skip(int i){
            if(i<0||i!=pending())throw new IllegalStateException();
            omit(i);
        }
        void omit(int i){
            if(results[i]!=null||revisions[i]!=null)throw new IllegalStateException();
            skipped[i]=true;
        }
        boolean approved(int i){return revisions[i]!=null;}
        int count(){
            int n=0;
            for(String revision:revisions)if(revision!=null)n++;
            return n;
        }
        int next(){
            if(pending()==-1)for(int i=0;i<size();i++)if(revisions[i]!=null)return i;
            return -1;
        }
        JSONObject request(JSONObject model)throws JSONException {
            int i=next();
            if(i<0)throw new IllegalStateException();
            return suggest(model,ids[i],revisions[i]);
        }
        void complete(int i,String text){
            if(i<0||i!=next()||text==null)throw new IllegalStateException();
            results[i]=text;revisions[i]=null;
        }
        void pause(){java.util.Arrays.fill(revisions,null);}
    }
}
