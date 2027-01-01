package de.eaglemobile.viewer;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.*;

/** Synthetic three-frame motion and its still poster. No path from the caller is opened. */
public final class RichFixture extends ContentProvider {
    static final Uri GIF=Uri.parse("content://de.eaglemobile.viewer.test.rich/motion.gif");
    static final Uri PNG=Uri.parse("content://de.eaglemobile.viewer.test.rich/poster.png");

    public static final class Access extends BroadcastReceiver {
        @Override public void onReceive(Context context,Intent request){
            for(Uri uri:new Uri[]{GIF,PNG}){
                if("grant".equals(request.getAction()))
                    context.grantUriPermission("de.eaglemobile.viewer",uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);
                else context.revokeUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }
            setResultCode(71);
        }
    }
    static byte[] original(Uri uri) {
        if(GIF.equals(uri))return android.util.Base64.decode("R0lGODlhJAAYAIEAAP+lAAAAgAAAAAAAACH/C05FVFNDQVBFMi4wAwEAAAAh+QQADAAAACwAAAAAJAAYAAAIWAADCBxIsKDBgwgTKlxoEIDDhxABMJwYseJEhhUjXlyYEeJGhR0ffkwY0uFIhCUlnmxYciXLkC4LpoxJcCZNgTZv5qS5M2ZPlz9XBj05dGTRj0dvKl26MSAAIfkEARoAAgAsAAACABcAFACB/6UAAACAAAAAAAAACE8AAwgcSDCAAAAIEyoEULDhwYULGxZ8CDGhRIIUKzK8KDBjRY4dNVoE6REiSIMiEZ4sGZFkyo0cWSpc+ZJmSpsicWrU+dHlTZ85ge4UWjEgACH5BAEjAAIALAwAAgAXABQAgf+lAAAAgAAAAAAAAAhPAAMIHEgwgAAACBMqBFCw4cGFCxsWfAgxoUSCFCsyvCgwY0WOHTVaBOkRIkiDIhGeLBmRZMqNHFkqXPmSZkqbInFq1PnR5U2fOYHuFFoxIAA7",0);
        if(PNG.equals(uri))return android.util.Base64.decode("iVBORw0KGgoAAAANSUhEUgAAACQAAAAYCAIAAAAd2sgZAAAAOUlEQVR4nGNkYGhgoBdgoptNDAwMjP+XElIR3UAty+jqs1HLRi0btWzUslHLRi0btWwwW8Y4bFtXAMcXA64fUtD5AAAAAElFTkSuQmCC",0);
        throw new IllegalArgumentException();
    }
    public boolean onCreate(){return true;}
    public String getType(Uri uri){return GIF.equals(uri)?"image/gif":PNG.equals(uri)?"image/png":null;}
    public Cursor query(Uri uri,String[] projection,String where,String[] args,String sort){
        MatrixCursor rows=new MatrixCursor(new String[]{"_display_name","_size"});
        rows.addRow(new Object[]{uri.getLastPathSegment(),original(uri).length});
        return rows;
    }
    public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        if(!"r".equals(mode))throw new FileNotFoundException();
        try{
            File temp=File.createTempFile("rich",".tmp",getContext().getCacheDir());
            try{
                try(FileOutputStream out=new FileOutputStream(temp)){out.write(original(uri));}
                return ParcelFileDescriptor.open(temp,ParcelFileDescriptor.MODE_READ_ONLY);
            }finally{temp.delete();}
        }catch(IOException e){throw new FileNotFoundException(e.toString());}
    }
    public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    public int delete(Uri u,String w,String[] a){throw new UnsupportedOperationException();}
    public int update(Uri u,ContentValues v,String w,String[] a){throw new UnsupportedOperationException();}
}
