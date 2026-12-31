package de.eaglemobile.viewer;

import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

public final class LocalLibraryTest {
    private static final byte[] GIF = Base64.getDecoder().decode("R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==");
    private static final byte[] PNG = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aC7sAAAAASUVORK5CYII=");
    private static final String PAIRED = "a".repeat(64), TOKEN = "e".repeat(64);

    private interface Action { void run() throws Exception; }
    private static void reject(Action action) throws Exception {
        try { action.run(); throw new AssertionError("Unexpected success"); }
        catch (IOException | JSONException expected) {}
    }
    private static ByteArrayInputStream stream(byte[] bytes) { return new ByteArrayInputStream(bytes); }
    private static JSONArray list(String... items) { return new JSONArray(Arrays.asList(items)); }
    private static JSONObject op(String name) throws Exception { return new JSONObject().put("op",name); }
    private static JSONObject apply(OfflineStore store, JSONObject command) throws Exception {
        return LocalLibrary.command(store,command,false);
    }
    private static String folder(OfflineStore store, String name, String parent) throws Exception {
        return apply(store,op("folder-create").put("name",name).put("parentId",parent))
                .getJSONObject("operation").getString("id");
    }

    private static void independent(File root) throws Exception {
        Connection first = LocalLibrary.create(root,"On device","Personal");
        Connection next = LocalLibrary.create(root,"On device","");
        Connection paired = new Connection("http://192.168.3.8:41732",TOKEN,"b".repeat(64),PAIRED);
        LibraryRegistry registry = new LibraryRegistry();
        registry.add(paired); registry.add(first); registry.add(next);
        registry.rename(first.deviceId,"Sketches");
        LibraryRegistry restored = LibraryRegistry.decode(new JSONObject(registry.encode().toString()));
        assert restored.active().local() && restored.list().size()==3;
        assert restored.select(first.deviceId).displayName().equals("Sketches");
        assert !restored.select(PAIRED).local() && restored.active().token.equals(TOKEN);
        assert !restored.disconnect(PAIRED).local();
        reject(() -> restored.disconnect(first.deviceId));
        reject(first::check);
        reject(() -> restored.add(new Connection("",TOKEN,"",LocalLibrary.id()+LocalLibrary.id())));
        reject(() -> LocalLibrary.create(root,"  ",""));
        OfflineStore one = LocalLibrary.storage(root,first.deviceId), two = LocalLibrary.storage(root,next.deviceId);
        assert one.current.count==0 && one.current.localLibrary && one.document().optBoolean("localLibrary");
        OfflineStore eagle = new OfflineStore(new File(root,"offline"), PAIRED);
        reject(() -> LocalLibrary.add(eagle,stream(GIF),"a.gif","image/gif",null));
        assert eagle.current==null;
        reject(() -> LocalLibrary.add(one,stream(GIF),"a.png","image/png",null));
        reject(() -> LocalLibrary.add(one,stream(new byte[]{1,2}),"a.mp4","video/mp4",null));
        reject(() -> LocalLibrary.add(one,new InputStream(){
            @Override public int read() throws IOException { throw new IOException("Provider stopped"); }
        },"a.gif","image/gif",null));
        assert one.current.count==0 && Objects.requireNonNull(one.media.list()).length==0;
        JSONObject row = LocalLibrary.add(one,stream(GIF),"../a.gif","image/gif",null);
        assert !row.getString("name").contains("/") && row.getString("ext").equals("gif");
        assert row.getInt("width")==1 && row.getInt("height")==1;
        assert Arrays.equals(GIF, Files.readAllBytes(one.target(one.current.ref(row.getString("id"),"media")).toPath()));
        try { LocalLibrary.add(one,stream(GIF),"renamed.gif",null,null); throw new AssertionError("Duplicate accepted"); }
        catch (LocalLibrary.Duplicate duplicate) { assert duplicate.id.equals(row.getString("id")); }
        assert one.current.count==1 && two.current.count==0;
        LocalLibrary.add(two,stream(GIF),"same.gif",null,null);
        assert two.current.count==1 && !two.current.index.containsKey(row.getString("id"));
        reject(one::clear);
        OfflineStore stale = LocalLibrary.storage(root,first.deviceId);
        LocalLibrary.add(one,stream(PNG),"new.png","image/png",null);
        reject(() -> LocalLibrary.updateProfile(stale,"Stale",""));
        reject(()->stale.withLocalLabels(stale.current,()->{throw new AssertionError("Stale label write");}));
        stale.prune(null);
        assert LocalLibrary.storage(root,first.deviceId).current.count==2;
    }

    private static void organize(File root) throws Exception {
        Connection c = LocalLibrary.create(root,"Organization","");
        OfflineStore off = LocalLibrary.storage(root,c.deviceId);
        String top = folder(off,"Landscapes",null), sub = folder(off,"Coasts",top);
        reject(() -> folder(off,"Invalid","missing"));
        String a = LocalLibrary.add(off,stream(GIF),"art.gif","image/gif",new JSONObject()
                .put("tags",list("Red","Light")).put("folders",list(sub))).getString("id");
        String b = LocalLibrary.add(off,stream(PNG),"reef.png","image/png",null).getString("id");
        assert off.current.folderCounts.get(top)==1 && off.current.folderCounts.get(sub)==1;
        Map<String,JSONObject> changes = new LinkedHashMap<>();
        changes.put(a,new JSONObject().put("rating",5).put("annotation","Before"));
        changes.put(b,new JSONObject().put("folders",list("unknown")));
        reject(() -> LocalLibrary.editMany(off,changes));
        assert off.row(a).getInt("rating")==0;
        changes.put(b,new JSONObject().put("tags",list("red")).put("url","https://example.org"));
        assert LocalLibrary.editMany(off,changes)==2;
        assert off.row(b).getJSONArray("tags").getString(0).equals("Red");
        assert off.row(a).getInt("rating")==5 && off.row(a).getString("annotation").equals("Before");
        JSONObject group = apply(off,op("group-create").put("name","Colors").put("color","aqua")
                .put("tags",list("Red"))).getJSONArray("groups").getJSONObject(0);
        JSONObject merge = op("tag-merge-many").put("sources",list("Red","Light")).put("target","Day");
        JSONObject preview = LocalLibrary.command(off,merge,true);
        assert preview.getInt("affected")==2;
        assert LocalLibrary.organization(off).getJSONObject("counts").getInt("Red")==2;
        LocalLibrary.edit(off,a,new JSONObject().put("name","Forest"));
        reject(() -> apply(off,preview.put("op","tag-merge-many")));
        JSONObject merged = apply(off,LocalLibrary.command(off,merge,true).put("op","tag-merge-many"));
        assert merged.getJSONObject("counts").getInt("Day")==2 && merged.getJSONArray("merged").length()==1;
        assert merged.getJSONArray("groups").getJSONObject(0).getJSONArray("tags").getString(0).equals("Day");
        reject(() -> apply(off,op("group-delete").put("id",group.getString("id")).put("base",group)));
        JSONObject split = LocalLibrary.command(off,op("tag-split").put("target","Day"),true);
        assert split.getInt("changed")==2 && split.getJSONArray("replacement").length()==2;
        apply(off,split.put("op","tag-split"));
        JSONObject remove = LocalLibrary.command(off,op("tag-remove-media").put("tags",list("Red")),true);
        assert remove.getInt("affected")==2;
        apply(off,remove.put("op","tag-remove-media"));
        JSONObject catalog=LocalLibrary.organization(LocalLibrary.storage(root,c.deviceId));
        assert catalog.getJSONObject("counts").getInt("Red")==0 && catalog.getJSONObject("counts").getInt("Light")==2;
        assert off.tags().contains("Red") && off.tags().contains("Light");
    }

    private static byte[] tamper(byte[] backup, String mode) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        java.security.MessageDigest sha=java.security.MessageDigest.getInstance("SHA-256");
        boolean metadata=Arrays.asList("name","url","unknown-text","nested-text").contains(mode);
        try (ZipInputStream zip = new ZipInputStream(stream(backup)); ZipOutputStream changed = new ZipOutputStream(out)) {
            for (ZipEntry file; (file=zip.getNextEntry())!=null;) {
                String name=file.getName();
                byte[] bytes=zip.readAllBytes();
                if (name.startsWith("media/") && mode.equals("replace")) bytes[5]^=1;
                if (name.equals("catalog.json") && mode.equals("path")) name="../other-library";
                if (name.equals("complete.sha256") && mode.equals("incomplete")) break;
                if (name.equals("catalog.json") && mode.equals("nested")) bytes="[".repeat(5000).getBytes();
                if (metadata && name.equals("catalog.json")) {
                    JSONObject catalog=new JSONObject(new String(bytes,java.nio.charset.StandardCharsets.UTF_8));
                    JSONObject item=catalog.getJSONArray("items").getJSONObject(0);
                    JSONObject text=new JSONObject().put("name","Original?");
                    item.put("archivedText",text);
                    if (mode.equals("name")) item.put("name","../outside");
                    if (mode.equals("url")) item.put("url","file:///local");
                    if (mode.equals("unknown-text")) text.put("path","outside");
                    if (mode.equals("nested-text")) text.put("url",new JSONObject());
                    bytes=catalog.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                }
                // Supply a consistent catalog digest so field validation must reject the data.
                if (metadata && name.endsWith(".json")) sha.update(bytes);
                if (metadata && name.equals("complete.sha256"))
                    bytes=ImportQueue.digest(sha).getBytes(java.nio.charset.StandardCharsets.US_ASCII);
                changed.putNextEntry(new ZipEntry(name)); changed.write(bytes); changed.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static void transfers(File root)throws Exception{
        Connection library=LocalLibrary.create(root,"Transfers","");
        OfflineStore store=LocalLibrary.storage(root,library.deviceId);
        String id=LocalLibrary.add(store,stream(PNG),"test.png","image/png",null).getString("id");
        OfflineStore.Snapshot selected=store.current;
        Path file=store.target(selected.ref(id,"media")).toPath();
        byte[] altered=PNG.clone();altered[altered.length-1]^=1;
        Files.write(file,altered);
        assert store.complete(selected.ref(id,"media"));
        ByteArrayOutputStream destination=new ByteArrayOutputStream();
        reject(()->LocalLibrary.exportOriginal(store,selected,id,()->{throw new AssertionError("Opened destination");}));
        assert destination.size()==0;
        Files.write(file,PNG);
        LocalLibrary.exportOriginal(store,selected,id,()->destination);
        assert Arrays.equals(PNG,destination.toByteArray());
        reject(()->LocalLibrary.exportOriginal(store,selected,id,()->{
            Files.write(file,altered);
            return new ByteArrayOutputStream();
        }));
        Files.write(file,PNG);
        reject(()->LocalLibrary.exportOriginal(store,selected,id,()->new ByteArrayOutputStream(){
            @Override public void close()throws IOException{throw new IOException("Provider unavailable");}
        }));
        Connection other=LocalLibrary.create(root,"Separate","");
        OfflineStore second=LocalLibrary.storage(root,other.deviceId);
        reject(()->LocalLibrary.exportOriginal(second,selected,id,()->{throw new AssertionError();}));
        OfflineStore old=LocalLibrary.storage(root,library.deviceId);
        // Stop before the first read, after a chunk and at EOF.
        for(int cut:new int[]{0,1,2}){
            int[] reads={0};
            InputStream interrupted=new ByteArrayInputStream(GIF){
                @Override public int read(byte[] b,int offset,int len){
                    if(reads[0]>=cut)throw new AssertionError("Continued after stop");
                    reads[0]++;
                    return super.read(b,offset,len);
                }
            };
            reject(()->LocalLibrary.add(store,interrupted,"stop.gif",null,null,GIF.length,null,()->reads[0]>=cut));
            assert store.current==selected&&store.current.count==1;
            assert !new File(store.root,"incoming").exists();
        }
        LocalLibrary.add(store,stream(GIF),"retry.gif",null,null);
        assert store.current.count==2;
        reject(()->LocalLibrary.exportOriginal(store,selected,id,()->{throw new AssertionError();}));
        reject(()->LocalLibrary.exportOriginal(old,old.current,id,()->{throw new AssertionError();}));
        assert Arrays.equals(PNG,Files.readAllBytes(file));
        staleBackup(root,library,()->LocalLibrary.updateProfile(store,"Updated during export",""));
        ByteArrayOutputStream retry=new ByteArrayOutputStream();
        LocalLibrary.export(root,library,retry);
        Connection restored=LocalLibrary.restore(root,stream(retry.toByteArray()));
        OfflineStore copy=LocalLibrary.storage(root,restored.deviceId);
        assert copy.current.count==2&&copy.document().getString("description").equals("Updated during export");
        assert Arrays.equals(PNG,Files.readAllBytes(copy.target(copy.current.ref(id,"media")).toPath()));
        assert second.current.count==0;
    }

    private static void staleBackup(File root,Connection library,Action change)throws Exception{
        // A second writer changes the catalog as the stream flushes its media.
        ByteArrayOutputStream stale=new ByteArrayOutputStream(){
            boolean changed;
            @Override public void flush()throws IOException{
                if(changed)return;
                changed=true;
                try{change.run();}
                catch(Exception e){throw new AssertionError(e);}
            }
        };
        reject(()->LocalLibrary.export(root,library,stale));
        reject(()->LocalLibrary.restore(root,stream(stale.toByteArray())));
    }

    private static void archive(File root) throws Exception {
        Connection c=LocalLibrary.create(root,"Archive","Description");
        OfflineStore off=LocalLibrary.storage(root,c.deviceId);
        String f=folder(off,"Design",null);
        String a=LocalLibrary.add(off,stream(GIF),"cover.gif","image/gif",new JSONObject().put("folders",list(f))).getString("id");
        String b=LocalLibrary.add(off,stream(PNG),"trash.png","image/png",new JSONObject().put("folders",list(f))).getString("id");
        LocalLibrary.updateProfile(off,"New description",a);
        reject(() -> LocalLibrary.updateProfile(off,"bad","unknown"));
        LocalTrashStore trash=new LocalTrashStore(new File(root,"trash"),c.deviceId);
        trash.move(off,Collections.singleton(b),false); trash.reconcile(off);
        assert off.current.count==1 && trash.page(0).getInt("total")==1;
        apply(off,op("folder-save").put("id",f).put("name","Updated").put("description","")
                .put("base",new JSONObject().put("name","Design").put("description","")));
        OrganizationStore settings=new OrganizationStore(new File(root,"organization"),c.deviceId);
        settings.saveFolderAppearance(f,new JSONObject().put("color","blue").put("symbol","film").put("pinned",true));
        settings.saveSearches(new JSONArray().put(new JSONObject().put("id","a").put("name","Favorites")
                .put("sort","rating-desc").put("filter",new JSONObject().put("include",list()).put("exclude",list()).put("q","sea"))));
        staleBackup(root,c,()->settings.saveFavorites(list("Blue")));
        staleBackup(root,c,()->trash.storage.commit(trash.storage.document()));
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        LocalLibrary.export(root,c,bytes);
        byte[] zip=bytes.toByteArray();
        try (ZipInputStream in=new ZipInputStream(stream(zip))) {
            while (in.getNextEntry()!=null) {
                String content=new String(in.readAllBytes(),java.nio.charset.StandardCharsets.ISO_8859_1);
                assert !content.contains(c.deviceId) && !content.contains(TOKEN);
            }
        }
        int count=Objects.requireNonNull(new File(root,"offline").list()).length;
        for (String mode : Arrays.asList("replace","path","incomplete","nested","name","url","unknown-text","nested-text")) {
            reject(() -> LocalLibrary.restore(root,stream(tamper(zip,mode))));
            assert Objects.requireNonNull(new File(root,"offline").list()).length==count;
        }
        Connection restored=LocalLibrary.restore(root,stream(zip));
        assert restored.local() && !c.deviceId.equals(restored.deviceId) && restored.displayName().equals("Archive");
        OfflineStore copy=LocalLibrary.storage(root,restored.deviceId);
        JSONObject profile=LocalLibrary.profile(copy);
        assert profile.getString("description").equals("New description") && profile.getString("coverId").equals(a);
        OrganizationStore local=new OrganizationStore(new File(root,"organization"),restored.deviceId);
        assert local.searches().length()==1 && local.folderDecorations().getJSONObject(f).getBoolean("pinned");
        LocalTrashStore bin=new LocalTrashStore(new File(root,"trash"),restored.deviceId);
        bin.restore(copy,Collections.singleton(b));
        assert copy.current.count==2 && !copy.current.restored.contains(b);
        assert copy.document().getJSONArray("folders").getJSONObject(0).getString("name").equals("Updated");
        assert Arrays.equals(PNG,Files.readAllBytes(copy.target(copy.current.ref(b,"media")).toPath()));
        bin.move(copy,Collections.singleton(a),false); bin.reconcile(copy); bin.delete(Collections.singleton(a),false);
        assert copy.current.count==1 && bin.hidden().isEmpty() && LocalLibrary.profile(copy).getString("coverId").isEmpty();
        assert LocalLibrary.storage(root,c.deviceId).current.count==1 && trash.hasData();
    }

    private static void webFolders(File root) throws Exception {
        Connection c=LocalLibrary.create(root,"Collect","");
        OfflineStore off=LocalLibrary.storage(root,c.deviceId);
        assert LocalLibrary.captureFolders(off).isEmpty();
        String top=folder(off,"Reference",null), sub=folder(off,"Night",top);
        String other=folder(off,"Night",null);
        List<LocalLibrary.CaptureFolder> options=LocalLibrary.captureFolders(off);
        assert options.size()==3;
        LocalLibrary.CaptureFolder selected=options.stream().filter(x->x.id.equals(sub)).findFirst().get();
        assert selected.toString().contains("Reference")&&selected.toString().contains("Night");
        assert options.stream().anyMatch(x->x.id.equals(other)&&!x.toString().equals(selected.toString()));
        reject(()->LocalLibrary.add(off,stream(GIF),"item.gif","image/gif",new JSONObject().put("folders",list("gone"))));
        assert off.current.count==0;
        JSONObject patch=new JSONObject().put("tags",list("Web")).put("url","https://example.org/a");
        selected.assign(patch);
        JSONObject row=LocalLibrary.add(off,stream(GIF),"item.gif","image/gif",patch);
        assert row.getJSONArray("folders").getString(0).equals(sub);
        assert row.getJSONArray("tags").getString(0).equals("Web");
        assert off.current.folderCounts.get(top)==1;
        reject(()->LocalLibrary.add(off,stream(GIF),"item.gif","image/gif",new JSONObject().put("folders",list(other))));
        assert off.current.count==1&&off.row(row.getString("id")).getJSONArray("folders").getString(0).equals(sub);
    }
    public static void main(String[] args) throws Exception {
        File root=Files.createTempDirectory("local-library-test").toFile();
        try { transfers(root); independent(root); organize(root); archive(root); webFolders(root); }
        finally {
            try (java.util.stream.Stream<Path> paths=Files.walk(root.toPath())) {
                paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
            }
        }
    }
}
