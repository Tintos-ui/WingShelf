package de.eaglemobile.viewer;

import org.json.*;
import java.util.*;
import java.io.*;
import java.nio.file.*;

public final class LibraryLinkTest {
    static final byte[] GIF=Base64.getDecoder().decode("R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==");
    static final Connection peer=new Connection("http://192.168.3.8:41732","a".repeat(64),"b".repeat(64),
        "c".repeat(64),"d".repeat(64),"Studio","",false,false);
    static final class Fake implements ImportClient.Transport,SyncClient.Transport {
        int uploads,checks,writes;
        boolean interrupt,stale;
        JSONObject row;
        JSONObject receipt(ImportQueue.Entry item,String state)throws Exception{
            return new JSONObject().put("id",item.transferId).put("serverId",item.serverId)
                .put("libraryId",item.libraryId).put("folderId",item.folderId)
                .put("sha256",item.sha256).put("bytes",item.size).put("state",state).put("itemId","REMOTE");
        }
        public JSONObject prepare(ImportQueue.Entry item)throws Exception{
            assert "DEST".equals(item.folderId);return receipt(item,"ready");
        }
        public JSONObject upload(ImportQueue.Entry item,File bytes,ImportClient.Progress callback)throws Exception{
            uploads++;assert Arrays.equals(GIF,Files.readAllBytes(bytes.toPath()));row=fixture();
            if(interrupt)throw new IOException("lost response");
            return receipt(item,"complete");
        }
        public JSONObject status(ImportQueue.Entry item)throws Exception{checks++;return receipt(item,"complete");}
        JSONObject fixture()throws Exception{
            return new JSONObject().put("id","REMOTE").put("ext","gif").put("name","Test").put("rating",0)
                .put("url","").put("annotation","").put("tags",new JSONArray()).put("folders",new JSONArray().put("DEST"));
        }
        public JSONObject post(String url,JSONObject body,int limit,SyncClient.Cancel cancel)throws Exception{
            if(url.endsWith("/plan")){
                assert body.getJSONArray("folders").getString(0).equals("DEST")&&!body.getBoolean("all");
                return new JSONObject().put("planId","e".repeat(48)).put("total",row==null?0:1)
                    .put("folders",new JSONArray().put(new JSONObject().put("id","DEST").put("name","Studio").put("parentId","")));
            }
            if(url.endsWith("/metadata"))return new JSONObject().put("items",new JSONArray().put(EditJournal.copy(row)));
            assert url.endsWith("/edit")&&body.getString("id").equals("REMOTE");
            if(stale)return new JSONObject().put("status","conflict");
            assert EditJournal.equal(body.getJSONArray("expectedFolders"),row.getJSONArray("folders"));
            JSONObject patch=body.getJSONObject("patch");
            for(String key:patch.keySet())assert EditJournal.equal(row.get(key),body.getJSONObject("base").get(key));
            assert !patch.has("folders");writes++;row=EditJournal.overlay(row,patch);
            return new JSONObject().put("current",EditJournal.fields(row)).put("status","saved");
        }
        public JSONObject get(String url,int limit,SyncClient.Cancel cancel)throws Exception{
            assert url.contains("/page?");
            JSONObject file=new JSONObject().put("size",GIF.length).put("type","image/gif").put("revision","f".repeat(64));
            JSONObject data=new JSONObject().put("item",EditJournal.copy(row)).put("files",new JSONObject().put("media",file));
            return new JSONObject().put("total",1).put("next",1).put("rows",new JSONArray().put(data)).put("skipped",new JSONArray());
        }
        public void download(String route,File partial,OfflineStore.Ref ref,SyncClient.Cancel cancel,SyncClient.ByteProgress progress)throws Exception{
            assert route.contains("id=REMOTE");Files.write(partial.toPath(),GIF);
        }
    }
    private static LibraryLink review(File files,OfflineStore off,Fake fake)throws Exception{
        LibraryLink link=new LibraryLink(files,off,peer,"DEST","Destination",fake,new SyncClient.Cancel(),fake);
        link.preview(text->{});return link;
    }
    private static void run(File files)throws Exception{
        Fake fake=new Fake();
        Connection device=LocalLibrary.create(files,"Offline","");
        OfflineStore off=LocalLibrary.storage(files,device.deviceId);
        String id=LocalLibrary.add(off,new ByteArrayInputStream(GIF),"Test.gif","image/gif",null).getString("id");
        LibraryLink link=review(files,off,fake);
        assert link.changes.size()==1&&link.changes.get(0).kind==LibraryLink.Kind.SEND&&fake.uploads==0;
        fake.interrupt=true;
        try{link.apply(link.changes,text->{});throw new AssertionError();}catch(IOException expected){}
        assert fake.uploads==1&&off.current.count==1;
        fake.interrupt=false;
        off=LocalLibrary.storage(files,device.deviceId);
        link=review(files,off,fake);
        assert link.changes.size()==1&&link.changes.get(0).kind==LibraryLink.Kind.RESUME;
        assert link.apply(link.changes,text->{})==1&&fake.uploads==1&&fake.checks==1;
        try(java.util.stream.Stream<Path> paths=Files.walk(new File(files,"library-links").toPath())){
            assert paths.noneMatch(path->path.toString().contains("outbox-")&&path.toString().endsWith(".bin"));
        }
        assert review(files,off,fake).changes.isEmpty();
        LocalLibrary.edit(off,id,new JSONObject().put("rating",5));
        fake.row.put("annotation","Desktop");
        link=review(files,off,fake);assert link.changes.size()==1;
        LibraryLink.Change mixed=link.changes.get(0);
        assert mixed.conflicts.isEmpty()&&mixed.toEagle.getInt("rating")==5&&mixed.toPhone.getString("annotation").equals("Desktop");
        link.apply(link.changes,text->{});
        assert fake.writes==1&&fake.row.getInt("rating")==5&&off.row(id).getString("annotation").equals("Desktop");
        LocalLibrary.edit(off,id,new JSONObject().put("name","Android"));
        fake.row.put("name","Desktop");
        link=review(files,off,fake);
        assert link.changes.get(0).conflicts.equals(Collections.singletonList("name"));
        try{link.apply(link.changes,text->{});throw new AssertionError();}catch(IOException expected){}
        assert fake.writes==1;
        link.changes.get(0).resolve("name",true);fake.stale=true;
        try{link.apply(link.changes,text->{});throw new AssertionError();}catch(IOException expected){}
        assert fake.writes==1;
        fake.stale=false;link=review(files,off,fake);
        link.changes.get(0).resolve("name",false);link.apply(link.changes,text->{});
        assert off.row(id).getString("name").equals("Desktop");
        LocalLibrary.edit(off,id,new JSONObject().put("url","https://example.org"));
        link=review(files,off,fake);
        fake.row.put("folders",new JSONArray().put("OTHER"));
        try{link.apply(link.changes,text->{});throw new AssertionError();}catch(IOException expected){}
        fake.row.put("folders",new JSONArray().put("DEST"));
        fake.row.put("rating",4);
        try{link.apply(link.changes,text->{});throw new AssertionError();}catch(IOException expected){}
        assert fake.writes==1;
        OfflineStore other=LocalLibrary.storage(files,LocalLibrary.create(files,"Other","").deviceId);
        link=review(files,other,fake);
        assert link.changes.size()==1&&link.changes.get(0).kind==LibraryLink.Kind.RECEIVE;
        link.apply(link.changes,text->{});link.clearPreview();
        assert other.current.count==1&&review(files,other,fake).changes.isEmpty();
        JSONObject copied=other.document().getJSONArray("items").getJSONObject(0);
        assert copied.getJSONArray("folders").length()==0&&copied.getInt("rating")==4;
        new LocalTrashStore(new File(files,"trash"),other.deviceId).move(other,Collections.singleton(copied.getString("id")),false);
        new LocalTrashStore(new File(files,"trash"),other.deviceId).reconcile(other);
        assert other.current.count==0&&review(files,other,fake).changes.isEmpty()&&fake.row!=null;
        fake.row=null;
        link=review(files,off,fake);
        assert link.skipped==1&&link.changes.isEmpty()&&off.current.count==1;
        assert fake.uploads==1&&fake.writes==1;
    }
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("manual-link");
        try{run(root.toFile());}
        finally{try(java.util.stream.Stream<Path> files=Files.walk(root)){
            for(Path path:files.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.deleteIfExists(path);
        }}
    }
}
