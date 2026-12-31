package de.eaglemobile.viewer;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;

public final class PeopleBackupTest {
    interface Op{void run()throws Exception;}
    static void refused(Op op)throws Exception{
        try{op.run();throw new AssertionError("unexpected success");}
        catch(IOException|JSONException|IllegalArgumentException expected){}
    }
    static InputStream input(byte[] bytes){return new ByteArrayInputStream(bytes);}
    static byte[] gif=Base64.getDecoder().decode("R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==");
    static String addNamed(OfflineStore store,byte[] data)throws Exception{
        JSONObject row=LocalLibrary.add(store,input(data),"shared.gif","image/gif",null);
        return row.getString("id")+":"+row.getString("sha256");
    }
    static void identicalAcrossLibraries()throws Exception{
        File root=Files.createTempDirectory("label-scopes").toFile();
        Connection a=LocalLibrary.create(root,"A",""),b=LocalLibrary.create(root,"B","");
        OfflineStore first=LocalLibrary.storage(root,a.deviceId),second=LocalLibrary.storage(root,b.deviceId);
        byte[] other=gif.clone(),unlabelled=gif.clone();
        other[13]=42;unlabelled[14]=88; // Change palette bytes, keep the same filename.
        String shared=addNamed(first,gif),also=addNamed(first,other),none=addNamed(first,unlabelled);
        String twin=addNamed(second,gif);
        assert !shared.equals(twin)&&shared.split(":")[1].equals(twin.split(":")[1]);
        People left=People.open(first),right=People.open(second);
        left.create("Nova","Spark",shared);
        String nova=left.find("Spark").get(0).id;
        left.toggle(nova,also);
        left.create("Sol","Orbit",shared);
        right.create("Mica","Quartz",twin);
        People.Backup draft=People.backup(first,null);
        assert draft.links==3&&draft.skipped==0;
        refused(()->People.backup(first,second));
        refused(()->LocalLibraryArchive.export(root,b,new ByteArrayOutputStream(),draft));
        Connection eagle=new Connection("http://192.168.3.8:41732","a".repeat(64),"b".repeat(64),"c".repeat(64));
        refused(()->LocalLibraryArchive.export(root,eagle,new ByteArrayOutputStream(),draft));
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        LocalLibraryArchive.export(root,a,out,draft);
        byte[] zip=out.toByteArray();
        try(java.util.zip.ZipInputStream in=new java.util.zip.ZipInputStream(input(zip))){
            assert in.getNextEntry().getName().equals("catalog.json");
            String raw=new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
            assert raw.contains("Spark")&&raw.contains("Orbit")&&!raw.contains("Quartz")&&!raw.contains("Mica");
            assert !raw.contains(a.deviceId)&&!raw.contains(b.deviceId)&&!raw.contains(nova);
            JSONArray rows=new JSONObject(raw).getJSONArray("manualLabels");
            assert rows.length()==2;
            for(int i=0;i<rows.length();i++)
                assert rows.getJSONObject(i).keySet().equals(Set.of("name","aliases","links"));
        }
        LocalLibraryArchive.Review check=LocalLibraryArchive.review(input(zip));
        Connection restored=LocalLibraryArchive.restore(root,input(zip),check,true);
        assert !restored.deviceId.equals(a.deviceId)&&!restored.deviceId.equals(b.deviceId);
        OfflineStore copy=LocalLibrary.storage(root,restored.deviceId);
        People labels=People.open(copy);
        assert labels.find("").size()==2&&!labels.find("Spark").get(0).id.equals(nova);
        assert labels.find("Spark").get(0).links.equals(Set.of(shared,also));
        assert labels.find("Orbit").get(0).links.equals(Set.of(shared));
        assert labels.find("Quartz").isEmpty()&&!labels.linked(none)&&!labels.linked(twin);
        for(String ref:List.of(shared,also,none)){
            String[] pair=ref.split(":");
            assert copy.current.ref(pair[0],"media").revision.equals(pair[1]);
        }
        labels.clear();
        assert People.open(first).assigned().equals(Set.of(shared,also));
        assert People.open(second).find("Quartz").get(0).links.equals(Set.of(twin));
        assert !new File(new File(root,"offline"),eagle.deviceId).exists();
        for(String bad:List.of(twin,shared.split(":")[0]+":"+none.split(":")[1])){
            People.Backup broken=People.backup(first,null);
            broken.rows.getJSONObject(0).getJSONArray("links").put(0,bad);
            out.reset();LocalLibraryArchive.export(root,a,out,broken);
            byte[] wrong=out.toByteArray();
            LocalLibraryArchive.Review review=LocalLibraryArchive.review(input(wrong));
            refused(()->LocalLibraryArchive.restore(root,input(wrong),review,true));
        }
    }
    public static void main(String[] args)throws Exception{
        identicalAcrossLibraries();
        File root=Files.createTempDirectory("portable").toFile();
        Connection c=LocalLibrary.create(root,"Lab","");
        OfflineStore store=LocalLibrary.storage(root,c.deviceId);
        JSONObject row=LocalLibrary.add(store,input(gif),"a.gif","image/gif",null);
        String id=row.getString("id"),key=id+":"+row.getString("sha256");
        People p=People.open(store);
        p.create("Nova","Star",key);p.create("Sol","",key);
        p.toggle(p.find("Star").get(0).id,id+":"+"0".repeat(64));
        People.Backup review=People.backup(store,null);
        assert review.skipped==1&&review.links==2;
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        LocalLibraryArchive.export(root,c,out,review);
        byte[] zip=out.toByteArray();
        LocalLibraryArchive.Review checked=LocalLibraryArchive.review(input(zip));
        assert checked.count==2&&checked.links==2;
        refused(()->LocalLibrary.restore(root,input(zip)));
        int initial=new File(root,"offline").list().length;
        boolean[] closed={false},called={false};
        InputStream failingClose=new ByteArrayInputStream(zip){
            @Override public void close()throws IOException{throw new IOException("Simulated provider failure");}
        };
        refused(()->LocalLibraryArchive.restoreRegistered(root,failingClose,checked,true,value->called[0]=true));
        assert !called[0];
        InputStream tracked=new ByteArrayInputStream(zip){
            @Override public void close()throws IOException{closed[0]=true;super.close();}
        };
        refused(()->LocalLibraryArchive.restoreRegistered(root,tracked,checked,true,value->{
            assert closed[0]&&!value.deviceId.equals(c.deviceId);
            called[0]=true;
            assert People.open(LocalLibrary.storage(root,value.deviceId)).linked(key);
            throw new IOException("Simulated registration failure");
        }));
        assert called[0]&&new File(root,"offline").list().length==initial;
        assert People.open(store).linked(key);
        for(String dir:List.of("offline","organization","trash"))
            for(String entry:new File(root,dir).list())assert entry.equals(c.deviceId);
        Connection copy=LocalLibraryArchive.restore(root,input(zip),checked,true);
        assert !copy.deviceId.equals(c.deviceId);
        OfflineStore dest=LocalLibrary.storage(root,copy.deviceId);
        People restored=People.open(dest);
        assert restored.find("Star").get(0).links.equals(Set.of(key))&&restored.find("").size()==2;
        assert Arrays.equals(gif,Files.readAllBytes(dest.target(dest.current.ref(id,"media")).toPath()));
        restored.clear();assert People.open(store).linked(key);
        Connection no=LocalLibraryArchive.restore(root,input(zip),checked,false);
        assert People.open(LocalLibrary.storage(root,no.deviceId)).find("").isEmpty();
        out.reset();LocalLibrary.export(root,c,out);
        byte[] legacy=out.toByteArray();
        assert LocalLibraryArchive.review(input(legacy)).count==0;
        refused(()->LocalLibraryArchive.restore(root,input(legacy),checked,true));
        LocalLibrary.restore(root,input(legacy));
        People.Backup forged=People.backup(store,null);
        forged.rows.getJSONObject(0).getJSONArray("links").put(0,"different:"+row.getString("sha256"));
        out.reset();LocalLibraryArchive.export(root,c,out,forged);
        byte[] foreign=out.toByteArray();
        LocalLibraryArchive.Review wrong=LocalLibraryArchive.review(input(foreign));
        int count=new File(root,"offline").list().length;
        for(boolean include:new boolean[]{true,false}){
            refused(()->LocalLibraryArchive.restore(root,input(foreign),wrong,include));
            refused(()->LocalLibraryArchive.restore(root,input(foreign),checked,include));
        }
        assert new File(root,"offline").list().length==count;
        forged.rows.getJSONObject(0).put("embedding",new JSONArray());
        refused(()->People.portable(forged.rows,null));
        p.rename(p.find("Star").get(0).id,"Other","");
        refused(()->LocalLibraryArchive.export(root,c,new ByteArrayOutputStream(),review));
        int before=Objects.requireNonNull(new File(root,"offline").list()).length;
        refused(()->LocalLibraryArchive.restore(root,input(Arrays.copyOf(zip,zip.length/2)),checked,true));
        assert before==Objects.requireNonNull(new File(root,"offline").list()).length;
        assert People.open(store).find("Other").size()==1;
        File labels=new File(store.root,"people/labels.json");
        Files.write(labels.toPath(),new byte[]{1});
        refused(()->People.backup(store,null));
        out.reset();LocalLibrary.export(root,c,out);
        assert LocalLibraryArchive.review(input(out.toByteArray())).count==0;
        assert labels.length()==1;
    }
}
