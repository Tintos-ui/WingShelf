package de.eaglemobile.viewer;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.SecretKey;

final class Connection {
    final String base, token, serverId, deviceId;
    Connection(String base,String token,String serverId,String deviceId) {
        this.base=base;this.token=token;this.serverId=serverId;this.deviceId=deviceId;
    }
    static boolean secret(String s){return s!=null&&s.matches("[a-f0-9]{64}");}
    static boolean privateHost(String h){
        if(h==null||!h.matches("(0|[1-9][0-9]{0,2})(\\.(0|[1-9][0-9]{0,2})){3}"))return false;
        String[] parts=h.split("\\.");int[] n=new int[4];
        for(int i=0;i<4;i++){n[i]=Integer.parseInt(parts[i]);if(n[i]>255)return false;}
        return n[0]==10||(n[0]==192&&n[1]==168)||(n[0]==172&&n[1]>=16&&n[1]<=31);
    }
    static boolean validBase(String base){
        try{URI u=new URI(base);return "http".equals(u.getScheme())&&privateHost(u.getHost())&&u.getPort()>=1024&&u.getPort()<=65535&&u.getRawUserInfo()==null&&u.getRawQuery()==null&&u.getRawFragment()==null&&(u.getRawPath()==null||u.getRawPath().isEmpty())&&base.equals("http://"+u.getHost()+":"+u.getPort());}catch(Exception e){return false;}
    }
    static final class Pair {
        final String base,code; Pair(String base,String code){this.base=base;this.code=code;}
        static Pair parse(String input)throws Exception{
            java.util.regex.Matcher m=java.util.regex.Pattern.compile("^eaglemobile://pair[?]host=([0-9.]+)&port=([0-9]+)&code=([a-f0-9]{64})$").matcher(input.trim());
            if(!m.matches())throw new Exception("Invalid Eagle pairing code.");
            String base="http://"+m.group(1)+":"+m.group(2),code=m.group(3);
            if(!validBase(base)||!secret(code))throw new Exception("Only local Eagle pairing codes are allowed.");
            return new Pair(base,code);
        }
    }
    static final class HttpError extends IOException { final int status; HttpError(int status,String message){super(message);this.status=status;} }
    static JSONObject request(String base,String route,String token,JSONObject data)throws Exception{
        if(!validBase(base))throw new IOException("Invalid local network address.");
        HttpURLConnection c=(HttpURLConnection)new URL(base+route).openConnection(Proxy.NO_PROXY);
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(3500);c.setReadTimeout(5000);c.setUseCaches(false);
        c.setRequestProperty("Accept","application/json");
        if(token!=null)c.setRequestProperty("Authorization","Bearer "+token);
        try{
            if(data!=null){c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");byte[] b=data.toString().getBytes(StandardCharsets.UTF_8);c.setFixedLengthStreamingMode(b.length);try(OutputStream out=c.getOutputStream()){out.write(b);}}
            int code=c.getResponseCode();
            if(code!=200)throw new HttpError(code,code==401?"Pairing is invalid or has expired.":code==403?"Access from this network is not allowed.":"Service returned HTTP "+code+".");
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] b=new byte[2048];int count;while((count=in.read(b))!=-1){if(out.size()+count>16384)throw new IOException("Unexpected response.");out.write(b,0,count);}
                return new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));
            }
        }finally{c.disconnect();}
    }
    static Connection pair(Pair pair,String name)throws Exception{
        JSONObject response=request(pair.base,"/api/mobile/pair",null,new JSONObject().put("code",pair.code).put("name",name));
        Connection c=new Connection(pair.base,response.getString("token"),response.getString("serverId"),response.getString("deviceId"));
        if(!secret(c.token)||!secret(c.serverId)||!secret(c.deviceId))throw new IOException("Invalid pairing response.");
        c.check();return c;
    }
    JSONObject check()throws Exception{
        JSONObject r=request(base,"/api/mobile/status",token,null);
        if(!serverId.equals(r.optString("serverId"))||!deviceId.equals(r.optString("deviceId"))||!r.optBoolean("readOnly"))throw new HttpError(401,"Service does not match the saved pairing.");
        return r;
    }
    static final class Store {
        private static final String ALIAS="eagle-mobile-viewer-v1";
        final SharedPreferences prefs;
        Store(Context c){prefs=c.getSharedPreferences("private-connection",Context.MODE_PRIVATE);}
        SecretKey key()throws Exception{
            KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
            if(store.containsAlias(ALIAS))return (SecretKey)store.getKey(ALIAS,null);
            KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
            g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());return g.generateKey();
        }
        void save(Connection c)throws Exception{
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());
            byte[] data=cipher.doFinal(new JSONObject().put("base",c.base).put("token",c.token).put("serverId",c.serverId).put("deviceId",c.deviceId).toString().getBytes(StandardCharsets.UTF_8));
            if(!prefs.edit().putString("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)).putString("data",Base64.encodeToString(data,Base64.NO_WRAP)).commit())throw new IOException("Could not save pairing.");
        }
        Connection load()throws Exception{
            String data=prefs.getString("data",null);if(data==null)return null;
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(prefs.getString("iv",""),Base64.NO_WRAP)));
            JSONObject r=new JSONObject(new String(cipher.doFinal(Base64.decode(data,Base64.NO_WRAP)),StandardCharsets.UTF_8));
            Connection c=new Connection(r.getString("base"),r.getString("token"),r.getString("serverId"),r.getString("deviceId"));
            if(!validBase(c.base)||!secret(c.token)||!secret(c.deviceId)||!secret(c.serverId))throw new IOException("Invalid pairing.");return c;
        }
        void clear(){prefs.edit().clear().commit();}
    }
}
