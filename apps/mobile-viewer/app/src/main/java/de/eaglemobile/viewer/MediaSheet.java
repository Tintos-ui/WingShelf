package de.eaglemobile.viewer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.text.InputFilter;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.util.WeakHashMap;
import java.util.concurrent.Executor;
import org.json.JSONObject;

/** A single media operation stays bound to its opening library. */
abstract class MediaSheet {
    private static final WeakHashMap<Activity,Object> open=new WeakHashMap<>();
    static boolean showing(Activity owner){return open.containsKey(owner);}
    final Activity owner;
    final OfflineStore store;
    final boolean standalone;
    final Executor io;
    final Runnable saved;
    final LinearLayout body;
    final TextView message;
    final AlertDialog dialog;
    volatile boolean closed;
    boolean busy;
    String destination="";

    MediaSheet(Activity activity,OfflineStore store,boolean standalone,Executor io,Runnable saved,String title){
        this.owner=activity;this.store=store;this.standalone=standalone;this.io=io;this.saved=saved;
        ScrollView scroll=new ScrollView(activity);
        body=new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setFocusableInTouchMode(true);
        body.setPadding(dp(20),dp(10),dp(20),dp(8));
        scroll.addView(body);
        message=label("");
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        dialog=new AlertDialog.Builder(activity).setTitle(title).setView(scroll)
                .setNegativeButton("Close",null).create();
        if(dialog.getWindow()!=null)dialog.getWindow().setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
            |android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.setCanceledOnTouchOutside(false);
        Object token=new Object();
        dialog.setOnDismissListener(d->{open.remove(owner,token);closed=true;release();});
        open.put(owner,token);
        dialog.show();
        body.requestFocus();
    }
    void release(){}
    int dp(int n){return Math.round(n*owner.getResources().getDisplayMetrics().density);}
    <T extends View> T add(T view){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(6);
        body.addView(view,lp);return view;
    }
    TextView label(String text){
        TextView t=add(new TextView(owner));t.setText(text);t.setTextSize(15);return t;
    }
    EditText field(String hint,int max){
        EditText t=add(new EditText(owner));t.setHint(hint);t.setSingleLine(true);
        t.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});return t;
    }
    Button button(String text,Runnable action){
        Button b=add(new Button(owner));b.setText(text);b.setAllCaps(false);
        b.setOnClickListener(v->{if(!busy)action.run();});return b;
    }
    // During a final write Back must not imply that committed data was discarded.
    void working(boolean state,boolean write){
        busy=state;
        dialog.setCancelable(!state||!write);
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE).setEnabled(!state||!write);
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE).setText(state?"Cancel":"Close");
        for(int i=1;i<body.getChildCount();i++)body.getChildAt(i).setEnabled(!state);
    }
    void ui(Runnable task){
        owner.runOnUiThread(()->{
            if(!closed&&!owner.isFinishing()&&!owner.isDestroyed()&&dialog.isShowing())task.run();
        });
    }
    void requireActive()throws Exception{
        if(closed||owner.isDestroyed()||owner.isFinishing())throw new IOException();
        Connection c=new Connection.Store(owner).load();
        if(c==null||!store.deviceId.equals(c.deviceId)||standalone!=c.local())throw new IOException();
        destination=c.displayName();
    }
    File scratch(String extension)throws IOException{
        File dir=new File(owner.getCacheDir(),"media-tools");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException();
        File[] files=dir.listFiles();
        if(files!=null)for(File f:files)if(f.lastModified()<System.currentTimeMillis()-86400000L)f.delete();
        return File.createTempFile("preview-",extension,dir);
    }
    void saveLocal(File file,String name,String mime,JSONObject meta){
        saveLocal(file,name,mime,meta,null);
    }
    void saveLocal(File file,String name,String mime,JSONObject meta,String reviewedDigest){
        long size=file.length();
        working(true,true);message.setText("Saving to "+destination+" …");
        io.execute(()->{
            try(InputStream input=new BufferedInputStream(new FileInputStream(file))){
                requireActive();
                if(!standalone)throw new IOException();
                JSONObject row=LocalLibrary.add(store,input,name,mime,meta,size,reviewedDigest);
                ui(()->{
                    dialog.dismiss();
                    localCopySaved(file,row.optString("id"));
                });
            }catch(Exception e){
                ui(()->{
                    working(false,false);
                    if(e instanceof LocalLibrary.ChangedPreview){previewChanged();return;}
                    message.setText(e instanceof LocalLibrary.Duplicate?"This file is already in this library."
                        :"Could not save. Check the library, storage space and media format.");
                });
            }
        });
    }
    void localCopySaved(File file,String itemId){
        Toast.makeText(owner,"Saved to "+destination,Toast.LENGTH_SHORT).show();
        saved.run();
    }
    void previewChanged(){message.setText(R.string.capture_changed);}
}
