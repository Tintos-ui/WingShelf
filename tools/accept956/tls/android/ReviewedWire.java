package de.wingshelf.neutralcheck;

import java.io.*;
import java.net.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.*;
import javax.net.ssl.*;
import org.json.*;

final class ReviewedWire {
    static void check(boolean b)throws IOException { if(!b)throw new IOException("Review rejected"); }
    static void bind(JSONObject req,JSONObject reply)throws Exception{
        int count=1;
        for(String k:new String[]{"v","scope","epoch","id","op","target","role","model"}){
            if(!req.has(k))continue;
            count++;
            if(!k.equals("model"))check(req.get(k).equals(reply.get(k)));
            else{
                JSONObject m=req.getJSONObject(k),r=reply.getJSONObject(k);
                check(m.length()==4&&r.length()==4);
                for(String p:new String[]{"name","digest","dim","version"})check(m.get(p).equals(r.get(p)));
            }
        }
        check(reply.length()==count&&!reply.isNull("result"));
        String op=req.getString("op");
        if(op.endsWith(".embed")){
            JSONObject v=reply.getJSONObject("result");
            check(v.length()==1&&v.get("f32le") instanceof String&&Integer.valueOf(1024).equals(req.getJSONObject("model").get("dim")));
            byte[] bytes=Base64.getDecoder().decode(v.getString("f32le"));
            check(bytes.length==4096&&Base64.getEncoder().encodeToString(bytes).equals(v.getString("f32le")));
            FloatBuffer buf=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
            double norm=0;while(buf.hasRemaining()){double x=buf.get();norm+=x*x;}
            check(Math.abs(norm-1)<0.001);
        }else if(op.equals("chat.review")){
            JSONObject r=reply.getJSONObject("result");
            JSONArray refs=req.getJSONArray("context");
            boolean ok=false;
            for(int i=0;i<refs.length();i++)ok|=refs.getJSONObject(i).get("id").equals(r.get("source"));
            check(ok&&r.length()==2&&r.get("answer") instanceof String&&r.getString("answer").length()<=512);
        }else if(op.equals("review")){
            JSONObject r=reply.getJSONObject("result");
            check(r.length()==3&&r.get("title") instanceof String&&r.get("description") instanceof String
                &&r.getString("title").length()<=120&&r.getString("description").length()<=500);
            JSONArray tags=r.getJSONArray("tags");check(tags.length()<=12);
            for(int i=0;i<tags.length();i++)check(tags.get(i) instanceof String&&tags.getString(i).length()<=48);
        }else if(op.equals("list"))check(reply.getJSONArray("result").length()==3);
        else check(Arrays.asList("load","cancel","revoke").contains(op)&&Boolean.TRUE.equals(reply.get("result")));
    }
}
