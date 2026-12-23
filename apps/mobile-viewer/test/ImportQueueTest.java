package de.eaglemobile.viewer;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class ImportQueueTest {
    private static String hex(String ch){return String.join("",Collections.nCopies(64,ch));}
    static Connection connection(String device){
        return new Connection("http://192.168.11.3:41732",hex("a"),hex("b"),hex(device),hex("c"),"Gallery","",false,false);
    }
    static byte[] fixture(String name)throws IOException {
        return Files.readAllBytes(Paths.get("plugins/mobile-connect/viewer/test/fixtures",name));
    }
    static ImportQueue.Entry stage(ImportQueue queue,String name)throws Exception {
        byte[] source=fixture(name);
        return queue.stage(new ByteArrayInputStream(source),name,"",source.length,"",null,new SyncClient.Cancel(),null);
    }
    interface Action {void run()throws Exception;}
    static void rejects(Action operation)throws Exception{
        try{operation.run();throw new AssertionError("Unexpected success");}
        catch(IOException expected){assert expected.getMessage()!=null;}
    }
    static void deleteFixture(File file)throws IOException{
        File[] children=file.listFiles();
        if(children!=null)for(File child:children)deleteFixture(child);
        Files.delete(file.toPath());
    }
    private static void downloaded(File base,Connection c,ImportQueue queue)throws Exception{
        OfflineStore offline=new OfflineStore(new File(base,"offline"),c.deviceId);
        byte[] image=fixture("forest.jpg");
        JSONObject ref=new JSONObject().put("revision",hex("7")).put("type","image/jpeg").put("size",image.length);
        OfflineStore.Ref original=new OfflineStore.Ref("SHARED",ref);
        Files.write(offline.target(original).toPath(),image);
        JSONObject row=new JSONObject().put("id","SHARED").put("folders",new JSONArray())
                .put("offlineFiles",new JSONObject().put("media",ref));
        offline.commit(new JSONObject().put("schema",1).put("deviceId",c.deviceId).put("time",1234)
                .put("items",new JSONArray().put(row)).put("folders",new JSONArray()));
        rejects(()->queue.stage(new ByteArrayInputStream(image),"different.jpg","image/jpeg",-1,"",offline,new SyncClient.Cancel(),null));
        ImportQueue other=new ImportQueue(base,connection("e"));
        rejects(()->other.stage(new ByteArrayInputStream(image),"other.jpg","image/jpeg",-1,"",offline,new SyncClient.Cancel(),null));
        assert stage(other,"forest.jpg").size==image.length;
        assert Arrays.equals(image,Files.readAllBytes(offline.target(original).toPath()));
    }
    private static void firstIdentity(File base)throws Exception{
        Connection owner=connection("f");
        owner.libraryId="";
        ImportQueue offline=new ImportQueue(base,owner);
        ImportQueue.Entry draft=stage(offline,"coast.jpg");
        assert draft.libraryId.isEmpty();
        rejects(()->offline.save(draft,"Coast","NATURE","Nature","","","",true));
        assert offline.counts().confirmed==0;
        owner.libraryId=hex("c");
        ImportQueue.Entry bound=offline.edit(draft.id,"Coast","NATURE","Nature","","","");
        assert bound.libraryId.equals(owner.libraryId);
        owner.libraryId=hex("a");
        rejects(()->offline.get(bound.id));
        rejects(()->new ImportQueue(base,owner).get(bound.id));
    }
    private static void approval(File base)throws Exception{
        Connection owner=connection("d");
        ImportQueue queue=new ImportQueue(base,owner);
        ImportQueue.Entry draft=stage(queue,"mountain.jpg");
        rejects(()->queue.save(draft,"Mountain","","","","","",true));
        rejects(()->queue.change(draft,ImportQueue.CONFIRMED,"",""));
        assert queue.counts().confirmed==0 && queue.confirmed().isEmpty();
        ImportQueue.Entry edited=queue.edit(draft.id,"Mountain","NATURE","Nature","","","First");
        rejects(()->queue.save(draft,"Old","OTHER","Other","","","",true));
        assert queue.get(draft.id).matches(edited);
        ImportQueue.Entry approved=queue.save(edited,"Lake","WATER","Water","https://example.net","Blue","New",true);
        ImportQueue reopened=new ImportQueue(base,owner);
        assert reopened.confirmed().size()==1 && reopened.confirmed().get(0).matches(approved);
        assert reopened.counts().confirmed==1 && reopened.counts().attention==0;
        assert !approved.editable() && approved.name.equals("Lake") && approved.folderId.equals("WATER");
        assert approved.state.equals(ImportQueue.CONFIRMED) && !edited.transferId.equals(approved.transferId);
        rejects(()->reopened.save(approved,"Edited","NEW","New","","","",false));
        rejects(()->reopened.remove(approved.id));
        rejects(()->reopened.undoConfirmation(edited));
        rejects(()->new ImportQueue(base,connection("e")).undoConfirmation(approved));
        assert new ImportQueue(base,connection("e")).counts().confirmed==0;
        ImportQueue.Entry undone=reopened.undoConfirmation(approved);
        assert undone.editable() && undone.state.equals(ImportQueue.DRAFT);
        assert undone.revision>approved.revision && !undone.transferId.equals(approved.transferId);
        assert undone.description.equals("New") && undone.tags.equals("Blue") && undone.folderId.equals("WATER");
        assert queue.counts().confirmed==0 && queue.confirmed().isEmpty();
        rejects(()->queue.change(approved,ImportQueue.UNCERTAIN,"",""));
        assert queue.get(draft.id).matches(undone);
        owner.libraryId=hex("7");
        rejects(queue::confirmed);
        rejects(queue::counts);
    }
    private static ImportQueue.Entry receipt(ImportQueue queue,String title)throws Exception{
        ImportQueue.Entry draft=stage(queue,"mountain.jpg");
        ImportQueue.Entry confirmed=queue.save(draft,title,"PRIVATE_FOLDER","Private album",
                "https://example.net/private","Private tags","Private notes",true);
        ImportQueue.Entry sending=queue.change(confirmed,ImportQueue.UNCERTAIN,"Awaiting acknowledgement","");
        return queue.change(sending,ImportQueue.IMPORTED,"Verified","SHARED_ITEM");
    }

    private static void history(File base)throws Exception{
        Connection first=connection("d"),second=connection("e");
        second.libraryId=hex("7");
        JSONObject empty=ImportQueue.history(base,first);
        assert empty.getInt("totalImports")==0 && empty.getJSONArray("history").length()==0;
        assert !base.exists() : "Insights created a directory";
        ImportQueue queue=new ImportQueue(base,first);
        ImportQueue.Entry draft=stage(queue,"coast.jpg");
        queue.save(stage(queue,"forest.jpg"),"Waiting","NATURE","Nature","","","",true);
        queue.change(stage(queue,"motion.gif"),ImportQueue.UNCERTAIN,"No receipt","");
        queue.change(stage(queue,"clip.mp4"),ImportQueue.FAILED,"Stopped","");
        assert ImportQueue.history(base,first).getInt("totalImports")==0;
        ImportQueue.Entry receipt=receipt(queue,"First summit");
        ImportQueue.Entry other=receipt(new ImportQueue(base,second),"Second summit");
        assert receipt.itemId.equals(other.itemId);
        File directory=new File(base,first.deviceId);
        Path record=new File(directory,receipt.id+".json").toPath();
        byte[] before=Files.readAllBytes(record);
        JSONObject report=ImportQueue.history(base,first);
        assert report.length()==2 && report.getInt("totalImports")==1;
        JSONArray history=report.getJSONArray("history");
        assert history.length()==1;
        JSONObject row=history.getJSONObject(0);
        assert row.length()==3 && row.getString("name").equals("First summit");
        assert row.getLong("importedAt")==receipt.importedAt && row.getString("ext").equals("jpg");
        assert !report.toString().contains("Private") && !report.toString().contains("https:")
                && !report.toString().contains("mountain.jpg") && !report.toString().contains(first.deviceId);
        assert Arrays.equals(before,Files.readAllBytes(record)) && queue.get(draft.id).matches(draft);
        assert queue.counts().confirmed==1 && queue.counts().attention==2;
        JSONObject otherReport=ImportQueue.history(base,second);
        assert otherReport.getInt("totalImports")==1;
        assert otherReport.getJSONArray("history").getJSONObject(0).getString("name").equals("Second summit");
        Connection reopened=new Connection(first.base,"",first.serverId,first.deviceId,first.libraryId,
                first.libraryName,"",false,true);
        assert ImportQueue.history(base,reopened).toString().equals(report.toString());
        Connection wrong=connection("d");
        wrong.libraryId=second.libraryId;
        rejects(()->ImportQueue.history(base,wrong));
        Connection wrongServer=new Connection(first.base,first.token,hex("8"),first.deviceId,
                first.libraryId,"","",false,false);
        rejects(()->ImportQueue.history(base,wrongServer));
        Connection unknown=connection("f");
        unknown.libraryId="";
        rejects(()->ImportQueue.history(base,unknown));

        // Synthetic older receipts have no retained media. History reads only the confirmed records.
        JSONObject archived=new JSONObject(new String(before,java.nio.charset.StandardCharsets.UTF_8));
        for(int i=1;i<=21;i++){
            String id=String.format(Locale.ROOT,"%064x",i);
            archived.put("id",id).put("name","Summit "+i).put("itemId","HIST_"+i)
                    .put("importedAt",receipt.importedAt-i*1000L).put("createdAt",receipt.createdAt-i*1000L);
            Files.write(new File(directory,id+".json").toPath(),archived.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        report=ImportQueue.history(base,first);
        history=report.getJSONArray("history");
        assert report.getInt("totalImports")==22 && history.length()==20;
        assert history.getJSONObject(0).getString("name").equals("First summit");
        for(int i=1;i<history.length();i++)assert history.getJSONObject(i).getString("name").equals("Summit "+i);
        // Missing identity and missing item acknowledgement must not produce a plausible partial history.
        JSONObject bad=new JSONObject(new String(before,java.nio.charset.StandardCharsets.UTF_8));
        Files.write(record,bad.put("libraryId","").toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        rejects(()->ImportQueue.history(base,first));
        Files.write(record,bad.put("libraryId",first.libraryId).put("itemId","").toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        rejects(()->ImportQueue.history(base,first));
        assert ImportQueue.history(base,second).getInt("totalImports")==1;
    }

    private static void failures(File base,Connection c,ImportQueue queue)throws Exception{
        int before=queue.list().size();
        SyncClient.Cancel ok=new SyncClient.Cancel();
        byte[] photo=fixture("coast.jpg");
        rejects(()->queue.stage(null,"x","",-1,"",null,ok,null));
        rejects(()->queue.stage(new ByteArrayInputStream(new byte[50]),"x.jpg","image/jpeg",-1,"",null,ok,null));
        rejects(()->queue.stage(new ByteArrayInputStream(photo),"x.jpg","image/gif",-1,"",null,ok,null));
        rejects(()->queue.stage(new ByteArrayInputStream(photo),"x.jpg","",photo.length+2,"",null,ok,null));
        rejects(()->queue.stage(new ByteArrayInputStream(photo),"x.jpg","",ImportQueue.MAX_BYTES+1,"",null,ok,null));
        rejects(()->queue.stage(new ByteArrayInputStream(photo),"x.jpg","",0,"",null,ok,null));
        rejects(()->queue.stage(new ByteArrayInputStream(photo),"x.jpg","",-1,"file:///invalid",null,ok,null));
        ImportQueue full=new ImportQueue(base,c,()->OfflineStore.RESERVE+1);
        rejects(()->full.stage(new ByteArrayInputStream(photo),"x.jpg","",-1,"",null,ok,null));
        rejects(()->full.stage(new ByteArrayInputStream(photo),"x.jpg","",photo.length,"",null,ok,null));
        InputStream interrupted=new InputStream(){
            int n=0;
            public int read()throws IOException{if(n==20)throw new IOException("Provider stopped");return photo[n++]&255;}
        };
        rejects(()->queue.stage(interrupted,"broken.jpg","image/jpeg",-1,"",null,ok,null));
        SyncClient.Cancel cancel=new SyncClient.Cancel();
        rejects(()->queue.stage(new ByteArrayInputStream(photo),"cancel.jpg","image/jpeg",-1,"",null,cancel,(n,total)->cancel.cancel()));
        assert new ImportQueue(base,c).list().size()==before;
        assert new File(base,c.deviceId).listFiles((dir,n)->n.endsWith(".part")).length==0;
    }
    public static void main(String[] args)throws Exception{
        File root=Files.createTempDirectory("import-queue").toFile();
        try{
            Connection c=connection("d");
            ImportQueue queue=new ImportQueue(root,c);
            byte[] photo=fixture("mountain.jpg");
            long[] copied={0};
            ImportQueue.Entry first=queue.stage(new ByteArrayInputStream(photo),"../photos/Image.jpeg","image/jpeg",-1,
                    "https://example.org/a",null,new SyncClient.Cancel(),(n,total)->copied[0]=n);
            assert copied[0]==photo.length && first.filename.equals("Image.jpeg") && first.name.equals("Image");
            assert first.ext.equals("jpg") && first.size==photo.length && first.url.equals("https://example.org/a");
            assert first.editable() && first.folderId.isEmpty() && first.state.equals(ImportQueue.DRAFT);
            assert Arrays.equals(photo,Files.readAllBytes(queue.file(first).toPath()));
            rejects(()->stage(queue,"mountain.jpg"));
            assert stage(queue,"motion.gif").mime.equals("image/gif");
            assert stage(queue,"clip.mp4").mime.equals("video/mp4");
            assert queue.list().size()==3;
            ImportQueue.Entry edited=queue.edit(first.id,"Mountain","NATURE","Nature","https://example.org/test",
                    "West, East, West","Details\nMore");
            ImportQueue.Entry reopened=new ImportQueue(root,c).get(edited.id);
            assert reopened.name.equals("Mountain") && reopened.tags.equals("West, East");
            assert reopened.description.equals("Details\nMore") && reopened.folderId.equals("NATURE");
            assert reopened.url.equals("https://example.org/test") && reopened.createdAt==first.createdAt;
            assert reopened.sha256.equals(first.sha256) && !edited.transferId.equals(first.transferId);
            rejects(()->queue.edit(first.id,"../path","NATURE","","","",""));
            rejects(()->queue.edit(first.id,"CON","NATURE","","","",""));
            rejects(()->queue.edit(first.id,"Title","../missing","","","",""));
            rejects(()->queue.edit(first.id,"Title","NATURE","","https://user:name@example.org","",""));
            rejects(()->queue.get("../other"));
            rejects(()->new ImportQueue(root,connection("e")).get(first.id));
            firstIdentity(root);
            approval(new File(root,"approval"));
            history(new File(root,"history"));
            downloaded(root,c,queue);
            failures(root,c,queue);
            queue.remove(edited.id);
            assert queue.list().size()==2;
            assert Arrays.equals(photo,fixture("mountain.jpg"));
            System.out.println("Private import copies, atomic drafts, scoped receipt history, duplicate detection, cancellation and free space: PASS");
        }finally{deleteFixture(root);}
    }
}
