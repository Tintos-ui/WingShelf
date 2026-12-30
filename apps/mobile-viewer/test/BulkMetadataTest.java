package de.eaglemobile.viewer;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import org.json.JSONArray;
import org.json.JSONObject;

public final class BulkMetadataTest {
    static JSONObject request(OfflineStore store, JSONArray ids, String field, String mode, Object value) throws Exception {
        return new JSONObject().put("kind","bulk-metadata").put("libraryKey",store.deviceId)
                .put("version",store.current.file.getName()).put("ids",ids).put("field",field)
                .put("mode",mode).put("value",value);
    }
    static void reject(OfflineStore store, JSONObject request) {
        String old = store.current.file.getName();
        try {
            BulkMetadata.apply(store,request);
            throw new AssertionError("Invalid change accepted");
        } catch (Exception expected) {
            assert old.equals(store.current.file.getName());
        }
    }
    static String folder(OfflineStore store, String name) throws Exception {
        return LocalLibrary.command(store,new JSONObject().put("op","folder-create").put("name",name),false)
                .getJSONObject("operation").getString("id");
    }
    public static void main(String[] args) throws Exception {
        Path temp=Files.createTempDirectory("ws-bulk-");
        try {
            File root=temp.toFile();
            Connection library=LocalLibrary.create(root,"Collections","");
            OfflineStore store=LocalLibrary.storage(root,library.deviceId);
            String keep=folder(store,"Keep"), shared=folder(store,"Group");
            JSONArray ids=new JSONArray();
            for (String file : new String[]{"forest.jpg","motion.gif"}) {
                try(InputStream input=Files.newInputStream(Paths.get("plugins/mobile-connect/viewer/test/fixtures",file))){
                    JSONObject patch=new JSONObject().put("folders",new JSONArray().put(keep));
                    ids.put(LocalLibrary.add(store,input,file,"",patch).getString("id"));
                }
            }
            JSONObject stale=request(store,ids,"rating","replace",1);
            assert BulkMetadata.apply(store,request(store,ids,"folders","add",shared))==2;
            reject(store,stale);
            reject(store,request(store,ids,"rating","replace",9));
            reject(store,request(store,ids,"rating","replace",3.5));
            reject(store,request(store,ids,"folders","replace",shared));
            reject(store,request(store,ids,"folders","add","UNKNOWN"));
            reject(store,request(store,ids,"name","replace","Title"));
            reject(store,request(store,ids,"annotation","replace","  "));
            reject(store,request(store,ids,"url","replace","file:///etc/"));
            reject(store,request(store,ids,"rating","replace",5).put("libraryKey","other"));
            reject(store,request(store,new JSONArray().put(ids.getString(0)).put("missing"),"rating","replace",4));
            reject(store,request(store,new JSONArray().put(ids.getString(0)).put(ids.getString(0)),"rating","replace",4));
            for (int i=0; i<2; ++i) {
                JSONObject row=store.row(ids.getString(i));
                assert row.getInt("rating")==0;
                assert row.getJSONArray("folders").length()==2;
            }
            BulkMetadata.apply(store,request(store,ids,"folders","remove",shared));
            BulkMetadata.apply(store,request(store,ids,"url","replace","https://example.test/"));
            BulkMetadata.apply(store,request(store,ids,"annotation","replace","Field notes"));
            BulkMetadata.apply(store,request(store,ids,"rating","replace",4));
            reject(store,request(store,ids,"name","sequence",new JSONArray().put("Good").put("../invalid")));
            assert !"Good".equals(store.row(ids.getString(0)).getString("name"));
            reject(store,request(store,ids,"name","sequence",new JSONArray().put("Only one")));
            BulkMetadata.apply(store,request(store,ids,"name","sequence",new JSONArray().put("Trip 01").put("Trip 02")));
            BulkMetadata.apply(store,request(store,ids,"tags","add",new JSONArray().put("Trip")));
            OfflineStore restored=LocalLibrary.storage(root,library.deviceId);
            for (int i=0; i<2; ++i) {
                JSONObject row=restored.row(ids.getString(i));
                assert row.getInt("rating")==4;
                assert row.getString("name").equals("Trip 0"+(i+1));
                assert row.getJSONArray("tags").toList().contains("Trip");
                assert "Field notes".equals(row.getString("annotation"));
                assert "https://example.test/".equals(row.getString("url"));
                assert row.getJSONArray("folders").length()==1;
                assert keep.equals(row.getJSONArray("folders").getString(0));
            }
            System.out.println("BulkMetadataTest passed: atomic multi-edit, invalid inputs, stale scope, folder preservation and reopen.");
        } finally {
            try(java.util.stream.Stream<Path> paths=Files.walk(temp)){
                for(Path p:(Iterable<Path>)paths.sorted(Comparator.reverseOrder())::iterator)Files.deleteIfExists(p);
            }
        }
    }
}
