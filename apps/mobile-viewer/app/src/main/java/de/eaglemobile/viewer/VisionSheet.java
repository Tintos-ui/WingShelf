package de.eaglemobile.viewer;

import android.app.AlertDialog;
import android.graphics.BitmapFactory;
import android.os.*;
import android.security.keystore.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Native consent and review. No provider output is passed to the viewer as executable text. */
final class VisionSheet {
    private final MainActivity owner;
    private final OfflineStore store;
    private final OfflineStore.Snapshot snapshot;
    private final List<String> selection;
    private final ScrollView scroll;
    private final LinearLayout body;
    private final AlertDialog dialog;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final VisionLink link;
    private final String alias="wingshelf-usb-"+UUID.randomUUID();
    private final List<VisionFrames> batch=new ArrayList<>();
    private String provenance="";
    private volatile boolean closed;
    private int generation;
    private AlertDialog confirm;

    VisionSheet(MainActivity activity,OfflineStore off,List<String> selected){
        this(activity,off,selected,false);
    }
    VisionSheet(MainActivity activity,OfflineStore off,List<String> selected,boolean localPreview){
        if(!(BuildConfig.DEBUG&&BuildConfig.USB_REVIEW)&&!localPreview&&!selected.isEmpty())throw new IllegalArgumentException();
        if(localPreview&&(selected.isEmpty()||selected.size()>4||!activity.previewingHome(activity.activeLibrary())))throw new IllegalArgumentException();
        link=new VisionLink(49523,BuildConfig.DEBUG&&BuildConfig.USB_REVIEW&&!selected.isEmpty());
        owner=activity;store=off;snapshot=off.current;selection=selected;
        body=new LinearLayout(owner);body.setOrientation(LinearLayout.VERTICAL);
        int pad=dp(16);body.setPadding(pad,pad,pad,pad);
        scroll=new ScrollView(owner);scroll.addView(body);
        dialog=new AlertDialog.Builder(owner).setTitle(selection.isEmpty()?"Experimental USB check":"Auto Tagger · "+owner.activeLibrary().displayName())
                .setView(scroll).setNegativeButton("Close",null).create();
        dialog.setOnDismissListener(d->close());
        dialog.show();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        body.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        if(localPreview)run("Preparing private previews on this phone",60,()->{
            List<String> skipped=new ArrayList<>();
            List<VisionFrames> prepared=VisionFrames.prepare(store,snapshot,selection,skipped);
            return ()->{batch.addAll(prepared);localReview(skipped);};
        });
        else home();
    }
    private void localReview(List<String> skipped){
        clear();
        label("Local preview · "+batch.size()+" selected");
        for(String reason:skipped)label("Skipped · "+reason);
        if(batch.isEmpty()){button("Change selection",()->owner.chooseVision(selection));return;}
        label("Nothing sent or saved. Only the frames below would be used. Video samples may miss short actions.");
        TextView total=label("");
        List<List<CheckBox>> choices=new ArrayList<>();
        Runnable refresh=()->{
            int bytes=0,frames=0;
            for(int i=0;i<batch.size();i++){
                VisionFrames item=batch.get(i);
                List<CheckBox> options=choices.get(i);
                int count=0;
                for(int n=0;n<item.frames.size();n++){
                    if(options.isEmpty()||options.get(n).isChecked()){
                        bytes+=item.frames.get(n).length;frames++;count++;
                    }
                }
                for(CheckBox option:options)option.setEnabled(count>1||!option.isChecked());
            }
            total.setText(frames+(frames==1?" JPEG preview · ":" JPEG previews · ")+((bytes+1023)/1024)+" KiB · No audio or original files");
        };
        for(VisionFrames item:batch){
            pictures(item);
            List<CheckBox> options=new ArrayList<>();
            choices.add(options);
            if(item.frames.size()==1)continue;
            label("Keep at least one sample. To remove this item, change the selection.");
            for(String position:item.labels){
                CheckBox option=new CheckBox(owner);
                option.setText("Include "+position);
                option.setContentDescription(item.original.optString("name")+" · "+position);
                option.setMinHeight(dp(48));option.setSaveEnabled(false);option.setChecked(true);
                option.setOnCheckedChangeListener((v,on)->refresh.run());
                body.addView(option);options.add(option);
            }
        }
        refresh.run();
        button("Change selection",()->owner.chooseVision(selection));
        if(BuildConfig.DEBUG&&BuildConfig.USB_REVIEW){
            label("Development test only · Check a trusted isolated runner. A separate confirmation is required before sending.");
            button("Check USB runner",()->{
                // Freeze only the visible approved JPEG references, in display order.
                List<VisionFrames> picked=new ArrayList<>();
                for(int i=0;i<batch.size();i++){
                    VisionFrames src=batch.get(i);
                    List<CheckBox> options=choices.get(i);
                    VisionFrames dst=new VisionFrames(src.id,src.original);
                    for(int n=0;n<src.frames.size();n++){
                        if(options.isEmpty()||options.get(n).isChecked()){
                            dst.frames.add(src.frames.get(n));
                            dst.labels.add(src.labels.get(n));
                        }
                    }
                    if(dst.frames.isEmpty())return;
                    picked.add(dst);
                }
                batch.clear();batch.addAll(picked);
                home();
            });
        }else{
            label("AI suggestions unavailable · This build cannot send media or run a model. Close to discard previews.");
        }
    }
    private int dp(int n){return Math.round(n*owner.getResources().getDisplayMetrics().density);}
    private void clear(){body.removeAllViews();scroll.scrollTo(0,0);}
    private TextView label(String message){
        TextView t=new TextView(owner);t.setText(message);t.setTextSize(16);
        t.setPadding(0,dp(6),0,dp(6));body.addView(t);return t;
    }
    private void button(String title,Runnable click){
        Button b=new Button(owner);b.setText(title);b.setAllCaps(false);b.setMinHeight(dp(48));
        b.setOnClickListener(v->{if(active())click.run();else close();});body.addView(b);
    }
    private boolean active(){return !closed&&dialog.isShowing()&&owner.visionCurrent(store,snapshot,selection);}
    private void home(){
        clear();
        label("USB · One session · No background access");
        if(!batch.isEmpty()){
            int kept=0;
            for(VisionFrames row:batch)kept+=row.frames.size();
            label("Prepared on phone · "+kept+" JPEG"+(kept==1?"":"s")+" · Nothing sent");
        }
        label("Start the isolated WingShelf runner on a trusted PC. Enter its private invitation. Pairing checks local vision models before any other action.");
        if(selection.isEmpty())label("Connection check only. No media, file names or prompts will be sent. Close to disconnect. Never enable USB debugging for an unknown computer.");
        dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        EditText pin=new EditText(owner);
        pin.setContentDescription("USB invitation");pin.setHint("One-time invitation");pin.setSingleLine();
        pin.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pin.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        pin.setSaveEnabled(false);body.addView(pin);
        button("Connect and check models",()->{
            String code=pin.getText().toString().trim();pin.setText("");
            if(!code.matches("[0-9A-Za-z_-]{64}")){pin.setError("Enter the full 64-character invitation.");return;}
            run("Verifying PC and model policy",65,()->{
                KeyPairGenerator keys=KeyPairGenerator.getInstance("EC","AndroidKeyStore");
                keys.initialize(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY)
                    .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_NONE).build());
                keys.generateKeyPair();
                KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
                try{
                    JSONArray list=link.pair(code,(PrivateKey)store.getKey(alias,null),(X509Certificate)store.getCertificate(alias));
                    return ()->models(list);
                }finally{store.deleteEntry(alias);}
            });
        });
        button("Libraries",()->{close();owner.librariesFromAi(owner.activeLibrary());});
    }
    private void models(JSONArray list){
        clear();label("Connected · USB · Temporary session");
        if(list.length()==0){label("No eligible vision model. Check the installed digest, local-only policy and vision support. Text-only models cannot analyze images.");return;}
        label("Choose a vision model to check availability. The runner may load it into PC memory. No images or prompts are sent during this check.");
        for(int i=0;i<list.length();i++){
            JSONObject choice=list.optJSONObject(i);
            String title=choice.optString("name")+" · "+choice.optString("digest").substring(0,12);
            button(title,()->{
                provenance=title;
                run("Checking availability · "+title,215,()->{
                    link.load(choice);
                    return ()->{
                        if(selection.isEmpty()){
                            clear();label(title+" available. No image or prompt sent.");
                            label("The runner accepted the selection. This check does not verify inference or image quality.");
                            new Thread(link::close).start();
                        }
                        else if(!batch.isEmpty())preview();
                        else run("Preparing private previews on this phone",60,()->{
                            List<VisionFrames> prepared=VisionFrames.prepare(store,snapshot,selection);
                            return ()->{batch.addAll(prepared);preview();};
                        });
                    };
                });
            });
        }
    }
    private void pictures(VisionFrames row){
        label(row.original.optString("name"));
        LinearLayout strip=new LinearLayout(owner);body.addView(strip);
        for(int i=0;i<row.frames.size();i++){
            byte[] data=row.frames.get(i);
            ImageView image=new ImageView(owner);
            image.setImageBitmap(BitmapFactory.decodeByteArray(data,0,data.length));
            image.setContentDescription(row.labels.get(i));
            strip.addView(image,new LinearLayout.LayoutParams(0,dp(108),1));
        }
        label(String.join("   ·   ",row.labels));
    }
    private void preview(){
        if(!(BuildConfig.DEBUG&&BuildConfig.USB_REVIEW)){close();return;}
        clear();label("Review before sending · "+provenance);
        int bytes=0;
        for(VisionFrames item:batch){pictures(item);for(byte[] b:item.frames)bytes+=b.length;}
        if(BuildConfig.DEBUG)label("Development build · The test service may return simulated suggestions.");
        label("Only these JPEG previews ("+((bytes+1023)/1024)+" KiB) go to the paired PC. No originals, audio, filenames or tags. Samples can miss events. Review results before saving.");
        button("Send "+batch.size()+" selected to this PC",()->analyze(0));
    }
    private void analyze(int n){
        if(!(BuildConfig.DEBUG&&BuildConfig.USB_REVIEW)){close();return;}
        if(n==batch.size()){new Thread(link::close).start();review();return;}
        VisionFrames sample=batch.get(n);
        run("Analyzing "+(n+1)+" of "+batch.size()+" · "+provenance,160,()->{
            JSONObject result=submitReviewed(sample);
            return ()->{sample.proposal=result;analyze(n+1);};
        });
    }
    // Keep the transport call outside compiler-generated lambdas. javac may retain
    // a synthetic method for a lambda even when its enclosing branch is unreachable.
    private JSONObject submitReviewed(VisionFrames sample)throws Exception{
        if(BuildConfig.DEBUG&&BuildConfig.USB_REVIEW&&!closed)return link.analyze(sample.frames);
        throw new java.io.IOException("Media review is unavailable");
    }
    private interface Work{Runnable perform()throws Exception;}
    private void run(String title,int seconds,Work work){
        clear();int ticket=++generation;
        label(title);body.addView(new ProgressBar(owner));
        TextView timer=label("");long then=SystemClock.elapsedRealtime();
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setText("Cancel");
        ui.post(new Runnable(){public void run(){
            if(ticket!=generation||closed)return;
            long elapsed=(SystemClock.elapsedRealtime()-then)/1000;
            if(elapsed>=seconds){fail(title+" timed out.");return;}
            timer.setText(elapsed+" s elapsed · "+seconds+" s limit");
            ui.postDelayed(this,1000);
        }});
        worker.execute(()->{
            try{
                Runnable next=work.perform();
                ui.post(()->{
                    if(closed||ticket!=generation)return;
                    if(!active()){close();return;}
                    generation++;
                    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setText("Close");
                    next.run();
                });
            }catch(Exception e){
                ui.post(()->{if(!closed&&ticket==generation){
                    if(title.startsWith("Preparing private")){
                        generation++;clear();label("Preview unavailable. Check that each original is accessible and supported. Nothing was sent or saved.");
                        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setText("Close");
                        if(owner.previewingHome(owner.activeLibrary()))button("Change selection",()->owner.chooseVision(selection));
                    }else fail(title+" failed. Check the isolated Linux runner, invitation, eligible model and PC memory.");
                }});
            }
        });
    }
    private void fail(String reason){
        generation++;new Thread(link::close).start();worker.shutdownNow();
        clear();label(reason+" Nothing saved. Reopen with a new invitation to retry.");
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setText("Close");
        for(VisionFrames f:batch)if(f.proposal!=null){button("Review completed items",this::review);break;}
    }
    private final class Field {
        final CheckBox use;final EditText value;
        final TextView original;
        void show(boolean on){
            int state=on?View.VISIBLE:View.GONE;
            original.setVisibility(state);use.setVisibility(state);value.setVisibility(state);
        }
        Field(String title,String current,String suggestion,boolean merge){
            original=label("Current "+title+" · "+(current.isEmpty()?"—":current));
            use=new CheckBox(owner);use.setText((merge?"Merge ":"Replace ")+title);
            use.setMinHeight(dp(48));use.setChecked(merge&&!suggestion.isEmpty());body.addView(use);
            value=new EditText(owner);value.setText(suggestion);value.setHint(title);
            value.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
            value.setMinHeight(dp(48));value.setContentDescription("Suggested "+title);value.setSaveEnabled(false);body.addView(value);
        }
    }
    private interface Edit{void collect(Map<String,JSONObject> changes)throws Exception;}
    private void review(){
        if(!(BuildConfig.DEBUG&&BuildConfig.USB_REVIEW)||!active())return;
        clear();label("Review · "+provenance+" · Nothing saved");
        label("Vision · USB test bridge · Selected model only. This protocol does not attest runtime identity. Test suggestions may be simulated.");
        label("Include each item explicitly. Tags merge. Titles and descriptions are opt-in.");
        List<Edit> edits=new ArrayList<>();
        for(VisionFrames item:batch){
            if(item.proposal==null)continue;
            pictures(item);
            CheckBox include=new CheckBox(owner);include.setMinHeight(dp(48));include.setText("Include "+item.original.optString("name"));body.addView(include);
            Field tags=new Field("tags",join(item.original.optJSONArray("tags")),join(item.proposal.optJSONArray("tags")),true);
            Button more=new Button(owner);more.setAllCaps(false);more.setMinHeight(dp(48));
            more.setText("Edit title and description");body.addView(more);
            Field title=new Field("title",item.original.optString("name"),item.proposal.optString("title"),false);
            Field desc=new Field("description",item.original.optString("annotation"),item.proposal.optString("description"),false);
            title.show(false);desc.show(false);
            more.setOnClickListener(v->{
                boolean expand=title.use.getVisibility()!=View.VISIBLE;
                title.show(expand);desc.show(expand);
                more.setText(expand?"Collapse title and description":
                    title.use.isChecked()||desc.use.isChecked()?"Review selected text changes":"Edit title and description");
            });
            edits.add(changes->{
                if(!include.isChecked())return;
                JSONObject patch=new JSONObject();
                if(tags.use.isChecked()){
                    JSONArray names=new JSONArray();
                    for(String name:tags.value.getText().toString().split(",",-1)){
                        VisionLink.require(!name.trim().isEmpty());names.put(name.trim());
                    }
                    patch.put("tags",names);
                }
                if(title.use.isChecked())patch.put("name",title.value.getText().toString().trim());
                if(desc.use.isChecked())patch.put("annotation",desc.value.getText().toString().trim());
                VisionLink.require(patch.length()>0);
                for(Iterator<String> keys=patch.keys();keys.hasNext();){String k=keys.next();InlineEdit.validateType(k,patch.get(k),true);}
                changes.put(item.id,patch);
            });
        }
        button("Review changes",()->{
            Map<String,JSONObject> changes=new LinkedHashMap<>();
            StringBuilder summary=new StringBuilder();
            try{
                for(Edit e:edits)e.collect(changes);
                VisionLink.require(!changes.isEmpty());
                for(VisionFrames f:batch)if(changes.containsKey(f.id)){
                    JSONObject patch=changes.get(f.id);
                    summary.append(f.original.optString("name")).append("\n");
                    if(patch.has("tags"))summary.append("+ Tags · ").append(join(patch.getJSONArray("tags"))).append("\n");
                    if(patch.has("name"))summary.append("Title → ").append(patch.getString("name")).append("\n");
                    if(patch.has("annotation"))summary.append("Description → ").append(patch.getString("annotation")).append("\n");
                    summary.append("\n");
                }
            }catch(Exception bad){Toast.makeText(owner,"Include items and check the selected fields.",Toast.LENGTH_LONG).show();return;}
            confirm=new AlertDialog.Builder(owner).setTitle("Apply to "+changes.size()+" on this device?")
                .setMessage(summary+"Undo before another edit. Originals stay unchanged.")
                .setNegativeButton("Back",null).setPositiveButton("Apply",(d,w)->{
                    if(active())owner.applyVision(store,snapshot,selection,changes);
                    close();
                }).create();
            confirm.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            confirm.show();
        });
    }
    private static String join(JSONArray array){
        List<String> names=new ArrayList<>();
        if(array!=null)for(int i=0;i<array.length();i++)names.add(array.optString(i));
        return String.join(", ",names);
    }
    void close(){
        if(closed)return;
        closed=true;generation++;ui.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        if(confirm!=null)confirm.dismiss();
        dialog.dismiss();body.removeAllViews();batch.clear();
        new Thread(link::close).start();
    }
}
