package de.eaglemobile.viewer;

import java.nio.file.*;
import java.util.*;
import static de.eaglemobile.viewer.VectorIndex.*;
import static de.eaglemobile.viewer.VectorIndexTest.*;

public final class CaptionRankTest{
    public static void main(String[] args)throws Exception{
        Path file=Files.createTempFile("rank",".db");
        try(Host sql=new Host(file)){
            VectorIndex db=new VectorIndex(sql);
            Random r=new Random(73);
            for(int i=0;i<48;i++){
                Item item=new Item(A,"sample"+i,B,Kind.VIDEO);
                db.track(item,null);
                Map<Long,float[]> batch=new LinkedHashMap<>();
                for(int j=0;j<9;j++)batch.put(50L*j,new float[]{r.nextInt(9)-4,1,r.nextInt(8)-4});
                db.upsertBatch(MODEL,item,batch);
            }
            int count=0;
            for(int n=0;n<6;n++){
                float[] q={n-2,1,3-n};
                List<Hit> all=db.search(MODEL,q,Set.of(A),null,500);
                assert all.size()==432;
                for(int mod:new int[]{2,3,7}){
                    java.util.function.Predicate<Hit> visible=h->Math.floorMod(h.item.id.hashCode(),mod)>0&&h.frameMs>=100;
                    Map<String,Hit> unique=new LinkedHashMap<>();
                    for(Hit h:all)if(visible.test(h))unique.putIfAbsent(h.item.id,h);
                    List<Hit> oracle=new ArrayList<>(unique.values());
                    for(int k:new int[]{1,4,8,48}){
                        List<Hit> hits=db.assets(MODEL,q,A,null,k,()->false,visible);
                        assert hits.size()==Math.min(k,oracle.size());
                        for(int i=0;i<hits.size();i++){
                            Hit x=oracle.get(i),y=hits.get(i);
                            assert x.item.id.equals(y.item.id)&&x.frameMs==y.frameMs&&x.score==y.score;
                        }
                        count++;
                    }
                }
            }
            System.out.println("PASS "+count+" filtered top-K comparisons against full ordered frame query, 48 clips / 432 structural vectors");
        }finally{Files.deleteIfExists(file);}
    }
}
