package de.eaglemobile.viewer;

import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import de.eaglemobile.viewer.LocalLibraryOrganization.Removal;

public final class FolderRemovalTest {
    interface Attempt { void run() throws Exception; }
    static void blocked(Attempt a) throws Exception {
        try { a.run(); throw new AssertionError("Expected refusal"); } catch(IOException expected) {}
    }
    static String folder(OfflineStore s,String name,String parent)throws Exception {
        return LocalLibrary.command(s,new JSONObject().put("op","folder-create").put("name",name)
                .put("parentId",parent),false).getJSONObject("operation").getString("id");
    }
    public static void main(String[] args)throws Exception {
        File root=Files.createTempDirectory("folder-review").toFile();
        try {
            String key=LocalLibrary.create(root,"Demo","").deviceId;
            OfflineStore s=LocalLibrary.storage(root,key);
            LocalTrashStore trash=new LocalTrashStore(new File(root,"trash"),key);
            OrganizationStore org=new OrganizationStore(new File(root,"org"),key);
            String top=folder(s,"Root",null), id=folder(s,"Branch",top);
            String revision=s.current.file.getName();
            Removal empty=Removal.preview(s,trash,org,key,revision,id);
            assert empty.direct==0 && empty.children==0 && s.current.file.getName().equals(revision);
            blocked(()->Removal.preview(s,trash,org,"b".repeat(64),revision,id));
            empty.apply(s,trash,org);
            assert !OfflineStore.parents(s.document()).containsKey(id);
            empty.undo(s,trash);
            blocked(()->empty.undo(s,trash));
            String child=folder(s,"Child",id), leaf=folder(s,"Leaf",child);
            blocked(()->Removal.preview(s,trash,org,key,revision,id));
            byte[] bytes=Base64.getDecoder().decode("R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==");
            String item=LocalLibrary.add(s,new ByteArrayInputStream(bytes),"demo.gif","image/gif",
                    new JSONObject().put("folders",new JSONArray().put(id).put(leaf))).getString("id");
            JSONObject before=s.document();
            Removal plan=Removal.preview(s,trash,org,key,s.current.file.getName(),id);
            assert before.similar(s.document()) && plan.direct==1 && plan.children==1 && plan.descendants==2;
            plan.apply(s,trash,org);
            assert OfflineStore.parents(s.document()).get(child).equals(top);
            assert s.document().getJSONArray("folders").getJSONObject(2).getInt("depth")==2;
            assert s.row(item).getJSONArray("folders").similar(new JSONArray().put(leaf));
            assert Arrays.equals(bytes,Files.readAllBytes(s.target(s.current.ref(item,"media")).toPath()));
            plan.undo(s,trash);
            assert before.remove("time")!=null;
            JSONObject restored=s.document(); restored.remove("time"); assert restored.similar(before);
            assert Arrays.equals(bytes,Files.readAllBytes(s.target(s.current.ref(item,"media")).toPath()));
            Removal stale=Removal.preview(s,trash,org,key,s.current.file.getName(),id);
            String conflict=folder(s,"CHILD",top);
            blocked(()->stale.apply(s,trash,org));
            blocked(()->Removal.preview(s,trash,org,key,s.current.file.getName(),id));
            Removal other=Removal.preview(s,trash,org,key,s.current.file.getName(),conflict);
            other.apply(s,trash,org);
            folder(s,"Later",null);
            blocked(()->other.undo(s,trash));
            Removal guarded=Removal.preview(s,trash,org,key,s.current.file.getName(),id);
            org.saveSearches(new JSONArray().put(new JSONObject().put("id","demo").put("name","Demo")
                    .put("sort","").put("filter",new JSONObject().put("folder",id).put("q","")
                    .put("include",new JSONArray()).put("exclude",new JSONArray()))));
            blocked(()->guarded.apply(s,trash,org));
            org.saveSearches(new JSONArray());
            Removal rootPlan=Removal.preview(s,trash,org,key,s.current.file.getName(),top);
            assert rootPlan.children==1 && rootPlan.direct==0 && !rootPlan.detail().contains("is empty");
            rootPlan.apply(s,trash,org);
            assert OfflineStore.parents(s.document()).get(id).isEmpty();
            assert s.document().getJSONArray("folders").getJSONObject(0).getInt("depth")==0;
            rootPlan.undo(s,trash);
            Removal different=Removal.preview(s,trash,org,key,s.current.file.getName(),id);
            OfflineStore second=LocalLibrary.storage(root,LocalLibrary.create(root,"Other","").deviceId);
            blocked(()->different.apply(second,trash,org));
            assert second.current.count==0;
            org.saveFolderAppearance(id,new JSONObject().put("color","red").put("symbol","folder").put("pinned",false));
            blocked(()->Removal.preview(s,trash,org,key,s.current.file.getName(),id));
            org.saveFolderAppearance(id,new JSONObject().put("color","default").put("symbol","folder").put("pinned",false));
            trash.move(s,Collections.singleton(item),false);
            blocked(()->different.apply(s,trash,org));
            blocked(()->Removal.preview(s,trash,org,key,s.current.file.getName(),id));
            assert Arrays.equals(bytes,Files.readAllBytes(s.target(s.current.ref(item,"media")).toPath()));
        } finally {
            try(java.util.stream.Stream<Path> paths=Files.walk(root.toPath())){
                paths.sorted(Comparator.reverseOrder()).forEach(p->p.toFile().delete());
            }
        }
    }
}
