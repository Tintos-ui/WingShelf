package de.eaglemobile.viewer;

import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;

import static de.eaglemobile.viewer.LocalLibrary.require;

/**
 * Portable standalone library. No absolute paths, credentials, device identity,
 * sync state or executable content. Restore never overwrites an existing store.
 * ZIP entry names are compared with expected names, never used as file paths.
 */
final class LocalLibraryArchive {
    private LocalLibraryArchive() {}
    private static final String WITH_RULES="wingshelf-library/3";
    private static final String WITH_LABELS="wingshelf-library/2";
    private static final String SCHEMA = "wingshelf-library/1";
    private static final List<String> TEXT_FIELDS = Arrays.asList("name","url","annotation");

    private static JSONObject fields(JSONObject from, String... allowed) throws Exception {
        JSONObject out = new JSONObject();
        for (String key : allowed) out.put(key,from.get(key));
        return out;
    }

    private static JSONArray portableRows(JSONObject doc, boolean trash) throws Exception {
        JSONArray result = new JSONArray();
        if (doc == null) return result;
        JSONArray items = doc.getJSONArray("items");
        for (int i=0;i<items.length();++i) {
            JSONObject item = items.getJSONObject(i);
            JSONObject row = fields(item,"id","name","ext","sha256","width","height","size","annotation","url",
                    "tags","folders","rating","mtime","modifiedAt","importedAt");
            if (item.has("archivedText")) {
                JSONObject text = item.getJSONObject("archivedText");
                for (Iterator<String> it=text.keys();it.hasNext();) {
                    String key=it.next();
                    require(TEXT_FIELDS.contains(key),"Invalid archived text field.");
                    try { InlineEdit.validateType(key,text.get(key),false); }
                    catch (Exception invalid) { throw new IOException("Invalid archived text.",invalid); }
                }
                row.put("archivedText",text);
            }
            if (trash) row.put("trashedAt",item.getLong("trashedAt"));
            result.put(row);
        }
        return result;
    }

    // Older Eagle titles and source addresses can be valid display text but
    // unsuitable for use as a filename or link. Keep them as inert, bounded
    // text, outside all editable fields. Restore still validates every live
    // field strictly and never promotes archived text to a path or a URL.
    private static JSONArray backupRows(JSONObject doc, boolean trash) throws Exception {
        JSONArray rows=portableRows(doc,trash);
        for (int i=0;i<rows.length();++i) {
            JSONObject row=rows.getJSONObject(i);
            for (String key : TEXT_FIELDS) {
                Object value=row.get(key);
                try { InlineEdit.validateType(key,value,true); }
                catch (Exception invalidEdit) {
                    InlineEdit.validateType(key,value,false);
                    JSONObject text=row.optJSONObject("archivedText");
                    if (text==null) row.put("archivedText",text=new JSONObject());
                    require(!text.has(key)||value.equals(text.get(key)),"Conflicting archived text.");
                    text.put(key,value);
                    String safe=key.equals("name")?LocalLibrary.title(value+"."+row.getString("ext")):"";
                    InlineEdit.validateType(key,safe,true);
                    row.put(key,safe);
                }
            }
        }
        return rows;
    }

    private static void writeJson(ZipOutputStream zip, String path, JSONObject value, MessageDigest sha) throws Exception {
        byte[] bytes = value.toString().getBytes(StandardCharsets.UTF_8);
        require(bytes.length <= OfflineStore.MAX_JSON, "Catalog is too large to back up.");
        zip.putNextEntry(new ZipEntry(path));
        zip.write(bytes);
        zip.closeEntry();
        sha.update(bytes);
    }

    private static String entryName(JSONObject row) throws Exception {
        return "media/" + row.getString("id") + "." + row.getString("ext");
    }

    private static void originals(ZipOutputStream zip, JSONArray rows, OfflineStore off) throws Exception {
        byte[] buffer = new byte[65536];
        for (int i=0;i<rows.length();++i) {
            JSONObject row = rows.getJSONObject(i);
            OfflineStore.Ref file = off.current.ref(row.getString("id"),"media");
            require(file != null && off.complete(file), "An original is missing.");
            zip.putNextEntry(new ZipEntry(entryName(row)));
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            try (InputStream input = new FileInputStream(off.target(file))) {
                for (int n;(n=input.read(buffer))!=-1;) {
                    require(!Thread.currentThread().isInterrupted(), "Backup interrupted.");
                    zip.write(buffer,0,n);
                    sha.update(buffer,0,n);
                }
            }
            zip.closeEntry();
            require(ImportQueue.digest(sha).equals(row.getString("sha256")), "An original changed during backup.");
        }
    }

    private static JSONObject settings(OrganizationStore org)throws Exception{
        return new JSONObject().put("searches",org.searches()).put("favorites",org.favorites())
                .put("decorations",org.folderDecorations());
    }

    static void export(File files, Connection c, OutputStream out) throws Exception {
        export(files,c,out,null);
    }
    static void export(File files,Connection c,OutputStream out,People.Backup labels)throws Exception{
        require(c != null && c.local() && out != null, "Select a local library and a backup destination.");
        OfflineStore active = LocalLibrary.storage(files,c.deviceId);
        LocalTrashStore trash = new LocalTrashStore(new File(files,"trash"),c.deviceId);
        OrganizationStore org = new OrganizationStore(new File(files,"organization"),c.deviceId);
        JSONObject doc = LocalLibrary.document(active);
        require(trash.storage.loadWarning.isEmpty() && Collections.disjoint(active.current.index.keySet(),trash.hidden()),
                "Reopen your library and check Trash before exporting.");
        JSONObject catalog = fields(doc,"description","coverId","groups","folders","merged","savedTags")
                .put("format",SCHEMA).put("name",c.displayName()).put("items",backupRows(doc,false));
        if(labels!=null){
            labels.check(active,trash.storage);
            catalog.put("format",WITH_LABELS).put("manualLabels",labels.rows);
            if(labels.combinations.length()>0)
                catalog.put("format",WITH_RULES).put("manualCombinations",labels.combinations);
            new Review(catalog,"");
        }
        JSONObject deleted = new JSONObject().put("items",backupRows(trash.storage.document(),true));
        JSONObject settings = settings(org);
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(out,65536))) {
            zip.setLevel(Deflater.BEST_SPEED);
            writeJson(zip,"catalog.json",catalog,sha);
            writeJson(zip,"trash.json",deleted,sha);
            writeJson(zip,"organization.json",settings,sha);
            zip.setLevel(Deflater.NO_COMPRESSION);
            originals(zip,catalog.getJSONArray("items"),active);
            originals(zip,deleted.getJSONArray("items"),trash.storage);
            // Never certify a mixed snapshot if another activity published during the copy.
            zip.flush();
            active.requireCurrent(active.current);
            trash.storage.requireCurrent(trash.storage.current);
            require(settings.toString().equals(settings(org).toString()),"Organization changed. Retry backup.");
            if(labels!=null)labels.check(active,trash.storage);
            zip.putNextEntry(new ZipEntry("complete.sha256"));
            zip.write(ImportQueue.digest(sha).getBytes(StandardCharsets.US_ASCII));
            zip.closeEntry();
        }
    }

    private static void expect(ZipInputStream zip, String path) throws Exception {
        ZipEntry entry = zip.getNextEntry();
        require(entry != null && !entry.isDirectory() && path.equals(entry.getName()), "Invalid or incomplete backup.");
    }

    private static byte[] read(ZipInputStream zip, String path, int max) throws Exception {
        expect(zip,path);
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        byte[] buffer = new byte[32768];
        for (int n; (n=zip.read(buffer))!=-1;) {
            require(n > 0 && data.size()+n <= max, "Backup metadata is too large.");
            data.write(buffer,0,n);
        }
        return data.toByteArray();
    }

    private static JSONObject readJson(ZipInputStream zip, String path, MessageDigest sha) throws Exception {
        byte[] data = read(zip,path,OfflineStore.MAX_JSON);
        sha.update(data);
        return parseJson(data);
    }
    private static JSONObject parseJson(byte[] data)throws Exception{
        String json=StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(data)).toString();
        // Keep the Android recursive JSON parser away from adversarial nesting.
        boolean quoted=false;
        int depth=0;
        for (int i=0;i<json.length();++i) {
            char ch = json.charAt(i);
            if (quoted && ch=='\\') { ++i; continue; }
            if (ch=='"') quoted=!quoted;
            else if (!quoted) {
                if (ch=='{' || ch=='[') ++depth;
                if (ch=='}' || ch==']') --depth;
                require(depth>=0 && depth<=16 && ch!='\'' && ch!='/' && ch!='#', "Invalid backup JSON.");
            }
        }
        require(depth==0 && !quoted,"Incomplete backup JSON.");
        return new JSONObject(json);
    }

    private static void install(ZipInputStream zip, JSONArray rows, OfflineStore destination, Set<String> ids,
                                Set<String> folders) throws Exception {
        for (int i=0;i<rows.length();++i) {
            JSONObject row = rows.getJSONObject(i);
            String id = row.getString("id"), digest = row.getString("sha256"), ext = row.getString("ext");
            long size = row.getLong("size");
            require(OfflineStore.id(id) && ids.add(id) && Connection.secret(digest)
                    && size>0 && size<=LocalLibrary.MAX_MEDIA, "Invalid backup media record.");
            try {
                for (String key : EditJournal.FIELDS) InlineEdit.validateType(key,row.get(key),true);
            } catch (Exception invalid) { throw new IOException("Invalid backup metadata.",invalid); }
            LocalLibraryOrganization.names(row.getJSONArray("tags"),500);
            require(folders.containsAll(TagLibrary.values(row.getJSONArray("folders"))), "Unknown folder in backup.");
            for (String key : Arrays.asList("width","height","mtime","importedAt","modifiedAt"))
                require(row.get(key) instanceof Number && row.getLong(key)>=0, "Invalid media metadata.");
            String mime = MediaFormats.mime(ext);
            JSONObject ref = new JSONObject().put("size",size).put("revision",digest).put("type",mime);
            expect(zip,entryName(row));
            File part = File.createTempFile("restore-", ".part", destination.media);
            try {
                String actual = LocalLibrary.copy(zip,part,size);
                require(size==part.length() && digest.equals(actual) && MediaFormats.matches(part,ext),
                        "Original does not match the backup catalog.");
                destination.finalizeFile(part,new OfflineStore.Ref(id,ref));
            } finally { part.delete(); }
            row.put("offlineFiles",new JSONObject().put("media",ref));
        }
    }

    private static void discard(File file) {
        if (file.isDirectory() && !Files.isSymbolicLink(file.toPath())) {
            File[] files = file.listFiles();
            if (files!=null) for (File child : files) discard(child);
        }
        file.delete();
    }

    static Connection restore(File files, InputStream input) throws Exception {
        return restore(files,input,null,false);
    }

    static final class Review {
        final String fingerprint;
        final int count,links,combinations;
        final boolean labelled;
        Review(JSONObject raw,String fingerprint)throws Exception{
            this.fingerprint=fingerprint;
            boolean withRules=WITH_RULES.equals(raw.getString("format"));
            require(withRules==raw.has("manualCombinations"),"Inconsistent combination format.");
            labelled=withRules||WITH_LABELS.equals(raw.getString("format"));
            require(labelled||SCHEMA.equals(raw.getString("format")),"Unsupported WingShelf backup.");
            require(labelled==raw.has("manualLabels"),"Inconsistent label format.");
            List<People.Rule> rules=new ArrayList<>();
            List<People.Group> groups=labelled?People.portable(raw.getJSONArray("manualLabels"),null,
                    withRules?raw.getJSONArray("manualCombinations"):null,rules):Collections.emptyList();
            combinations=rules.size();
            count=groups.size();
            int total=0;
            for(People.Group g:groups)total+=g.links.size();
            links=total;
        }
    }
    static Review review(InputStream input)throws Exception{
        require(input!=null,"Choose a backup file.");
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(input))){
            JSONObject raw=readJson(zip,"catalog.json",sha);
            return new Review(raw,ImportQueue.digest(sha));
        }
    }
    static Connection restore(File files,InputStream input,Review review,boolean include)throws Exception{
        return restoreRegistered(files,input,review,include,created->{});
    }

    interface Registration { void save(Connection created)throws Exception; }

    // Keep ownership of the fresh directories until both provider close and registration succeed.
    static Connection restoreRegistered(File files,InputStream input,Review review,boolean include,
                                        Registration registration)throws Exception{
        require(input != null, "Choose a backup file.");
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        Connection c = null;
        List<File> owned = new ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(input,65536))) {
            byte[] rawCatalogBytes=read(zip,"catalog.json",OfflineStore.MAX_JSON);
            sha.update(rawCatalogBytes);
            JSONObject raw=parseJson(rawCatalogBytes);
            Review actual=new Review(raw,"");
            if(review==null)require(!actual.labelled&&!include,"Review this backup before restoring.");
            else {
                MessageDigest hash=MessageDigest.getInstance("SHA-256");
                hash.update(rawCatalogBytes);
                require(review.fingerprint.equals(ImportQueue.digest(hash))&&(!include||actual.labelled),
                        "Backup changed. Review it again.");
            }
            c = LocalLibrary.identity(raw.getString("name"));
            JSONObject doc = fields(raw,"description","coverId","groups","folders","merged","savedTags")
                    .put("schema",1).put("deviceId",c.deviceId).put("localLibrary",true)
                    .put("items",portableRows(raw,false)).put("time",System.currentTimeMillis()).put("skipped",0);
            LocalLibrary.description(doc.getString("description"));
            JSONArray deleted = portableRows(readJson(zip,"trash.json",sha),true);
            JSONObject settings = readJson(zip,"organization.json",sha);
            require(doc.getJSONArray("items").length()<=OfflineStore.MAX_ITEMS && deleted.length()<=LocalTrashStore.MAX_HIDDEN,
                    "Too many items in backup.");
            LocalLibraryOrganization.validate(doc);
            for (String dir : Arrays.asList("offline","trash","organization")) {
                File root = new File(new File(files,dir),c.deviceId);
                require(root.mkdirs(),"Could not create independent library storage.");
                owned.add(root);
            }
            OfflineStore active = LocalLibrary.storage(files,c.deviceId);
            LocalTrashStore trash = new LocalTrashStore(new File(files,"trash"),c.deviceId);
            Set<String> ids = new HashSet<>(), folders = OfflineStore.parents(doc).keySet();
            install(zip,doc.getJSONArray("items"),active,ids,folders);
            require(doc.getString("coverId").isEmpty() || ids.contains(doc.getString("coverId")), "Invalid cover image.");
            install(zip,deleted,trash.storage,ids,folders);
            String check = new String(read(zip,"complete.sha256",64),StandardCharsets.US_ASCII);
            require(ImportQueue.digest(sha).equals(check) && zip.getNextEntry()==null, "Incomplete or damaged backup.");
            OrganizationStore org = new OrganizationStore(new File(files,"organization"),c.deviceId);
            org.saveSearches(settings.getJSONArray("searches"));
            org.saveFavorites(settings.getJSONArray("favorites"));
            JSONObject appearances = settings.getJSONObject("decorations");
            require(appearances.length()<=2000, "Too many folder customizations.");
            for (Iterator<String> it=appearances.keys();it.hasNext();) {
                String id = it.next();
                require(folders.contains(id),"Unknown folder in backup.");
                org.saveFolderAppearance(id,appearances.getJSONObject(id));
            }
            if (deleted.length()>0) {
                JSONArray hidden = new JSONArray();
                for (int i=0;i<deleted.length();++i)
                    hidden.put(deleted.getJSONObject(i).put("desktopTrash","local-only").getString("id"));
                trash.storage.commit(LocalTrashStore.emptyOffline(trash.storage,doc.getJSONArray("folders"))
                        .put("items",deleted).put("hidden",hidden).put("localTrash",true));
            }
            active.commit(doc);
            if(actual.labelled)People.restoreNew(active,trash.storage,raw.getJSONArray("manualLabels"),raw.optJSONArray("manualCombinations"),include);
        } catch (Exception failed) {
            for (File root : owned) discard(root);
            throw failed;
        }
        try {
            registration.save(c);
            return c;
        } catch (Exception failed) {
            for (File root : owned) discard(root);
            throw failed;
        }
    }
}
