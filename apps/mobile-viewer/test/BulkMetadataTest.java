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
            String first=ids.getString(0),second=ids.getString(1);
            for(String field:new String[]{"annotation","url"}){
                String existing=field.equals("url")?"https://example.test/first":"Green";
                String note=field.equals("url")?"https://example.test/new":"Field note";
                BulkMetadata.applyReviewed(store,request(store,new JSONArray().put(first),field,"replace",existing));
                reject(store,request(store,ids,field,"clear",""));
                JSONObject fill=request(store,new JSONArray().put(second),field,"fill",note);
                reject(store,request(store,new JSONArray().put(second).put(first),field,"fill",note));
                reject(store,request(store,ids,field,"fill",note).put("libraryKey","foreign"));
                assert store.row(second).getString(field).isEmpty();
                BulkMetadata.Undo filled=BulkMetadata.applyReviewed(store,fill);
                assert filled.count()==1 && store.row(second).getString(field).equals(note);
                assert store.row(first).getString(field).equals(existing);
                reject(store,fill);
                if(field.equals("annotation")){
                    reject(store,request(store,ids,field,"append",note));
                    reject(store,request(store,ids,field,"append",OfflineSyncTest.repeat("z",65536)));
                    BulkMetadata.Undo appended=BulkMetadata.applyReviewed(store,request(store,ids,field,"append","Sentinel"));
                    assert appended.count()==2 && store.row(first).getString(field).equals("Green\nSentinel");
                    appended.restore(store);
                    assert store.row(first).getString(field).equals(existing);
                }else{
                    reject(store,request(store,ids,field,"append",note));
                    filled.restore(store);
                    assert store.row(second).getString(field).isEmpty();
                }
                if(field.equals("url"))
                    BulkMetadata.applyReviewed(store,request(store,new JSONArray().put(second),field,"fill",note));
                reject(store,request(store,ids,field,"replace",""));
                reject(store,request(store,ids,field,"clear",note));
                reject(store,request(store,ids,"rating","clear",""));
                JSONObject clear=request(store,ids,field,"clear","");
                reject(store,request(store,ids,field,"clear","").put("libraryKey","foreign"));
                BulkMetadata.Undo cleared=BulkMetadata.applyReviewed(store,clear);
                assert cleared.count()==2 && store.row(first).getString(field).isEmpty()
                        && store.row(second).getString(field).isEmpty();
                reject(store,clear);
                cleared.restore(store);
                assert store.row(first).getString(field).equals(existing) && store.row(second).getString(field).equals(note);
            }
            String title=store.row(first).getString("name");
            String otherTitle=store.row(second).getString("name");
            JSONArray onlyFirst=new JSONArray().put(first);
            reject(store,request(store,onlyFirst,"name","sequence",new JSONArray().put(otherTitle.toUpperCase(java.util.Locale.ROOT))));
            reject(store,request(store,ids,"name","sequence",new JSONArray().put("Café").put("Cafe\u0301")));
            reject(store,request(store,onlyFirst,"name","sequence",new JSONArray().put("\u00a0"+otherTitle+"\ufeff")));
            BulkMetadata.Undo swap=BulkMetadata.applyReviewed(store,request(store,ids,"name","sequence",new JSONArray().put(otherTitle).put(title)));
            assert store.row(first).getString("name").equals(otherTitle);
            assert store.row(second).getString("name").equals(title);
            swap.restore(store);
            assert title.equals(store.row(first).getString("name"))&&otherTitle.equals(store.row(second).getString("name"));
            reject(store,request(store,new JSONArray(),"rating","replace",2));
            reject(store,request(store,ids,"rating","replace",0));
            for(String field:new String[]{"name","tags","annotation","url","rating","folders"}){
                String mode=field.equals("name")?"sequence":field.equals("tags")||field.equals("folders")?"add":"replace";
                Object value=field.equals("name")?new JSONArray().put("A").put("B"):
                    field.equals("tags")?new JSONArray().put("Nature"):field.equals("folders")?shared:
                    field.equals("rating")?3:field.equals("url")?"https://demo.example/":"Text";
                String old=store.row(first).get(field).toString();
                String tags=store.document().getJSONArray("savedTags").toString();
                BulkMetadata.Undo undo=BulkMetadata.applyReviewed(store,request(store,ids,field,mode,value));
                assert undo.count()==2&&undo.matches(store);
                assert !old.equals(store.row(first).get(field).toString());
                OfflineStore other=LocalLibrary.storage(root,LocalLibrary.create(root,"Other","").deviceId);
                assert !undo.matches(other);
                try{undo.restore(other);throw new AssertionError("Wrong library accepted");}catch(java.io.IOException expected){}
                undo.restore(store);
                assert !undo.matches(store);
                assert old.equals(store.row(first).get(field).toString());
                assert tags.equals(store.document().getJSONArray("savedTags").toString());
                try{undo.restore(store);throw new AssertionError("Replayed");}catch(java.io.IOException expected){}
            }
            assert title.equals(store.row(first).getString("name"));
            LocalLibrary.edit(store,first,new JSONObject().put("rating",3));
            BulkMetadata.Undo partial=BulkMetadata.applyReviewed(store,request(store,ids,"rating","replace",3));
            assert partial.count()==1;
            partial.restore(store);
            assert store.row(first).getInt("rating")==3&&store.row(second).getInt("rating")==0;
            BulkMetadata.Undo expired=BulkMetadata.applyReviewed(store,request(store,ids,"rating","replace",1));
            OfflineStore writer=LocalLibrary.storage(root,library.deviceId);
            LocalLibrary.edit(writer,first,new JSONObject().put("rating",4));
            try{expired.restore(store);throw new AssertionError("Disk conflict ignored");}catch(java.io.IOException expected){}
            assert !expired.matches(store):"Conflicting receipt still offered";
            assert LocalLibrary.storage(root,library.deviceId).row(first).getInt("rating")==4;
            BulkMetadata.Undo pruned=BulkMetadata.applyReviewed(writer,request(writer,ids,"rating","replace",2));
            OfflineStore newer=LocalLibrary.storage(root,library.deviceId);
            LocalLibrary.edit(newer,first,new JSONObject().put("rating",5));
            LocalLibrary.edit(newer,second,new JSONObject().put("rating",4));
            assert !writer.current.file.exists();
            try{pruned.restore(writer);throw new AssertionError("Pruned revision accepted");}catch(java.io.IOException expected){}
            assert !pruned.matches(writer):"Pruned receipt still offered";
            store=newer;
            assert !expired.matches(store);
            BulkMetadata.apply(store,request(store,ids,"rating","replace",0));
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
