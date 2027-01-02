package de.eaglemobile.viewer;

import android.database.sqlite.SQLiteDatabase;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.util.Collections;
import static org.junit.Assert.*;
import static de.eaglemobile.viewer.VectorIndex.*;

@RunWith(AndroidJUnit4.class)
public final class DeviceVectorStoreTest {
    @Test public void reopenRankDelete()throws Exception{
        File file=File.createTempFile("synthetic-index-", ".db",
                InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir());
        String id=String.join("",Collections.nCopies(64,"a"));
        Model model=new Model("fixture",id,2,"v1");
        Item item=new Item(id,"sample",id,Kind.VIDEO);
        try{
            try(DeviceVectorStore store=new DeviceVectorStore(file)){
                store.index.track(item,null);
                store.index.upsert(model,item,200,new float[]{-1,0});
                store.index.upsert(model,item,300,new float[]{3,4});
            }
            try(DeviceVectorStore store=new DeviceVectorStore(file)){
                Hit hit=store.index.search(model,new float[]{1,0},Collections.singleton(id),Kind.VIDEO,1).get(0);
                assertEquals(300,hit.frameMs);
                assertEquals(0.6,hit.score,1e-7);
                store.index.deleteLibrary(id);
                assertEquals(0,store.index.size());
            }
        }finally{SQLiteDatabase.deleteDatabase(file);}
    }
}
