package de.eaglemobile.viewer;

import android.graphics.Color;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.TextureView;
import android.webkit.WebMessage;
import android.webkit.WebMessagePort;
import android.webkit.WebView;
import android.widget.FrameLayout;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.FileDataSource;
import androidx.media3.exoplayer.DecoderCounters;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import java.io.EOFException;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/**
 * One playback surface beneath the trusted viewer. Layout and controls remain
 * part of the gallery so touch gestures, scroll and captions keep their owners.
 * The origin-bound port accepts an opaque ID and scalar controls only.
 */
final class NativeVideo {
    final FeedMusic music;
    private final FrameLayout slot;
    private final WebView web;
    private final Connection owner;
    private final OfflineStore storage;
    private final OfflineStore.Snapshot displayed;
    private final BooleanSupplier active;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private WebMessagePort port;
    private FrameLayout crop;
    private TextureView texture;
    private ExoPlayer player;
    private int key;
    private volatile int generation;
    private boolean frame, cover, unsupportedAudio;
    private int left,top,width,height;
    private float zoom=1;
    private double panX,panY;

    NativeVideo(FrameLayout slot,WebView web,Connection owner,OfflineStore storage,
                OfflineStore.Snapshot displayed,BooleanSupplier active){
        this.slot=slot;this.web=web;this.owner=owner;this.storage=storage;
        this.displayed=displayed;this.active=active;
        music=new FeedMusic((android.app.Activity)slot.getContext(),active,playing->{
            try{send(new JSONObject().put("music",playing));}catch(org.json.JSONException ignored){}
        },()->{if(player!=null){setMuted(true);publish();}});
    }

    void attach(String origin){
        if(port!=null)return;
        WebMessagePort[] pair=web.createWebMessageChannel();
        port=pair[0];
        port.setWebMessageCallback(new WebMessagePort.WebMessageCallback(){
            @Override public void onMessage(WebMessagePort channel,WebMessage message){
                if(channel!=port||message.getData()==null||message.getData().length()>1024)return;
                try{command(new JSONObject(message.getData()));}
                catch(org.json.JSONException ignored){/* Reject malformed requests. */}
                catch(RuntimeException failure){fail("player");}
            }
        });
        web.postWebMessage(new WebMessage("wingshelf-video-v1",new WebMessagePort[]{pair[1]}),Uri.parse(origin));
    }

    void detach(){
        music.stop();
        stop();
        if(port!=null){port.close();port=null;}
    }

    void pause(){
        if(player!=null)player.pause();
    }

    private void command(JSONObject request)throws org.json.JSONException{
        String command=request.getString("command");
        int session=request.getInt("session");
        if(session<=0)return;
        if("music-stop".equals(command)){music.stop();return;}
        if("stop".equals(command)){if(key==session)stop();return;}
        if(!active.getAsBoolean()){stop();return;}
        if("open".equals(command)){
            String id=request.getString("id");
            if(!OfflineStore.id(id))return;
            stop();key=session;
            open(id,request);
            return;
        }
        if(player==null||session!=key)return;
        switch(command){
            case "layout": layout(request);return;
            case "play":
                if(player.getPlaybackState()==Player.STATE_ENDED)player.seekTo(0);
                player.play();break;
            case "pause": player.pause();break;
            case "loop": player.setRepeatMode(request.optBoolean("loop")?Player.REPEAT_MODE_ONE:Player.REPEAT_MODE_OFF);break;
            case "mute": setMuted(request.optBoolean("muted"));break;
            case "seek":
                if(player.isCurrentMediaItemSeekable())
                    player.seekTo(Math.min(Math.max(0,player.getDuration()),Math.max(0,request.optLong("position"))));
                break;
            default:return;
        }
        publish();
    }

    private void setMuted(boolean muted){
        if(!muted)music.stop();
        player.setAudioAttributes(AudioAttributes.DEFAULT,!muted);
        player.setVolume(muted?0f:1f);
    }

    @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
    static ExoPlayer engine(android.content.Context context){
        DefaultRenderersFactory renderers=new DefaultRenderersFactory(context).setEnableDecoderFallback(true);
        return new ExoPlayer.Builder(context,renderers).build();
    }

    @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
    private void open(String id,JSONObject request){
        final int instance=generation;
        final DataSource.Factory data;
        final Uri uri;
        if(storage!=null){
            OfflineStore.Ref ref=displayed==null?null:displayed.ref(id,"media");
            if(ref==null||!ref.type.startsWith("video/")||!owner.deviceId.equals(storage.deviceId)){fail("source");return;}
            File original=storage.target(ref);
            if(!Files.isRegularFile(original.toPath(),LinkOption.NOFOLLOW_LINKS)){fail("source");return;}
            if(!storage.complete(ref)){fail("incomplete");return;}
            data=new FileDataSource.Factory();
            uri=Uri.fromFile(original);
        }else{
            if(owner.disconnected||!Connection.validBase(owner.base)||!Connection.secret(owner.token)){fail("source");return;}
            data=new LiveVideoSource.Factory(owner,id,()->generation==instance);
            uri=Uri.parse("wingshelf://video/"+id);
        }
        texture=new TextureView(web.getContext());
        crop=new FrameLayout(web.getContext());
        crop.setBackgroundColor(Color.BLACK);
        crop.addView(texture,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        slot.addView(crop,0,new FrameLayout.LayoutParams(1,1));
        web.setBackgroundColor(Color.TRANSPARENT);
        ExoPlayer engine=engine(web.getContext());
        player=engine;
        layout(request);
        engine.setVideoTextureView(texture);
        engine.setHandleAudioBecomingNoisy(true);
        setMuted(request.optBoolean("muted"));
        engine.setRepeatMode(request.optBoolean("loop")?Player.REPEAT_MODE_ONE:Player.REPEAT_MODE_OFF);
        double speed=request.optDouble("rate",1);
        engine.setPlaybackSpeed(speed>=.25&&speed<=2?(float)speed:1f);
        engine.addListener(new Player.Listener(){
            @Override public void onVideoSizeChanged(VideoSize size){
                if(player==engine)fit(size);
            }
            @Override public void onRenderedFirstFrame(){
                if(player==engine){frame=true;publish();}
            }
            @Override public void onIsPlayingChanged(boolean playing){
                if(player==engine)publish();
            }
            @Override public void onPlaybackStateChanged(int state){
                if(player!=engine)return;
                if(state==Player.STATE_READY){
                    Tracks tracks=engine.getCurrentTracks();
                    if(!tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)){
                        failLater(engine,tracks.containsType(C.TRACK_TYPE_VIDEO)?"unsupported":"no-video");
                        return;
                    }
                    unsupportedAudio=tracks.containsType(C.TRACK_TYPE_AUDIO)&&!tracks.isTypeSelected(C.TRACK_TYPE_AUDIO);
                }
                publish();
            }
            @Override public void onPlayerError(PlaybackException problem){
                if(player==engine)failLater(engine,reason(problem));
            }
        });
        // Progressive only, so neither a playlist nor metadata can nominate a second URI.
        ProgressiveMediaSource source=new ProgressiveMediaSource.Factory(data)
                .setLoadErrorHandlingPolicy(new DefaultLoadErrorHandlingPolicy(1))
                .createMediaSource(MediaItem.fromUri(uri));
        engine.setMediaSource(source,Math.max(0,request.optLong("position")));
        engine.setPlayWhenReady(request.optBoolean("play"));
        engine.prepare();
        ui.post(this::tick);
    }

    private static String reason(PlaybackException problem){
        for(Throwable cause=problem;cause!=null;cause=cause.getCause())if(cause instanceof EOFException)return "incomplete";
        int code=problem.errorCode;
        if(code>=2000&&code<3000)return "source";
        if(code>=3000&&code<4000)return "format";
        if(code==PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED||
                code==PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES)return "unsupported";
        if(code>=4000&&code<6000)return "decoder";
        return "player";
    }

    private void layout(JSONObject request){
        // CSS coordinates are fractions of the WebView, independent of OS density and font scale.
        int w=web.getWidth(),h=web.getHeight();
        if(w<=0||h<=0)return;
        int x=coordinate(request,"x",w),y=coordinate(request,"y",h);
        int a=Math.max(1,coordinate(request,"w",w)),b=Math.max(1,coordinate(request,"h",h));
        boolean fill=request.optBoolean("cover");
        zoom=VideoZoom.scale(request.optDouble("scale",1));
        panX=request.optDouble("panX",0);
        panY=request.optDouble("panY",0);
        if(x==left&&y==top&&a==width&&b==height&&fill==cover){
            transform();
            return;
        }
        left=x;top=y;width=a;height=b;cover=fill;
        FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(a,b,Gravity.TOP|Gravity.LEFT);
        params.leftMargin=x;params.topMargin=y;crop.setLayoutParams(params);
        fit(player.getVideoSize());
    }
    private static int coordinate(JSONObject json,String field,int limit){
        double value=json.optDouble(field,0);
        return (int)Math.round(Math.max(-1,Math.min(1,value))*limit);
    }
    private void fit(VideoSize video){
        if(video.width<=0||video.height<=0||width<=0||height<=0)return;
        float actual=video.width*video.pixelWidthHeightRatio;
        float sx=width/actual,sy=(float)height/video.height,scale=cover?Math.max(sx,sy):Math.min(sx,sy);
        // Keep the output texture bounded even for malformed aspect ratios.
        int w=Math.max(1,Math.min(width*4,Math.round(actual*scale)));
        int h=Math.max(1,Math.min(height*4,Math.round(video.height*scale)));
        texture.setLayoutParams(new FrameLayout.LayoutParams(w,h,Gravity.CENTER));
        transform();
    }
    private void transform(){
        // Keep the same decoder and buffer size. Only the texture moves inside
        // its clipping frame. WebView controls remain fixed above the video.
        android.view.ViewGroup.LayoutParams fitted=texture.getLayoutParams();
        if(fitted.width<=0||fitted.height<=0)return;
        texture.setScaleX(zoom);
        texture.setScaleY(zoom);
        texture.setTranslationX(VideoZoom.pan(zoom,width,fitted.width,panX));
        texture.setTranslationY(VideoZoom.pan(zoom,height,fitted.height,panY));
    }
    @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
    int renderedFrames(){
        DecoderCounters counters=player==null?null:player.getVideoDecoderCounters();
        if(counters==null)return 0;
        counters.ensureUpdated();
        return counters.renderedOutputBufferCount;
    }
    private void tick(){
        if(player==null)return;
        if(!active.getAsBoolean()){stop();return;}
        publish();
        if(player!=null)ui.postDelayed(this::tick,player.isPlaying()?220:650);
    }
    private void publish(){
        if(player==null||port==null)return;
        VideoSize size=player.getVideoSize();
        try{
            send(new JSONObject().put("session",key).put("position",player.getCurrentPosition())
                    .put("duration",Math.max(0,player.getDuration())).put("seekable",player.isCurrentMediaItemSeekable())
                    .put("ended",player.getPlaybackState()==Player.STATE_ENDED)
                    .put("playing",player.isPlaying()).put("play",player.getPlayWhenReady()&&player.getPlaybackState()!=Player.STATE_ENDED)
                    .put("muted",player.getVolume()==0).put("loop",player.getRepeatMode()==Player.REPEAT_MODE_ONE)
                    .put("frame",frame).put("frames",renderedFrames()).put("width",size.width).put("height",size.height)
                    .put("audioUnavailable",unsupportedAudio));
        }catch(org.json.JSONException ignored){}
    }
    private void send(JSONObject status){
        if(port!=null)try{port.postMessage(new WebMessage(status.toString()));}catch(IllegalStateException ignored){}
    }
    private void failLater(ExoPlayer engine,String reason){
        ui.post(()->{if(player==engine)fail(reason);});
    }
    private void fail(String reason){
        int failed=key;
        stop();
        try{send(new JSONObject().put("session",failed).put("error",reason));}catch(org.json.JSONException ignored){}
    }
    void stop(){
        generation++;key=0;
        ui.removeCallbacksAndMessages(null);
        ExoPlayer old=player;player=null;
        if(old!=null)old.release();
        if(crop!=null){slot.removeView(crop);web.setBackgroundColor(MainActivity.BG);}
        crop=null;texture=null;width=height=0;frame=unsupportedAudio=false;
    }
}
