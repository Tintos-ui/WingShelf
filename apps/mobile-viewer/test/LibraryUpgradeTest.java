package de.eaglemobile.viewer;

import org.json.*;
import java.util.*;
import java.io.*;
import java.nio.file.*;

public final class LibraryUpgradeTest {
    private static final Connection peer=LibraryLinkTest.peer;
    private static final byte[] GIF=LibraryLinkTest.GIF;
    private static final byte[] PNG=Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aC7sAAAAASUVORK5CYII=");

    private static void upgrade(File root)throws Exception{
        LibraryLinkTest.Fake input=new LibraryLinkTest.Fake();
        String oldUrl="eagle://item/REMOTE",oldNote="x".repeat(65537),oldName="Why? / Blue";
        input.row=input.fixture().put("rating",2).put("tags",new JSONArray().put("Sky")).put("mtime",1234)
                .put("url",oldUrl).put("annotation",oldNote);
        OfflineStore old=LocalLibrary.storage(root,peer.deviceId);
        SyncClient.sync(input,old,SyncClient.selection(false,Collections.singleton("DEST")),new SyncClient.Cancel(),(a,b,c,d,e)->{});
        JSONObject d=old.document();
        JSONObject pngref=new JSONObject().put("size",PNG.length).put("type","image/png").put("revision","8".repeat(64));
        JSONObject png=input.fixture().put("id","OTHER").put("name",oldName).put("ext","png")
                .put("offlineFiles",new JSONObject().put("media",pngref));
        Files.write(old.target(new OfflineStore.Ref("OTHER",pngref)).toPath(),PNG);
        d.getJSONArray("items").put(png);old.commit(d);
        LocalTrashStore trash=new LocalTrashStore(new File(root,"trash"),peer.deviceId);
        trash.move(old,Collections.singleton("OTHER"),false);
        trash.reconcile(old);
        OrganizationStore earlier=new OrganizationStore(new File(root,"organization"),peer.deviceId);
        earlier.saveFolderAppearance("DEST",new JSONObject().put("pinned",true).put("color","red").put("symbol","film"));
        earlier.saveSearches(new JSONArray().put(new JSONObject().put("id","view").put("name","View").put("sort","size")
            .put("filter",new JSONObject().put("q","Test").put("include",new JSONArray()).put("exclude",new JSONArray()))));
        EditJournal pending=new EditJournal(new File(root,"edits"),peer.deviceId);
        pending.stage("REMOTE",input.row,new JSONObject().put("rating",4));
        pending.conflict("REMOTE",new JSONObject().put("fields",new JSONArray().put("rating")).put("current",input.row));
        // Simulate an interrupted copy and unreadable source. No partial catalog is published.
        OfflineStore dest=LocalLibrary.storage(root,LibraryUpgrade.copyId(peer));
        File original=old.target(old.current.ref("REMOTE","media"));
        File partial=new File(dest.media,"interrupted.part");
        Files.write(partial.toPath(),new byte[]{0});
        Files.move(original.toPath(),new File(root,"temp").toPath());
        try {LibraryUpgrade.build(root,peer);throw new AssertionError();}
        catch(IOException expected){assert LocalLibrary.storage(root,dest.deviceId).current==null;}
        Files.move(new File(root,"temp").toPath(),original.toPath());
        Connection local=LibraryUpgrade.build(root,peer);
        assert local.local()&&local.deviceId.equals(dest.deviceId)&&!peer.deviceId.equals(local.deviceId);
        assert LibraryUpgrade.pending(Arrays.asList(peer,local)).isEmpty();
        assert LibraryUpgrade.counterpart(Arrays.asList(peer,local),local)==peer;
        assert LibraryUpgrade.counterpart(Arrays.asList(peer,local),peer)==local;
        dest=LocalLibrary.storage(root,local.deviceId);
        assert dest.current.localLibrary&&dest.current.count==1;
        assert dest.row("REMOTE").getInt("rating")==4;
        assert dest.row("REMOTE").getLong("mtime")==1234;
        assert dest.row("REMOTE").getString("eagleSource").equals(local.deviceId);
        assert dest.tags().contains("Sky");
        assert old.row("REMOTE").getInt("rating")==2;
        assert pending.count()==1&&pending.conflicts()==1;
        assert Arrays.equals(GIF,Files.readAllBytes(dest.target(dest.current.ref("REMOTE","media")).toPath()));
        OrganizationStore now=new OrganizationStore(new File(root,"organization"),local.deviceId);
        assert now.searches().getJSONObject(0).getString("id").equals("view");
        assert now.folderDecorations().getJSONObject("DEST").getBoolean("pinned");
        LocalTrashStore bin=new LocalTrashStore(new File(root,"trash"),local.deviceId);
        assert bin.hidden().equals(Collections.singleton("OTHER"));
        LocalLibrary.edit(dest,"REMOTE",new JSONObject().put("name","My copy"));
        assert LibraryUpgrade.build(root,peer).samePairing(local);
        assert LocalLibrary.storage(root,local.deviceId).row("REMOTE").getString("name").equals("My copy");
        assert old.row("REMOTE").getString("name").equals("Test");
        assert Arrays.equals(GIF,Files.readAllBytes(original.toPath()));
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        LocalLibrary.export(root,local,bytes);
        Connection restored=LocalLibrary.restore(root,new ByteArrayInputStream(bytes.toByteArray()));
        OfflineStore restoredStore=LocalLibrary.storage(root,restored.deviceId);
        JSONObject restoredRow=restoredStore.row("REMOTE");
        assert !restoredRow.has("eagleSource");
        assert restoredRow.getString("name").equals("My copy");
        assert restoredRow.getString("url").isEmpty()&&restoredRow.getString("annotation").isEmpty();
        assert restoredRow.getJSONObject("archivedText").getString("url").equals(oldUrl);
        assert restoredRow.getJSONObject("archivedText").getString("annotation").equals(oldNote);
        LocalTrashStore restoredTrash=new LocalTrashStore(new File(root,"trash"),restored.deviceId);
        assert restoredTrash.hidden().contains("OTHER");
        restoredTrash.restore(restoredStore,Collections.singleton("OTHER"));
        JSONObject restoredPng=restoredStore.row("OTHER");
        assert restoredPng.getString("name").equals("Why_ _ Blue");
        assert restoredPng.getJSONObject("archivedText").getString("name").equals(oldName);
        assert Arrays.equals(PNG,Files.readAllBytes(restoredStore.target(restoredStore.current.ref("OTHER","media")).toPath()));
        LocalLibrary.edit(restoredStore,"REMOTE",new JSONObject().put("url","https://example.org/"));
        bytes.reset();
        LocalLibrary.export(root,restored,bytes);
        Connection again=LocalLibrary.restore(root,new ByteArrayInputStream(bytes.toByteArray()));
        JSONObject second=LocalLibrary.storage(root,again.deviceId).row("REMOTE");
        assert second.getString("url").equals("https://example.org/");
        assert second.getJSONObject("archivedText").getString("url").equals(oldUrl);
        assert dest.row("REMOTE").getString("url").equals(oldUrl)&&!dest.row("REMOTE").has("archivedText");
        assert bin.storage.row("OTHER").getString("name").equals(oldName);
        old.clear();
        assert Arrays.equals(GIF,Files.readAllBytes(dest.target(dest.current.ref("REMOTE","media")).toPath()));
        bin.restore(dest,Collections.singleton("OTHER"));
        assert dest.current.count==2&&trash.hidden().contains("OTHER");
    }

    private static void readOnly(File root)throws Exception{
        // A newly paired library with no downloaded originals is immediately writable.
        Connection first=LibraryUpgrade.build(root,peer);
        OfflineStore empty=LocalLibrary.storage(root,first.deviceId);
        assert empty.current.count==0;
        LocalLibrary.add(empty,new ByteArrayInputStream(PNG),"Sky.png","image/png",null);
        LibraryLinkTest.Fake remote=new LibraryLinkTest.Fake();
        remote.row=remote.fixture().put("tags",new JSONArray().put("Blue"));
        EagleImport plan=new EagleImport(empty,peer,remote,new SyncClient.Cancel());
        plan.preview(Collections.singleton("DEST"),text->{});
        assert plan.choices.size()==1&&empty.current.count==1;
        assert plan.apply(plan.choices,text->{})==1;
        assert empty.current.count==2;
        assert empty.tags().contains("Blue");
        assert empty.current.folderCounts.get("DEST")==1;
        assert remote.uploads==0&&remote.writes==0;
        EagleImport retry=new EagleImport(empty,peer,remote,new SyncClient.Cancel());
        retry.preview(Collections.singleton("DEST"),text->{});
        assert retry.choices.isEmpty()&&retry.present==1;
        Connection separate=LocalLibrary.create(root,"Independent","");
        OfflineStore other=LocalLibrary.storage(root,separate.deviceId);
        EagleImport stale=new EagleImport(other,peer,remote,new SyncClient.Cancel());
        stale.preview(Collections.singleton("DEST"),text->{});
        LocalLibrary.add(other,new ByteArrayInputStream(GIF),"Same.gif","image/gif",null);
        try{stale.apply(stale.choices,text->{});throw new AssertionError();}catch(IOException expected){}
        EagleImport repeat=new EagleImport(other,peer,remote,new SyncClient.Cancel());
        repeat.preview(Collections.singleton("DEST"),text->{});
        assert repeat.apply(repeat.choices,text->{})==0&&repeat.duplicates==1&&other.current.count==1;
        assert remote.writes==0&&remote.uploads==0;
    }

    private static final class SingleFile implements SyncClient.Transport {
        String revision="f".repeat(64),item="REMOTE";
        byte[] content=GIF;
        int downloads;
        public JSONObject post(String route,JSONObject body,int limit,SyncClient.Cancel cancel)throws Exception{
            assert route.equals("/api/mobile/sync/plan")&&!body.getBoolean("all");
            assert body.getJSONArray("items").length()==1&&body.getJSONArray("items").getString(0).equals("REMOTE");
            assert body.getJSONArray("folders").length()==0;
            return new JSONObject().put("planId","7".repeat(48)).put("total",1);
        }
        public JSONObject get(String route,int limit,SyncClient.Cancel cancel)throws Exception{
            assert route.contains("page?plan=")&&route.endsWith("offset=0");
            JSONObject ref=new JSONObject().put("type","image/gif").put("revision",revision).put("size",GIF.length);
            JSONObject record=new JSONObject().put("item",new JSONObject().put("id",item).put("ext","gif"))
                .put("files",new JSONObject().put("media",ref));
            return new JSONObject().put("total",1).put("next",1).put("rows",new JSONArray().put(record)).put("skipped",new JSONArray());
        }
        public void download(String route,File partial,OfflineStore.Ref ref,SyncClient.Cancel cancel,SyncClient.ByteProgress progress)throws Exception{
            assert route.endsWith("&id=REMOTE&variant=media&revision="+revision);
            downloads++;
            Files.write(partial.toPath(),content);
        }
    }

    private static void repair(File root)throws Exception{
        LibraryLinkTest.Fake input=new LibraryLinkTest.Fake();
        input.row=input.fixture();
        OfflineStore old=LocalLibrary.storage(root,peer.deviceId);
        SyncClient.sync(input,old,SyncClient.selection(false,Collections.singleton("DEST")),new SyncClient.Cancel(),(a,b,c,d,e)->{});
        Connection migrated=LibraryUpgrade.build(root,peer);
        OfflineStore local=LocalLibrary.storage(root,migrated.deviceId);
        Path file=local.target(local.current.ref("REMOTE","media")).toPath();
        byte[] wrong=GIF.clone();wrong[14]^=1;
        Files.delete(file);
        Files.write(file,wrong);
        OfflineStore.Snapshot before=local.current;
        SingleFile remote=new SingleFile();
        for(String failure:Arrays.asList("scope","revision","different-id","length","digest","cancel")){
            remote.revision=failure.equals("revision")?"0".repeat(64):"f".repeat(64);
            remote.item=failure.equals("different-id")?"DIFFERENT":"REMOTE";
            remote.content=failure.equals("digest")?wrong:failure.equals("length")?new byte[]{42}:GIF;
            SyncClient.Cancel cancel=new SyncClient.Cancel();
            try{
                EagleImport.repair(local,failure.equals("scope")?migrated:peer,"REMOTE",remote,cancel,
                    text->{if(failure.equals("cancel")&&text.startsWith("Verifying"))cancel.cancel();});
                throw new AssertionError(failure);
            }catch(IOException expected){
                assert Arrays.equals(wrong,Files.readAllBytes(file));
                assert before==local.current;
                assert !new File(local.root,"incoming").exists();
            }
        }
        assert remote.downloads==3;
        EagleImport.repair(local,peer,"REMOTE",remote,new SyncClient.Cancel(),text->{});
        assert Arrays.equals(GIF,Files.readAllBytes(file));
        assert before==local.current;
        assert remote.downloads==4;
        OfflineStore fresh=LocalLibrary.storage(root,migrated.deviceId);
        try{
            EagleImport.repair(local,peer,"REMOTE",remote,new SyncClient.Cancel(),text->{
                if(text.startsWith("Verifying"))try{LocalLibrary.edit(fresh,"REMOTE",new JSONObject().put("name","Edited"));}
                catch(Exception e){throw new AssertionError(e);}
            });
            throw new AssertionError("Replaced after a change");
        }catch(IOException expected){
            assert fresh.row("REMOTE").getString("name").equals("Edited");
        }
    }

    private static void recoverAfterRestart(File root)throws Exception{
        LibraryLinkTest.Fake input=new LibraryLinkTest.Fake();
        input.row=input.fixture();
        OfflineStore old=LocalLibrary.storage(root,peer.deviceId);
        SyncClient.sync(input,old,SyncClient.selection(false,Collections.singleton("DEST")),new SyncClient.Cancel(),(a,b,c,d,e)->{});
        Connection migrated=LibraryUpgrade.build(root,peer);
        OfflineStore local=LocalLibrary.storage(root,migrated.deviceId);
        Path file=local.target(local.current.ref("REMOTE","media")).toPath();
        byte[] catalog=Files.readAllBytes(local.current.file.toPath());
        Files.delete(file);
        // An incomplete draft cannot be published, even with valid recovery information.
        try{local.commit(local.document());throw new AssertionError();}
        catch(IOException expected){assert Arrays.equals(catalog,Files.readAllBytes(local.current.file.toPath()));}
        for(boolean partial:new boolean[]{false,true}){
            if(partial)Files.write(file,new byte[]{1,2});
            OfflineStore restricted=LocalLibrary.storage(root,migrated.deviceId);
            assert restricted.missingOriginals()==1&&restricted.current.localLibrary;
            assert !restricted.complete(restricted.current.ref("REMOTE","media"));
            try{LocalLibrary.edit(restricted,"REMOTE",new JSONObject().put("rating",5));throw new AssertionError();}
            catch(IOException expected){assert restricted.row("REMOTE").getInt("rating")==0;}
        }
        // Missing identity and structural corruption must fail closed even in recovery.
        JSONObject broken=local.document();
        broken.getJSONArray("items").getJSONObject(0).remove("eagleRevision");
        Files.write(local.current.file.toPath(),broken.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        OfflineStore invalid=LocalLibrary.storage(root,migrated.deviceId);
        assert invalid.current==null&&invalid.missingOriginals()==0&&!invalid.loadWarning.isEmpty();
        Files.write(local.current.file.toPath(),catalog);
        OfflineStore restricted=LocalLibrary.storage(root,migrated.deviceId);
        EagleImport.repair(restricted,peer,"REMOTE",new SingleFile(),new SyncClient.Cancel(),text->{});
        assert Arrays.equals(catalog,Files.readAllBytes(local.current.file.toPath()));
        OfflineStore restored=LocalLibrary.storage(root,migrated.deviceId);
        assert restored.current!=null&&restored.missingOriginals()==0;
        assert restored.complete(restored.current.ref("REMOTE","media"));
        LocalLibrary.edit(restored,"REMOTE",new JSONObject().put("rating",5));
        assert restored.row("REMOTE").getInt("rating")==5;
        // A missing file in the paired cache still follows the strict offline policy.
        Files.delete(old.target(old.current.ref("REMOTE","media")).toPath());
        OfflineStore peerReload=LocalLibrary.storage(root,peer.deviceId);
        assert peerReload.current==null&&!peerReload.loadWarning.isEmpty()&&peerReload.missingOriginals()==0;
        // A disconnected Eagle source is not required for a byte-for-byte local restoration.
        Files.delete(file);
        OfflineStore offline=LocalLibrary.storage(root,migrated.deviceId);
        offline.restoreMissing(offline.current,"REMOTE",()->new ByteArrayInputStream(GIF),()->{});
        assert Arrays.equals(GIF,Files.readAllBytes(file));
        assert LocalLibrary.storage(root,migrated.deviceId).missingOriginals()==0;
    }

    private static void recoverFromFiles(File root)throws Exception{
        Connection owner=LocalLibrary.create(root,"Phone only","");
        OfflineStore local=LocalLibrary.storage(root,owner.deviceId);
        String id=LocalLibrary.add(local,new ByteArrayInputStream(PNG),"Sky.png","image/png",null).getString("id");
        String other=LocalLibrary.add(local,new ByteArrayInputStream(GIF),"Other.gif","image/gif",null).getString("id");
        LocalLibrary.edit(local,id,new JSONObject().put("rating",4));
        Path target=local.target(local.current.ref(id,"media")).toPath();
        Path intact=local.target(local.current.ref(other,"media")).toPath();
        Path catalog=local.current.file.toPath();
        byte[] manifest=Files.readAllBytes(catalog);
        Files.write(target,new byte[]{1,2});
        OfflineStore restricted=LocalLibrary.storage(root,owner.deviceId);
        assert restricted.missingOriginals()==1&&restricted.current.localLibrary;
        OfflineStore.Snapshot reviewed=restricted.current;
        for(String failure:Arrays.asList("hash","short","long","other","stale","cancel","provider")){
            byte[] candidate=PNG.clone();
            if(failure.equals("hash"))candidate[18]^=1;
            if(failure.equals("short"))candidate=Arrays.copyOf(PNG,PNG.length-1);
            if(failure.equals("long"))candidate=Arrays.copyOf(PNG,PNG.length+1);
            byte[] chosen=candidate;
            int[] checks={0};
            try{
                restricted.restoreMissing(failure.equals("stale")?local.current:reviewed,failure.equals("other")?other:id,
                    ()->new ByteArrayInputStream(chosen){
                        @Override public void close()throws IOException{if(failure.equals("provider"))throw new IOException();}
                    },()->{if(++checks[0]==2&&failure.equals("cancel"))throw new IOException();});
                throw new AssertionError(failure);
            }catch(IOException expected){
                assert Arrays.equals(new byte[]{1,2},Files.readAllBytes(target));
                assert Arrays.equals(GIF,Files.readAllBytes(intact));
                assert Arrays.equals(manifest,Files.readAllBytes(catalog));
                assert !new File(restricted.root,"incoming").exists();
            }
        }
        // A different Activity finishes first. Its file must not be overwritten.
        OfflineStore second=LocalLibrary.storage(root,owner.deviceId);
        try{
            restricted.restoreMissing(reviewed,id,()->{
                second.restoreMissing(second.current,id,()->new ByteArrayInputStream(PNG),()->{});
                return new ByteArrayInputStream(PNG);
            },()->{});
            throw new AssertionError("Replaced a complete file");
        }catch(IOException expected){assert Arrays.equals(PNG,Files.readAllBytes(target));}
        assert Arrays.equals(manifest,Files.readAllBytes(catalog));
        OfflineStore restored=LocalLibrary.storage(root,owner.deviceId);
        assert restored.missingOriginals()==0&&restored.row(id).getInt("rating")==4;
        // A stale sheet cannot target a newer catalog, even if its item ID survived.
        LocalLibrary.edit(restored,id,new JSONObject().put("rating",5));
        Files.delete(target);
        try{
            restricted.restoreMissing(reviewed,id,()->new ByteArrayInputStream(PNG),()->{});
            throw new AssertionError("Applied stale selection");
        }catch(IOException expected){assert !Files.exists(target);}
        // A damaged digest is not a valid recovery identity for a phone-only file.
        JSONObject broken=restored.document();
        broken.getJSONArray("items").getJSONObject(0).put("sha256","1".repeat(64));
        Files.write(restored.current.file.toPath(),broken.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        OfflineStore invalid=LocalLibrary.storage(root,owner.deviceId);
        assert invalid.current==null&&invalid.missingOriginals()==0&&!invalid.loadWarning.isEmpty();
    }

    private static void damagedFromFiles(File root)throws Exception{
        Connection owner=LocalLibrary.create(root,"Saved originals","");
        OfflineStore local=LocalLibrary.storage(root,owner.deviceId);
        String id=LocalLibrary.add(local,new ByteArrayInputStream(PNG),"Sky.png","image/png",null).getString("id");
        OfflineStore.Snapshot reviewed=local.current;
        Path target=local.target(reviewed.ref(id,"media")).toPath();
        byte[] manifest=Files.readAllBytes(reviewed.file.toPath());
        byte[] damaged=PNG.clone(),different=PNG.clone();
        damaged[22]^=1;different[23]^=1;
        try{
            local.restoreDamaged(reviewed,id,()->{throw new AssertionError("Healthy original");},()->{});
            throw new AssertionError("Replaced a healthy original");
        }catch(IOException expected){assert Arrays.equals(PNG,Files.readAllBytes(target));}
        for(String failure:Arrays.asList("missing","hash","changed","repaired","cancel")){
            if(failure.equals("missing"))Files.delete(target);else Files.write(target,damaged);
            int[] checks={0};
            try{
                local.restoreDamaged(reviewed,id,()->{
                    if(failure.equals("changed"))Files.write(target,different);
                    if(failure.equals("repaired"))Files.write(target,PNG);
                    return new ByteArrayInputStream(failure.equals("hash")?different:PNG);
                },()->{if(++checks[0]==2&&failure.equals("cancel"))throw new IOException();});
                throw new AssertionError(failure);
            }catch(IOException expected){
                if(failure.equals("missing"))assert !Files.exists(target);
                else assert Arrays.equals(failure.equals("changed")?different:failure.equals("repaired")?PNG:damaged,
                    Files.readAllBytes(target));
                assert !new File(local.root,"incoming").exists();
            }
        }
        local.restoreDamaged(reviewed,id,()->new ByteArrayInputStream(PNG),()->{});
        assert Arrays.equals(PNG,Files.readAllBytes(target));
        assert Arrays.equals(manifest,Files.readAllBytes(reviewed.file.toPath()))&&reviewed==local.current;
    }

    private static void firstPairing(File root)throws Exception{
        Connection destination=LocalLibrary.create(root,"My collection","");
        Connection source=new Connection(peer.base,peer.token,peer.serverId,peer.deviceId,peer.libraryId,"Desktop","",false,false);
        LibraryRegistry registry=new LibraryRegistry();
        registry.add(destination);registry.attach(source,destination);
        registry=LibraryRegistry.decode(registry.encode());
        assert registry.active().samePairing(destination);
        assert LibraryUpgrade.pending(registry.list()).isEmpty();
        assert LibraryUpgrade.counterpart(registry.list(),source).samePairing(destination);
        assert LibraryUpgrade.counterpart(registry.list(),destination).samePairing(source);
        registry.disconnect(source.deviceId);
        assert LibraryUpgrade.pending(registry.list()).isEmpty();
    }

    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("local-upgrade-");
        try{
            upgrade(root.resolve("legacy").toFile());
            readOnly(root.resolve("empty").toFile());
            firstPairing(root.resolve("pair").toFile());
            repair(root.resolve("repair").toFile());
            recoverAfterRestart(root.resolve("restart").toFile());
            recoverFromFiles(root.resolve("files").toFile());
            damagedFromFiles(root.resolve("damaged").toFile());
        }finally{
            try(java.util.stream.Stream<Path> paths=Files.walk(root)){
                for(Path f:(Iterable<Path>)paths.sorted(Comparator.reverseOrder())::iterator)Files.delete(f);
            }
        }
        System.out.println("Library upgrade, restart, local independence, backup, read-only Eagle import, verified repair and restricted recovery passed");
    }
}
