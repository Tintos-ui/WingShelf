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
    // Provider metadata is optional. Never queue it behind library commits,
    // and keep only the newest waiting dialog if a provider ignores cancellation.
    private static final java.util.concurrent.ThreadPoolExecutor LABELS=
            new java.util.concurrent.ThreadPoolExecutor(0,1,15,java.util.concurrent.TimeUnit.SECONDS,
                    new java.util.concurrent.ArrayBlockingQueue<>(1),
                    new java.util.concurrent.ThreadPoolExecutor.DiscardOldestPolicy());
    private final Activity host;
    private final ContentResolver resolver;
    private final SharedPreferences prefs;
    private final BooleanSupplier active;
    private final Consumer<Boolean> notifyViewer;
    private final Runnable muteVideo;
    private ExoPlayer player;
    private AlertDialog dialog;
    private boolean picking,appending;
    private List<String> beforePick;
    private List<String> queue=new ArrayList<>();
    private android.os.CancellationSignal lookup;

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

    private void pick(boolean append){
        beforePick=saved();
        appending=append;
        if(append&&beforePick.size()>=FeedTracks.LIMIT)
            message("Full playlist. Reselect an existing file to restore access or remove a track before adding new files.");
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
        if(!beforePick.equals(saved())){message("Playlist changed. Choose files again.");return;}
        ClipData clip=data.getClipData();
        int size=clip==null?1:clip.getItemCount();
        if(size>FeedTracks.LIMIT){message("Select up to 64 audio files.");return;}
        List<String> picked=new ArrayList<>();
        List<String> reserved=appending?new ArrayList<>(beforePick):new ArrayList<>();
        for(int i=0;i<size;i++){
            Uri uri=clip==null?data.getData():clip.getItemAt(i).getUri();
            if(uri==null||!"content".equals(uri.getScheme()))continue;
            if(picked.contains(uri.toString())||
                    (reserved.size()>=FeedTracks.LIMIT&&!reserved.contains(uri.toString())))continue;
            try{
                resolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);
                picked.add(uri.toString());
                if(!reserved.contains(uri.toString()))reserved.add(uri.toString());
            }catch(SecurityException ignored){/* Do not retain a temporary grant. */}
        }
        List<String> accepted=FeedTracks.authorized(picked,grants());
        if(accepted.isEmpty()){
            message(appending&&beforePick.size()>=FeedTracks.LIMIT?
                    "No change. Remove a track to make room.":"No lasting read access. Choose local audio files again.");
            return;
        }
        List<String> updated=appending?FeedTracks.append(beforePick,accepted):accepted;
        if(!updated.equals(beforePick))replace(updated);
        message(accepted.size()+" of "+size+" selected tracks available. Playlist size: "+updated.size());
    }

    private boolean current(List<String> tracks){
        if(!active.getAsBoolean())return false;
        if(tracks.equals(saved()))return true;
        message("Playlist changed. Reopen Music playlist.");
        return false;
    }

    private void menu(String title,List<String> actions,Consumer<Integer> callback){
        AlertDialog sheet=new AlertDialog.Builder(host).setTitle(title)
                .setItems(actions.toArray(new String[0]),(d,which)->{
                    if(dialog!=d||!active.getAsBoolean())return;
                    closeMenu();
                    callback.accept(which);
                }).setNegativeButton("Close",null).create();
        dialog=sheet;
        sheet.setOnDismissListener(d->{if(dialog==d)closeMenu();});
        sheet.show();
    }

    private void closeMenu(){
        if(lookup!=null){lookup.cancel();lookup=null;}
        AlertDialog old=dialog;dialog=null;
        if(old!=null)old.dismiss();
    }

    void show(){
        if(!active.getAsBoolean()||dialog!=null)return;
        List<String> tracks=saved();
        List<String> allowed=FeedTracks.authorized(tracks,grants());
        boolean shuffle=prefs.getBoolean("shuffle",false),loop=prefs.getBoolean("loop",false);
        boolean playing=player!=null&&player.getPlayWhenReady();
        List<String> actions=new ArrayList<>();
        if(tracks.isEmpty()){
            actions.add("Choose audio files (replace playlist)");
            menu("Music · up to 64 local tracks",actions,i->pick(false));
            return;
        }
        actions.add(playing?"Pause music":"Play music · mute video");
        actions.add("Next track");
        actions.add("Manage tracks");
        actions.add("Add audio files");
        actions.add("Shuffle · "+(shuffle?"on":"off"));
        actions.add("Loop playlist · "+(loop?"on":"off"));
        actions.add("Choose audio files (replace playlist)");
        actions.add("Forget playlist");
        String title=allowed.size()!=tracks.size()?allowed.size()+" of "+tracks.size()+" accessible · manage missing tracks":
                player==null?tracks.size()+" tracks":"Track "+(player.getCurrentMediaItemIndex()+1)+" of "+queue.size();
        menu(title,actions,which->{
            if(!current(tracks))return;
            switch(which){
                case 0:
                    if(playing){if(player!=null)player.pause();}
                    else start(tracks,null);
                    break;
                case 1:
                    if(player!=null&&!queue.equals(FeedTracks.authorized(tracks,grants()))){
                        stop();message("Access changed. Restart music.");
                    }else if(player!=null&&player.hasNextMediaItem())player.seekToNextMediaItem();
                    else message(player==null?"Start playback first.":"End of playlist.");
                    break;
                case 2:manage(tracks);break;
                case 3:pick(true);break;
                case 4:
                    prefs.edit().putBoolean("shuffle",!shuffle).apply();
                    if(player!=null)player.setShuffleModeEnabled(!shuffle);
                    message(shuffle?"Shuffle off":"Shuffle on");break;
                case 5:
                    prefs.edit().putBoolean("loop",!loop).apply();
                    if(player!=null)player.setRepeatMode(loop?Player.REPEAT_MODE_OFF:Player.REPEAT_MODE_ALL);
                    message(loop?"Loop off":"Loop on");break;
                case 6:pick(false);break;
                case 7:menu("Forget all tracks? Files stay on your device.",
                        java.util.Collections.singletonList("Forget all"),i->{
                            if(current(tracks))replace(new ArrayList<>());
                        });break;
            }
        });
    }

    private void start(List<String> tracks,String selected){
        List<String> allowed=FeedTracks.authorized(tracks,grants());
        if(!allowed.equals(queue))stop();
        if(allowed.isEmpty()||(selected!=null&&!allowed.contains(selected))){
            message("Missing permission. Add the file again.");return;
        }
        if(allowed.size()!=tracks.size())message("Skipping tracks with missing permission.");
        play(allowed,allowed.indexOf(selected));
    }

    private void manage(List<String> tracks){
        List<String> allowed=FeedTracks.authorized(tracks,grants());
        List<String> labels=new ArrayList<>();
        for(String uri:tracks)labels.add(allowed.contains(uri)?"Local audio":"Missing permission");
        List<String> names=new ArrayList<>();
        for(int i=0;i<tracks.size();i++)names.add((i+1)+". "+labels.get(i));
        android.widget.ArrayAdapter<String> rows=new android.widget.ArrayAdapter<>(host,android.R.layout.simple_list_item_1,names);
        AlertDialog sheet=new AlertDialog.Builder(host).setTitle("Manage tracks")
                .setAdapter(rows,(d,index)->{
                    if(dialog!=d||!current(tracks))return;
                    closeMenu();
                    trackActions(tracks,index,labels.get(index));
                }).setNegativeButton("Close",null).create();
        dialog=sheet;
        sheet.setOnDismissListener(d->{if(dialog==d)closeMenu();});
        sheet.show();
        android.os.CancellationSignal token=lookup=new android.os.CancellationSignal();
        LABELS.execute(()->{
            for(int i=0;i<tracks.size()&&!token.isCanceled();i++){
                String uri=tracks.get(i);
                if(!allowed.contains(uri))continue;
                String name="Local audio";
                try(android.database.Cursor cursor=resolver.query(Uri.parse(uri),
                        new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null,token)){
                    if(cursor==null||!cursor.moveToFirst())name="File unavailable";
                    else if(!cursor.isNull(0))name=cursor.getString(0);
                }catch(RuntimeException ignored){name="File unavailable";}
                int index=i;
                String label=name.substring(0,Math.min(name.length(),96)).replaceAll("[\\p{Cc}\\p{Cf}]"," ");
                host.runOnUiThread(()->{
                    if(dialog!=sheet||token.isCanceled())return;
                    labels.set(index,label);
                    names.set(index,(index+1)+". "+label);
                    rows.notifyDataSetChanged();
                });
            }
        });
    }

    private void trackActions(List<String> tracks,int index,String name){
        List<String> choices=new ArrayList<>();
        List<Runnable> commands=new ArrayList<>();
        if(FeedTracks.authorized(tracks,grants()).contains(tracks.get(index))){
            choices.add("Play from here · mute video");commands.add(()->start(tracks,tracks.get(index)));
        }
        if(index>0){choices.add("Move up");commands.add(()->edit(tracks,index,-1));}
        if(index+1<tracks.size()){choices.add("Move down");commands.add(()->edit(tracks,index,1));}
        choices.add("Remove from playlist");commands.add(()->edit(tracks,index,0));
        menu((index+1)+". "+name,choices,i->{if(current(tracks))commands.get(i).run();});
    }

    private void edit(List<String> tracks,int index,int delta){
        List<String> updated=FeedTracks.edit(tracks,index,delta);
        replace(updated);
        if(updated.isEmpty())message("Playlist cleared. Files unchanged.");
        else manage(updated);
    }

    // Media3 1.8.0: constrain all data reads to picker content URIs, including
    // playlist-like inputs. Recheck the progressive source API on upgrades.
    @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
    private void addLocalTracks(ExoPlayer engine,List<String> tracks){
        ProgressiveMediaSource.Factory source=new ProgressiveMediaSource.Factory(()->new ContentDataSource(host));
        for(String uri:tracks)engine.addMediaSource(source.createMediaSource(MediaItem.fromUri(uri)));
    }

    private void play(List<String> tracks,int startIndex){
        queue=new ArrayList<>(tracks);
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
                    int index=engine.getCurrentMediaItemIndex();
                    int position=index>=0&&index<queue.size()?saved().indexOf(queue.get(index))+1:0;
                    host.getWindow().getDecorView().post(()->{
                        if(player!=engine)return;
                        stop();
                        message((position>0?"Track "+position:"Music file")+" missing or unsupported. Open Manage tracks.");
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
        if(startIndex>=0)player.seekToDefaultPosition(startIndex);
        else if(player.getPlaybackState()==Player.STATE_ENDED)
            player.seekToDefaultPosition(player.getCurrentTimeline().getFirstWindowIndex(player.getShuffleModeEnabled()));
        player.play();
    }

    void stop(){
        closeMenu();
        queue=new ArrayList<>();
        if(player!=null){
            ExoPlayer old=player;player=null;
            old.release();
            notifyViewer.accept(false);
        }
    }
}
