package de.eaglemobile.viewer;
import org.json.JSONObject;
public class LocalAiRequestTest {
    public static void main(String[] args)throws Exception {
        String hash=new String(new char[64]).replace('\0','b');
        JSONObject model=new JSONObject().put("name","example:latest").put("digest",hash).put("privateField","secret");
        JSONObject ask=LocalAiRequest.chat(model,"Test");
        if(ask.length()!=4||ask.has("id")||ask.has("privateField"))throw new AssertionError();
        JSONObject item=LocalAiRequest.suggest(model,"PHOTO",hash);
        if(item.has("poster")||item.has("text")||!item.getBoolean("reviewed")||!item.getString("id").equals("PHOTO"))throw new AssertionError();
        for(String invalid:new String[]{"","../photo","https://example.org/","a b"}){
            try{LocalAiRequest.suggest(model,invalid,hash);throw new AssertionError();}catch(IllegalArgumentException expected){}
        }
        try{LocalAiRequest.chat(model,"  ");throw new AssertionError();}catch(IllegalArgumentException expected){}
        try{LocalAiRequest.inspect(model.put("digest","bad"));throw new AssertionError();}catch(IllegalArgumentException expected){}
    }
}
