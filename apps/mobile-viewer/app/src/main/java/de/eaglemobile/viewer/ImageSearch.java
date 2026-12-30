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
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;

/** Explicit local review followed by an optional Android Sharesheet handoff. */
final class ImageSearch extends MediaSheet {
    private final MainActivity activity;
    private final OfflineStore.Snapshot snapshot;
    private final OfflineStore.Ref ref;

    ImageSearch(MainActivity activity,String id){
        super(activity,activity.activeStorage(),true,activity.deviceExecutor(),()->{},"Reverse image search");
        this.activity=activity;
        snapshot=store.current;
        ref=snapshot.ref(id,"media");
        working(true,false);
        message.setText("Preparing a local preview…");
        io.execute(()->{
            try{
                validate();
                byte[] jpeg=encode(store.target(ref));
                Bitmap preview=BitmapFactory.decodeByteArray(jpeg,0,jpeg.length);
                if(preview==null)throw new IOException();
                ui(()->review(preview,jpeg));
            }catch(Exception failure){
                ui(()->{working(false,false);message.setText("This image is unavailable, too large or unsupported.");});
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

    private void review(Bitmap preview,byte[] jpeg){
        working(false,false);
        String kind="image/gif".equals(ref.type)?"First GIF frame":"Still image";
        message.setText(kind+" · "+preview.getWidth()+" × "+preview.getHeight()+" JPEG\n"+
                "Only this copy is shared. It can contain faces or private details. The app you select may upload or keep it. Choose a trusted image search app. Not all apps support search.");
        ImageView image=add(new ImageView(owner));
        image.setAdjustViewBounds(true);
        image.setMaxHeight(dp(260));
        image.setContentDescription("JPEG to share");
        image.setImageBitmap(preview);
        button("Choose search app…",()->share(jpeg));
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
                        ui(()->{working(false,false);message.setText("Sharing interrupted. Close and reopen the preview.");});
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
                        message.setText("Could not open the Android chooser. Check available apps.");
                    }
                });
            }catch(Exception failure){
                ui(()->{working(false,false);message.setText("The library or file changed, or storage is unavailable.");});
            }
        });
    }
}
