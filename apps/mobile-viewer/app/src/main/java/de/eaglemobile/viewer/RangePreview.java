package de.eaglemobile.viewer;

import android.content.Context;
import android.graphics.Color;
import android.net.Uri;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.datasource.FileDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.ClippingMediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import java.io.File;
import java.util.function.Consumer;

/** Silent local playback at source speed. A preview never moves the export cursor. */
final class RangePreview extends FrameLayout {
    private final View still;
    private final Consumer<String> status;
    private ExoPlayer player;
    private TextureView surface;
    private boolean active;
    private int start;
    private final Runnable timeout=this::failed;

    RangePreview(Context context,View still,Consumer<String> status){
        super(context);
        this.still=still;
        this.status=status;
        setBackgroundColor(Color.BLACK);
        addView(still,new LayoutParams(-1,-1));
    }
    boolean active(){return active;}
    int cursor(int fallback){
        return player==null?fallback:start+(int)player.getCurrentPosition();
    }
    void loading(){
        active=true;
        status.accept("Preparing silent source preview …");
        postDelayed(timeout,15000);
    }

    @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
    void play(File source,VideoSelection range,View band){
        if(!active||!hasWindowFocus()){stop();return;}
        try{
            start=range.start;
            ExoPlayer engine=NativeVideo.engine(getContext());
            player=engine;
            surface=new TextureView(getContext());
            surface.setContentDescription("Silent preview of selected source range");
            still.setVisibility(INVISIBLE);
            addView(surface,new LayoutParams(-1,-1,Gravity.CENTER));
            engine.setVolume(0);
            engine.setVideoTextureView(surface);
            engine.addListener(new Player.Listener(){
                private boolean rendered;
                @Override public void onVideoSizeChanged(VideoSize size){
                    if(player!=engine||size.width<=0||size.height<=0)return;
                    float w=size.width*size.pixelWidthHeightRatio;
                    float fit=Math.min(getWidth()/w,getHeight()/(float)size.height);
                    surface.setLayoutParams(new LayoutParams(
                        Math.max(1,Math.min(getWidth(),Math.round(w*fit))),
                        Math.max(1,Math.min(getHeight(),Math.round(size.height*fit))),Gravity.CENTER));
                }
                @Override public void onRenderedFirstFrame(){
                    if(player!=engine||rendered)return;
                    rendered=true;
                    status.accept("Playing original range · Muted");
                    removeCallbacks(timeout);
                    postDelayed(timeout,range.end-start+15000L);
                    band.postOnAnimation(new Runnable(){
                        @Override public void run(){
                            if(player!=engine)return;
                            band.invalidate();
                            band.postDelayed(this,50);
                        }
                    });
                }
                @Override public void onPlaybackStateChanged(int state){
                    if(player==engine&&state==Player.STATE_ENDED)
                        post(()->{if(player==engine){if(rendered)finish("Preview finished · Range unchanged");else failed();}});
                }
                @Override public void onPlayerError(PlaybackException error){
                    post(()->{if(player==engine)failed();});
                }
            });
            // Only a local progressive source is allowed. Never resolve playlists or remote URIs.
            ProgressiveMediaSource local=new ProgressiveMediaSource.Factory(new FileDataSource.Factory())
                .createMediaSource(MediaItem.fromUri(Uri.fromFile(source)));
            engine.setMediaSource(new ClippingMediaSource.Builder(local)
                .setStartPositionMs(range.start).setEndPositionMs(range.end).build());
            engine.prepare();
            engine.play();
        }catch(RuntimeException unavailable){failed();}
    }
    void failed(){finish("Range playback unavailable. Inspect individual frames instead.");}
    void stop(){finish("Preview stopped · Range unchanged");}
    private void finish(String text){
        if(!active)return;
        active=false;
        removeCallbacks(timeout);
        ExoPlayer old=player;player=null;
        if(old!=null)old.release();
        if(surface!=null){removeView(surface);surface=null;}
        still.setVisibility(VISIBLE);
        status.accept(text);
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(!focused)stop();
    }
    @Override protected void onDetachedFromWindow(){
        stop();
        super.onDetachedFromWindow();
    }
}
