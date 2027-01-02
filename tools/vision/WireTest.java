package de.eaglemobile.viewer;
import java.io.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;
import org.json.*;

public class WireTest {
    public static void main(String[] args)throws Exception {
        BufferedReader in=new BufferedReader(new InputStreamReader(System.in));
        int port=Integer.parseInt(in.readLine());
        String code=in.readLine();
        KeyStore store=KeyStore.getInstance("PKCS12");
        char[] password=in.readLine().toCharArray();
        store.load(new ByteArrayInputStream(Base64.getDecoder().decode(in.readLine())),password);
        List<byte[]> frames=new ArrayList<>();
        for(int i=0;i<3;i++)frames.add(Base64.getDecoder().decode(in.readLine()));
        boolean checkOnly=args.length!=0;
        try(VisionLink link=new VisionLink(port,!checkOnly)){
            JSONArray list=link.pair(code,(PrivateKey)store.getKey("test",password),(X509Certificate)store.getCertificate("test"));
            if(list.length()!=1)throw new AssertionError();
            link.load(list.getJSONObject(0));
            if(checkOnly){
                try{link.analyze(frames);throw new AssertionError("Check-only session leaked media");}
                catch(IOException denied){return;}
            }
            for(int n:new int[]{1,3}){
                JSONObject x=link.analyze(frames.subList(0,n));
                if(!"Fixture".equals(x.getString("title")))throw new AssertionError();
                System.out.println("validated "+n+" frame response");
            }
        }
    }
}
