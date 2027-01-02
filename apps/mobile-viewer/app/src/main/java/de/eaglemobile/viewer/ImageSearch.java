package de.eaglemobile.viewer;

import android.content.ClipData;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.widget.ImageView;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;

/** Explicit local review followed by an optional Android Sharesheet handoff. */
final class ImageSearch extends MediaSheet {
    private final MainActivity activity;
    private final OfflineStore.Snapshot snapshot;
    private final OfflineStore.Ref ref;

    private GifFrames frames;
    private ImageView image;
    private Button send,previous,next;
    private SeekBar slider;
    private TextView position;
    private byte[] ready;
    private int selected;

    ImageSearch(MainActivity activity,String id){
        super(activity,activity.activeStorage(),true,activity.deviceExecutor(),()->{},"Reverse image search");
        this.activity=activity;
        snapshot=store.current;
        ref=snapshot.ref(id,"media");
        working(true,false);
        message.setText(R.string.search_preparing);
        io.execute(()->{
            try{
                validate();
                byte[] jpeg=encode(store.target(ref));
                Bitmap preview=BitmapFactory.decodeByteArray(jpeg,0,jpeg.length);
                if(preview==null)throw new IOException();
                GifFrames parsed=null;
                if("image/gif".equals(ref.type)&&ref.size<=GifFrames.BYTES){
                    try{parsed=new GifFrames(java.nio.file.Files.readAllBytes(store.target(ref).toPath()));}
                    catch(IOException ignored){/* Keep the verified first-frame preview. */}
                }
                GifFrames index=parsed;
                ui(()->review(preview,jpeg,index));
            }catch(Exception failure){
                ui(()->{working(false,false);message.setText(R.string.search_unavailable);});
            }
        });
    }

    private void validate()throws Exception{
        requireActive();
        if(snapshot!=store.current||!snapshot.localLibrary||ref==null||!ref.type.startsWith("image/")
                ||ref.size>64L*1024*1024||!store.complete(ref))throw new IOException();
    }

    static byte[] encode(File file)throws IOException{
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(file.getPath(),options);
        options.inSampleSize=SearchPoster.sample(options.outWidth,options.outHeight);
        options.inJustDecodeBounds=false;
        options.inPreferredConfig=Bitmap.Config.ARGB_8888;
        Bitmap source=BitmapFactory.decodeFile(file.getPath(),options);
        if(source==null)throw new IOException();
        Bitmap clean=null;
        try{
            int w=source.getWidth(),h=source.getHeight();
            if(w>SearchPoster.EDGE||h>SearchPoster.EDGE)throw new IOException();
            int orientation=ExifInterface.ORIENTATION_NORMAL;
            if("image/jpeg".equals(options.outMimeType)||"image/webp".equals(options.outMimeType)
                    ||"image/png".equals(options.outMimeType)){
                try{orientation=new ExifInterface(file.getPath()).getAttributeInt(ExifInterface.TAG_ORIENTATION,1);}
                catch(IOException ignored){/* The preview still shows the exact output. */}
            }
            boolean swap=orientation>=5&&orientation<=8;
            clean=Bitmap.createBitmap(swap?h:w,swap?w:h,Bitmap.Config.ARGB_8888);
            Matrix matrix=new Matrix();
            matrix.setTranslate(-w/2f,-h/2f);
            switch(orientation){
                case 2:matrix.postScale(-1,1);break;
                case 3:matrix.postRotate(180);break;
                case 4:matrix.postScale(1,-1);break;
                case 5:matrix.postRotate(90);matrix.postScale(-1,1);break;
                case 6:matrix.postRotate(90);break;
                case 7:matrix.postRotate(90);matrix.postScale(1,-1);break;
                case 8:matrix.postRotate(-90);break;
            }
            matrix.postTranslate(clean.getWidth()/2f,clean.getHeight()/2f);
            // A new opaque sRGB surface carries no source EXIF, comments or embedded thumbnail.
            Canvas canvas=new Canvas(clean);
            canvas.drawColor(Color.WHITE);
            canvas.drawBitmap(source,matrix,null);
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            if(!clean.compress(Bitmap.CompressFormat.JPEG,86,bytes)||bytes.size()>SearchPoster.BYTES)
                throw new IOException();
            return bytes.toByteArray();
        }finally{
            source.recycle();
            if(clean!=null)clean.recycle();
        }
    }

    private void review(Bitmap preview,byte[] jpeg,GifFrames index){
        working(false,false);
        frames=index;
        image=add(new ImageView(owner));
        image.setAdjustViewBounds(true);
        image.setMaxHeight(dp(200));
        image.setContentDescription("JPEG to share");
        if(index!=null&&index.frames.size()>1){
            position=label("");
            position.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
            slider=add(new SeekBar(owner));
            slider.setMax(index.frames.size()-1);
            slider.setContentDescription("GIF search frame");
            slider.setMinimumHeight(dp(48));
            LinearLayout row=add(new LinearLayout(owner));
            previous=step(row,"Previous frame",-1);
            next=step(row,"Next frame",1);
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                boolean dragging;
                public void onStartTrackingTouch(SeekBar bar){dragging=true;send.setEnabled(false);}
                public void onProgressChanged(SeekBar bar,int value,boolean user){
                    if(user&&dragging)position.setText(frameLabel(value));
                    if(user&&!dragging)select(value);
                }
                public void onStopTrackingTouch(SeekBar bar){dragging=false;select(bar.getProgress());}
            });
        }
        send=button("Choose search app…",()->{if(ready!=null)share(ready);});
        display(0,preview,jpeg);
    }

    private Button step(LinearLayout row,String text,int delta){
        Button b=new Button(owner);
        b.setAllCaps(false);b.setText(text);
        b.setOnClickListener(v->{if(!busy)select(selected+delta);});
        row.addView(b,new LinearLayout.LayoutParams(0,-2,1));
        return b;
    }

    private String frameLabel(int n){return "Frame "+(n+1)+" of "+frames.frames.size();}

    private void display(int n,Bitmap preview,byte[] jpeg){
        ready=jpeg;selected=n;
        image.setImageBitmap(preview);
        String kind="image/gif".equals(ref.type)?"First GIF frame only":"Still image";
        if(slider!=null){
            kind="GIF";
            slider.setProgress(n);
            position.setText(frameLabel(n));
            previous.setEnabled(n>0);
            next.setEnabled(n<slider.getMax());
        }
        message.setText(owner.getString(R.string.search_disclosure,kind,preview.getWidth(),preview.getHeight()));
        send.setEnabled(true);
    }

    private void select(int n){
        if(busy||n<0||n>slider.getMax())return;
        if(n==selected){position.setText(frameLabel(n));send.setEnabled(true);return;}
        working(true,false);
        previous.setEnabled(false);next.setEnabled(false);
        slider.setProgress(n);
        position.setText(owner.getString(R.string.search_frame_preparing,frameLabel(n)));
        io.execute(()->{
            try{
                validate();
                byte[] bytes=render(n);
                Bitmap preview=BitmapFactory.decodeByteArray(bytes,0,bytes.length);
                if(preview==null)throw new IOException();
                ui(()->{working(false,false);display(n,preview,bytes);});
            }catch(Exception failed){
                ui(()->{
                    working(false,false);
                    slider.setProgress(selected);
                    previous.setEnabled(selected>0);next.setEnabled(selected<slider.getMax());
                    position.setText(owner.getString(R.string.search_frame_failed,frameLabel(selected)));
                    send.setEnabled(false);
                });
            }
        });
    }

    private byte[] render(int n)throws IOException{
        if(n==0)return encode(store.target(ref));
        return composite(frames,n,()->closed);
    }

    static byte[] composite(GifFrames frames,int n,java.util.function.BooleanSupplier stopped)throws IOException{
        Bitmap surface=Bitmap.createBitmap(frames.width,frames.height,Bitmap.Config.ARGB_8888);
        try{
            Canvas canvas=new Canvas(surface);
            canvas.drawColor(frames.background(frames.frames.get(0)));
            android.graphics.Paint background=new android.graphics.Paint();
            for(int i=0;i<=n;i++){
                if(stopped.getAsBoolean())throw new IOException();
                GifFrames.Frame frame=frames.frames.get(i);
                // A disposed patch cannot affect a later frame, so skip its decode.
                if(i<n&&frame.disposal==3)continue;
                if(i<n&&frame.disposal==2){
                    background.setColor(frames.background(frame));
                    canvas.drawRect(frame.x,frame.y,frame.x+frame.width,frame.y+frame.height,background);
                    continue;
                }
                byte[] data=frames.single(i);
                Bitmap patch=BitmapFactory.decodeByteArray(data,0,data.length);
                if(patch==null)throw new IOException();
                try{
                    if(patch.getWidth()!=frame.width||patch.getHeight()!=frame.height)throw new IOException();
                    canvas.drawBitmap(patch,frame.x,frame.y,null);
                }finally{patch.recycle();}
            }
            int sample=SearchPoster.sample(frames.width,frames.height);
            Bitmap result=sample==1?surface:Bitmap.createScaledBitmap(surface,
                    Math.max(1,frames.width/sample),Math.max(1,frames.height/sample),true);
            try{
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                if(!result.compress(Bitmap.CompressFormat.JPEG,86,out)||out.size()>SearchPoster.BYTES)throw new IOException();
                return out.toByteArray();
            }finally{if(result!=surface)result.recycle();}
        }finally{surface.recycle();}
    }

    private void share(byte[] jpeg){
        working(true,false);
        io.execute(()->{
            try{
                validate();
                File file=SearchPoster.write(owner.getCacheDir(),jpeg);
                owner.runOnUiThread(()->{
                    if(closed||owner.isFinishing()||owner.isDestroyed()||!dialog.isShowing()
                            ||!dialog.getWindow().getDecorView().hasWindowFocus()||activity.activeStorage()!=store||snapshot!=store.current){
                        file.delete();
                        ui(()->{working(false,false);message.setText(R.string.search_interrupted);});
                        return;
                    }
                    try{
                        Uri uri=OriginalProvider.issuePoster(owner,file);
                        Intent send=new Intent(Intent.ACTION_SEND).setType("image/jpeg")
                                .putExtra(Intent.EXTRA_STREAM,uri)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        send.setClipData(ClipData.newRawUri("Search image",uri));
                        Intent chooser=Intent.createChooser(send,"Choose an image search app")
                                .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS,new ComponentName[]{
                                        new ComponentName(owner,MainActivity.class)});
                        owner.startActivity(chooser);
                        dialog.dismiss();
                    }catch(RuntimeException failure){
                        file.delete();
                        working(false,false);
                        message.setText(R.string.search_chooser_error);
                    }
                });
            }catch(Exception failure){
                ui(()->{working(false,false);message.setText(R.string.search_changed);});
            }
        });
    }
}
