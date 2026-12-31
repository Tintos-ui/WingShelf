package de.eaglemobile.viewer;

import android.app.Activity;
import android.os.Bundle;
import android.util.Base64;
import android.webkit.*;
import java.io.*;

/** Internal test surface. Fixed assets only, no JS bridge, storage or external navigation. */
public final class TaggerLab extends Activity {
    private static final String ORIGIN="https://tagger.invalid/";
    private WebView page;
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        page=new WebView(this);
        WebSettings prefs=page.getSettings();
        prefs.setAllowContentAccess(false);
        prefs.setAllowFileAccess(false);
        prefs.setBlockNetworkLoads(true);
        prefs.setJavaScriptEnabled(true);
        prefs.setDomStorageEnabled(false);
        prefs.setCacheMode(WebSettings.LOAD_NO_CACHE);
        page.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest r){return true;}
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest r){
                String url=r.getUrl().toString();
                if(url.startsWith(ORIGIN)&&"GET".equals(r.getMethod())){
                    String path=url.substring(ORIGIN.length());
                    try{
                        switch(path){
                            case "tagger/index.html":return asset(path,"text/html");
                            case "tagger/core.mjs":case "tagger/ui.mjs":case "tagger/samples.mjs":
                            case "viewer/gif.mjs":return asset(path,"text/javascript");
                            case "diagnostics/pulse.gif":return asset(path,"image/gif");
                            case "diagnostics/avc.mp4":return asset(path,"video/mp4");
                            case "diagnostics/vp9.webm":return asset(path,"video/webm");
                            case "tagger/A.png":return pixels(path,"image/png");
                            case "tagger/B.jpg":return pixels(path,"image/jpeg");
                            case "tagger/loop.webp":return pixels(path,"image/webp");
                        }
                    }catch(IOException ignored){}
                }
                return new WebResourceResponse("text/plain","UTF-8",404,"Unavailable",null,new ByteArrayInputStream(new byte[0]));
            }
        });
        int inset=Math.round(32*getResources().getDisplayMetrics().density);
        android.widget.LinearLayout frame=new android.widget.LinearLayout(this);
        frame.setPadding(0,inset,0,inset);frame.addView(page,-1,-1);setContentView(frame);
        page.loadUrl(ORIGIN+"tagger/index.html");
    }
    private WebResourceResponse asset(String path,String type)throws IOException{
        return new WebResourceResponse(type,type.startsWith("text/")?"UTF-8":null,getAssets().open(path));
    }
    private WebResourceResponse pixels(String path,String type)throws IOException{
        return new WebResourceResponse(type,null,new android.util.Base64InputStream(getAssets().open(path+".b64"),Base64.DEFAULT));
    }
    @Override protected void onPause(){super.onPause();if(!isFinishing())finish();}
    @Override protected void onDestroy(){
        if(page!=null){page.stopLoading();page.destroy();page=null;}
        super.onDestroy();
    }
}
