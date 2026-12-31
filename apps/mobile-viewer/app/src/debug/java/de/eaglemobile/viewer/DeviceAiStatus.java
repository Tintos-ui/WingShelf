package de.eaglemobile.viewer;

import android.app.AlertDialog;
import android.content.*;
import android.graphics.Bitmap;
import android.os.*;
import android.widget.*;
import java.nio.ByteBuffer;
import java.util.Arrays;

/** Debug-only consent rehearsal. There is deliberately no file or endpoint parameter. */
final class DeviceAiStatus {
    static android.app.Dialog openLab(MainActivity owner){return TaggerLab.open(owner);}
    private final MainActivity owner;
    private final Connection library;
    private final AlertDialog dialog;
    private final LinearLayout panel;
    private final ScrollView scroll;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private ServiceConnection bound;
    private int epoch;
    static final java.util.concurrent.atomic.AtomicInteger dispatches=new java.util.concurrent.atomic.AtomicInteger();

    DeviceAiStatus(MainActivity activity){
        owner=activity;
        library=owner.activeLibrary();
        panel=new LinearLayout(owner);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad=owner.dp(18);
        panel.setPadding(pad,pad,pad,pad);
        scroll=new ScrollView(owner);
        scroll.addView(panel);
        dialog=new AlertDialog.Builder(owner).setTitle("Local AI · Not paired")
            .setView(scroll).setNegativeButton("Close",null).create();
        dialog.setOnDismissListener(d->cancel());
        dialog.show();
        home("Independent PC pairing is unavailable. No library files are sent.");
    }
    void close(){cancel();dialog.dismiss();}
    private void cancel(){
        epoch++;
        ui.removeCallbacksAndMessages(null);
        if(bound!=null){owner.unbindService(bound);bound=null;}
    }
    private boolean active(int ticket){
        return ticket==epoch&&dialog.isShowing()&&!owner.isFinishing()&&!owner.isDestroyed()
            &&library==owner.activeLibrary()&&library.local();
    }
    private void page(String text){
        panel.removeAllViews();
        scroll.scrollTo(0,0);
        TextView label=new TextView(owner);
        label.setTextSize(16);
        label.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        label.setText(text);
        panel.addView(label);
    }
    private void action(String name,Runnable task){
        int ticket=epoch;
        Button button=new Button(owner);
        button.setAllCaps(false);
        button.setText(name);
        button.setOnClickListener(v->{if(active(ticket))task.run();});
        panel.addView(button);
    }
    private void home(String status){
        cancel();
        page(status+"\n\nDebug test only · Compare a generated color sample in an isolated Android process. No network or AI model.");
        action("Review sample",this::review);
    }
    private void review(){
        cancel();
        byte[] reviewed=SampleService.sample();
        page("Sample.rgba · 2 × 1 · 8 bytes\nOnly these two pixels will go to the test process on this device. No edits or saved results.");
        Bitmap pixels=Bitmap.createBitmap(2,1,Bitmap.Config.ARGB_8888);
        pixels.copyPixelsFromBuffer(ByteBuffer.wrap(reviewed));
        ImageView preview=new ImageView(owner);
        preview.setImageBitmap(pixels);
        preview.setContentDescription("Red and blue test pixels");
        panel.addView(preview,-1,owner.dp(88));
        action("Run sample once",()->start(reviewed));
        action("Cancel review",()->home("Review cancelled. Nothing sent."));
    }
    private void start(byte[] reviewed){
        cancel();
        final int ticket=epoch;
        page("Preparing the isolated sample test…");
        action("Cancel test",()->home("Test cancelled. Results discarded."));
        String failed="Test unavailable. No fallback connection.";
        ui.postDelayed(()->{if(active(ticket))home(failed);},10000);
        // Rehearse revocation before dispatch without slowing any production code.
        ui.postDelayed(()->{
            if(!active(ticket))return;
            ServiceConnection link=new ServiceConnection(){
                public void onServiceConnected(ComponentName name,IBinder binder){
                    if(!active(ticket))return;
                    Message m=Message.obtain(null,1,ticket,0);
                    m.getData().putByteArray("rgba",reviewed);
                    m.replyTo=new Messenger(new Handler(Looper.getMainLooper(),r->{
                        if(active(ticket)){
                            boolean ok=r.what==2&&r.arg1==ticket&&r.sendingUid==r.arg2
                                &&r.sendingUid!=android.os.Process.myUid()
                                &&Arrays.equals(reviewed,r.getData().getByteArray("rgba"));
                            home(ok?"Verified 8 bytes in a separate Android process.":failed);
                        }
                        return true;
                    }));
                    try{dispatches.incrementAndGet();new Messenger(binder).send(m);}catch(RemoteException e){home(failed);}
                }
                public void onServiceDisconnected(ComponentName name){if(active(ticket))home(failed);}
            };
            try{
                if(owner.bindService(new Intent(owner,SampleService.class),link,Context.BIND_AUTO_CREATE))bound=link;
                else{owner.unbindService(link);home(failed);}
            }catch(SecurityException|IllegalArgumentException e){home(failed);}
        },3500);
    }
}
