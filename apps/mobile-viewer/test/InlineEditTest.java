package de.eaglemobile.viewer;
import org.json.*;
import java.nio.file.*;
import java.io.File;
import java.util.*;

public final class InlineEditTest {
    static JSONObject action(String field,Object observed,Object value)throws Exception{
        return new JSONObject().put("kind","inline-edit").put("ids",new JSONArray().put("ITEM")).put("requestId","1").put("label","Demo").put("field",field).put("observed",observed).put("value",value);
    }
    static void reject(JSONObject req)throws Exception{
        try{InlineEdit.parse(req);throw new AssertionError("Invalid request accepted");}catch(AssertionError e){throw e;}catch(Exception expected){}
    }
    public static void main(String[] args)throws Exception{
        Path temp=Files.createTempDirectory("ws-inline-");
        try {
            EditJournal j=new EditJournal(temp.toFile(),"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
            InlineEdit rating=InlineEdit.parse(action("rating",2,4));j.stage(rating.id,rating.observed,rating.desired);
            InlineEdit tags=InlineEdit.parse(action("tags",new JSONArray().put("Nature"),new JSONArray().put("Nature").put("Landscape")));j.stage(tags.id,tags.observed,tags.desired);
            InlineEdit rating2=InlineEdit.parse(action("rating",4,5));j.stage(rating2.id,rating2.observed,rating2.desired);
            JSONObject e=j.entry("ITEM");assert e.getJSONObject("base").getInt("rating")==2;
            assert e.getJSONObject("patch").getInt("rating")==5;assert e.getJSONObject("patch").getJSONArray("tags").length()==2;
            assert !e.getJSONObject("patch").has("name");
            InlineEdit name=InlineEdit.parse(action("name","Demo","New title"));j.stage(name.id,name.observed,name.desired);
            assert j.entry("ITEM").getJSONObject("patch").getString("name").equals("New title");
            InlineEdit undo=InlineEdit.parse(action("rating",5,2));j.stage(undo.id,undo.observed,undo.desired);
            assert !j.entry("ITEM").getJSONObject("patch").has("rating");
            assert new EditJournal(temp.toFile(),"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa").count()==1;
            reject(action("delete","",true));reject(action("rating",2,6));reject(action("rating",2,1.3));reject(action("name","Demo","../bad"));reject(action("name","Demo","CON"));reject(action("url","","javascript:bad()"));
            reject(action("tags",new JSONArray(),new JSONArray().put("A").put("A")));reject(action("folders",new JSONArray(),new JSONArray().put("../bad")));
            reject(action("annotation","before","after").put("ids",new JSONArray().put("ITEM").put("OTHER")));
            System.out.println("InlineEditTest passed: durable single-field staging, original baselines, undo and input validation.");
        } finally {try(java.util.stream.Stream<Path> paths=Files.walk(temp)){for(Path p:(Iterable<Path>)paths.sorted(Comparator.reverseOrder())::iterator)Files.deleteIfExists(p);}}
    }
}
