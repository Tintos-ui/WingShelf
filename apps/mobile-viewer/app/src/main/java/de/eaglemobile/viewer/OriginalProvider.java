package de.eaglemobile.viewer;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.*;

/** One short-lived read grant per explicit "Open with" action. No path is accepted from a URI. */
public final class OriginalProvider extends ContentProvider {
    private static final Map<Uri,Original> grants=new LinkedHashMap<>();
    static final class Original {
        final File file;
        final String name,type;
        final long expires=SystemClock.elapsedRealtime()+15*60*1000;
        Original(File file,String name,String type){this.file=file;this.name=name;this.type=type;}
    }
    static synchronized Uri issue(Context context,File file,String name,String type){
        Uri uri=new Uri.Builder().scheme("content").authority(context.getPackageName()+".original")
            .appendPath(UUID.randomUUID().toString()).appendPath(name).build();
        grants.entrySet().removeIf(entry->entry.getValue().expires<SystemClock.elapsedRealtime());
        while(grants.size()>=12)grants.remove(grants.keySet().iterator().next());
        grants.put(uri,new Original(file,name,type));
        return uri;
    }
    private static synchronized Original find(Uri uri){
        Original item=grants.get(uri);
        if(item==null||item.expires<SystemClock.elapsedRealtime()||!item.file.isFile())
            throw new SecurityException("This temporary original is unavailable.");
        return item;
    }
    @Override public boolean onCreate(){return true;}
    @Override public String getType(Uri uri){return find(uri).type;}
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        if(!"r".equals(mode))throw new SecurityException("Read only.");
        return ParcelFileDescriptor.open(find(uri).file,ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String order){
        Original value=find(uri);
        String[] columns=projection!=null?projection:new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};
        MatrixCursor cursor=new MatrixCursor(columns);
        Object[] record=new Object[columns.length];
        for(int i=0;i<columns.length;i++){
            if(OpenableColumns.DISPLAY_NAME.equals(columns[i]))record[i]=value.name;
            if(OpenableColumns.SIZE.equals(columns[i]))record[i]=value.file.length();
        }
        cursor.addRow(record);return cursor;
    }
    @Override public int delete(Uri uri,String selection,String[] args){throw new UnsupportedOperationException();}
    @Override public Uri insert(Uri uri,ContentValues values){throw new UnsupportedOperationException();}
    @Override public int update(Uri uri,ContentValues values,String selection,String[] args){throw new UnsupportedOperationException();}
}
