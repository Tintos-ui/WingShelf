package de.eaglemobile.viewer;

import java.io.*;
import java.net.URI;
import javax.net.ssl.HttpsURLConnection;
import java.nio.file.*;
import java.util.function.*;
import org.json.JSONObject;

public final class LargeCapture {
    private static final URI ADDRESS=URI.create("https://example.org/test.mp4");
    private static final String TYPE="video/mp4";
    private static final BooleanSupplier GO=()->false;
    private interface Action { void run() throws Exception; }
    private static void fails(Class<? extends IOException> kind,Action action)throws Exception{
        try{action.run();throw new AssertionError("Unexpected success");}
        catch(IOException e){if(!kind.isInstance(e))throw e;}
    }
    // No sockets. Drive the same HTTPS status/header/body entry point as preview().
    private static final class Fixture extends HttpsURLConnection {
        final File source;
        String encoding,transfer;
        int status=200,opens;
        Fixture(File source)throws Exception{super(ADDRESS.toURL());this.source=source;}
        public int getResponseCode(){return status;}
        public String getHeaderField(String name){return "Transfer-Encoding".equalsIgnoreCase(name)?transfer:null;}
        public String getContentType(){return "application/mp4";}
        public String getContentEncoding(){return encoding;}
        public long getContentLengthLong(){return source.length();}
        public InputStream getInputStream()throws IOException{opens++;return new FileInputStream(source);}
        public void connect(){throw new AssertionError();}
        public boolean usingProxy(){return false;}
        public void disconnect(){}
        public String getCipherSuite(){throw new AssertionError();}
        public java.security.cert.Certificate[] getLocalCertificates(){throw new AssertionError();}
        public java.security.cert.Certificate[] getServerCertificates(){throw new AssertionError();}
    }
    private static void rejected(File root,File source,long size,BooleanSupplier stop,LongSupplier free,
                                 Class<? extends IOException> kind)throws Exception{
        File file=File.createTempFile("preview-",".part",root);
        try(InputStream in=new FileInputStream(source)){
            fails(kind,()->CaptureSource.read(ADDRESS,TYPE,size,in,file,stop,n->{},true,free));
        }
        assert !file.exists();
    }
    private static void clean(OfflineStore store){
        assert store.current.count==0 && store.media.list().length==0;
        assert !new File(store.root,"incoming").exists();
    }
    public static void main(String[] args)throws Exception{
        File root=new File(args[0]),source=new File(root,"source.mp4");
        long size=source.length(),margin=OfflineStore.RESERVE+OfflineStore.MAX_JSON+(8L<<20);
        assert size>CaptureSource.MAX_BYTES;
        LongSupplier space=root::getUsableSpace;
        CaptureSource.requireSpace(margin+2*LocalLibrary.MAX_MEDIA,2*LocalLibrary.MAX_MEDIA);
        fails(CaptureSource.Problem.class,()->CaptureSource.requireSpace(margin+2*LocalLibrary.MAX_MEDIA-1,2*LocalLibrary.MAX_MEDIA));
        File file=File.createTempFile("preview-",".part",root);
        try(InputStream in=new FileInputStream(source)){
            for(long length:new long[]{LocalLibrary.MAX_MEDIA+1,Long.MAX_VALUE})
                fails(CaptureSource.Problem.class,()->CaptureSource.read(ADDRESS,TYPE,length,in,file,GO,n->{},true,space));
            fails(CaptureSource.Problem.class,()->CaptureSource.read(ADDRESS,TYPE,size,in,file,GO));
            fails(CaptureSource.Problem.class,()->CaptureSource.read(ADDRESS,"image/jpeg",size,in,file,GO,n->{},true,space));
            assert in.available()==size;
            fails(CaptureSource.Problem.class,()->CaptureSource.read(ADDRESS,TYPE,-1,in,file,GO,n->{},true,space));
            assert file.length()<=CaptureSource.MAX_BYTES;
        }
        Files.delete(file.toPath()); // small/unknown path belongs to WebCapture
        int[] tick={0};
        rejected(root,source,size,GO,()->margin+2*size-1,CaptureSource.Problem.class);
        rejected(root,source,size,GO,()->++tick[0]<12?space.getAsLong():0,CaptureSource.Problem.class);
        assert tick[0]==12;
        tick[0]=0;
        rejected(root,source,size,()->++tick[0]>100,space,InterruptedIOException.class);
        rejected(root,source,size+1,GO,space,CaptureSource.Problem.class);
        rejected(root,source,size-1,GO,space,CaptureSource.Problem.class);
        System.out.println("PASS scope, boundary arithmetic, space loss, cancel, short/long bodies and cleanup");
        Connection c=LocalLibrary.create(root,"Fixture","");
        OfflineStore store=LocalLibrary.storage(root,c.deviceId);
        File preview=File.createTempFile("preview-",".part",root);
        CaptureSource.Preview result;
        int[] progress={0};
        Fixture response=new Fixture(source);
        response.status=206;
        fails(CaptureSource.Problem.class,()->CaptureSource.response(response,ADDRESS,preview,GO,n->{},true));
        assert response.opens==0;
        response.status=200;response.encoding="gzip";
        fails(CaptureSource.Problem.class,()->CaptureSource.response(response,ADDRESS,preview,GO,n->{},true));
        response.encoding=null;response.transfer="chunked";
        fails(CaptureSource.Problem.class,()->CaptureSource.response(response,ADDRESS,preview,GO,n->{},true));
        assert preview.length()==0;
        response.transfer=null;
        fails(CaptureSource.ApprovalRequired.class,()->CaptureSource.response(response,ADDRESS,preview,GO,n->{},true));
        fails(CaptureSource.ApprovalRequired.class,()->CaptureSource.response(response,ADDRESS,preview,GO,n->{},true,size+1));
        assert response.opens==0;
        result=CaptureSource.response(response,ADDRESS,preview,GO,n->{assert n>=progress[0];progress[0]=n;},true,size);
        assert progress[0]==size && store.current.count==0 && Files.mismatch(source.toPath(),preview.toPath())==-1;
        tick[0]=0;
        try(InputStream in=new FileInputStream(preview)){
            fails(InterruptedIOException.class,()->LocalLibrary.add(store,in,"review.mp4",TYPE,null,size,result.digest,()->++tick[0]>60));
        }
        clean(store);
        try(RandomAccessFile edit=new RandomAccessFile(preview,"rw")){
            edit.seek(size/2);
            int b=edit.readUnsignedByte();
            edit.seek(size/2);edit.write(b^1);
            try(InputStream in=new FileInputStream(preview)){
                fails(LocalLibrary.ChangedPreview.class,()->LocalLibrary.add(store,in,"review.mp4",TYPE,null,size,result.digest));
            }
            clean(store);
            edit.seek(size/2);edit.write(b);
        }
        System.out.println("PASS no auto-save, interrupted copy, changed preview and rollback");
        try(InputStream in=new FileInputStream(preview)){
            JSONObject row=LocalLibrary.add(store,in,"review.mp4",TYPE,null,size,result.digest);
            assert store.current.count==1 && row.getLong("size")==size && row.getString("sha256").equals(result.digest);
            OfflineStore reopened=LocalLibrary.storage(root,c.deviceId);
            File saved=reopened.target(reopened.current.ref(row.getString("id"),"media"));
            Files.copy(saved.toPath(),new File(root,"saved.mp4").toPath());
            System.out.println("PASS reopened original "+saved.length()+" bytes SHA256 "+result.digest);
        }
    }
}
