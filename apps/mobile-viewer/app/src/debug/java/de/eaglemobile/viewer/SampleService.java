package de.eaglemobile.viewer;

import android.app.Service;
import android.content.Intent;
import android.os.*;
import java.util.Arrays;

/** Explicit, non-exported isolated debug endpoint. Only one generated pixel pair. */
public final class SampleService extends Service {
    static final int HELLO=3, READY=4, SAMPLE=5, RESULT=6;
    static byte[] sample(){return new byte[]{-1,0,0,-1,0,0,-1,-1};}
    private String nonce;
    private int caller;
    private long expires;
    private IBinder client;
    @Override public IBinder onBind(Intent intent){
        return new Messenger(new Handler(Looper.getMainLooper(),request->{
            Messenger reply=request.replyTo;
            if(Build.VERSION.SDK_INT<35||!android.os.Process.isIsolated()||reply==null||request.sendingUid<0||request.sendingUid==android.os.Process.myUid())return true;
            Bundle input=request.getData();
            String challenge=input.getString("grant");
            if(challenge==null||challenge.length()!=36)return true;
            Message out=Message.obtain();
            if(request.what==HELLO&&input.size()==1&&(nonce==null||caller==request.sendingUid&&!client.equals(reply.getBinder()))){
                nonce=challenge;caller=request.sendingUid;client=reply.getBinder();
                expires=SystemClock.elapsedRealtime()+60000;
                out.what=READY;
            }else if(request.what==SAMPLE&&challenge.equals(nonce)&&caller==request.sendingUid
                    &&client.equals(reply.getBinder())&&SystemClock.elapsedRealtime()<expires&&input.size()==2){
                nonce=""; // Spend before inspecting bytes, even on a bad request.
                byte[] data=input.getByteArray("rgba");
                if(!Arrays.equals(sample(),data))return true;
                out.what=RESULT;
                out.getData().putByteArray("rgba",data);
                out.getData().putString("tags",color(data,0)+", "+color(data,4));
            }else return true;
            out.getData().putString("grant",challenge);
            try{reply.send(out);}catch(RemoteException ignored){}
            return true;
        })).getBinder();
    }
    private static String color(byte[] data,int offset){
        return (data[offset]&255)>(data[offset+2]&255)?"red":"blue";
    }
}
