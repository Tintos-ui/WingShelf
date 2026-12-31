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
    private final LinearLayout panel;
    private final AlertDialog dialog;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private SyncClient.Cancel active;
    private JSONObject model;
    private String transcript="";
    private String draft="";

    LocalAiDialog(MainActivity activity,String mediaId) {
        owner=activity;
        bound=activity.activeLibrary();
        id=mediaId;
        panel=new LinearLayout(owner);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad=dp(18);
        panel.setPadding(pad,pad,pad,pad);
        ScrollView scroll=new ScrollView(owner);
        scroll.addView(panel);
        dialog=new AlertDialog.Builder(owner).setTitle("Local AI · "+bound.displayName())
            .setView(scroll).setNegativeButton("Close",null).create();
        dialog.setOnDismissListener(d->{cancel();worker.shutdownNow();panel.removeAllViews();transcript="";draft="";});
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
        panel.removeAllViews();
        label("Enable local AI in Connect → Devices for this phone. Use only a trusted network. LAN traffic is unencrypted. Ollama must run on the PC with cloud features disabled.");
        label(id==null?"Each message is separate. No automatic context. Closing clears this chat.":
            "Load one PC image up to 512 KiB. This may be the original file with embedded metadata. Nothing is saved to your library.");
        button("Find local models",()->request(new JSONObject().put("op","list"),(data,image)->{
            JSONArray list=data.getJSONArray("models");
            if(list.length()==0||list.length()>256){error("No approved local models. Renew access on the PC.");return;}
            label("Choose a model for this session");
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
            if(id==null)chat();
            else if(!vision)label("Choose a vision model for image suggestions.");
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
    private void error(String message){
        panel.removeAllViews();label(message);button("Try again",this::home);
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
        panel.removeAllViews();label("Waiting for the paired PC…");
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
                        code==429?"Local AI busy. Try again shortly.":code==422?"Choose another model.":
                        code==413||code==415?"Choose a JPEG or PNG preview up to 512 KiB.":
                        code==404?"Update Connect or choose an available PC preview.":
                        "Check the PC, local models and cloud-disabled Ollama service.");
                });
            }
        });
    }
    private boolean finish(SyncClient.Cancel job){
        if(active!=job||!dialog.isShowing())return false;
        handler.removeCallbacksAndMessages(null);
        active=null;
        if(!owner.importLive(bound)){close();return false;}
        panel.removeAllViews();
        return true;
    }
}
