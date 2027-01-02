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
    private static final class Filing {
        final CaptureSource.Deferred skipped=new CaptureSource.Deferred();
        Transfer transfer;
        boolean video;
        HlsVod.Fetch parts;
        LocalLibrary.CaptureFolder selected;
        CaptureSource.Preview parent;
    }
    private final boolean single;
    private final String sharedTags;
    private final Filing filing;
    private final Button folderButton;
    private AlertDialog picker;
    private final CaptureSource source=new CaptureSource();
    private final EditText link,title,origin,tags,notes;
    private final TextView target,summary;
    private final ImageView image;
    private final Button save,choose,loadButton,suggest,files,extended;
    private CaptureSource.Preview page;
    private CaptureSource.Preview currentChoices;
    private HlsVod.Variant quality;
    private String provenance="";
    private File ready;
    private String reviewedDigest;
    private String extension="";
    private boolean selecting=true;

    /** Process memory only. Never parcel URLs or replay a preview, permission or save. */
    static final class Editor {
        final String library,url;
        final int start,end;
        Editor(String library,EditText field){
            this.library=library;url=field.getText().toString();
            start=field.getSelectionStart();end=field.getSelectionEnd();
        }
        void resume(MainActivity activity){
            Connection c=activity.activeLibrary();
            if(c==null||!c.local()||!library.equals(c.deviceId)||activity.activeStorage()==null
                    ||activity.activeStorage().missingOriginals()>0||!activity.libraryReady())return;
            WebCapture sheet=video(activity,activity.activeStorage(),activity.deviceExecutor(),activity::refreshDeviceGallery,null);
            if(sheet==null)return;
            sheet.link.setText(url);
            if(start>=0&&end>=0&&start<=sheet.link.length()&&end<=sheet.link.length())sheet.link.setSelection(start,end);
        }
    }
    Editor retain(String library){
        if(closed||busy||ready!=null||currentChoices!=null||resolver!=null||picker!=null
                ||!dialog.isShowing()||afterClose!=null||!filing.video||!single
                ||filing.selected!=null||filing.transfer!=null||filing.parts!=null)return null;
        return new Editor(library,link);
    }
    static boolean accepts(Intent intent){
        if(intent==null)return false;
        if(Intent.ACTION_SEND.equals(intent.getAction()))return "text/plain".equalsIgnoreCase(intent.getType());
        Uri data=intent.getData();
        return Intent.ACTION_VIEW.equals(intent.getAction())&&data!=null&&data.isHierarchical()
                &&"wingshelf".equals(data.getScheme())&&"capture".equals(data.getAuthority())
                &&(data.getPath()==null||data.getPath().isEmpty()||"/".equals(data.getPath()));
    }
    static WebCapture video(Activity owner,OfflineStore store,Executor io,Runnable saved,HlsVod.Fetch parts){
        Filing filing=new Filing();
        filing.video=true;
        filing.parts=parts;
        return review(owner,store,io,saved,Collections.singletonList(new CaptureSource.Item("","","","")),0,filing);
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
                catch(IOException e){message.setText(R.string.capture_tag_error);}
            });
        }
    }
    static WebCapture review(Activity owner,OfflineStore store,Executor io,Runnable saved,List<CaptureSource.Item> items,int index){
        return review(owner,store,io,saved,items,index,(Transfer)null);
    }
    static WebCapture review(Activity owner,OfflineStore store,Executor io,Runnable saved,List<CaptureSource.Item> items,int index,Transfer transfer){
        Filing filing=new Filing();
        filing.transfer=transfer;
        return review(owner,store,io,saved,items,index,filing);
    }
    private static WebCapture review(Activity owner,OfflineStore store,Executor io,Runnable saved,List<CaptureSource.Item> items,int index,Filing filing){
        if(owner.isFinishing()||owner.isDestroyed()||showing(owner))return null;
        if(owner instanceof MainActivity&&((MainActivity)owner).activeStorage()!=store)return null;
        Runnable resume=()->review(owner,store,io,saved,filing.skipped.resume(items,index),0,filing);
        Runnable next=index+1<items.size()?()->review(owner,store,io,saved,items,index+1,filing):null;
        Runnable completed=()->{
            saved.run();
            if(next!=null)owner.getWindow().getDecorView().post(next);
        };
        return new WebCapture(owner,store,io,completed,items.get(index),index,items.size(),next,resume,filing);
    }
    private WebCapture(Activity a,OfflineStore store,Executor io,Runnable saved,CaptureSource.Item item,int index,int count,Runnable next,Runnable resume,Filing filing){
        super(a,store,true,io,saved,(filing.video?"Web video downloader":"Web capture")+(count>1?" · "+(index+1)+" of "+count:""));
        sharedTags=item.tags;this.filing=filing;single=count==1&&filing.parent==null;page=filing.parent;
        if(count>1){
            label("Review each link separately. Close discards the remaining links. Saved items stay in your library.");
            if(next!=null)button("Skip this link",()->{
                if(closed)return;
                filing.skipped.add(item);
                transition(next);
            });
        }
        if(filing.video)message.setText("Paste a public page, direct video or .m3u8 / .mpd link. Fixed-size MP4 up to 2 GiB with storage checks. Streams up to 128 MiB or 240 MiB with extended review. Only download media you have permission to save. No browser logins.");
        else message.setText(R.string.capture_intro);
        link=field("HTTPS page or media link",4096);
        link.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        link.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        // MediaSheet showed the dialog before it contained a text editor.
        // Keep the initial focus on the body, but allow a tap to open the IME.
        dialog.getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        Button batchEntry=!filing.video&&count==1&&item.url.isEmpty()?button("Paste a list of links",()->{
            String initial=link.getText().toString();
            dialog.dismiss();
            owner.getWindow().getDecorView().post(()->{
                if(!owner.isFinishing()&&!owner.isDestroyed()&&!showing(owner))
                    new LinkList(owner,store,io,saved,initial,false);
            });
        }):null;
        target=label("");
        loadButton=button("Load preview",this::load);
        // Single shared URL only. Changing modes never starts a request or discards a batch.
        Button toVideo=single&&!filing.video&&filing.transfer==null&&!item.url.isEmpty()
                ?button("Review link in Web video downloader",()->reviewVideo(item)):null;
        Button local=filing.video&&filing.parts==null&&filing.transfer==null
                ?button("Inspect MDN page with local resolver",this::inspectExample):null;
        extended=button("Review longer stream…",this::reviewExtended);
        extended.setVisibility(View.GONE);
        files=button(count>1?"Leave link batch and choose a file":"Choose a downloaded file",()->{
            if(!(owner instanceof MainActivity))return;
            MainActivity activity=(MainActivity)owner;
            transition(()->{
                if(!activity.isDestroyed()&&!activity.isFinishing()&&activity.activeStorage()==store
                        &&activity.activeLibrary()!=null&&activity.activeLibrary().local()&&activity.libraryReady())
                    activity.deviceLibrariesForExport().chooseFiles();
            });
        });
        files.setVisibility(View.GONE);
        folderButton=button("",this::chooseFolder);
        folderLabel();
        if(filing.skipped.size()>0){
            label("Restore original links before this one. Unsaved edits are discarded. Closing ends this review.");
            button("Review skipped ("+filing.skipped.size()+")",()->{
                if(closed)return;
                transition(resume);
            });
        }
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
        if(filing.video){
            body.removeView(save);
            body.addView(save,body.indexOfChild(summary)+1);
            save.setMinHeight(dp(52));
        }
        if(!item.source.isEmpty())provenance="Shared source (unverified) · "+item.source;
        tags.setText(item.tags);title.setText(clean(item.title));origin.setText(item.source);notes.setText(item.description);
        link.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable s){
                if(local!=null)local.setVisibility(LocalResolver.supports(s.toString())?View.VISIBLE:View.GONE);
                quality=null;
                extended.setVisibility(View.GONE);
                folderButton.setVisibility(s.length()==0?View.GONE:View.VISIBLE);
                if(batchEntry!=null)batchEntry.setVisibility(s.length()==0?View.VISIBLE:View.GONE);
                reset();
                loadButton.setText(R.string.capture_load);
                if(!selecting){
                    if(toVideo!=null)toVideo.setVisibility(View.GONE);
                    page=null;provenance="";
                    currentChoices=null;choose.setVisibility(View.GONE);
                    origin.setText("");title.setText("");notes.setText("");
                    if(!item.tags.contentEquals(tags.getText()))tags.setText("");
                    message.setText(R.string.capture_check);
                }
                try{
                    URI address=CaptureSource.checked(s.toString());
                    target.setText(owner.getString(R.string.capture_host,address.getHost()));
                    if(filing.video&&filing.transfer==null&&filing.parts==null&&(DashVod.manifest(address)||HlsVod.playlist(address)))
                        extended.setVisibility(View.VISIBLE);
                    if(DashVod.manifest(address)){
                        loadButton.setText("Download DASH for review");
                        target.append("\nPublic static DASH · one AVC + AAC pair · same site · standard review up to 48 segments, 5 min and 128 MiB. No live or protected streams.");
                    }else if(HlsVod.playlist(address)){
                        loadButton.setText("Download HLS for review");
                        target.append("\nComplete, unencrypted AVC video only · same site · standard review up to 48 segments, 5 min and 128 MiB. Choose one quality if offered. Supports TS or separate AVC + AAC in fragmented MP4. No live streams.");
                    }
                }
                catch(CaptureSource.Problem e){
                    if(s.length()==0)target.setText(R.string.capture_https);
                    else target.setText(e.getMessage());
                }
            }
        });
        link.setText(item.url);link.setSelection(0);selecting=false;
        if(filing.video&&owner instanceof MainActivity){
            link.setSaveEnabled(false);
            ((MainActivity)owner).videoEditor=this;
        }
    }
    private static void resolverStage(String stage){
        if(BuildConfig.DEBUG)android.util.Log.i("ReviewedPage",stage);
    }
    private LocalResolver resolver;
    private android.app.Application.ActivityLifecycleCallbacks lifetime;
    private void releaseResolver(){
        if(lifetime!=null)owner.getApplication().unregisterActivityLifecycleCallbacks(lifetime);
        lifetime=null;
        if(resolver!=null)resolver.close();
        resolver=null;
    }
    private void inspectExample(){
        String url=link.getText().toString();
        if(busy||closed||ready!=null||!LocalResolver.supports(url))return;
        final LocalResolver session;
        if(BuildConfig.DEBUG)android.util.Log.i("ReviewedPage","resolver open requested");
        try{session=LocalResolver.open(owner,url);}
        catch(IOException|LinkageError problem){message.setText("Local resolver unavailable. No video requested.");return;}
        OfflineStore.Snapshot snapshot=store.current;
        resolver=session;
        lifetime=new android.app.Application.ActivityLifecycleCallbacks(){
            public void onActivityStopped(Activity a){
                if(a==owner&&resolver==session){releaseResolver();dialog.dismiss();}
            }
            public void onActivityCreated(Activity a,android.os.Bundle state){}
            public void onActivitySaveInstanceState(Activity a,android.os.Bundle state){}
            public void onActivityStarted(Activity a){}
            public void onActivityResumed(Activity a){}
            public void onActivityPaused(Activity a){}
            public void onActivityDestroyed(Activity a){onActivityStopped(a);}
        };
        owner.getApplication().registerActivityLifecycleCallbacks(lifetime);
        working(true,false);
        message.setText("Checking MDN example locally… No video requested.");
        io.execute(()->{
            try{
                requireActive();
                LocalResolver.Choice choice=session.review();
                requireActive();
                ui(()->{
                    if(resolver!=session)return;
                    working(false,false);
                    if(snapshot==null||snapshot!=store.current||!choice.page.equals(url)||!url.contentEquals(link.getText())){
                        releaseResolver();message.setText("Selection changed. Review the page again.");return;
                    }
                    message.setText("No video downloaded. Review the source and file.");
                    resolverStage("proposal ready");
                    picker=new AlertDialog.Builder(owner).setTitle("Review public MP4")
                        .setMessage(choice.page+"\n\n"+choice.mp4+"\n\nUp to 8 MiB. Audio and playback unverified. Preview before saving.")
                        .setNegativeButton("Cancel",null)
                        .setPositiveButton("Download MP4 preview",(d,w)->{
                            if(closed||busy||session!=resolver||snapshot!=store.current||!url.contentEquals(link.getText())){
                                resolverStage("stale selection rejected");return;
                            }
                            resolverStage("explicit selection");
                            selecting=true;link.setText(choice.mp4);selecting=false;
                            origin.setText(choice.page);
                            Transfer reviewed=(uri,file,stop,progress)->{
                                if(snapshot!=store.current||!choice.mp4.equals(uri.toASCIIString()))throw new IOException();
                                File cache=owner.getCacheDir().getCanonicalFile();
                                File allowed=new File(cache,"media-tools");
                                File canonical=file.getCanonicalFile();
                                if(!allowed.equals(canonical.getParentFile())||!file.getName().equals(canonical.getName())
                                        ||java.nio.file.Files.isSymbolicLink(file.toPath())||java.nio.file.Files.isSymbolicLink(allowed.toPath()))
                                    throw new IOException("Untrusted staging path");
                                resolverStage(canonical.equals(file.getAbsoluteFile())?"cache already canonical":"app cache alias resolved");
                                CaptureSource.Preview verified=session.stage(choice,canonical,()->stop.getAsBoolean()||snapshot!=store.current,progress);
                                resolverStage("staged");
                                return verified;
                            };
                            load(null,0,false,null,reviewed);
                        }).create();
                    picker.setOnDismissListener(d->{if(session==resolver&&!busy)releaseResolver();});
                    picker.show();
                });
            }catch(Exception|LinkageError e){
                session.close();
                ui(()->{if(session==resolver){releaseResolver();working(false,false);message.setText("Could not verify this MDN example. No video downloaded.");}});
            }
        });
    }
    private void reviewVideo(CaptureSource.Item item){
        if(closed||busy||!single||filing.video||!item.url.contentEquals(link.getText()))return;
        if(ready!=null||currentChoices!=null){
            message.setText("Finish this preview or close it before switching to video.");
            return;
        }
        try{CaptureSource.checked(item.url);}
        catch(CaptureSource.Problem e){link.setError(e.getMessage());return;}
        OfflineStore.Snapshot opening=store.current;
        Filing video=new Filing();
        video.selected=filing.selected;
        video.video=true;
        transition(()->{
            if(store.current==opening)
                review(owner,store,io,saved,Collections.singletonList(item),0,video);
        });
    }
    private static String clean(String s){
        String title=s.substring(0,Math.min(s.length(),240)).replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]"," ").trim();
        return title.replaceAll("\\.+$","").trim();
    }
    private void reset(){
        reviewedDigest=null;
        if(ready!=null){ready.delete();ready=null;}
        image.setImageDrawable(null);
        for(View v:new View[]{files,image,summary,suggest,title,origin,tags,notes,save})v.setVisibility(View.GONE);
    }
    // libraryReady checks the sheet registry. Only advance after OnDismiss
    // removes our token and the previous temporary preview is gone.
    private Runnable afterClose;
    private void transition(Runnable action){
        if(closed||!dialog.isShowing()||afterClose!=null)return;
        afterClose=action;
        dialog.dismiss();
    }
    @Override void release(){
        if(owner instanceof MainActivity&&((MainActivity)owner).videoEditor==this)((MainActivity)owner).videoEditor=null;
        releaseResolver();source.cancel();if(picker!=null)picker.dismiss();reset();
        Runnable action=afterClose;
        afterClose=null;
        if(action!=null&&!owner.isDestroyed()&&!owner.isFinishing())
            owner.getWindow().getDecorView().post(action);
    }
    private void folderLabel(){
        folderButton.setText(filing.selected==null?owner.getString(R.string.capture_folder):
                owner.getString(R.string.capture_folder_selected,filing.selected.label));
    }
    private void chooseFolder(){
        working(true,false);
        io.execute(()->{
            try{
                requireActive();
                List<LocalLibrary.CaptureFolder> choices=LocalLibrary.captureFolders(store);
                ui(()->{working(false,false);showFolders(choices);});
            }catch(Exception e){ui(()->{working(false,false);message.setText(R.string.capture_folder_error);});}
        });
    }
    private void showFolders(List<LocalLibrary.CaptureFolder> choices){
        LinearLayout panel=new LinearLayout(owner);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16),dp(8),dp(16),0);
        EditText query=new EditText(owner);
        query.setHint(choices.isEmpty()?R.string.capture_no_folders:R.string.capture_filter);
        query.setEnabled(!choices.isEmpty());
        query.setSingleLine(true);
        query.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        query.setFilters(new InputFilter[]{new InputFilter.LengthFilter(240)});
        panel.addView(query);
        ListView rows=new ListView(owner);
        ArrayAdapter<LocalLibrary.CaptureFolder> adapter=new ArrayAdapter<>(owner,android.R.layout.simple_list_item_1,choices);
        rows.setAdapter(adapter);
        panel.addView(rows,new LinearLayout.LayoutParams(-1,dp(270)));
        picker=new AlertDialog.Builder(owner).setTitle(R.string.capture_filing).setView(panel)
                .setNeutralButton(R.string.capture_no_folder,(d,i)->{filing.selected=null;folderLabel();})
                .setNegativeButton(android.R.string.cancel,null).create();
        rows.setOnItemClickListener((parent,view,index,id)->{
            if(closed||!rows.isEnabled())return;
            filing.selected=adapter.getItem(index);folderLabel();picker.dismiss();
        });
        query.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable s){
                String text=s.toString();
                rows.setEnabled(false);
                adapter.getFilter().filter(text,n->{
                    if(query.getText().toString().equals(text))rows.setEnabled(true);
                });
            }
        });
        picker.show();
    }
    void showChoices(URI uri,CaptureSource.Preview preview){
        working(false,false);
        if(origin.length()==0)origin.setText(CaptureSource.publicSource(uri));
        currentChoices=preview;choose.setVisibility(View.VISIBLE);
        boolean redirect="redirect".equals(preview.mime);
        if(!preview.qualities.isEmpty()){
            loadButton.setText("Refresh playlist");
            choose.setText("Choose video quality · "+preview.links.size());
            message.setText("Playlist loaded. Choose one quality, then download it for review.");
            chooseLink();
            return;
        }
        if(!redirect)page=preview;
        choose.setText(redirect?owner.getString(R.string.capture_redirect_title):owner.getString(R.string.capture_choose_count,preview.links.size()));
        message.setText(redirect?"This link redirects. Review the next address.":"Select a media link from this page.");
        chooseLink();
    }
    private void chooseLink(){
        CaptureSource.Preview selected=currentChoices;
        if(selected==null)return;
        List<URI> choices=selected.links;
        String[] options=new String[choices.size()];
        for(int i=0;i<options.length;i++){
            options[i]=(i+1)+". "+selected.optionLabel(i);
        }
        boolean redirect="redirect".equals(selected.mime);
        int heading=redirect?R.string.capture_redirect_title:
                selected.embedded?R.string.capture_excluded:R.string.capture_choose_title;
        boolean master=!selected.qualities.isEmpty();
        AlertDialog.Builder builder=new AlertDialog.Builder(owner).setTitle(master?"Choose video quality":owner.getString(heading));
        android.content.DialogInterface.OnClickListener pick=(dialog,i)->{
            if(closed||busy||currentChoices!=selected)return;
            if(master){
                // Keep the original source and query intact. Only the Download
                // button can start a fetch, and edits invalidate the choice.
                reset();
                quality=selected.qualities.get(i);
                target.setText(owner.getString(R.string.capture_host,quality.link.getHost())+"\n"+options[i]);
                message.setText("Check the downloaded file before saving. Playlist details can differ.");
                loadButton.setText("Download selected quality");
                return;
            }
            selecting=true;link.setText(choices.get(i).toASCIIString());link.setSelection(0);selecting=false;
            title.setText("");
            message.setText(R.string.capture_check);
        };
        if(master){
            // The system picker may ellipsize a single-line item before the
            // codec and audio claims. Allow wrapping and keep large tap targets.
            builder.setAdapter(new ArrayAdapter<String>(owner,android.R.layout.simple_list_item_1,options){
                @Override public View getView(int index,View recycled,android.view.ViewGroup parent){
                    TextView row=(TextView)super.getView(index,recycled,parent);
                    row.setSingleLine(false);
                    row.setEllipsize(null);
                    row.setPadding(dp(20),dp(12),dp(20),dp(12));
                    row.getLayoutParams().height=android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
                    row.setMinHeight(dp(64));
                    return row;
                }
            },pick);
        }else builder.setItems(options,pick);
        builder.setNegativeButton("Cancel",null);
        // Keep the last page available across redirect chains. Returning to
        // its choices must neither request another URL nor expand a batch.
        if((redirect||master)&&single&&page!=null&&page!=selected){
            builder.setPositiveButton(R.string.capture_page_choices,(ignored,which)->{
                if(closed||!dialog.isShowing()||currentChoices!=selected)return;
                currentChoices=page;
                choose.setText(owner.getString(R.string.capture_choose_count,page.links.size()));
                message.setText(R.string.capture_choose_again);
                chooseLink();
            });
        }
        if(single&&ready==null&&choices.size()>1&&!selected.source.isEmpty())
            builder.setNeutralButton(R.string.capture_multiple,(ignored,which)->selectSeveral(selected,options));
        picker=builder.show();
    }
    private void selectSeveral(CaptureSource.Preview selected,String[] options){
        if(closed||!dialog.isShowing()||selected!=currentChoices)return;
        boolean[] checked=new boolean[options.length];
        AlertDialog multi=new AlertDialog.Builder(owner).setTitle(R.string.capture_multiple_title)
                .setMultiChoiceItems(options,checked,(which,index,value)->{
                    checked[index]=value;
                    int count=0;
                    for(boolean check:checked)if(check)count++;
                    AlertDialog box=(AlertDialog)which;
                    if(count>12){
                        checked[index]=false;box.getListView().setItemChecked(index,false);
                        Toast.makeText(owner,R.string.capture_multiple_limit,Toast.LENGTH_SHORT).show();return;
                    }
                    Button review=box.getButton(AlertDialog.BUTTON_POSITIVE);
                    review.setEnabled(count>0);
                    review.setText(owner.getString(R.string.capture_multiple_review,count));
                })
                .setPositiveButton(R.string.capture_multiple,(ignored,which)->{
                    if(closed||selected!=currentChoices||!dialog.isShowing())return;
                    try{
                        List<CaptureSource.Item> items=selected.selected(checked,sharedTags.contentEquals(tags.getText())?sharedTags:"");
                        filing.parent=selected;
                        dialog.dismiss();
                        owner.getWindow().getDecorView().post(()->review(owner,store,io,saved,items,0,filing));
                    }catch(CaptureSource.Problem error){message.setText(error.getMessage());}
                }).setNegativeButton(android.R.string.cancel,null).create();
        picker=multi;multi.show();
        Button review=multi.getButton(AlertDialog.BUTTON_POSITIVE);
        review.setText(owner.getString(R.string.capture_multiple_review,0));
        review.setEnabled(false);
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
    @Override void previewChanged(){
        reset();
        loadButton.setText(R.string.capture_retry);
        super.previewChanged();
    }
    interface Transfer {
        CaptureSource.Preview preview(URI address,File target,java.util.function.BooleanSupplier cancelled,
                                      java.util.function.IntConsumer progress)throws IOException;
    }
    private void reviewExtended(){
        if(closed||busy||!filing.video||filing.transfer!=null||filing.parts!=null)return;
        final URI address;
        try{address=CaptureSource.checked(link.getText().toString());}
        catch(CaptureSource.Problem e){link.setError(e.getMessage());return;}
        if(!DashVod.manifest(address)&&!HlsVod.playlist(address))return;
        HlsVod.Variant selected=quality;
        picker=new AlertDialog.Builder(owner).setTitle("Download a longer stream?")
            .setMessage(address.getHost()+" · "+(selected==null?"Check this playlist":"Download the selected quality")+
                " for review. A quality list needs a separate choice. Nothing is saved automatically.\n\n"+
                "Up to 30 minutes, 384 segments across both tracks and 240 MiB of media. The MP4 can use up to 256 MiB. Allow 616 MiB free. "+
                "The processing budget is 15 minutes. You can cancel during download. Final Save cannot be interrupted. No live or protected streams.")
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Download for review",(dialogButton,which)->{
                if(!closed&&!busy&&dialog.isShowing()&&quality==selected)load(address,0,true);
            }).show();
    }
    private void offerDash(DashReview plan){
        working(false,false);
        message.setText("Manifest checked · No video segments downloaded.");
        picker=new AlertDialog.Builder(owner).setTitle("Download this video with audio?")
            .setMessage(plan.address.getHost()+" · "+String.format(Locale.ROOT,"%.2f s",plan.durationMs/1000.0)+
                "\nAVC video + AAC audio · "+plan.segments+" segments"+
                "\n\nDetails from the playlist. Actual file size and playback details are checked after download. "+
                "Review the MP4 before saving. This choice expires in two minutes.")
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Download for review",(d,w)->{
                if(!closed&&!busy&&dialog.isShowing())load(plan.address,0,false,plan);
            }).show();
    }
    private void load(){load(null,0,false);}
    private void load(URI approvedLink,long approvedBytes,boolean longer){
        load(approvedLink,approvedBytes,longer,null);
    }
    private void load(URI approvedLink,long approvedBytes,boolean longer,DashReview plan){
        load(approvedLink,approvedBytes,longer,plan,null);
    }
    private void load(URI approvedLink,long approvedBytes,boolean longer,DashReview plan,Transfer resolved){
        final HlsVod.Variant chosen=quality;
        Transfer transfer=resolved!=null?resolved:filing.transfer!=null?filing.transfer:(address,file,stop,progress)->{
            if(plan!=null)return WebVideo.stage(address,file,stop,progress,plan.approve(address),null,
                    ()->ui(()->message.setText("Creating reviewed MP4 with audio…")));
            if(longer)return WebVideo.stageExtended(address,file,stop,progress,source::fetch,chosen,
                    ()->ui(()->message.setText("Creating MP4 · preserving audio when present…")));
            if(DashVod.manifest(address)||HlsVod.playlist(address))return WebVideo.stage(address,file,stop,progress,
                    filing.parts==null?source::fetch:filing.parts,chosen,()->ui(()->message.setText("Creating MP4 · preserving audio when present…")));
            return source.preview(address,file,stop,progress,filing.video,address.equals(approvedLink)?approvedBytes:0);
        };
        if(busy||closed)return;
        final URI uri;
        try{uri=CaptureSource.checked(link.getText().toString());}
        catch(CaptureSource.Problem e){link.setError(e.getMessage());return;}
        if(plan!=null&&!plan.address.toASCIIString().equals(uri.toASCIIString())){
            message.setText("Address changed. Check the link again.");return;
        }
        final OfflineStore.Snapshot opening=store.current;
        if(longer&&(!uri.equals(approvedLink)||!(DashVod.manifest(uri)||HlsVod.playlist(uri))))return;
        owner.getSystemService(android.view.inputmethod.InputMethodManager.class)
            .hideSoftInputFromWindow(link.getWindowToken(),0);
        if(BuildConfig.DEBUG)android.util.Log.i("ReviewedPage","preview requested");
        loadButton.setText(R.string.capture_load);
        reset();working(true,false);
        message.setText(owner.getString(R.string.capture_loading,uri.getHost()));
        io.execute(()->{
            File file=null;
            try{
                requireActive();
                if(plan==null&&!longer&&filing.video&&filing.parts==null&&filing.transfer==null&&DashVod.manifest(uri)){
                    DashReview checked=new DashReview(uri,source::fetch,
                            ()->!closed&&!owner.isDestroyed()&&opening!=null&&store.current==opening,System::nanoTime);
                    ui(()->offerDash(checked));
                    return;
                }
                file=scratch(".part");
                CaptureSource.Preview preview=transfer.preview(uri,file,()->closed||owner.isDestroyed(),
                    bytes->ui(()->message.setText(owner.getString(R.string.capture_progress,uri.getHost(),
                            android.text.format.Formatter.formatFileSize(owner,bytes)))));
                if(!preview.links.isEmpty()){
                    ui(()->showChoices(uri,preview));
                    return;
                }
                final String ext;
                try{ext=ImportQueue.format(file,preview.mime);MediaFormats.verifyIncoming(file,ext);}
                catch(Exception e){throw new CaptureSource.Problem("No complete supported file at this link. Try another media link.");}
                boolean video=ImportQueue.mimeFor(ext).startsWith("video/");
                if(filing.video&&!video)throw new CaptureSource.Problem("This link returned an image or poster, not a video.");
                String details="";
                if(video)try{
                    WebVideo.verify(file,()->closed||owner.isDestroyed());
                    details="\n"+WebVideo.details(file,0);
                }catch(InterruptedIOException cancelled){throw cancelled;}
                catch(IOException invalid){
                    throw new CaptureSource.Problem("Cannot verify a complete, unprotected video track. Choose another file.");
                }
                final String technical=details;
                Bitmap thumbnail=thumbnail(file,ext);
                requireActive();
                final File result=file;
                owner.runOnUiThread(()->{
                    if(resolved!=null){
                        boolean valid=resolver!=null&&opening==store.current&&uri.toASCIIString().contentEquals(link.getText());
                        releaseResolver();
                        if(!valid){resolverStage("review invalidated");result.delete();dialog.dismiss();return;}
                        resolverStage("ready for save");
                    }
                    if(closed||owner.isDestroyed()||owner.isFinishing()){result.delete();return;}
                    working(false,false);ready=result;extension=ext;reviewedDigest=preview.digest;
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
                    summary.append(technical);
                    if(DashVod.manifest(uri))summary.append("\nDASH → MP4 · ready to save");
                    if(HlsVod.playlist(uri))summary.append("\nHLS → MP4 · ready to save");
                    if(page!=null&&(!page.title.isEmpty()||!page.description.isEmpty()))suggest.setVisibility(View.VISIBLE);
                    save.setText(owner.getString(R.string.capture_save,destination));
                    for(View v:new View[]{summary,title,origin,tags,notes,save})v.setVisibility(View.VISIBLE);
                    if(filing.video)summary.post(()->{
                        if(!closed&&ready==result)((ScrollView)body.getParent()).scrollTo(0,Math.max(0,image.getTop()-dp(12)));
                    });
                });
                file=null;
            }catch(Exception e){
                ui(()->{
                    working(false,false);
                    if(resolved!=null){
                        if(BuildConfig.DEBUG){
                            StackTraceElement[] trace=e.getStackTrace();
                            resolverStage("failed "+e.getClass().getSimpleName()+" "+(trace.length==0?"":trace[0].getFileName()+":"+trace[0].getLineNumber()));
                        }
                        releaseResolver();selecting=true;link.setText(origin.getText().toString());selecting=false;}
                    loadButton.setText(R.string.capture_retry);
                    if(e instanceof CaptureSource.ApprovalRequired){
                        long bytes=((CaptureSource.ApprovalRequired)e).bytes;
                        message.setText("Large MP4 · Review the size before downloading. Nothing saved.");
                        picker=new AlertDialog.Builder(owner).setTitle("Download large MP4?")
                            .setMessage(uri.getHost()+" · "+android.text.format.Formatter.formatFileSize(owner,bytes)
                                +" ("+bytes+" bytes). Preview and Save need room for two copies plus a storage reserve. You can cancel during download. Saving the reviewed copy cannot be cancelled.")
                            .setNegativeButton("Cancel",null)
                            .setPositiveButton("Download for review",(d,w)->{
                                if(!closed&&!busy&&dialog.isShowing())load(uri,bytes,false);
                            }).show();
                        return;
                    }
                    String reason=e instanceof CaptureSource.Problem?e.getMessage():
                        e instanceof javax.net.ssl.SSLException?"Secure connection failed.":
                        e instanceof java.net.UnknownHostException?"Site not found. Check the network and address.":
                        e instanceof InterruptedIOException?"Download interrupted or timed out.":
                        "Connection or file read failed.";
                    message.setText(reason+"\nNo file imported from this link. If Firefox offers a permitted download, share the saved file or choose it from Downloads.");
                    files.setVisibility(View.VISIBLE);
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
        if(ready==null||reviewedDigest==null)return;
        try{
            String name=title.getText().toString().trim();
            InlineEdit.validateType("name",name,true);
            String url=origin.getText().toString().trim();
            if(!url.isEmpty())url=CaptureSource.checked(url).toASCIIString();
            JSONObject data=new JSONObject().put("name",name).put("url",url)
                    .put("tags",new JSONArray(ImportQueue.tags(tags.getText().toString())))
                    .put("annotation",notes.getText().toString());
            if(filing.selected!=null)filing.selected.assign(data);
            saveLocal(ready,name+"."+extension,ImportQueue.mimeFor(extension),data,reviewedDigest);
        }catch(CaptureSource.Problem e){origin.setError(e.getMessage());}
        catch(Exception e){message.setText(R.string.capture_error);}
    }
}
