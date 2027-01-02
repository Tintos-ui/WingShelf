package de.eaglemobile.viewer;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;
import org.json.*;

/** One in-memory question. No transport, persistence, pairing or inference capability. */
final class LibraryDraft {
    static final int MAX_RESULTS=8, MAX_ATTACH=4, MAX_CHARS=4096, MAX_BYTES=8192;
    private final OfflineStore store;
    private final OfflineStore.Snapshot snapshot,trashSnapshot;
    private final LocalTrashStore trash;
    private final Set<String> hidden;
    private final Object session=new Object();
    static final class Source {
        private final Object session;
        final String library,id,revision,type,name,description;
        final List<String> tags;
        private Source(LibraryDraft c,JSONObject row,OfflineStore.Ref ref)throws Exception{
            session=c.session;library=c.store.deviceId;id=row.getString("id");revision=ref.revision;
            type=ref.type.equals("image/gif")?"gif":ref.type.startsWith("video/")?"video":"image";
            name=field(row.opt("name"),96);
            description=field(row.opt("annotation"),320);
            JSONArray raw=row.optJSONArray("tags");
            List<String> words=new ArrayList<>();
            if(raw!=null)for(int i=0;i<Math.min(8,raw.length());i++){
                String tag=field(raw.opt(i),48);
                if(!tag.isEmpty())words.add(tag);
            }
            tags=Collections.unmodifiableList(words);
        }
    }
    LibraryDraft(OfflineStore store,LocalTrashStore trash)throws Exception{
        this.store=store;this.trash=trash;
        snapshot=store.current;trashSnapshot=trash.storage.current;
        if(snapshot==null||!snapshot.localLibrary||snapshot.localTrash||
                !store.deviceId.equals(trash.storage.deviceId))throw new IOException("Library unavailable");
        hidden=new HashSet<>(trash.hidden());
        current();
    }
    void current()throws IOException{
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
        store.requireCurrent(snapshot);
        trash.storage.requireCurrent(trashSnapshot);
    }
    private static void require(boolean ok){if(!ok)throw new IllegalArgumentException("Check the selected context");}
    private static String field(Object raw,int limit){
        if(!(raw instanceof String))return "";
        String value=(String)raw;
        boolean cut=value.length()>limit;
        if(cut)value=value.substring(0,limit);
        StringBuilder result=new StringBuilder();
        for(int i=0;i<value.length();){
            int cp=value.codePointAt(i);
            i+=Character.charCount(cp);
            int type=Character.getType(cp);
            if(Character.isISOControl(cp)||type==Character.FORMAT||type==Character.SURROGATE||
                    type==Character.LINE_SEPARATOR||type==Character.PARAGRAPH_SEPARATOR)cp=' ';
            result.appendCodePoint(cp);
        }
        String cleaned=result.toString().trim();
        return cut&&!cleaned.isEmpty()?cleaned+"…":cleaned;
    }
    private static String fold(String s){return Normalizer.normalize(s,Normalizer.Form.NFC).toLowerCase(Locale.ROOT);}
    private OfflineStore.Ref eligible(String id){
        OfflineStore.Ref r=snapshot.ref(id,"media");
        return r!=null&&!hidden.contains(id)&&!snapshot.restored.contains(id)&&
            (r.type.startsWith("image/")||r.type.startsWith("video/"))?r:null;
    }
    // Keep a bounded in-memory projection of this revision. Larger catalogs
    // still search the entire metadata document without retaining the rows.
    private List<Source> index;
    int matches,available,described;
    boolean cached(){return index!=null;}
    String library(){return store.deviceId;}
    Map<String,CaptionRevision> captions()throws Exception{
        current();
        Map<String,CaptionRevision> result=new HashMap<>();
        JSONArray items=store.document().getJSONArray("items");
        for(int i=0;i<items.length();i++){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            JSONObject row=items.getJSONObject(i);
            String id=row.getString("id");
            OfflineStore.Ref ref=eligible(id);
            if(ref==null||!store.complete(ref)||!(row.opt("annotation") instanceof String))continue;
            String note=row.getString("annotation");
            if(note.trim().isEmpty()||note.length()>4096||!StandardCharsets.UTF_8.newEncoder().canEncode(note))continue;
            VectorIndex.Kind kind=ref.type.startsWith("video/")?VectorIndex.Kind.VIDEO:VectorIndex.Kind.IMAGE;
            VectorIndex.Item item=new VectorIndex.Item(library(),id,ref.revision,kind);
            result.put(id,new CaptionRevision(item,Collections.singletonMap(VectorIndex.WHOLE,note)));
        }
        current();return result;
    }
    enum Filter { ALL, DESCRIBED, MISSING, STORED }
    Set<String> stored=Collections.emptySet();
    private int score(Source src,String q,String[] tokens){
        if(q.isEmpty())return 1;
        if(fold(src.id).equals(q))return 7;
        String name=fold(src.name),tags=fold(String.join(" ",src.tags)),note=fold(src.description);
        if(name.equals(q))return 6;
        if(name.contains(q))return 5;
        if(tags.contains(q))return 4;
        if(note.contains(q))return 3;
        String all=name+" "+tags+" "+note;
        for(String token:tokens)if(!all.contains(token))return 0;
        return 2;
    }
    List<Source> search(String term,int k)throws Exception{
        return search(term,k,Filter.ALL);
    }
    List<Source> search(String term,int k,Filter filter)throws Exception{
        current();
        require(filter!=null);
        require(term!=null&&term.length()<=100&&k>=1&&k<=MAX_RESULTS);
        String q=fold(term.trim());
        String[] tokens=q.split("\\s+");
        JSONArray rows=index==null?store.document().getJSONArray("items"):null;
        int n=index==null?rows.length():index.size();
        List<Source> next=index==null&&n<=4096?new ArrayList<>():null;
        List<Source> found=new ArrayList<>();
        List<Integer> scores=new ArrayList<>();
        int total=0,eligibleCount=0,captions=0;
        for(int i=0;i<n;i++){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            Source src;
            if(index!=null)src=index.get(i);
            else{
                JSONObject row=rows.getJSONObject(i);
                String id=row.getString("id");
                OfflineStore.Ref ref=eligible(id);
                if(ref==null)continue;
                src=new Source(this,row,ref);
                if(next!=null)next.add(src);
            }
            eligibleCount++;if(!src.description.isEmpty())captions++;
            if(filter==Filter.DESCRIBED&&src.description.isEmpty()
                ||filter==Filter.MISSING&&!src.description.isEmpty()
                ||filter==Filter.STORED&&!stored.contains(src.id))continue;
            int value=score(src,q,tokens);
            if(value==0)continue;
            total++;
            int at=0;while(at<scores.size()&&scores.get(at)>=value)at++;
            if(at>=k)continue;
            found.add(at,src);scores.add(at,value);
            if(found.size()>k){found.remove(k);scores.remove(k);}
        }
        current();
        if(next!=null)index=next;
        described=captions;available=eligibleCount;matches=total;
        return Collections.unmodifiableList(found);
    }

    static final class Quote {
        final Source source;
        final String text;
        Quote(Source s,String t){source=s;text=t;}
    }
    private final List<Quote> selection=new ArrayList<>();
    List<Quote> quotes(){return Collections.unmodifiableList(selection);}
    boolean contains(Source s){
        for(Quote q:selection)if(q.source.id.equals(s.id))return true;
        return false;
    }
    void include(Source src,boolean title,boolean description,boolean tags)throws Exception{
        require(src.session==session&&selection.size()<MAX_ATTACH&&!contains(src));
        List<String> lines=new ArrayList<>();
        if(title&&!src.name.isEmpty())lines.add("Title · "+src.name);
        if(description&&!src.description.isEmpty())lines.add("Description · "+src.description);
        if(tags&&!src.tags.isEmpty())lines.add("Tags · "+String.join(", ",src.tags));
        require(!lines.isEmpty());
        selection.add(new Quote(src,String.join("\n",lines)));
    }
    void remove(int i){selection.remove(i);}
    void discard(){selection.clear();index=null;}
    String preview(String question)throws Exception{
        current();
        require(!selection.isEmpty()&&question!=null&&question.length()<=800&&!question.trim().isEmpty());
        StringBuilder out=new StringBuilder(question.trim());
        int n=0;
        for(Quote q:selection){
            Source s=q.source;
            OfflineStore.Ref ref=eligible(s.id);
            require(ref!=null&&s.session==session&&ref.revision.equals(s.revision));
            out.append("\n\nS").append(++n).append("\n").append(q.text);
        }
        String text=out.toString();
        require(text.length()<=MAX_CHARS&&StandardCharsets.UTF_8.newEncoder().canEncode(text)
            &&text.getBytes(StandardCharsets.UTF_8).length<=MAX_BYTES);
        current();return text;
    }
}
