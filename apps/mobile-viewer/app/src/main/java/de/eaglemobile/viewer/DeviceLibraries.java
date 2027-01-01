package de.eaglemobile.viewer;

import android.app.*;
import android.content.*;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.graphics.*;
import android.net.Uri;
import android.os.Build;
import android.provider.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.*;
import static de.eaglemobile.viewer.MainActivity.*;

/** Local media and archives enter only through an explicit picker or a reviewed share. */
final class DeviceLibraries {
    static final int EXPORT=3920, RESTORE=3921, MEDIA=3922, ORIGINAL=3923;
    private People.Backup pendingLabels;
    private boolean pendingExport;
    void cancelBackup(){pendingLabels=null;pendingExport=false;}
    private String pendingOriginal;
    private String pendingSnapshot;
    static boolean handles(int code){return code>=EXPORT&&code<=ORIGINAL;}
    final MainActivity a;
    DeviceLibraries(MainActivity activity){a=activity;}
    void notice(String text){Toast.makeText(a,text,Toast.LENGTH_LONG).show();}
    interface Job<T>{T run()throws Exception;}
    interface Done<T>{void accept(T result)throws Exception;}
    <T> void task(String title,Job<T> job,Done<T> done){
        task(title,job,done,null,null);
    }
    <T> void task(String title,Job<T> job,Done<T> done,Runnable cancel,TextView progress){
        if(!a.libraryReady())return;
        Connection owner=a.activeLibrary();
        a.deviceWriting(true);
        AlertDialog.Builder builder=new AlertDialog.Builder(a).setTitle(title).setCancelable(false);
        if(progress!=null)builder.setView(progress);
        else builder.setView(new ProgressBar(a));
        if(cancel!=null)builder.setNegativeButton("Stop",null);
        AlertDialog dialog=builder.show();
        if(cancel!=null)dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v->{
            cancel.run();v.setEnabled(false);dialog.setTitle("Finishing current operation…");
        });
        a.deviceExecutor().execute(()->{
            T value=null;String failure=null;
            try{value=job.run();}
            catch(Exception e){
                failure=e instanceof IOException&&e.getMessage()!=null?e.getMessage():"Could not complete the operation. Check the selection and available storage.";
            }
            final T result=value;final String message=failure;
            a.runOnUiThread(()->{
                if(a.isDestroyed()||a.isFinishing())return;
                dialog.dismiss();a.deviceWriting(false);
                if(owner!=a.activeLibrary())return;
                if(message!=null){notice(message);return;}
                try{done.accept(result);}catch(Exception e){notice("Could not save this library. Existing libraries are unchanged.");}
            });
        });
    }
    void create(Intent share){
        if(!a.libraryReady())return;
        EditText name=a.edit("Library name","");
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(80)});
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("Create library").setView(name)
            .setMessage("On this device · Originals are copied into WingShelf. Export a backup before uninstalling.")
            .setNegativeButton("Cancel",null).setPositiveButton("Create on this device",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String title=name.getText().toString().trim();
            if(title.isEmpty()){name.setError("Enter a name.");return;}
            dialog.dismiss();
            task("Creating library",()->LocalLibrary.create(a.getFilesDir(),title,""),created->a.activateCreated(created,share));
        });
        name.requestFocus();
    }
    void home(boolean ready,boolean available,String warning,Runnable open,Runnable libraries,Runnable updates){
        Connection owner=a.activeLibrary();OfflineStore off=a.activeStorage();
        LinearLayout p=a.page("connection");
        a.add(p,a.label("WINGSHELF  /  ON THIS DEVICE",12,BLUE),4);
        a.add(p,a.title(owner.displayName(),28),8);
        if(!warning.isEmpty())a.add(p,a.label(warning,14,BLUE),10);
        if(!ready)a.add(p,a.label("Opening library…",15,MUTED),12);
        else if(off!=null&&off.missingOriginals()>0){
            a.add(p,a.label("Incomplete originals: "+off.missingOriginals()+". This library is read-only until the missing files are repaired. Use Media health to restore an exact copy from Files or Eagle.",15,TEXT),12);
            a.add(p,a.button("Media health",true,()->new MediaHealth(a,null)),12);
        }else if(available){
            LinearLayout panel=a.homeCard();
            ImageView image=new ImageView(a);image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setVisibility(android.view.View.GONE);
            panel.addView(image,new LinearLayout.LayoutParams(-1,a.dp(120)));
            int count=off.current.count;
            a.add(panel,a.title(count+" "+(count==1?"item":"items")+"  ·  "+OfflineStore.human(off.current.bytes),17),6);
            TextView desc=a.label("Originals stay here until you choose to share or sync.",14,MUTED);
            a.add(panel,desc,6);a.add(p,panel,14);
            a.deviceExecutor().execute(()->{
                try{
                    JSONObject profile=LocalLibrary.profile(off);String text=profile.optString("description");
                    OfflineStore.Ref cover=off.current.ref(profile.optString("coverId"),"media");
                    Bitmap bitmap=cover==null?null:thumbnail(off.target(cover));
                    a.runOnUiThread(()->{
                        if(!a.previewingHome(owner))return;
                        if(!text.isEmpty())desc.setText(text);
                        if(bitmap!=null){image.setImageBitmap(bitmap);image.setVisibility(android.view.View.VISIBLE);}
                    });
                }catch(Exception ignored){}
            });
            a.add(p,a.button("Open library",count>0,open),14);
            a.add(p,a.button("Add media",count==0,this::importMenu),8);
            a.add(p,a.button("Import from Eagle",false,this::importEagle),8);
            Connection peer=counterpart();
            if(peer!=null)a.add(p,a.button("Eagle connection",false,()->a.switchLibrary(peer)),8);
            a.add(p,a.button("Sync with Eagle",false,this::link),8);
            a.add(p,a.button("Description & cover",false,this::profile),8);
            a.add(p,a.button("Export backup",false,this::export),8);
        }else a.add(p,a.label("Library unavailable. Your files have been kept.",15,MUTED),12);
        a.add(p,a.button("Manage libraries",false,libraries),16);
        a.add(p,a.button("Software updates",false,updates),8);
    }
    Connection counterpart(){
        try{return LibraryUpgrade.counterpart(new Connection.Store(a).list(),a.activeLibrary());}
        catch(Exception unavailable){return null;}
    }
    void importEagle(){
        if(a.libraryReady()&&a.activeStorage()!=null&&a.activeStorage().current!=null)new LinkScreen(this).importFromEagle();
    }
    private Bitmap thumbnail(File file){
        BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(file.getAbsolutePath(),opts);
        if(opts.outWidth<1||opts.outHeight<1)return null;
        opts.inJustDecodeBounds=false;opts.inSampleSize=1;
        while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>960)opts.inSampleSize*=2;
        return BitmapFactory.decodeFile(file.getAbsolutePath(),opts);
    }
    private void profile(){
        OfflineStore off=a.activeStorage();
        task("Library details",()->LocalLibrary.document(off),doc->{
            JSONArray items=doc.getJSONArray("items");
            List<String> names=new ArrayList<>(),ids=new ArrayList<>();
            names.add("No cover");ids.add("");
            for(int i=0;i<items.length();i++){
                JSONObject row=items.getJSONObject(i);
                if(row.getJSONObject("offlineFiles").getJSONObject("media").getString("type").startsWith("image/")){
                    names.add(row.getString("name"));ids.add(row.getString("id"));
                }
            }
            LinearLayout content=a.homeCard();
            EditText description=a.edit("Description",doc.optString("description"));
            description.setSingleLine(false);description.setMaxLines(5);
            a.add(content,description,0);a.add(content,a.label("Cover image",14,BLUE),14);
            Spinner cover=new Spinner(a);
            cover.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,names));
            cover.setSelection(Math.max(0,ids.indexOf(doc.optString("coverId"))));a.add(content,cover,6);
            new AlertDialog.Builder(a).setTitle("Library details").setView(content).setNegativeButton("Cancel",null)
                .setPositiveButton("Save",(d,w)->{
                    String about=description.getText().toString(),id=ids.get(cover.getSelectedItemPosition());
                    task("Saving",()->{LocalLibrary.updateProfile(off,about,id);return true;},unused->a.showConnection(""));
                }).show();
        });
    }
    void restore(){
        if(!a.libraryReady())return;
        a.pickDeviceFile(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),RESTORE);
    }
    private static String combinations(int count){
        return count+(count==1?" saved combination":" saved combinations");
    }
    private void export(){
        if(!a.libraryReady())return;
        Connection owner=a.activeLibrary();
        if(owner==null||!owner.local())return;
        task("Checking backup contents",()->{
            OfflineStore store=LocalLibrary.storage(a.getFilesDir(),owner.deviceId);
            OfflineStore trash=new LocalTrashStore(new File(a.getFilesDir(),"trash"),owner.deviceId).storage;
            try{return People.backup(store,trash);}
            catch(Exception unreadable){return null;}
        },labels->{
            String reminder="This ZIP is unencrypted. It contains originals, metadata and local Trash. Save it privately. Pairing credentials are excluded.";
            boolean available=labels!=null&&labels.rows.length()>0;
            String details=available?"\n\nPeople & Characters · "+labels.rows.length()+" labels, "+labels.links+
                " links including Trash, "+combinations(labels.combinations.length())+". “Include labels” saves readable names, aliases and combinations in this ZIP. Restore with "+
                (labels.combinations.length()>0?"0.10.42":"0.10.31")+" or later.":"";
            if(labels==null)details="\n\nPeople & Characters could not be verified. This backup will exclude all labels. The original data will stay on this device.";
            else if(labels.skipped>0)details+="\n"+labels.skipped+" missing or changed links will be skipped. Labels are kept.";
            AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle("Export library backup?")
                .setMessage(reminder+details).setNegativeButton("Cancel",null)
                .setPositiveButton(available||labels==null?"Without labels":"Choose location",(d,w)->pickBackup(owner,null));
            if(available)b.setNeutralButton("Include labels",(d,w)->pickBackup(owner,labels));
            b.show();
        });
    }
    private void pickBackup(Connection owner,People.Backup labels){
        if(a.activeLibrary()!=owner||!a.libraryReady())return;
        pendingExport=true;pendingLabels=labels;
        a.pickDeviceFile(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/zip").putExtra(Intent.EXTRA_TITLE,"WingShelf-"+System.currentTimeMillis()+".zip"),EXPORT);
    }
    private void reviewRestore(Uri uri){
        task("Reading backup details",()->{
            try(InputStream in=a.getContentResolver().openInputStream(uri)){
                return LocalLibraryArchive.review(in);
            }
        },review->{
            String summary=review.labelled?"People & Characters · "+review.count+" labels, "+review.links+
                " links, "+combinations(review.combinations)+". Choose whether to restore these private names, aliases and combinations.":"This older format has no People & Characters data.";
            AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle("Restore as a new library?")
                .setMessage(summary+"\n\nOnly use trusted backups. Originals and links are verified during restore. Existing libraries and Eagle links are unchanged.")
                .setNegativeButton("Cancel",null)
                .setPositiveButton(review.labelled?"Without labels":"Restore",(d,w)->restoreCopy(uri,review,false));
            if(review.labelled)b.setNeutralButton("Include labels",(d,w)->restoreCopy(uri,review,true));
            b.show();
        });
    }
    private void restoreCopy(Uri uri,LocalLibraryArchive.Review review,boolean include){
        Connection expected=a.activeLibrary();
        task("Restoring backup",()->LocalLibraryArchive.restoreRegistered(a.getFilesDir(),
            a.getContentResolver().openInputStream(uri),review,include,
            created->a.registerRestored(expected,created)),created->{
                a.showRestored(created);
                if(review.labelled)notice("Restored "+combinations(include?review.combinations:0)+".");
            });
    }
    void exportOriginal(String id,String name,String type){
        if(!a.libraryReady() || !a.activeLibrary().local())return;
        pendingOriginal=id;
        pendingSnapshot=a.activeStorage().current.file.getName();
        a.pickDeviceFile(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(type).putExtra(Intent.EXTRA_TITLE,name),ORIGINAL);
    }
    void result(int code,Intent data){
        if(code==MEDIA){receive(data,false);return;}
        Uri uri=data.getData();
        if(!allowed(uri)){if(code==EXPORT)cancelBackup();notice("Choose an external file provider.");return;}
        if(code==ORIGINAL){
            String id=pendingOriginal;pendingOriginal=null;
            String version=pendingSnapshot;pendingSnapshot=null;
            OfflineStore store=a.activeStorage();
            OfflineStore.Snapshot selected=store==null?null:store.current;
            if(id==null||selected==null||!selected.file.getName().equals(version)||!a.activeLibrary().local()){
                notice("Library changed. Select the original again.");return;
            }
            task("Verifying and exporting original",()->{
                LocalLibrary.exportOriginal(store,selected,id,()->a.getContentResolver().openOutputStream(uri,"wt"));
                return true;
            },unused->notice("Original exported."));
            return;
        }
        if(code==RESTORE){
            reviewRestore(uri);
        }else if(code==EXPORT){
            if(!pendingExport){notice("Review the backup again.");return;}
            People.Backup labels=pendingLabels;
            cancelBackup();
            Connection owner=a.activeLibrary();
            task("Exporting library",()->{
                try(OutputStream out=a.getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IOException("Cannot write to this destination.");
                    LocalLibraryArchive.export(a.getFilesDir(),owner,out,labels);
                }
                return true;
            },unused->notice("Backup exported · "+combinations(labels==null?0:labels.combinations.length())+"."));
        }
    }
    private boolean allowed(Uri uri){
        if(uri==null||!"content".equals(uri.getScheme())||uri.getAuthority()==null||uri.getAuthority().contains("@")
            ||uri.toString().length()>8192||uri.getAuthority().equals(a.getPackageName()+".update"))return false;
        ProviderInfo info=a.getPackageManager().resolveContentProvider(uri.getAuthority(),0);
        return info==null||info.applicationInfo.uid!=a.getApplicationInfo().uid;
    }
    void chooseFiles(){
        a.pickDeviceFile(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),MEDIA);
    }
    void importMenu(){
        if(!a.libraryReady())return;
        new AlertDialog.Builder(a).setTitle("Import into "+a.activeLibrary().displayName())
            .setItems(new String[]{"Photos and videos","Choose files","Paste media","Web capture","Import from Eagle"},(d,i)->{
                if(i==1){chooseFiles();return;}
                if(i==2){new PasteMedia(this).open();return;}
                if(i==3){capture(null);return;}
                if(i==4){importEagle();return;}
                Intent request;
                if(i==0&&Build.VERSION.SDK_INT>=33){
                    request=new Intent(MediaStore.ACTION_PICK_IMAGES)
                        .putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX,MediaStore.getPickImagesMaxLimit());
                }else request=new Intent(Intent.ACTION_GET_CONTENT)
                    .setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
                if(i==0 && Build.VERSION.SDK_INT<33)request.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"image/*","video/*"});
                a.pickDeviceFile(request.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),MEDIA);
            }).setNegativeButton("Cancel",null).show();
    }
    void capture(Intent intent){
        if(a.libraryReady()&&a.activeStorage()!=null)WebCapture.show(a,a.activeStorage(),intent,a.deviceExecutor(),a::refreshDeviceGallery);
    }
    void receive(Intent data,boolean share){receive(data,share,null);}
    @SuppressWarnings("deprecation")
    void receive(Intent data,boolean share,Object grant){
        OfflineStore off=a.activeStorage();
        if(off==null||off.current==null||!off.current.localLibrary||!a.libraryReady())return;
        Set<Uri> uris=new LinkedHashSet<>();JSONObject fields=new JSONObject();
        try{
            if(share){
                Object stream=data.getExtras()==null?null:data.getExtras().get(Intent.EXTRA_STREAM);
                if(stream instanceof List)for(Object x:(List<?>)stream)uris.add((Uri)x);
                else if(stream!=null)uris.add((Uri)stream);
                CharSequence text=data.getCharSequenceExtra(Intent.EXTRA_TEXT);
                if(text!=null&&text.length()<=4096&&text.toString().matches("(?i)https?://[^\\s]+"))fields.put("url",text.toString());
            }else if(data.getData()!=null)uris.add(data.getData());
            ClipData clip=data.getClipData();
            if(clip!=null)for(int i=0;i<clip.getItemCount();i++){
                Uri uri=clip.getItemAt(i).getUri();if(uri!=null)uris.add(uri);
            }
            if(uris.isEmpty()||uris.size()>500)throw new IOException();
            for(Uri uri:uris)if(!allowed(uri))throw new IOException();
        }catch(Exception invalid){notice("Choose between 1 and 500 files from a file provider.");return;}
        String dest=a.activeLibrary().displayName();
        String kind="files";
        if(uris.size()==1)try{
            String type=a.getContentResolver().getType(uris.iterator().next());
            kind="image/gif".equals(type)?"GIF":type!=null&&type.startsWith("image/")?"image":
                type!=null&&type.startsWith("video/")?"video":"file";
        }catch(Exception ignored){kind="file";}
        String selectionText=uris.size()+" "+kind+" selected · WingShelf keeps its own copies and skips exact duplicates. Nothing is sent to Eagle.";
        AlertDialog review=new AlertDialog.Builder(a).setTitle("Import into "+dest+"?")
            .setMessage(selectionText)
            .setNegativeButton("Cancel",null).setPositiveButton("Import",(d,w)->{
                if(a.activeStorage()!=off)return;
                AtomicBoolean stop=new AtomicBoolean();TextView progress=progress();
                task("Importing media",()->{
                    int done=0,duplicates=0,failed=0;String last="";
                    for(Uri uri:uris){
                        if(stop.get()||a.isDestroyed()||a.isFinishing())break;
                        final int index=done+duplicates+failed+1;
                        a.runOnUiThread(()->progress.setText("File "+index+" of "+uris.size()));
                        boolean committed=false;
                        try(InputStream input=a.getContentResolver().openInputStream(uri)){
                            if(input==null)throw new IOException("File unavailable.");
                            String name="Shared media";long expected=-1;
                            try(Cursor cursor=a.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
                                if(cursor!=null&&cursor.moveToFirst()){
                                    if(!cursor.isNull(0))name=cursor.getString(0);
                                    if(cursor.getColumnCount()>1&&!cursor.isNull(1))expected=cursor.getLong(1);
                                }
                            }catch(Exception ignored){}
                            LocalLibrary.add(off,input,name,a.getContentResolver().getType(uri),fields,expected,null,
                                    ()->stop.get()||a.isDestroyed()||a.isFinishing());
                            committed=true;
                            done++;
                        }catch(LocalLibrary.Duplicate duplicate){duplicates++;}
                        catch(Exception invalid){
                            // Provider close may fail after publication. Count that item once.
                            if(committed)continue;
                            if(stop.get()||a.isDestroyed()||a.isFinishing())break;
                            failed++;last="Check file access, media format and available space.";
                        }
                    }
                    return done+" added · "+duplicates+" duplicates · "+failed+" failed"+(failed>0?"\n"+last:"")+(stop.get()?" · Stopped":"");
                },summary->{
                    // Keep the keyboard's temporary URI permission alive until the copy completes.
                    // Non-null only for the API 31 receive-content listener.
                    if (Build.VERSION.SDK_INT >= 28 && grant != null) {
                        java.lang.ref.Reference.reachabilityFence(grant);
                    }
                    a.refreshDeviceGallery();notice(summary);
                },()->stop.set(true),progress);
            }).show();
        // Metadata only. A slow or revoked provider must not block review or require
        // opening the originals.
        if(uris.size()>1){
            AtomicBoolean closed=new AtomicBoolean();
            review.setOnDismissListener(d->closed.set(true));
            review.setMessage(selectionText+"\n\nChecking file types…");
            java.util.concurrent.ForkJoinPool.commonPool().execute(()->{
                int gifs=0,images=0,videos=0,other=0,checked=0;
                for(Uri uri:uris){
                    if(closed.get()||checked==32)break;
                    String type=null;
                    try{type=a.getContentResolver().getType(uri);}catch(RuntimeException unavailable){}
                    if("image/gif".equalsIgnoreCase(type))gifs++;
                    else if(type!=null&&type.toLowerCase(Locale.ROOT).startsWith("image/"))images++;
                    else if(type!=null&&type.toLowerCase(Locale.ROOT).startsWith("video/"))videos++;
                    else other++;
                    checked++;
                }
                List<String> parts=new ArrayList<>();
                if(gifs>0)parts.add(gifs+(gifs==1?" GIF":" GIFs"));
                if(images>0)parts.add(images+(images==1?" other image":" other images"));
                if(videos>0)parts.add(videos+(videos==1?" video":" videos"));
                if(other>0)parts.add(other+" other or unknown");
                String detail=(checked<uris.size()?"Reported types (first "+checked+" only)":"Reported types")
                    +"\n"+android.text.TextUtils.join(" · ",parts);
                a.runOnUiThread(()->{
                    if(!closed.get()&&review.isShowing()&&off==a.activeStorage())
                        review.setMessage(selectionText+"\n\n"+detail);
                });
            });
        }
    }
    TextView progress(){
        TextView view=a.label("Preparing…",15,TEXT);int pad=a.dp(24);view.setPadding(pad,pad,pad,pad);return view;
    }
    void link(){
        if(!a.libraryReady()||a.activeStorage()==null||a.activeStorage().current==null)return;
        new LinkScreen(this).open();
    }
}
