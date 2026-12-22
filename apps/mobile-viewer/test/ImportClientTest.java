package de.eaglemobile.viewer;

import org.json.JSONObject;
import java.io.*;
import java.nio.file.Files;
import java.util.Arrays;
import static de.eaglemobile.viewer.ImportQueueTest.*;

public final class ImportClientTest {
    private static class Fake implements ImportClient.Transport {
        int prepares,uploads,checks;
        int denied;
        String uploadState="complete",statusState="complete";
        ImportQueueTest.Action duringPrepare,duringUpload;
        JSONObject receipt(ImportQueue.Entry item,String state)throws Exception{
            JSONObject response=new JSONObject().put("id",item.transferId).put("serverId",item.serverId)
                    .put("libraryId",item.libraryId).put("folderId",item.folderId)
                    .put("sha256",item.sha256).put("bytes",item.size).put("state",state);
            if("complete".equals(state))response.put("itemId","IMPORTED1");
            if("mismatch".equals(state))response.put("folderId","NOTNATURE").put("state","ready");
            return response;
        }
        public JSONObject prepare(ImportQueue.Entry item)throws Exception{
            prepares++;
            if(duringPrepare!=null)duringPrepare.run();
            if(denied!=0)throw new Connection.HttpError(denied,"Denied");
            JSONObject request=item.prepare();
            assert request.getBoolean("confirmed") && request.getString("name").equals("Mountain");
            assert request.getString("ext").equals("jpg") && request.getString("folderId").equals("NATURE");
            assert request.getString("website").equals("https://example.org");
            assert request.getJSONArray("tags").length()==2 && request.getString("annotation").equals("Description");
            return receipt(item,"ready");
        }
        public JSONObject upload(ImportQueue.Entry item,File copy,ImportClient.Progress progress)throws Exception{
            uploads++;
            assert item.state.equals(ImportQueue.UNCERTAIN);
            assert Arrays.equals(Files.readAllBytes(copy.toPath()),fixture("mountain.jpg"));
            if(duringUpload!=null)duringUpload.run();
            if(progress!=null)progress.update(copy.length(),item.size);
            if(uploadState==null)throw new IOException("ACK lost");
            return receipt(item,uploadState);
        }
        public JSONObject status(ImportQueue.Entry item)throws Exception{
            checks++;
            if(statusState==null)throw new Connection.HttpError(404,"Unknown");
            return receipt(item,statusState);
        }
    }
    private static ImportQueue.Entry edit(ImportQueue q,String id)throws Exception{
        return q.edit(id,"Mountain","NATURE","Nature","https://example.org","A,B","Description");
    }
    private static ImportQueue.Entry send(ImportQueue q,ImportQueue.Entry item,Fake fake)throws Exception{
        return ImportClient.transfer(connection("d"),q,item,true,false,new SyncClient.Cancel(),null,fake);
    }
    private static ImportQueue.Entry check(ImportQueue q,ImportQueue.Entry item,Fake fake)throws Exception{
        return ImportClient.transfer(connection("d"),q,item,false,true,new SyncClient.Cancel(),null,fake);
    }
    private static void lostReceipt(File root)throws Exception{
        Connection c=connection("d");
        ImportQueue q=new ImportQueue(root,c);
        Fake fake=new Fake();
        ImportQueue.Entry first=stage(q,"mountain.jpg");
        rejects(()->send(q,first,fake));
        ImportQueue.Entry reviewed=edit(q,first.id);
        SyncClient.Cancel cancelled=new SyncClient.Cancel();cancelled.cancel();
        rejects(()->ImportClient.transfer(c,q,reviewed,true,false,cancelled,null,fake));
        rejects(()->ImportClient.transfer(c,q,reviewed,false,false,new SyncClient.Cancel(),null,fake));
        rejects(()->ImportClient.transfer(connection("e"),q,reviewed,true,false,new SyncClient.Cancel(),null,fake));
        rejects(()->check(q,reviewed,fake));
        ImportQueue.Entry amended=edit(q,reviewed.id);
        rejects(()->send(q,reviewed,fake));
        assert fake.prepares+fake.uploads+fake.checks==0;
        fake.denied=501;
        rejects(()->send(q,amended,fake));
        ImportQueue.Entry failed=new ImportQueue(root,c).get(first.id);
        assert failed.state.equals(ImportQueue.FAILED) && failed.editable() && fake.uploads==0;
        assert failed.message.contains("destination") && !failed.transferId.equals(amended.transferId);
        fake.denied=0;
        fake.uploadState=null;
        fake.duringUpload=()->{
            ImportQueue.Entry locked=new ImportQueue(root,c).get(failed.id);
            assert locked.state.equals(ImportQueue.UNCERTAIN) && locked.transferId.equals(failed.transferId);
            rejects(()->check(q,locked,fake));
        };
        rejects(()->send(q,failed,fake));
        ImportQueue reopened=new ImportQueue(root,c);
        ImportQueue.Entry unknown=reopened.get(failed.id);
        assert !unknown.editable() && unknown.state.equals(ImportQueue.UNCERTAIN) && fake.uploads==1;
        rejects(()->send(reopened,unknown,fake));
        rejects(()->edit(reopened,unknown.id));
        rejects(()->reopened.remove(unknown.id));
        fake.statusState="mismatch";
        rejects(()->check(reopened,unknown,fake));
        fake.statusState=null;
        rejects(()->check(reopened,unknown,fake));
        fake.statusState="uncertain";
        assert check(reopened,unknown,fake).state.equals(ImportQueue.UNCERTAIN);
        fake.statusState="complete";
        ImportQueue.Entry imported=check(reopened,unknown,fake);
        assert imported.itemId.equals("IMPORTED1") && imported.importedAt>0;
        assert new ImportQueue(root,c).get(imported.id).state.equals(ImportQueue.IMPORTED);
        rejects(()->send(reopened,imported,fake));
        rejects(()->stage(reopened,"mountain.jpg"));
        assert fake.uploads==1 && fake.checks==4 && fake.prepares==2;
    }
    private static void retry(File root)throws Exception{
        Connection c=connection("d");
        ImportQueue q=new ImportQueue(root,c);
        ImportQueue.Entry reviewed=edit(q,stage(q,"mountain.jpg").id);
        Fake fake=new Fake();
        fake.uploadState="mismatch";
        rejects(()->send(q,reviewed,fake));
        ImportQueue.Entry unknown=q.get(reviewed.id);
        assert unknown.state.equals(ImportQueue.UNCERTAIN);
        fake.statusState="ready";
        ImportQueue.Entry retry=check(q,unknown,fake);
        assert retry.editable() && !retry.transferId.equals(unknown.transferId);
        rejects(()->send(q,unknown,fake));
        rejects(()->ImportClient.transfer(c,q,retry,false,false,new SyncClient.Cancel(),null,fake));
        assert fake.uploads==1;
        fake.uploadState="complete";
        long[] bytes={0};
        ImportQueue.Entry completed=ImportClient.transfer(c,q,retry,true,false,new SyncClient.Cancel(),
                (done,total)->bytes[0]=done,fake);
        assert bytes[0]==reviewed.size && fake.uploads==2 && completed.state.equals(ImportQueue.IMPORTED);
    }
    private static void cancel(File root)throws Exception{
        Connection c=connection("d");
        ImportQueue q=new ImportQueue(root,c);
        ImportQueue.Entry review=edit(q,stage(q,"mountain.jpg").id);
        Fake fake=new Fake();
        fake.duringPrepare=()->{throw new IOException("Desktop offline");};
        rejects(()->send(q,review,fake));
        ImportQueue.Entry offline=q.get(review.id);
        assert offline.editable() && q.file(offline).isFile() && fake.uploads==0;
        SyncClient.Cancel before=new SyncClient.Cancel();
        fake.duringPrepare=before::cancel;
        ImportQueue.Entry kept=ImportClient.transfer(c,q,offline,true,false,before,null,fake);
        assert kept.editable() && fake.uploads==0;
        SyncClient.Cancel during=new SyncClient.Cancel();
        fake.duringPrepare=null;
        fake.duringUpload=()->{during.cancel();during.check();};
        rejects(()->ImportClient.transfer(c,q,kept,true,false,during,null,fake));
        ImportQueue.Entry locked=new ImportQueue(root,c).get(review.id);
        assert locked.state.equals(ImportQueue.UNCERTAIN) && fake.uploads==1;
        fake.statusState="failed";
        assert check(q,locked,fake).editable() && fake.uploads==1;
    }
    private static void corrupt(File root)throws Exception{
        ImportQueue q=new ImportQueue(root,connection("d"));
        ImportQueue.Entry reviewed=edit(q,stage(q,"mountain.jpg").id);
        Fake fake=new Fake();
        try(RandomAccessFile f=new RandomAccessFile(q.file(reviewed),"rw")){f.write(0);}
        rejects(()->send(q,reviewed,fake));
        assert fake.prepares+fake.uploads==0;
    }
    public static void main(String[] args)throws Exception{
        File root=Files.createTempDirectory("import-client").toFile();
        try{
            lostReceipt(new File(root,"uncertain"));
            retry(new File(root,"safe-retry"));
            cancel(new File(root,"cancel"));
            corrupt(new File(root,"corrupt"));
            System.out.println("Reviewed destination, private copy integrity, lost ACK, status-only recovery and retry: PASS");
        }finally{deleteFixture(root);}
    }
}
