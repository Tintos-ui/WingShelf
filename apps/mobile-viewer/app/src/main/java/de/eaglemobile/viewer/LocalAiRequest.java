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
}
