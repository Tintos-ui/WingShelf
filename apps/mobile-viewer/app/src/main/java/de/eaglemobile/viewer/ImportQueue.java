package de.eaglemobile.viewer;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Private per-pairing copies. A record is visible only after its complete file is durable. */
final class ImportQueue {
    static final String DRAFT="draft", CONFIRMED="confirmed", FAILED="failed", UNCERTAIN="uncertain", IMPORTED="imported";
    static final long MAX_BYTES=256L*1024*1024;
    private static final int BUFFER=64*1024, MAX_RECORD=1024*1024;
    // Serialize the short publication steps across activity recreation, not stream copies.
    private static final Object LOCK=new Object();
    private final File root;
    private final String deviceId, serverId;
    private final Connection owner;
    private String libraryId;
    interface Space { long free(); }
    private final Space space;

    ImportQueue(File base, Connection connection) throws IOException { this(base,connection,null); }
    ImportQueue(File base, Connection connection, Space available) throws IOException {
        this(base,connection,available,true);
    }
    private ImportQueue(File base, Connection connection, Space available, boolean create) throws IOException {
        owner=connection; deviceId=connection.deviceId; serverId=connection.serverId; libraryId=connection.libraryId;
        require(Connection.secret(deviceId) && Connection.secret(serverId)
                && (libraryId.isEmpty() || Connection.secret(libraryId)), "Invalid import destination.");
        root=new File(base,deviceId);
        if(create)Files.createDirectories(root.toPath());
        require(!Files.isSymbolicLink(root.toPath()), "Private storage unavailable.");
        space=available==null ? root::getUsableSpace : available;
    }

    private static void require(boolean valid,String message)throws IOException {
        if(!valid) throw new IOException(message);
    }
    private static String unique() {
        return (UUID.randomUUID().toString()+UUID.randomUUID()).replace("-","");
    }
    private static String title(String value)throws IOException {
        String name=value.trim();
        require(!name.isEmpty() && name.length()<=240 && !name.matches("(?s).*[\\\\/:*?\"<>|\\p{Cc}].*")
                && !name.matches("(?i)(con|prn|aux|nul|com[1-9]|lpt[1-9])([.].*)?")
                && !name.endsWith("."),"Use a title without path characters, up to 240 characters.");
        return name;
    }
    private static String source(String value)throws IOException {
        String url=value==null?"":value.trim();
        if(url.isEmpty())return "";
        try {
            URI uri=URI.create(url);
            if(url.length()<=4096 && ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost()!=null && uri.getRawUserInfo()==null) return url;
        }catch(IllegalArgumentException ignored){}
        throw new IOException("Enter an HTTP or HTTPS source URL, or leave it blank.");
    }
    static List<String> tags(String text)throws IOException {
        Set<String> normalized=new LinkedHashSet<>();
        require(text.length()<=130000,"Too many tags.");
        for(String raw:text.split(",")){
            String tag=raw.trim();
            if(tag.isEmpty())continue;
            require(tag.length()<=256 && !tag.matches("(?s).*\\p{Cc}.*"),"Each tag must fit on one line of up to 256 characters.");
            normalized.add(tag);
        }
        require(normalized.size()<=500,"Choose up to 500 tags.");
        return new ArrayList<>(normalized);
    }
    private static String mimeFor(String ext)throws IOException {
        switch(ext){
            case "jpg":return "image/jpeg";
            case "png":case "gif":case "webp":return "image/"+ext;
            case "mp4":case "webm":return "video/"+ext;
            default:throw new IOException("Unsupported media format.");
        }
    }

    static final class Entry {
        final String id,deviceId,serverId,libraryId,filename,ext,mime,sha256,transferId;
        final String name,folderId,folderName,url,tags,description,state,message,itemId;
        final long size,createdAt,importedAt,revision;
        private Entry(JSONObject data)throws Exception {
            require(data.getInt("schema")==1,"Unknown import record version.");
            id=data.getString("id"); transferId=data.getString("transferId"); deviceId=data.getString("deviceId");
            serverId=data.getString("serverId"); libraryId=data.getString("libraryId");
            filename=data.getString("filename"); ext=data.getString("ext"); mime=mimeFor(ext);
            sha256=data.getString("sha256"); size=data.getLong("size"); createdAt=data.getLong("createdAt");
            importedAt=data.getLong("importedAt"); revision=data.getLong("revision");
            require(Connection.secret(id) && Connection.secret(transferId) && Connection.secret(sha256)
                    && Connection.secret(deviceId) && Connection.secret(serverId)
                    && (libraryId.isEmpty() || Connection.secret(libraryId)) && size>0 && size<=MAX_BYTES
                    && revision>=0,"Invalid import record.");
            name=title(data.getString("name")); folderId=data.getString("folderId"); folderName=data.getString("folderName");
            url=source(data.getString("url")); tags=String.join(", ",ImportQueue.tags(data.getString("tags")));
            description=data.getString("description");
            require(folderId.isEmpty() || OfflineStore.id(folderId),"Choose an existing folder.");
            require(description.length()<=65536 && !description.contains("\0") && folderName.length()<=4096,"Description or folder name is too long.");
            state=data.getString("state"); message=data.getString("message"); itemId=data.getString("itemId");
            require(Arrays.asList(DRAFT,CONFIRMED,FAILED,UNCERTAIN,IMPORTED).contains(state)
                    && (!CONFIRMED.equals(state) || (Connection.secret(libraryId) && OfflineStore.id(folderId)
                        && !folderName.trim().isEmpty() && revision>0))
                    && (IMPORTED.equals(state)?OfflineStore.id(itemId)&&importedAt>0:itemId.isEmpty()&&importedAt==0),
                    "Invalid import state.");
        }
        boolean editable(){return DRAFT.equals(state)||FAILED.equals(state);}
        boolean matches(Entry snapshot){
            return id.equals(snapshot.id) && revision==snapshot.revision && transferId.equals(snapshot.transferId)
                    && state.equals(snapshot.state) && deviceId.equals(snapshot.deviceId)
                    && serverId.equals(snapshot.serverId) && libraryId.equals(snapshot.libraryId)
                    && folderId.equals(snapshot.folderId) && folderName.equals(snapshot.folderName)
                    && sha256.equals(snapshot.sha256) && size==snapshot.size && ext.equals(snapshot.ext)
                    && name.equals(snapshot.name) && url.equals(snapshot.url) && tags.equals(snapshot.tags)
                    && description.equals(snapshot.description);
        }
        JSONObject prepare()throws Exception {
            return new JSONObject().put("id",transferId).put("serverId",serverId).put("libraryId",libraryId)
                    .put("folderId",folderId).put("name",name).put("ext",ext).put("bytes",size)
                    .put("sha256",sha256).put("website",url).put("annotation",description)
                    .put("tags",new JSONArray(ImportQueue.tags(tags))).put("confirmed",true);
        }
    }

    private File record(String id)throws IOException {
        require(Connection.secret(id),"Unknown import.");
        return new File(root,id+".json");
    }
    private File media(String id){return new File(root,id+".bin");}
    // A migrated pairing may acquire its first authenticated identity while
    // this queue is open. An already known identity can never be replaced.
    private String scope()throws IOException {
        synchronized(LOCK){
            String current=owner.libraryId;
            if(libraryId.isEmpty() && Connection.secret(current))libraryId=current;
            require(libraryId.equals(current),"The library has changed.");
            return libraryId;
        }
    }
    private void checkScope(Entry e)throws IOException {
        String active=scope();
        require(deviceId.equals(e.deviceId)&&serverId.equals(e.serverId)
                && (e.libraryId.isEmpty()||e.libraryId.equals(active)),"The library has changed.");
    }
    void requirePairing(Connection connection)throws IOException {
        require(owner.samePairing(connection) && !owner.disconnected && !connection.disconnected
                && Connection.secret(connection.token) && Connection.secret(connection.libraryId)
                && scope().equals(connection.libraryId),"Reconnect the reviewed library before transferring.");
    }
    File file(Entry e)throws IOException {
        checkScope(e);
        File f=media(e.id);
        require(Files.isRegularFile(f.toPath(),LinkOption.NOFOLLOW_LINKS)&&f.length()==e.size,
                "The private copy is missing or incomplete.");
        return f;
    }
    private JSONObject read(String id)throws Exception {
        File f=record(id);
        require(Files.isRegularFile(f.toPath(),LinkOption.NOFOLLOW_LINKS)&&f.length()<=MAX_RECORD,
                "Import record unavailable.");
        return new JSONObject(new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8));
    }
    private Entry checked(String id,JSONObject data)throws Exception {
        Entry e=new Entry(data);
        require(id.equals(e.id),"Invalid import record.");
        checkScope(e);
        return e;
    }
    Entry get(String id)throws Exception {
        synchronized(LOCK){return checked(id,read(id));}
    }
    private File[] records()throws IOException {
        File[] files=root.listFiles((dir,n)->n.endsWith(".json"));
        require(files!=null,"Import storage unavailable.");
        return files;
    }
    private Entry row(File file)throws Exception {
        String name=file.getName();
        return get(name.substring(0,name.length()-5));
    }
    private static final int HISTORY_LIMIT=20;
    private static final class Receipt {
        final String id,name,ext;
        final long importedAt;
        Receipt(Entry item){
            id=item.id;name=item.name;ext=item.ext;importedAt=item.importedAt;
        }
    }

    // Reading Insights must not create a queue, retain draft details, or inspect media.
    // Count all verified receipts, retaining only the newest small preview.
    static JSONObject history(File base,Connection connection)throws Exception {
        ImportQueue queue=new ImportQueue(base,connection,null,false);
        synchronized(LOCK){
            String scope=queue.scope();
            require(Connection.secret(scope),"Library identity unavailable.");
            Comparator<Receipt> order=Comparator.comparingLong((Receipt r)->r.importedAt).thenComparing(r->r.id);
            PriorityQueue<Receipt> recent=new PriorityQueue<>(HISTORY_LIMIT,order);
            int total=0;
            if(!Files.notExists(queue.root.toPath(),LinkOption.NOFOLLOW_LINKS)){
                try(DirectoryStream<Path> records=Files.newDirectoryStream(queue.root.toPath(),"*.json")){
                    for(Path file:records){
                        Entry item=queue.row(file.toFile());
                        if(!IMPORTED.equals(item.state))continue;
                        require(scope.equals(item.libraryId),"Import belongs to a different library.");
                        total++;
                        recent.add(new Receipt(item));
                        if(recent.size()>HISTORY_LIMIT)recent.remove();
                    }
                }
            }
            queue.scope();
            List<Receipt> sorted=new ArrayList<>(recent);
            sorted.sort(order.reversed());
            JSONArray rows=new JSONArray();
            for(Receipt row:sorted)rows.put(new JSONObject().put("name",row.name)
                    .put("importedAt",row.importedAt).put("ext",row.ext));
            return new JSONObject().put("history",rows).put("totalImports",total);
        }
    }

    static final class Counts {
        final int confirmed,attention;
        Counts(int confirmed,int attention){this.confirmed=confirmed;this.attention=attention;}
    }
    // I/O thread only. No media reads or retained history objects for the toolbar badge.
    Counts counts()throws Exception {
        synchronized(LOCK){
            int confirmed=0,attention=0;
            for(File file:records()){
                String state=row(file).state;
                if(CONFIRMED.equals(state))confirmed++;
                if(FAILED.equals(state)||UNCERTAIN.equals(state))attention++;
            }
            return new Counts(confirmed,attention);
        }
    }
    List<Entry> list()throws Exception { return entries(false); }
    List<Entry> confirmed()throws Exception { return entries(true); }
    private List<Entry> entries(boolean onlyConfirmed)throws Exception {
        synchronized(LOCK){
            List<Entry> entries=new ArrayList<>();
            for(File file:records()){
                Entry item=row(file);
                if(!onlyConfirmed||CONFIRMED.equals(item.state))entries.add(item);
            }
            Comparator<Entry> order=Comparator.comparingLong((Entry e)->e.createdAt).thenComparing(e->e.id);
            entries.sort(onlyConfirmed?order:order.reversed());
            return entries;
        }
    }

    private Entry commit(JSONObject data)throws Exception {
        Entry e=new Entry(data);
        checkScope(e);
        byte[] raw=data.toString().getBytes(StandardCharsets.UTF_8);
        require(raw.length<=MAX_RECORD,"Import metadata is too large.");
        File temporary=File.createTempFile("record-",".part",root);
        try{
            try(FileOutputStream out=new FileOutputStream(temporary)){out.write(raw);out.getFD().sync();}
            Files.move(temporary.toPath(),record(e.id).toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            return e;
        }finally{temporary.delete();}
    }

    Entry edit(String id,String name,String folderId,String folderName,String url,String tags,String description)throws Exception {
        return save(get(id),name,folderId,folderName,url,tags,description,false);
    }

    // Persist the reviewed details and consent in a single atomic record. An
    // interrupted save cannot approve an older draft or a different folder.
    Entry save(Entry review,String name,String folderId,String folderName,String url,String tags,
               String description,boolean confirm)throws Exception {
        synchronized(LOCK){
            JSONObject data=read(review.id);
            Entry old=checked(review.id,data);
            require(old.matches(review) && old.editable(),"Draft changed. Reopen the import queue.");
            if(confirm){
                requirePairing(owner);
                require(OfflineStore.id(folderId)&&!folderName.trim().isEmpty(),"Choose a destination folder.");
            }
            return commit(data.put("name",title(name)).put("folderId",folderId).put("folderName",folderName)
                    .put("url",source(url)).put("tags",String.join(", ",tags(tags))).put("description",description)
                    .put("libraryId",scope()).put("transferId",unique()).put("revision",old.revision+1)
                    .put("state",confirm?CONFIRMED:DRAFT).put("message",""));
        }
    }

    Entry undoConfirmation(Entry review)throws Exception {
        synchronized(LOCK){
            JSONObject data=read(review.id);
            Entry current=checked(review.id,data);
            require(current.matches(review)&&CONFIRMED.equals(current.state),"Import changed. Check its status.");
            return commit(data.put("state",DRAFT).put("transferId",unique()).put("revision",current.revision+1));
        }
    }

    void remove(String id)throws Exception {
        synchronized(LOCK){
            require(get(id).editable(),"Only unsent drafts can be removed.");
            Files.delete(record(id).toPath());
            Files.deleteIfExists(media(id).toPath());
        }
    }

    // Compare and commit under one lock. A stale dialog cannot send changed data.
    Entry change(Entry previous,String state,String message,String itemId)throws Exception {
        synchronized(LOCK){
            checkScope(previous);
            JSONObject data=read(previous.id);
            Entry current=checked(previous.id,data);
            require(current.matches(previous) && !IMPORTED.equals(current.state),"Import changed. Review it again.");
            require(FAILED.equals(state) || UNCERTAIN.equals(state) && !UNCERTAIN.equals(current.state)
                    || IMPORTED.equals(state) && UNCERTAIN.equals(current.state),"Invalid import transition.");
            if(FAILED.equals(state))data.put("transferId",unique());
            return commit(data.put("state",state).put("message",message).put("itemId",itemId)
                    .put("importedAt",IMPORTED.equals(state)?System.currentTimeMillis():0)
                    .put("revision",previous.revision+1));
        }
    }

    private static String digest(MessageDigest digest){
        StringBuilder text=new StringBuilder(64);
        for(byte b:digest.digest()) text.append(Integer.toHexString((b&255)|256).substring(1));
        return text.toString();
    }
    static String digest(File file,SyncClient.Cancel cancel)throws Exception {
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        byte[] buffer=new byte[BUFFER];
        try(InputStream in=new FileInputStream(file)){
            for(int n;(n=in.read(buffer))!=-1;){cancel.check();sha.update(buffer,0,n);}
        }
        return digest(sha);
    }

    private void rejectDownloaded(OfflineStore offline,long bytes,String hash,SyncClient.Cancel cancel)throws Exception {
        if(offline==null)return;
        require(offline.deviceId.equals(deviceId),"Downloaded media belong to a different library.");
        OfflineStore.Snapshot snapshot=offline.current;
        if(snapshot==null)return;
        for(String id:snapshot.index.keySet()){
            cancel.check();
            OfflineStore.Ref ref=snapshot.ref(id,"media");
            if(ref!=null && ref.size==bytes && offline.complete(ref))
                require(!digest(offline.target(ref),cancel).equals(hash),"Exact duplicate already downloaded in this library.");
        }
    }

    private static boolean bytes(byte[] bytes,int from,String signature){
        byte[] expected=signature.getBytes(StandardCharsets.ISO_8859_1);
        if(from<0 || from+expected.length>bytes.length)return false;
        for(int i=0;i<expected.length;i++) if(bytes[from+i]!=expected[i])return false;
        return true;
    }
    // A provider's filename and declared MIME type alone are not evidence of media.
    private static String format(File f,String declared)throws Exception {
        long size=f.length();
        byte[] head=new byte[(int)Math.min(4096,size)],tail=new byte[(int)Math.min(12,size)];
        try(RandomAccessFile r=new RandomAccessFile(f,"r")){
            r.readFully(head);r.seek(size-tail.length);r.readFully(tail);
        }
        ByteBuffer big=ByteBuffer.wrap(head), little=ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
        String ext;
        if(size>=32 && bytes(head,0,"\377\330\377") && bytes(tail,10,"\377\331"))ext="jpg";
        else if(size>=57 && big.getInt(8)==13 && big.getInt(16)>0 && big.getInt(20)>0
                && bytes(head,0,"\211PNG\r\n\032\n") && bytes(head,12,"IHDR") && bytes(tail,4,"IEND"))ext="png";
        else if(size>=16 && little.getShort(6)!=0 && little.getShort(8)!=0
                && (bytes(head,0,"GIF87a")||bytes(head,0,"GIF89a")) && bytes(tail,11,";"))ext="gif";
        else if(size>=24 && little.getInt(4)==size-8 && bytes(head,0,"RIFF") && bytes(head,8,"WEBP")
                && (bytes(head,12,"VP8 ")||bytes(head,12,"VP8L")||bytes(head,12,"VP8X")))ext="webp";
        else if(size>=16 && big.getInt(0)>=16 && big.getInt(0)<size
                && bytes(head,4,"ftyp") && new String(head,8,4,StandardCharsets.ISO_8859_1)
                .matches("isom|iso[2-9]|mp4[12]|avc1|M4V |MSNV|dash"))ext="mp4";
        else if(size>=16 && bytes(head,0,"\032\105\337\243")
                && new String(head,StandardCharsets.ISO_8859_1).contains("webm"))ext="webm";
        else throw new IOException("Unsupported or incomplete media. Choose JPEG, PNG, GIF, WebP, MP4 or WebM.");
        String mime=declared==null?"":declared.split(";",2)[0].trim().toLowerCase(Locale.ROOT);
        String actual=mimeFor(ext);
        require(mime.isEmpty()||mime.equals("*/*")||mime.equals("application/octet-stream")||mime.equals(actual)
                ||mime.equals(actual.substring(0,actual.indexOf('/'))+"/*")||ext.equals("jpg")&&mime.equals("image/jpg"),
                "Media content does not match the declared format.");
        return ext;
    }

    Entry stage(InputStream in,String filename,String mime,long knownSize,String url,OfflineStore offline,
                SyncClient.Cancel cancel,ImportClient.Progress progress)throws Exception {
        require(in!=null,"Could not open the selected media.");
        require(knownSize>=-1 && knownSize!=0 && knownSize<=MAX_BYTES,"Select a nonempty file up to 256 MiB.");
        String website=source(url);
        cancel.check();
        require(space.free()-OfflineStore.RESERVE>=Math.max(1,knownSize),"Not enough free storage.");
        String id=unique();
        File part=File.createTempFile("stage-",".part",root),target=media(id);
        try {
            MessageDigest sha=MessageDigest.getInstance("SHA-256");
            long count=0;
            byte[] buffer=new byte[BUFFER];
            try(FileOutputStream out=new FileOutputStream(part)){
                while(true){
                    cancel.check();
                    int n=in.read(buffer);
                    if(n<0)break;
                    require(n>0 && count+n<=MAX_BYTES,"Invalid stream or media larger than 256 MiB.");
                    require(space.free()-OfflineStore.RESERVE>=n,"Not enough free storage.");
                    out.write(buffer,0,n);sha.update(buffer,0,n);count+=n;
                    if(progress!=null)progress.update(count,knownSize);
                }
                out.getFD().sync();
            }
            cancel.check();
            require(count>0 && (knownSize<0 || count==knownSize),"The selected file is empty or incomplete.");
            String hash=digest(sha),ext=format(part,mime);
            String leaf=filename==null?"":filename.replace('\\','/');
            leaf=leaf.substring(leaf.lastIndexOf('/')+1).replaceAll("[\\p{Cc}:*?\"<>|]"," ").trim();
            if(leaf.isEmpty())leaf="Shared media."+ext;
            String name=leaf.lastIndexOf('.')>0?leaf.substring(0,leaf.lastIndexOf('.')):leaf;
            if(name.length()>240||name.trim().isEmpty()||name.trim().endsWith("."))name="Shared media";
            if(leaf.length()>512)leaf=name+"."+ext;
            rejectDownloaded(offline,count,hash,cancel);
            JSONObject data=new JSONObject().put("schema",1).put("id",id).put("transferId",id).put("revision",0)
                    .put("deviceId",deviceId).put("serverId",serverId).put("libraryId",scope())
                    .put("filename",leaf).put("ext",ext).put("size",count).put("sha256",hash)
                    .put("createdAt",System.currentTimeMillis()).put("importedAt",0).put("name",title(name))
                    .put("folderId","").put("folderName","").put("url",website).put("tags","").put("description","")
                    .put("state",DRAFT).put("message","").put("itemId","");
            synchronized(LOCK){
                for(Entry entry:list())require(!entry.sha256.equals(hash),"Exact duplicate in this library's import queue or history.");
                cancel.check();
                require(!target.exists() && !record(id).exists(),"Private copy already exists.");
                Files.move(part.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE);
                try{return commit(data);}catch(Exception failed){target.delete();throw failed;}
            }
        }finally{part.delete();}
    }
}
