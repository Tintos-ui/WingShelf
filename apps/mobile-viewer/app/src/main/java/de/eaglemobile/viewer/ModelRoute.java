package de.eaglemobile.viewer;

import java.io.IOException;
import java.util.*;
import org.json.*;

/** One authenticated connection, one selected model. A role never grants data access. */
final class ModelRoute {
    enum Role { VISION, CHAT, WRITING, TEXT_EMBEDDING }
    static final String PROTOCOL="vision-link/1";
    private final Map<String,String> eligible=new LinkedHashMap<>();
    private String model,digest;

    ModelRoute(JSONArray list)throws Exception{
        require(list.length()<=12);
        for(int i=0;i<list.length();i++){
            JSONObject item=list.getJSONObject(i);
            validate(item);
            String name=item.getString("name");
            require(!eligible.containsKey(name));
            eligible.put(name,item.getString("digest"));
        }
    }
    private static void require(boolean ok)throws IOException{
        if(!ok)throw new IOException("Model is not available for this operation");
    }
    private static void validate(JSONObject m)throws Exception{
        require(m.length()==2&&m.get("name") instanceof String&&m.get("digest") instanceof String);
        LocalAiRequest.inspect(m);
    }
    JSONObject select(Role role,JSONObject choice)throws Exception{
        require(role==Role.VISION&&model==null);
        validate(choice);
        String name=choice.getString("name"),pin=choice.getString("digest");
        require(pin.equals(eligible.get(name)));
        model=name;digest=pin;
        return selected(role);
    }
    JSONObject selected(Role role)throws Exception{
        require(role==Role.VISION&&model!=null);
        return new JSONObject().put("name",model).put("digest",digest);
    }
}
