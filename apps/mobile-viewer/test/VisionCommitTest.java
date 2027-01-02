package de.eaglemobile.viewer;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;

public class VisionCommitTest {
    static void refuses(RunnableWithException work)throws Exception{
        try{work.run();throw new AssertionError("Invalid batch accepted");}catch(Exception expected){}
    }
    interface RunnableWithException{void run()throws Exception;}
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("ws-vision");
        try{
            OfflineStore store=LocalLibrary.storage(root.toFile(),LocalLibrary.create(root.toFile(),"Studio","").deviceId);
            OfflineStore other=LocalLibrary.storage(root.toFile(),LocalLibrary.create(root.toFile(),"Other","").deviceId);
            List<String> ids=new ArrayList<>();
            for(String name:new String[]{"forest.jpg","motion.gif"}){
                try(InputStream in=Files.newInputStream(Paths.get("plugins/mobile-connect/viewer/test/fixtures",name))){
                    ids.add(LocalLibrary.add(store,in,name,"",new JSONObject().put("tags",new JSONArray().put("Manual"))).getString("id"));
                }
            }
            String version=store.current.file.getName(),key=store.deviceId;
            Map<String,JSONObject> batch=new LinkedHashMap<>();
            String a=ids.get(0),b=ids.get(1);
            batch.put(a,new JSONObject().put("name","Forest Study").put("annotation","Trees").put("tags",new JSONArray().put("manual").put("Nature")));
            batch.put(b,new JSONObject().put("name","Bad/name"));
            refuses(()->BulkMetadata.vision(store,key,version,batch));
            assert version.equals(store.current.file.getName());
            refuses(()->BulkMetadata.vision(other,key,version,batch));
            batch.put(b,new JSONObject().put("url","https://invalid.example"));
            refuses(()->BulkMetadata.vision(store,key,version,batch));
            batch.put(b,new JSONObject().put("annotation","Motion"));
            String prior=LocalLibrary.document(store).getJSONArray("savedTags").toString();
            String original=LocalTrashStore.rows(LocalLibrary.document(store)).get(a).getString("name");
            BulkMetadata.Undo undo=BulkMetadata.vision(store,key,version,batch);
            assert undo.count()==2;
            Map<String,JSONObject> rows=LocalTrashStore.rows(LocalLibrary.document(store));
            assert rows.get(a).getJSONArray("tags").toString().equals("[\"Manual\",\"Nature\"]");
            assert rows.get(a).getString("name").equals("Forest Study");
            assert rows.get(b).getString("annotation").equals("Motion");
            refuses(()->BulkMetadata.vision(store,key,version,batch));
            refuses(()->undo.restore(other));
            undo.restore(store);
            rows=LocalTrashStore.rows(LocalLibrary.document(store));
            assert rows.get(a).getString("name").equals(original);
            assert rows.get(b).getString("annotation").isEmpty();
            assert rows.get(a).getJSONArray("tags").length()==1;
            assert prior.equals(LocalLibrary.document(store).getJSONArray("savedTags").toString());
            refuses(()->undo.restore(store));
        }finally{try(java.util.stream.Stream<Path> files=Files.walk(root)){files.sorted(Comparator.reverseOrder()).forEach(p->p.toFile().delete());}}
    }
}
