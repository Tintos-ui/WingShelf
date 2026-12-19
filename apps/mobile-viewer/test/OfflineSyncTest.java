package de.eaglemobile.viewer;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class OfflineSyncTest {
    static void require(boolean value,String reason){if(!value)throw new AssertionError(reason);}
    static String repeat(String s,int n){return String.join("",Collections.nCopies(n,s));}
    static void assertThrows(Throwing f,String why)throws Exception{try{f.run();throw new AssertionError(why);}catch(IOException expected){}}
    interface Throwing {void run()throws Exception;}
    static final class Fake implements SyncClient.Transport {
        String revisionA=repeat("a",64),revisionB=repeat("b",64);
        boolean includeB=true,failB=false,cancelB=false;
        int downloads;
        JSONObject row(String id,String revision,String type){
            JSONObject meta=new JSONObject().put("id",id).put("name","Name "+id).put("annotation","Full notes").put("tags",new JSONArray().put("Tag")).put("folders",new JSONArray().put("F")).put("ext",type.endsWith("gif")?"gif":"mp4").put("size",4).put("width",20).put("height",20);
            JSONObject ref=new JSONObject().put("revision",revision).put("size",4).put("type",type);
            return new JSONObject().put("item",meta).put("files",new JSONObject().put("media",ref).put("thumb",ref));
        }
        public JSONObject get(String route,int maxBytes,SyncClient.Cancel cancel)throws Exception{
            JSONArray rows=new JSONArray().put(row("A",revisionA,"image/gif"));if(includeB)rows.put(row("B",revisionB,"video/mp4"));
            return new JSONObject().put("rows",rows).put("skipped",new JSONArray()).put("total",rows.length()).put("next",rows.length());
        }
        public JSONObject post(String r,JSONObject body,int maxBytes,SyncClient.Cancel cancel)throws Exception{
            return new JSONObject().put("planId",repeat("c",48)).put("total",includeB?2:1).put("folders",new JSONArray().put(new JSONObject().put("id","F").put("name","Folder").put("depth",0)));
        }
        public void download(String route,File partial,OfflineStore.Ref ref,SyncClient.Cancel cancel,SyncClient.ByteProgress progress)throws Exception{
            downloads++;
            if(route.contains("id=B")&&failB){Files.write(partial.toPath(),new byte[]{9,9});throw new IOException("WiFi disconnected");}
            if(route.contains("id=B")&&cancelB){cancel.cancel();cancel.check();}
            Files.write(partial.toPath(),new byte[]{1,2,3,4});progress.bytes(4);
        }
    }
    static SyncClient.Result run(Fake f,OfflineStore store)throws Exception{
        return SyncClient.sync(f,store,SyncClient.selection(true,Collections.emptyList()),new SyncClient.Cancel(),(a,b,c,d,e)->{});
    }
    public static void main(String[] args)throws Exception{
        File root=Files.createTempDirectory("emc-offline-jvm").toFile();
        try{
            String id=repeat("d",64);OfflineStore store=new OfflineStore(root,id);Fake fake=new Fake();
            SyncClient.Result first=run(fake,store);require(first.snapshot.count==2&&fake.downloads==2&&first.transferred==8,"initial download/dedup");
            OfflineStore restored=new OfflineStore(root,id);require(restored.current.count==2&&restored.current.bytes==8,"persistent index");
            SyncClient.Result unchanged=run(fake,restored);require(fake.downloads==2&&unchanged.transferred==0&&unchanged.reused==8,"incremental reuse");
            fake.revisionA=repeat("e",64);fake.revisionB=repeat("f",64);fake.failB=true;
            OfflineStore.Snapshot old=restored.current;
            assertThrows(()->run(fake,restored),"failed sync should abort");
            require(restored.current==old&&new OfflineStore(root,id).current.file.equals(old.file),"old snapshot intact");
            require(restored.media.listFiles((d,n)->n.endsWith(".part")).length==0,"partial removed");
            require(fake.downloads==4,"one successful staged file, one failed file");
            fake.failB=false;fake.cancelB=true;assertThrows(()->run(fake,restored),"cancel should abort");
            require(restored.current==old&&fake.downloads==5,"cancel preserves and reuses staged file");
            fake.cancelB=false;SyncClient.Result changed=run(fake,restored);
            require(fake.downloads==6&&changed.transferred==4&&changed.reused==4,"resume completed staged file");
            require(changed.snapshot.ref("A","media").revision.equals(fake.revisionA),"new version committed");
            restored.prune(old);require(restored.complete(old.ref("A","media")),"displayed snapshot retained");
            restored.prune(null);require(!restored.complete(old.ref("A","media")),"old revisions removed");
            fake.includeB=false;SyncClient.Result subset=run(fake,restored);
            require(subset.snapshot.count==1&&subset.snapshot.ref("B","media")==null,"selection replaces prior snapshot");
            restored.prune(null);require(restored.media.listFiles().length==1,"unused original removed");
            File bytes=restored.target(subset.snapshot.ref("A","media"));
            try(InputStream in=ByteRange.parse("bytes=1-2",4).open(bytes)){require(Arrays.equals(in.readAllBytes(),new byte[]{2,3}),"range stream bounded");}
            require(ByteRange.parse("bytes=-2",4).start==2&&ByteRange.parse("bytes=2-",4).end==3,"suffix and open ranges");
            require(ByteRange.parse("bytes=5-6",4)==null&&ByteRange.parse("bytes=0-1,2-3",4)==null,"invalid ranges rejected");
            require(new OfflineStore(root,repeat("1",64)).current==null,"device separation");
            require(subset.snapshot.folderCounts.get("F")==1,"local folder counts");
            require(SyncClient.selection(false,Collections.emptySet(),Collections.singleton("A"),Collections.emptySet(),Collections.singleton("B")).getJSONArray("items").getString(0).equals("A"),"individual plan contract");
            long oldTime=subset.snapshot.time;
            OfflineStore.Snapshot kept=restored.remove(Collections.emptySet(),"F",true,Collections.emptySet(),Collections.singleton("A"),Collections.singleton("F"),Collections.emptySet());
            require(kept.count==1&&kept.time==oldTime,"explicit selection survives folder removal");
            OfflineStore.Snapshot removed=restored.remove(Collections.singleton("A"),null,true,Collections.emptySet(),Collections.emptySet(),Collections.emptySet(),Collections.singleton("A"));
            require(removed.count==0&&removed.time==oldTime&&new OfflineStore(root,id).current.count==0,"individual remove persists without changing sync date");
            restored.prune(null);require(!bytes.exists(),"local removal prunes media");
            restored.clear();require(restored.current==null&&restored.storedBytes()==0&&new OfflineStore(root,id).current==null,"clear persisted");
            System.out.println("Native sync core: initial/incremental, dedup, interruption, cancellation, staged reuse, scoped snapshots, selection removal, range streaming, clearing: PASS");
        }finally{try(java.util.stream.Stream<Path> paths=Files.walk(root.toPath())){paths.sorted(Comparator.reverseOrder()).forEach(p->{try{Files.deleteIfExists(p);}catch(IOException ignored){}});}}
    }
}
