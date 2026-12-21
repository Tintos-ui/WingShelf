package de.eaglemobile.viewer;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class MetadataSyncTest {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    static JSONObject obj(String key,Object value){return new JSONObject().put(key,value);}
    static class Fake implements SyncClient.Transport {
        final Map<String,JSONObject> remote=new HashMap<>();
        boolean loseAck=false,fail=false;
        int writes=0,downloads=0;
        public JSONObject get(String route,int max,SyncClient.Cancel cancel){throw new AssertionError("unexpected GET");}
        public void download(String route,File partial,OfflineStore.Ref ref,SyncClient.Cancel cancel,SyncClient.ByteProgress progress){downloads++;throw new AssertionError("metadata must not download media");}
        public JSONObject post(String route,JSONObject body,int max,SyncClient.Cancel cancel)throws Exception{
            cancel.check();
            if(route.endsWith("/edit")){
                if(fail)throw new Connection.HttpError(503,"offline");
                String id=body.getString("id");JSONObject current=remote.get(id),base=body.getJSONObject("base"),patch=body.getJSONObject("patch");JSONArray conflicts=new JSONArray();
                for(String k:EditJournal.FIELDS)if(patch.has(k)&&!EditJournal.equal(current.get(k),base.get(k))&&!EditJournal.equal(current.get(k),patch.get(k)))conflicts.put(k);
                if(conflicts.length()>0)return new JSONObject().put("status","conflict").put("current",current).put("fields",conflicts);
                boolean diff=false;for(String k:EditJournal.FIELDS)if(patch.has(k)&&!EditJournal.equal(current.get(k),patch.get(k))){current.put(k,patch.get(k));diff=true;}
                if(diff)writes++;
                if(loseAck){loseAck=false;throw new IOException("lost acknowledgement");}
                return new JSONObject().put("status","saved").put("current",current);
            }
            if(route.endsWith("/metadata")){
                JSONArray rows=new JSONArray(),ids=body.getJSONArray("ids");for(int i=0;i<ids.length();i++){String id=ids.getString(i);if(remote.containsKey(id))rows.put(remote.get(id));}
                return new JSONObject().put("items",rows).put("folders",new JSONArray().put(new JSONObject().put("id","F").put("name","Renamed folder").put("depth",0)));
            }
            throw new AssertionError("Unexpected route "+route);
        }
    }
    static MetadataSync.Result run(Fake f,EditJournal j,OfflineStore off,boolean enabled)throws Exception{return MetadataSync.run(f,j,off,enabled,new SyncClient.Cancel());}
    public static void main(String[] args)throws Exception{
        File root=Files.createTempDirectory("wingshelf-edits").toFile();
        try{
            String id=OfflineSyncTest.repeat("d",64);File storage=new File(root,"offline"),edits=new File(root,"edits");
            OfflineStore off=new OfflineStore(storage,id);OfflineSyncTest.Fake bytes=new OfflineSyncTest.Fake();OfflineSyncTest.run(bytes,off);
            OfflineStore.Snapshot before=off.current;
            Fake fake=new Fake();for(String item:Arrays.asList("A","B"))fake.remote.put(item,EditJournal.fields(off.row(item)).put("id",item));
            EditJournal j=new EditJournal(edits,id);
            JSONObject base=EditJournal.fields(off.row("A"));
            j.stage("A",base,EditJournal.overlay(base,obj("annotation","Offline 🦅\nnotes")));
            j=new EditJournal(edits,id);check(j.count()==1,"persistent pending edit");
            check(new EditJournal(edits,OfflineSyncTest.repeat("e",64)).count()==0,"per-pairing scope");
            fake.remote.get("A").put("rating",5);
            check(run(fake,j,off,false).sent==0&&j.count()==1&&fake.writes==0,"read-only retains local edit");
            check(off.row("A").getInt("rating")==5,"desktop-to-mobile metadata");
            fake.loseAck=true;try{run(fake,j,off,true);throw new AssertionError("lost ack must abort");}catch(IOException expected){}
            check(j.count()==1&&fake.writes==1,"lost ack retained");
            run(fake,j,off,true);check(j.count()==0&&fake.writes==1,"idempotent retry");
            check(off.row("A").getString("annotation").equals("Offline 🦅\nnotes")&&off.row("A").getInt("rating")==5,"field-level merge");
            check(OfflineStore.sameMedia(before,off.current)&&off.current.bytes==before.bytes&&fake.downloads==0,"no media transfer");
            base=EditJournal.fields(off.row("A"));
            j.stage("A",base,EditJournal.overlay(base,new JSONObject().put("annotation","Mobile").put("rating",4)));
            fake.remote.get("A").put("annotation","Desktop");
            run(fake,j,off,true);check(j.conflicts()==1&&fake.remote.get("A").getInt("rating")==5,"conflict no partial write");
            j=new EditJournal(edits,id);check(j.conflicts()==1,"persistent conflict");
            j.resolve("A","desktop",null);run(fake,j,off,true);
            check(j.count()==0&&fake.remote.get("A").getString("annotation").equals("Desktop")&&fake.remote.get("A").getInt("rating")==4,"desktop resolution keeps nonconflicting edit");
            base=EditJournal.fields(off.row("A"));j.stage("A",base,EditJournal.overlay(base,obj("annotation","Mobile 2")));fake.remote.get("A").put("annotation","Desktop 2");run(fake,j,off,true);
            JSONObject merged=EditJournal.overlay(fake.remote.get("A"),obj("annotation","Merged manually"));
            j.resolve("A","manual",merged);run(fake,j,off,true);check(fake.remote.get("A").getString("annotation").equals("Merged manually")&&j.count()==0,"manual merge");
            base=EditJournal.fields(off.row("A"));j.stage("A",base,EditJournal.overlay(base,obj("annotation","Retry")));fake.fail=true;run(fake,j,off,true);
            check(j.count()==1&&j.entry("A").has("error"),"server failure retains draft and status");
            fake.fail=false;run(fake,j,off,true);check(j.count()==0,"server retry");
            // All values, including clearing and four stars, remain editable.
            for(String item:Arrays.asList("A","B")){
                for(int rating:new int[]{4,1,2,3,5,4,0}){
                    JSONObject previous=EditJournal.fields(off.row(item));
                    j.stage(item,previous,EditJournal.overlay(previous,obj("rating",rating)));
                    run(fake,j,off,true);
                    check(j.count()==0&&off.row(item).getInt("rating")==rating&&fake.remote.get(item).getInt("rating")==rating,"repeat rating "+rating);
                }
            }
            // Stage a new change at the push/pull boundary. The pull must never acknowledge it.
            final EditJournal queued=j;
            final JSONObject observed=EditJournal.fields(off.row("A"));
            MetadataSync.run(fake,j,off,true,new SyncClient.Cancel(),()->{
                try{queued.stage("A",observed,EditJournal.overlay(observed,obj("rating",4)));}catch(Exception e){throw new RuntimeException(e);}
            });
            check(j.count()==1&&j.entry("A").getJSONObject("patch").getInt("rating")==4,"new edit during pull survives");
            run(fake,j,off,true);check(j.count()==0&&fake.remote.get("A").getInt("rating")==4,"next sync sends staged rating");
            System.out.println("Metadata sync: durable queue, separate pairing, disabled writes, independent fields, lost ack, conflicts, manual merge, retry, no media downloads: PASS");
        }finally{try(java.util.stream.Stream<Path> paths=Files.walk(root.toPath())){paths.sorted(Comparator.reverseOrder()).forEach(p->{try{Files.deleteIfExists(p);}catch(IOException ignored){}});}}
    }
}
