package de.eaglemobile.viewer;

import java.util.*;
import java.nio.file.*;
import static de.eaglemobile.viewer.VectorIndex.*;
import static de.eaglemobile.viewer.VectorIndexTest.*;
import org.json.*;

public final class CaptionSpaceTest {
    static final Model M=new Model("structure",A,3,A);
    static final String ROLE="embedding",WRITE="caption.embed",READ="query.embed";
    static final float[] SECOND={3,4,0};
    public static void main(String[] args)throws Exception{
        Path path=Files.createTempFile("local-caption-test", ".db");
        CaptionRevision clip=new CaptionRevision(X,Map.of(100L,"one",200L,"two",300L,"three"));
        CaptionRevision image=new CaptionRevision(new Item(A,"still",B,Kind.IMAGE),Map.of(WHOLE,"caption"));
        CaptionRevision stale=new CaptionRevision(X,Map.of(100L,"new"));
        CaptionRevision foreign=new CaptionRevision(Y,Map.of(WHOLE,"foreign"));
        Map<String,CaptionRevision> scope=Map.of("clip",clip,"still",image);
        Map<Long,float[]> frames=Map.of(100L,SECOND,200L,Q,300L,Q);
        try(Host sql=new Host(path)){
            VectorIndex db=new VectorIndex(sql);
            db.track(clip.indexed,null);db.track(image.indexed,null);db.track(foreign.indexed,null);
            CaptionSpace space=new CaptionSpace(db,A,M);
            reject(()->space.store("vision",WRITE,M,clip,frames));
            reject(()->space.store(ROLE,READ,M,clip,frames));
            reject(()->space.store(ROLE,WRITE,M,foreign,Map.of(WHOLE,Q)));
            for(Model wrong:List.of(new Model("different",A,3,A),new Model("structure",B,3,A),
                    new Model("structure",A,4,A),new Model("structure",A,3,B))){
                reject(()->space.store(ROLE,WRITE,wrong,clip,frames));
                reject(()->space.query(ROLE,READ,wrong,Q,null,1,scope,()->false));
            }
            assert db.size()==0;
            space.store(ROLE,WRITE,M,clip,frames);
            space.store(ROLE,WRITE,M,image,Map.of(WHOLE,SECOND));
            new CaptionSpace(db,B,M).store(ROLE,WRITE,M,foreign,Map.of(WHOLE,Q));
            assert db.size()==5;
        }
        try(Host sql=new Host(path)){
            VectorIndex db=new VectorIndex(sql);CaptionSpace space=new CaptionSpace(db,A,M);
            assert db.search(M,Q,Set.of(A),null,2).stream().allMatch(h->h.item.id.equals("clip"));
            List<Hit> hits=space.query(ROLE,READ,M,Q,null,2,scope,()->false);
            assert hits.size()==2&&hits.get(0).frameMs==200&&hits.get(1).item.id.equals("still");
            assert space.query(ROLE,READ,M,Q,Kind.VIDEO,2,scope,()->false).size()==1;
            assert space.query(ROLE,READ,M,Q,null,1,Map.of("still",image,"clip",stale),()->false).get(0).item.id.equals("still");
            assert space.query(ROLE,READ,M,Q,null,1,Map.of(),()->false).isEmpty();
            reject(()->space.query(ROLE,READ,M,Q,null,1,Map.of("clip",foreign),()->false));
            reject(()->space.query("language",READ,M,Q,null,1,scope,()->false));
            reject(()->space.query(ROLE,WRITE,M,Q,null,1,scope,()->false));
            int[] calls={0};
            reject(()->space.query(ROLE,READ,M,Q,null,1,scope,()->++calls[0]>5));
            assert calls[0]==6;
            assert new CaptionSpace(db,A,new Model("structure",A,3,B)).query(ROLE,READ,new Model("structure",A,3,B),Q,null,1,scope,()->false).isEmpty();
            space.forgetModel();
            assert db.size()==1;
            assert new CaptionSpace(db,B,M).query(ROLE,READ,M,Q,null,1,Map.of("clip",foreign),()->false).size()==1;
        }finally{Files.deleteIfExists(path);}
        System.out.println("PASS isolated structural SQLite ranking, reopen, best timestamp, stale filtering, reply identity, cancellation, deletion");
    }
}
