package de.eaglemobile.viewer;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.Normalizer;
import java.util.*;
import org.json.*;

/** Device-private, single-writer overlay. Never part of a catalog or sync payload. */
final class People {
    private static final int LIMIT=2*1024*1024;
    private static final Object LOCK=new Object();
    private final File file;
    private final String library;
    private byte[] disk;
    private List<Group> groups,previous;
    private List<Rule> saved=new ArrayList<>(),priorRules;
    static final class Rule {
        final String a,b;
        final Match match;
        Rule(String a,String b,Match match){this.a=a;this.b=b;this.match=match;}
        boolean same(Rule r){
            return match==r.match&&((a.equals(r.a)&&b.equals(r.b))||
                (match!=Match.EXCEPT&&a.equals(r.b)&&b.equals(r.a)));
        }
        String label(People db){
            return db.group(a).name+(match==Match.BOTH?" and ":match==Match.EITHER?" or ":" without ")+db.group(b).name;
        }
    }
    private Group group(String id){
        for(Group g:groups)if(g.id.equals(id))return g;
        throw new IllegalArgumentException("Label no longer available.");
    }
    private void check(Rule rule){
        if(rule.match==null||group(rule.a)==group(rule.b))throw new IllegalArgumentException("Choose two labels.");
        for(Rule r:saved)if(r.same(rule))throw new IllegalArgumentException("Already saved.");
        if(saved.size()>=24)throw new IllegalArgumentException("Remove a saved combination first (24 maximum).");
    }
    List<Rule> rules(){return Collections.unmodifiableList(saved);}
    void bookmark(String a,String b,Match mode)throws Exception{
        Rule rule=new Rule(a,b,mode);check(rule);
        List<Rule> next=new ArrayList<>(saved);next.add(rule);save(groups,next);
    }
    void forget(Rule r)throws Exception{
        List<Rule> next=new ArrayList<>(saved);
        if(!next.remove(r))throw new IOException();
        save(groups,next);
    }
    static final class Group {
        final String id,name;
        final List<String> aliases;
        final Set<String> links;
        Group(String id,String name,List<String> aliases,Set<String> links){
            this.id=id;this.name=clean(name);
            this.aliases=Collections.unmodifiableList(new ArrayList<>(aliases));
            this.links=Collections.unmodifiableSet(new LinkedHashSet<>(links));
        }
        String names(){return String.join(", ",aliases);}
    }
    People(File f,String scope)throws Exception{
        file=f;library=scope;
        synchronized(LOCK){disk=read();}
        groups=new ArrayList<>();
        if(disk==null)return;
        JSONObject json=new JSONObject(new String(disk,StandardCharsets.UTF_8));
        if(json.getInt("version")!=1||!library.equals(json.getString("library")))throw new IOException();
        JSONArray list=json.getJSONArray("groups");
        for(int i=0;i<list.length();i++){
            JSONObject item=list.getJSONObject(i);
            JSONArray values=item.getJSONArray("links");
            Set<String> links=new LinkedHashSet<>();
            for(int j=0;j<values.length();j++)if(!links.add(values.getString(j)))throw new IOException();
            groups.add(new Group(item.getString("id"),item.getString("name"),aliases(item.getString("aliases")),links));
        }
        validate(groups);
        if(json.has("rules")){
            JSONArray rules=json.getJSONArray("rules");
            for(int i=0;i<rules.length();i++){
                JSONObject row=rules.getJSONObject(i);
                Rule rule=new Rule(row.getString("a"),row.getString("b"),Match.valueOf(row.getString("mode")));
                check(rule);saved.add(rule);
            }
        }
    }
    private byte[] read()throws IOException{
        if(Files.notExists(file.toPath()))return null;
        if(!file.isFile()||file.length()>LIMIT)throw new IOException();
        return Files.readAllBytes(file.toPath());
    }
    private static String clean(String s){
        String text=Normalizer.normalize(s.trim(),Normalizer.Form.NFC);
        if(text.isEmpty()||text.length()>64||text.matches(".*[,\\p{Cc}\\p{Cf}].*")||
            text.contains("\n")||text.contains("\r"))throw new IllegalArgumentException("Use 1–64 characters per name.");
        return text;
    }
    private static List<String> aliases(String csv){
        List<String> values=new ArrayList<>();
        if(!csv.trim().isEmpty())for(String s:csv.split(",",-1))values.add(clean(s));
        if(values.size()>8)throw new IllegalArgumentException("Use up to eight aliases.");
        return values;
    }
    private static String key(String s){return Normalizer.normalize(s.trim(),Normalizer.Form.NFC).toLowerCase(Locale.ROOT);}
    private static void validate(List<Group> list)throws IOException{
        Set<String> names=new HashSet<>(),ids=new HashSet<>();
        if(list.size()>1000)throw new IllegalArgumentException("Limit of 1,000 labels reached.");
        for(Group g:list){
            if(!ids.add(g.id)||!OfflineStore.id(g.id))throw new IOException();
            List<String> all=new ArrayList<>(g.aliases);all.add(g.name);
            for(String s:all)if(!names.add(key(s)))throw new IllegalArgumentException("Name or alias already in use.");
            for(String pair:g.links){
                int split=pair.indexOf(':');
                if(split<=0||!OfflineStore.id(pair.substring(0,split))||!OfflineStore.id(pair.substring(split+1)))throw new IOException();
            }
        }
    }
    private void save(List<Group> next)throws Exception{
        Set<String> ids=new HashSet<>();
        for(Group group:next)ids.add(group.id);
        List<Rule> keep=new ArrayList<>();
        for(Rule r:saved)if(ids.contains(r.a)&&ids.contains(r.b))keep.add(r);
        save(next,keep);
    }
    private void save(List<Group> next,List<Rule> rules)throws Exception{
        validate(next);
        JSONArray bookmarks=new JSONArray();
        for(Rule r:rules)bookmarks.put(new JSONObject().put("a",r.a).put("b",r.b).put("mode",r.match.name()));
        JSONArray list=new JSONArray();
        for(Group g:next)list.put(new JSONObject().put("id",g.id).put("name",g.name)
            .put("aliases",g.names()).put("links",new JSONArray(g.links)));
        byte[] bytes=new JSONObject().put("version",1).put("library",library).put("groups",list).put("rules",bookmarks)
            .toString().getBytes(StandardCharsets.UTF_8);
        if(bytes.length>LIMIT)throw new IllegalArgumentException("Label storage limit reached.");
        synchronized(LOCK){
            if(!Arrays.equals(read(),disk))throw new IOException("Reopen this library.");
            Files.createDirectories(file.getParentFile().toPath());
            File stage=new File(file.getParentFile(),"pending");
            try{
                try(FileOutputStream out=new FileOutputStream(stage)){out.write(bytes);out.getFD().sync();}
                Files.move(stage.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            }finally{stage.delete();}
            disk=bytes;previous=groups;groups=next;priorRules=saved;saved=rules;
        }
    }
    List<Group> find(String text){
        String query=key(text);List<Group> result=new ArrayList<>();
        for(Group g:groups){
            if(key(g.name).contains(query)){result.add(g);continue;}
            for(String alias:g.aliases)if(key(alias).contains(query)){result.add(g);break;}
        }
        return result;
    }
    enum Match { BOTH, EITHER, EXCEPT }
    Set<String> combine(String a,String b,Match match){
        Group first=null,second=null;
        for(Group group:groups){
            if(group.id.equals(a))first=group;
            if(group.id.equals(b))second=group;
        }
        if(first==null||second==null||first==second||match==null)throw new IllegalArgumentException();
        Set<String> result=new LinkedHashSet<>(first.links);
        switch(match){
            case BOTH:result.retainAll(second.links);break;
            case EITHER:result.addAll(second.links);break;
            case EXCEPT:result.removeAll(second.links);break;
        }
        return result;
    }
    Set<String> assigned(){
        Set<String> set=new HashSet<>();
        for(Group g:groups)set.addAll(g.links);
        return set;
    }
    boolean linked(String pair){return assigned().contains(pair);}
    void create(String name,String csv,String pair)throws Exception{
        List<Group> next=new ArrayList<>(groups);
        next.add(new Group(UUID.randomUUID().toString(),name,aliases(csv),Collections.singleton(pair)));
        save(next);
    }
    private void change(String id,String name,String csv,String pair)throws Exception{
        List<Group> next=new ArrayList<>(groups);
        for(Group g:groups)if(g.id.equals(id)){
            int i=next.indexOf(g);
            if(pair!=null){
                Set<String> links=new LinkedHashSet<>(g.links);
                if(!links.remove(pair))links.add(pair);
                next.set(i,new Group(id,g.name,g.aliases,links));
            }else if(name!=null){
                Group edited=new Group(id,name,aliases(csv),g.links);
                if(g.name.equals(edited.name)&&g.aliases.equals(edited.aliases))return;
                next.set(i,edited);
            }
            else next.remove(i);
            save(next);return;
        }
        throw new IOException();
    }
    // Merge a reviewed batch in one journal step, including overlapping assignments.
    int assign(Set<String> labels,Set<String> pairs)throws Exception{
        if(labels.isEmpty()||labels.size()>8||pairs.isEmpty()||pairs.size()>100)
            throw new IllegalArgumentException("Select 1–100 items and 1–8 labels.");
        List<Group> next=new ArrayList<>();
        int matched=0,added=0;
        for(Group g:groups){
            if(!labels.contains(g.id)){next.add(g);continue;}
            matched++;
            Set<String> links=new LinkedHashSet<>(g.links);
            links.addAll(pairs);
            added+=links.size()-g.links.size();
            next.add(new Group(g.id,g.name,g.aliases,links));
        }
        if(matched!=labels.size())throw new IOException("Labels changed.");
        if(added>0)save(next);
        return added;
    }
    // A review is valid only for these exact immutable groups and rules.
    final class Merge {
        private final List<Group> baseline=groups;
        private final List<Rule> original=saved;
        final Group result,source;
        private final List<Rule> rules=new ArrayList<>();
        final int removed,redirected;

        private Merge(Group keep,Group from){
            if(keep==from)throw new IllegalArgumentException("Choose two different labels.");
            source=from;
            List<String> names=new ArrayList<>(keep.aliases);
            names.add(from.name);
            names.addAll(from.aliases);
            if(names.size()>8)throw new IllegalArgumentException("Merging would exceed eight aliases. Edit aliases first. Nothing changed.");
            Set<String> links=new LinkedHashSet<>(keep.links);
            links.addAll(from.links);
            result=new Group(keep.id,keep.name,names,links);
            int changed=0;
            // Retain the original order and operand direction, especially for EXCEPT.
            for(Rule r:saved){
                String a=r.a.equals(from.id)?keep.id:r.a;
                String b=r.b.equals(from.id)?keep.id:r.b;
                if(a.equals(b))continue;
                Rule updated=new Rule(a,b,r.match);
                if(rules.stream().anyMatch(updated::same))continue;
                if(r.a.equals(from.id)||r.b.equals(from.id))changed++;
                rules.add(updated);
            }
            removed=saved.size()-rules.size();
            redirected=changed;
        }
    }
    Merge previewMerge(String keep,String from){
        return new Merge(group(keep),group(from));
    }
    void merge(Merge plan)throws Exception{
        if(plan.baseline!=groups||plan.original!=saved)throw new IOException("Review these labels again.");
        List<Group> next=new ArrayList<>(groups);
        next.remove(plan.source);
        next.set(next.indexOf(group(plan.result.id)),plan.result);
        save(next,plan.rules);
    }

    // A correction moves exactly the reviewed revisions. Other memberships survive.
    void move(String from,String destination,String name,String csv,Set<String> selected)throws Exception{
        Group source=group(from);
        if(selected.isEmpty()||selected.size()>100||!source.links.containsAll(selected))
            throw new IllegalArgumentException("Review the selected links again.");
        Group target=destination==null?null:group(destination);
        if(target==source)throw new IllegalArgumentException("Choose a different label.");
        Set<String> remaining=new LinkedHashSet<>(source.links);
        remaining.removeAll(selected);
        List<Group> next=new ArrayList<>(groups);
        next.set(next.indexOf(source),new Group(source.id,source.name,source.aliases,remaining));
        if(target==null){
            next.add(new Group(UUID.randomUUID().toString(),name,aliases(csv),selected));
        }else{
            Set<String> links=new LinkedHashSet<>(target.links);
            links.addAll(selected);
            next.set(next.indexOf(target),new Group(target.id,target.name,target.aliases,links));
        }
        save(next);
    }
    void toggle(String id,String pair)throws Exception{change(id,null,null,pair);}
    void rename(String id,String name,String aliases)throws Exception{change(id,name,aliases,null);}
    void remove(String id)throws Exception{change(id,null,null,null);}
    void clear()throws Exception{save(new ArrayList<>());}
    boolean canUndo(){return previous!=null;}
    void undo()throws Exception{if(previous==null)throw new IOException();save(previous,priorRules);previous=null;priorRules=null;}
    static People open(OfflineStore active)throws Exception{
        if(active.current==null||!active.current.localLibrary)throw new IOException("Open a local library.");
        return new People(new File(active.root,"people/labels.json"),active.deviceId);
    }

    // A portable row has no device identity, local database key or derived data.
    // Only the new library gets fresh group IDs after the originals are verified.
    static final class Backup {
        final JSONArray rows=new JSONArray(),combinations=new JSONArray();
        final byte[] baseline;
        final File activeFile,trashFile;
        int skipped,links;
        Backup(People db,OfflineStore active,OfflineStore trash){
            baseline=db.disk;
            activeFile=active.current.file;
            trashFile=trash==null||trash.current==null?null:trash.current.file;
        }
        void check(OfflineStore active,OfflineStore trash)throws Exception{
            if(!activeFile.equals(active.current.file)||
                !Objects.equals(trashFile,trash.current==null?null:trash.current.file)||
                !Arrays.equals(baseline,open(active).disk))
                throw new IOException("Library or labels changed. Review the backup again.");
        }
    }
    private static void collect(OfflineStore store,Map<String,String> map)throws Exception{
        if(store==null||store.current==null)return;
        JSONArray items=store.document().getJSONArray("items");
        for(int i=0;i<items.length();i++){
            JSONObject row=items.getJSONObject(i);
            String id=row.getString("id"),digest=row.getString("sha256");
            OfflineStore.Ref ref=store.current.ref(id,"media");
            if(ref==null||!Connection.secret(digest)||map.put(id+":"+ref.revision,id+":"+digest)!=null)
                throw new IOException("Check local originals before backup.");
        }
    }
    static Backup backup(OfflineStore active,OfflineStore trash)throws Exception{
        People db=open(active);
        if(trash!=null&&!active.deviceId.equals(trash.deviceId))throw new IOException("Foreign Trash.");
        Backup result=new Backup(db,active,trash);
        if(db.groups.isEmpty())return result;
        Map<String,String> mapped=new HashMap<>();
        collect(active,mapped);collect(trash,mapped);
        Map<String,String> keys=new HashMap<>();
        for(Group g:db.groups){
            JSONArray links=new JSONArray();
            for(String pair:g.links){
                String exact=mapped.get(pair);
                if(exact==null){result.skipped++;continue;}
                links.put(exact);result.links++;
            }
            JSONObject row=new JSONObject().put("name",g.name).put("aliases",g.names()).put("links",links);
            if(!db.saved.isEmpty()){
                String key=UUID.randomUUID().toString();
                keys.put(g.id,key);
                row.put("key",key);
            }
            result.rows.put(row);
        }
        for(Rule rule:db.saved){
            result.combinations.put(new JSONObject().put("a",keys.get(rule.a))
                    .put("b",keys.get(rule.b)).put("mode",rule.match.name()));
        }
        return result;
    }
    static List<Group> portable(JSONArray rows,Set<String> eligible)throws Exception{
        return portable(rows,eligible,null,new ArrayList<>());
    }
    // Archive keys are random per export. Never resolve by name, position or a device ID.
    static List<Group> portable(JSONArray rows,Set<String> eligible,JSONArray combinations,List<Rule> restored)throws Exception{
        Map<String,String> ids=new HashMap<>();
        if(rows.length()>1000||rows.toString().getBytes(StandardCharsets.UTF_8).length>LIMIT)
            throw new IOException("Oversized label metadata.");
        List<Group> result=new ArrayList<>();
        for(int i=0;i<rows.length();i++){
            JSONObject obj=rows.getJSONObject(i);
            if(obj.length()!=(combinations==null?3:4)||!(obj.get("name") instanceof String)||!(obj.get("aliases") instanceof String))
                throw new IOException("Invalid label metadata.");
            JSONArray values=obj.getJSONArray("links");
            Set<String> links=new LinkedHashSet<>();
            for(int j=0;j<values.length();j++){
                if(!(values.get(j) instanceof String))throw new IOException("Invalid label reference.");
                String pair=values.getString(j);
                if(!links.add(pair)||!pair.matches("[A-Za-z0-9_-]{1,100}:[a-f0-9]{64}")||
                        (eligible!=null&&!eligible.contains(pair)))
                    throw new IOException("Label reference does not match the archive.");
            }
            String id=UUID.randomUUID().toString();
            if(combinations!=null){
                Object key=obj.get("key");
                if(!(key instanceof String)||!UUID.fromString((String)key).toString().equals(key)||
                        ids.put((String)key,id)!=null)throw new IOException("Invalid label key.");
            }
            result.add(new Group(id,obj.getString("name"),
                    aliases(obj.getString("aliases")),links));
        }
        validate(result);
        if(combinations!=null){
            if(combinations.length()<1||combinations.length()>24)throw new IOException("Invalid combination count.");
            for(int i=0;i<combinations.length();i++){
                JSONObject row=combinations.getJSONObject(i);
                String a=ids.get(row.get("a")),b=ids.get(row.get("b"));
                if(row.length()!=3||a==null||b==null||a.equals(b)||!(row.get("mode") instanceof String))
                    throw new IOException("Invalid combination reference.");
                Rule rule=new Rule(a,b,Match.valueOf(row.getString("mode")));
                for(Rule r:restored)if(r.same(rule))throw new IOException("Duplicate combination.");
                restored.add(rule);
            }
        }
        return result;
    }
    static void restoreNew(OfflineStore active,OfflineStore trash,JSONArray rows,JSONArray combinations,boolean include)throws Exception{
        People people=open(active);
        if(people.disk!=null||!active.deviceId.equals(trash.deviceId))throw new IOException("Expected fresh local storage.");
        Map<String,String> mapped=new HashMap<>();
        collect(active,mapped);collect(trash,mapped);
        for(Map.Entry<String,String> e:mapped.entrySet())
            if(!e.getKey().equals(e.getValue()))throw new IOException("Original revision mismatch.");
        List<Rule> rules=new ArrayList<>();
        List<Group> checked=portable(rows,mapped.keySet(),combinations,rules);
        if(include)people.save(checked,rules);
    }
}
