package de.eaglemobile.viewer;

import org.json.*;
import java.util.*;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;

/** Private, device/library-scoped organization data, independent of media downloads. */
final class OrganizationStore {
    static final int MAX=4*1024*1024, SEARCH_MAX=512*1024;
    final File root;
    OrganizationStore(File base,String device)throws Exception{
        if(!Connection.secret(device))throw new IOException("Invalid library.");
        root=new File(base,device);if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Could not open organization storage.");
    }
    private synchronized String read(String name,int max,String fallback)throws IOException{
        File file=new File(root,name);if(!file.exists())return fallback;
        if(!file.isFile()||file.length()>max)throw new IOException("Invalid organization store.");
        return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);
    }
    private synchronized void write(String name,String value,int max)throws IOException{
        byte[] bytes=value.getBytes(StandardCharsets.UTF_8);if(bytes.length>max)throw new IOException("Organization data too large.");
        File file=new File(root,name),tmp=File.createTempFile("organization-",".tmp",root);
        try{try(FileOutputStream out=new FileOutputStream(tmp)){out.write(bytes);out.getFD().sync();}
            Files.move(tmp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{tmp.delete();}
    }
    JSONObject catalog()throws Exception{return new JSONObject(read("catalog.json",MAX,"{}"));}
    void saveCatalog(JSONObject data)throws Exception{if(data.optJSONArray("groups")==null||data.optJSONObject("counts")==null)throw new IOException("Invalid desktop tag catalog.");write("catalog.json",data.toString(),MAX);}
    JSONArray searches()throws Exception{return new JSONArray(read("searches.json",SEARCH_MAX,"[]"));}
    // Hash the exact bytes read for the list. Older Connect viewers omit both fields.
    private String revision(String raw)throws Exception{
        return Base64.getEncoder().encodeToString(java.security.MessageDigest.getInstance("SHA-256")
                .digest(raw.getBytes(StandardCharsets.UTF_8)));
    }
    JSONObject searchSnapshot()throws Exception{
        String raw=read("searches.json",SEARCH_MAX,"[]");
        return new JSONObject().put("searches",new JSONArray(raw)).put("searchRevision",revision(raw));
    }
    private static final Object SEARCH_LOCK=new Object();
    void saveSearches(JSONArray data,String library,String expected)throws Exception{
        synchronized(SEARCH_LOCK){
            if(!root.getName().equals(library)||!revision(read("searches.json",SEARCH_MAX,"[]")).equals(expected))
                throw new IOException("Saved searches changed. Reopen the list and try again.");
            writeSearches(data);
        }
    }
    void saveSearches(JSONArray data)throws Exception{
        synchronized(SEARCH_LOCK){writeSearches(data);}
    }
    private void writeSearches(JSONArray data)throws Exception{
        if(data.length()>50)throw new IOException("Maximum 50 saved searches.");
        Set<String> ids=new HashSet<>();
        for(int i=0;i<data.length();i++){
            JSONObject row=data.getJSONObject(i);String id=row.getString("id"),name=row.getString("name");
            if(!id.matches("[a-z0-9-]{1,64}")||!ids.add(id)||name.trim().isEmpty()||name.length()>100||row.optJSONObject("filter")==null||row.getString("sort").length()>40)throw new IOException("Invalid saved search.");
            JSONObject f=row.getJSONObject("filter");
            for(String key:Arrays.asList("include","exclude")){JSONArray ts=f.getJSONArray(key);if(ts.length()>40)throw new IOException("Too many tags.");for(int j=0;j<ts.length();j++)if(ts.getString(j).length()>256)throw new IOException("Invalid tag.");}
            if(f.getString("q").length()>1024||f.toString().length()>16000)throw new IOException("Search too long.");
        }
        write("searches.json",data.toString(),SEARCH_MAX);
    }
    JSONArray favorites()throws Exception{return new JSONArray(read("favorites.json",SEARCH_MAX,"[]"));}
    void saveFavorites(JSONArray data)throws Exception{if(data.length()>5000)throw new IOException("Too many favorites.");for(int i=0;i<data.length();i++){String tag=data.getString(i);if(tag.isEmpty()||tag.length()>256)throw new IOException("Invalid favorite tag.");}write("favorites.json",data.toString(),SEARCH_MAX);}
    JSONObject folderDecorations()throws Exception{return new JSONObject(read("folder-appearance.json",SEARCH_MAX,"{}"));}
    synchronized void saveFolderAppearance(String id,JSONObject appearance)throws Exception{
        if(!OfflineStore.id(id))throw new IOException("Invalid folder.");
        String color=appearance.getString("color"),symbol=appearance.getString("symbol");
        if(!Arrays.asList("default","red","orange","yellow","green","aqua","blue","purple","pink").contains(color)||
           !Arrays.asList("folder","camera","image","film","music","archive","download","star","book").contains(symbol)||
           !(appearance.get("pinned") instanceof Boolean))throw new IOException("Invalid folder appearance.");
        JSONObject all=folderDecorations();boolean pinned=appearance.getBoolean("pinned");
        if(!pinned&&color.equals("default")&&symbol.equals("folder"))all.remove(id);
        else all.put(id,new JSONObject().put("color",color).put("symbol",symbol).put("pinned",pinned));
        if(all.length()>2000)throw new IOException("Maximum 2,000 customized folders.");
        write("folder-appearance.json",all.toString(),SEARCH_MAX);
    }
    synchronized void clear()throws IOException{for(String name:Arrays.asList("catalog.json","searches.json","favorites.json","folder-appearance.json")){File f=new File(root,name);if(f.exists()&&!f.delete())throw new IOException("Could not remove organization data.");}root.delete();}
}
