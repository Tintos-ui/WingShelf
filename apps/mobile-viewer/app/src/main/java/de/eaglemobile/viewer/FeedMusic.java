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
    private int repairSlot=-1;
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

    private void pick(boolean append){pick(append,-1);}

    private void pick(boolean append,int slot){
        if(picking)return;
        repairSlot=slot;
        beforePick=saved();
        appending=append;
        if(append&&beforePick.size()>=FeedTracks.LIMIT)
            message("Full playlist. Reselect an existing file to restore access or remove a track before adding new files.");
        Intent request=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("audio/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,slot<0)
                .putExtra(Intent.EXTRA_LOCAL_ONLY,true)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        picking=true;
        try{host.startActivityForResult(request,PICK);}
        catch(android.content.ActivityNotFoundException failure){picking=false;pickerFeedback("No audio picker available.");}
    }

    void result(int resultCode,Intent data){
        if(!picking)return;
        picking=false;
        if(resultCode!=Activity.RESULT_OK||data==null){pickerFeedback("Selection canceled. Playlist unchanged.");return;}
        if(!beforePick.equals(saved())){pickerFeedback("Playlist changed. Choose files again.");return;}
        ClipData clip=data.getClipData();
        int size=clip==null?1:clip.getItemCount();
        if(repairSlot>=0&&size!=1){pickerFeedback("Choose one file. Playlist unchanged.");return;}
        if(size>FeedTracks.LIMIT){pickerFeedback("Select up to 64 audio files.");return;}
        List<String> originalGrants=grants();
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
        List<String> available=grants();
        if(!appending){
            List<String> replacement;
            try{
                if(picked.size()!=size)throw new IllegalArgumentException("Some files could not be added.");
                replacement=FeedTracks.replacement(beforePick,repairSlot,picked,available);
            }catch(IllegalArgumentException rejected){
                // Release only grants acquired by this failed selection.
                for(String uri:picked)if(!originalGrants.contains(uri)){
                    try{resolver.releasePersistableUriPermission(Uri.parse(uri),Intent.FLAG_GRANT_READ_URI_PERMISSION);}
                    catch(SecurityException ignored){}
                }
                pickerFeedback(rejected.getMessage()+" Playlist unchanged.");
                return;
            }
            if(!replacement.equals(beforePick))replace(replacement);
            pickerFeedback(repairSlot>=0?"Track "+(repairSlot+1)+" linked. Tap Play to listen.":
                    "Playlist replaced with "+replacement.size()+" tracks.");
            return;
        }
        List<String> accepted=FeedTracks.authorized(picked,available);
        if(accepted.isEmpty()){
            pickerFeedback(beforePick.size()>=FeedTracks.LIMIT?
                    "No change. Remove a track to make room.":"No lasting read access. Choose local audio files again.");
            return;
        }
        List<String> updated=FeedTracks.append(beforePick,accepted);
        if(!updated.equals(beforePick))replace(updated);
        pickerFeedback(accepted.size()+" of "+size+" selected tracks available. Playlist size: "+updated.size());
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
        refresh=null;
        if(lookup!=null){lookup.cancel();lookup=null;}
        AlertDialog old=dialog;dialog=null;
        if(old!=null)old.dismiss();
    }

    private Runnable refresh;
    private String feedback="";
    private boolean returnToSheet;
    void resumed(){
        if(returnToSheet&&active.getAsBoolean()){
            returnToSheet=false;
            show();
        }
    }
    private void pickerFeedback(String text){
        feedback=text;returnToSheet=true;
        host.getWindow().getDecorView().post(this::resumed);
    }
    private android.widget.Button control(android.widget.LinearLayout row,String text,Runnable task){
        android.widget.Button button=new android.widget.Button(host);
        button.setAllCaps(false);
        button.setText(text);
        button.setOnClickListener(v->{if(active.getAsBoolean())task.run();});
        row.addView(button,new android.widget.LinearLayout.LayoutParams(0,-2,1));
        return button;
    }
    private android.widget.LinearLayout row(android.widget.LinearLayout root){
        android.widget.LinearLayout line=new android.widget.LinearLayout(host);
        root.addView(line);
        return line;
    }
    void show(){
        if(!active.getAsBoolean()||dialog!=null)return;
        List<String> tracks=saved();
        if(tracks.isEmpty()){
            AlertDialog empty=new AlertDialog.Builder(host).setTitle("Music playlist")
                .setMessage((feedback.isEmpty()?"":feedback+"\n\n")+"Choose up to 64 local songs. Select multiple files in Android, then tap Play here. Music mutes video sound.")
                .setPositiveButton("Add music",(d,w)->{
                    if(current(tracks)){closeMenu();pick(true);}
                }).setNegativeButton("Close",null).create();
            feedback="";dialog=empty;
            empty.setOnDismissListener(d->{if(dialog==d)closeMenu();});
            empty.show();return;
        }
        manage(tracks);
    }

    private void start(List<String> tracks,String selected){
        List<String> allowed=FeedTracks.authorized(tracks,grants());
        if(!allowed.equals(queue))releasePlayer();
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
        android.widget.ScrollView scroll=new android.widget.ScrollView(host);
        android.widget.LinearLayout root=new android.widget.LinearLayout(host);
        root.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad=Math.round(host.getResources().getDisplayMetrics().density*16);
        root.setPadding(pad,0,pad,0);
        scroll.addView(root);
        android.widget.TextView status=new android.widget.TextView(host);
        status.setTextSize(16);root.addView(status);
        android.widget.TextView note=new android.widget.TextView(host);
        if(!feedback.isEmpty()){
            note.setText(feedback);root.addView(note);feedback="";
        }
        android.widget.LinearLayout transport=row(root);
        android.widget.Button play=control(transport,"Play",()->{
            if(!current(tracks))return;
            if(player!=null&&player.getPlayWhenReady())player.pause();
            else {note.setVisibility(android.view.View.GONE);start(tracks,null);}
            if(refresh!=null)refresh.run();
        });
        android.widget.Button next=control(transport,"Next",()->{
            if(!current(tracks))return;
            if(player==null)message("Tap Play first.");
            else if(!queue.equals(FeedTracks.authorized(tracks,grants()))){
                releasePlayer();message("Access changed. Tap Play to refresh.");
            }else if(player.hasNextMediaItem())player.seekToNextMediaItem();
            else message("End of playlist.");
            if(refresh!=null)refresh.run();
        });
        control(transport,"Add music",()->{if(current(tracks)){closeMenu();pick(true);}});
        android.widget.LinearLayout modes=row(root);
        android.widget.Button shuffle=control(modes,"Shuffle",()->{
            boolean value=!prefs.getBoolean("shuffle",false);
            prefs.edit().putBoolean("shuffle",value).apply();
            if(player!=null)player.setShuffleModeEnabled(value);
            refresh.run();
        });
        android.widget.Button loop=control(modes,"Loop",()->{
            boolean value=!prefs.getBoolean("loop",false);
            prefs.edit().putBoolean("loop",value).apply();
            if(player!=null)player.setRepeatMode(value?Player.REPEAT_MODE_ALL:Player.REPEAT_MODE_OFF);
            refresh.run();
        });
        List<android.widget.Button> buttons=new ArrayList<>();
        for(int i=0;i<tracks.size();i++){
            int index=i;
            android.widget.Button entry=control(row(root),"",()->{
                if(!current(tracks))return;
                closeMenu();trackActions(tracks,index,labels.get(index));
            });
            entry.setGravity(android.view.Gravity.START|android.view.Gravity.CENTER_VERTICAL);
            buttons.add(entry);
        }
        android.widget.LinearLayout tools=row(root);
        control(tools,"Replace…",()->{
            if(current(tracks)){closeMenu();pick(false);}
        });
        control(tools,"Clear…",()->{
            closeMenu();
            menu("Forget all tracks? Files stay on your device.",
                java.util.Collections.singletonList("Forget all"),i->{if(current(tracks)){replace(new ArrayList<>());show();}});
        });
        AlertDialog sheet=new AlertDialog.Builder(host).setTitle("Music playlist").setView(scroll)
                .setNegativeButton("Close",null).create();
        dialog=sheet;
        refresh=()->{
            if(dialog!=sheet)return;
            int index=player==null?-1:player.getCurrentMediaItemIndex();
            int selected=index>=0&&index<queue.size()?tracks.indexOf(queue.get(index)):-1;
            String state=player==null?"Ready":player.isPlaying()?"Playing":player.getPlayWhenReady()?"Loading":"Paused";
            status.setText((selected>=0?state+" · "+labels.get(selected)+"\n":"")+
                    allowed.size()+" of "+tracks.size()+" with access · Music mutes video"+
                    (allowed.size()<tracks.size()?"\nTap a missing track to choose its file again.":""));
            next.setEnabled(player!=null&&player.hasNextMediaItem());
            play.setText(player!=null&&player.getPlayWhenReady()?"Pause":"Play");
            shuffle.setText(prefs.getBoolean("shuffle",false)?"Shuffle on":"Shuffle off");
            loop.setText(prefs.getBoolean("loop",false)?"Loop on":"Loop off");
            for(int i=0;i<buttons.size();i++){
                buttons.get(i).setText((i==selected?"▶ ":"")+(i+1)+". "+labels.get(i));
                buttons.get(i).setSelected(i==selected);
            }
        };
        sheet.setOnDismissListener(d->{if(dialog==d)closeMenu();});
        sheet.show();refresh.run();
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
                    refresh.run();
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
        choices.add("Choose file for this track…");
        commands.add(()->{if(current(tracks))pick(false,index);});
        if(index>0){choices.add("Move up");commands.add(()->edit(tracks,index,-1));}
        if(index+1<tracks.size()){choices.add("Move down");commands.add(()->edit(tracks,index,1));}
        choices.add("Remove from playlist");commands.add(()->edit(tracks,index,0));
        menu((index+1)+". "+name,choices,i->{if(current(tracks))commands.get(i).run();});
    }

    private void edit(List<String> tracks,int index,int delta){
        List<String> updated=FeedTracks.edit(tracks,index,delta);
        replace(updated);
        show();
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
                @Override public void onEvents(Player source,Player.Events events){
                    if(player==engine&&refresh!=null)refresh.run();
                }
                @Override public void onPlayWhenReadyChanged(boolean ready,int reason){
                    if(player==engine)notifyViewer.accept(ready);
                }
                @Override public void onPlayerError(PlaybackException error){
                    int index=engine.getCurrentMediaItemIndex();
                    int position=index>=0&&index<queue.size()?saved().indexOf(queue.get(index))+1:0;
                    host.getWindow().getDecorView().post(()->{
                        if(player!=engine)return;
                        releasePlayer();if(refresh!=null)refresh.run();
                        message((position>0?"Track "+position:"Music file")+" missing or unsupported. Choose a track to repair the playlist.");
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
        releasePlayer();
    }
    private void releasePlayer(){
        queue=new ArrayList<>();
        if(player!=null){
            ExoPlayer old=player;player=null;
            old.release();
            notifyViewer.accept(false);
        }
    }
}
