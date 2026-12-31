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
import java.util.List;
import java.util.Locale;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.SecretKey;

final class Connection {
    final String base, token, serverId, deviceId;
    final boolean legacy, disconnected;
    volatile String libraryId, libraryName, label;
    // Explicit inbound pairing from an existing collection. Never grants write access.
    String attachedTo="";
    Connection(String base,String token,String serverId,String deviceId) {
        this(base,token,serverId,deviceId,"","","",false,false);
    }
    Connection(String base,String token,String serverId,String deviceId,String libraryId,
               String libraryName,String label,boolean legacy,boolean disconnected) {
        this.base=base;this.token=token;this.serverId=serverId;this.deviceId=deviceId;
        this.libraryId=libraryId;this.libraryName=libraryName;this.label=label;
        this.legacy=legacy;this.disconnected=disconnected;
    }
    // A standalone store has no transport credentials, including after a rename.
    // Revoked Eagle libraries keep their original address and remain distinct.
    boolean local() { return disconnected && base.isEmpty() && serverId.isEmpty() && token.isEmpty(); }
    String displayName() {
        if (!label.isEmpty()) return label;
        if (!libraryName.isEmpty()) return libraryName;
        return String.format(Locale.ROOT,"Eagle library · %08X",deviceId.hashCode());
    }
    boolean samePairing(Connection other) {
        return other != null && deviceId.equals(other.deviceId) && serverId.equals(other.serverId)
                && token.equals(other.token) && base.equals(other.base);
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
        JSONObject status=c.check();
        c.libraryId=status.optString("libraryId","");
        if(!c.libraryId.isEmpty()) c.libraryName=LibraryRegistry.label(status.optString("libraryName",""));
        return c;
    }
    void verifyStatus(JSONObject status)throws IOException {
        // Old Connect versions authenticate the device against one library but have
        // no libraryId field. Once we know it, never accept a downgrade or change.
        Object scope=status.opt("libraryId");
        if(disconnected || !serverId.equals(status.opt("serverId")) || !deviceId.equals(status.opt("deviceId"))
                || !Boolean.TRUE.equals(status.opt("readOnly"))
                || (status.has("libraryId") && (!(scope instanceof String) || !secret((String) scope)))
                || (!libraryId.isEmpty() && !libraryId.equals(scope))
                || (status.has("libraryName") && !(status.opt("libraryName") instanceof String)))
            throw new HttpError(401,"Service does not match the saved pairing.");
    }
    JSONObject check()throws Exception{
        if(disconnected)throw new HttpError(401,"Library is disconnected.");
        JSONObject r=request(base,"/api/mobile/status",token,null);
        verifyStatus(r);
        return r;
    }

    static final class Store {
        private static final String ALIAS="eagle-mobile-viewer-v1";
        // Multiple activities can coexist during an Android configuration change.
        private static final Object LOCK=new Object();
        private final SharedPreferences prefs;
        Store(Context c){prefs=c.getSharedPreferences("private-connection",Context.MODE_PRIVATE);}

        private SecretKey key(boolean create)throws Exception{
            KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
            if(store.containsAlias(ALIAS))return (SecretKey)store.getKey(ALIAS,null);
            if(!create)throw new IOException("Pairing key unavailable.");
            KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
            g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());return g.generateKey();
        }

        private LibraryRegistry read()throws Exception{
            String data=prefs.getString("data",null),iv=prefs.getString("iv",null);
            if(data==null && iv==null)return new LibraryRegistry();
            if(data==null || iv==null)throw new IOException("Incomplete pairing data.");
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Base64.decode(iv,Base64.NO_WRAP)));
            byte[] plaintext=cipher.doFinal(Base64.decode(data,Base64.NO_WRAP));
            return LibraryRegistry.decode(new JSONObject(new String(plaintext,StandardCharsets.UTF_8)));
        }

        private void write(LibraryRegistry registry)throws Exception{
            // The first successful edit migrates all v0.8.11 credentials in place.
            // Validate the entire candidate before replacing the old encrypted pair.
            String encoded=registry.encode().toString();
            LibraryRegistry.decode(new JSONObject(encoded));
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,key(true));
            byte[] encrypted=cipher.doFinal(encoded.getBytes(StandardCharsets.UTF_8));
            String data=Base64.encodeToString(encrypted,Base64.NO_WRAP);
            String iv=Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP);
            String previousData=prefs.getString("data",null),previousIv=prefs.getString("iv",null);
            if(!prefs.edit().putString("iv",iv).putString("data",data).commit()){
                // SharedPreferences can reflect failed disk writes in memory.
                prefs.edit().putString("iv",previousIv).putString("data",previousData).commit();
                throw new IOException("Could not save library settings.");
            }
        }

        Connection load()throws Exception{
            synchronized(LOCK){return read().active();}
        }
        List<Connection> list()throws Exception{
            synchronized(LOCK){return read().list();}
        }
        void registerRestored(Connection expected,Connection created)throws Exception{
            synchronized(LOCK){
                LibraryRegistry registry=read();
                Connection current=registry.active();
                if(!created.local() || (expected==null ? current!=null : !expected.samePairing(current)))
                    throw new IOException("Library changed. Review the backup again.");
                registry.add(created);
                write(registry);
            }
        }
        void save(Connection c)throws Exception{
            synchronized(LOCK){
                LibraryRegistry registry=read();
                registry.add(c);
                write(registry);
            }
        }
        void attachSource(Connection peer,Connection destination)throws Exception{
            synchronized(LOCK){
                LibraryRegistry registry=read();
                registry.attach(peer,destination);
                write(registry);
            }
        }
        // A crash before this write leaves the original selection intact. Reusing an
        // already registered destination must not switch away from a later user choice.
        Connection registerCopy(Connection peer,Connection local)throws Exception{
            synchronized(LOCK){
                LibraryRegistry registry=read();
                Connection current=registry.active();
                if(current==null||!local.local()||!LibraryUpgrade.copyId(peer).equals(local.deviceId))
                    throw new IOException("Library changed.");
                boolean found=false;
                for(Connection entry:registry.list()){
                    if(entry.deviceId.equals(local.deviceId))return current;
                    if(entry.samePairing(peer))found=true;
                }
                if(!found)throw new IOException("Source library changed.");
                registry.add(local);
                if(!current.samePairing(peer))registry.select(current.deviceId);
                write(registry);
                return registry.active();
            }
        }
        Connection select(String deviceId)throws Exception{
            synchronized(LOCK){
                LibraryRegistry registry=read();
                Connection selected=registry.select(deviceId);
                write(registry);
                return selected;
            }
        }
        Connection rename(String deviceId,String label)throws Exception{
            synchronized(LOCK){
                LibraryRegistry registry=read();
                Connection updated=registry.rename(deviceId,label);
                write(registry);
                return updated;
            }
        }
        Connection disconnect(String deviceId)throws Exception{
            synchronized(LOCK){
                LibraryRegistry registry=read();
                Connection offline=registry.disconnect(deviceId);
                write(registry);
                return offline;
            }
        }
        Connection remove(String deviceId)throws Exception{
            synchronized(LOCK){
                LibraryRegistry registry=read();
                Connection next=registry.remove(deviceId);
                write(registry);
                return next;
            }
        }
        void rememberStatus(Connection expected,JSONObject status)throws Exception{
            synchronized(LOCK){
                LibraryRegistry registry=read();
                if(registry.rememberStatus(expected,status))write(registry);
                Connection saved=registry.active();
                expected.libraryId=saved.libraryId;
                expected.libraryName=saved.libraryName;
                expected.label=saved.label;
            }
        }
    }
}
