package de.eaglemobile.viewer;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;
import static de.eaglemobile.viewer.VectorIndex.*;

public final class VectorIndexTest {
    // Use a persistent subprocess to exercise transactions, reopen and schema evolution.
    static final class Host implements Sql, AutoCloseable {
        final Process process;
        final BufferedReader in;
        final PrintWriter out;
        Host(Path path)throws Exception{
            process=new ProcessBuilder(System.getenv().getOrDefault("VECTOR_PYTHON","python3"),
                "apps/mobile-viewer/test/vector_sqlite.py",path.toString()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
            in=process.inputReader();
            out=new PrintWriter(process.getOutputStream(),true);
        }
        public void exec(String sql,Object... args){call(sql,null,args);}
        public void query(String sql,Visitor visitor,String... args){call(sql,visitor,(Object[])args);}
        void call(String sql,Visitor visitor,Object... args){
            JSONArray values=new JSONArray();
            for(Object o:args)values.put(o instanceof byte[]?
                new JSONObject().put("blob",Base64.getEncoder().encodeToString((byte[])o)):o);
            out.println(new JSONArray().put(sql).put(values));
            RuntimeException failure=null;
            try{
                for(;;){
                    String line=in.readLine();
                    if(line==null)throw new AssertionError("SQLite host closed");
                    if(line.equals("ok"))break;
                    if(line.startsWith("error "))throw new IllegalStateException(line);
                    if(failure!=null)continue;
                    JSONArray row=new JSONArray(line);
                    try{visitor.visit(new Row(){
                        public String text(int i){return row.get(i).toString();}
                        public byte[] blob(int i){return Base64.getDecoder().decode(text(i));}
                    });}catch(RuntimeException e){failure=e;}
                }
            }catch(IOException e){throw new UncheckedIOException(e);}
            if(failure!=null)throw failure;
        }
        public void transaction(Runnable work){
            exec("BEGIN IMMEDIATE");
            try{work.run();exec("COMMIT");}
            catch(RuntimeException|Error e){exec("ROLLBACK");throw e;}
        }
        public void close()throws Exception{out.close();in.close();assert process.waitFor()==0;}
    }
    static final String A="a".repeat(64), B="b".repeat(64);
    static final Model MODEL=new Model("fixture:tiny",A,3,"v1");
    static final Item X=new Item(A,"clip",A,Kind.VIDEO), Y=new Item(B,"clip",A,Kind.IMAGE);
    static final float[] Q={1,0,0};
    static void reject(Runnable op){
        try{op.run();throw new AssertionError("Invalid operation succeeded");}
        catch(IllegalStateException|IllegalArgumentException expected){}
    }
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("vector-host-");
        try{
            Path path=root.resolve("index.db");
            try(Host sql=new Host(path)){
                VectorIndex db=new VectorIndex(sql);
                assert db.search(MODEL,Q,Set.of(A),null,1).isEmpty();
                reject(()->new Model("bad",A,0,"v1"));
                reject(()->new Model("bad",A,4097,"v1"));
                reject(()->new Model("bad","?",3,"v1"));
                reject(()->db.search(MODEL,Q,Set.of(),null,2));
                reject(()->db.search(MODEL,Q,Set.of(A),null,0));
                reject(()->db.search(MODEL,Q,Set.of(A),null,501));
                reject(()->db.upsert(MODEL,X,0,Q));
                db.track(X,null);db.track(Y,null);
                Map<Long,float[]> oversized=new HashMap<>();
                for(long i=0;i<129;i++)oversized.put(i,Q);
                reject(()->db.upsertBatch(MODEL,X,oversized));
                reject(()->db.upsertBatch(MODEL,X,Collections.emptyMap()));
                for(float[] invalid:new float[][]{null,{}, {1,2}, {0,0,0}, {Float.NaN,0,1}, {1,Float.POSITIVE_INFINITY,0}}){
                    reject(()->db.upsert(MODEL,X,0,invalid));
                    reject(()->db.search(MODEL,invalid,Set.of(A),null,1));
                }
                reject(()->db.upsert(MODEL,Y,0,Q));
                reject(()->db.upsert(MODEL,X,-2,Q));
                db.upsert(MODEL,X,500,new float[]{-1,0,0});
                db.upsert(MODEL,X,100,new float[]{3,4,0});
                db.upsert(MODEL,Y,WHOLE,new float[]{Float.MAX_VALUE,0,0});
                List<Hit> hits=db.search(MODEL,Q,Set.of(B,A),null,10);
                assert hits.size()==3&&hits.get(0).item.library.equals(B);
                assert hits.get(0).score==1&&Math.abs(hits.get(1).score-0.6)<1e-7&&hits.get(2).score==-1;
                assert db.search(MODEL,Q,Set.of(A),Kind.IMAGE,3).isEmpty();
                assert db.search(MODEL,Q,Set.of(B,A),Kind.VIDEO,1).get(0).frameMs==100;
                db.upsert(MODEL,X,500,new float[]{Float.MIN_VALUE,0,0});
                db.upsert(MODEL,X,0,Q);
                assert db.search(MODEL,Q,Set.of(A),null,1).get(0).frameMs==0;
                reject(()->db.search(MODEL,Q,Set.of(A),null,1,()->true));
                for(Model space:List.of(new Model("different",A,3,"v1"),new Model("fixture:tiny",B,3,"v1"),
                        new Model("fixture:tiny",A,3,"v2"),new Model("fixture:tiny",A,2,"v1"))){
                    float[] query=Arrays.copyOf(Q,space.dim);
                    assert db.search(space,query,Set.of(A),null,10).isEmpty();
                    db.upsert(space,X,0,query);
                }
                assert db.size()==8;
                assert db.similar(MODEL,X,0,Set.of(A),null,1,()->false).isEmpty();
                assert db.similar(MODEL,X,0,Set.of(A,B),null,1,()->false).get(0).item.library.equals(B);
                reject(()->db.similar(MODEL,X,0,Set.of(B),null,1,()->false));
                reject(()->db.similar(MODEL,X,13,Set.of(A),null,1,()->false));
                reject(()->db.upsertBatch(MODEL,X,Map.of(1L,Q,2L,new float[3])));
                assert db.size()==8;
            }
            try(Host sql=new Host(path)){
                VectorIndex db=new VectorIndex(sql);
                assert db.size()==8;
                db.deleteFrame(MODEL,X,100);
                assert db.search(MODEL,Q,Set.of(A),null,10).size()==2;
                Item changed=new Item(A,"clip",B,Kind.VIDEO);
                reject(()->db.track(changed,B));
                reject(()->db.track(changed,null));
                reject(()->db.upsert(MODEL,changed,0,Q));
                db.track(changed,A);
                assert db.size()==1;
                reject(()->db.upsert(MODEL,X,0,Q));
                db.upsert(MODEL,changed,0,Q);
                reject(()->db.delete(X));
                db.delete(changed);
                reject(()->db.upsert(MODEL,changed,0,Q));
                assert db.search(MODEL,Q,Set.of(B),null,1).size()==1;
                db.deleteLibrary(B);
                assert db.size()==0;
            }
            migration(root.resolve("migration.db"));
            benchmark(root.resolve("bench.db"));
        }finally{
            try(DirectoryStream<Path> paths=Files.newDirectoryStream(root)){for(Path path:paths)Files.delete(path);}
            Files.delete(root);
        }
    }
    static void migration(Path path)throws Exception{
        try(Host sql=new Host(path)){
            // Synthetic whole-item prototype, not a previously shipped database.
            sql.exec("PRAGMA application_id="+0x57535649);
            sql.exec("PRAGMA user_version=1");
            sql.exec("CREATE TABLE assets(library TEXT,media TEXT,revision TEXT,kind TEXT,PRIMARY KEY(library,media))");
            sql.exec("CREATE TABLE embeddings(library TEXT,media TEXT,model TEXT,digest TEXT,dim INTEGER,version TEXT,data BLOB)");
            sql.exec("INSERT INTO assets VALUES(?,?,?,?)",A,"album",A,"IMAGE");
            sql.exec("INSERT INTO embeddings VALUES(?,?,?,?,?,?,?)",A,"album",MODEL.name,A,3,"v1",new byte[1]);
            reject(()->new VectorIndex(sql));
            sql.query("PRAGMA user_version",r->{assert r.text(0).equals("1");});
            sql.exec("UPDATE embeddings SET data=x'0000c07f0000000000000000'");
            reject(()->new VectorIndex(sql));
            sql.exec("UPDATE embeddings SET data=x'0000803f0000000000000000'");
            VectorIndex db=new VectorIndex(sql);
            Hit hit=db.search(MODEL,Q,Set.of(A),null,1).get(0);
            assert hit.frameMs==WHOLE&&hit.score==1&&db.bytes()==12;
            sql.exec("PRAGMA user_version=99");
            reject(()->new VectorIndex(sql));
            sql.query("SELECT count(*) FROM embeddings",r->{assert r.text(0).equals("1");});
        }
    }
    static void benchmark(Path path)throws Exception{
        Model space=new Model("fixture:wide",B,384,"rev1");
        Random random=new Random(42);
        float[] q=new float[space.dim];
        q[0]=1;
        try(Host sql=new Host(path)){
            VectorIndex db=new VectorIndex(sql);
            db.track(X,null);
            long start=System.nanoTime();
            Map<Long,float[]> batch=new LinkedHashMap<>();
            for(int i=0;i<1024;i++){
                float[] v=new float[space.dim];
                for(int j=0;j<v.length;j++)v[j]=random.nextFloat()-0.5f;
                batch.put((long)i,i==500?q:v);
                if(batch.size()==128){db.upsertBatch(space,X,batch);batch.clear();}
            }
            long written=System.nanoTime();
            List<Hit> top=db.search(space,q,Set.of(A),Kind.VIDEO,10);
            long done=System.nanoTime();
            assert top.size()==10&&top.get(0).frameMs==500&&top.get(0).score==1;
            for(int i=1;i<top.size();i++)assert top.get(i-1).score>=top.get(i).score;
            assert db.bytes()==1024L*384*4;
            System.out.println("Host SQLite including test bridge: 1024 x 384, writes ms="+(written-start)/1000000+
                ", query ms="+(done-written)/1000000+", file bytes="+Files.size(path));
            int[] calls={0};
            reject(()->db.search(space,q,Set.of(A),null,10,()->++calls[0]>10));
            // Place the budget at its boundary without creating 128 MiB of test data.
            sql.exec("UPDATE budget SET n=?",MAX_ROWS);
            reject(()->db.upsert(space,X,2000,q));
            sql.exec("UPDATE budget SET n=1024,bytes=?",MAX_BYTES);
            reject(()->db.upsert(space,X,2000,q));
            sql.exec("UPDATE budget SET n=?,bytes=?",MAX_ROWS,MAX_BYTES);
            reject(()->db.upsert(space,X,2000,q));
            db.upsert(space,X,500,q);
            assert db.size()==MAX_ROWS&&db.bytes()==MAX_BYTES;
            sql.exec("UPDATE budget SET n=1024,bytes=?",1024*384*4);
            sql.exec("CREATE TRIGGER simulate_full BEFORE INSERT ON embeddings WHEN NEW.frame=501 BEGIN SELECT RAISE(ABORT,'full'); END");
            float[] opposite=q.clone();opposite[0]=-1;
            batch.put(500L,opposite);batch.put(501L,q);
            reject(()->db.upsertBatch(space,X,batch));
            assert db.search(space,q,Set.of(A),null,1).get(0).frameMs==500;
            assert db.size()==1024&&db.bytes()==1024*384*4;
            db.deleteSpace(A,space);
            assert db.bytes()==0&&db.size()==0;
        }
    }
}
