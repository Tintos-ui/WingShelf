package de.eaglemobile.viewer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Local exact cosine search. Call only on a worker with an explicitly authorized scope. */
final class VectorIndex {
    static final long WHOLE=-1;
    static final int MAX_DIM=4096, MAX_K=500, MAX_ROWS=65536, MAX_BYTES=128*1024*1024;
    enum Kind { IMAGE, VIDEO, AUDIO }
    interface Row { String text(int column); byte[] blob(int column); }
    interface Visitor { void visit(Row row); }
    interface Sql {
        void transaction(Runnable work);
        void exec(String sql,Object... args);
        void query(String sql,Visitor visitor,String... args);
    }
    static final class Model {
        final String name,digest,version;
        final int dim;
        Model(String name,String digest,int dim,String version){
            check(name!=null&&name.matches("[a-zA-Z0-9_./:@+-]{1,128}")&&Connection.secret(digest)
                    &&dim>=1&&dim<=MAX_DIM&&version!=null&&version.matches("[a-zA-Z0-9_.:+-]{1,64}"));
            this.name=name;this.digest=digest;this.dim=dim;this.version=version;
        }
    }
    static final class Item {
        final String library,id,revision;
        final Kind kind;
        Item(String library,String id,String revision,Kind kind){
            check(Connection.secret(library)&&OfflineStore.id(id)&&Connection.secret(revision)&&kind!=null);
            this.library=library;this.id=id;this.revision=revision;this.kind=kind;
        }
        void validateFrame(long ms){
            check(ms==WHOLE||(kind==Kind.VIDEO&&ms>=0&&ms<=Long.MAX_VALUE/1000));
        }
    }
    static final class Hit {
        final Item item;
        final long frameMs;
        final double score;
        Hit(Item item,long frameMs,double score){
            this.item=item;this.frameMs=frameMs;this.score=score;
        }
    }
    // A future opt-in visual encoder must pin its model and preprocessing version.
    interface Encoder {
        Model model();
        float[] encode(Item item,long frameMs,BooleanSupplier cancelled);
    }
    private static final Comparator<Hit> BEST=Comparator.comparingDouble((Hit h)->h.score).reversed()
        .thenComparing(h->h.item.library).thenComparing(h->h.item.id).thenComparingLong(h->h.frameMs);
    private static final String SPACE="model=? AND digest=? AND dim=? AND version=?";
    private static final String ASSET="library=? AND media=?";
    private static final int APP=0x57535649;
    private final Sql db;
    private static void check(boolean ok){if(!ok)throw new IllegalArgumentException("Invalid vector input");}

    VectorIndex(Sql db){
        this.db=db;
        db.transaction(this::open);
    }
    private long scalar(String sql){
        long[] value={-1};
        db.query(sql,r->value[0]=Long.parseLong(r.text(0)));
        return value[0];
    }
    private void open(){
        long version=scalar("PRAGMA user_version"),app=scalar("PRAGMA application_id");
        if(version==0&&app==0&&scalar("SELECT count(*) FROM sqlite_master WHERE name NOT GLOB 'sqlite_*' AND name!='android_metadata'")==0){
            db.exec("PRAGMA application_id="+APP);
            db.exec("CREATE TABLE assets(library TEXT NOT NULL,media TEXT NOT NULL,revision TEXT NOT NULL,"+
                "kind TEXT NOT NULL CHECK(kind IN ('VIDEO','IMAGE','AUDIO')),PRIMARY KEY(library,media))");
        }else if(app==APP&&version==1){
            // Prototype v1 had one whole-media vector per asset and model.
            db.exec("ALTER TABLE embeddings RENAME TO whole_v1");
        }else if(app==APP&&version==2){
            if(size()<0)throw new IllegalStateException("Missing vector budget");
            return;
        }else throw new IllegalStateException("Unknown vector database");
        db.exec("CREATE TABLE budget(singleton INTEGER PRIMARY KEY CHECK(singleton=1),"+
            "n INTEGER NOT NULL CHECK(n BETWEEN 0 AND "+MAX_ROWS+"),"+
            "bytes INTEGER NOT NULL CHECK(bytes BETWEEN 0 AND "+MAX_BYTES+"))");
        db.exec("INSERT INTO budget VALUES(1,0,0)");
        db.exec("CREATE TABLE embeddings(library TEXT NOT NULL,media TEXT NOT NULL,model TEXT NOT NULL,"+
            "digest TEXT NOT NULL,dim INTEGER NOT NULL CHECK(dim BETWEEN 1 AND "+MAX_DIM+"),version TEXT NOT NULL,"+
            "frame INTEGER NOT NULL CHECK(frame>=-1),data BLOB NOT NULL CHECK(typeof(data)='blob' AND length(data)=dim*4),"+
            "PRIMARY KEY(library,media,model,digest,dim,version,frame))");
        db.exec("CREATE INDEX ranked_space ON embeddings(model,digest,dim,version,library)");
        db.exec("CREATE TRIGGER added AFTER INSERT ON embeddings BEGIN "+
            "UPDATE budget SET n=n+1,bytes=bytes+length(NEW.data); END");
        db.exec("CREATE TRIGGER removed AFTER DELETE ON embeddings BEGIN "+
            "UPDATE budget SET n=n-1,bytes=bytes-length(OLD.data); END");
        if(version==1){
            db.exec("INSERT INTO embeddings SELECT library,media,model,digest,dim,version,-1,data FROM whole_v1");
            if(scalar("SELECT count(*) FROM embeddings LEFT JOIN assets USING(library,media) WHERE revision IS NULL")!=0)
                throw new IllegalStateException("Orphan vector");
            if(scalar("SELECT count(*) FROM assets")>MAX_ROWS)throw new IllegalStateException("Asset limit");
            db.query("SELECT library,media,revision,kind FROM assets",r->
                new Item(r.text(0),r.text(1),r.text(2),Kind.valueOf(r.text(3))));
            db.query("SELECT model,digest,dim,version,data FROM embeddings",r->{
                Model m=new Model(r.text(0),r.text(1),Integer.parseInt(r.text(2)),r.text(3));
                float[] values=new float[m.dim];
                ByteBuffer.wrap(r.blob(4)).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(values);
                copy(m,values);
            });
            db.exec("DROP TABLE whole_v1");
        }
        db.exec("PRAGMA user_version=2");
    }
    long size(){return scalar("SELECT n FROM budget WHERE singleton=1");}
    long bytes(){return scalar("SELECT bytes FROM budget WHERE singleton=1");}

    private String[] current(Item item){
        String[] found=new String[2];
        db.query("SELECT revision,kind FROM assets WHERE "+ASSET,r->{
            found[0]=r.text(0);found[1]=r.text(1);
        },item.library,item.id);
        return found;
    }
    private void requireCurrent(Item item){
        String[] stored=current(item);
        if(!item.revision.equals(stored[0])||!item.kind.name().equals(stored[1]))
            throw new IllegalStateException("Stale or absent media revision");
    }
    /** Catalog owner only. null expects a new ID. A revision change retires every previous space. */
    void track(Item item,String expectedRevision){
        db.transaction(()->{
            String[] old=current(item);
            if(!Objects.equals(old[0],expectedRevision))throw new IllegalStateException("Catalog changed");
            if(item.revision.equals(old[0])){requireCurrent(item);return;}
            if(old[0]!=null)removeAsset(item);
            else if(scalar("SELECT count(*) FROM assets")>=MAX_ROWS)throw new IllegalStateException("Asset limit");
            db.exec("INSERT INTO assets VALUES(?,?,?,?)",item.library,item.id,item.revision,item.kind.name());
        });
    }
    interface SnapshotGuard { void checkCurrent() throws java.io.IOException; }
    // This database is dedicated to whole-item catalog descriptions.
    // Only retain entries for the exact caption, byte revision and visible library.
    Set<String> retainCaptions(String library,Map<String,CaptionRevision> current,SnapshotGuard guard)
            throws java.io.IOException{
        check(Connection.secret(library)&&current!=null&&guard!=null);
        Set<String> result=new HashSet<>();
        try{
            db.transaction(()->{
                List<Item> stale=new ArrayList<>();
                db.query("SELECT media,revision,kind FROM assets WHERE library=?",r->{
                    if(Thread.currentThread().isInterrupted())throw new CancellationException();
                    Item old=new Item(library,r.text(0),r.text(1),Kind.valueOf(r.text(2)));
                    CaptionRevision now=current.get(old.id);
                    if(now==null||!now.indexed.library.equals(library)||!now.indexed.id.equals(old.id)
                            ||!now.indexed.revision.equals(old.revision)||now.indexed.kind!=old.kind)stale.add(old);
                },library);
                for(Item item:stale){
                    if(Thread.currentThread().isInterrupted())throw new CancellationException();
                    removeAsset(item);
                }
                db.query("SELECT DISTINCT media FROM embeddings WHERE library=? AND frame=-1",r->{
                    if(current.containsKey(r.text(0)))result.add(r.text(0));
                },library);
                try{guard.checkCurrent();}catch(java.io.IOException staleView){throw new java.io.UncheckedIOException(staleView);}
            });
        }catch(java.io.UncheckedIOException changed){throw changed.getCause();}
        return Collections.unmodifiableSet(result);
    }
    private void removeAsset(Item item){
        db.exec("DELETE FROM embeddings WHERE "+ASSET,item.library,item.id);
        db.exec("DELETE FROM assets WHERE "+ASSET,item.library,item.id);
    }
    void delete(Item item){db.transaction(()->{requireCurrent(item);removeAsset(item);});}
    void deleteLibrary(String library){
        check(Connection.secret(library));
        db.transaction(()->{
            db.exec("DELETE FROM embeddings WHERE library=?",library);
            db.exec("DELETE FROM assets WHERE library=?",library);
        });
    }
    void deleteSpace(String library,Model m){
        check(Connection.secret(library));
        db.transaction(()->db.exec("DELETE FROM embeddings WHERE library=? AND "+SPACE,
                library,m.name,m.digest,m.dim,m.version));
    }
    private void erase(Model m,Item item,long ms){
        db.exec("DELETE FROM embeddings WHERE "+ASSET+" AND "+SPACE+" AND frame=?",
                item.library,item.id,m.name,m.digest,m.dim,m.version,ms);
    }
    void deleteFrame(Model m,Item item,long ms){
        item.validateFrame(ms);
        db.transaction(()->{requireCurrent(item);erase(m,item,ms);});
    }
    void upsert(Model m,Item item,long ms,float[] vector){
        Map<Long,float[]> one=Collections.singletonMap(ms,vector);
        upsertBatch(m,item,one);
    }
    /** Validate and copy at most 128 frames before the transaction. A failed write rolls back the batch. */
    void upsertBatch(Model m,Item item,Map<Long,float[]> frames){
        check(frames!=null&&!frames.isEmpty()&&frames.size()<=128);
        Map<Long,byte[]> encoded=new LinkedHashMap<>();
        for(Map.Entry<Long,float[]> entry:frames.entrySet()){
            check(entry.getKey()!=null);
            item.validateFrame(entry.getKey());
            encoded.put(entry.getKey(),encode(m,entry.getValue()));
        }
        db.transaction(()->{
            requireCurrent(item);
            for(Map.Entry<Long,byte[]> entry:encoded.entrySet()){
                // Explicit delete+insert keeps quota triggers correct on old Android SQLite too.
                erase(m,item,entry.getKey());
                db.exec("INSERT INTO embeddings VALUES(?,?,?,?,?,?,?,?)",item.library,item.id,
                        m.name,m.digest,m.dim,m.version,entry.getKey(),entry.getValue());
            }
        });
    }
    private static byte[] encode(Model m,float[] vector){
        float[] copy=copy(m,vector);
        ByteBuffer data=ByteBuffer.allocate(m.dim*4).order(ByteOrder.LITTLE_ENDIAN);
        data.asFloatBuffer().put(copy);
        return data.array();
    }
    private static float[] copy(Model m,float[] vector){
        check(vector!=null&&vector.length==m.dim);
        float[] result=vector.clone();
        boolean nonzero=false;
        for(float x:result){check(Float.isFinite(x));nonzero|=x!=0;}
        check(nonzero);
        return result;
    }
    List<Hit> search(Model m,float[] query,Set<String> libraries,Kind type,int k){
        return search(m,query,libraries,type,k,()->false);
    }
    List<Hit> search(Model m,float[] query,Set<String> libraries,Kind type,int k,BooleanSupplier cancelled){
        return reviewedSearch(m,copy(m,query),null,WHOLE,libraries,type,k,cancelled);
    }
    /** Compare stored vectors only. Exclude the entire source item, not just the selected frame. */
    List<Hit> similar(Model m,Item source,long frameMs,Set<String> libraries,Kind type,int k,BooleanSupplier cancelled){
        source.validateFrame(frameMs);
        return reviewedSearch(m,null,source,frameMs,libraries,type,k,cancelled);
    }
    private List<Hit> reviewedSearch(Model m,float[] query,Item source,long ms,Set<String> libraries,
                                     Kind type,int k,BooleanSupplier cancelled){
        check(k>0&&k<=MAX_K&&libraries!=null&&!libraries.isEmpty()&&libraries.size()<=64);
        Set<String> scope=new LinkedHashSet<>(libraries);
        for(String library:scope)check(Connection.secret(library));
        check(source==null||scope.contains(source.library));
        List<Hit> hits=new ArrayList<>();
        // Keep a consistent snapshot even if Android refills several cursor windows.
        db.transaction(()->{
            if(cancelled.getAsBoolean())throw new CancellationException();
            float[] q=query;
            if(source!=null){
                requireCurrent(source);
                float[] example=new float[m.dim];
                boolean[] present={false};
                db.query("SELECT data FROM embeddings WHERE "+ASSET+" AND "+SPACE+" AND frame=?",r->{
                    byte[] data=r.blob(0);
                    if(data.length!=m.dim*4)throw new IllegalStateException("Invalid example");
                    ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(example);
                    present[0]=true;
                },source.library,source.id,m.name,m.digest,Integer.toString(m.dim),m.version,Long.toString(ms));
                if(!present[0])throw new IllegalStateException("Example not indexed in this model");
                q=copy(m,example);
            }
            hits.addAll(rank(m,q,scope,type,k,cancelled,source,null));
        });
        return Collections.unmodifiableList(hits);
    }
    /** One current hit per asset, applying caller scope before the top-k cutoff. */
    List<Hit> assets(Model model,float[] query,String library,Kind kind,int k,
                     BooleanSupplier cancelled,java.util.function.Predicate<Hit> visible){
        check(Connection.secret(library)&&visible!=null&&cancelled!=null&&k>0&&k<=MAX_K);
        float[] copy=copy(model,query);
        List<Hit> result=new ArrayList<>();
        db.transaction(()->result.addAll(rank(model,copy,Collections.singleton(library),kind,k,cancelled,null,visible)));
        return Collections.unmodifiableList(result);
    }
    private List<Hit> rank(Model m,float[] q,Set<String> libraries,Kind type,int k,BooleanSupplier cancelled,Item exclude,java.util.function.Predicate<Hit> visible){
        double norm=0;
        for(double x:q)norm+=x*x;
        final double qLength=Math.sqrt(norm);
        List<String> args=new ArrayList<>(Arrays.asList(m.name,m.digest,Integer.toString(m.dim),m.version));
        args.addAll(libraries);
        String placeholders=String.join(",",Collections.nCopies(args.size()-4,"?"));
        String sql="SELECT library,media,revision,kind,frame,data FROM embeddings JOIN assets USING(library,media) "+
            "WHERE "+SPACE+" AND library IN ("+placeholders+")";
        if(type!=null){sql+=" AND kind=?";args.add(type.name());}
        if(exclude!=null){
            sql+=" AND NOT (library=? AND media=?)";
            args.add(exclude.library);args.add(exclude.id);
        }
        Map<String,Hit> winners=new HashMap<>();
        PriorityQueue<Hit> best=new PriorityQueue<>(k,BEST.reversed());
        if(cancelled.getAsBoolean())throw new CancellationException();
        db.query(sql,r->{
            if(cancelled.getAsBoolean())throw new CancellationException();
            ByteBuffer data=ByteBuffer.wrap(r.blob(5)).order(ByteOrder.LITTLE_ENDIAN);
            if(data.remaining()!=m.dim*4)throw new IllegalStateException("Invalid vector length");
            double dot=0,length=0;
            for(float x:q){
                double value=data.getFloat();
                dot+=x*value;
                length+=value*value;
            }
            if(!(length>0)||!Double.isFinite(length))throw new IllegalStateException("Invalid stored vector");
            double score=Math.min(1,Math.max(-1,dot/(qLength*Math.sqrt(length))));
            if(best.size()==k&&score<best.peek().score)return;
            Item item=new Item(r.text(0),r.text(1),r.text(2),Kind.valueOf(r.text(3)));
            long frame=Long.parseLong(r.text(4));
            item.validateFrame(frame);
            Hit hit=new Hit(item,frame,score);
            if(visible!=null){
                if(!visible.test(hit))return;
                Hit old=winners.get(item.id);
                if(old!=null){
                    if(BEST.compare(hit,old)>=0)return;
                    best.remove(old);
                }
            }
            if(best.size()==k){
                if(BEST.compare(hit,best.peek())>=0)return;
                Hit removed=best.poll();
                if(visible!=null)winners.remove(removed.item.id);
            }
            best.add(hit);
            if(visible!=null)winners.put(item.id,hit);
        },args.toArray(new String[0]));
        if(cancelled.getAsBoolean())throw new CancellationException();
        List<Hit> result=new ArrayList<>(best);
        result.sort(BEST);
        return result;
    }
}
