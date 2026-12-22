package de.eaglemobile.viewer;

import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class LocalTrashStoreTest {
    private static void require(boolean value,String reason){if(!value)throw new AssertionError(reason);}
    private static Set<String> ids(String... values){return new LinkedHashSet<>(Arrays.asList(values));}
    public static void main(String[] args)throws Exception{
        File root=Files.createTempDirectory("wingshelf-trash").toFile();
        try{
            String id=OfflineSyncTest.repeat("a",64);
            File offline=new File(root,"offline"),trashBase=new File(root,"trash");
            OfflineStore active=new OfflineStore(offline,id);
            require(LocalTrashStore.emptyOffline(active,new JSONArray()).getLong("time")==0L,"local recovery is not a successful sync");
            OfflineSyncTest.Fake fake=new OfflineSyncTest.Fake();
            OfflineSyncTest.run(fake,active);
            LocalTrashStore trash=new LocalTrashStore(trashBase,id);
            OfflineSyncTest.assertThrows(()->trash.move(active,ids("A","MISSING"),false),"missing source must fail before moving");
            require(trash.hidden().isEmpty()&&active.current.count==2,"failed move leaves source intact");
            trash.move(active,ids("A","B"),true);
            require(trash.hidden().equals(ids("A","B"))&&trash.page(0).getInt("total")==2,"trash committed");
            require(trash.page(0,"name a","gif","name-asc").getJSONArray("items").getJSONObject(0).getString("id").equals("A"),"search and format filter");
            require(trash.page(0,"","video","size-desc").getInt("total")==1&&trash.page(0,"","video","size-desc").getInt("trashTotal")==2,"filtered and whole Trash totals");
            require(trash.page(0,"","all","name-desc").getJSONArray("items").getJSONObject(0).getString("id").equals("B"),"reverse name sort");
            require(trash.page(120,"","all","deleted-desc").getJSONArray("items").length()==0,"out-of-range page empty");
            OfflineSyncTest.assertThrows(()->trash.page(0,"","all","unsafe"),"invalid sort rejected");
            trash.markDesktop(ids("A"));
            require(trash.item("A").getString("desktopTrash").equals("confirmed")&&trash.item("B").getString("desktopTrash").equals("unconfirmed"),"only confirmed desktop moves marked");
            require(!trash.item("A").has("offlineFiles"),"private refs omitted");
            trash.reconcile(active);active.prune(null);
            require(active.current.count==0,"active data hidden");
            LocalTrashStore reloaded=new LocalTrashStore(trashBase,id);
            for(String key:ids("A","B"))for(String kind:ids("media","thumb")){
                OfflineStore.Ref ref=reloaded.storage.current.ref(key,kind);
                require(Arrays.equals(Files.readAllBytes(reloaded.storage.target(ref).toPath()),new byte[]{1,2,3,4}),"original and thumbnail remain available");
            }
            reloaded.restore(active,ids("B"));
            require(active.current.count==1&&active.current.restored.contains("B")&&active.row("B").optBoolean("localRestored")&&!reloaded.hidden().contains("B"),"restore commits offline original");
            // Desktop still has B in Trash. A is excluded even if still active there.
            fake.includeB=false;
            SyncClient.Transport filtered=new SyncClient.Transport(){
                public JSONObject get(String route,int maxBytes,SyncClient.Cancel cancel)throws Exception{return new JSONObject().put("rows",new JSONArray()).put("skipped",new JSONArray()).put("total",0).put("next",0);}
                public JSONObject post(String r,JSONObject body,int maxBytes,SyncClient.Cancel cancel)throws Exception{
                    require(body.getJSONArray("excludeItems").getString(0).equals("A"),"permanent/existing exclusion in sync plan");
                    return new JSONObject().put("planId",OfflineSyncTest.repeat("c",48)).put("total",0).put("folders",new JSONArray());
                }
                public void download(String route,File partial,OfflineStore.Ref ref,SyncClient.Cancel cancel,SyncClient.ByteProgress progress)throws Exception{throw new AssertionError("Unexpected download");}
            };
            SyncClient.sync(filtered,active,SyncClient.selection(true,Collections.emptySet(),Collections.emptySet(),Collections.emptySet(),reloaded.hidden()),new SyncClient.Cancel(),(a,b,c,d,e)->{});
            require(active.current.count==1&&active.current.ref("B","media")!=null,"restored offline copy survives sync");
            reloaded.delete(ids("A"),false);
            require(reloaded.page(0).getInt("total")==0&&reloaded.hidden().contains("A")&&reloaded.deletedIds().equals(ids("A")),"permanent deletion leaves exclusion");
            reloaded.reinclude(ids("A"));require(reloaded.hidden().isEmpty(),"individual permanent exclusion re-included");
            require(reloaded.storage.current.bytes==0&&reloaded.storage.media.list().length==0,"permanent local bytes removed");
            reloaded.move(active,ids("B"),false);reloaded.reconcile(active);OfflineSyncTest.assertThrows(()->reloaded.reinclude(ids("B")),"cannot reinclude an active Trash entry");
            reloaded.resetDeleted();
            require(reloaded.hidden().equals(ids("B")),"reset does not expose media still in Trash");
            reloaded.delete(Collections.emptySet(),true);
            require(reloaded.hidden().equals(ids("B"))&&reloaded.storage.current.bytes==0&&reloaded.storage.media.list().length==0,"empty retains tombstones, removes bytes");
            require(new LocalTrashStore(trashBase,id).hidden().equals(ids("B")),"tombstones survive restart");
            require(new LocalTrashStore(trashBase,OfflineSyncTest.repeat("b",64)).hidden().isEmpty(),"library scope isolation");
            // More than one page: search and sort before pagination, not within the displayed page.
            LocalTrashStore large=new LocalTrashStore(trashBase,OfflineSyncTest.repeat("c",64));
            JSONArray many=new JSONArray();JSONArray hidden=new JSONArray();
            for(int i=0;i<125;i++){String key=String.format(Locale.ROOT,"P%03d",i);
                JSONObject wrapper=fake.row(key,OfflineSyncTest.repeat("e",64),"image/gif");
                JSONObject item=wrapper.getJSONObject("item").put("name","Fixture "+key).put("size",i+1).put("trashedAt",i+1).put("offlineFiles",wrapper.getJSONObject("files"));
                OfflineStore.Ref ref=new OfflineStore.Ref(key,wrapper.getJSONObject("files").getJSONObject("media"));Files.write(large.storage.target(ref).toPath(),new byte[]{1,2,3,4});many.put(item);hidden.put(key);
            }
            large.storage.commit(new JSONObject().put("schema",1).put("deviceId",large.storage.deviceId).put("time",0).put("skipped",0).put("items",many).put("folders",new JSONArray()).put("hidden",hidden));
            require(large.page(0,"","all","size-desc").getJSONArray("items").getJSONObject(0).getString("id").equals("P124")&&large.page(0,"","all","size-desc").getBoolean("more"),"size ordering across pages");
            require(large.page(120,"","all","size-desc").getJSONArray("items").length()==5,"second page includes remainder");
            require(large.page(0,"P124","gif","deleted-asc").getJSONArray("items").getJSONObject(0).getString("id").equals("P124"),"search can find a row outside first page");

            System.out.println("Local Trash: atomic move, local previews, desktop confirmation, independent restore, sync retention, permanent exclusions, empty, isolation: PASS");
        }finally{try(java.util.stream.Stream<Path> paths=Files.walk(root.toPath())){paths.sorted(Comparator.reverseOrder()).forEach(p->{try{Files.deleteIfExists(p);}catch(IOException ignored){}});}}
    }
}
