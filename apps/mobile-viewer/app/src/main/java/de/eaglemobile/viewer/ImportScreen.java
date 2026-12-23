package de.eaglemobile.viewer;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

import static de.eaglemobile.viewer.MainActivity.*;

/** One UI session, permanently tied to the pairing which opened it. */
final class ImportScreen {
    static final int FILES=3911, PHOTOS=3912;
    private static final int MAX_SELECTION=40, PAGE=12;
    private static final int SUCCESS=0xff83dbb3, WARNING=0xffffc66d;
    private enum Decision { SAVE, CONFIRM_FOR_SYNC, SEND_NOW }
    private final MainActivity a;
    private final Connection owner;
    private final OfflineStore offline;
    private final ExecutorService io;
    private final boolean fromViewer;
    private ImportQueue queue;
    private SyncClient.Cancel task;
    private boolean reviewing;
    private int visible=PAGE;
    private Runnable backAction;
    private long lastPaint;
    private ProgressBar bar;
    private TextView progress;
    private List<ImportQueue.Entry> entries=Collections.emptyList();

    ImportScreen(MainActivity activity,Connection bound,OfflineStore store,ExecutorService executor,boolean viewer){
        a=activity;owner=bound;offline=store;io=executor;fromViewer=viewer;
    }
    boolean busy(){return task!=null;}
    boolean canReceive(){return !busy()&&!reviewing;}
    void cancel(){if(task!=null)task.cancel();}
    void back(){
        if(busy()){cancel();return;}
        if(reviewing&&backAction!=null){backAction.run();return;}
        a.leaveImports(fromViewer);
    }
    private void note(String text){Toast.makeText(a,text,Toast.LENGTH_LONG).show();}
    private LinearLayout header(String text){
        LinearLayout p=a.page("imports");
        a.add(p,a.title(text,28),12);
        a.add(p,a.label(owner.displayName(),16,BLUE),5);
        return p;
    }
    private void button(LinearLayout p,String text,boolean primary,Runnable action){
        a.add(p,a.button(text,primary,action),9);
    }
    private void pick(boolean photos){
        Intent i;
        if(photos&&Build.VERSION.SDK_INT>=33){
            i=new Intent(MediaStore.ACTION_PICK_IMAGES);
            i.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX,Math.min(MAX_SELECTION,MediaStore.getPickImagesMaxLimit()));
        }else{
            i=new Intent(photos?Intent.ACTION_GET_CONTENT:Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"image/*","video/*"});
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        }
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        a.launchPicker(i,photos?PHOTOS:FILES);
    }
    private interface Work {String run(SyncClient.Cancel cancel)throws Exception;}
    private void run(String title,Work work){
        if(busy())return;
        SyncClient.Cancel token=new SyncClient.Cancel();task=token;
        LinearLayout p=header(title);
        bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        progress=a.label("Preparing…",14,MUTED);
        a.add(p,bar,18);a.add(p,progress,8);
        button(p,"Cancel",false,()->{cancel();progress.setText("Cancelling…");});
        lastPaint=0;
        io.execute(()->{
            String result;
            List<ImportQueue.Entry> rows=null;
            try{
                if(queue==null)queue=new ImportQueue(new File(a.getFilesDir(),"imports"),owner);
                token.check();
                result=work.run(token);
            }catch(Exception e){result=token.isCancelled()?"Cancelled. Check the queue before retrying.":reason(e);}
            try{if(queue!=null)rows=queue.list();}
            catch(Exception e){result="Could not read the import queue. Existing files are retained.";}
            final List<ImportQueue.Entry> fresh=rows;
            final String message=result;
            a.runOnUiThread(()->{
                if(!a.importVisible(this)||task!=token)return;
                task=null;bar=null;progress=null;
                if(fresh!=null){entries=fresh;a.refreshImportCounts();}
                render(message,fresh!=null);
            });
        });
    }
    private static String reason(Exception e){
        if(e instanceof IOException&&e.getMessage()!=null&&!e.getMessage().contains("/")&&e.getMessage().length()<200)
            return e.getMessage();
        return "Could not read or process this item. Check the file and try again.";
    }
    private void paint(SyncClient.Cancel token,String label,long done,long total){
        long now=SystemClock.elapsedRealtime();
        if(now-lastPaint<150&&done!=total)return;
        lastPaint=now;
        a.runOnUiThread(()->{
            if(!a.importVisible(this)||task!=token||token.isCancelled())return;
            bar.setIndeterminate(total<=0);
            if(total>0)bar.setProgress((int)Math.min(100,100d*done/total));
            progress.setText(label+"  ·  "+OfflineStore.human(done)+(total>0?" / "+OfflineStore.human(total):""));
        });
    }
    private void addUri(Set<Uri> uris,Object value)throws IOException{
        if(!(value instanceof Uri))throw new IOException("Select media from a content provider.");
        Uri u=(Uri)value;
        String authority=u.getAuthority();
        if(!"content".equals(u.getScheme())||authority==null||authority.isEmpty()||authority.contains("@")
                ||authority.equals(a.getPackageName()+".update")||u.toString().length()>8192)
            throw new IOException("Only shared media files are supported.");
        uris.add(u);
        if(uris.size()>MAX_SELECTION)throw new IOException("Choose up to "+MAX_SELECTION+" items at once.");
    }
    @SuppressWarnings("deprecation")
    void receive(Intent data,boolean share){
        Set<Uri> uris=new LinkedHashSet<>();
        String url="";
        try{
            if(share){
                Object stream=data.getExtras()==null?null:data.getExtras().get(Intent.EXTRA_STREAM);
                if(stream instanceof List)for(Object item:(List<?>)stream)addUri(uris,item);
                else if(stream!=null)addUri(uris,stream);
                CharSequence text=data.getCharSequenceExtra(Intent.EXTRA_TEXT);
                if(text!=null&&text.length()<=8192){
                    Matcher m=Pattern.compile("https?://[^\\s<>]+",Pattern.CASE_INSENSITIVE).matcher(text);
                    if(m.find()&&m.group().length()<=4096)url=m.group();
                }
            }else if(data.getData()!=null)addUri(uris,data.getData());
            ClipData clip=data.getClipData();
            if(clip!=null)for(int i=0;i<clip.getItemCount();i++){
                Uri u=clip.getItemAt(i).getUri();
                if(u!=null)addUri(uris,u);
            }
            if(uris.isEmpty())throw new IOException("Select an image, GIF or video.");
        }catch(Exception invalid){
            run("Import",token->reason(invalid));return;
        }
        final String source=url;
        run("Saving local copies",token->{
            int ok=0,index=0;String error="";
            for(Uri uri:uris){
                token.check();
                String label="File "+(++index)+" of "+uris.size();
                try{copy(uri,source,token,label);ok++;}
                catch(SecurityException denied){error="Access expired. Select the file again.";}
                catch(Exception e){token.check();error=reason(e);}
            }
            return ok+" of "+uris.size()+" saved locally."+(error.isEmpty()?"":" "+error);
        });
    }
    private void copy(Uri uri,String source,SyncClient.Cancel token,String label)throws Exception{
        ContentResolver resolver=a.getContentResolver();
        ProviderInfo provider=a.getPackageManager().resolveContentProvider(uri.getAuthority(),0);
        if(provider!=null&&provider.applicationInfo.uid==a.getApplicationInfo().uid)
            throw new IOException("Select media outside WingShelf.");
        String filename="";long size=-1;
        try(Cursor cur=resolver.query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
            if(cur!=null&&cur.moveToFirst()){
                int n=cur.getColumnIndex(OpenableColumns.DISPLAY_NAME),s=cur.getColumnIndex(OpenableColumns.SIZE);
                if(n>=0&&!cur.isNull(n))filename=cur.getString(n);
                if(s>=0&&!cur.isNull(s))size=cur.getLong(s);
            }
        }
        String mime=resolver.getType(uri);
        if(filename.isEmpty()){
            String ext=android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
            filename="Shared media"+(ext==null?"":"."+ext);
        }
        token.check();
        try(InputStream in=resolver.openInputStream(uri)){
            if(in==null)throw new IOException("Media provider unavailable.");
            queue.stage(in,filename,mime,size,source,offline,token,(d,t)->paint(token,label,d,t));
        }
    }
    void show(){run("Import",token->"");}
    private void render(String message,boolean ready){
        reviewing=false;backAction=null;
        LinearLayout p=header("Import");
        if(!message.isEmpty())a.add(p,a.label(message,14,TEXT),12);
        if(!ready){
            button(p,"Retry",true,this::show);
            button(p,"Back",false,this::back);return;
        }
        a.add(p,a.label("Save private copies here. Nothing is sent until you review and confirm.",14,MUTED),9);
        button(p,"Choose photos and videos",true,()->pick(true));
        button(p,"Choose files",false,()->pick(false));
        int pending=0;
        for(ImportQueue.Entry e:entries)if(!ImportQueue.IMPORTED.equals(e.state))pending++;
        a.add(p,a.title("Queue  ·  "+pending,19),20);
        if(entries.isEmpty())a.add(p,a.label("No items yet. You can also share media to WingShelf from another app.",15,MUTED),10);
        List<ImportQueue.Entry> sorted=new ArrayList<>(entries);
        sorted.sort(Comparator.comparing((ImportQueue.Entry e)->ImportQueue.IMPORTED.equals(e.state))
                .thenComparing(Comparator.comparingLong((ImportQueue.Entry e)->e.createdAt).reversed()));
        int count=0;
        boolean history=false;
        for(ImportQueue.Entry e:sorted){
            if(count++>=visible)break;
            if(ImportQueue.IMPORTED.equals(e.state)&&!history){a.add(p,a.title("History",19),18);history=true;}
            LinearLayout card=a.homeCard();
            summary(card,e);
            String folder=e.folderId.isEmpty()?"Destination not selected":owner.displayName()+"  /  "+e.folderName;
            a.add(card,a.label(folder,14,MUTED),8);
            boolean unknown=ImportQueue.UNCERTAIN.equals(e.state),failed=ImportQueue.FAILED.equals(e.state);
            boolean confirmed=ImportQueue.CONFIRMED.equals(e.state);
            a.add(card,a.label(history?"Imported":unknown?"Needs verification":failed?"Transfer failed":
                    confirmed?"Confirmed for sync":"Saved locally",14,
                    history?SUCCESS:unknown||failed?WARNING:BLUE),6);
            if(!e.message.isEmpty())a.add(card,a.label(e.message,13,MUTED),6);
            if(e.editable())button(card,"Review",false,()->review(e));
            else if(unknown)button(card,"Check status",false,()->reconcile(e));
            else if(confirmed)button(card,"Undo confirmation",false,()->run("Undo confirmation",token->{
                queue.undoConfirmation(e);return "Saved as a draft.";
            }));
            a.add(p,card,10);
        }
        if(entries.size()>visible)button(p,"Show more",false,()->{visible+=PAGE;render("",true);});
        a.add(p,a.label("JPEG, PNG, GIF, WebP, MP4 and WebM · Up to 256 MB each. Duplicate checks cover this queue and known downloads.",12,MUTED),16);
        button(p,"Back",false,this::back);
    }
    private void summary(LinearLayout card,ImportQueue.Entry e){
        LinearLayout row=new LinearLayout(a);row.setGravity(Gravity.CENTER_VERTICAL);
        TextView format=a.label(e.ext.toUpperCase(Locale.ROOT),13,BLUE);
        format.setGravity(Gravity.CENTER);format.setBackground(a.rounded(BG,10));
        format.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        row.addView(format,new LinearLayout.LayoutParams(a.dp(62),a.dp(56)));
        LinearLayout info=new LinearLayout(a);info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(a.dp(12),0,0,0);
        a.add(info,a.title(e.filename,15),0);
        a.add(info,a.label(OfflineStore.human(e.size),13,MUTED),2);
        row.addView(info,new LinearLayout.LayoutParams(0,-2,1));
        a.add(card,row,0);
        if(!e.url.isEmpty()){TextView url=a.label(e.url,13,MUTED);url.setMaxLines(2);a.add(card,url,8);}
    }

    private void reconcile(ImportQueue.Entry item){
        if(!a.importLive(owner)||!a.supportsImport(owner)){note("Reconnect the original import service to check its receipt.");return;}
        run("Checking status",token->transferResult(ImportClient.reconcile(owner,queue,item,token)));
    }
    private String transferResult(ImportQueue.Entry result){
        if(ImportQueue.IMPORTED.equals(result.state))a.runOnUiThread(()->a.importVerified(owner));
        return result.message;
    }
    private EditText input(LinearLayout p,String label,String hint,String value,int max){
        TextView caption=a.label(label,14,MUTED);
        a.add(p,caption,14);
        EditText field=a.edit(hint,value);
        field.setId(View.generateViewId());
        caption.setLabelFor(field.getId());
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        a.add(p,field,5);
        return field;
    }
    private void review(ImportQueue.Entry item){
        reviewing=true;
        new Review(item).open();
    }
    private final class Review {
        final ImportQueue.Entry item;
        boolean chosen;
        String folderId,folderName;
        Button choose,inspect;
        TextView target;
        EditText name,url,tags,description;
        Review(ImportQueue.Entry row){
            item=row;folderId=item.folderId;folderName=item.folderName;
            chosen=!folderId.isEmpty()&&!item.libraryId.isEmpty()&&item.libraryId.equals(owner.libraryId);
        }
        void open(){
            LinearLayout p=header("Review import");
            LinearLayout card=a.homeCard();summary(card,item);
            inspect=a.button("Inspect metadata",false,this::inspectFile);
            a.add(card,inspect,8);a.add(p,card,12);
            target=a.label("",15,TEXT);a.add(p,target,16);
            button(p,"Choose library",false,this::library);
            choose=a.button("Choose folder",false,this::folders);a.add(p,choose,8);
            destination();
            name=input(p,"Title","Media title",item.name,240);
            url=input(p,"Source URL","https://",item.url,4096);
            url.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
            tags=input(p,"Tags","Separate tags with commas",item.tags,65536);
            description=input(p,"Description","Add a description",item.description,65536);
            description.setSingleLine(false);description.setMinLines(2);description.setMaxLines(6);
            a.add(p,a.label(a.importLive(owner)&&!a.supportsImport(owner)?
                    "This desktop has no authorized import destination. You can save the draft.":
                    "Confirm for your next manual sync, send now or save a draft.",13,MUTED),12);
            button(p,"Confirm for sync",true,()->confirm(Decision.CONFIRM_FOR_SYNC));
            button(p,"Send to Eagle",false,()->confirm(Decision.SEND_NOW));
            button(p,"Save changes",false,()->save(Decision.SAVE));
            button(p,"Remove draft",false,this::removeDraft);
            backAction=()->{
                if(!changed())render("",true);
                else new AlertDialog.Builder(a).setTitle("Keep your changes?")
                        .setNegativeButton("Discard",(d,w)->render("",true))
                        .setNeutralButton("Keep editing",null)
                        .setPositiveButton("Save changes",(d,w)->save(Decision.SAVE)).show();
            };
            button(p,"Back",false,ImportScreen.this::back);
        }
        private void inspectFile(){
            if(busy())return;
            SyncClient.Cancel cancel=new SyncClient.Cancel();task=cancel;
            inspect.setEnabled(false);inspect.setText("Reading metadata…");
            io.execute(()->{
                JSONObject result=null;
                try{
                    if(!cancel.isCancelled()&&queue.get(item.id).matches(item))
                        result=EmbeddedMetadata.inspect(queue.file(item),item.filename);
                }catch(Exception unavailable){/* The staged file may have been removed. */}
                final JSONObject report=result;
                a.runOnUiThread(()->{
                    if(task!=cancel||!a.importVisible(ImportScreen.this))return;
                    task=null;inspect.setEnabled(true);inspect.setText("Inspect metadata");
                    if(!cancel.isCancelled())showMetadata(report);
                });
            });
        }
        private String fileValue(JSONObject values,String key){
            if(values.isNull(key))return "";
            if("tags".equals(key)){
                JSONArray list=values.optJSONArray(key);
                List<String> tags=new ArrayList<>();
                if(list!=null)for(int i=0;i<list.length();i++)tags.add(list.optString(i));
                return String.join(", ",tags);
            }
            if("bytes".equals(key))return OfflineStore.human(values.optLong(key));
            if("duration".equals(key))return values.optString(key)+" s";
            if("width".equals(key)||"height".equals(key))return values.optString(key)+" px";
            return values.optString(key).trim();
        }
        // Never silently truncate a value, split a keyword or select an unsafe URL.
        // The normal queue validation still runs on explicit save or confirmation.
        private boolean canUse(String key,String value){
            if(value.length()>65536||value.contains("\0"))return false;
            if("annotation".equals(key))return true;
            if("name".equals(key))return value.length()<=240&&!value.endsWith(".")
                    &&!value.matches("(?i)(con|prn|aux|nul|com[1-9]|lpt[1-9])([.].*)?")
                    &&!value.matches("(?s).*[\\\\/:*?\"<>|\\p{Cc}].*");
            if("url".equals(key)&&value.length()<=4096){
                try{
                    java.net.URI u=java.net.URI.create(value);
                    return u.getHost()!=null&&u.getRawUserInfo()==null
                            &&("https".equalsIgnoreCase(u.getScheme())||"http".equalsIgnoreCase(u.getScheme()));
                }catch(IllegalArgumentException invalid){return false;}
            }
            return false;
        }
        private String mergeTags(JSONArray fileTags,String draft){
            if(fileTags==null)return null;
            try{
                Set<String> seen=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
                seen.addAll(ImportQueue.tags(draft));
                List<String> added=new ArrayList<>();
                for(int i=0;i<fileTags.length();i++){
                    String tag=fileTags.optString(i).trim();
                    if(tag.isEmpty()||tag.contains(","))return null;
                    if(seen.add(tag))added.add(tag);
                }
                if(added.isEmpty())return draft;
                String merged=(draft.trim().isEmpty()?"":draft+", ")+String.join(", ",added);
                if(merged.length()>65536)return null;
                ImportQueue.tags(merged);
                return merged;
            }catch(IOException invalid){return null;}
        }
        private void showMetadata(JSONObject report){
            ScrollView scroll=new ScrollView(a);
            LinearLayout panel=new LinearLayout(a);panel.setOrientation(LinearLayout.VERTICAL);
            panel.setPadding(a.dp(24),a.dp(8),a.dp(24),a.dp(16));scroll.addView(panel);
            String status=report==null?"unavailable":report.optString("status");
            JSONObject values=report==null?null:report.optJSONObject("values");
            JSONObject sources=report==null?null:report.optJSONObject("sources");
            if(!"ok".equals(status)){
                String message="partial".equals(status)?"Some file metadata could not be read.":
                        "unsupported".equals(status)?"This file format is not supported.":
                        "malformed".equals(status)?"This file has malformed metadata.":"File metadata unavailable.";
                a.add(panel,a.label(message,14,WARNING),4);
            }
            if(values==null)values=new JSONObject();
            if(sources==null)sources=new JSONObject();
            // Explicit field allowlist. Location and unrecognized fields never enter the UI.
            String[] keys={"name","tags","annotation","url","creator","created","format","width","height","duration","bytes"};
            String[] labels={"Title","Tags","Description","Source URL","Creator","Created","Format","Width","Height","Duration","Size"};
            EditText[] targets={name,tags,description,url};
            Map<CheckBox,Runnable> choices=new LinkedHashMap<>();
            List<String> missing=new ArrayList<>();
            if(values.length()>0)a.add(panel,a.label("Only selected fields replace draft values. The file stays unchanged.",14,MUTED),4);
            for(int i=0;i<keys.length;i++){
                String key=keys[i],label=labels[i],value=fileValue(values,key);
                if(value.isEmpty()){missing.add(label);continue;}
                a.add(panel,a.label(label+" · "+sources.optString(key,"File"),13,BLUE),14);
                a.add(panel,a.label(value,16,TEXT),3);
                if(i>=targets.length)continue;
                EditText field=targets[i];
                String current=text(field);
                String proposed="tags".equals(key)?mergeTags(values.optJSONArray(key),current):
                        canUse(key,value)?value:null;
                if(current.equals(proposed)){a.add(panel,a.label("Already in draft",13,MUTED),4);continue;}
                a.add(panel,a.label(current.isEmpty()?"Draft is empty":"Draft · "+current,13,MUTED),4);
                if(proposed==null){
                    a.add(panel,a.label("Cannot be copied as entered.",13,WARNING),4);
                    continue;
                }
                if(!proposed.equals(value))a.add(panel,a.label("After · "+proposed,13,TEXT),4);
                CheckBox choice=new CheckBox(a);
                choice.setText("Use "+("url".equals(key)?"source URL":label.toLowerCase(Locale.ROOT)));
                choice.setMinHeight(a.dp(48));choice.setTextColor(TEXT);a.add(panel,choice,0);
                choices.put(choice,()->field.setText(proposed));
            }
            if(values.length()>0&&!missing.isEmpty())
                a.add(panel,a.label("Not present · "+String.join(", ",missing),13,MUTED),16);
            AlertDialog dialog=new AlertDialog.Builder(a).setTitle("File metadata").setView(scroll)
                    .setNegativeButton("Cancel",null).setPositiveButton("Apply to draft",(d,w)->{
                        if(!a.importVisible(ImportScreen.this)||!reviewing||busy())return;
                        for(Map.Entry<CheckBox,Runnable> entry:choices.entrySet())
                            if(entry.getKey().isChecked())entry.getValue().run();
                    }).show();
            Button apply=dialog.getButton(AlertDialog.BUTTON_POSITIVE);apply.setEnabled(false);
            for(CheckBox option:choices.keySet())option.setOnCheckedChangeListener((v,checked)->{
                boolean selected=false;
                for(CheckBox choice:choices.keySet())if(choice.isChecked()){selected=true;break;}
                apply.setEnabled(selected);
            });
        }
        private void removeDraft(){
            if(busy())return;
            new AlertDialog.Builder(a).setTitle("Remove draft?")
                    .setMessage("Remove only this private copy and its draft. Your original stays where it is.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Remove",(d,w)->
                        run("Removing draft",token->{queue.remove(item.id);return "Draft removed.";})).show();
        }
        private void destination(){
            target.setText(!chosen?(folderId.isEmpty()?"Choose a destination":"Confirm library for "+folderName):owner.displayName()+"  /  "+
                    (folderId.isEmpty()?"No folder selected":folderName));
            choose.setEnabled(chosen);
            choose.setAlpha(chosen?1f:0.5f);
        }
        private void library(){
            if(busy())return;
            new AlertDialog.Builder(a).setTitle(owner.displayName())
                .setMessage("Use this pairing for the import?\n"+owner.base+
                        "\n\nEach library has a private queue. To collect for another library, switch first and select the original there.")
                .setNegativeButton("Cancel",null)
                .setPositiveButton("Use this library",(d,w)->{chosen=true;destination();}).show();
        }
        private void folders(){
            if(busy()||!chosen)return;
            SyncClient.Cancel cancel=new SyncClient.Cancel();task=cancel;
            choose.setText("Loading folders…");choose.setEnabled(false);
            boolean live=a.importLive(owner);
            io.execute(()->{
                ArrayList<String> ids=new ArrayList<>(),labels=new ArrayList<>();
                boolean cached=false;
                try{
                    JSONObject doc=null;
                    if(live){
                        try{doc=new SyncClient.WebTransport(owner).get("/api/mobile/sync/catalog",4*1024*1024,cancel);}
                        catch(IOException unavailable){cancel.check();}
                    }
                    if(doc==null&&offline!=null){doc=offline.document();cached=true;}
                    if(doc!=null){
                        JSONArray folders=doc.getJSONArray("folders");
                        for(int i=0;i<folders.length();i++){
                            JSONObject folder=folders.getJSONObject(i);
                            String id=folder.optString("id"),label=folder.optString("name").trim();
                            if(!OfflineStore.id(id)||label.isEmpty()||folder.optBoolean("protected"))continue;
                            ids.add(id);labels.add(label);
                        }
                    }
                }catch(Exception invalid){ids.clear();labels.clear();}
                final boolean local=cached;
                a.runOnUiThread(()->{
                    if(task!=cancel||!a.importVisible(ImportScreen.this))return;
                    task=null;choose.setText("Choose folder");destination();
                    if(cancel.isCancelled())return;
                    if(ids.isEmpty()){note("No folders available. Reconnect and sync this library first.");return;}
                    Set<String> seen=new HashSet<>(),repeated=new HashSet<>();
                    for(String name:labels)if(!seen.add(name))repeated.add(name);
                    String[] options=labels.toArray(new String[0]);
                    for(int i=0;i<options.length;i++)if(repeated.contains(options[i]))options[i]+=" · "+ids.get(i);
                    new AlertDialog.Builder(a).setTitle(local?"Downloaded folders":"Choose folder")
                        .setItems(options,(d,index)->{folderId=ids.get(index);folderName=options[index];destination();})
                        .setNegativeButton("Cancel",null).show();
                });
            });
        }
        private boolean changed(){
            return !text(name).equals(item.name)||!text(url).equals(item.url)||!text(tags).equals(item.tags)
                    ||!text(description).equals(item.description)||!folderId.equals(item.folderId);
        }
        private void confirm(Decision decision){
            if(busy()){note("Wait for the current operation to finish.");return;}
            if(!chosen||folderId.isEmpty()){note("Choose the library and folder first.");return;}
            if(owner.disconnected||!Connection.secret(owner.libraryId)){
                note("Check the original library connection before confirming.");return;
            }
            boolean later=decision==Decision.CONFIRM_FOR_SYNC;
            if(!later&&!a.importLive(owner)){
                new AlertDialog.Builder(a).setTitle("Library offline").setMessage("Choose Confirm for sync to queue this import, or save a draft.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Save changes",(d,w)->save(Decision.SAVE)).show();
                return;
            }
            if(a.importLive(owner)&&!a.supportsImport(owner)){
                note("Import unavailable. Check desktop support and editing permission.");
                return;
            }
            final String reviewedLibrary=owner.libraryId,reviewedId=folderId,reviewedFolder=folderName;
            final String reviewedName=text(name),reviewedUrl=text(url),reviewedTags=text(tags),reviewedDescription=text(description);
            String prompt=later?"Send this copy and its details when you tap Sync for this library? You can undo confirmation in the queue.":
                    "Send the copy and reviewed details to this destination? The original stays on this device.";
            new AlertDialog.Builder(a).setTitle(later?"Confirm import?":"Import into Eagle?")
                .setMessage(reviewedName+"  ·  "+OfflineStore.human(item.size)+"\n\n"+owner.displayName()+"  /  "+reviewedFolder+
                        "\n"+owner.base+"\n\n"+prompt)
                .setNegativeButton("Cancel",null).setPositiveButton(later?"Confirm":"Import",(d,w)->{
                    if(!a.importVisible(ImportScreen.this)||!reviewedLibrary.equals(owner.libraryId)
                            ||!reviewedId.equals(folderId)||!reviewedFolder.equals(folderName)
                            ||!reviewedName.equals(text(name))||!reviewedUrl.equals(text(url))
                            ||!reviewedTags.equals(text(tags))||!reviewedDescription.equals(text(description))){
                        note("Import changed. Review it again.");
                        return;
                    }
                    save(decision);
                }).show();
        }
        private String text(EditText field){return field.getText().toString();}
        private void save(Decision decision){
            if(busy())return;
            boolean send=decision==Decision.SEND_NOW,later=decision==Decision.CONFIRM_FOR_SYNC;
            if((send||later)&&(!chosen||folderId.isEmpty()||send&&!a.importLive(owner)
                    ||a.importLive(owner)&&!a.supportsImport(owner))){note("Check the selected destination and try again.");return;}
            final String title=text(name),source=text(url),keywords=text(tags),body=text(description);
            // A legacy pairing can hold a folder choice before its first authenticated refresh.
            final String id=folderId,folder=folderName;
            SyncClient.Cancel cancel=new SyncClient.Cancel();task=cancel;
            io.execute(()->{
                ImportQueue.Entry saved;
                try{
                    cancel.check();
                    saved=queue.save(item,title,id,folder,source,keywords,body,later);
                }catch(Exception invalid){
                    a.runOnUiThread(()->{
                        if(task!=cancel||!a.importVisible(ImportScreen.this))return;
                        task=null;note(reason(invalid));
                    });
                    return;
                }
                a.runOnUiThread(()->{
                    if(task!=cancel||!a.importVisible(ImportScreen.this))return;
                    task=null;
                    if(later){
                        run("Import",token->"Ready for your next manual sync.");
                        return;
                    }
                    if(!send||cancel.isCancelled()||!a.importLive(owner)||!a.supportsImport(owner)){
                        run("Import",token->send?"Draft saved. Confirm again when connected.":"Changes saved.");
                        return;
                    }
                    run("Sending to Eagle",token->transferResult(ImportClient.send(owner,queue,saved,true,token,
                            (d,t)->paint(token,"Uploading",d,t))));
                });
            });
        }
    }
}
