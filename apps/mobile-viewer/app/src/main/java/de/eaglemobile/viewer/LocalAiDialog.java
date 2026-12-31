package de.eaglemobile.viewer;

import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.util.Base64;
import android.view.View;
import android.widget.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/** Single-use, foreground only. No persisted transcripts and no metadata writes. */
final class LocalAiDialog {
    private final MainActivity owner;
    private final Connection bound;
    private final String id;
    private LocalAiRequest.Queue batch;
    private final ScrollView scroll;
    private String progress="";
    private final LinearLayout panel;
    private final AlertDialog dialog;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private SyncClient.Cancel active;
    private JSONObject model;
    private String transcript="";
    private String draft="";

    LocalAiDialog(MainActivity activity,String mediaId,LocalAiRequest.Queue selection) {
        batch=selection;
        owner=activity;
        bound=activity.activeLibrary();
        id=mediaId;
        panel=new LinearLayout(owner);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad=dp(18);
        panel.setPadding(pad,pad,pad,pad);
        scroll=new ScrollView(owner);
        scroll.addView(panel);
        AlertDialog.Builder builder=new AlertDialog.Builder(owner).setTitle("Local AI · "+bound.displayName())
            .setView(scroll).setNegativeButton("Close",null);
        if(id==null&&batch==null)builder.setNeutralButton("Libraries",(d,w)->owner.librariesFromAi(bound));
        dialog=builder.create();
        dialog.setOnDismissListener(d->{cancel();batch=null;worker.shutdownNow();panel.removeAllViews();scroll.scrollTo(0,0);transcript="";draft="";});
        dialog.show();
        home();
    }
    void close(){cancel();dialog.dismiss();}
    private void cancel(){
        if(active!=null)active.cancel();
        active=null;
        handler.removeCallbacksAndMessages(null);
    }
    private int dp(int value){return Math.round(value*owner.getResources().getDisplayMetrics().density);}
    private TextView label(String value){
        TextView v=new TextView(owner);
        v.setText(value);v.setTextSize(15);v.setPadding(0,dp(6),0,dp(6));panel.addView(v);
        return v;
    }
    private interface Task {void run()throws Exception;}
    private void button(String name,Task task){
        Button b=new Button(owner);
        b.setText(name);b.setAllCaps(false);
        b.setOnClickListener(v->{try{task.run();}catch(Exception e){error("Invalid selection or response.");}});
        panel.addView(b);
    }
    private void home(){
        panel.removeAllViews();scroll.scrollTo(0,0);
        if(!owner.importLive(bound)){
            if(bound.disconnected||owner.authInvalidForAi(bound)){
                label("Pairing unavailable. Open Libraries to review this connection or pair again. No files or prompts were sent.");
            }else{
                label("PC offline or local network unavailable. Reconnect to the paired PC on a trusted LAN. No requests sent.");
                button("Check connection again",this::home);
            }
            return;
        }
        label("PC library only · Cloud-enabled Ollama is unsupported. No phone files are sent. Use a trusted LAN. Connect traffic is unencrypted.\n\nAllow local AI in Connect → Devices. Find local models checks access for this library. No prompts or images are sent by that check.");
        label(batch!=null?"Review "+batch.size()+" selected PC images. Previews may contain original files and embedded metadata. Choose each image before starting analysis. Closing discards the results.":id==null?"Each message is separate. No automatic context. Closing clears this chat.":
            "Load one PC image up to 512 KiB. This may be the original file with embedded metadata. Nothing is saved to your library.");
        button("Find local models",()->request(new JSONObject().put("op","list"),(data,image)->{
            JSONArray list=data.getJSONArray("models");
            if(list.length()==0||list.length()>256){error("No approved local models. Renew access on the PC.");return;}
            label("Access confirmed for this PC library · "+list.length()+" approved. Select a model to check its capabilities.");
            for(int i=0;i<list.length();i++){
                JSONObject option=LocalAiRequest.inspect(list.getJSONObject(i));
                button(source(option),()->inspect(option));
            }
        }));
    }
    private String source(JSONObject value){
        return value.optString("name")+" · "+value.optString("digest").substring(0,12);
    }
    private void inspect(JSONObject option)throws Exception{
        request(option,(data,image)->{
            model=option;
            boolean vision=data.getBoolean("vision");
            label(source(model)+(vision?" · Text and vision":" · Text only"));
            if(id==null&&batch==null)chat();
            else if(!vision)label("Choose a vision model for image suggestions.");
            else if(batch!=null)button("Review selected images",this::loadNext);
            else button("Load PC image",()->request(LocalAiRequest.preview(id),this::preview));
            button("Change model",this::home);
        });
    }
    private void chat(){
        EditText input=new EditText(owner);
        input.setHint("Ask a question");input.setMaxLines(5);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4096)});
        input.setText(draft);
        panel.addView(input);
        button("Send text to PC",()->{
            String prompt=input.getText().toString().trim();
            if(prompt.isEmpty()){input.setError("Enter a message");return;}
            draft=prompt;
            request(LocalAiRequest.chat(model,prompt),(answer,image)->{
                String reply=answer.getString("text");
                if(reply.length()>16384)throw new IllegalArgumentException();
                draft="";
                String turn="You\n"+prompt+"\n\n"+source(model)+"\n"+reply;
                transcript=turn+(turn.length()+transcript.length()<32000?"\n\n"+transcript:"");
                label(source(model)+" · Each message is separate");
                chat();
                button("Change model",this::home);
            });
        });
        if(!transcript.isEmpty()){
            button("Clear chat",()->{transcript="";draft="";home();});
            label(transcript).setTextIsSelectable(true);
        }
    }
    private void preview(JSONObject data,Bitmap bitmap)throws Exception{
        final String revision=data.getString("revision");
        ImageView image=new ImageView(owner);
        image.setImageBitmap(bitmap);image.setAdjustViewBounds(true);image.setMaxHeight(dp(240));
        image.setContentDescription("Selected PC preview");panel.addView(image);
        label("Item "+id+" · "+source(model));
        label("Allow local Ollama to read this "+(data.getBoolean("original")?"original image":"thumbnail")+", including any embedded metadata? Only this item ID and preview confirmation go back to the PC.");
        button("Analyze this image",()->request(LocalAiRequest.suggest(model,id,revision),(result,unused)->{
            label("Suggestions · "+source(model)+" · "+id);
            label("Review for errors. Select text to copy into the editor. No changes have been saved.");
            label("Title\n"+result.optString("title","—")).setTextIsSelectable(true);
            label("Description\n"+result.optString("description","—")).setTextIsSelectable(true);
            JSONArray tags=result.getJSONArray("tags");
            StringBuilder keywords=new StringBuilder();
            for(int i=0;i<tags.length();i++){
                if(i>0)keywords.append(", ");
                keywords.append(tags.getString(i));
            }
            label("Tags\n"+keywords).setTextIsSelectable(true);
            button("Start again",this::home);
        }));
        button("Back",this::home);
    }
    private void loadNext()throws Exception{
        int i=batch.pending();
        if(i<0){summary();return;}
        progress="Preview "+(i+1)+" of "+batch.size()+" · "+batch.id(i);
        request(LocalAiRequest.preview(batch.id(i)),(data,bitmap)->{
            String revision=data.getString("revision");
            label(progress+"\n"+source(model));
            ImageView image=new ImageView(owner);
            image.setImageBitmap(bitmap);image.setAdjustViewBounds(true);image.setMaxHeight(dp(210));
            image.setContentDescription("PC preview "+batch.id(i));panel.addView(image);
            label("Include this "+(data.getBoolean("original")?"original image":"thumbnail")+
                " with embedded metadata for local Ollama? Analysis starts only after final confirmation.");
            button("Include image",()->{batch.review(i,revision);loadNext();});
            button("Skip image",()->{batch.skip(i);loadNext();});
        });
    }
    private void summary(){
        panel.removeAllViews();scroll.scrollTo(0,0);
        progress="";
        if(batch.count()>0){
            label("Ready for "+source(model)+" · "+batch.count()+" approved");
            for(int i=0;i<batch.size();i++)if(batch.approved(i))label("Include · "+batch.id(i));
            button("Analyze approved images",this::analyzeNext);
            button("Review again",()->{batch.pause();loadNext();});
        }else label("Review suggestions · No changes saved");
        showResults();
    }
    private void showResults(){
        boolean any=false;
        for(int i=0;i<batch.size();i++)if(batch.result(i)!=null){
            if(!any)label("Check each suggestion. Select text to copy to the editor.");
            any=true;
            label(batch.result(i)).setTextIsSelectable(true);
        }
        if(!any&&batch.pending()<0&&batch.count()==0)label("All images skipped.");
    }
    private void analyzeNext()throws Exception{
        int i=batch.next();
        if(i<0){summary();return;}
        progress="Analyzing "+batch.id(i)+" · "+batch.count()+" remaining";
        request(batch.request(model),(data,unused)->{
            JSONArray tags=data.getJSONArray("tags");
            StringBuilder text=new StringBuilder(batch.id(i)).append(" · ").append(source(model))
                .append("\nTitle\n").append(data.optString("title","—"))
                .append("\nDescription\n").append(data.optString("description","—")).append("\nTags\n");
            for(int n=0;n<tags.length();n++){
                if(n>0)text.append(", ");
                text.append(tags.getString(n));
            }
            if(text.length()>16384)throw new IllegalArgumentException();
            batch.complete(i,text.toString());
            analyzeNext();
        });
    }
    private void error(String message){
        panel.removeAllViews();scroll.scrollTo(0,0);label(message);
        if(batch!=null&&!progress.isEmpty()){
            int failed=batch.pending();
            label(progress+" · Unfinished images need fresh approval.");
            batch.pause();progress="";
            button("Retry review",this::loadNext);
            if(failed>=0)button("Skip unavailable image",()->{batch.omit(failed);loadNext();});
            button("Change model",this::home);
            showResults();
        }else button("Try again",this::home);
    }
    private interface Result{void show(JSONObject data,Bitmap bitmap)throws Exception;}
    private static Bitmap decode(String encoded){
        byte[] bytes=Base64.decode(encoded,Base64.NO_WRAP);
        BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(bytes,0,bytes.length,opts);
        if(opts.outWidth<1||opts.outHeight<1||opts.outWidth>4096||opts.outHeight>4096||
            (long)opts.outWidth*opts.outHeight>4194304L||
            !("image/jpeg".equals(opts.outMimeType)||"image/png".equals(opts.outMimeType)))throw new IllegalArgumentException();
        opts.inJustDecodeBounds=false;opts.inSampleSize=1;
        while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>768)opts.inSampleSize*=2;
        Bitmap bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.length,opts);
        if(bitmap==null)throw new IllegalArgumentException();
        return bitmap;
    }
    private void request(JSONObject input,Result result){
        if(active!=null)return;
        if(!owner.importLive(bound)){error("PC offline. Check the paired library and local network.");return;}
        SyncClient.Cancel job=new SyncClient.Cancel();
        active=job;
        panel.removeAllViews();scroll.scrollTo(0,0);label(progress.isEmpty()?"Waiting for the paired PC…":progress);
        button("Cancel",()->{cancel();error("Cancelled.");});
        handler.postDelayed(()->{if(active==job){cancel();error("The PC did not respond in time.");}},40000);
        worker.execute(()->{
            try{
                job.check();
                JSONObject response=new SyncClient.WebTransport(bound).post("/api/mobile/sync/local-ai",input,750000,job);
                Bitmap image="preview".equals(input.optString("op"))?decode(response.getString("poster")):null;
                job.check();
                handler.post(()->{
                    if(!finish(job))return;
                    try{result.show(response,image);}catch(Exception e){error("Unsupported response.");}
                });
            }catch(Exception e){
                int code=e instanceof Connection.HttpError?((Connection.HttpError)e).status:0;
                handler.post(()->{
                    if(!finish(job))return;
                    error(code==401?"Pair this device again.":code==403?"Allow local AI for this device in Connect.":
                        code==409?"Model, library or preview changed. Check again.":
                        code==503?"Local-only execution could not be verified. Check the PC service and its cloud policy. Cloud-enabled Ollama is unsupported. No cloud fallback.":
                        code==429?"Local AI busy. Try again shortly.":code==422?"Choose another model.":
                        code==413||code==415?"Choose a JPEG or PNG preview up to 512 KiB.":
                        code==404?"Update Connect or choose an available PC preview.":
                        "PC service unavailable. Check Connect and local-only model access.");
                });
            }
        });
    }
    private boolean finish(SyncClient.Cancel job){
        if(active!=job||!dialog.isShowing())return false;
        handler.removeCallbacksAndMessages(null);
        active=null;
        if(!owner.importLive(bound)){close();return false;}
        panel.removeAllViews();scroll.scrollTo(0,0);
        return true;
    }
}
