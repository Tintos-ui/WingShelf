package de.eaglemobile.viewer;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.os.Build;
import android.webkit.*;
import android.net.Uri;
import java.io.*;
import java.util.*;

final class OfflineResources {
    private static final java.util.concurrent.Semaphore PREVIEW_SLOTS=new java.util.concurrent.Semaphore(2,true);
    private static final Set<String> ASSETS=new HashSet<>(Arrays.asList("app-icon.png","index.html","style.css","app.js","navigation.mjs","gestures.mjs","preferences.mjs","fullscreen.mjs","gif.mjs","zoom.mjs","gallery-order.mjs","gallery-drag.mjs","media-wall.mjs","media-feed.mjs","offline-api.mjs","offline-sort.mjs","mobile-sync-ui.mjs","video-previews.mjs","native-video.mjs","search.mjs","live-restored.mjs","metadata-inspector.mjs","library-insights.mjs","workbench.mjs","insights-ui.mjs"));
    static String origin(String deviceId){return "https://offline-"+deviceId.substring(0,24)+".eagle.invalid";}
    static boolean matches(Uri u,String origin){return origin!=null&&"https".equals(u.getScheme())&&u.getUserInfo()==null&&u.getPort()==-1&&origin.equals("https://"+u.getHost());}
    static Map<String,String> headers(){Map<String,String> h=new HashMap<>();h.put("Cache-Control","no-store");h.put("X-Content-Type-Options","nosniff");h.put("Referrer-Policy","no-referrer");h.put("Content-Security-Policy","default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self'; media-src 'self'; connect-src 'self'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'");return h;}
    static WebResourceResponse error(int status,String reason){return new WebResourceResponse("text/plain","utf-8",status,reason,headers(),new ByteArrayInputStream(new byte[0]));}
    static WebResourceResponse jsonResult(org.json.JSONObject result){
        String json=result==null?"{\"status\":\"unavailable\"}":result.toString();
        return new WebResourceResponse("application/json","utf-8",200,"OK",headers(),
                new ByteArrayInputStream(json.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }
    static WebResourceResponse serve(AssetManager assets,OfflineStore store,OfflineStore.Snapshot snapshot,WebResourceRequest request){
        try{
            String method=request.getMethod();if(!"GET".equals(method)&&!"HEAD".equals(method))return error(405,"Read only");
            String path=request.getUrl().getPath();if(path==null)return error(404,"Not found");
            String asset="/".equals(path)?"index.html":path.substring(1);
            if(ASSETS.contains(asset)){
                String type=asset.endsWith(".html")?"text/html":asset.endsWith(".css")?"text/css":asset.endsWith(".png")?"image/png":"text/javascript";
                return new WebResourceResponse(type,"utf-8",200,"OK",headers(),assets.open("viewer/"+asset));
            }
            if(snapshot==null||store==null)return error(404,"No offline snapshot");
            if("/api/offline/snapshot".equals(path)){Map<String,String> h=headers();h.put("Content-Length",Long.toString(snapshot.file.length()));return new WebResourceResponse("application/json","utf-8",200,"OK",h,"HEAD".equals(method)?new ByteArrayInputStream(new byte[0]):new FileInputStream(snapshot.file));}
            java.util.regex.Matcher m=java.util.regex.Pattern.compile("^/api/(media|thumb|poster)/([a-zA-Z0-9_-]{1,100})$").matcher(path);
            if(!m.matches())return error(404,"Not found");
            return serveFile(store,snapshot,m.group(1),m.group(2),request);
        }catch(Exception e){return error(404,"Offline file unavailable");}
    }
    // On-device libraries keep a single original. Derive a bounded preview
    // when the gallery asks for a still, including the first frame of a GIF.
    // Paired downloads with their own previews keep using the normal path.
    private static WebResourceResponse still(File file,boolean head,boolean gif)throws Exception{
        if(!PREVIEW_SLOTS.tryAcquire(4,java.util.concurrent.TimeUnit.SECONDS))return error(503,"Preview busy");
        Bitmap frame=null;
        try {
            int limit=gif?1280:640;
            if(Build.VERSION.SDK_INT>=28){
                frame=ImageDecoder.decodeBitmap(ImageDecoder.createSource(file),(decoder,info,source)->{
                    int w=info.getSize().getWidth(),h=info.getSize().getHeight();
                    if(w<=0||h<=0||(long)w*h>120000000L)throw new IllegalArgumentException("Invalid dimensions");
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    double ratio=Math.min(1.0,(double)limit/Math.max(w,h));
                    decoder.setTargetSize(Math.max(1,(int)Math.round(w*ratio)),Math.max(1,(int)Math.round(h*ratio)));
                });
            } else {
                BitmapFactory.Options options=new BitmapFactory.Options();
                options.inJustDecodeBounds=true;
                BitmapFactory.decodeFile(file.getAbsolutePath(),options);
                int w=options.outWidth,h=options.outHeight;
                if(w<=0||h<=0||(long)w*h>120000000L)return error(415,"Preview unavailable");
                options.inSampleSize=1;
                while(Math.max(w,h)/options.inSampleSize>limit)options.inSampleSize*=2;
                options.inJustDecodeBounds=false;
                frame=BitmapFactory.decodeFile(file.getAbsolutePath(),options);
            }
            if(frame==null)return error(415,"Preview unavailable");
            boolean alpha=frame.hasAlpha();
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            if(!frame.compress(alpha?Bitmap.CompressFormat.PNG:Bitmap.CompressFormat.JPEG,87,bytes))
                return error(415,"Preview unavailable");
            Map<String,String> headers=headers();
            headers.put("Content-Length",Integer.toString(bytes.size()));
            String type=alpha?"image/png":"image/jpeg";
            previewHeaders(headers,type,bytes.size());
            return new WebResourceResponse(type,null,200,"OK",headers,
                    new ByteArrayInputStream(head?new byte[0]:bytes.toByteArray()));
        } finally {
            if(frame!=null)frame.recycle();
            PREVIEW_SLOTS.release();
        }
    }

    // WebView may consume standard entity headers while adapting an intercepted
    // stream. Supply the same validated metadata for the bounded JS reader.
    private static void previewHeaders(Map<String,String> headers,String type,long size){
        headers.put("X-WingShelf-Preview-Type",type);
        headers.put("X-WingShelf-Preview-Bytes",Long.toString(size));
    }

    static WebResourceResponse serveFile(OfflineStore store,OfflineStore.Snapshot snapshot,String variant,String id,WebResourceRequest request){
        try{
            if(store==null||snapshot==null||!OfflineStore.id(id)||!Arrays.asList("media","thumb","poster").contains(variant))return error(404,"File unavailable");
            if(!"GET".equals(request.getMethod())&&!"HEAD".equals(request.getMethod()))return error(405,"Read only");
            String method=request.getMethod();OfflineStore.Ref ref=snapshot.ref(id,variant);
            if(ref==null&&"poster".equals(variant)){OfflineStore.Ref thumb=snapshot.ref(id,"thumb");if(thumb!=null&&thumb.type.startsWith("image/")&&!thumb.type.equals("image/gif"))ref=thumb;}
            if(ref==null&&(snapshot.localLibrary||snapshot.localTrash)&&!"media".equals(variant)){
                OfflineStore.Ref original=snapshot.ref(id,"media");
                if(original!=null&&original.type.startsWith("image/")&&store.complete(original)){
                    boolean gif="image/gif".equals(original.type);
                    // The animated gallery explicitly asks for a GIF thumb.
                    if(!gif||"poster".equals(variant))
                        return still(store.target(original),"HEAD".equals(method),gif);
                }
            }
            if(ref==null&&"thumb".equals(variant)){
                OfflineStore.Ref original=snapshot.ref(id,"media");if(original!=null&&original.type.startsWith("image/"))ref=original;
            }
            if(ref==null||!store.complete(ref))return error(404,"Not downloaded");
            if(MediaFormats.BINARY.equals(ref.type))return error(415,"Use Open with");
            String range=null;for(Map.Entry<String,String> h:request.getRequestHeaders().entrySet())if("Range".equalsIgnoreCase(h.getKey()))range=h.getValue();
            ByteRange r=ByteRange.parse(range,ref.size);Map<String,String> h=headers();h.put("Accept-Ranges","bytes");
            if(r==null){h.put("Content-Range","bytes */"+ref.size);return new WebResourceResponse(ref.type,null,416,"Range Not Satisfiable",h,new ByteArrayInputStream(new byte[0]));}
            // Upgraded libraries can retain a stored poster or fall back to a thumb.
            if("poster".equals(variant))previewHeaders(h,ref.type,r.length());
            h.put("Content-Length",Long.toString(r.length()));if(r.partial)h.put("Content-Range","bytes "+r.start+"-"+r.end+"/"+ref.size);
            return new WebResourceResponse(ref.type,null,r.partial?206:200,r.partial?"Partial Content":"OK",h,"HEAD".equals(method)?new ByteArrayInputStream(new byte[0]):r.open(store.target(ref)));
        }catch(Exception e){return error(404,"Offline file unavailable");}
    }

}
