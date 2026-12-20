package de.eaglemobile.viewer;

import org.json.*;
import java.util.*;

/** Validates only the single field submitted by an explicit viewer gesture.
 * The original value is the user's observed baseline, not a later server
 * fetch; the sync journal retains its earliest baseline across edits. */
final class InlineEdit {
    final String id, field, requestId;
    final JSONObject observed, desired;
    private InlineEdit(String id,String field,String requestId,JSONObject observed,JSONObject desired){
        this.id=id;this.field=field;this.requestId=requestId;this.observed=observed;this.desired=desired;
    }
    static InlineEdit parse(JSONObject request)throws Exception{
        if(!"inline-edit".equals(request.optString("kind")))throw new Exception("Invalid edit request.");
        JSONArray ids=request.getJSONArray("ids");String id=ids.getString(0),field=request.getString("field"),requestId=request.getString("requestId");
        if(ids.length()!=1||!OfflineStore.id(id)||!Arrays.asList(EditJournal.FIELDS).contains(field)||!requestId.matches("[0-9]{1,16}"))throw new Exception("Invalid edit request.");
        Object base=request.get("observed"),value=request.get("value");
        validateType(field,base,false);validateType(field,value,true);
        String label=request.optString("label",id);if(label.length()>240)label=label.substring(0,240);
        JSONObject observed=new JSONObject().put("name",label).put(field,base);
        return new InlineEdit(id,field,requestId,observed,new JSONObject().put(field,value));
    }
    private static void validateType(String field,Object value,boolean desired)throws Exception{
        if("rating".equals(field)){
            if(!(value instanceof Number)||((Number)value).doubleValue()!=((Number)value).intValue()||((Number)value).intValue()<0||((Number)value).intValue()>5)throw new Exception("Rating must be 0–5.");return;
        }
        if("tags".equals(field)||"folders".equals(field)){
            if(!(value instanceof JSONArray))throw new Exception("Invalid selection.");
            JSONArray a=(JSONArray)value;if(a.length()>500)throw new Exception("Too many tags or folders.");
            Set<String> seen=new HashSet<>();
            for(int i=0;i<a.length();i++){
                Object v=a.get(i);if(!(v instanceof String)||((String)v).isEmpty()||((String)v).length()>256||("folders".equals(field)&&!OfflineStore.id((String)v))||!seen.add((String)v))throw new Exception("Invalid tag or folder.");
            }return;
        }
        if(!(value instanceof String))throw new Exception("Invalid text.");
        String s=(String)value;
        int limit="name".equals(field)?240:"url".equals(field)?4096:65536;
        if(s.length()>(desired?limit:Math.max(limit,262144)))throw new Exception("Text is too long.");
        if(!desired)return;
        if("name".equals(field)&&(s.trim().isEmpty()||!s.equals(s.trim())||s.matches(".*[\\\\/:*?\"<>|\\p{Cntrl}].*")||s.endsWith(".")||s.matches("(?i)^(con|prn|aux|nul|com[1-9]|lpt[1-9])(?:\\..*)?$")))throw new Exception("Enter a valid filename without path characters.");
        if("url".equals(field)&&!s.isEmpty()&&!s.matches("(?i)^https?://[^\\s]+$"))throw new Exception("Enter an HTTP or HTTPS source link.");
    }
}
