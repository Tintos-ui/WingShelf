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
            OfflineSyncTest.Fake fake=new OfflineSyncTest.Fake();
            OfflineSyncTest.run(fake,active);
            LocalTrashStore trash=new LocalTrashStore(trashBase,id);
            OfflineSyncTest.assertThrows(()->trash.move(active,ids("A","MISSING"),false),"missing source must fail before moving");
            require(trash.hidden().isEmpty()&&active.current.count==2,"failed move leaves source intact");
            trash.move(active,ids("A","B"),true);
            require(trash.hidden().equals(ids("A","B"))&&trash.page(0).getInt("total")==2,"trash committed");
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
            require(reloaded.page(0).getInt("total")==0&&reloaded.hidden().contains("A"),"permanent deletion leaves exclusion");
            require(reloaded.storage.current.bytes==0&&reloaded.storage.media.list().length==0,"permanent local bytes removed");
            reloaded.move(active,ids("B"),false);reloaded.reconcile(active);
            reloaded.resetDeleted();
            require(reloaded.hidden().equals(ids("B")),"reset does not expose media still in Trash");
            reloaded.delete(Collections.emptySet(),true);
            require(reloaded.hidden().equals(ids("B"))&&reloaded.storage.current.bytes==0&&reloaded.storage.media.list().length==0,"empty retains tombstones, removes bytes");
            require(new LocalTrashStore(trashBase,id).hidden().equals(ids("B")),"tombstones survive restart");
            require(new LocalTrashStore(trashBase,OfflineSyncTest.repeat("b",64)).hidden().isEmpty(),"library scope isolation");
            System.out.println("Local Trash: atomic move, local previews, desktop confirmation, independent restore, sync retention, permanent exclusions, empty, isolation: PASS");
        }finally{try(java.util.stream.Stream<Path> paths=Files.walk(root.toPath())){paths.sorted(Comparator.reverseOrder()).forEach(p->{try{Files.deleteIfExists(p);}catch(IOException ignored){}});}}
    }
}
