package de.eaglemobile.viewer;

import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Upload starts behind a durable receipt check. Only reconciliation may clear an uncertain transfer. */
final class ImportClient {
    private enum Mode { NOW, SYNC, RECONCILE }
    interface Progress { void update(long done,long total); }
    interface Transport {
        JSONObject prepare(ImportQueue.Entry item)throws Exception;
        JSONObject upload(ImportQueue.Entry item,File copy,Progress progress)throws Exception;
        JSONObject status(ImportQueue.Entry item)throws Exception;
    }
    private static final Set<String> ACTIVE=new HashSet<>();

    private static final class Web implements Transport {
        final Connection connection;
        final SyncClient.Cancel cancel;
        Web(Connection connection,SyncClient.Cancel cancel){this.connection=connection;this.cancel=cancel;}

        public JSONObject prepare(ImportQueue.Entry item)throws Exception {
            byte[] data=item.prepare().toString().getBytes(StandardCharsets.UTF_8);
            if(data.length>768000)throw new IOException("Import metadata is too large.");
            return request("prepare",data,null,0,null);
        }
        public JSONObject upload(ImportQueue.Entry item,File copy,Progress progress)throws Exception {
            return request("upload/"+item.transferId,null,copy,item.size,progress);
        }
        public JSONObject status(ImportQueue.Entry item)throws Exception {
            // A plain GET can race a delayed upload. Reconciliation retires an
            // unused ID on Connect before it authorizes another attempt.
            return request("reconcile/"+item.transferId,new byte[0],null,0,null);
        }

        private JSONObject request(String route,byte[] json,File file,long size,Progress progress)throws Exception {
            cancel.check();
            HttpURLConnection http=(HttpURLConnection)new URL(connection.base+"/api/mobile/import/"+route)
                    .openConnection(Proxy.NO_PROXY);
            http.setInstanceFollowRedirects(false);
            http.setConnectTimeout(5000);http.setReadTimeout(120000);http.setUseCaches(false);
            http.setRequestProperty("Accept","application/json");
            http.setRequestProperty("Authorization","Bearer "+connection.token);
            try {
                cancel.attach(http);
                if(file!=null || json!=null){
                    http.setRequestMethod("POST");http.setDoOutput(true);
                    http.setRequestProperty("Content-Type",file==null?"application/json":"application/octet-stream");
                    http.setFixedLengthStreamingMode(file==null?json.length:size);
                    try(OutputStream out=http.getOutputStream()){
                        if(file==null)out.write(json);
                        else try(InputStream in=new FileInputStream(file)){
                            byte[] buffer=new byte[64*1024];
                            long sent=0;
                            for(int n;(n=in.read(buffer))!=-1;){
                                cancel.check();
                                if(sent+n>size)throw new IOException("Private copy changed.");
                                out.write(buffer,0,n);sent+=n;
                                if(progress!=null)progress.update(sent,size);
                            }
                            if(sent!=size)throw new IOException("Private copy incomplete.");
                        }
                    }
                }
                cancel.check();
                int code=http.getResponseCode();
                if(code<200 || code>=300)throw new Connection.HttpError(code,error(code));
                try(InputStream in=http.getInputStream();ByteArrayOutputStream body=new ByteArrayOutputStream()){
                    byte[] buffer=new byte[2048];
                    for(int n;(n=in.read(buffer))!=-1;){
                        cancel.check();
                        if(body.size()+n>16384)throw new IOException("Import response too large.");
                        body.write(buffer,0,n);
                    }
                    return new JSONObject(new String(body.toByteArray(),StandardCharsets.UTF_8));
                }
            }finally{cancel.detach(http);http.disconnect();}
        }
    }

    private static String error(int code) {
        switch(code){
            case 400:return "Review the file and metadata.";
            case 401:case 403:return "Check pairing and permission for this folder.";
            case 404:return "Destination or receipt unavailable. Check the original library.";
            case 409:return "Check the active library, folder and transfer status.";
            case 413:return "File or metadata exceeds the transfer limit.";
            case 415:return "Connect does not support this file.";
            case 501:return "Check desktop import permission and destination in Connect. Draft kept.";
            case 507:return "Not enough free storage on the desktop.";
            case 503:return "The desktop is busy. Check it before retrying.";
            default:return "Connect returned HTTP "+code+".";
        }
    }

    static ImportQueue.Entry send(Connection c,ImportQueue queue,ImportQueue.Entry reviewed,boolean confirmed,
                                  SyncClient.Cancel cancel,Progress progress)throws Exception {
        return transfer(c,queue,reviewed,confirmed,false,cancel,progress,new Web(c,cancel));
    }
    static ImportQueue.Entry reconcile(Connection c,ImportQueue queue,ImportQueue.Entry reviewed,
                                       SyncClient.Cancel cancel)throws Exception {
        return transfer(c,queue,reviewed,false,true,cancel,null,new Web(c,cancel));
    }

    static int sendConfirmed(Connection c,ImportQueue queue,SyncClient.Cancel cancel,Progress progress)throws Exception {
        return sendConfirmed(c,queue,cancel,progress,new Web(c,cancel));
    }

    // The manual Sync button owns one snapshot. Approvals added while this
    // pass is running wait for a later tap. A revoked entry stops the pass.
    static int sendConfirmed(Connection c,ImportQueue queue,SyncClient.Cancel cancel,Progress progress,
                             Transport transport)throws Exception {
        acquire(c,queue);
        try {
            cancel.check();
            List<ImportQueue.Entry> approved=queue.confirmed();
            long total=0,done=0;
            for(ImportQueue.Entry item:approved)total+=item.size;
            for(ImportQueue.Entry item:approved){
                cancel.check();
                final long offset=done,bytes=total;
                Progress part=progress==null?null:(n,size)->progress.update(offset+n,bytes);
                ImportQueue.Entry result=execute(c,queue,item,Mode.SYNC,cancel,part,transport);
                if(!ImportQueue.IMPORTED.equals(result.state))
                    throw new IOException("Import stopped. Check the queue before continuing.");
                done+=item.size;
                if(progress!=null)progress.update(done,total);
            }
            return approved.size();
        } finally {release(c);}
    }

    // Share the reservation across immediate transfers, manual batches and
    // status checks, including during activity recreation.
    private static void acquire(Connection c,ImportQueue queue)throws IOException {
        queue.requirePairing(c);
        if(!Connection.validBase(c.base))throw new IOException("Invalid desktop address.");
        synchronized(ACTIVE){
            if(!ACTIVE.add(c.deviceId))throw new IOException("This library already has an import in progress.");
        }
    }
    private static void release(Connection c){synchronized(ACTIVE){ACTIVE.remove(c.deviceId);}}

    private static void validate(JSONObject result,ImportQueue.Entry item)throws IOException {
        if(!item.transferId.equals(result.opt("id")) || !item.serverId.equals(result.opt("serverId"))
                || !item.libraryId.equals(result.opt("libraryId")) || !item.folderId.equals(result.opt("folderId"))
                || !item.sha256.equals(result.opt("sha256")) || !(result.opt("bytes") instanceof Number)
                || result.optDouble("bytes",-1)!=item.size)
            throw new IOException("Import receipt does not match the reviewed file and destination.");
    }
    private static ImportQueue.Entry finish(ImportQueue queue,ImportQueue.Entry pending,JSONObject result)throws Exception {
        validate(result,pending);
        String state=result.optString("state","");
        if("complete".equals(state) && result.opt("itemId") instanceof String && OfflineStore.id(result.getString("itemId")))
            return queue.change(pending,ImportQueue.IMPORTED,"Imported and verified.",result.getString("itemId"));
        if("failed".equals(state))
            return queue.change(pending,ImportQueue.FAILED,"No import committed. Review and retry.","");
        if("uncertain".equals(state))return pending;
        throw new IOException("Unrecognized import receipt. Check status before continuing.");
    }

    static ImportQueue.Entry transfer(Connection c,ImportQueue queue,ImportQueue.Entry review,boolean confirmed,
                                      boolean checkOnly,SyncClient.Cancel cancel,Progress progress,Transport transport)throws Exception {
        if(!checkOnly&&!confirmed)throw new IOException("Confirm this destination and file first.");
        acquire(c,queue);
        try {return execute(c,queue,review,checkOnly?Mode.RECONCILE:Mode.NOW,cancel,progress,transport);}
        finally {release(c);}
    }

    private static ImportQueue.Entry execute(Connection c,ImportQueue queue,ImportQueue.Entry review,
                                             Mode mode,SyncClient.Cancel cancel,
                                             Progress progress,Transport transport)throws Exception {
        queue.requirePairing(c);
        if(!c.libraryId.equals(review.libraryId)||!OfflineStore.id(review.folderId))
            throw new IOException("Review the selected library and folder.");
        cancel.check();
        ImportQueue.Entry item=queue.get(review.id);
        if(!item.matches(review))throw new IOException("Import changed. Review it again.");
        if(mode==Mode.RECONCILE){
            if(!ImportQueue.UNCERTAIN.equals(item.state))throw new IOException("No pending receipt.");
            // A missing or malformed receipt is not evidence that no write occurred.
            return finish(queue,item,transport.status(item));
        }
        if(mode==Mode.SYNC ? !ImportQueue.CONFIRMED.equals(item.state) : !item.editable())
            throw new IOException("Import is not available for this operation.");
        File file;
        try{
            file=queue.file(item);
            if(!ImportQueue.digest(file,cancel).equals(item.sha256))throw new IOException("Private copy changed.");
        }catch(IOException invalid){
            cancel.check();
            String message="Check the private copy and select the original again.";
            queue.change(item,ImportQueue.FAILED,message,"");
            throw new IOException(message,invalid);
        }
        cancel.check();
        queue.requirePairing(c);
        if(!queue.get(item.id).matches(item))throw new IOException("Import changed. Review it again.");
        JSONObject ready;
        try {
            ready=transport.prepare(item);
            validate(ready,item);
        } catch(Exception failure) {
            // No file bytes have left this client. Preparing a draft cannot add an item.
            String text=cancel.isCancelled()?"Cancelled before transfer. Draft kept.":
                    failure instanceof Connection.HttpError?error(((Connection.HttpError)failure).status):
                    "Unable to prepare transfer. Check Connect and try again.";
            queue.change(item,ImportQueue.FAILED,text,"");
            throw new IOException(text,failure);
        }
        ImportQueue.Entry pending=queue.change(item,ImportQueue.UNCERTAIN,
                "Transfer unconfirmed. Check status before retrying.","");
        if(!"ready".equals(ready.opt("state")))return finish(queue,pending,ready);
        if(cancel.isCancelled())
            return queue.change(pending,ImportQueue.FAILED,"Cancelled before upload. Draft kept.","");
        // A crash, timeout, cancellation or invalid receipt after this point
        // leaves this transfer ID locked until Connect verifies the outcome.
        try {
            queue.requirePairing(c);
            return finish(queue,pending,transport.upload(pending,file,progress));
        }catch(Exception failure){
            throw new IOException("Transfer unconfirmed. Check status before retrying.",failure);
        }
    }
}
