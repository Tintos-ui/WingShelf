package de.eaglemobile.viewer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.*;
import android.media.ExifInterface;
import android.net.Uri;
import android.view.MotionEvent;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.WeakHashMap;
import java.util.concurrent.Executor;
import org.json.JSONObject;

/** Local still-image editor. All edits stay in memory until explicit copy. */
final class ImageTools extends MediaSheet {
    private static final int EXPORT=4629;
    private static final WeakHashMap<Activity,WeakReference<ImageTools>> pickers=new WeakHashMap<>();
    private final OfflineStore.Ref original;
    private final String id;
    private final Preview preview;
    private final Button rotate,mirror,crop,undo;
    private final CheckBox draw;
    private final ArrayList<Path> strokes=new ArrayList<>();
    private final SeekBar size;
    private ImageEdit edit;
    private Bitmap image;
    private int orientation,cap=2048;
    private File output;
    private String filename;
    private AlertDialog child;
    private int jpegQuality=88,jpegEdge;
    private boolean jpegExport;

    static void show(Activity a,OfflineStore store,boolean local,String id,OfflineStore.Ref ref,Executor io,Runnable saved){
        if(!OfflineStore.id(id)||!store.complete(ref)||showing(a)||a.isDestroyed()||a.isFinishing())return;
        new ImageTools(a,store,local,id,ref,io,saved);
    }

    private ImageTools(Activity a,OfflineStore store,boolean local,String id,OfflineStore.Ref ref,Executor io,Runnable saved){
        super(a,store,local,io,saved,"Image tools");
        original=ref;this.id=id;
        message.setId(R.id.image_export_status);
        preview=add(new Preview());preview.getLayoutParams().height=dp(222);
        LinearLayout row=add(new LinearLayout(a));
        rotate=action(row,"Rotate 90°",()->edit.rotate());
        mirror=action(row,"Mirror",()->edit.mirror());
        crop=action(row,"Crop…",this::cropDialog);
        label("Maximum long edge · no enlargement");
        size=add(new SeekBar(a));size.setContentDescription("Long edge in pixels");
        size.setMin(1);size.setMax(2048);size.setProgress(cap);
        size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int value,boolean user){
                if(user&&!busy){cap=value;refresh();}
            }
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });
        draw=add(new CheckBox(a));draw.setText(R.string.edit_draw);
        draw.setOnCheckedChangeListener((v,checked)->{if(!busy)refresh();});
        undo=button("Undo stroke",()->{if(!strokes.isEmpty())strokes.remove(strokes.size()-1);refresh();});
        button(local?"Save PNG copy to library":"Export PNG copy…",this::save);
        button("Export JPEG copy…",()->{jpegEdge=0;jpegOptions();});
        button("Reset edits",this::reset);
        label("Still image only. Drawings are flattened in the copy. Undo strokes before changing the crop or orientation.");
        working(true,false);message.setText(R.string.edit_read);
        io.execute(this::load);
    }
    private Button action(LinearLayout row,String text,Runnable task){
        Button b=new Button(owner);b.setAllCaps(false);b.setText(text);b.setPadding(2,2,2,2);
        row.addView(b,new LinearLayout.LayoutParams(0,-2,1));
        b.setEnabled(false);
        b.setOnClickListener(v->{if(!busy&&strokes.isEmpty()){task.run();refresh();}});
        return b;
    }
    private File source()throws Exception{
        requireActive();
        OfflineStore.Snapshot current=store.current;
        OfflineStore.Ref ref=current==null?null:current.ref(id,"media");
        if(ref==null||!ref.name.equals(original.name)||!original.revision.equals(ref.revision)||ref.size!=original.size||
                !ref.type.equals(original.type)||!store.complete(ref))throw new IOException();
        return store.target(ref);
    }
    private void load(){
        try{
            File file=source();
            if(file.length()>128L*1024*1024)throw new IOException();
            BitmapFactory.Options opts=new BitmapFactory.Options();
            opts.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(file.getPath(),opts);
            if(!original.type.equals(opts.outMimeType))throw new IOException();
            opts.inSampleSize=ImageEdit.sample(opts.outWidth,opts.outHeight);
            opts.inJustDecodeBounds=false;
            opts.inPreferredConfig=Bitmap.Config.ARGB_8888;
            try{
                orientation=new ExifInterface(file.getPath()).getAttributeInt(ExifInterface.TAG_ORIENTATION,1);
            }catch(IOException unsupported){
                // Older platform versions may not recognize PNG metadata.
                if(!"image/png".equals(original.type))throw unsupported;
                orientation=1;
            }
            Bitmap bitmap=BitmapFactory.decodeFile(file.getPath(),opts);
            if(bitmap==null)throw new IOException();
            source();
            String title=store.row(id).optString("name","Image").replaceAll("[^\\p{L}\\p{N} ._-]"," ").trim();
            filename=title.substring(0,Math.min(title.length(),60))+" - edited.png";
            ui(()->{
                image=bitmap;
                working(false,false);reset();
            });
        }catch(Exception e){
            ui(()->{
                for(int i=1;i<body.getChildCount();i++)body.getChildAt(i).setVisibility(View.GONE);
                message.setText(R.string.edit_unavailable);
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setText(R.string.edit_close);
            });
        }
    }
    private void reset(){
        edit=new ImageEdit(image.getWidth(),image.getHeight(),orientation);
        cap=Math.min(2048,Math.max(edit.width(),edit.height()));
        size.setMax(cap);size.setProgress(cap);
        strokes.clear();draw.setChecked(false);refresh();
    }
    private void refresh(){
        boolean geometry=!busy&&strokes.isEmpty();
        rotate.setEnabled(geometry);mirror.setEnabled(geometry);crop.setEnabled(geometry);
        undo.setEnabled(!busy&&!strokes.isEmpty());
        String dimensions=edit.outputWidth(cap)+" × "+edit.outputHeight(cap);
        preview.setContentDescription("Image preview · "+dimensions);
        if(!jpegExport)message.setText(draw.isChecked() ? owner.getString(R.string.edit_strokes,dimensions,strokes.size())
                : owner.getString(R.string.edit_dimensions,dimensions));
        preview.invalidate();
    }
    private Button cropButton(LinearLayout row,String text,Runnable click){
        Button button=new Button(owner);button.setText(text);button.setAllCaps(false);
        button.setMinHeight(dp(48));button.setPadding(dp(2),0,dp(2),0);
        button.setOnClickListener(v->click.run());
        row.addView(button,new LinearLayout.LayoutParams(0,-2,1));
        return button;
    }
    private void cropDialog(){
        LinearLayout form=new LinearLayout(owner);form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(24),0,dp(24),0);
        String[] labels={"Left","Top","Right","Bottom"};
        int[] margins={edit.left,edit.top,edit.fullWidth-edit.right,edit.fullHeight-edit.bottom};
        EditText[] fields=new EditText[4];
        TextView instructions=new TextView(owner);
        instructions.setText("Fit to the rotated image, then adjust margins in pixels. Position presets replace manual margins.");
        form.addView(instructions);
        LinearLayout ratios=new LinearLayout(owner),more=new LinearLayout(owner),positions=new LinearLayout(owner);
        form.addView(ratios);form.addView(more);form.addView(positions);
        int[][] presets={{1,1},{4,5},{5,4},{9,16},{16,9},{0,0}};
        int[] selected={-1};
        Button[] anchors=new Button[3];
        TextView summary=new TextView(owner);
        summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        form.addView(summary);
        for(int i=0;i<4;i++){
            LinearLayout row=new LinearLayout(owner);
            TextView label=new TextView(owner);label.setText(labels[i]);
            row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
            EditText input=fields[i]=new EditText(owner);
            input.setContentDescription(labels[i]+" margin in pixels");
            input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            input.setText(String.valueOf(margins[i]));input.setSelectAllOnFocus(true);
            row.addView(input,new LinearLayout.LayoutParams(0,-2,1));form.addView(row);
        }
        for(EditText field:fields)field.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){
                summary.setText("Custom margins");
            }
            public void afterTextChanged(android.text.Editable s){}
        });
        java.util.function.IntConsumer apply=position->{
            int[] ratio=presets[selected[0]];
            int[] m=ratio[0]==0?new int[4]:edit.margins(ratio[0],ratio[1],position);
            for(int i=0;i<4;i++)fields[i].setText(String.valueOf(m[i]));
            int w=edit.fullWidth-m[0]-m[2],h=edit.fullHeight-m[1]-m[3];
            boolean horizontal=edit.fullWidth-w>=ratio[0];
            String[] names=horizontal?new String[]{"Left","Center","Right"}:new String[]{"Top","Center","Bottom"};
            for(int i=0;i<3;i++){
                anchors[i].setEnabled(ratio[0]>0&&(horizontal||edit.fullHeight-h>=ratio[1]));
                anchors[i].setText("Align "+names[i].toLowerCase(java.util.Locale.ROOT));
            }
            summary.setText((ratio[0]==0?"Full":ratio[0]+":"+ratio[1])+" · "+w+" × "+h+" px · "+names[position]);
        };
        for(int i=0;i<3;i++){
            int position=i;
            anchors[i]=cropButton(positions,new String[]{"Start","Center","End"}[i],()->apply.accept(position));
            anchors[i].setEnabled(false);
        }
        for(int i=0;i<presets.length;i++){
            int index=i,x=presets[i][0],y=presets[i][1];
            Button b=cropButton(i<3?ratios:more,x==0?"Full":x+":"+y,()->{selected[0]=index;apply.accept(1);});
            b.setEnabled(edit.fullWidth>=x&&edit.fullHeight>=y);
        }
        ScrollView scroll=new ScrollView(owner);
        scroll.addView(form);
        AlertDialog dialog=new AlertDialog.Builder(owner).setTitle("Trim pixels · "+edit.fullWidth+" × "+edit.fullHeight)
                .setView(scroll)
                .setNegativeButton("Cancel",null).setPositiveButton("Preview",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{
                for(int i=0;i<4;i++)margins[i]=Integer.parseInt(fields[i].getText().toString());
                edit.crop(margins[0],margins[1],edit.fullWidth-margins[2],edit.fullHeight-margins[3]);
                dialog.dismiss();refresh();
            }catch(IllegalArgumentException e){fields[0].setError("Leave at least one pixel on each axis.");}
        });
    }

    /** Preview and export share one transform. Keep the stroke layer in unit coordinates. */
    private void render(Canvas canvas,RectF box){
        float[] src={0,0,image.getWidth(),0,0,image.getHeight()};
        float[] dst=new float[6];
        for(int i=0;i<3;i++){
            int corner=edit.corner(i);
            int x=corner==1||corner==2?edit.fullWidth:0;
            int y=corner>=2?edit.fullHeight:0;
            dst[2*i]=box.left+(x-edit.left)*box.width()/edit.width();
            dst[2*i+1]=box.top+(y-edit.top)*box.height()/edit.height();
        }
        Matrix placement=new Matrix();
        placement.setPolyToPoly(src,0,dst,0,3);
        int checkpoint=canvas.save();
        canvas.clipRect(box);
        canvas.drawBitmap(image,placement,new Paint(Paint.FILTER_BITMAP_FLAG));
        Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        pen.setColor(0xffff453a);pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeJoin(Paint.Join.ROUND);
        pen.setStrokeWidth(Math.max(1,Math.min(box.width(),box.height())*.014f));
        placement.setRectToRect(new RectF(0,0,1,1),box,Matrix.ScaleToFit.FILL);
        for(Path stroke:strokes){
            Path scaled=new Path();stroke.transform(placement,scaled);canvas.drawPath(scaled,pen);
        }
        canvas.restoreToCount(checkpoint);
    }
    private final class Preview extends View {
        private final RectF box=new RectF();
        private Path active;
        private int points;
        Preview(){super(ImageTools.this.owner);}
        @Override protected void onDraw(Canvas canvas){
            canvas.drawColor(Color.DKGRAY);
            if(image==null)return;
            float w=edit.outputWidth(cap),h=edit.outputHeight(cap);
            float scale=Math.min(getWidth()/w,getHeight()/h);
            box.set(0,0,w*scale,h*scale);
            box.offset((getWidth()-box.width())/2,(getHeight()-box.height())/2);
            render(canvas,box);
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            if(busy||!draw.isChecked()||box.isEmpty())return false;
            float x=(e.getX()-box.left)/box.width(),y=(e.getY()-box.top)/box.height();
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    if(strokes.size()>=32||!box.contains(e.getX(),e.getY()))return false;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    active=new Path();active.moveTo(x,y);active.lineTo(x,y);
                    points=1;strokes.add(active);refresh();return true;
                case MotionEvent.ACTION_MOVE:
                    if(active!=null&&points++<1024){
                        active.lineTo(Math.max(0,Math.min(1,x)),Math.max(0,Math.min(1,y)));invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    strokes.remove(active);refresh();
                    break;
                case MotionEvent.ACTION_UP:
                    performClick();break;
                default:return true;
            }
            active=null;getParent().requestDisallowInterceptTouchEvent(false);return true;
        }
        @Override public boolean performClick(){super.performClick();return true;}
    }

    private EditText number(LinearLayout box,String name,int value,int digits){
        TextView label=new TextView(owner);label.setText(name);box.addView(label);
        EditText input=new EditText(owner);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(digits)});
        input.setContentDescription(name);
        input.setText(Integer.toString(value));input.setSelectAllOnFocus(true);
        box.addView(input);return input;
    }
    private void jpegOptions(){
        ScrollView scroll=new ScrollView(owner);
        LinearLayout box=new LinearLayout(owner);box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20),dp(10),dp(20),0);scroll.addView(box);
        int max=edit.maxEdge();
        EditText edge=number(box,"Long edge in pixels (1–"+max+")",Math.min(jpegEdge==0?cap:jpegEdge,max),4);
        EditText quality=number(box,"JPEG quality (1–100)",jpegQuality,3);
        TextView info=new TextView(owner);
        info.setText("Aspect ratio stays fixed. Higher quality usually means a larger file. Transparency becomes white. The copy excludes source metadata.");
        info.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);box.addView(info);
        AlertDialog options=new AlertDialog.Builder(owner).setTitle("JPEG copy").setView(scroll)
            .setNegativeButton("Cancel",null).setPositiveButton("Preview JPEG",null).show();
        child=options;
        options.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(busy||closed)return;
            try{
                ImageEdit.Jpeg spec=edit.jpeg(edge.getText().toString(),quality.getText().toString());
                jpegQuality=spec.quality;jpegEdge=Math.max(spec.width,spec.height);options.dismiss();encode(spec);
            }catch(IllegalArgumentException invalid){
                info.setText("Enter whole numbers. Long edge 1–"+max+", quality 1–100.");
            }
        });
    }
    private void reviewJpeg(ImageEdit.Jpeg spec,Bitmap bitmap){
        ScrollView scroll=new ScrollView(owner);
        LinearLayout box=new LinearLayout(owner);box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18),dp(6),dp(18),dp(6));scroll.addView(box);
        ImageView view=new ImageView(owner);view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        message.setText(R.string.jpeg_ready);
        view.setImageBitmap(bitmap);view.setContentDescription("Encoded JPEG preview");
        box.addView(view,new LinearLayout.LayoutParams(-1,dp(190)));
        TextView facts=new TextView(owner);
        facts.setText(spec.width+" × "+spec.height+" · Quality "+spec.quality+" · "+output.length()+" bytes"+
                "\nNew file only. Transparency is white. The original stays in your library.");
        box.addView(facts);
        AlertDialog review=new AlertDialog.Builder(owner).setTitle("Review JPEG copy").setView(scroll)
            .setNegativeButton("Adjust",(d,i)->{finishExport("Adjust JPEG settings.");jpegOptions();})
            .setPositiveButton("Save file…",(d,i)->pick("image/jpeg",filename.substring(0,filename.length()-4)+".jpg"))
            .setNeutralButton("Cancel",(d,i)->finishExport("Export cancelled."))
            .setOnCancelListener(d->finishExport("Export cancelled.")).create();
        review.setOnDismissListener(d->view.setImageDrawable(null));
        child=review;review.show();
    }
    private void pick(String mime,String name){
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(mime).putExtra(Intent.EXTRA_TITLE,name);
        try{
            if(jpegExport)message.setText(R.string.jpeg_choose);
            pickers.put(owner,new WeakReference<>(this));owner.startActivityForResult(intent,EXPORT);
        }catch(Exception e){pickers.remove(owner);finishExport("No document picker available.");}
    }
    private void save(){encode(null);}
    private void encode(ImageEdit.Jpeg spec){
        jpegExport=spec!=null;
        working(true,false);message.setText(jpegExport?R.string.jpeg_render:R.string.edit_render);
        io.execute(()->{
            File temp=null;
            try{
                source();
                temp=scratch(spec==null?".png":".jpg");
                int w=spec==null?edit.outputWidth(cap):spec.width,h=spec==null?edit.outputHeight(cap):spec.height;
                Bitmap result=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
                try(OutputStream out=new BufferedOutputStream(new FileOutputStream(temp))){
                    if(spec!=null)result.eraseColor(Color.WHITE);
                    render(new Canvas(result),new RectF(0,0,w,h));
                    if(!result.compress(spec==null?Bitmap.CompressFormat.PNG:Bitmap.CompressFormat.JPEG,spec==null?100:spec.quality,out))throw new IOException();
                }finally{result.recycle();}
                source();
                if(temp.length()<1||temp.length()>32L*1024*1024)throw new IOException();
                BitmapFactory.Options limits=new BitmapFactory.Options();
                limits.inSampleSize=1;
                while(Math.max(w,h)/limits.inSampleSize>768)limits.inSampleSize*=2;
                Bitmap decoded=spec==null?null:BitmapFactory.decodeFile(temp.getPath(),limits);
                if(spec!=null&&decoded==null)throw new IOException();
                File copy=temp;
                owner.runOnUiThread(()->{
                    if(closed||owner.isDestroyed()||owner.isFinishing()){copy.delete();return;}
                    if(output!=null)output.delete();
                    output=copy;
                    if(spec!=null){reviewJpeg(spec,decoded);return;}
                    if(standalone){saveLocal(copy,filename,"image/png",new JSONObject());return;}
                    pick("image/png",filename);
                });
                temp=null;
            }catch(Exception e){
                ui(()->finishExport("Could not create a copy. Check storage and the original."));
            }finally{if(temp!=null)temp.delete();}
        });
    }
    @Override void working(boolean state,boolean write){
        super.working(state,write);
        if(edit!=null)refresh();
    }
    static boolean result(Activity a,int code,int status,Intent data){
        if(code!=EXPORT)return false;
        WeakReference<ImageTools> ref=pickers.remove(a);
        ImageTools editor=ref==null?null:ref.get();
        if(editor==null||editor.closed)Toast.makeText(a,"Export interrupted. Reopen image tools.",Toast.LENGTH_LONG).show();
        else editor.export(status==Activity.RESULT_OK&&data!=null?data.getData():null);
        return true;
    }
    private void export(Uri uri){
        if(uri==null||!"content".equals(uri.getScheme())){finishExport("Export cancelled.");return;}
        working(true,true);message.setText(jpegExport?R.string.jpeg_export:R.string.edit_export);
        io.execute(()->{
            try{
                source();
                try(InputStream in=new FileInputStream(output);OutputStream out=owner.getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IOException();
                    byte[] data=new byte[32768];int count;
                    while((count=in.read(data))!=-1)out.write(data,0,count);
                }
                ui(()->finishExport(jpegExport?"JPEG copy exported.":"PNG copy exported."));
            }catch(Exception e){ui(()->finishExport("Export failed. Check the destination."));}
        });
    }
    private void finishExport(String text){
        if(output!=null){output.delete();output=null;}
        working(false,false);jpegExport=false;message.setText(text);
    }
    @Override void release(){
        if(child!=null)child.dismiss();
        pickers.remove(owner);
        if(output!=null)output.delete();
    }
}
