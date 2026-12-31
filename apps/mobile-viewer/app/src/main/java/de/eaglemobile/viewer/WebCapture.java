package de.eaglemobile.viewer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.text.*;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.net.URI;
import java.util.*;
import java.util.concurrent.Executor;
import org.json.JSONArray;
import org.json.JSONObject;

/** Explicit two-step import. Opening a link is local until the user requests its preview. */
final class WebCapture extends MediaSheet {
    private final CaptureSource source=new CaptureSource();
    private final EditText link,title,origin,tags,notes;
    private final TextView target,summary;
    private final ImageView image;
    private final Button save,choose,loadButton,suggest;
    private CaptureSource.Preview page;
    private String provenance="";
    private File ready;
    private String extension="";
    private List<URI> choices=Collections.emptyList();
    private boolean selecting=true;

    static boolean accepts(Intent intent){
        if(intent==null)return false;
        if(Intent.ACTION_SEND.equals(intent.getAction()))return "text/plain".equalsIgnoreCase(intent.getType());
        Uri data=intent.getData();
        return Intent.ACTION_VIEW.equals(intent.getAction())&&data!=null&&data.isHierarchical()
                &&"wingshelf".equals(data.getScheme())&&"capture".equals(data.getAuthority())
                &&(data.getPath()==null||data.getPath().isEmpty()||"/".equals(data.getPath()));
    }
    static void show(Activity owner,OfflineStore store,Intent intent,Executor io,Runnable saved){
        if(store==null||owner.isFinishing()||owner.isDestroyed()||showing(owner))return;
        if(accepts(intent))try{
            if(Intent.ACTION_VIEW.equals(intent.getAction())){
                Uri data=intent.getData();
                if(data.toString().length()<=32000){
                    List<CaptureSource.Item> items=CaptureSource.selection(data.getQueryParameters("url"),
                            data.getQueryParameters("title"),data.getQueryParameter("source"),data.getQueryParameter("description"));
                    review(owner,store,io,saved,items,0);
                    return;
                }
            }else{
                CharSequence raw=intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
                if(raw!=null&&raw.length()>CaptureSource.LIST_LIMIT){
                    new LinkList(owner,store,io,saved,"",true);
                    return;
                }
                String text=raw==null?"":raw.toString();
                if(CaptureSource.multiple(text)){
                    new LinkList(owner,store,io,saved,text,false);
                    return;
                }
                String link=CaptureSource.shared(text);
                String name=intent.getStringExtra(Intent.EXTRA_SUBJECT);
                review(owner,store,io,saved,Collections.singletonList(
                        new CaptureSource.Item(link,"",name==null?"":name,"")),0);
                return;
            }
        }catch(Exception ignored){/* A broken share still permits manual input. */}
        review(owner,store,io,saved,Collections.singletonList(new CaptureSource.Item("","","","")),0);
    }
    private static final class LinkList extends MediaSheet {
        LinkList(Activity a,OfflineStore storage,Executor executor,Runnable refresh,String initial,boolean overflow){
            super(a,storage,true,executor,refresh,"Collect links");
            message.setText(overflow?"Shared text too long. Paste a smaller list.":"One public HTTPS link per line, up to 12. Nothing loads until you request each preview.");
            EditText list=field("HTTPS links",CaptureSource.LIST_LIMIT+1);
            list.setSingleLine(false);
            list.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            list.setMinLines(3);list.setMaxLines(6);
            list.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            list.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
            list.setText(initial);
            EditText common=field("Shared tags, separated by commas",2049);
            common.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            button("Review links",()->{
                try{
                    String value=common.getText().toString();
                    if(value.length()>2048)throw new CaptureSource.Problem("Shorten the shared tags.");
                    ImportQueue.tags(value);
                    List<CaptureSource.Item> items=CaptureSource.lines(list.getText().toString(),value);
                    dialog.dismiss();
                    owner.getWindow().getDecorView().post(()->review(owner,store,io,saved,items,0));
                }catch(CaptureSource.Problem e){message.setText(e.getMessage());}
                catch(IOException e){message.setText("Check the shared tags and try again.");}
            });
        }
    }
    private static void review(Activity owner,OfflineStore store,Executor io,Runnable saved,List<CaptureSource.Item> items,int index){
        if(owner.isFinishing()||owner.isDestroyed()||showing(owner))return;
        Runnable next=index+1<items.size()?()->review(owner,store,io,saved,items,index+1):null;
        Runnable completed=()->{
            saved.run();
            if(next!=null)owner.getWindow().getDecorView().post(next);
        };
        new WebCapture(owner,store,io,completed,items.get(index),index,items.size(),next);
    }
    private WebCapture(Activity a,OfflineStore store,Executor io,Runnable saved,CaptureSource.Item item,int index,int count,Runnable next){
        super(a,store,true,io,saved,"Web capture"+(count>1?" · "+(index+1)+" of "+count:""));
        if(count>1){
            label("Review each link separately. Close discards the remaining links. Saved items stay in your library.");
            if(next!=null)button("Skip this link",()->{
                dialog.dismiss();
                owner.getWindow().getDecorView().post(next);
            });
        }
        message.setText(R.string.capture_intro);
        link=field("HTTPS page or media link",4096);
        link.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        link.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        Button batchEntry=count==1&&item.url.isEmpty()?button("Paste a list of links",()->{
            String initial=link.getText().toString();
            dialog.dismiss();
            owner.getWindow().getDecorView().post(()->{
                if(!owner.isFinishing()&&!owner.isDestroyed()&&!showing(owner))
                    new LinkList(owner,store,io,saved,initial,false);
            });
        }):null;
        target=label("");
        loadButton=button("Load preview",this::load);
        choose=button("Choose media link",this::chooseLink);
        choose.setVisibility(View.GONE);
        image=add(new ImageView(a));image.getLayoutParams().height=dp(158);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);image.setContentDescription("Media preview");
        summary=label("");
        suggest=button("Review page metadata",this::reviewMetadata);
        title=field("Title",240);origin=field("Source link (optional)",4096);
        origin.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        tags=field("Tags, separated by commas",2048);notes=field("Description",4096);
        save=button("Save to library",this::save);
        if(!item.source.isEmpty())provenance="Shared source (unverified) · "+item.source;
        tags.setText(item.tags);title.setText(clean(item.title));origin.setText(item.source);notes.setText(item.description);
        link.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable s){
                if(batchEntry!=null)batchEntry.setVisibility(s.length()==0?View.VISIBLE:View.GONE);
                reset();
                loadButton.setText(R.string.capture_load);
                if(!selecting){
                    page=null;provenance="";
                    choices=Collections.emptyList();choose.setVisibility(View.GONE);
                    origin.setText("");title.setText("");notes.setText("");
                    if(!item.tags.contentEquals(tags.getText()))tags.setText("");
                    message.setText(R.string.capture_check);
                }
                try{target.setText(owner.getString(R.string.capture_host,CaptureSource.checked(s.toString()).getHost()));}
                catch(Exception e){target.setText(R.string.capture_https);}
            }
        });
        link.setText(item.url);link.setSelection(0);selecting=false;
    }
    private static String clean(String s){
        String title=s.substring(0,Math.min(s.length(),240)).replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]"," ").trim();
        return title.replaceAll("\\.+$","").trim();
    }
    private void reset(){
        if(ready!=null){ready.delete();ready=null;}
        image.setImageDrawable(null);
        for(View v:new View[]{image,summary,suggest,title,origin,tags,notes,save})v.setVisibility(View.GONE);
    }
    @Override void release(){source.cancel();reset();}
    private void chooseLink(){
        String[] options=new String[choices.size()];
        for(int i=0;i<options.length;i++){
            URI uri=choices.get(i);String path=uri.getRawPath();
            options[i]=(i+1)+". "+uri.getHost()+"\n"+(path.length()>90?"…"+path.substring(path.length()-90):path);
        }
        new AlertDialog.Builder(owner).setTitle("Choose a link to review")
            .setItems(options,(dialog,i)->{
                selecting=true;link.setText(choices.get(i).toASCIIString());link.setSelection(0);selecting=false;
                title.setText("");
                message.setText(R.string.capture_check);
            }).setNegativeButton("Cancel",null).show();
    }
    private void reviewMetadata(){
        if(page==null)return;
        String name=clean(page.title);
        String preview="Suggested by "+page.source+"\n\nTitle · "+(name.isEmpty()?"—":name)
                +"\nDescription · "+(page.description.isEmpty()?"—":page.description)
                +"\n\nReplace the available fields in this preview? Check them before saving.";
        new AlertDialog.Builder(owner).setTitle("Page metadata").setMessage(preview)
            .setPositiveButton("Use suggestions",(dialog,which)->{
                if(!name.isEmpty())title.setText(name);
                if(!page.description.isEmpty())notes.setText(page.description);
                origin.setText(page.source);
                provenance="Page suggestions · "+page.source;
                summary.append("\n"+provenance);
                suggest.setVisibility(View.GONE);
            }).setNegativeButton("Cancel",null).show();
    }
    private void load(){
        final URI uri;
        try{uri=CaptureSource.checked(link.getText().toString());}
        catch(CaptureSource.Problem e){link.setError(e.getMessage());return;}
        owner.getSystemService(android.view.inputmethod.InputMethodManager.class)
            .hideSoftInputFromWindow(link.getWindowToken(),0);
        loadButton.setText(R.string.capture_load);
        reset();working(true,false);
        message.setText(owner.getString(R.string.capture_loading,uri.getHost()));
        io.execute(()->{
            File file=null;
            try{
                requireActive();
                file=scratch(".part");
                CaptureSource.Preview preview=source.preview(uri,file,()->closed||owner.isDestroyed(),
                    bytes->ui(()->message.setText(owner.getString(R.string.capture_progress,uri.getHost(),
                            android.text.format.Formatter.formatFileSize(owner,bytes)))));
                if(!preview.links.isEmpty()){
                    ui(()->{
                        working(false,false);
                        if(origin.length()==0)origin.setText(CaptureSource.publicSource(uri));
                        choices=preview.links;choose.setVisibility(View.VISIBLE);
                        boolean redirect="redirect".equals(preview.mime);
                        if(!redirect)page=preview;
                        choose.setText(redirect?"Review redirect":"Choose media link · "+choices.size());
                        message.setText(redirect?"This link redirects. Review the next address.":"Select a media link from this page.");
                        chooseLink();
                    });
                    return;
                }
                final String ext;
                try{ext=ImportQueue.format(file,preview.mime);}
                catch(Exception e){throw new CaptureSource.Problem("No complete supported file at this link. Try another media link.");}
                Bitmap thumbnail=thumbnail(file,ext);
                requireActive();
                final File result=file;
                owner.runOnUiThread(()->{
                    if(closed||owner.isDestroyed()||owner.isFinishing()){result.delete();return;}
                    working(false,false);ready=result;extension=ext;
                    if(origin.length()==0)origin.setText(CaptureSource.publicSource(uri));
                    if(title.length()==0){
                        String path=uri.getPath();
                        String last=clean(path.substring(path.lastIndexOf('/')+1).replaceFirst("\\.[a-zA-Z0-9]{2,5}$",""));
                        title.setText(last.isEmpty()?uri.getHost():last);
                    }
                    message.setText(owner.getString(R.string.capture_review,destination));
                    image.setImageBitmap(thumbnail);
                    if(thumbnail!=null)image.setVisibility(View.VISIBLE);
                    summary.setText(owner.getString(R.string.capture_summary,ext.toUpperCase(Locale.ROOT),
                            android.text.format.Formatter.formatFileSize(owner,result.length()),
                            thumbnail==null?" · "+owner.getString(R.string.capture_unavailable):"",
                            provenance.isEmpty()?"":"\n"+provenance));
                    if(page!=null&&(!page.title.isEmpty()||!page.description.isEmpty()))suggest.setVisibility(View.VISIBLE);
                    save.setText(owner.getString(R.string.capture_save,destination));
                    for(View v:new View[]{summary,title,origin,tags,notes,save})v.setVisibility(View.VISIBLE);
                });
                file=null;
            }catch(Exception e){
                ui(()->{
                    working(false,false);
                    loadButton.setText(R.string.capture_retry);
                    message.setText(e instanceof CaptureSource.Problem?e.getMessage():"Could not load this link. Check your connection or share the file itself.");
                });
            }finally{if(file!=null)file.delete();}
        });
    }
    private static Bitmap thumbnail(File file,String ext){
        try{
            if(ImportQueue.mimeFor(ext).startsWith("video/")){
                if(Build.VERSION.SDK_INT<27)return null;
                MediaMetadataRetriever r=new MediaMetadataRetriever();
                try{
                    r.setDataSource(file.getAbsolutePath());
                    return r.getScaledFrameAtTime(-1,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,480,480);
                }finally{r.release();}
            }
            BitmapFactory.Options opts=new BitmapFactory.Options();
            opts.inJustDecodeBounds=true;BitmapFactory.decodeFile(file.getPath(),opts);
            if(opts.outWidth<1||opts.outHeight<1||Math.max(opts.outWidth,opts.outHeight)>64000)return null;
            opts.inSampleSize=1;opts.inJustDecodeBounds=false;
            while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>640)opts.inSampleSize*=2;
            return BitmapFactory.decodeFile(file.getPath(),opts);
        }catch(Exception ignored){return null;}
    }
    private void save(){
        if(ready==null)return;
        try{
            String name=title.getText().toString().trim();
            InlineEdit.validateType("name",name,true);
            String url=origin.getText().toString().trim();
            if(!url.isEmpty())url=CaptureSource.checked(url).toASCIIString();
            JSONObject data=new JSONObject().put("name",name).put("url",url)
                    .put("tags",new JSONArray(ImportQueue.tags(tags.getText().toString())))
                    .put("annotation",notes.getText().toString());
            saveLocal(ready,name+"."+extension,ImportQueue.mimeFor(extension),data);
        }catch(CaptureSource.Problem e){origin.setError(e.getMessage());}
        catch(Exception e){message.setText(R.string.capture_error);}
    }
}
