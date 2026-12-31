package de.eaglemobile.viewer;
import org.json.JSONObject;
public class LocalAiRequestTest {
    public static void main(String[] args)throws Exception {
        String hash=new String(new char[64]).replace('\0','b');
        JSONObject model=new JSONObject().put("name","example:latest").put("digest",hash).put("privateField","secret");
        org.json.JSONArray ids=new org.json.JSONArray().put("A").put("B").put("C");
        LocalAiRequest.Queue queue=new LocalAiRequest.Queue(ids);
        for(String bad:new String[]{"[]","[1,2]","['A','A']","['A','../B']","['A']","['A','B','C','D','E']"}){
            try{new LocalAiRequest.Queue(new org.json.JSONArray(bad));throw new AssertionError();}catch(IllegalArgumentException expected){}
        }
        if(queue.next()!=-1)throw new AssertionError();
        queue.review(0,hash);queue.skip(1);queue.review(2,hash);
        if(queue.count()!=2||queue.next()!=0)throw new AssertionError();
        JSONObject first=queue.request(model);
        if(!first.getString("id").equals("A")||!first.getString("revision").equals(hash)||first.has("ids"))throw new AssertionError();
        queue.complete(0,"reviewed");
        if(queue.next()!=2)throw new AssertionError();
        queue.pause();
        if(queue.count()!=0||queue.pending()!=2||!"reviewed".equals(queue.result(0)))throw new AssertionError();
        try{queue.request(model);throw new AssertionError();}catch(IllegalStateException expected){}
        try{queue.complete(2,"late");throw new AssertionError();}catch(IllegalStateException expected){}
        queue.review(2,hash.replace('b','c'));
        if(queue.request(model).getString("revision").equals(hash))throw new AssertionError();
        queue.complete(2,"done");
        if(queue.pending()!=-1||queue.next()!=-1)throw new AssertionError();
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
