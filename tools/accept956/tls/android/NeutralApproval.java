package de.wingshelf.neutralcheck;

import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.LongSupplier;

/** Test acceptance only. Never accepts arbitrary phone images or model arguments.
 * Input is the canonical ASCII subset of the Windows adapter's active receipt. */
final class NeutralApproval implements AutoCloseable {
    static final String PINNED_TEMPLATE="6a0a630b683577b843d1709d19f7c781ffdd999e386750a1ddd769a3278bca54";
    static final int PORT=49523;
    private final String[] bodies=new String[15];
    private final boolean[] used=new boolean[15];
    private final long start;
    private final LongSupplier elapsedMillis;
    private boolean closed;
    private int running=-1;
    static void check(boolean ok)throws IOException{if(!ok)throw new IOException("Neutral approval denied");}
    private static String id(int n){return String.format(Locale.ROOT,"%064x",n);}
    private static String hex(String s)throws Exception{check(s.matches("[a-f0-9]{64}"));return s;}
    static String sha(byte[] data)throws Exception{
        StringBuilder out=new StringBuilder();
        for(byte b:MessageDigest.getInstance("SHA-256").digest(data))out.append(String.format(Locale.ROOT,"%02x",b&255));
        return out.toString();
    }
    static final class Blocked extends java.io.IOException {
        private Blocked(String message){super(message);}
    }
    static void require(boolean pass,String reason)throws Blocked{
        if(!pass)throw new Blocked(reason);
    }
    private static long ipv4(String dotted)throws Exception{
        String[] parts=dotted.split("[.]",-1);
        require(parts.length==4,"I01 · Nur IPv4 mit vier Zahlen eingeben, ohne Port.");
        long ip=0;
        for(String s:parts){
            require(s.matches("0|[1-9][0-9]{0,2}"),"I02 · Ungültige Ziffern, Leerzeichen oder führende Null.");int n=Integer.parseInt(s);require(n<256,"I03 · IPv4-Zahl größer als 255.");
            ip=(ip<<8)|n;
        }
        return ip;
    }
    static void subnet(String host,String phone,int prefix)throws Exception{
        long a=ipv4(host),b=ipv4(phone);
        require(a!=b,"I04 · Telefon-IP eingegeben. PC-IP verwenden.");
        require(prefix>=8&&prefix<=30,"I05 · Nicht unterstützte WLAN-Präfixlänge.");
        require((a>>>24)==10||((a>>>20)==0xac1&&prefix>=12)||((a>>>16)==0xc0a8&&prefix>=16),"I06 · Ziel oder Präfix liegt außerhalb der privaten IPv4-Bereiche.");
        long mask=(1L<<(32-prefix))-1;
        require((a&~mask)==(b&~mask),"I07 · PC und Telefon liegen in verschiedenen Subnetzen.");
        for(long x:new long[]{a,b})require((x&mask)!=0&&(x&mask)!=mask,"I08 · Netz- oder Broadcast-Adresse ist kein gültiges Ziel.");
    }
    private static String encode(Object v,int d)throws Exception{
        check(d<9);
        if(v instanceof Integer||v instanceof Long)return v.toString();
        if(v instanceof String){
            String s=(String)v;
            for(int i=0;i<s.length();i++){char c=s.charAt(i);check(c>=32&&c<127&&c!='"'&&c!=92);}
            return "\""+s+"\"";
        }
        List<String> fields=new ArrayList<>();
        if(v instanceof JSONArray){
            JSONArray arr=(JSONArray)v;
            for(int i=0;i<arr.length();i++)fields.add(encode(arr.get(i),d+1));
            return "["+String.join(",",fields)+"]";
        }
        check(v instanceof JSONObject);
        JSONObject obj=(JSONObject)v;
        Set<String> keys=new TreeSet<>();
        for(Iterator<String> it=obj.keys();it.hasNext();)keys.add(it.next());
        for(String k:keys)fields.add(encode(k,d+1)+":"+encode(obj.get(k),d+1));
        return "{"+String.join(",",fields)+"}";
    }
    static JSONObject read(byte[] data)throws Exception{
        check(data.length>0&&data.length<=32768);
        // Bound nesting before JSON decoding. Canonical roundtrip also catches
        // duplicate keys on Android JSONTokener implementations which replace them.
        int depth=0;boolean string=false;
        for(byte b:data){
            check(b>=32&&b<127&&b!=92);
            if(b=='"')string=!string;
            else if(!string){
                check("{}[],:0123456789".indexOf(b)>=0);
                if(b=='{'||b=='[')check(++depth<=8);
                if(b=='}'||b==']')check(--depth>=0);
            }
        }
        check(!string&&depth==0);
        String raw=new String(data,StandardCharsets.US_ASCII);
        JSONObject obj=new JSONObject(raw);check(raw.equals(encode(obj,0)));return obj;
    }
    NeutralApproval(byte[] active,String expectedPeer,List<byte[]> localFrames,LongSupplier elapsedMillis)throws Exception{
        this.elapsedMillis=elapsedMillis;start=elapsedMillis.getAsLong();
        JSONObject msg=read(active);
        check(msg.length()==5&&Integer.valueOf(2).equals(msg.get("v"))&&"active".equals(msg.get("op"))
            &&hex(expectedPeer).equals(msg.get("peer"))&&Integer.valueOf(120).equals(msg.get("ttlSeconds")));
        JSONArray grants=msg.getJSONArray("grants");check(grants.length()==15&&localFrames.size()==3);
        JSONObject first=grants.getJSONObject(0);
        String scope=hex(first.getString("scope"));
        check(!scope.equals(String.join("",Collections.nCopies(64,"1"))));
        Object epoch=first.get("epoch");
        check((epoch instanceof Integer||epoch instanceof Long)&&first.getLong("epoch")>=0&&first.getLong("epoch")<(1L<<52));
        List<String> ids=new ArrayList<>();
        int next=0;
        for(int i=0;i<15;i++){
            JSONObject g=grants.getJSONObject(i);
            String fresh=hex(g.getString("id"));
            check(!ids.contains(fresh)&&!fresh.matches("0{63}[0-9a-e]")&&scope.equals(g.get("scope"))&&epoch.equals(g.get("epoch")));
            ids.add(fresh);
            if(i==2||i==3){
                JSONArray images=g.getJSONArray("images");check(images.length()==i-1);
                for(int j=0;j<images.length();j++){
                    byte[] frame=localFrames.get(next++);check(frame.length<=240000);
                    String jpeg=Base64.getEncoder().encodeToString(frame);
                    check(jpeg.equals(images.get(j)));images.put(j,jpeg);
                }
            }
            bodies[i]=encode(g,0);
            if(i>=7&&i<=13){check(ids.get(i-7).equals(g.get("target")));g.put("target",id(i-7));}
            g.put("id",id(i)).put("scope",String.join("",Collections.nCopies(64,"1"))).put("epoch",1);
        }
        check(PINNED_TEMPLATE.equals(sha(encode(grants,0).getBytes(StandardCharsets.US_ASCII))));
    }
    private void active()throws IOException{
        long age=elapsedMillis.getAsLong()-start;check(!closed&&age>=0&&age<120000);
    }
    synchronized byte[] confirmed(int index)throws IOException{
        active();check(index>=0&&index<=6&&!used[index]&&running<0);
        used[index]=true;running=index;return bodies[index].getBytes(StandardCharsets.US_ASCII);
    }
    synchronized byte[] cancel()throws IOException{
        active();check(running>=0&&!used[running+7]);used[running+7]=true;
        return bodies[running+7].getBytes(StandardCharsets.US_ASCII);
    }
    synchronized boolean finish(int index)throws IOException{
        active();check(index>=0&&index==running);
        running=-1;return !used[index+7];
    }
    synchronized byte[] revoke()throws IOException{
        try{active();return bodies[14].getBytes(StandardCharsets.US_ASCII);}finally{close();}
    }
    public synchronized void close(){closed=true;Arrays.fill(bodies,null);}
}
