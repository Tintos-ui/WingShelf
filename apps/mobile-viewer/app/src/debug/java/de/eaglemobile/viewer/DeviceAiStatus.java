package de.eaglemobile.viewer;

import android.app.AlertDialog;
import android.content.*;
import android.graphics.Bitmap;
import android.os.*;
import android.widget.*;
import java.nio.ByteBuffer;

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
    private RunnerLink runner;
    private AiReviewGrant grant;
    static final java.util.concurrent.atomic.AtomicInteger dispatches=new java.util.concurrent.atomic.AtomicInteger();

    DeviceAiStatus(MainActivity activity){
        owner=activity;
        library=owner.activeLibrary();
        if(!labEnabled){
            panel=null;
            scroll=null;
            dialog=DeviceAiInfo.open(owner);
            return;
        }
        panel=new LinearLayout(owner);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad=owner.dp(18);
        panel.setPadding(pad,pad,pad,pad);
        scroll=new ScrollView(owner);
        scroll.addView(panel);
        dialog=new AlertDialog.Builder(owner).setTitle("Local AI · Not paired")
            .setView(scroll).setNeutralButton("Libraries",(d,w)->owner.librariesFromAi(library))
            .setNegativeButton("Close",null).create();
        dialog.setOnDismissListener(d->cancel());
        dialog.show();
        home(BuildConfig.USB_REVIEW?"USB setup is available separately. No files sent.":"Independent PC pairing is unavailable. No library files are sent.");
    }
    void close(){cancel();dialog.dismiss();}
    private void cancel(){
        epoch++;
        if(runner!=null){runner.close();runner=null;}
        if(grant!=null){grant.cancel();grant=null;}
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
        page(library.displayName()+" · "+status+"\n\nDebug test only · Compare a generated color sample in an isolated Android process. No AI model. Pairing contacts only the emulator test runner.");
        if(BuildConfig.USB_REVIEW&&android.os.Build.VERSION.SDK_INT>=29)
            action("USB connection test",()->{close();owner.openVisionSetup(library);});
        action("Review sample",this::review);
        if(labEnabled){
            if(RunnerLink.known(owner,library.deviceId)){
                action("Reconnect test runner",()->connectRunner(null));
                action("Forget test runner",()->home(RunnerLink.forget(owner,library.deviceId)?
                    "Removed the local key and peer.":"Reset failed. Retry before pairing."));
            }else action("Pair test runner",this::pairRunner);
        }
    }
    static boolean labEnabled;
    private void pairRunner(){
        cancel();
        int ticket=epoch;
        page("Enter the disposable test invitation from the runner. No files or model.");
        EditText entry=new EditText(owner);
        entry.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        entry.setSaveEnabled(false);
        entry.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        entry.setContentDescription("Test invitation");
        panel.addView(entry);
        action("Check invitation",()->{
            String code=entry.getText().toString();
            entry.setText("");
            if(!code.matches("[0-9]{4,5}:[a-f0-9]{64}:[a-f0-9]{32}")){home("Invalid invitation.");return;}
            page("Compare the full SHA-256 fingerprint with the test runner before connecting.\n"+code.split(":")[1]);
            action("Fingerprint matches",()->connectRunner(code));
            action("Cancel transfer",()->home("Cancelled."));
        });
        action("Cancel transfer",()->home("Cancelled."));
    }
    private void connectRunner(String invitation){
        cancel();
        int ticket=epoch;
        RunnerLink link=new RunnerLink(owner,library,invitation==null);
        runner=link;
        page("Checking disposable test runner via mutual TLS. No media sent.");
        Runnable abort=()->home("Test permission revoked.");
        action("Cancel transfer",abort);
        Runnable fail=()->ui.post(()->{if(active(ticket))home("Pairing rejected or connection lost. No fallback.");});
        ui.postDelayed(()->{if(active(ticket))home("Test permission expired.");},45000);
        link.negotiate(invitation,()->ui.post(()->{
            if(!active(ticket))return;
            page("Test peer verified via mutual TLS. Allow this library only? No model.");
            action("Confirm test peer",()->{
                page("Review: two generated pixels, red and blue, RGBA. One transfer for "+library.displayName()+". No library files.");
                action("Send eight bytes once",()->{
                    page("Checking receipt…");
                    action("Cancel transfer",abort);
                    link.send(owner.activeLibrary(),()->ui.post(()->{
                        if(!active(ticket))return;
                        page("TLS 1.3 confirmed · isolated test runner returned the exact sample digest. No model.");
                        if(invitation!=null)action("Remember test peer for 5 minutes",()->home(
                            link.remember()?"Peer saved for this library. Sending always needs a new review.":"Unable to save this peer."));
                        action("Revoke test grant",abort);
                    }),fail);
                });
                action("Cancel transfer",abort);
            });
            action("Cancel transfer",abort);
        }),fail);
    }
    private void review(){
        cancel();
        final int ticket=epoch;
        byte[] reviewed=SampleService.sample();
        grant=new AiReviewGrant(library,reviewed,SystemClock.elapsedRealtime());
        page("Checking the isolated test service… No pixels sent.");
        action("Disconnect",()->home("Disconnected."));
        String failed="Test unavailable. No fallback connection.";
        Runnable timeout=()->{if(active(ticket))home(failed);};
        ui.postDelayed(timeout,10000);
        ServiceConnection link=new ServiceConnection(){
            public void onServiceConnected(ComponentName name,IBinder binder){
                if(!active(ticket))return;
                if(!name.equals(new ComponentName(owner,SampleService.class))||!binder.isBinderAlive()){
                    home(failed);return;
                }
                Messenger service=new Messenger(binder);
                Messenger client=new Messenger(new Handler(Looper.getMainLooper(),r->{
                    if(!active(ticket))return true;
                    try{
                        String nonce=r.getData().getString("grant");
                        if(Build.VERSION.SDK_INT<35||!android.os.Process.isIsolatedUid(r.sendingUid))throw new IllegalStateException();
                        if(r.what==SampleService.READY){
                            grant.verify(owner.activeLibrary(),r.sendingUid,nonce,SystemClock.elapsedRealtime());
                            ui.removeCallbacks(timeout);
                            ui.postDelayed(timeout,60000);
                            showSample(reviewed,service,inbox,r.sendingUid,ticket,failed);
                        }else if(r.what==SampleService.RESULT){
                            grant.accept(owner.activeLibrary(),r.sendingUid,nonce,r.getData().getByteArray("rgba"),SystemClock.elapsedRealtime());
                            String tags=r.getData().getString("tags");
                            if(!"red, blue".equals(tags))throw new IllegalStateException();
                            suggestions(tags);
                        }else throw new IllegalStateException();
                    }catch(RuntimeException invalid){home(failed);}
                    return true;
                }));
                inbox=client;
                Message hello=Message.obtain(null,SampleService.HELLO);
                hello.replyTo=client;
                hello.getData().putString("grant",grant.nonce);
                try{service.send(hello);}catch(RemoteException e){home(failed);}
            }
            private Messenger inbox;
            public void onServiceDisconnected(ComponentName name){if(active(ticket))home(failed);}
            public void onBindingDied(ComponentName name){onServiceDisconnected(name);}
            public void onNullBinding(ComponentName name){onServiceDisconnected(name);}
        };
        try{
            if(owner.bindService(new Intent(owner,SampleService.class),link,Context.BIND_AUTO_CREATE))bound=link;
            else{owner.unbindService(link);home(failed);}
        }catch(SecurityException|IllegalArgumentException e){home(failed);}
    }
    private void showSample(byte[] bytes,Messenger service,Messenger client,int uid,int ticket,String failed){
        page("Sample.rgba · 2 × 1 · 8 bytes\nAndroid test service connected · "+library.displayName()+
            "\nOnly these generated pixels will be sent once. No PC, AI model or library writes.");
        Bitmap pixels=Bitmap.createBitmap(2,1,Bitmap.Config.ARGB_8888);
        pixels.copyPixelsFromBuffer(ByteBuffer.wrap(bytes));
        ImageView preview=new ImageView(owner);
        preview.setImageBitmap(pixels);
        preview.setContentDescription("Red and blue test pixels");
        panel.addView(preview,-1,owner.dp(88));
        action("Run sample once",()->{
            page("Preparing the isolated sample test…");
            action("Cancel test",()->home("Test cancelled. Results discarded."));
            ui.postDelayed(()->{
                if(!active(ticket))return;
                try{
                    Message m=Message.obtain(null,SampleService.SAMPLE);
                    m.replyTo=client;
                    m.getData().putString("grant",grant.nonce);
                    m.getData().putByteArray("rgba",bytes);
                    grant.send(owner.activeLibrary(),uid,grant.nonce,bytes,SystemClock.elapsedRealtime());
                    dispatches.incrementAndGet();
                    service.send(m);
                }catch(RemoteException|IllegalStateException e){home(failed);}
            },3500);
        });
        action("Cancel review",()->home("Review cancelled. Nothing sent."));
    }
    private void suggestions(String tags){
        cancel();
        page("Verified 8 bytes in a separate Android process.\nColor probe · No model. Edit the sample only. Existing tag: Sample.");
        EditText edit=new EditText(owner);
        edit.setText(tags);
        edit.setContentDescription("Sample tags to merge");
        edit.setSingleLine(true);
        edit.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(120)});
        panel.addView(edit);
        action("Merge into sample",()->{
            java.util.Set<String> merged=new java.util.LinkedHashSet<>();
            merged.add("Sample");
            for(String raw:edit.getText().toString().split(",")){
                String tag=raw.trim();
                if(!tag.isEmpty())merged.add(tag);
            }
            if(merged.size()==1){edit.setError("Add a new tag");return;}
            cancel();
            page("Temporary tags: "+String.join(", ",merged)+"\nNo library changes.");
            action("Undo sample merge",()->suggestions(tags));
        });
        action("Discard suggestions",()->home("Suggestions discarded."));
    }
}
