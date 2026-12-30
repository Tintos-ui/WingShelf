package de.eaglemobile.viewer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.net.Uri;
import android.widget.Toast;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.ContentDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.json.JSONArray;

/** Device-only music. Neither track names nor document URIs cross the viewer port. */
final class FeedMusic {
    static final int PICK=7421;
    private final Activity host;
    private final ContentResolver resolver;
    private final SharedPreferences prefs;
    private final BooleanSupplier active;
    private final Consumer<Boolean> notifyViewer;
    private final Runnable muteVideo;
    private ExoPlayer player;
    private AlertDialog dialog;
    private boolean picking;

    FeedMusic(Activity host,BooleanSupplier active,Consumer<Boolean> notifyViewer,Runnable muteVideo){
        this.host=host;
        this.active=active;
        this.notifyViewer=notifyViewer;
        this.muteVideo=muteVideo;
        resolver=host.getContentResolver();
        prefs=host.getSharedPreferences("feed-playlist",Activity.MODE_PRIVATE);
    }

    private void message(String text){Toast.makeText(host,text,Toast.LENGTH_LONG).show();}

    private List<String> saved(){
        List<String> items=new ArrayList<>();
        try{
            JSONArray array=new JSONArray(prefs.getString("tracks","[]"));
            for(int i=0;i<array.length();i++)items.add(array.getString(i));
        }catch(org.json.JSONException ignored){}
        return items;
    }

    private List<String> grants(){
        List<String> available=new ArrayList<>();
        for(UriPermission permission:resolver.getPersistedUriPermissions()){
            if(permission.isReadPermission())available.add(permission.getUri().toString());
        }
        return available;
    }

    private void replace(List<String> items){
        stop();
        List<String> old=saved();
        prefs.edit().putString("tracks",new JSONArray(items).toString()).apply();
        for(String uri:old)if(!items.contains(uri)){
            try{resolver.releasePersistableUriPermission(Uri.parse(uri),Intent.FLAG_GRANT_READ_URI_PERMISSION);}
            catch(SecurityException ignored){/* Already revoked. */}
        }
    }

    private void pick(){
        Intent request=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("audio/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true)
                .putExtra(Intent.EXTRA_LOCAL_ONLY,true)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        picking=true;
        try{host.startActivityForResult(request,PICK);}
        catch(android.content.ActivityNotFoundException failure){picking=false;message("No audio picker available.");}
    }

    void result(int resultCode,Intent data){
        if(!picking)return;
        picking=false;
        if(resultCode!=Activity.RESULT_OK||data==null)return;
        ClipData clip=data.getClipData();
        int size=clip==null?1:clip.getItemCount();
        if(size>FeedTracks.LIMIT){message("Select up to 64 audio files.");return;}
        List<String> picked=new ArrayList<>();
        for(int i=0;i<size;i++){
            Uri uri=clip==null?data.getData():clip.getItemAt(i).getUri();
            if(uri==null||!"content".equals(uri.getScheme()))continue;
            try{
                resolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);
                picked.add(uri.toString());
            }catch(SecurityException ignored){/* Do not retain a temporary grant. */}
        }
        List<String> accepted=FeedTracks.authorized(picked,grants());
        if(accepted.isEmpty()){message("No lasting read access. Choose local audio files again.");return;}
        replace(accepted);
        message(accepted.size()+" of "+size+" tracks saved. Open Options → Music playlist to play.");
    }

    void show(){
        if(!active.getAsBoolean()||dialog!=null)return;
        List<String> tracks=saved();
        List<String> allowed=FeedTracks.authorized(tracks,grants());
        boolean shuffle=prefs.getBoolean("shuffle",false),loop=prefs.getBoolean("loop",false);
        boolean playing=player!=null&&player.getPlayWhenReady();
        List<String> actions=new ArrayList<>();
        actions.add("Choose audio files (replace playlist)");
        if(!tracks.isEmpty()){
            actions.add(playing?"Pause music":"Play music · mute video");
            actions.add("Next track");
            actions.add("Shuffle · "+(shuffle?"on":"off"));
            actions.add("Loop playlist · "+(loop?"on":"off"));
            actions.add("Forget playlist");
        }
        String title=tracks.isEmpty()?"Music · up to 64 local tracks":
                allowed.size()!=tracks.size()?"Missing permission · reselect music":
                player==null?tracks.size()+" tracks":"Track "+(player.getCurrentMediaItemIndex()+1)+" of "+tracks.size();
        dialog=new AlertDialog.Builder(host).setTitle(title)
                .setItems(actions.toArray(new String[0]),(d,which)->{
                    if(!active.getAsBoolean())return;
                    switch(which){
                        case 0:pick();break;
                        case 1:
                            if(playing&&player!=null)player.pause();
                            else if(allowed.size()!=tracks.size())message("A file is unavailable. Select the playlist again.");
                            else play(allowed);
                            break;
                        case 2:
                            if(player!=null&&player.hasNextMediaItem())player.seekToNextMediaItem();
                            else message(player==null?"Start playback first.":"End of playlist.");
                            break;
                        case 3:
                            prefs.edit().putBoolean("shuffle",!shuffle).apply();
                            if(player!=null)player.setShuffleModeEnabled(!shuffle);
                            message(shuffle?"Shuffle off":"Shuffle on");break;
                        case 4:
                            prefs.edit().putBoolean("loop",!loop).apply();
                            if(player!=null)player.setRepeatMode(loop?Player.REPEAT_MODE_OFF:Player.REPEAT_MODE_ALL);
                            message(loop?"Loop off":"Loop on");break;
                        case 5:replace(new ArrayList<>());break;
                    }
                }).setNegativeButton("Close",null).create();
        dialog.setOnDismissListener(d->{if(dialog==d)dialog=null;});
        dialog.show();
    }

    // Media3 1.8.0: constrain all data reads to picker content URIs, including
    // playlist-like inputs. Recheck the progressive source API on upgrades.
    @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
    private void addLocalTracks(ExoPlayer engine,List<String> tracks){
        ProgressiveMediaSource.Factory source=new ProgressiveMediaSource.Factory(()->new ContentDataSource(host));
        for(String uri:tracks)engine.addMediaSource(source.createMediaSource(MediaItem.fromUri(uri)));
    }

    private void play(List<String> tracks){
        muteVideo.run();
        if(player==null){
            ExoPlayer engine=player=new ExoPlayer.Builder(host).build();
            engine.setAudioAttributes(AudioAttributes.DEFAULT,true);
            engine.setHandleAudioBecomingNoisy(true);
            engine.setTrackSelectionParameters(engine.getTrackSelectionParameters().buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO,true).build());
            engine.addListener(new Player.Listener(){
                @Override public void onPlayWhenReadyChanged(boolean ready,int reason){
                    if(player==engine)notifyViewer.accept(ready);
                }
                @Override public void onPlayerError(PlaybackException error){
                    host.getWindow().getDecorView().post(()->{
                        if(player!=engine)return;
                        stop();
                        message("Music file missing or unsupported. Choose local audio files again.");
                    });
                }
                @Override public void onPlaybackStateChanged(int state){
                    if(player==engine&&state==Player.STATE_ENDED)engine.pause();
                }
            });
            addLocalTracks(engine,tracks);
            engine.setRepeatMode(prefs.getBoolean("loop",false)?Player.REPEAT_MODE_ALL:Player.REPEAT_MODE_OFF);
            if(prefs.getBoolean("shuffle",false)){
                engine.setShuffleModeEnabled(true);
                engine.seekToDefaultPosition(engine.getCurrentTimeline().getFirstWindowIndex(true));
            }
            engine.prepare();
        }
        if(player.getPlaybackState()==Player.STATE_ENDED)
            player.seekToDefaultPosition(player.getCurrentTimeline().getFirstWindowIndex(player.getShuffleModeEnabled()));
        player.play();
    }

    void stop(){
        if(dialog!=null){dialog.dismiss();dialog=null;}
        if(player!=null){
            ExoPlayer old=player;player=null;
            old.release();
            notifyViewer.accept(false);
        }
    }
}
