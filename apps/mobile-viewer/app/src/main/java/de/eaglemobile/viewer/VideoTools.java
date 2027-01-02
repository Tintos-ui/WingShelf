package de.eaglemobile.viewer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.*;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.lang.ref.WeakReference;
import java.util.Locale;
import java.util.WeakHashMap;
import java.util.concurrent.Executor;
import org.json.JSONObject;

/** Extract copies from an authorized, already available original. Never edit the original. */
final class VideoTools extends MediaSheet {
    private static final int EXPORT=4627;
    // Keep an outstanding document picker tied to this exact screen, never a global last result.
    private static final WeakHashMap<Activity,WeakReference<VideoTools>> pickers=new WeakHashMap<>();
    private final String id;
    private enum Mode { GIF, TRIM, FRAMES }
    private Mode mode=Mode.GIF;
    private final Button[] tabs=new Button[Mode.values().length];
    private final Button playback,still,timing;
    private final View[] precision,frames;
    private final TextView trimHelp;
    private boolean hasAudio;
    private final RangePreview stage;
    private final Preview preview;
    private final TextView position,range;
    private final LinearLayout strip;
    private final Button trim;
    private final Button[] thumbnails=new Button[5];
    private final SeekBar seek,left,right;
    private final View band;
    private int sourceWidth,sourceHeight;
    private final Spinner quality,direction;
    private final CheckBox fine,removeAudio;
    private final Button backStep,nextStep;
    private final TextView estimate;
    private VideoSelection window;
    private final Button create,saveGif,gifAction;
    private volatile boolean stopGif;

    private int duration,at,start,end;
    private volatile int generation;
    private String original;
    private File gif,pending;
    private final Runnable seekPreview=()->{if(!closed&&!busy)previewFrame();};
    private String title="Video";
    private final int[] sides={240,360,480},rates={6,10,12};

    static void show(Activity owner,OfflineStore store,boolean standalone,String id,Executor executor,Runnable saved){
        if(store==null||!OfflineStore.id(id)||owner.isFinishing()||owner.isDestroyed()||showing(owner))return;
        new VideoTools(owner,store,standalone,id,executor,saved);
    }

    private VideoTools(Activity a,OfflineStore store,boolean local,String id,Executor io,Runnable saved){
        super(a,store,local,io,saved,"Video tools");
        this.id=id;
        // Keep mode changes, frame seek and export on one shared edit session.
        if(dialog.getWindow()!=null)dialog.getWindow().setLayout(-1,-1);
        body.setPadding(dp(14),dp(4),dp(14),dp(10));
        message.setTextSize(14);
        LinearLayout modesRow=row();
        tabs[0]=action(modesRow,"GIF",()->select(Mode.GIF));
        tabs[1]=action(modesRow,"Trim",()->select(Mode.TRIM));
        tabs[2]=action(modesRow,"Frames",()->select(Mode.FRAMES));
        preview=new Preview();
        stage=add(new RangePreview(owner,preview,this::previewStatus));
        stage.getLayoutParams().height=dp(owner.getResources().getConfiguration().screenHeightDp<550?125:162);
        preview.setContentDescription("Loading video frame");
        preview.setOnClickListener(v->{if(gif!=null)preview.restart();});
        saveGif=button(local?"Save & open GIF":"Export GIF…",()->{if(gif!=null)send(gif,true);});
        saveGif.setMinHeight(dp(52));
        gifAction=add(new Button(a));
        gifAction.setAllCaps(false);gifAction.setMinHeight(dp(48));
        gifAction.setVisibility(View.GONE);
        gifAction.setOnClickListener(v->{
            if(busy){
                stopGif=true;gifAction.setEnabled(false);message.setText("Stopping GIF render …");
            }else if(gif!=null){
                resetGif();retryGif("Preview discarded. Nothing saved.");
            }else if(selection().canGif())produce(true);
        });
        saveGif.setVisibility(View.GONE);
        range=label("");
        range.setGravity(android.view.Gravity.CENTER);
        range.setTypeface(Typeface.DEFAULT_BOLD);
        range.setTextColor(0xffb5ceff);
        left=edge(true);
        band=add(new View(owner){
            final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c){
                if(duration==0)return;
                float unit=(getWidth()-dp(32))/(float)duration;
                paint.setColor(0xff445267);c.drawRect(dp(16),0,getWidth()-dp(16),getHeight(),paint);
                paint.setColor(0xff46b6a8);
                c.drawRect(dp(16)+start*unit,0,dp(16)+end*unit,getHeight(),paint);
                paint.setColor(Color.WHITE);
                int cursor=stage.cursor(at);
                c.drawRect(dp(15)+cursor*unit,0,dp(17)+cursor*unit,getHeight(),paint);
            }
        });
        LinearLayout.LayoutParams track=(LinearLayout.LayoutParams)band.getLayoutParams();
        track.height=dp(16);track.leftMargin=dp(46);
        track.topMargin=0;
        right=edge(false);
        LinearLayout transport=row();
        transport.setGravity(android.view.Gravity.CENTER_VERTICAL);
        position=new TextView(owner);
        position.setTextSize(14);
        transport.addView(position,new LinearLayout.LayoutParams(0,-2,1.6f));
        playback=action(transport,"Play range",this::togglePlayback);
        seek=add(new SeekBar(a));
        seek.setMinimumHeight(dp(48));
        seek.setContentDescription("Frame position");
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int progress,boolean user){
                if(user){
                    generation++;
                    stage.stop();at=window.start+progress;updatePosition();resetGif();
                    s.removeCallbacks(seekPreview);s.postDelayed(seekPreview,260);
                }
            }
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){s.removeCallbacks(seekPreview);previewFrame();}
        });
        removeAudio=add(new CheckBox(a));
        removeAudio.setText("Remove audio from MP4 copy");
        removeAudio.setMinHeight(dp(48));
        removeAudio.setVisibility(View.GONE);
        LinearLayout actions=row();
        action(actions,"Range…",this::editRange);
        create=primary(actions,"Create GIF preview",()->produce(true));
        trim=primary(actions,"Prepare MP4 trim",this::trim);
        still=primary(actions,local?"Save frame to library":"Export frame…",()->produce(false));
        strip=row();
        timing=button("Timing & markers",this::toggleTiming);
        fine=add(new CheckBox(a));
        fine.setText(R.string.fine_timing);
        fine.setMinHeight(dp(48));
        fine.setOnCheckedChangeListener((v,checked)->{
            if(duration>0){configureSeek();updateLabels();}
        });
        LinearLayout steps=row();
        backStep=action(steps,"−100 ms",()->nudge(-1));
        nextStep=action(steps,"+100 ms",()->nudge(1));
        action(steps,"Exact…",this::go);
        LinearLayout marks=row();
        action(marks,"Start here",()->{
            start=at;
            if(end<=start)end=(int)Math.min(start+3000L,duration);
            updateLabels();previewFrame();
        });
        action(marks,"End here",()->{
            if(at==0){message.setText(R.string.video_end);return;}
            end=at==duration-1?duration:at;
            if(start>=end)start=Math.max(0,end-3000);
            updateLabels();previewFrame();
        });
        TextView markerHelp=label("Name a frame or range to return to it later on this device.");
        Button markers=button("Markers and ranges…",this::markers);
        precision=new View[]{fine,steps,marks,markerHelp,markers};
        visible(false,precision);
        quality=add(new Spinner(a));
        quality.setContentDescription("GIF size and frame rate");
        ArrayAdapter<String> adapter=new ArrayAdapter<>(a,android.R.layout.simple_spinner_item,
                new String[]{"Compact · 240 px · 6 fps","Balanced · 360 px · 10 fps","Detailed · 480 px · 12 fps"});
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        quality.setAdapter(adapter);quality.setSelection(1);
        direction=add(new Spinner(a));
        direction.setContentDescription("GIF playback direction");
        ArrayAdapter<String> modes=new ArrayAdapter<>(a,android.R.layout.simple_spinner_item,
                new String[]{"Forward","Reverse","Ping-pong"});
        modes.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        direction.setAdapter(modes);
        quality.setMinimumHeight(dp(48));
        direction.setMinimumHeight(dp(48));
        estimate=label("");
        AdapterView.OnItemSelectedListener options=new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> v,View row,int i,long rowId){
                if(duration==0||busy||closed)return;
                updateLabels();
                if(gif!=null)previewFrame();
            }
            public void onNothingSelected(AdapterView<?> v){}
        };
        direction.setOnItemSelectedListener(options);
        quality.setOnItemSelectedListener(options);
        frames=new View[]{
            label("Single JPEG uses the current frame. Storyboard and ZIP sample six frames across the selection."),
            button(local?"Save storyboard to library":"Export storyboard…",()->sequence(false)),
            label("One JPEG contact sheet with six timestamps."),
            button("Export 6 JPEG frames as ZIP…",()->sequence(true)),
            label("Six separate JPEGs in one ZIP in Android Files.")
        };
        trimHelp=label("MP4 copies start at the first keyframe in the range, sometimes later than the preview. Use Range… → Full video to start with the entire clip. Check the actual start and sound before saving. Allow space for the preview and the saved copy (up to 2 GiB each).");
        select(Mode.GIF);
        working(true,false);message.setText(R.string.video_read);
        io.execute(()->{
            MediaMetadataRetriever reader=new MediaMetadataRetriever();
            try{
                requireActive();
                reader.setDataSource(source().getAbsolutePath());
                int length=value(reader,MediaMetadataRetriever.METADATA_KEY_DURATION);
                boolean sound="yes".equals(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO));
                if(length<=0)throw new IOException();
                sourceWidth=value(reader,MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
                sourceHeight=value(reader,MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
                JSONObject item=store.row(id);
                if(item==null)throw new IOException();
                title=item.optString("name","Video").replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]"," ").trim();
                if(title.length()>140)title=title.substring(0,140);
                ui(()->{
                    hasAudio=sound;
                    duration=length;end=Math.min(duration,3000);
                    configureSeek();working(false,false);
                    previewFrame();loadStrip();
                });
            }catch(Exception e){
                ui(()->{
                    for(int i=1;i<body.getChildCount();i++)body.getChildAt(i).setVisibility(View.GONE);
                    message.setText(R.string.video_unavailable);
                });
            }finally{releaseReader(reader);}
        });
    }
    private static void visible(boolean show,View... views){
        for(View v:views)v.setVisibility(show?View.VISIBLE:View.GONE);
    }
    private void toggleTiming(){
        boolean open=fine.getVisibility()!=View.VISIBLE;
        visible(open,precision);
        timing.setText(open?"Hide timing & markers":"Timing & markers");
        if(open)timing.post(()->{
            if(!closed&&fine.getVisibility()==View.VISIBLE){
                ScrollView scroll=(ScrollView)body.getParent();
                int top=((View)position.getParent()).getTop();
                scroll.scrollTo(0,Math.max(top,fine.getBottom()+dp(52)-scroll.getHeight()));
            }
        });
    }
    private void select(Mode next){
        stage.stop();
        mode=next;
        for(int i=0;i<tabs.length;i++){
            boolean selected=i==mode.ordinal();
            Button tab=tabs[i];
            tab.setSelected(selected);
            tab.setTextColor(selected?0xff102648:0xffd4e3ff);
            tab.setBackgroundTintList(android.content.res.ColorStateList.valueOf(selected?0xffb5ceff:0xff273349));
        }
        visible(mode==Mode.GIF,create,quality,direction,estimate);
        visible(mode==Mode.TRIM,trim,trimHelp);
        visible(mode==Mode.TRIM&&hasAudio,removeAudio);
        visible(mode==Mode.FRAMES,still);
        visible(mode==Mode.FRAMES,frames);
        if(duration>0){
            updateLabels();
            if(gif==null)previewFrame();
        }
    }
    private void previewStatus(String status){
        playback.setText(stage.active()?"Stop preview":"Play range");
        if(status!=null)message.setText(status);
        band.invalidate();
    }
    private void togglePlayback(){
        if(stage.active()){stage.stop();return;}
        // Flush any pending scrub so stopping reveals the requested frame.
        previewFrame();
        int request=generation;
        ((ScrollView)body.getParent()).smoothScrollTo(0,0);
        stage.loading();
        io.execute(()->{
            try{
                requireActive();
                File file=source();
                ui(()->{
                    if(stage.active()&&request==generation&&!busy)stage.play(file,selection(),band);
                });
            }catch(Exception error){
                ui(()->{if(request==generation)stage.failed();});
            }
        });
    }
    private SeekBar edge(boolean first){
        LinearLayout lane=row();
        lane.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView name=new TextView(owner);
        name.setText(first?"Start":"End");
        name.setTextSize(15);
        lane.addView(name,new LinearLayout.LayoutParams(dp(46),-2));
        SeekBar control=new SeekBar(owner);
        control.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        int tint=first?0xff238db0:0xffd98a30;
        control.setThumbTintList(android.content.res.ColorStateList.valueOf(tint));
        control.setProgressTintList(android.content.res.ColorStateList.valueOf(tint));
        control.setContentDescription(first?"Trim start":"Trim end");
        lane.addView(control,new LinearLayout.LayoutParams(0,dp(52),1));
        control.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int ms,boolean user){
                if(!user||busy||duration==0)return;
                stage.stop();
                VideoSelection next=selection().withEdge(first,ms);
                start=next.start;end=next.end;
                at=first?start:end-1;
                generation++;resetGif();configureSeek();updateLabels();
                seek.removeCallbacks(seekPreview);seek.postDelayed(seekPreview,180);
            }
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){if(!busy&&duration>0)previewFrame();}
        });
        return control;
    }
    private LinearLayout row(){
        LinearLayout row=add(new LinearLayout(owner));
        row.setOrientation(LinearLayout.HORIZONTAL);
        ((LinearLayout.LayoutParams)row.getLayoutParams()).topMargin=0;
        return row;
    }
    private Button primary(LinearLayout row,String label,Runnable run){
        Button b=action(row,label,run);
        ((LinearLayout.LayoutParams)b.getLayoutParams()).weight=2;
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff85dfcb));
        b.setTextColor(0xff093b34);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        return b;
    }
    private Button action(LinearLayout row,String label,Runnable run){
        Button button=new Button(owner);
        button.setAllCaps(false);button.setText(label);button.setMinHeight(dp(48));
        button.setPadding(dp(2),dp(4),dp(2),dp(4));
        row.addView(button,new LinearLayout.LayoutParams(0,-2,1));
        button.setOnClickListener(v->{if(!busy&&!closed)run.run();});
        return button;
    }
    private void configureSeek(){
        window=VideoSelection.window(duration,at,fine.isChecked());
        fine.setText(fine.isChecked()?owner.getString(R.string.fine_window,
                VideoSelection.seconds(window.start),VideoSelection.seconds(window.end)):owner.getString(R.string.fine_timing));
        seek.setMax(window.end-window.start-1);
        seek.setKeyProgressIncrement(fine.isChecked()?10:100);
        seek.setProgress(at-window.start);
        backStep.setText(fine.isChecked()?"−10 ms":"−100 ms");
        nextStep.setText(fine.isChecked()?"+10 ms":"+100 ms");
    }
    private void nudge(int sign){
        jump(VideoSelection.step(at,sign*(fine.isChecked()?10:100),duration));
    }
    private void jump(int ms){
        at=ms;
        if(at<window.start||at>=window.end)configureSeek();
        else seek.setProgress(at-window.start);
        updateLabels();previewFrame();
    }
    private void loadStrip(){
        VideoSelection whole=new VideoSelection(duration,0,duration);
        for(int i=0;i<thumbnails.length;i++){
            int time=whole.sample(i,thumbnails.length);
            Button cell=action(strip,VideoSelection.seconds(time),()->jump(time));
            cell.setTextSize(11);
            cell.setEnabled(false);
            thumbnails[i]=cell;
        }
        io.execute(()->{
            MediaMetadataRetriever r=new MediaMetadataRetriever();
            try{
                requireActive();r.setDataSource(source().getAbsolutePath());
                for(int i=0;i<thumbnails.length&&!closed;i++){
                    int time=whole.sample(i,thumbnails.length);
                    Button cell=thumbnails[i];
                    Bitmap thumb=extract(r,time,128);
                    ui(()->{
                        android.graphics.drawable.BitmapDrawable icon=new android.graphics.drawable.BitmapDrawable(owner.getResources(),thumb);
                        float scale=dp(42)/(float)Math.max(thumb.getWidth(),thumb.getHeight());
                        icon.setBounds(0,0,Math.round(thumb.getWidth()*scale),Math.round(thumb.getHeight()*scale));
                        cell.setCompoundDrawables(null,icon,null,null);
                        cell.setContentDescription("Seek to "+VideoSelection.seconds(time)+" s");
                        cell.setEnabled(!busy);
                    });
                }
            }catch(Exception unavailable){ui(()->strip.setVisibility(View.GONE));}
            finally{releaseReader(r);}
        });
    }
    private EditText seconds(LinearLayout form,String label,int ms){
        TextView title=new TextView(owner);title.setText(label);form.addView(title);
        EditText field=new EditText(owner);
        field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        field.setSelectAllOnFocus(true);
        field.setContentDescription(label);
        field.setText(VideoSelection.seconds(ms));form.addView(field);
        return field;
    }
    private void go(){timeDialog(false);}
    private void editRange(){timeDialog(true);}
    private void timeDialog(boolean both){
        LinearLayout form=new LinearLayout(owner);
        form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(24),dp(8),dp(24),0);
        EditText first=seconds(form,both?"Start in seconds":"Time in seconds",both?start:at);
        EditText last=both?seconds(form,"End in seconds (exclusive)",end):null;
        if(both&&mode==Mode.TRIM){
            Button full=new Button(owner);
            full.setText("Full video");
            full.setAllCaps(false);
            full.setOnClickListener(v->{
                first.setText("0");
                last.setText(VideoSelection.seconds(duration));
            });
            form.addView(full);
        }
        AlertDialog edit=new AlertDialog.Builder(owner).setTitle(both?"Set range":"Go to time").setView(form)
                .setNegativeButton("Cancel",null).setPositiveButton("Apply",null).show();
        edit.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(closed||busy){edit.dismiss();return;}
            EditText input=first;
            try{
                int ms=VideoSelection.parse(first.getText().toString(),duration);
                if(both){
                    input=last;
                    VideoSelection value=new VideoSelection(duration,ms,VideoSelection.parse(last.getText().toString(),duration));
                    start=value.start;end=value.end;
                }
                edit.dismiss();jump(Math.min(duration-1,ms));
            }catch(IllegalArgumentException invalid){
                input.requestFocus();
                input.setError("Use seconds through "+VideoSelection.seconds(duration)+" with up to three decimals. End must follow start.");
            }
        });
    }
    private VideoSelection selection(){return new VideoSelection(duration,start,end);}
    private void updatePosition(){
        band.invalidate();
        position.setText(String.format(Locale.ROOT,"Frame %.3f / %.3f s",at/1000d,duration/1000d));
        String span=fine.isChecked()?" · "+VideoSelection.seconds(window.start)+"–"+VideoSelection.seconds(window.end)+" s":"";
        seek.setContentDescription("Frame position "+VideoSelection.seconds(at)+" s"+span);
    }
    private void updateLabels(){
        updatePosition();
        left.setMax(duration);right.setMax(duration);
        left.setProgress(start);right.setProgress(end);
        left.setKeyProgressIncrement(fine.isChecked()?10:100);
        right.setKeyProgressIncrement(fine.isChecked()?10:100);
        if(Build.VERSION.SDK_INT>=30){
            left.setStateDescription(VideoSelection.seconds(start)+" seconds");
            right.setStateDescription(VideoSelection.seconds(end)+" seconds, exclusive");
        }
        String hint=mode==Mode.GIF?"GIF · 0.1–60 s · Silent":mode==Mode.TRIM?"MP4 · At least 0.1 s · Keyframe cut":"JPEG · Frame or six samples";
        range.setText(String.format(Locale.ROOT,"%.3f – %.3f s  ·  %.3f s selected\n%s",
                start/1000d,end/1000d,(end-start)/1000d,hint));
        updatePlan();
    }
    private void updatePlan(){
        boolean valid=selection().canGif();
        create.setEnabled(!busy&&valid&&gif==null);
        if(valid){
            VideoGif.Clip clip=gifPlan();
            int format=clip.mode==VideoGif.Clip.BOUNCE?R.string.gif_bounce_estimate:R.string.gif_estimate;
            int q=quality.getSelectedItemPosition();
            double scale=Math.min(1d,sides[q]/(double)Math.max(1,Math.max(sourceWidth,sourceHeight)));
            long pixels=Math.max(1L,Math.round(sourceWidth*scale))*Math.max(1L,Math.round(sourceHeight*scale));
            double upper=clip.count*(1024+pixels*1.6)/1048576;
            estimate.setText(owner.getString(format,clip.count,VideoSelection.seconds(Math.round((end-start)/10f)*10))+
                String.format(Locale.ROOT,"\nSize budget ~%.1f MiB · compression varies",upper)+
                (clip.count>144?"\nLong export. Lower quality for fewer frames and faster encoding.":""));
        }else estimate.setText(R.string.gif_invalid_range);
        trim.setEnabled(!busy&&selection().canTrim());
        visible(mode==Mode.TRIM&&hasAudio,removeAudio);
        create.setAlpha(create.isEnabled()?1f:.45f);
        trim.setAlpha(trim.isEnabled()?1f:.45f);
        still.setAlpha(still.isEnabled()?1f:.45f);
    }
    @Override void working(boolean state,boolean write){
        if(state)stage.stop();
        super.working(state,write);
        for(int i=1;i<body.getChildCount();i++){
            View view=body.getChildAt(i);
            if(view instanceof LinearLayout){
                LinearLayout group=(LinearLayout)view;
                for(int j=0;j<group.getChildCount();j++){
                    View child=group.getChildAt(j);
                    child.setEnabled(!state&&(group!=strip||child.getContentDescription()!=null));
                }
            }
        }
        if(duration>0)updateLabels();
        if(gif!=null)lockGifReview();
    }
    private void lockGifReview(){
        for(Button tab:tabs)tab.setEnabled(false);
        playback.setEnabled(false);
        create.setEnabled(false);
        create.setAlpha(.45f);
    }
    private interface MarkerTask {
        void apply(VideoSelection.Markers markers)throws Exception;
    }
    private void markerTask(MarkerTask task,boolean write){
        working(true,write);
        io.execute(()->{
            try{
                requireActive();source();
                VideoSelection.Markers markers=new VideoSelection.Markers(store.root,original,duration);
                task.apply(markers);
                java.util.List<VideoSelection.Marker> values=markers.list();
                ui(()->{working(false,false);markerDialog(values);});
            }catch(Exception e){
                ui(()->{working(false,false);message.setText(R.string.marker_error);});
            }
        });
    }
    private void markers(){markerTask(values->{},false);}
    private void markerDialog(java.util.List<VideoSelection.Marker> values){
        String[] choices=new String[values.size()+2];
        choices[0]="Name current time · "+VideoSelection.seconds(at)+" s";
        choices[1]="Name selected range";
        for(int i=0;i<values.size();i++)choices[i+2]=values.get(i).toString();
        new AlertDialog.Builder(owner).setTitle("Local markers · "+values.size()+" / 48")
                .setItems(choices,(d,index)->{
                    if(index<2){
                        EditText name=new EditText(owner);
                        name.setSingleLine(true);name.setHint("Marker name");
                        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(60)});
                        AlertDialog edit=new AlertDialog.Builder(owner).setTitle(choices[index]).setView(name)
                                .setNegativeButton("Cancel",null).setPositiveButton("Save",null).show();
                        edit.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                            String text=name.getText().toString().trim();
                            if(text.isEmpty()){name.setError("Enter a name.");return;}
                            edit.dismiss();
                            markerTask(m->m.add(text,index==0?at:start,index==0?at:end),true);
                        });
                    }else{
                        VideoSelection.Marker marker=values.get(index-2);
                        new AlertDialog.Builder(owner).setTitle(marker.toString())
                                .setPositiveButton("Go to marker",(dialog,which)->{
                                    if(marker.start<marker.end){start=marker.start;end=marker.end;}
                                    jump(marker.start);
                                    ((ScrollView)body.getParent()).smoothScrollTo(0,0);
                                })
                                .setNeutralButton("Delete marker",(dialog,which)->markerTask(m->m.remove(marker),true))
                                .setNegativeButton("Cancel",null).show();
                    }
                }).setNegativeButton("Close",null).show();
    }
    private void sequence(boolean zip){copyRange(zip?"Frames":"Storyboard",zip?".zip":".jpg",false,zip);}
    private void trim(){copyRange(removeAudio.isChecked()?"Silent trim":"Trim",".mp4",true,false);}

    private static final class ClipReview {
        final VideoCopies.Trim copy;
        final int durationMs;
        final Bitmap first;
        ClipReview(File result,VideoCopies.Trim copy)throws Exception{
            this.copy=copy;
            MediaMetadataRetriever reader=new MediaMetadataRetriever();
            try{
                reader.setDataSource(result.getAbsolutePath());
                durationMs=value(reader,MediaMetadataRetriever.METADATA_KEY_DURATION);
                if(durationMs<=0)throw new IOException();
                first=extract(reader,0,480);
            }finally{releaseReader(reader);}
        }
    }

    private void reviewClip(File result,String suffix,VideoSelection selection,ClipReview clip){
        if(pending!=null)pending.delete();
        pending=result;
        message.setText(R.string.trim_ready);
        LinearLayout content=new LinearLayout(owner);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24),dp(8),dp(24),dp(8));
        ImageView first=new ImageView(owner);
        first.setImageBitmap(clip.first);
        first.setContentDescription("First frame of MP4 copy");
        first.setScaleType(ImageView.ScaleType.FIT_CENTER);
        content.addView(first,new LinearLayout.LayoutParams(-1,dp(136)));
        TextView details=new TextView(owner);
        details.setTextSize(16);
        String sound=clip.copy.audio?"AAC audio included":"No audio track";
        details.setText(String.format(Locale.ROOT,
            "%s · %.3f s · %s\nRequested %.3f–%.3f s\nKeyframe start %.6f s\nThe last sample may end before or after the requested cut.\n%s",
            sound,clip.durationMs/1000d,android.text.format.Formatter.formatFileSize(owner,result.length()),
            selection.start/1000d,selection.end/1000d,clip.copy.startUs/1000000d,
            standalone?"Save a new item in "+destination:"Choose a new file in Android Files"));
        content.addView(details);
        ScrollView scroll=new ScrollView(owner);scroll.addView(content);
        new AlertDialog.Builder(owner).setTitle("Save MP4 copy?").setView(scroll)
            .setPositiveButton(standalone?"Save to library":"Export…",(d,w)->sendCopy(result,suffix,"video/mp4"))
            .setNegativeButton("Discard",(d,w)->discardClip(result))
            .setOnCancelListener(d->discardClip(result))
            .setOnDismissListener(d->first.setImageDrawable(null)).show();
    }

    private void discardClip(File result){
        if(pending==result)pending=null;
        result.delete();
        message.setText(R.string.trim_discarded);
    }
    private void copyRange(String label,String ext,boolean mp4,boolean zip){
        VideoSelection range=selection();
        boolean silent=mp4&&removeAudio.isChecked();
        seek.removeCallbacks(seekPreview);
        generation++;
        if(gif!=null)preview.frame(null);
        resetGif();
        working(true,false);message.setText(owner.getString(R.string.video_working,label));
        ((ScrollView)body.getParent()).smoothScrollTo(0,0);
        io.execute(()->{
            File temp=null;
            try{
                requireActive();
                File video=source();
                temp=scratch(ext);
                VideoCopies.Progress progress=(done,total)->{
                    if(closed||owner.isDestroyed()||owner.isFinishing()||Thread.currentThread().isInterrupted())
                        throw new InterruptedIOException();
                    ui(()->message.setText(owner.getString(R.string.video_progress,label,done,total)));
                };
                long actual;
                ClipReview clip;
                if(mp4){
                    VideoCopies.Trim copy=VideoCopies.trim(video,temp,range,silent,progress,
                            ()->closed||owner.isDestroyed()||owner.isFinishing());
                    actual=copy.startUs;
                    requireActive();
                    clip=new ClipReview(temp,copy);
                }else{
                    clip=null;
                    VideoCopies.sequence(video,temp,range,zip,progress);
                    actual=range.start*1000L;
                }
                requireActive();source();
                File result=temp;
                String suffix=label+" "+actual/1000+"-"+range.end+ext;
                owner.runOnUiThread(()->{
                    if(closed||owner.isDestroyed()||owner.isFinishing()){result.delete();return;}
                    working(false,false);
                    if(!mp4){
                        sendCopy(result,suffix,zip?"application/zip":"image/jpeg");
                        return;
                    }
                    reviewClip(result,suffix,range,clip);
                });
                temp=null;
            }catch(Exception e){
                ui(()->{
                    working(false,false);
                    if(mp4&&"Unsupported audio".equals(e.getMessage())&&removeAudio.getVisibility()==View.VISIBLE){
                        message.setText("Cannot copy this audio. Select Remove audio to make a silent MP4.");
                        return;
                    }
                    if(mp4&&"Trim space".equals(e.getMessage())){
                        message.setText("Not enough space for the MP4 copy. Free space or shorten the range.");
                        return;
                    }
                    if(mp4&&"Trim size".equals(e.getMessage())){
                        message.setText("The MP4 copy exceeds 2 GiB. Shorten the range.");
                        return;
                    }
                    message.setText(mp4?"Cannot trim. Check storage and include a keyframe. Use AVC or HEVC with optional AAC."
                            :"Could not decode all frames. Try a different range.");
                });
            }finally{if(temp!=null)temp.delete();}
        });
    }
    private File source()throws IOException {
        OfflineStore.Snapshot snapshot=store.current;
        OfflineStore.Ref ref=snapshot==null?null:snapshot.ref(id,"media");
        if(ref==null||!ref.type.startsWith("video/")||!store.complete(ref)||closed)throw new IOException();
        if(original==null)original=ref.name;
        if(!original.equals(ref.name))throw new IOException();
        return store.target(ref);
    }
    private static int value(MediaMetadataRetriever r,int key){return Integer.parseInt(r.extractMetadata(key));}
    private static void releaseReader(MediaMetadataRetriever r){try{r.release();}catch(Exception ignored){}}
    static Bitmap extract(MediaMetadataRetriever r,int ms,int side)throws Exception{
        return new FrameSize(r,side).read(r,ms,null);
    }
    private static final class FrameSize {
        final int width,height;
        FrameSize(MediaMetadataRetriever r,int side)throws IOException{
            int w=value(r,MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            int h=value(r,MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            if(w<=0||h<=0)throw new IOException();
            String rot=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if("90".equals(rot)||"270".equals(rot)){int x=w;w=h;h=x;}
            double scale=Math.min(1d,side/(double)Math.max(w,h));
            if(Build.VERSION.SDK_INT<27&&(long)w*h>16000000)throw new IOException();
            width=Math.max(1,(int)Math.round(w*scale));
            height=Math.max(1,(int)Math.round(h*scale));
        }
        Bitmap read(MediaMetadataRetriever r,int ms,VideoGif.Cost cost)throws Exception{
            long start=cost==null?0:System.nanoTime();
            Bitmap image=Build.VERSION.SDK_INT>=27
                ?r.getScaledFrameAtTime(ms*1000L,MediaMetadataRetriever.OPTION_CLOSEST,width,height)
                :r.getFrameAtTime(ms*1000L,MediaMetadataRetriever.OPTION_CLOSEST);
            if(cost!=null)cost.extract+=System.nanoTime()-start;
            if(image==null)throw new IOException();
            if(image.getWidth()==width&&image.getHeight()==height)return image;
            start=cost==null?0:System.nanoTime();
            Bitmap smaller=null;
            try{
                smaller=Bitmap.createScaledBitmap(image,width,height,true);
                return smaller;
            }finally{
                if(smaller!=image)image.recycle();
                if(cost!=null)cost.scale+=System.nanoTime()-start;
            }
        }
    }
    private void retryGif(String status){
        message.setText(status);
        gifAction.setText("Retry GIF preview");
        gifAction.setVisibility(View.VISIBLE);
        gifAction.setEnabled(selection().canGif());
    }
    private void resetGif(){
        for(Button tab:tabs)tab.setEnabled(!busy);
        playback.setEnabled(!busy);
        gifAction.setVisibility(View.GONE);
        if(pending==gif)pending=null;
        if(gif!=null){
            gif.delete();gif=null;
            if(!closed)updatePlan();
        }
        preview.clearAnimationPreview();saveGif.setVisibility(View.GONE);
    }
    private void previewFrame(){
        stage.stop();
        seek.removeCallbacks(seekPreview);
        resetGif();
        int request=++generation,time=at;
        message.setText(standalone?"Copies go to "+destination:"Export a copy with Android Files.");
        io.execute(()->{
            if(closed||request!=generation)return;
            MediaMetadataRetriever r=new MediaMetadataRetriever();
            try{
                r.setDataSource(source().getAbsolutePath());
                final Bitmap bitmap=extract(r,time,640);
                ui(()->{if(request==generation)preview.frame(bitmap);else bitmap.recycle();});
            }catch(Exception e){ui(()->{if(request==generation){preview.frame(null);message.setText(R.string.frame_error);}});}
            finally{releaseReader(r);}
        });
    }
    private VideoGif.Clip gifPlan(){
        return new VideoGif.Clip(duration,start,end,rates[quality.getSelectedItemPosition()],direction.getSelectedItemPosition());
    }
    static void encode(MediaMetadataRetriever reader,File temp,VideoGif.Clip clip,int side,
                       java.util.function.BooleanSupplier canceled,java.util.function.IntConsumer progress)throws Exception{
        encode(reader,temp,clip,side,canceled,progress,null,true);
    }
    static void encode(MediaMetadataRetriever reader,File temp,VideoGif.Clip clip,int side,
                       java.util.function.BooleanSupplier canceled,java.util.function.IntConsumer progress,
                       VideoGif.Cost cost,boolean reuse)throws Exception{
        boolean complete=false;
        try{
            if(canceled.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            long start=cost==null?0:System.nanoTime();
            FrameSize size=new FrameSize(reader,side);
            if(cost!=null)cost.setup=System.nanoTime()-start;
            VideoGif.render(temp,clip,size.width,size.height,(ms,pixels)->{
                Bitmap bitmap=size.read(reader,ms,cost);
                try{
                    long begin=cost==null?0:System.nanoTime();
                    bitmap.getPixels(pixels,0,size.width,0,0,size.width,size.height);
                    if(cost!=null)cost.copy+=System.nanoTime()-begin;
                }finally{bitmap.recycle();}
            },canceled,progress,OfflineStore.RESERVE+4L*1024*1024,cost,reuse);
            complete=true;
        }finally{if(!complete)temp.delete();}
    }
    private void produce(boolean animated){
        final VideoGif.Clip clip=animated?gifPlan():null;
        seek.removeCallbacks(seekPreview);
        generation++;
        resetGif();
        final int time=at,q=quality.getSelectedItemPosition();
        ((ScrollView)body.getParent()).smoothScrollTo(0,0);
        working(true,false);
        message.setText(animated?"Encoding GIF …":"Extracting frame …");
        if(animated){
            dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).setText("Close editor");
            stopGif=false;
            gifAction.setText("Stop rendering");
            gifAction.setVisibility(View.VISIBLE);
            gifAction.setEnabled(true);
        }
        io.execute(()->{
            File temp=null;
            MediaMetadataRetriever r=new MediaMetadataRetriever();
            try{
                requireActive();
                r.setDataSource(source().getAbsolutePath());
                temp=scratch(animated?".gif":".jpg");
                if(animated){
                    encode(r,temp,clip,sides[q],()->stopGif||closed||owner.isDestroyed(),next->{
                        if(next==1||next%4==0||next==clip.count)
                            ui(()->{if(!stopGif)message.setText(owner.getString(R.string.gif_progress,next,clip.count));});
                    });
                }else try(BufferedOutputStream out=new BufferedOutputStream(new FileOutputStream(temp))){
                    Bitmap bitmap=extract(r,time,2560);
                    try{if(!bitmap.compress(Bitmap.CompressFormat.JPEG,96,out))throw new IOException();}
                    finally{bitmap.recycle();}
                }
                source();requireActive();
                final File result=temp;
                boolean safePreview=animated&&result.length()<=Math.min(48L*1024*1024,Runtime.getRuntime().maxMemory()/6);
                final Movie movie=safePreview&&Build.VERSION.SDK_INT<28?Movie.decodeFile(result.getPath()):null;
                final android.graphics.drawable.Drawable drawable=safePreview&&Build.VERSION.SDK_INT>=28
                    ?ImageDecoder.decodeDrawable(ImageDecoder.createSource(result)):null;
                owner.runOnUiThread(()->{
                    if(closed||owner.isDestroyed()||owner.isFinishing()){result.delete();return;}
                    working(false,false);
                    if(animated){
                        if(stopGif){result.delete();retryGif("Rendering stopped. Nothing saved.");return;}
                        gif=result;saveGif.setVisibility(View.VISIBLE);
                        lockGifReview();
                        gifAction.setText("Discard GIF preview");
                        if(drawable!=null||movie!=null)preview.play(movie,drawable);
                        message.setText("GIF ready · Not saved\n"+(standalone?"Save to "+destination:"Choose a file in Android Files")+
                            " · "+android.text.format.Formatter.formatFileSize(owner,gif.length())+
                            (drawable==null&&movie==null?" · Preview unavailable":" · Tap to replay"));
                        ((ScrollView)body.getParent()).smoothScrollTo(0,0);
                    }else send(result,false);
                });
                temp=null;
            }catch(Exception e){
                ui(()->{
                    working(false,false);
                    if(!animated){message.setText(R.string.clip_error);return;}
                    retryGif(stopGif?"Rendering stopped. Nothing saved.":"GIF space".equals(e.getMessage())
                        ?"Not enough free space. Free storage or reduce quality.":owner.getString(R.string.clip_error));
                });
            }finally{if(temp!=null)temp.delete();releaseReader(r);}
        });
    }
    @Override void localCopySaved(File file,String itemId){
        if(file==gif&&owner instanceof MainActivity){
            Toast.makeText(owner,"GIF saved to "+destination,Toast.LENGTH_SHORT).show();
            ((MainActivity)owner).showSavedGif(store,itemId);
        }else super.localCopySaved(file,itemId);
    }
    private void send(File file,boolean animated){
        String suffix=animated?"clip "+start+"-"+end+".gif":"frame "+at+".jpg";
        String type=animated?"image/gif":"image/jpeg";
        sendCopy(file,suffix,type);
    }
    private void sendCopy(File file,String suffix,String type){
        if(pending!=null&&pending!=file&&pending!=gif)pending.delete();
        pending=file;
        String filename=title+" - "+suffix;
        if(standalone&&!type.equals("application/zip")){saveLocal(file,filename,type,new JSONObject());return;}
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(type).putExtra(Intent.EXTRA_TITLE,filename);
        try{
            working(true,false);
            if(file==gif)message.setText("Choose where to save the GIF in Files.");
            pickers.put(owner,new WeakReference<>(this));owner.startActivityForResult(intent,EXPORT);
        }catch(Exception e){
            pickers.remove(owner);working(false,false);message.setText(R.string.picker_error);
        }
    }
    static boolean result(Activity owner,int code,int result,Intent data){
        if(code!=EXPORT)return false;
        WeakReference<VideoTools> ref=pickers.remove(owner);
        VideoTools tools=ref==null?null:ref.get();
        if(tools==null||tools.closed){
            Toast.makeText(owner,"Export interrupted. Select your video again.",Toast.LENGTH_LONG).show();
        }else tools.export(result==Activity.RESULT_OK&&data!=null?data.getData():null);
        return true;
    }
    private void export(Uri uri){
        if(uri==null||!"content".equals(uri.getScheme())){
            working(false,false);
            if(pending!=null&&pending==gif)message.setText("Export cancelled. GIF not saved. Tap Export GIF to retry.");
            else message.setText(R.string.export_cancel);
            return;
        }
        final File file=pending;
        working(true,true);message.setText(R.string.export_working);
        io.execute(()->{
            try{
                requireActive();source();
                try(InputStream in=new FileInputStream(file);OutputStream out=owner.getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IOException();
                    byte[] b=new byte[32768];int n;
                    while((n=in.read(b))!=-1)out.write(b,0,n);
                }
                ui(()->{
                    working(false,false);
                    if(file==gif){resetGif();message.setText("GIF saved in Files.");}
                    else message.setText(R.string.export_done);
                });
            }catch(Exception e){ui(()->{working(false,false);message.setText(R.string.export_error);});}
        });
    }
    @Override void release(){
        stage.stop();
        seek.removeCallbacks(seekPreview);
        pickers.remove(owner);
        if(pending!=null)pending.delete();
        resetGif();preview.frame(null);
    }
    private final class Preview extends ImageView {
        Bitmap image;
        Movie anim;
        long began;
        Preview(){
            super(VideoTools.this.owner);setScaleType(ScaleType.FIT_CENTER);
            if(Build.VERSION.SDK_INT<28)setLayerType(LAYER_TYPE_SOFTWARE,null);
        }
        void clearAnimationPreview(){
            if(getDrawable() instanceof android.graphics.drawable.Animatable)
                ((android.graphics.drawable.Animatable)getDrawable()).stop();
            setImageDrawable(null);anim=null;
        }
        void frame(Bitmap value){
            clearAnimationPreview();
            if(image!=null)image.recycle();
            image=value;
            setContentDescription(value==null?"Frame unavailable":"Selected video frame");
            invalidate();
        }
        void play(Movie value,android.graphics.drawable.Drawable drawable){
            frame(null);anim=value;
            if(Build.VERSION.SDK_INT>=28&&drawable instanceof android.graphics.drawable.AnimatedImageDrawable)
                ((android.graphics.drawable.AnimatedImageDrawable)drawable).setRepeatCount(0);
            setImageDrawable(drawable);
            setContentDescription("GIF preview. Tap to replay.");restart();
        }
        void restart(){
            if(getDrawable() instanceof android.graphics.drawable.Animatable){
                android.graphics.drawable.Animatable a=(android.graphics.drawable.Animatable)getDrawable();
                a.stop();a.start();
            }
            began=SystemClock.uptimeMillis();invalidate();
        }
        @Override protected void onDraw(Canvas c){
            c.drawColor(Color.BLACK);
            if(getDrawable()!=null){super.onDraw(c);return;}
            if(anim==null&&image==null)return;
            int w=anim==null?image.getWidth():anim.width(),h=anim==null?image.getHeight():anim.height();
            if(w<=0||h<=0)return;
            float scale=Math.min(getWidth()/(float)w,getHeight()/(float)h);
            c.save();c.translate((getWidth()-scale*w)/2,(getHeight()-scale*h)/2);c.scale(scale,scale);
            if(anim==null)c.drawBitmap(image,0,0,null);
            else{
                long elapsed=SystemClock.uptimeMillis()-began;
                int length=Math.max(1,anim.duration());
                anim.setTime((int)Math.min(elapsed,length-1));anim.draw(c,0,0);
                if(elapsed<length&&!closed)postInvalidateDelayed(33);
            }
            c.restore();
        }
    }
}
