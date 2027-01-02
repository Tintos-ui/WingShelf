package de.eaglemobile.viewer;

import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;

/**
 * On-device originals, independent of the lifetime of any Eagle pairing. A single
 * immutable catalog contains the local metadata, folders, groups and file refs.
 * All changes go through the same atomic pointer used by offline playback.
 */
final class LocalLibrary {
    private LocalLibrary() {}
    static final class ChangedPreview extends IOException {
        ChangedPreview(){super("Preview changed. Load the link again.");}
    }
    static final long MAX_MEDIA = 2L * 1024 * 1024 * 1024;

    static final class CaptureFolder {
        final String id,label;
        CaptureFolder(String id,String label){this.id=id;this.label=label;}
        @Override public String toString(){return label;}
        void assign(JSONObject metadata)throws JSONException{
            metadata.put("folders",new JSONArray().put(id));
        }
    }

    // Build compact labels off the UI thread. The insert rechecks membership under the store lock.
    static List<CaptureFolder> captureFolders(OfflineStore off)throws Exception{
        JSONArray folders=document(off).getJSONArray("folders");
        require(folders.length()<=10000,"Too many folders.");
        Map<String,String> names=new HashMap<>();
        for(int i=0;i<folders.length();i++){
            JSONObject f=folders.getJSONObject(i);
            require(names.put(f.getString("id"),f.getString("name"))==null,"Duplicate folder ID.");
        }
        List<CaptureFolder> result=new ArrayList<>();
        Map<String,Integer> counts=new HashMap<>();
        for(int i=0;i<folders.length();i++){
            JSONObject f=folders.getJSONObject(i);
            String id=f.getString("id"),label=names.get(id);
            if(!f.isNull("parentId")){
                String parent=names.get(f.getString("parentId"));
                require(parent!=null,"Missing parent folder.");
                label=parent+" › "+label;
            }
            counts.put(label,counts.getOrDefault(label,0)+1);
            result.add(new CaptureFolder(id,label));
        }
        for(int i=0;i<result.size();i++){
            CaptureFolder f=result.get(i);
            if(counts.get(f.label)>1)result.set(i,new CaptureFolder(f.id,f.label+" · "+f.id));
        }
        result.sort(Comparator.comparing(f->f.label,String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    static final class Duplicate extends IOException {
        final String id;
        Duplicate(String id) { super("This original is already in this library."); this.id = id; }
    }

    static void require(boolean valid, String message) throws IOException {
        if (!valid) throw new IOException(message);
    }

    static String id() { return UUID.randomUUID().toString().replace("-", ""); }

    static String description(String text) throws IOException {
        if (text == null) return "";
        require(text.length() <= 10000 && !text.contains("\0"), "Use a description of up to 10,000 characters.");
        return text;
    }

    static Connection identity(String name) throws Exception {
        String label = LibraryRegistry.label(name), device = id() + id();
        require(!label.isEmpty(), "Enter a library name.");
        return new Connection("", "", "", device, device, label, "", false, true);
    }

    static OfflineStore storage(File files, String device) throws Exception {
        return new OfflineStore(new File(files, "offline"), device);
    }

    static Connection create(File files, String name, String description) throws Exception {
        Connection c = identity(name);
        JSONObject doc = new JSONObject().put("schema",1).put("deviceId",c.deviceId)
                .put("localLibrary",true).put("description",description(description)).put("coverId","")
                .put("items",new JSONArray()).put("folders",new JSONArray()).put("groups",new JSONArray())
                .put("savedTags",new JSONArray()).put("merged",new JSONArray()).put("skipped",0)
                .put("time",System.currentTimeMillis());
        OfflineStore off = storage(files, c.deviceId);
        require(off.current == null && off.loadWarning.isEmpty(), "Library already exists.");
        off.commit(doc);
        return c;
    }

    static JSONObject document(OfflineStore off) throws Exception {
        require(off != null && off.current != null && off.current.localLibrary && off.loadWarning.isEmpty(),
                "Open an on-device library first.");
        JSONObject doc = off.document();
        require(doc != null && doc.optBoolean("localLibrary") && off.deviceId.equals(doc.opt("deviceId")),
                "Library changed. Reopen it before retrying.");
        return doc;
    }

    static JSONObject profile(OfflineStore off) throws Exception {
        synchronized (off) {
            JSONObject doc = document(off);
            return new JSONObject().put("description",doc.getString("description"))
                    .put("coverId",doc.getString("coverId")).put("count",off.current.count)
                    .put("bytes",off.current.bytes);
        }
    }

    static void updateProfile(OfflineStore off, String description, String coverId) throws Exception {
        synchronized (off) {
            JSONObject doc = document(off);
            String cover = coverId == null ? "" : coverId;
            require(cover.isEmpty() || off.current.index.containsKey(cover), "Choose an item in this library.");
            save(off, doc.put("description",description(description)).put("coverId",cover));
        }
    }

    static void save(OfflineStore off, JSONObject doc) throws Exception {
        OfflineStore.Snapshot previous = off.current;
        require(doc.getJSONArray("savedTags").length()<=100000,"Too many saved tags.");
        LocalLibraryOrganization.catalog(doc);
        off.commit(doc.put("time", System.currentTimeMillis()));
        // Keep the last published index for WebView requests already in flight.
        off.prune(previous);
    }

    static String title(String filename) {
        String raw = filename == null ? "" : filename.trim();
        int last = raw.lastIndexOf('.');
        if (last > 0) raw = raw.substring(0,last);
        raw = raw.replaceAll("[\\\\/:*?\"<>|\\p{Cc}]", "_").trim();
        if (raw.length() > 240) raw = raw.substring(0,Character.isHighSurrogate(raw.charAt(239)) ? 239 : 240);
        raw = raw.replaceFirst("[.\\s]+$","");
        if (raw.isEmpty() || raw.matches("(?i)^(con|prn|aux|nul|com[1-9]|lpt[1-9])(?:\\..*)?$"))
            return "Media " + System.currentTimeMillis();
        return raw;
    }

    // Verify before opening a potentially truncating provider stream. A migrated
    // row may have a revision distinct from its saved SHA-256.
    static void exportOriginal(OfflineStore store,OfflineStore.Snapshot selected,String id,
                               Callable<OutputStream> destination)throws Exception{
        require(selected!=null&&selected.localLibrary&&OfflineStore.id(id),"Select a local original.");
        OfflineStore.Ref ref=selected.ref(id,"media");
        String expected;
        synchronized(store){
            store.requireCurrent(selected);
            require(ref!=null&&store.complete(ref),"Original unavailable. Check Media health.");
            expected=store.row(id).getString("sha256");
        }
        File source=store.target(ref);
        require(expected.equals(ImportQueue.digest(source,new SyncClient.Cancel())),
                "Original bytes changed. Check Media health before exporting.");
        store.requireCurrent(selected);
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(source);OutputStream out=destination.call()){
            require(out!=null,"Choose a writable location.");
            byte[] buffer=new byte[65536];
            long count=0;
            for(int n;(n=in.read(buffer))!=-1;){
                count+=n;
                require(n>0&&count<=ref.size&&!Thread.currentThread().isInterrupted(),"Export interrupted.");
                sha.update(buffer,0,n);
                out.write(buffer,0,n);
            }
            require(count==ref.size&&expected.equals(ImportQueue.digest(sha)),
                    "Original changed during export. Discard the destination copy.");
            out.flush();
            store.requireCurrent(selected);
        }catch(Exception failed){
            throw new IOException("Export could not be confirmed. Discard any destination copy and retry.",failed);
        }
    }

    private static void checkImport(BooleanSupplier stop)throws InterruptedIOException{
        if(stop.getAsBoolean()||Thread.currentThread().isInterrupted())
            throw new InterruptedIOException("Import stopped before saving this file.");
    }

    /** Bounded copy with a reserve for the OS and the immutable catalog. The caller owns the source stream. */
    static String copy(InputStream in, File part, long max) throws Exception {
        return copy(in,part,max,()->false);
    }
    private static String copy(InputStream in,File part,long max,BooleanSupplier stop)throws Exception{
        return copy(in,part,max,stop,false);
    }
    private static String copy(InputStream in,File part,long max,BooleanSupplier stop,boolean planned)throws Exception{
        checkImport(stop);
        if(planned)CaptureSource.requireSpace(part.getParentFile().getUsableSpace(),max);
        require(in != null, "Could not open this file.");
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        long count = 0, available = Math.max(0,part.getParentFile().getUsableSpace() - OfflineStore.RESERVE);
        byte[] buffer = new byte[65536];
        try (FileOutputStream out = new FileOutputStream(part)) {
            for (int n; (n = in.read(buffer)) != -1;) {
                checkImport(stop);
                require(n>0,"Copy interrupted.");
                count += n;
                require(count <= max, "Media exceeds the allowed size.");
                require(count <= available, "Not enough free storage.");
                if(planned)CaptureSource.requireSpace(part.getParentFile().getUsableSpace(),max-count+n);
                out.write(buffer,0,n);
                sha.update(buffer,0,n);
            }
            checkImport(stop);
            require(count > 0, "Empty file.");
            out.getFD().sync();
        }
        return ImportQueue.digest(sha);
    }

    static JSONObject add(OfflineStore off, InputStream in, String filename, String mime,
                          JSONObject metadata) throws Exception {
        return add(off,in,filename,mime,metadata,-1);
    }

    static JSONObject add(OfflineStore off, InputStream in, String filename, String mime,
                          JSONObject metadata, long expectedSize) throws Exception {
        return add(off,in,filename,mime,metadata,expectedSize,null);
    }

    static JSONObject add(OfflineStore off,InputStream in,String filename,String mime,
                          JSONObject metadata,long expectedSize,String reviewedDigest)throws Exception {
        return add(off,in,filename,mime,metadata,expectedSize,reviewedDigest,()->false);
    }

    static JSONObject add(OfflineStore off,InputStream in,String filename,String mime,
                          JSONObject metadata,long expectedSize,String reviewedDigest,BooleanSupplier stop)throws Exception {
        checkImport(stop);
        require(off != null && off.current != null && off.current.localLibrary, "Choose an on-device library.");
        File incoming = new File(off.root,"incoming");
        Files.createDirectories(incoming.toPath());
        File part = File.createTempFile("local-", ".part", incoming);
        try {
            boolean large=reviewedDigest!=null&&expectedSize>CaptureSource.MAX_BYTES;
            if(large)require(expectedSize<=MAX_MEDIA&&"video/mp4".equals(mime),"Invalid large video preview.");
            long limit=reviewedDigest==null?MAX_MEDIA:(large?expectedSize:CaptureSource.MAX_BYTES);
            String digest=copy(in,part,limit,stop,large);
            if(reviewedDigest!=null&&!reviewedDigest.equals(digest))throw new ChangedPreview();
            String ext=MediaFormats.local(part,filename,mime),id=id();
            if(large)require("mp4".equals(ext),"Expected an MP4 preview.");
            require(expectedSize<0 || part.length()==expectedSize, "The provider returned an incomplete file. Try again.");
            JSONObject values = EmbeddedMetadata.inspect(part, "." + ext).getJSONObject("values");
            long now = System.currentTimeMillis();
            JSONObject ref = new JSONObject().put("revision",digest).put("size",part.length())
                    .put("type",MediaFormats.mime(ext));
            JSONObject row = new JSONObject().put("id",id).put("name",title(filename))
                    .put("ext",ext).put("sha256",digest).put("size",part.length())
                    .put("width",values.optInt("width")).put("height",values.optInt("height"))
                    .put("annotation","").put("url","").put("rating",0)
                    .put("tags",new JSONArray()).put("folders",new JSONArray())
                    .put("mtime",now).put("modifiedAt",now).put("importedAt",now)
                    .put("offlineFiles",new JSONObject().put("media",ref));
            synchronized (off) {
                checkImport(stop);
                JSONObject doc = document(off);
                JSONArray rows = doc.getJSONArray("items");
                require(rows.length() < OfflineStore.MAX_ITEMS, "This library is full.");
                for (int i = 0; i < rows.length(); ++i) {
                    JSONObject other = rows.getJSONObject(i);
                    if (digest.equals(other.optString("sha256"))) throw new Duplicate(other.getString("id"));
                }
                apply(doc, row, metadata == null ? new JSONObject() : metadata);
                rows.put(row);
                OfflineStore.Ref file = new OfflineStore.Ref(id,ref);
                require(!off.target(file).exists(), "Media already exists.");
                // Finish this atomic publication once it has started.
                checkImport(stop);
                if(large)CaptureSource.requireSpace(off.freeBytes(),0);
                off.finalizeFile(part,file);
                try { save(off, doc); }
                catch (Exception failed) {
                    if (!off.current.index.containsKey(id)) off.target(file).delete();
                    throw failed;
                }
                return row;
            }
        } finally { part.delete(); incoming.delete(); }
    }

    private static void apply(JSONObject doc, JSONObject row, JSONObject patch) throws Exception {
        apply(doc,row,patch,null,null);
    }

    // Batch callers reuse indexes from the same unpublished document.
    static void apply(JSONObject doc, JSONObject row, JSONObject patch,
                      Map<String,String> tagNames, Map<String,String> parents) throws Exception {
        for (String field : EditJournal.FIELDS) {
            if (!patch.has(field)) continue;
            Object value = patch.get(field);
            InlineEdit.validateType(field,value,true);
            if ("tags".equals(field)) {
                JSONArray catalog = doc.getJSONArray("savedTags"), tags = new JSONArray();
                Map<String,String> names = tagNames==null?LocalLibraryOrganization.tagMap(catalog):tagNames;
                for (String tag : LocalLibraryOrganization.names((JSONArray)value,500)) {
                    String key = TagLibrary.key(tag);
                    if (!names.containsKey(key)) { names.put(key,tag); catalog.put(tag); }
                    tags.put(names.get(key));
                }
                value = tags;
            } else if ("folders".equals(field)) {
                Map<String,String> folders = parents==null?OfflineStore.parents(doc):parents;
                JSONArray selected = (JSONArray)value;
                for (int i = 0; i < selected.length(); ++i)
                    require(folders.containsKey(selected.getString(i)), "Selected folder does not exist in this library.");
            }
            row.put(field,value);
        }
        row.put("modifiedAt",System.currentTimeMillis());
    }

    static JSONObject edit(OfflineStore off, String id, JSONObject patch) throws Exception {
        synchronized (off) {
            JSONObject doc = document(off);
            JSONObject row = LocalTrashStore.rows(doc).get(id);
            require(row != null, "This item is no longer available.");
            apply(doc, row, patch);
            save(off, doc);
            return row;
        }
    }

    static int editMany(OfflineStore off, Map<String,JSONObject> patches) throws Exception {
        synchronized (off) {
            require(!patches.isEmpty() && patches.size() <= 500, "Choose 1–500 items.");
            JSONObject doc = document(off);
            Map<String,JSONObject> rows = LocalTrashStore.rows(doc);
            require(rows.keySet().containsAll(patches.keySet()), "Selection changed. No edits were saved.");
            for (Map.Entry<String,JSONObject> entry : patches.entrySet())
                apply(doc, rows.get(entry.getKey()), entry.getValue());
            save(off, doc);
            return patches.size();
        }
    }

    static JSONObject organization(OfflineStore off) throws Exception {
        synchronized (off) { return LocalLibraryOrganization.catalog(document(off)); }
    }

    static JSONObject command(OfflineStore off, JSONObject command, boolean preview) throws Exception {
        synchronized (off) {
            JSONObject doc = document(off);
            JSONObject result = LocalLibraryOrganization.command(doc, command, preview);
            if (!preview) save(off,doc);
            return result;
        }
    }

    static void export(File files, Connection c, OutputStream out) throws Exception {
        LocalLibraryArchive.export(files,c,out);
    }

    static Connection restore(File files, InputStream in) throws Exception {
        return LocalLibraryArchive.restore(files,in);
    }
}
