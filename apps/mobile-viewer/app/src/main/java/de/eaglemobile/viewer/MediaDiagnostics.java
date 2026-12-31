package de.eaglemobile.viewer;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.DialogInterface;
import android.graphics.ImageDecoder;
import android.graphics.drawable.Animatable2;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Build;
import android.os.Bundle;
import android.os.Debug;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.DecoderCounters;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import java.util.Arrays;
import java.util.Locale;

/** Local, opt-in self-test. Only APK assets can enter this playback path. */
final class MediaDiagnostics implements Application.ActivityLifecycleCallbacks {
    private static final String[] CLIPS={"avc.mp4","hevc.mp4","vp9.webm","av1.mkv"};
    private static final String[] FORMATS={"H.264 / AAC","HEVC / AAC","VP9 / Opus","AV1 / Opus"};
    private static final String[] TYPES={"video/avc","video/hevc","video/x-vnd.on2.vp9","video/av01",
            "audio/mp4a-latm","audio/opus"};
    private static final long TIMEOUT_MS=10000;
    private final MainActivity owner;
    private final AlertDialog dialog;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final FrameLayout preview;
    private final TextView status,results;
    private final StringBuilder report=new StringBuilder();
    private ExoPlayer active;
    private Runnable stopGif;
    private String decoders="";
    private boolean closed;
    private int index;

    static void show(MainActivity activity){
        if(!activity.isFinishing()&&!activity.isDestroyed())new MediaDiagnostics(activity);
    }

    private MediaDiagnostics(MainActivity a){
        owner=a;
        ScrollView scroll=new ScrollView(a);
        LinearLayout body=new LinearLayout(a);
        body.setPadding(a.dp(20),a.dp(8),a.dp(20),a.dp(12));
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);
        status=a.label("Try four short, muted videos and a GIF. Only built-in samples are used. "
                +"Your files stay private. Results stay here unless you copy them.",15,MainActivity.TEXT);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        body.addView(status);
        preview=new FrameLayout(a){
            @Override protected void onMeasure(int width,int height){
                int h=MeasureSpec.getSize(width)*9/16;
                super.onMeasure(width,MeasureSpec.makeMeasureSpec(h,MeasureSpec.EXACTLY));
            }
        };
        preview.setVisibility(View.GONE);
        preview.setBackgroundColor(0xff101a2d);
        a.add(body,preview,12);
        results=a.label("",14,MainActivity.MUTED);
        results.setTextIsSelectable(true);
        a.add(body,results,8);
        dialog=new AlertDialog.Builder(a).setTitle("Media diagnostics").setView(scroll)
                .setPositiveButton("Run test",null).setNegativeButton("Close",null).create();
        dialog.setOnDismissListener(d->release());
        dialog.setCanceledOnTouchOutside(false);
        dialog.show();
        a.getApplication().registerActivityLifecycleCallbacks(this);
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v->start());
    }

    private void start(){
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setVisibility(View.GONE);
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE).setText("Cancel");
        status.setText("Checking available decoders…");
        report.append("WingShelf ").append(BuildConfig.VERSION_NAME).append(" · ").append(Build.MODEL)
                .append("\nAndroid ").append(Build.VERSION.RELEASE).append(" · API ").append(Build.VERSION.SDK_INT)
                .append(" · ").append(Math.round(owner.getWindowManager().getDefaultDisplay().getRefreshRate()))
                .append(" Hz\nSynthetic clips · 320 × 180 · 24 fps · muted\n");
        resources("Before");
        // Some vendors enumerate codecs lazily. Keep their binder calls off the UI thread.
        new Thread(()->{
            String list=codecList();
            ui.post(()->{if(!closed)decoders=list;});
        },"WingShelf codec list").start();
        preview.setVisibility(View.VISIBLE);
        preview.setKeepScreenOn(true);
        preview.post(this::next);
    }

    private static String codecList(){
        StringBuilder text=new StringBuilder();
        try{
            for(MediaCodecInfo codec:new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()){
                if(codec.isEncoder()||(Build.VERSION.SDK_INT>=29&&codec.isAlias()))continue;
                for(String type:codec.getSupportedTypes())if(Arrays.asList(TYPES).contains(type)){
                    text.append(type).append(" · ").append(codec.getName());
                    if(Build.VERSION.SDK_INT>=29)text.append(codec.isHardwareAccelerated()?" (HW)":
                            codec.isSoftwareOnly()?" (SW)":"");
                    text.append('\n');
                }
            }
        }catch(RuntimeException ignored){return "Codec list unavailable.";}
        return text.toString();
    }

    private void resources(String point){
        Runtime runtime=Runtime.getRuntime();
        report.append(point).append(" · Java heap ").append((runtime.totalMemory()-runtime.freeMemory())>>20)
                .append(" MiB · native heap ").append(Debug.getNativeHeapAllocatedSize()>>20).append(" MiB");
        if(Build.VERSION.SDK_INT>=29){
            try{
                int level=owner.getSystemService(PowerManager.class).getCurrentThermalStatus();
                String[] levels={"none","light","moderate","severe","critical","emergency","shutdown"};
                report.append(" · thermal ").append(level>=0&&level<levels.length?levels[level]:"unknown");
            }catch(RuntimeException ignored){report.append(" · thermal unavailable");}
        }
        report.append('\n');
    }

    private void next(){
        if(closed||!dialog.isShowing())return;
        preview.removeAllViews();
        results.setText(report.toString());
        if(index==CLIPS.length){
            status.setText("5 of 5 · GIF timing");
            if(Build.VERSION.SDK_INT>=28)testGif();
            else finish("Android GIF timing unavailable");
            return;
        }
        status.setText((index+1)+" of 5 · "+FORMATS[index]);
        report.append('\n').append(CLIPS[index]).append(" · ").append(FORMATS[index]).append('\n');
        new Probe().play();
    }

    @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
    private final class Probe implements Player.Listener,AnalyticsListener {
        private ExoPlayer player;
        private long started,first=-1;
        private String video="",audio="";
        private boolean done;
        private final Runnable timeout=()->end("Timed out");

        void play(){
            try{
                TextureView output=new TextureView(owner);
                preview.addView(output);
                started=SystemClock.elapsedRealtime();
                player=NativeVideo.engine(owner);
                active=player;
                player.addListener(this);
                player.addAnalyticsListener(this);
                player.setVolume(0f);
                player.setVideoTextureView(output);
                player.setMediaItem(MediaItem.fromUri("asset:///diagnostics/"+CLIPS[index]));
                ui.postDelayed(timeout,TIMEOUT_MS);
                player.prepare();
                player.play();
            }catch(RuntimeException failure){end("Player setup failed");}
        }
        @Override public void onVideoDecoderInitialized(EventTime t,String name,long at,long duration){video=name;}
        @Override public void onAudioDecoderInitialized(EventTime t,String name,long at,long duration){audio=name;}
        @Override public void onRenderedFirstFrame(){
            if(first<0)first=SystemClock.elapsedRealtime()-started;
        }
        @Override public void onPlayerError(PlaybackException error){end(error.getErrorCodeName());}
        @Override public void onPlaybackStateChanged(int state){
            if(state==Player.STATE_ENDED)end(null);
        }
        private void end(String error){
            if(closed||done)return;
            done=true;
            ui.removeCallbacks(timeout);
            DecoderCounters counters=player==null?null:player.getVideoDecoderCounters();
            if(counters!=null)counters.ensureUpdated();
            if(error==null){
                if(first<0||counters==null||counters.renderedOutputBufferCount<2)error="No moving video";
                else if(audio.isEmpty())error="Audio decoder unavailable";
            }
            report.append(error==null?"Played":error);
            if(first>=0)report.append(" · first frame ").append(first).append(" ms");
            if(counters!=null)report.append("\nRendered ").append(counters.renderedOutputBufferCount)
                    .append(" · dropped ").append(counters.droppedBufferCount)
                    .append(" · skipped ").append(counters.skippedOutputBufferCount);
            if(!video.isEmpty())report.append('\n').append(video);
            if(!audio.isEmpty())report.append('\n').append(audio);
            report.append('\n');
            // Release outside the player callback before allocating the next decoder.
            ui.post(()->{if(!closed){stopVideo();index++;next();}});
        }
    }

    @android.annotation.TargetApi(28)
    private void testGif(){
        try{
            ImageView image=new ImageView(owner);
            preview.addView(image);
            AnimatedImageDrawable gif=(AnimatedImageDrawable)ImageDecoder.decodeDrawable(
                    ImageDecoder.createSource(owner.getAssets(),"diagnostics/pulse.gif"));
            image.setImageDrawable(gif);
            gif.setRepeatCount(0);
            Runnable timeout=()->finish("Timed out");
            stopGif=()->{
                ui.removeCallbacks(timeout);
                gif.clearAnimationCallbacks();
                gif.stop();
                image.setImageDrawable(null);
            };
            gif.registerAnimationCallback(new Animatable2.AnimationCallback(){
                private long start;
                @Override public void onAnimationStart(Drawable d){start=SystemClock.elapsedRealtime();}
                @Override public void onAnimationEnd(Drawable d){
                    if(start==0)finish("Start callback unavailable");
                    else finish(String.format(Locale.ROOT,"%d ms for a 1500 ms loop",SystemClock.elapsedRealtime()-start));
                }
            });
            ui.postDelayed(timeout,TIMEOUT_MS);
            gif.start();
        }catch(Exception e){finish("GIF decoder unavailable");}
    }

    private void finish(String timing){
        if(closed||index!=CLIPS.length)return;
        index++;
        if(stopGif!=null){stopGif.run();stopGif=null;}
        preview.removeAllViews();
        preview.setKeepScreenOn(false);
        preview.setVisibility(View.GONE);
        report.append("\nAndroid GIF · ").append(timing).append("\n\n");
        resources("After");
        report.append("\nAvailable decoders\n").append(decoders.isEmpty()?"Unavailable":decoders);
        results.setText(report.toString());
        status.setText("Test complete. These results cover the built-in samples. Audio output was muted.");
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE).setText("Close");
        TextView copy=dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        copy.setText("Copy report");
        copy.setVisibility(View.VISIBLE);
        copy.setOnClickListener(v->{
            try{
                owner.getSystemService(ClipboardManager.class).setPrimaryClip(
                        ClipData.newPlainText("WingShelf media diagnostics",report.toString()));
                if(Build.VERSION.SDK_INT<33)Toast.makeText(owner,"Report copied",Toast.LENGTH_SHORT).show();
            }catch(RuntimeException e){Toast.makeText(owner,"Could not copy report",Toast.LENGTH_SHORT).show();}
        });
    }

    private void stopVideo(){
        ExoPlayer old=active;
        active=null;
        if(old!=null)old.release();
    }

    private void release(){
        if(closed)return;
        closed=true;
        owner.getApplication().unregisterActivityLifecycleCallbacks(this);
        ui.removeCallbacksAndMessages(null);
        preview.setKeepScreenOn(false);
        if(stopGif!=null)stopGif.run();
        stopVideo();
        if(dialog.isShowing())dialog.dismiss();
    }

    @Override public void onActivityPaused(Activity a){if(a==owner)release();}
    @Override public void onActivityDestroyed(Activity a){if(a==owner)release();}
    @Override public void onActivityCreated(Activity a,Bundle state){}
    @Override public void onActivityStarted(Activity a){}
    @Override public void onActivityResumed(Activity a){}
    @Override public void onActivityStopped(Activity a){}
    @Override public void onActivitySaveInstanceState(Activity a,Bundle state){}
}
