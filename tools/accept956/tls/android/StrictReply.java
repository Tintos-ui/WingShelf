package de.wingshelf.neutralcheck;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;
import org.json.*;

/** Offline boundary for already authorized v2 replies. No transport or grant creation. */
final class StrictReply {
    private static void require(boolean v)throws IOException{
        if(!v)throw new IOException("Invalid reviewed reply");
    }
    private static String quote(String s)throws IOException{
        for(int i=0;i<s.length();){
            int c=s.codePointAt(i);
            require(c>=32 && (c<0xd800 || c>0xdfff));
            i+=Character.charCount(c);
        }
        return "\""+s.replace("\\","\\\\").replace("\"","\\\"")+"\"";
    }
    private static String encode(Object x)throws Exception{
        if(x instanceof String)return quote((String)x);
        if(x instanceof Boolean||x instanceof Integer||x instanceof Long)return x.toString();
        List<String> items=new ArrayList<>();
        if(x instanceof JSONObject){
            JSONObject o=(JSONObject)x;
            TreeSet<String> keys=new TreeSet<>();
            for(Iterator<String> i=o.keys();i.hasNext();)keys.add(i.next());
            for(String k:keys)items.add(quote(k)+":"+encode(o.get(k)));
            return "{"+String.join(",",items)+"}";
        }
        require(x instanceof JSONArray);
        JSONArray a=(JSONArray)x;
        for(int i=0;i<a.length();i++)items.add(encode(a.get(i)));
        return "["+String.join(",",items)+"]";
    }
    static JSONObject parse(byte[] bytes)throws Exception{
        require(bytes.length>0 && bytes.length<=32768);
        String s=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        // Reject non-wire tokens before Android's lenient parser can recurse.
        int level=0;boolean string=false;
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);
            if(string&&c=='\\'){
                require(++i<s.length()&&"\\\"".indexOf(s.charAt(i))>=0);continue;
            }
            if(c=='"')string=!string;
            else if(!string){
                if(c=='{'||c=='[')require(++level<=8);
                else if(c=='}'||c==']')require(--level>=0);
                else require("0123456789-truefals,:".indexOf(c)>=0);
            }
        }
        require(level==0&&!string);
        JSONObject o=new JSONObject(s);
        require(encode(o).equals(s));
        return o;
    }
    static String plain(Object x,int n)throws IOException{
        require(x instanceof String);
        String s=(String)x;
        require(!s.isEmpty()&&s.length()<=n&&s.equals(s.trim())&&Normalizer.isNormalized(s,Normalizer.Form.NFC));
        require(!s.toLowerCase(Locale.ROOT).contains("www.")&&!s.matches("(?s).*[a-zA-Z]:.*"));
        for(int i=0;i<s.length();){
            int cp=s.codePointAt(i),k=Character.getType(cp);
            require("<>/\\@".indexOf(cp)<0&&k!=Character.FORMAT&&k!=Character.CONTROL&&k!=Character.SURROGATE&&
                k!=Character.PRIVATE_USE&&k!=Character.UNASSIGNED&&k!=Character.LINE_SEPARATOR&&k!=Character.PARAGRAPH_SEPARATOR);
            if(i==0||i+Character.charCount(cp)==s.length())require(!Character.isSpaceChar(cp));
            i+=Character.charCount(cp);
        }
        return s;
    }
    static void checkResult(JSONObject request,JSONObject reply,JSONObject permitted)throws Exception{
        String op=request.getString("op");
        if(op.equals("list")){
            JSONArray roles=reply.getJSONArray("result");
            require(roles.length()==3&&permitted.length()==3);
            String[] order={"vision","language","embedding"};
            for(int i=0;i<3;i++){
                JSONObject slot=roles.getJSONObject(i);
                String role=order[i];
                require(slot.length()==3&&role.equals(slot.get("role"))&&
                    encode(slot.get("model")).equals(encode(permitted.get(role))));
                require(slot.getJSONArray("required").toString().equals(i==0?"[\"completion\",\"vision\"]":
                    i==1?"[\"completion\"]":"[\"embedding\"]"));
            }
        }else if(request.has("role")){
            String role=request.getString("role");
            require(encode(permitted.get(role)).equals(encode(request.get("model"))));
            if(op.equals("review")){
                require(role.equals("vision"));
                JSONObject o=reply.getJSONObject("result");
                plain(o.get("title"),120);plain(o.get("description"),500);
                Set<String> seen=new HashSet<>();
                JSONArray tags=o.getJSONArray("tags");
                for(int i=0;i<tags.length();i++){
                    String tag=plain(tags.get(i),48);
                    require(!tag.contains(",")&&seen.add(tag.toLowerCase(Locale.ROOT)));
                }
            }else if(op.equals("chat.review")){
                require(role.equals("language"));
                plain(reply.getJSONObject("result").get("answer"),512);
            }else if(op.endsWith(".embed"))require(role.equals("embedding"));
        }
    }
}
