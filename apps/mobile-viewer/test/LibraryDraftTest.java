package de.eaglemobile.viewer;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;

public class LibraryDraftTest {
    interface Action {void run()throws Exception;}
    static void reject(Action action)throws Exception{
        try{action.run();throw new AssertionError("Expected context rejection");}
        catch(IllegalArgumentException|IllegalStateException|IOException expected){}
    }
    static final String LIB="a".repeat(64),REV="b".repeat(64),OTHER="c".repeat(64);

    static final String QUESTION="Which source mentions the lake?";
    static JSONObject item(OfflineStore store,String id,String mime,String title,String note,String tag)throws Exception{
        byte[] bytes={1,2,3};
        Files.write(new File(store.media,id+"-"+REV+".bin").toPath(),bytes);
        JSONObject ref=new JSONObject().put("revision",REV).put("size",bytes.length).put("type",mime);
        return new JSONObject().put("id",id).put("name",title).put("annotation",note)
            .put("url","https://private.example/path").put("tags",new JSONArray().put(tag))
            .put("offlineFiles",new JSONObject().put("media",ref));
    }
    static JSONObject doc(JSONArray rows)throws Exception{
        return new JSONObject().put("schema",1).put("time",1).put("deviceId",LIB)
            .put("items",rows).put("folders",new JSONArray());
    }
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("chat-fixture");
        OfflineStore store=new OfflineStore(root.resolve("offline").toFile(),LIB);
        LocalTrashStore trash=new LocalTrashStore(root.resolve("trash").toFile(),LIB);
        JSONArray rows=new JSONArray()
            .put(item(store,"PRIVATE_A","image/png","Night","lake scene","teal"))
            .put(item(store,"PRIVATE_B","video/mp4","Lake","fog","blue"))
            .put(item(store,"PRIVATE_C","image/gif","Loop","neutral","lake"))
            .put(item(store,"HIDDEN","image/png","Lake","hidden","blue"))
            .put(item(store,"OLD","image/png","Lake","restored","blue").put("localRestored",true))
            .put(item(store,"OTHER","image/png","Other","ignored","blue"));
        store.commit(doc(rows).put("localLibrary",true));
        trash.storage.commit(doc(new JSONArray()).put("hidden",new JSONArray().put("HIDDEN")).put("localTrash",true));
        LibraryDraft c=new LibraryDraft(store,trash);
        assert c.search("lake",2).size()==2;
        assert c.search("LAKE",8).size()==3;
        assert c.search("lake",1).get(0).id.equals("PRIVATE_B");
        assert c.search("missing",8).isEmpty();
        reject(()->c.search("",0));
        reject(()->c.search("",9));
        assert c.cached()&&c.available==4;
        assert c.search("night teal",8).size()==1;
        assert c.search("hidden",8).isEmpty()&&c.search("restored",8).isEmpty();
        assert c.search("private.example",8).isEmpty();
        LibraryDraft.Source a=c.search("PRIVATE_A",8).get(0);
        LibraryDraft.Source b=c.search("PRIVATE_B",8).get(0);
        reject(()->c.preview(QUESTION));
        reject(()->c.include(a,false,false,false));
        c.include(a,false,true,false);
        reject(()->c.include(a,true,false,false));
        c.include(b,true,false,true);
        String text=c.preview(QUESTION);
        assert text.contains("S1\nDescription · lake scene")&&text.contains("S2\nTitle · Lake\nTags · blue");
        for(String hidden:new String[]{"PRIVATE_A","private.example","Night","teal","fog",REV,LIB})assert !text.contains(hidden);
        c.remove(0);assert !c.preview(QUESTION).contains("S2");
        reject(()->c.preview(" "));
        reject(()->c.preview("Q".repeat(801)));
        LibraryDraft other=new LibraryDraft(store,trash);
        reject(()->other.include(a,true,false,false));
        assert other.quotes().isEmpty();
        LocalTrashStore wrong=new LocalTrashStore(root.resolve("trash").toFile(),OTHER);
        reject(()->new LibraryDraft(store,wrong));
        trash.storage.commit(doc(new JSONArray()).put("hidden",new JSONArray().put("PRIVATE_B")).put("localTrash",true));
        reject(()->c.preview(QUESTION));
        reject(()->c.search("",8));
        LibraryDraft changed=new LibraryDraft(store,trash);
        assert changed.search("PRIVATE_B",8).isEmpty();
        changed.include(changed.search("PRIVATE_A",1).get(0),true,true,true);
        store.commit(doc(rows).put("localLibrary",true).put("time",12));
        reject(()->changed.preview(QUESTION));
        c.discard();assert !c.cached()&&c.quotes().isEmpty();
        OfflineStore eagle=new OfflineStore(root.resolve("download").toFile(),LIB);eagle.commit(doc(new JSONArray().put(item(eagle,"REMOTE","image/png","Lake","fog","blue"))));
        reject(()->new LibraryDraft(eagle,trash));
        System.out.println("Local metadata matches, explicit excerpts, deduplication, stale scope and discard passed");
    }
}
