package de.eaglemobile.viewer;

import org.json.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

import static de.eaglemobile.viewer.LocalLibrary.require;

/** The existing viewer's command and preview protocol, applied to a private catalog in one commit. */
final class LocalLibraryOrganization {
    private LocalLibraryOrganization() {}
    private static final List<String> COLORS = Arrays.asList("red","orange","yellow","green","aqua","blue","purple","pink");
    private static String label(Object value) throws IOException {
        require(value instanceof String, "Expected a name.");
        String text = (String)value;
        require(!text.isEmpty() && text.equals(text.trim()) && text.length() <= 256
                && !text.matches("(?s).*\\p{Cc}.*"), "Use a single-line name of up to 256 characters.");
        return text;
    }

    static Set<String> names(JSONArray tags, int limit) throws Exception {
        require(tags.length() <= limit, "Too many tags.");
        Set<String> unique = new HashSet<>(), result = new LinkedHashSet<>();
        for (int i = 0; i < tags.length(); ++i) {
            String tag = label(tags.get(i));
            require(unique.add(TagLibrary.key(tag)), "Choose each tag only once.");
            result.add(tag);
        }
        return result;
    }

    static Map<String,String> tagMap(JSONArray catalog) throws Exception {
        Map<String,String> tags = new LinkedHashMap<>();
        for (String tag : names(catalog,100000)) tags.put(TagLibrary.key(tag),tag);
        return tags;
    }

    static JSONObject catalog(JSONObject doc) throws Exception {
        JSONArray rows = doc.getJSONArray("items");
        JSONObject counts = new JSONObject();
        JSONArray saved = doc.getJSONArray("savedTags");
        for (int i = 0; i < saved.length(); ++i) counts.put(saved.getString(i),0);
        for (int i = 0; i < rows.length(); ++i) {
            JSONArray tags = rows.getJSONObject(i).getJSONArray("tags");
            for (int j = 0; j < tags.length(); ++j) {
                String tag = tags.getString(j);
                counts.put(tag,counts.optInt(tag)+1);
            }
        }
        JSONArray recent = new JSONArray();
        for (int i = saved.length()-1; i >= Math.max(0,saved.length()-20); --i) recent.put(saved.getString(i));
        JSONObject result = new JSONObject().put("tags",saved).put("groups",doc.getJSONArray("groups"))
                .put("merged",doc.getJSONArray("merged")).put("recent",recent).put("starred",new JSONArray())
                .put("counts",counts).put("globalAllowed",true).put("canManage",true).put("batchMerge",true)
                .put("folderManage",true).put("splitMerge",true);
        require(result.toString().getBytes(StandardCharsets.UTF_8).length <= OrganizationStore.MAX,
                "Tag catalog exceeds 4 MiB.");
        return result;
    }

    static JSONObject command(JSONObject doc, JSONObject request, boolean preview) throws Exception {
        String op = request.getString("op");
        JSONObject operation = new JSONObject().put("ok",true);
        if (op.equals("folder-create") || op.equals("folder-save")) {
            require(!preview, "Invalid folder preview.");
            operation.put("id",folder(doc,request,op.equals("folder-create")));
        } else if (Arrays.asList("group-create","group-save","group-delete").contains(op)) {
            require(!preview, "Invalid group preview.");
            group(doc,request,op);
        } else {
            JSONObject result = transform(doc,request,op,preview);
            if (preview) return result;
            operation.put("appliedCount",result.getInt("affected"));
        }
        return catalog(doc).put("operation",operation);
    }

    private static int find(JSONArray list, String key, String value) throws Exception {
        for (int i=0;i<list.length();++i) if(value.equals(list.getJSONObject(i).optString(key)))return i;
        throw new IOException("Selection changed. Refresh and retry.");
    }

    private static String folder(JSONObject doc, JSONObject r, boolean create) throws Exception {
        JSONArray folders = doc.getJSONArray("folders");
        String parent = r.isNull("parentId") ? "" : r.getString("parentId");
        int depth = parent.isEmpty() ? 0 : folders.getJSONObject(find(folders,"id",parent)).getInt("depth")+1;
        String name = label(r.get("name")), description = LocalLibrary.description(r.optString("description",""));
        require(name.length() <= 240 && depth <= 64, "Folder name or nesting is too long.");
        JSONObject row;
        if (create) {
            require(folders.length() < 10000, "Too many folders.");
            row = new JSONObject().put("id",LocalLibrary.id()).put("depth",depth)
                    .put("parentId",parent.isEmpty()?JSONObject.NULL:parent);
            folders.put(row);
        } else {
            row = folders.getJSONObject(find(folders,"id",r.getString("id")));
            JSONObject base = r.getJSONObject("base");
            require((row.isNull("parentId") ? "" : row.getString("parentId")).equals(parent)
                    && row.getString("name").equals(base.getString("name"))
                    && row.getString("description").equals(base.getString("description")),
                    "Folder changed. Refresh and retry.");
        }
        row.put("name",name).put("description",description);
        return row.getString("id");
    }

    private static void group(JSONObject doc, JSONObject r, String op) throws Exception {
        JSONArray groups = doc.getJSONArray("groups");
        JSONObject group;
        if (op.equals("group-create")) {
            require(groups.length() < 5000, "Too many tag groups.");
            group = new JSONObject().put("id",LocalLibrary.id());
            groups.put(group);
        } else {
            int index = find(groups,"id",r.getString("id"));
            group = groups.getJSONObject(index);
            JSONObject base = r.getJSONObject("base");
            for (String field : Arrays.asList("id","name","color","tags"))
                require(EditJournal.equal(group.get(field),base.get(field)), "Tag group changed. Refresh and retry.");
            if (op.equals("group-delete")) { groups.remove(index); return; }
        }
        String color = r.getString("color");
        Set<String> tags = names(r.getJSONArray("tags"),5000);
        require(COLORS.contains(color) && new HashSet<>(TagLibrary.values(doc.getJSONArray("savedTags"))).containsAll(tags),
                "Unknown group color or tag.");
        group.put("color",color).put("name",label(r.get("name"))).put("tags",new JSONArray(tags));
    }

    private static boolean replace(JSONObject row, Set<String> from, Set<String> to, int limit) throws Exception {
        JSONArray tags = row.getJSONArray("tags");
        Set<String> changed = new LinkedHashSet<>();
        boolean matched = false;
        for (int i=0; i<tags.length(); ++i) {
            String name = tags.getString(i);
            if (from.contains(name)) { matched=true; changed.addAll(to); }
            else changed.add(name);
        }
        if (matched) {
            require(changed.size() <= limit, "Too many tags after this change.");
            row.put("tags",new JSONArray(changed));
        }
        return matched;
    }

    private static JSONObject transform(JSONObject doc, JSONObject r, String op, boolean preview) throws Exception {
        boolean split = op.equals("tag-split"), remove = op.equals("tag-remove-media");
        boolean batch = op.equals("tag-merge-many"), rename = op.equals("tag-rename");
        require(split || remove || batch || rename || op.equals("tag-merge"), "Unknown tag operation.");
        require(!preview || split || remove || batch,"Invalid tag preview.");
        Map<String,String> known = tagMap(doc.getJSONArray("savedTags"));
        JSONArray history = doc.getJSONArray("merged"), rows = doc.getJSONArray("items");
        Set<String> from = new LinkedHashSet<>(), to = new LinkedHashSet<>();
        String target = remove ? "" : label(r.get(rename?"name":"target"));
        String canonical = known.get(TagLibrary.key(target));
        if (rename) require(canonical == null || canonical.equals(r.getString("source")), "Tag exists. Use Merge instead.");
        else if (canonical != null) target = canonical;
        JSONObject result = new JSONObject();
        if (remove) {
            from.addAll(names(r.getJSONArray("tags"),20));
            result.put("tags",new JSONArray(from));
        } else if (split) {
            from.add(target);
            JSONObject record = history.getJSONObject(find(history,"target",target));
            JSONArray originals = record.getJSONArray("constituents");
            for (String tag : names(originals,500)) to.add(known.getOrDefault(TagLibrary.key(tag),tag));
            result.put("target",target).put("constituents",originals).put("replacement",new JSONArray(to));
        } else {
            if (batch) from.addAll(names(r.getJSONArray("sources"),20));
            else from.add(label(r.get("source")));
            require(from.size() > 1 || !from.contains(target), "Choose a different destination tag.");
            to.add(target);
            result.put("sources",new JSONArray(from)).put("target",target).put("existing",canonical!=null)
                    .put("sourceCount",from.size());
        }
        require(!from.isEmpty() && new HashSet<>(known.values()).containsAll(from), "Choose existing tags.");
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        sha.update(op.getBytes(StandardCharsets.UTF_8));
        sha.update(result.toString().getBytes(StandardCharsets.UTF_8));
        sha.update(doc.toString().getBytes(StandardCharsets.UTF_8));
        String fingerprint = ImportQueue.digest(sha);
        int affected=0, changed=0;
        for (int i=0;i<rows.length();++i) {
            JSONObject item = rows.getJSONObject(i);
            JSONArray original = item.getJSONArray("tags");
            if (replace(item,from,to,500)) {
                ++affected;
                if (!EditJournal.equal(original,item.get("tags"))) {
                    ++changed;
                    item.put("modifiedAt",System.currentTimeMillis());
                }
            }
        }
        result.put("fingerprint",fingerprint).put("affected",affected).put("changed",changed);
        if (preview) return result;
        if (remove || split || batch)
            require(fingerprint.equals(r.optString("fingerprint")) && affected == r.optInt("affected",-1),
                    "The library changed. Preview the operation again.");
        if (remove) return result;
        JSONArray groups = doc.getJSONArray("groups");
        for (int i=0;i<groups.length();++i) replace(groups.getJSONObject(i),from,to,5000);
        for (String tag : from) known.remove(TagLibrary.key(tag));
        for (String tag : to) known.put(TagLibrary.key(tag),tag);
        doc.put("savedTags",new JSONArray(known.values()));
        if (split) history.remove(find(history,"target",target));
        else if (rename) {
            for (int i=0;i<history.length();++i) {
                JSONObject entry = history.getJSONObject(i);
                if (from.contains(entry.getString("target"))) entry.put("target",target);
            }
        } else {
            Set<String> constituents = new LinkedHashSet<>();
            for (int i=history.length()-1;i>=0;--i) {
                JSONObject record = history.getJSONObject(i);
                String prior = record.getString("target");
                if (target.equals(prior) || from.contains(prior)) {
                    constituents.addAll(names(record.getJSONArray("constituents"),500));
                    history.remove(i);
                }
            }
            constituents.addAll(from);
            Set<String> unique = new HashSet<>();
            constituents.removeIf(t -> !unique.add(TagLibrary.key(t)));
            require(constituents.size() <= 500, "Too many constituent tags.");
            history.put(new JSONObject().put("target",target).put("constituents",new JSONArray(constituents)));
        }
        return result;
    }

    /** Archive inputs are untrusted. Check structure before publishing or writing media. */
    static void validate(JSONObject doc) throws Exception {
        JSONArray folders = doc.getJSONArray("folders"), groups = doc.getJSONArray("groups");
        JSONArray history = doc.getJSONArray("merged");
        Map<String,Integer> depths = new HashMap<>();
        require(folders.length()<=10000 && groups.length()<=5000 && history.length()<=100000,"Catalog is too large.");
        for (int i=0;i<folders.length();++i) {
            JSONObject f = folders.getJSONObject(i);
            String id = f.getString("id");
            int depth = f.isNull("parentId") ? 0 : depths.getOrDefault(f.getString("parentId"),-10)+1;
            require(OfflineStore.id(id) && !depths.containsKey(id) && depth>=0 && depth<=64 && f.getInt("depth")==depth
                    && label(f.get("name")).length()<=240, "Invalid folder.");
            LocalLibrary.description(f.getString("description"));
            depths.put(id,depth);
        }
        Set<String> catalog = new HashSet<>(tagMap(doc.getJSONArray("savedTags")).values());
        Set<String> ids = new HashSet<>();
        for (int i=0;i<groups.length();++i) {
            JSONObject g = groups.getJSONObject(i);
            label(g.get("name"));
            require(OfflineStore.id(g.getString("id")) && ids.add(g.getString("id")) && COLORS.contains(g.getString("color"))
                    && catalog.containsAll(names(g.getJSONArray("tags"),5000)), "Invalid group.");
        }
        Set<String> merged = new HashSet<>();
        for (int i=0;i<history.length();++i) {
            JSONObject r = history.getJSONObject(i);
            String target = r.getString("target");
            require(catalog.contains(target) && merged.add(target) && !names(r.getJSONArray("constituents"),500).isEmpty(),
                    "Invalid tag merge.");
        }
        catalog(doc);
    }
    /** One native review, bound to immutable active and Trash snapshots. No media IO. */
    static final class Removal {
        private final OfflineStore.Snapshot before,deleted;
        private volatile OfflineStore.Snapshot after;
        final String id,name,parentName;
        final int direct,children,descendants;

        private Removal(OfflineStore store,LocalTrashStore trash,JSONObject doc,String id) throws Exception {
            before=store.current;
            deleted=trash.storage.current;
            this.id=id;
            JSONArray folders=doc.getJSONArray("folders");
            JSONObject target=folders.getJSONObject(find(folders,"id",id));
            name=target.getString("name");
            String parent=target.isNull("parentId")?"":target.getString("parentId");
            parentName=parent.isEmpty()?"the library root":folders.getJSONObject(find(folders,"id",parent)).getString("name");
            int count=0;
            JSONArray items=doc.getJSONArray("items");
            for(int i=0;i<items.length();i++)if(index(items.getJSONObject(i),id)>=0)count++;
            direct=count;
            Map<String,String> parents=OfflineStore.parents(doc);
            require(parents.size()==folders.length(),"Duplicate folder IDs.");
            Set<String> siblings=new HashSet<>(),promoted=new HashSet<>();
            int below=0;
            for(int i=0;i<folders.length();i++){
                JSONObject f=folders.getJSONObject(i);
                String key=f.getString("id"),p=parents.get(key);
                String label=java.text.Normalizer.normalize(f.getString("name").trim(),java.text.Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
                if(!key.equals(id)&&parent.equals(p))siblings.add(label);
                if(id.equals(p))require(promoted.add(label),"Rename duplicate subfolders before removing this folder.");
                if(descendant(parents,key,id))below++;
            }
            require(Collections.disjoint(siblings,promoted),"A subfolder name already exists at the destination. Rename it first.");
            children=promoted.size();
            descendants=below;
        }
        private static boolean descendant(Map<String,String> parents,String key,String id)throws Exception{
            int depth=0;
            boolean below=false;
            while(!key.isEmpty()){
                key=parents.get(key);
                require(key!=null && ++depth<=65,"Invalid folder hierarchy.");
                if(id.equals(key))below=true;
            }
            return below;
        }
        private static int index(JSONObject row,String id)throws Exception{
            JSONArray refs=row.getJSONArray("folders");
            int found=-1;
            for(int i=0;i<refs.length();i++)if(id.equals(refs.getString(i))){
                require(found<0,"Duplicate folder assignment.");
                found=i;
            }
            return found;
        }
        private static void references(OfflineStore store,LocalTrashStore trash,OrganizationStore org,String id)throws Exception{
            require(store.deviceId.equals(org.root.getName()) && store.deviceId.equals(trash.storage.deviceId)
                    && trash.storage.loadWarning.isEmpty(),"Check library and Trash availability.");
            require(!org.folderDecorations().has(id),"Reset this folder’s appearance and save it first.");
            JSONArray searches=org.searches();
            for(int i=0;i<searches.length();i++){
                JSONObject filter=searches.getJSONObject(i).optJSONObject("filter");
                require(filter==null||!id.equals(filter.optString("folder")),"Update the saved search using this folder first.");
            }
            JSONObject t=trash.storage.document();
            if(t!=null){
                JSONArray items=t.getJSONArray("items");
                for(int i=0;i<items.length();i++)require(index(items.getJSONObject(i),id)<0,
                        "Restore media assigned to this folder from Trash first.");
            }
        }
        static Removal preview(OfflineStore store,LocalTrashStore trash,OrganizationStore org,String library,String version,String id)throws Exception{
            synchronized(trash){synchronized(store){
                require(store.deviceId.equals(library)&&store.current!=null&&store.current.localLibrary
                        &&store.current.file.getName().equals(version),"Library changed. Reopen Folder Manager.");
                store.requireCurrent(store.current);
                trash.storage.requireCurrent(trash.storage.current);
                references(store,trash,org,id);
                return new Removal(store,trash,LocalLibrary.document(store),id);
            }}
        }
        String detail(){
            return "Remove “"+name+"” from this catalog?\n\n"+
                    (direct==0&&children==0?"This folder is empty.":"Direct media assignments to clear: "+direct+
                    ". Other assignments stay intact.\nDirect subfolders to move to "+parentName+": "+children+
                    ". Nested folders kept with them: "+(descendants-children)+".")+
                    "\n\nAll media files stay in the library. Undo in Folder Manager before another change or leaving the library.";
        }
        void apply(OfflineStore store,LocalTrashStore trash,OrganizationStore org)throws Exception{
            synchronized(trash){store.withLocalLabels(before,()->{
                trash.storage.requireCurrent(deleted);
                references(store,trash,org,id);
                JSONObject doc=LocalLibrary.document(store);
                JSONArray folders=doc.getJSONArray("folders"),items=doc.getJSONArray("items");
                Map<String,String> parents=OfflineStore.parents(doc);
                int at=find(folders,"id",id);
                Object parent=folders.getJSONObject(at).opt("parentId");
                for(int i=0;i<folders.length();i++){
                    JSONObject f=folders.getJSONObject(i);
                    if(descendant(parents,f.getString("id"),id))f.put("depth",f.getInt("depth")-1);
                    if(id.equals(f.optString("parentId")))f.put("parentId",parent==null?JSONObject.NULL:parent);
                }
                folders.remove(at);
                for(int i=0;i<items.length();i++){
                    JSONObject row=items.getJSONObject(i);
                    int pos=index(row,id);
                    if(pos>=0){
                        row.getJSONArray("folders").remove(pos);
                        row.put("modifiedAt",System.currentTimeMillis());
                    }
                }
                validate(doc);
                LocalLibrary.save(store,doc);
                after=store.current;
            });}
        }
        boolean available(OfflineStore store,LocalTrashStore trash){
            return store!=null&&trash!=null&&after!=null&&store.current==after&&trash.storage.current==deleted;
        }
        void undo(OfflineStore store,LocalTrashStore trash)throws Exception{
            synchronized(trash){store.withLocalLabels(after,()->{
                require(available(store,trash),"Folder undo expired.");
                trash.storage.requireCurrent(deleted);
                // save retains precisely the previous immutable catalog. Never accept a viewer path.
                JSONObject previous=new JSONObject(new String(java.nio.file.Files.readAllBytes(before.file.toPath()),StandardCharsets.UTF_8));
                require(previous.optBoolean("localLibrary")&&store.deviceId.equals(previous.opt("deviceId")),"Wrong library.");
                LocalLibrary.save(store,previous);
            });}
        }
    }
}
