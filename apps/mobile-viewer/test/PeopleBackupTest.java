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
    public static void main(String[] args)throws Exception{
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
