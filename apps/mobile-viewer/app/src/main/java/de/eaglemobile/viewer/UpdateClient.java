package de.eaglemobile.viewer;

import android.content.Context;
import android.content.pm.*;
import android.os.Build;
import android.util.Base64;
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
    final String version, hash, notes;
    final long code, bytes;
    UpdateClient(String v,String h,String n,long c,long b){version=v;hash=h;notes=n;code=c;bytes=b;}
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
        byte[] raw=Base64.decode(r.getString("manifest"),Base64.DEFAULT),signed=Base64.decode(r.getString("signature"),Base64.DEFAULT);
        if(raw.length>8192||signed.length>1024)throw new IOException("Invalid update format.");
        PackageInfo own=installed(c);X509Certificate cert=(X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(signer(c,own).toByteArray()));
        java.security.Signature verify=java.security.Signature.getInstance("SHA256withRSA");
        verify.initVerify(cert);verify.update(raw);if(!verify.verify(signed))throw new IOException("Invalid update signature.");
        JSONObject m=new JSONObject(new String(raw,StandardCharsets.UTF_8));String version=m.getString("version"),hash=m.getString("apkSha256"),notes=m.getString("notes");long code=m.getLong("versionCode"),bytes=m.getLong("apkBytes");
        if(m.getInt("schema")!=1||!"EMC05A9N7K2P4".equals(m.getString("pluginId"))||!c.getPackageName().equals(m.getString("packageId"))||!version.matches("[0-9]{1,4}\\.[0-9]{1,4}\\.[0-9]{1,4}")||!version.equals(r.getString("desktopVersion"))||!hash.matches("[a-f0-9]{64}")||bytes<1||bytes>MAX||notes.length()>4000)throw new IOException("Invalid update format.");
        return code>code(own)?new UpdateClient(version,hash,notes,code,bytes):null;
    }
    File download(Context c,Connection connection)throws Exception{
        if(!Connection.validBase(connection.base))throw new IOException("Invalid local network address.");
        File dir=new File(c.getCacheDir(),"updates");if(!dir.exists()&&!dir.mkdirs())throw new IOException("Update storage is unavailable.");
        File tmp=File.createTempFile("update-",".apk",dir);
        HttpURLConnection conn=(HttpURLConnection)new URL(connection.base+"/api/mobile/update/apk?version="+version+"&sha256="+hash).openConnection(Proxy.NO_PROXY);
        conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(5000);conn.setReadTimeout(15000);conn.setUseCaches(false);conn.setRequestProperty("Authorization","Bearer "+connection.token);
        try{
            if(conn.getResponseCode()!=200||conn.getContentLengthLong()!=bytes)throw new IOException("Update unavailable or incorrect size.");
            MessageDigest digest=MessageDigest.getInstance("SHA-256");long n=0;
            try(InputStream in=conn.getInputStream();FileOutputStream out=new FileOutputStream(tmp)){
                byte[] b=new byte[65536];int len;while((len=in.read(b))!=-1){if(Thread.currentThread().isInterrupted()||(n+=len)>bytes)throw new IOException("Download cancelled.");digest.update(b,0,len);out.write(b,0,len);}
            }
            StringBuilder hex=new StringBuilder();for(byte b:digest.digest())hex.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
            if(n!=bytes||!hash.equals(hex.toString()))throw new IOException("Invalid APK checksum.");
            PackageInfo own=installed(c),candidate=c.getPackageManager().getPackageArchiveInfo(tmp.getAbsolutePath(),signatureFlags());
            if(candidate==null||!c.getPackageName().equals(candidate.packageName)||code(candidate)!=code||!version.equals(candidate.versionName)||code<=code(own)||!Arrays.equals(signer(c,own).toByteArray(),signer(c,candidate).toByteArray()))throw new IOException("APK signature or version mismatch.");
            File ready=new File(dir,"verified.apk");if(ready.exists()&&!ready.delete())throw new IOException("Could not remove previous update.");if(!tmp.renameTo(ready))throw new IOException("Could not save update.");return ready;
        }finally{conn.disconnect();tmp.delete();}
    }
}
