package de.eaglemobile.viewer;

import android.content.res.AssetManager;
import android.webkit.*;
import android.net.Uri;
import java.io.*;
import java.util.*;

final class OfflineResources {
    private static final Set<String> ASSETS=new HashSet<>(Arrays.asList("app-icon.png","index.html","style.css","app.js","navigation.mjs","gestures.mjs","preferences.mjs","fullscreen.mjs","gif.mjs","zoom.mjs","gallery-order.mjs","gallery-drag.mjs","media-wall.mjs","media-feed.mjs","offline-api.mjs","offline-sort.mjs","mobile-sync-ui.mjs","video-previews.mjs","search.mjs","live-restored.mjs","metadata-inspector.mjs","library-insights.mjs","insights-ui.mjs"));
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
    static WebResourceResponse serveFile(OfflineStore store,OfflineStore.Snapshot snapshot,String variant,String id,WebResourceRequest request){
        try{
            if(store==null||snapshot==null||!OfflineStore.id(id)||!Arrays.asList("media","thumb","poster").contains(variant))return error(404,"File unavailable");
            if(!"GET".equals(request.getMethod())&&!"HEAD".equals(request.getMethod()))return error(405,"Read only");
            String method=request.getMethod();OfflineStore.Ref ref=snapshot.ref(id,variant);
            if(ref==null&&"poster".equals(variant)){OfflineStore.Ref thumb=snapshot.ref(id,"thumb");if(thumb!=null&&thumb.type.startsWith("image/")&&!thumb.type.equals("image/gif"))ref=thumb;}
            if(ref==null&&"thumb".equals(variant)){
                OfflineStore.Ref original=snapshot.ref(id,"media");if(original!=null&&original.type.startsWith("image/"))ref=original;
            }
            if(ref==null||!store.complete(ref))return error(404,"Not downloaded");
            String range=null;for(Map.Entry<String,String> h:request.getRequestHeaders().entrySet())if("Range".equalsIgnoreCase(h.getKey()))range=h.getValue();
            ByteRange r=ByteRange.parse(range,ref.size);Map<String,String> h=headers();h.put("Accept-Ranges","bytes");
            if(r==null){h.put("Content-Range","bytes */"+ref.size);return new WebResourceResponse(ref.type,null,416,"Range Not Satisfiable",h,new ByteArrayInputStream(new byte[0]));}
            h.put("Content-Length",Long.toString(r.length()));if(r.partial)h.put("Content-Range","bytes "+r.start+"-"+r.end+"/"+ref.size);
            return new WebResourceResponse(ref.type,null,r.partial?206:200,r.partial?"Partial Content":"OK",h,"HEAD".equals(method)?new ByteArrayInputStream(new byte[0]):r.open(store.target(ref)));
        }catch(Exception e){return error(404,"Offline file unavailable");}
    }

}
