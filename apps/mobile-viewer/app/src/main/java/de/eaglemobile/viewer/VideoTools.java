package de.eaglemobile.viewer;

import android.app.Activity;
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
    private final Preview preview;
    private final TextView position,range;
    private final SeekBar seek;
    private final Spinner quality;
    private final Button markStart,markEnd,create,frame,saveGif;
    private final EditText exact;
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
        preview=add(new Preview());
        preview.getLayoutParams().height=dp(170);
        preview.setContentDescription("Loading video frame");
        preview.setOnClickListener(v->{if(gif!=null)preview.restart();});
        saveGif=button(local?"Save GIF to library":"Export GIF…",()->{if(gif!=null)send(gif,true);});
        saveGif.setVisibility(View.GONE);
        position=label("");
        seek=add(new SeekBar(a));
        seek.setContentDescription("Frame position");
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int progress,boolean user){
                if(user){
                    at=progress;updateLabels();resetGif();
                    s.removeCallbacks(seekPreview);s.postDelayed(seekPreview,260);
                }
            }
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){s.removeCallbacks(seekPreview);previewFrame();}
        });
        exact=field("Frame time in seconds",12);
        exact.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        exact.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        exact.setOnEditorActionListener((v,action,e)->{if(!busy)go();return true;});
        button("Go to time",this::go);
        frame=button(local?"Save frame to library":"Export frame…",()->produce(false));
        range=label("");
        markStart=button("Set GIF start here",()->{
            start=Math.min(at,Math.max(0,duration-100));
            if(end-start<100||end-start>VideoGif.MAX_MS)end=Math.min(start+3000,duration);
            resetGif();updateLabels();previewFrame();
        });
        markEnd=button("Set GIF end here",()->{
            end=Math.max(100,at+1);
            if(end-start<100||end-start>VideoGif.MAX_MS)start=Math.max(0,end-VideoGif.MAX_MS);
            resetGif();updateLabels();previewFrame();
        });
        quality=add(new Spinner(a));
        quality.setContentDescription("GIF size and frame rate");
        ArrayAdapter<String> adapter=new ArrayAdapter<>(a,android.R.layout.simple_spinner_item,
                new String[]{"Compact · 240 px · 6 fps","Balanced · 360 px · 10 fps","Detailed · 480 px · 12 fps"});
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        quality.setAdapter(adapter);quality.setSelection(1);
        quality.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> v,View row,int i,long rowId){
                if(gif!=null&&!busy){resetGif();previewFrame();}
            }
            public void onNothingSelected(AdapterView<?> v){}
        });
        create=button("Create GIF preview",()->produce(true));
        working(true,false);message.setText("Reading video …");
        io.execute(()->{
            MediaMetadataRetriever reader=new MediaMetadataRetriever();
            try{
                requireActive();
                reader.setDataSource(source().getAbsolutePath());
                int length=value(reader,MediaMetadataRetriever.METADATA_KEY_DURATION);
                if(length<=0)throw new IOException();
                JSONObject item=store.row(id);
                if(item==null)throw new IOException();
                title=item.optString("name","Video").replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]"," ").trim();
                if(title.length()>140)title=title.substring(0,140);
                ui(()->{
                    duration=length;end=Math.min(duration,3000);
                    seek.setMax(duration-1);working(false,false);
                    if(duration<100)for(View v:new View[]{range,markStart,markEnd,quality,create})v.setVisibility(View.GONE);
                    updateLabels();previewFrame();
                });
            }catch(Exception e){
                ui(()->{
                    for(int i=1;i<body.getChildCount();i++)body.getChildAt(i).setVisibility(View.GONE);
                    message.setText("Use a downloaded, supported video. Originals stay unchanged.");
                });
            }finally{releaseReader(reader);}
        });
    }
    private void go(){
        try{
            double t=Double.parseDouble(exact.getText().toString().replace(',','.'));
            if(!(t>=0&&t*1000<=duration))throw new NumberFormatException();
            at=Math.min(duration-1,(int)Math.round(t*1000));
            owner.getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .hideSoftInputFromWindow(exact.getWindowToken(),0);
            seek.setProgress(at);updateLabels();previewFrame();
        }catch(NumberFormatException e){exact.setError("Enter a time within this video.");}
    }
    private void updateLabels(){
        exact.setText(String.format(Locale.ROOT,"%.3f",at/1000d));
        position.setText(String.format(Locale.ROOT,"Frame %.3f / %.3f s",at/1000d,duration/1000d));
        range.setText(String.format(Locale.ROOT,"Animated GIF · %.3f to %.3f s\nSelect up to 6 seconds. No audio.",start/1000d,end/1000d));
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
    private static Bitmap extract(MediaMetadataRetriever r,int ms,int side)throws Exception{
        int w=value(r,MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
        int h=value(r,MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
        if(w<=0||h<=0)throw new IOException();
        String rot=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
        if("90".equals(rot)||"270".equals(rot)){int x=w;w=h;h=x;}
        double scale=Math.min(1d,side/(double)Math.max(w,h));
        int width=Math.max(1,(int)Math.round(w*scale)),height=Math.max(1,(int)Math.round(h*scale));
        Bitmap image;
        if(Build.VERSION.SDK_INT>=27)image=r.getScaledFrameAtTime(ms*1000L,MediaMetadataRetriever.OPTION_CLOSEST,width,height);
        else{
            if((long)w*h>16000000)throw new IOException();
            image=r.getFrameAtTime(ms*1000L,MediaMetadataRetriever.OPTION_CLOSEST);
        }
        if(image==null)throw new IOException();
        if(image.getWidth()!=width||image.getHeight()!=height){
            Bitmap smaller=Bitmap.createScaledBitmap(image,width,height,true);
            if(smaller!=image)image.recycle();
            image=smaller;
        }
        return image;
    }
    private void resetGif(){
        if(gif!=null){gif.delete();gif=null;}
        preview.clearAnimationPreview();saveGif.setVisibility(View.GONE);
    }
    private void previewFrame(){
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
            }catch(Exception e){ui(()->{if(request==generation){preview.frame(null);message.setText("Could not decode this frame. Choose another position.");}});}
            finally{releaseReader(r);}
        });
    }
    private void produce(boolean animated){
        seek.removeCallbacks(seekPreview);
        generation++;
        resetGif();
        final int time=at,q=quality.getSelectedItemPosition();
        message.setText(animated?"Encoding GIF …":"Extracting frame …");
        working(true,false);
        io.execute(()->{
            File temp=null;
            MediaMetadataRetriever r=new MediaMetadataRetriever();
            try{
                requireActive();
                r.setDataSource(source().getAbsolutePath());
                temp=scratch(animated?".gif":".jpg");
                try(BufferedOutputStream out=new BufferedOutputStream(new FileOutputStream(temp))){
                    if(animated){
                        VideoGif.Clip clip=new VideoGif.Clip(duration,start,end,rates[q]);
                        VideoGif writer=null;
                        int[] pixels=null;
                        for(int i=0;i<clip.count;i++){
                            if(closed||owner.isDestroyed()||Thread.currentThread().isInterrupted())throw new IOException();
                            final int next=i+1;
                            ui(()->message.setText("Encoding GIF · "+next+" / "+clip.count));
                            Bitmap bitmap=extract(r,clip.timeMs(i),sides[q]);
                            try{
                                int width=bitmap.getWidth(),height=bitmap.getHeight();
                                if(writer==null){
                                    writer=new VideoGif(out,width,height);pixels=new int[width*height];
                                }
                                bitmap.getPixels(pixels,0,width,0,0,width,height);
                                writer.frame(pixels,clip.delayCs(i));
                            }finally{bitmap.recycle();}
                        }
                        writer.finish();
                    }else{
                        Bitmap bitmap=extract(r,time,2560);
                        try{if(!bitmap.compress(Bitmap.CompressFormat.JPEG,96,out))throw new IOException();}
                        finally{bitmap.recycle();}
                    }
                }
                source();requireActive();
                final File result=temp;
                final Movie movie=animated&&Build.VERSION.SDK_INT<28?Movie.decodeFile(result.getPath()):null;
                final android.graphics.drawable.Drawable drawable=animated&&Build.VERSION.SDK_INT>=28
                    ?ImageDecoder.decodeDrawable(ImageDecoder.createSource(result)):null;
                owner.runOnUiThread(()->{
                    if(closed||owner.isDestroyed()||owner.isFinishing()){result.delete();return;}
                    working(false,false);
                    if(animated){
                        gif=result;saveGif.setVisibility(View.VISIBLE);
                        if(drawable!=null||movie!=null)preview.play(movie,drawable);
                        message.setText(String.format(Locale.ROOT,"GIF · %.1f MB · %s",gif.length()/1048576d,
                                drawable==null&&movie==null?"Preview unavailable":"Tap to replay"));
                        ((ScrollView)body.getParent()).smoothScrollTo(0,0);
                    }else send(result,false);
                });
                temp=null;
            }catch(Exception e){
                ui(()->{working(false,false);message.setText("Could not export this selection. Try another frame or a shorter clip.");});
            }finally{if(temp!=null)temp.delete();releaseReader(r);}
        });
    }
    private void send(File file,boolean animated){
        if(pending!=null&&pending!=file&&pending!=gif)pending.delete();
        pending=file;
        String suffix=animated?"clip "+start+"-"+end+".gif":"frame "+at+".jpg";
        String type=animated?"image/gif":"image/jpeg";
        String filename=title+" - "+suffix;
        if(standalone){saveLocal(file,filename,type,new JSONObject());return;}
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(type).putExtra(Intent.EXTRA_TITLE,filename);
        try{
            working(true,false);
            pickers.put(owner,new WeakReference<>(this));owner.startActivityForResult(intent,EXPORT);
        }catch(Exception e){
            pickers.remove(owner);working(false,false);message.setText("No document picker is available.");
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
            working(false,false);message.setText("Export cancelled.");return;
        }
        final File file=pending;
        working(true,true);message.setText("Exporting copy …");
        io.execute(()->{
            try{
                requireActive();source();
                try(InputStream in=new FileInputStream(file);OutputStream out=owner.getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IOException();
                    byte[] b=new byte[32768];int n;
                    while((n=in.read(b))!=-1)out.write(b,0,n);
                }
                ui(()->{working(false,false);message.setText("Copy exported.");});
            }catch(Exception e){ui(()->{working(false,false);message.setText("Export failed. Check the destination and try again.");});}
        });
    }
    @Override void release(){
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
