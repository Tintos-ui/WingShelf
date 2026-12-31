package de.eaglemobile.viewer;

import android.app.Activity;
import android.app.Dialog;
import android.util.Base64;
import android.webkit.*;
import java.io.*;

/** Internal test surface. Fixed assets only, no JS bridge, storage or external navigation. */
final class TaggerLab {
    private static final String ORIGIN="https://tagger.invalid/";
    private WebView page;
    private final Activity owner;
    private TaggerLab(Activity owner){this.owner=owner;}
    static Dialog open(Activity owner){return new TaggerLab(owner).show();}
    private Dialog show(){
        Dialog dialog=new Dialog(owner,android.R.style.Theme_Material_NoActionBar);
        page=new WebView(owner);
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
        int inset=Math.round(32*owner.getResources().getDisplayMetrics().density);
        android.widget.LinearLayout frame=new android.widget.LinearLayout(owner);
        frame.setPadding(0,inset,0,inset);frame.addView(page,-1,-1);dialog.setContentView(frame);
        dialog.setOnDismissListener(ignored->{
            frame.removeView(page);
            page.stopLoading();
            page.destroy();
            page=null;
        });
        dialog.show();
        page.loadUrl(ORIGIN+"tagger/index.html");
        return dialog;
    }
    private WebResourceResponse asset(String path,String type)throws IOException{
        return new WebResourceResponse(type,type.startsWith("text/")?"UTF-8":null,owner.getAssets().open(path));
    }
    private WebResourceResponse pixels(String path,String type)throws IOException{
        return new WebResourceResponse(type,null,new android.util.Base64InputStream(owner.getAssets().open(path+".b64"),Base64.DEFAULT));
    }
}
