package de.eaglemobile.viewer;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import static de.eaglemobile.viewer.PeopleTest.refused;

public final class PeopleChangesTest {
    public static void main(String[] args)throws Exception {
        downloadedSubset();
        File file=new File(Files.createTempDirectory("labels-test").toFile(),"labels.json");
        People db=new People(file,"demo");
        db.create("North","Blue","a:r1");
        db.create("South","Green","b:r2");
        db.create("East","Yellow","c:r3");
        People.Group north=db.find("blue").get(0),south=db.find("green").get(0),east=db.find("yellow").get(0);
        db.toggle(south.id,"a:r1");
        db.bookmark(north.id,south.id,People.Match.BOTH);
        db.bookmark(east.id,south.id,People.Match.EXCEPT);
        db.bookmark(north.id,east.id,People.Match.EXCEPT);
        db.bookmark(south.id,east.id,People.Match.EXCEPT);
        db.bookmark(south.id,east.id,People.Match.EITHER);
        db.bookmark(east.id,north.id,People.Match.EITHER);
        byte[] before=Files.readAllBytes(file.toPath());
        refused(()->db.previewMerge(north.id,north.id));
        refused(()->db.previewMerge("unknown",south.id));
        People.Merge preview=db.previewMerge(north.id,south.id);
        assert preview.result.links.size()==2 && preview.removed==3;
        assert Arrays.equals(before,Files.readAllBytes(file.toPath()));
        People stale=new People(file,"demo");
        db.merge(preview);
        refused(()->db.merge(preview));
        refused(()->stale.merge(stale.previewMerge(north.id,south.id)));
        People reopened=new People(file,"demo");
        assert reopened.find("").size()==2;
        for(String name:List.of("north","blue","sOUTH","green")){
            People.Group group=reopened.find(name).get(0);
            assert group.id.equals(north.id) && group.links.equals(Set.of("a:r1","b:r2"));
        }
        assert reopened.rules().size()==3;
        assert reopened.rules().get(0).label(reopened).equals("East without North");
        assert reopened.rules().get(1).label(reopened).equals("North without East");
        assert reopened.combine(north.id,east.id,People.Match.EITHER).size()==3;
        db.undo();
        assert db.rules().size()==6 && db.find("").size()==3;
        assert db.find("blue").get(0).links.equals(Set.of("a:r1"));
        assert !db.canUndo();
        refused(()->db.move(south.id,null,"BLUE","",Set.of("a:r1")));
        refused(()->db.move(south.id,south.id,null,null,Set.of("a:r1")));
        refused(()->db.move(south.id,north.id,null,null,Set.of("a:r1","b:old")));
        refused(()->db.move(south.id,north.id,null,null,Set.of()));
        assert db.find("green").get(0).links.size()==2;
        db.move(south.id,north.id,null,null,Set.of("a:r1","b:r2"));
        assert db.find("green").get(0).links.isEmpty();
        assert db.find("blue").get(0).links.size()==2 && db.rules().size()==6;
        db.undo();
        db.move(south.id,null,"West","Sunset",Set.of("a:r1"));
        assert new People(file,"demo").find("SUNSET").get(0).links.equals(Set.of("a:r1"));
        assert db.find("south").get(0).links.equals(Set.of("b:r2"));
        assert db.find("north").get(0).links.equals(Set.of("a:r1"));
        db.undo();
        assert db.find("West").isEmpty() && db.find("south").get(0).links.size()==2;
        db.rename(north.id,"North","a,b,c,d,e,f,g,h");
        refused(()->db.previewMerge(north.id,south.id));
        db.undo();
        assert db.find("blue").size()==1;
    }

    private static void downloadedSubset()throws Exception{
        File root=Files.createTempDirectory("offline-people").toFile();
        String library="a".repeat(64),revision="b".repeat(64);
        OfflineStore store=new OfflineStore(root,library);
        byte[] original={71,73,70,56,57,97};
        File media=new File(store.media,"ITEM-"+revision+".bin");
        Files.write(media.toPath(),original);
        org.json.JSONObject ref=new org.json.JSONObject().put("revision",revision).put("size",original.length).put("type","image/gif");
        org.json.JSONObject item=new org.json.JSONObject().put("id","ITEM").put("name","Lake")
            .put("offlineFiles",new org.json.JSONObject().put("media",ref));
        org.json.JSONObject doc=new org.json.JSONObject().put("deviceId",library).put("schema",1).put("time",123L)
            .put("folders",new org.json.JSONArray()).put("items",new org.json.JSONArray().put(item));
        OfflineStore.Snapshot snapshot=store.commit(doc);
        byte[] before=Files.readAllBytes(snapshot.file.toPath());
        File labels=new File(store.root,"people/labels.json");
        store.withDeviceLabels(snapshot,()->new People(labels,library).create("Orbit","Ring","ITEM:"+revision));
        assert Arrays.equals(before,Files.readAllBytes(snapshot.file.toPath()));
        assert Arrays.equals(original,Files.readAllBytes(media.toPath()));
        assert !store.document().toString().contains("Orbit");
        assert new People(labels,library).find("Ring").get(0).links.contains("ITEM:"+revision);
        refused(()->store.withLocalLabels(snapshot,()->{throw new AssertionError();}));
        refused(()->People.open(store));
        OfflineStore reopened=new OfflineStore(root,library);
        reopened.commit(doc);
        refused(()->store.withDeviceLabels(snapshot,()->{throw new AssertionError();}));
        refused(()->new People(labels,"c".repeat(64)));
        OfflineStore.Snapshot trash=reopened.commit(doc.put("localTrash",true));
        refused(()->reopened.withDeviceLabels(trash,()->{throw new AssertionError();}));
    }
}
