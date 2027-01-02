package de.eaglemobile.viewer;

import java.util.*;
import java.nio.file.*;
import static de.eaglemobile.viewer.VectorIndex.*;
import static de.eaglemobile.viewer.VectorIndexTest.*;

public final class CaptionRevisionTest {
    public static void main(String[] args)throws Exception{
        Path path=Files.createTempFile("caption-revision-", ".db");
        Map<Long,String> captions=new LinkedHashMap<>();
        captions.put(4500L,"Zug");captions.put(900L,"Boot");
        CaptionRevision base=new CaptionRevision(X,captions);
        captions.clear();
        CaptionRevision same=new CaptionRevision(X,Map.of(900L,"Boot",4500L,"Zug"));
        assert same.indexed.revision.equals(base.indexed.revision);
        CaptionRevision edited=new CaptionRevision(X,Map.of(900L,"Boot",4500L,"Tram"));
        CaptionRevision shifted=new CaptionRevision(X,Map.of(900L,"Boot",4600L,"Zug"));
        CaptionRevision other=new CaptionRevision(new Item(B,X.id,A,Kind.VIDEO),Map.of(900L,"Boot",4500L,"Zug"));
        for(CaptionRevision c:List.of(edited,shifted,other))assert !base.indexed.revision.equals(c.indexed.revision);
        reject(()->new CaptionRevision(X,Map.of(WHOLE,"x",0L,"y")));
        reject(()->new CaptionRevision(Y,Map.of(0L,"x")));
        reject(()->new CaptionRevision(X,Map.of(WHOLE," ")));
        Map<Long,float[]> frames=Map.of(900L,new float[]{0,1,0},4500L,Q);
        try(Host sql=new Host(path)){
            VectorIndex db=new VectorIndex(sql);
            db.track(base.indexed,null);db.track(other.indexed,null);
            base.replace(db,MODEL,frames);other.replace(db,MODEL,frames);
            Hit old=db.search(MODEL,Q,Set.of(A),null,1).get(0);
            assert old.frameMs==4500&&same.current(old)&&!edited.current(old)&&!other.current(old);
            db.track(edited.indexed,base.indexed.revision);
            reject(()->base.replace(db,MODEL,frames));
            reject(()->edited.replace(db,MODEL,Map.of(900L,Q)));
            reject(()->edited.replace(db,MODEL,Map.of(900L,Q,4500L,new float[3])));
            assert db.search(MODEL,Q,Set.of(A),null,1).isEmpty();
            assert db.search(MODEL,Q,Set.of(B),null,1).size()==1;
            edited.replace(db,MODEL,Map.of(900L,Q,4500L,new float[]{0,1,0}));
        }
        try(Host sql=new Host(path)){
            VectorIndex db=new VectorIndex(sql);
            Hit hit=db.search(MODEL,Q,Set.of(A),null,1).get(0);
            assert hit.frameMs==900&&edited.current(hit)&&!base.current(hit);
            db.delete(edited.indexed);
            assert db.search(MODEL,Q,Set.of(A),null,1).isEmpty();
            assert db.search(MODEL,Q,Set.of(B),null,1).size()==1;
        }finally{Files.deleteIfExists(path);}
        System.out.println("PASS independent SQLite caption edit, timestamp/ordering, stale reply, batch completeness, scope, restart, delete. Structural 3D test only.");
    }
}
