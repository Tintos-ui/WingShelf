package de.eaglemobile.viewer;

import android.net.Uri;
import androidx.media3.common.C;
import androidx.media3.datasource.BaseDataSource;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import java.io.EOFException;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.util.function.BooleanSupplier;

/** One authorized original per player. Never resolve a URL supplied by the page
 * or a container. Every new range is authenticated, even after a seek. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class LiveVideoSource extends BaseDataSource {
    static final class Factory implements DataSource.Factory {
        final Connection bound;
        final String id;
        final BooleanSupplier active;
        private String revision;
        Factory(Connection bound,String id,BooleanSupplier active){
            this.bound=bound;this.id=id;this.active=active;
        }
        @Override public DataSource createDataSource(){return new LiveVideoSource(this);}
        synchronized boolean accepts(String etag){
            if(etag==null)return false;
            if(revision==null)revision=etag;
            return revision.equals(etag);
        }
    }

    private final Factory factory;
    private VideoRangeSource source;
    private long position, remaining;
    private Uri uri;
    private LiveVideoSource(Factory factory){super(true);this.factory=factory;}

    @Override public long open(DataSpec spec)throws IOException{
        transferInitializing(spec);
        VideoRangeSource candidate=new VideoRangeSource(factory.bound,factory.id,factory.active,
                url->(HttpURLConnection)url.openConnection(Proxy.NO_PROXY),true);
        if(!factory.accepts(candidate.etag)||spec.position>candidate.getSize()){
            candidate.close();
            throw new IOException("Video source changed");
        }
        source=candidate;
        uri=spec.uri;
        position=spec.position;
        remaining=candidate.getSize()-position;
        if(spec.length!=C.LENGTH_UNSET)remaining=Math.min(remaining,spec.length);
        transferStarted(spec);
        return remaining;
    }
    @Override public int read(byte[] buffer,int offset,int length)throws IOException{
        if(length==0)return 0;
        if(remaining==0)return C.RESULT_END_OF_INPUT;
        int n=source.readAt(position,buffer,offset,(int)Math.min(remaining,length));
        if(n<1)throw new EOFException("Incomplete video");
        position+=n;remaining-=n;
        bytesTransferred(n);
        return n;
    }
    @Override public Uri getUri(){return uri;}
    @Override public void close(){
        if(source==null)return;
        source.close();source=null;uri=null;transferEnded();
    }
}
