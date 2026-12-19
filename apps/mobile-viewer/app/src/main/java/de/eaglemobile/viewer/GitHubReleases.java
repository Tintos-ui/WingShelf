package de.eaglemobile.viewer;

import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

/** Public release discovery. No credentials, pairing data or library metadata leave the device. */
final class GitHubReleases {
    static final String API="https://api.github.com/repos/Tintos-ui/WingShelf/releases";
    static final String VERSION="(0|[1-9][0-9]{0,3})\\.(0|[1-9][0-9]{0,3})\\.(0|[1-9][0-9]{0,3})";
    static final int METADATA_MAX=1024*1024, MANIFEST_MAX=32768, APK_MAX=24*1024*1024;
    static final class Release {
        final String version, channel;
        final long manifest, apk, apkBytes;
        Release(String v,String c,long m,long a,long b){version=v;channel=c;manifest=m;apk=a;apkBytes=b;}
    }
    static int compare(String a,String b){
        if(!a.matches(VERSION)||!b.matches(VERSION))throw new IllegalArgumentException("Invalid version");
        String[] x=a.split("\\."),y=b.split("\\.");
        for(int i=0;i<3;i++){int cmp=Integer.compare(Integer.parseInt(x[i]),Integer.parseInt(y[i]));if(cmp!=0)return cmp;}
        return 0;
    }
    static JSONObject asset(JSONArray list,String name,long max)throws JSONException{
        JSONObject found=null;
        if(list==null)return null;
        for(int i=0;i<list.length();i++){
            JSONObject a=list.getJSONObject(i);
            if(!name.equals(a.optString("name")))continue;
            if(found!=null||!"uploaded".equals(a.optString("state"))||a.optLong("id")<=0||a.optLong("size")<=0||a.optLong("size")>max)return null;
            found=a;
        }
        return found;
    }
    static Release select(JSONArray releases,String current,String channel)throws JSONException{
        if(!"stable".equals(channel)&&!"beta".equals(channel))throw new IllegalArgumentException("Invalid release channel");
        Release best=null;
        for(int i=0;i<releases.length();i++){
            JSONObject r=releases.getJSONObject(i);
            if(!Boolean.FALSE.equals(r.opt("draft"))||!(r.opt("prerelease") instanceof Boolean))continue;
            boolean beta=r.getBoolean("prerelease");
            if(beta&&"stable".equals(channel))continue;
            String tag=r.optString("tag_name");
            if(!tag.startsWith("v")||!tag.substring(1).matches(VERSION))continue;
            String v=tag.substring(1);
            if(compare(v,current)<=0||best!=null&&compare(v,best.version)<=0)continue;
            JSONArray assets=r.optJSONArray("assets");
            JSONObject a=asset(assets,"WingShelf-v"+v+".apk",APK_MAX),
                m=asset(assets,"WingShelf-v"+v+".update.json",MANIFEST_MAX);
            if(a!=null&&m!=null)best=new Release(v,beta?"beta":"stable",m.getLong("id"),a.getLong("id"),a.getLong("size"));
        }
        return best;
    }
    static boolean allowed(URL u,boolean binary){
        String h=u.getHost();
        return "https".equals(u.getProtocol())&&u.getUserInfo()==null&&u.getPort()==-1&&
            ("api.github.com".equals(h)||binary&&("release-assets.githubusercontent.com".equals(h)||"objects.githubusercontent.com".equals(h)||"github-releases.githubusercontent.com".equals(h)));
    }
    static HttpURLConnection open(String url,boolean binary)throws IOException{
        URL u=new URL(url);
        for(int i=0;i<4;i++){
            if(!allowed(u,binary))throw new IOException("Disallowed GitHub redirect.");
            HttpURLConnection c=(HttpURLConnection)u.openConnection();
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(8000);c.setReadTimeout(15000);c.setUseCaches(false);
            c.setRequestProperty("Accept",binary?"application/octet-stream":"application/vnd.github+json");
            c.setRequestProperty("User-Agent","WingShelf");c.setRequestProperty("X-GitHub-Api-Version","2022-11-28");
            int status;
            try{status=c.getResponseCode();}catch(IOException e){c.disconnect();throw e;}
            if(status==301||status==302||status==303||status==307||status==308){
                String next=c.getHeaderField("Location");c.disconnect();
                if(next==null)throw new IOException("Invalid GitHub redirect.");
                u=new URL(u,next);continue;
            }
            if(status==200)return c;
            c.disconnect();
            if(status==404)throw new IOException("Public releases are not accessible yet. You can check the paired PC instead.");
            throw new IOException("GitHub returned HTTP "+status+".");
        }
        throw new IOException("Too many GitHub redirects.");
    }
    static String read(String url,boolean binary,int max)throws IOException{
        HttpURLConnection c=open(url,binary);
        try{
            if(c.getContentLengthLong()>max)throw new IOException("Release metadata is too large.");
            try(InputStream in=c.getInputStream(); ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] b=new byte[8192];int n;
                while((n=in.read(b))!=-1){if(Thread.currentThread().isInterrupted()||out.size()+n>max)throw new IOException("Release metadata exceeds limit.");out.write(b,0,n);}
                return new String(out.toByteArray(),StandardCharsets.UTF_8);
            }
        }finally{c.disconnect();}
    }
    static Release discover(String current,String channel)throws Exception{
        return select(new JSONArray(read(API+"?per_page=30",false,METADATA_MAX)),current,channel);
    }
    static String assetUrl(long id){if(id<=0)throw new IllegalArgumentException("Invalid asset ID");return API+"/assets/"+id;}
}
