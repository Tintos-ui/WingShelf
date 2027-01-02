package de.eaglemobile.viewer;

import static de.eaglemobile.viewer.VectorIndex.*;
import static de.eaglemobile.viewer.LibraryDraftTest.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;

public final class CaptionCatalogTest {
    private static final Model model=new Model("structural",REV,3,OTHER);
    private static final float[] fixture={0,1,0};
    private static void seed(VectorIndex db,CaptionRevision row){
        db.track(row.indexed,null);
        row.replace(db,model,Collections.singletonMap(WHOLE,fixture));
    }
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("captions");
        try{
            OfflineStore store=new OfflineStore(root.resolve("media").toFile(),LIB);
            LocalTrashStore trash=new LocalTrashStore(root.resolve("trash").toFile(),LIB);
            JSONArray rows=new JSONArray()
                .put(item(store,"one","image/png","red","red boat","test"))
                .put(item(store,"two","video/mp4","blue","blue boat","test"))
                .put(item(store,"three","image/png","yellow","","manual"));
            store.commit(doc(rows).put("localLibrary",true));
            Path file=root.resolve("captions.db");
            try(VectorIndexTest.Host sql=new VectorIndexTest.Host(file)){
                VectorIndex db=new VectorIndex(sql);
                LibraryDraft d=new LibraryDraft(store,trash);
                assert d.search("test",8,LibraryDraft.Filter.DESCRIBED).size()==2;
                assert d.search("manual",8,LibraryDraft.Filter.MISSING).size()==1;
                assert d.search("",8,LibraryDraft.Filter.STORED).isEmpty();
                CaptionCatalog before=new CaptionCatalog(d,db);
                assert before.stored.isEmpty()&&before.rows.size()==2;
                for(CaptionRevision r:before.rows.values())seed(db,r);
                seed(db,new CaptionRevision(new Item(OTHER,"one",REV,Kind.IMAGE),Map.of(WHOLE,"same id")));
                assert db.size()==3;
                reject(()->db.retainCaptions(LIB,Map.of(),()->{throw new IOException("stale");}));
                assert db.size()==3;
            }
            try(VectorIndexTest.Host sql=new VectorIndexTest.Host(file)){
                VectorIndex db=new VectorIndex(sql);
                OfflineStore loaded=new OfflineStore(root.resolve("media").toFile(),LIB);
                LibraryDraft d=new LibraryDraft(loaded,trash);
                CaptionCatalog cached=new CaptionCatalog(d,db);
                d.stored=cached.stored;
                assert d.search("boat",8,LibraryDraft.Filter.STORED).size()==2;
                assert cached.find(db,model,model,"embedding","query.embed",fixture,1,Set.of("two")).get(0).item.id.equals("two");
                reject(()->cached.find(db,model,model,"vision","query.embed",fixture,1,Set.of("two")));
                rows.getJSONObject(0).put("annotation","changed boat");
                rows.getJSONObject(1).put("tags",new JSONArray().put("edited"));
                store.commit(doc(rows).put("localLibrary",true).put("time",2));
                reject(()->cached.find(db,model,model,"embedding","query.embed",fixture,1,Set.of("two")));
                CaptionCatalog edited=new CaptionCatalog(new LibraryDraft(store,trash),db);
                assert edited.stored.equals(Set.of("two"))&&db.size()==2;
                trash.storage.commit(doc(new JSONArray()).put("hidden",new JSONArray().put("two")).put("localTrash",true));
                reject(()->edited.find(db,model,model,"embedding","query.embed",fixture,1,Set.of("two")));
                CaptionCatalog hidden=new CaptionCatalog(new LibraryDraft(store,trash),db);
                assert hidden.stored.isEmpty()&&db.size()==1;
                assert db.search(model,fixture,Set.of(OTHER),null,1).size()==1;
                assert store.row("two").getJSONArray("tags").getString(0).equals("edited");
                assert store.row("one").getString("annotation").equals("changed boat");
            }
            System.out.println("PASS real catalog revisions, SQLite reopen, tag-only edit, description invalidation, trash, stale rollback and scope");
        }finally{
            try(java.util.stream.Stream<Path> paths=Files.walk(root)){
                for(Path p:paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.deleteIfExists(p);
            }
        }
    }
}
