package de.eaglemobile.viewer;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteDatabaseCorruptException;
import java.io.File;

/** Private derived data only. Construct explicitly on a worker, never during catalog loading. */
final class DeviceVectorStore implements AutoCloseable {
    private final SQLiteDatabase database;
    final VectorIndex index;

    static void checkExisting(Context context,LibraryDraft draft)throws Exception{
        if(!Connection.secret(draft.library()))throw new IllegalArgumentException();
        File db=new File(context.getNoBackupFilesDir(),"descriptions-"+draft.library()+".db");
        if(!db.isFile())return;
        try(DeviceVectorStore store=new DeviceVectorStore(db)){
            draft.stored=new CaptionCatalog(draft,store.index).stored;
        }
    }
    DeviceVectorStore(File path){
        database=SQLiteDatabase.openDatabase(path.getAbsolutePath(),null,
            SQLiteDatabase.CREATE_IF_NECESSARY|SQLiteDatabase.NO_LOCALIZED_COLLATORS,
            db->{throw new SQLiteDatabaseCorruptException("Vector index unavailable");});
        try{
            index=new VectorIndex(new VectorIndex.Sql(){
                public void transaction(Runnable action){
                    database.beginTransaction();
                    try{
                        action.run();
                        database.setTransactionSuccessful();
                    }finally{database.endTransaction();}
                }
                public void exec(String sql,Object... args){
                    if(args.length==0)database.execSQL(sql);
                    else database.execSQL(sql,args);
                }
                public void query(String sql,VectorIndex.Visitor visitor,String... args){
                    try(Cursor cursor=database.rawQuery(sql,args)){
                        VectorIndex.Row row=new VectorIndex.Row(){
                            public String text(int i){return cursor.getString(i);}
                            public byte[] blob(int i){return cursor.getBlob(i);}
                        };
                        while(cursor.moveToNext())visitor.visit(row);
                    }
                }
            });
            database.setMaximumSize(320L*1024*1024);
        }catch(RuntimeException|Error failure){
            database.close();
            throw failure;
        }
    }
    public void close(){database.close();}
}
