package de.eaglemobile.viewer;

import android.content.Context;
import android.content.pm.*;
import android.os.Build;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Arrays;

final class UpdateClient {
    static final int MAX=24*1024*1024;
    final String version, hash, notes, channel;
    final long githubAsset;
    final long code, bytes;
    UpdateClient(String v,String h,String n,long c,long b,String ch,long asset){version=v;hash=h;notes=n;code=c;bytes=b;channel=ch;githubAsset=asset;}
    @SuppressWarnings("deprecation") static android.content.pm.Signature signer(Context context,PackageInfo info)throws Exception{
        android.content.pm.Signature[] sig=Build.VERSION.SDK_INT>=28?info.signingInfo.getApkContentsSigners():info.signatures;
        if(sig==null||sig.length!=1)throw new IOException("Unknown app signature.");return sig[0];
    }
    static int signatureFlags(){return Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;}
    @SuppressWarnings("deprecation") static long code(PackageInfo i){return Build.VERSION.SDK_INT>=28?i.getLongVersionCode():i.versionCode;}
    static PackageInfo installed(Context c)throws Exception{return c.getPackageManager().getPackageInfo(c.getPackageName(),signatureFlags());}
    static UpdateClient check(Context c,Connection connection)throws Exception{
        JSONObject r=Connection.request(connection.base,"/api/mobile/update/status",connection.token,null);
        if(!r.optBoolean("available"))return null;
        return verified(c,r,r.getString("desktopVersion"),null,0,0);
    }
    static UpdateClient checkGitHub(Context c,String channel)throws Exception{
        PackageInfo own=installed(c);
        GitHubReleases.Release r=GitHubReleases.discover(own.versionName,channel);
        if(r==null)return null;
        JSONObject envelope=new JSONObject(GitHubReleases.read(GitHubReleases.assetUrl(r.manifest),true,GitHubReleases.MANIFEST_MAX));
        return verified(c,envelope,r.version,r.channel,r.apk,r.apkBytes);
    }
    static JSONObject verifyManifest(JSONObject envelope,java.security.PublicKey key,String packageId,String version,String channel,long bytes)throws Exception{
        String raw64=envelope.getString("manifest"),sig64=envelope.getString("signature");
        if(raw64.length()>10924||sig64.length()>1368)throw new IOException("Invalid update format.");
        byte[] raw=java.util.Base64.getDecoder().decode(raw64),signed=java.util.Base64.getDecoder().decode(sig64);
        if(raw.length>8192||signed.length>1024)throw new IOException("Invalid update format.");
        java.security.Signature verify=java.security.Signature.getInstance("SHA256withRSA");
        verify.initVerify(key);verify.update(raw);if(!verify.verify(signed))throw new IOException("Invalid update signature.");
        JSONObject m=new JSONObject(new String(raw,StandardCharsets.UTF_8));
        String v=m.getString("version"),hash=m.getString("apkSha256"),notes=m.getString("notes"),ch=m.optString("channel","stable");
        long count=m.getLong("apkBytes"),code=m.getLong("versionCode");
        if(m.getInt("schema")!=1||!"EMC05A9N7K2P4".equals(m.getString("pluginId"))||!packageId.equals(m.getString("packageId"))||!v.matches(GitHubReleases.VERSION)||!v.equals(version)||!hash.matches("[a-f0-9]{64}")||count<1||count>MAX||code<1||code>Integer.MAX_VALUE||notes.length()>4000||!("stable".equals(ch)||"beta".equals(ch))||channel!=null&&(!m.has("channel")||!channel.equals(ch)||bytes!=count))throw new IOException("Invalid update format or release channel.");
        return m;
    }
    private static UpdateClient verified(Context c,JSONObject envelope,String version,String channel,long asset,long bytes)throws Exception{
        PackageInfo own=installed(c);
        X509Certificate cert=(X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(signer(c,own).toByteArray()));
        JSONObject m=verifyManifest(envelope,cert.getPublicKey(),c.getPackageName(),version,channel,bytes);
        long code=m.getLong("versionCode");
        return code>code(own)&&GitHubReleases.compare(version,own.versionName)>0?new UpdateClient(version,m.getString("apkSha256"),m.getString("notes"),code,m.getLong("apkBytes"),m.optString("channel","stable"),asset):null;
    }
    File download(Context c,Connection connection)throws Exception{
        if(githubAsset==0&&(connection==null||!Connection.validBase(connection.base)))throw new IOException("Invalid local network address.");
        File dir=new File(c.getCacheDir(),"updates");if(!dir.exists()&&!dir.mkdirs())throw new IOException("Update storage is unavailable.");
        File tmp=File.createTempFile("update-",".apk",dir);
        HttpURLConnection conn=null;
        try{
            if(githubAsset>0)conn=GitHubReleases.open(GitHubReleases.assetUrl(githubAsset),true);
            else{
                conn=(HttpURLConnection)new URL(connection.base+"/api/mobile/update/apk?version="+version+"&sha256="+hash).openConnection(Proxy.NO_PROXY);
                conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(5000);conn.setReadTimeout(15000);conn.setUseCaches(false);conn.setRequestProperty("Authorization","Bearer "+connection.token);
            }
            long length=conn.getContentLengthLong();
            if(conn.getResponseCode()!=200||(length!=-1&&length!=bytes))throw new IOException("Update unavailable or incorrect size.");
            MessageDigest digest=MessageDigest.getInstance("SHA-256");long n=0;
            try(InputStream in=conn.getInputStream();FileOutputStream out=new FileOutputStream(tmp)){
                byte[] b=new byte[65536];int len;while((len=in.read(b))!=-1){if(Thread.currentThread().isInterrupted()||(n+=len)>bytes)throw new IOException("Download cancelled.");digest.update(b,0,len);out.write(b,0,len);}
            }
            StringBuilder hex=new StringBuilder();for(byte b:digest.digest())hex.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
            if(n!=bytes||!hash.equals(hex.toString()))throw new IOException("Invalid APK checksum.");
            PackageInfo own=installed(c),candidate=c.getPackageManager().getPackageArchiveInfo(tmp.getAbsolutePath(),signatureFlags());
            if(candidate==null||!c.getPackageName().equals(candidate.packageName)||code(candidate)!=code||!version.equals(candidate.versionName)||code<=code(own)||!Arrays.equals(signer(c,own).toByteArray(),signer(c,candidate).toByteArray()))throw new IOException("APK signature or version mismatch.");
            File ready=new File(dir,"verified.apk");if(ready.exists()&&!ready.delete())throw new IOException("Could not remove previous update.");if(!tmp.renameTo(ready))throw new IOException("Could not save update.");return ready;
        }finally{if(conn!=null)conn.disconnect();tmp.delete();}
    }
}
