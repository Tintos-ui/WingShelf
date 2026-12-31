package de.eaglemobile.viewer;

import android.app.Service;
import android.content.Intent;
import android.os.*;
import java.util.Arrays;

/** Debug only. One fixed sample via Binder. No file names, URLs, prompts or model. */
public final class SampleService extends Service {
    static byte[] sample(){return new byte[]{-1,0,0,-1,0,0,-1,-1};}
    private Messenger endpoint;
    @Override public IBinder onBind(Intent intent){
        endpoint=new Messenger(new Handler(Looper.getMainLooper(),request->{
            Messenger reply=request.replyTo;
            if(reply==null||request.what!=1)return true;
            byte[] data=request.getData().getByteArray("rgba");
            if(!Arrays.equals(sample(),data))return true;
            Message result=Message.obtain(null,2,request.arg1,android.os.Process.myUid());
            result.getData().putByteArray("rgba",data);
            try{reply.send(result);}catch(RemoteException ignored){}
            return true;
        }));
        return endpoint.getBinder();
    }
}
