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
        validate(next);
        JSONArray list=new JSONArray();
        for(Group g:next)list.put(new JSONObject().put("id",g.id).put("name",g.name)
            .put("aliases",g.names()).put("links",new JSONArray(g.links)));
        byte[] bytes=new JSONObject().put("version",1).put("library",library).put("groups",list)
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
            disk=bytes;previous=groups;groups=next;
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
    void toggle(String id,String pair)throws Exception{change(id,null,null,pair);}
    void rename(String id,String name,String aliases)throws Exception{change(id,name,aliases,null);}
    void remove(String id)throws Exception{change(id,null,null,null);}
    void clear()throws Exception{save(new ArrayList<>());}
    boolean canUndo(){return previous!=null;}
    void undo()throws Exception{if(previous==null)throw new IOException();save(previous);previous=null;}
}
