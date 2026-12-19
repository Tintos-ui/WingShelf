package de.eaglemobile.viewer;
import org.json.*;
import java.util.Base64;
import java.net.URL;
import java.security.*;
import java.nio.charset.StandardCharsets;

public final class GitHubUpdatesTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    static JSONObject release(String v,boolean beta,boolean draft,boolean complete)throws Exception{
        JSONArray assets=new JSONArray();
        if(complete){
            assets.put(new JSONObject().put("name","WingShelf-v"+v+".apk").put("id",1).put("size",100).put("state","uploaded"));
            assets.put(new JSONObject().put("name","WingShelf-v"+v+".update.json").put("id",2).put("size",100).put("state","uploaded"));
        }
        return new JSONObject().put("tag_name","v"+v).put("prerelease",beta).put("draft",draft).put("assets",assets);
    }
    static JSONObject signed(JSONObject m,KeyPair key)throws Exception{
        byte[] raw=m.toString().getBytes(StandardCharsets.UTF_8);
        Signature s=Signature.getInstance("SHA256withRSA");s.initSign(key.getPrivate());s.update(raw);
        return new JSONObject().put("manifest",Base64.getEncoder().encodeToString(raw)).put("signature",Base64.getEncoder().encodeToString(s.sign()));
    }
    public static void main(String[] args)throws Exception{
        JSONArray list=new JSONArray().put(release("0.8.0",true,false,true)).put(release("0.7.10",false,false,true)).put(release("0.7.9",false,false,true)).put(release("1.0.0",false,true,true)).put(release("0.9.0",false,false,false)).put(release("00.9.0",false,false,true));
        check(GitHubReleases.select(list,"0.7.5","stable").version.equals("0.7.10"));
        check(GitHubReleases.select(list,"0.7.5","beta").version.equals("0.8.0"));
        check(GitHubReleases.select(list,"0.8.0","stable")==null);
        check(GitHubReleases.select(list,"0.8.0","beta")==null);
        check(GitHubReleases.allowed(new URL("https://api.github.com/repos/a/b"),false));
        check(GitHubReleases.allowed(new URL("https://release-assets.githubusercontent.com/file"),true));
        check(!GitHubReleases.allowed(new URL("https://release-assets.githubusercontent.com/file"),false));
        check(!GitHubReleases.allowed(new URL("http://api.github.com/"),true));
        check(!GitHubReleases.allowed(new URL("https://api.github.com.example.org/"),true));
        check(!GitHubReleases.allowed(new URL("https://user@api.github.com/"),true));
        KeyPairGenerator gen=KeyPairGenerator.getInstance("RSA");gen.initialize(2048);KeyPair key=gen.generateKeyPair();
        JSONObject manifest=new JSONObject().put("schema",1).put("pluginId","EMC05A9N7K2P4")
            .put("packageId","de.eaglemobile.viewer").put("version","0.8.0").put("versionCode",800)
            .put("channel","beta").put("notes","Test").put("apkBytes",100).put("apkSha256",new String(new char[64]).replace('\0','a'));
        JSONObject envelope=signed(manifest,key);
        check(UpdateClient.verifyManifest(envelope,key.getPublic(),"de.eaglemobile.viewer","0.8.0","beta",100).getString("channel").equals("beta"));
        int rejected=0;
        try{UpdateClient.verifyManifest(envelope,key.getPublic(),"de.eaglemobile.viewer","0.8.0","stable",100);}catch(Exception e){rejected++;}
        try{UpdateClient.verifyManifest(envelope,key.getPublic(),"de.eaglemobile.viewer","0.8.0","beta",101);}catch(Exception e){rejected++;}
        try{UpdateClient.verifyManifest(envelope,gen.generateKeyPair().getPublic(),"de.eaglemobile.viewer","0.8.0","beta",100);}catch(Exception e){rejected++;}
        try{UpdateClient.verifyManifest(envelope,key.getPublic(),"de.eaglemobile.viewer","0.8.1","beta",100);}catch(Exception e){rejected++;}
        check(rejected==4);
        manifest.remove("channel");
        JSONObject old=signed(manifest,key);
        check(UpdateClient.verifyManifest(old,key.getPublic(),"de.eaglemobile.viewer","0.8.0",null,0)!=null);
        boolean denied=false;
        try{UpdateClient.verifyManifest(old,key.getPublic(),"de.eaglemobile.viewer","0.8.0","stable",100);}catch(Exception e){denied=true;}
        check(denied);
        System.out.println("GitHub update selection, redirect and signed manifest tests passed.");
    }
}
