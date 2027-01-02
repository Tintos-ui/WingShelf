package de.eaglemobile.viewer;

import android.app.AlertDialog;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;

/** Phone-only catalog selection. No preview decoding, file access or transport while browsing. */
final class VisionPicker {
    static final class Row {
        final String id, caption, search;
        Row(String id, JSONObject item){
            this.id=id;
            caption=item.optString("name")+" · "+item.optString("ext").toUpperCase(Locale.ROOT);
            search=(caption+" "+item.optString("tags")).toLowerCase(Locale.ROOT);
        }
    }
    static List<Row> eligible(OfflineStore off, OfflineStore.Snapshot snap, Set<String> hidden)throws Exception{
        List<Row> rows=new ArrayList<>();
        for(Map.Entry<String,JSONObject> item:LocalTrashStore.rows(LocalLibrary.document(off)).entrySet()){
            String id=item.getKey();
            OfflineStore.Ref ref=snap.ref(id,"media");
            if(ref==null||snap.restored.contains(id)||hidden.contains(id))continue;
            switch(ref.type){
                case "image/jpeg":case "image/png":case "image/gif":
                case "video/mp4":case "video/webm":case "video/quicktime":
                    rows.add(new Row(id,item.getValue()));
            }
        }
        return rows;
    }
    private final AlertDialog dialog;
    void close(){dialog.dismiss();}
    VisionPicker(MainActivity a, List<Row> rows, List<String> prior, java.util.function.Consumer<List<String>> accept){
        Set<String> chosen=new LinkedHashSet<>(prior);
        LinearLayout body=new LinearLayout(a);body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(a.dp(18),0,a.dp(18),0);
        TextView status=new TextView(a);status.setTextSize(15);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setText("Choose up to 4 • Preview on this phone only");
        body.addView(status);
        EditText query=new EditText(a);query.setHint("Find by title or tag");query.setSingleLine();
        query.setMinHeight(a.dp(48));query.setSaveEnabled(false);body.addView(query);
        ListView list=new ListView(a);
        List<Row> visible=new ArrayList<>();
        ArrayAdapter<Row> adapter=new ArrayAdapter<Row>(a,android.R.layout.simple_list_item_multiple_choice,visible){
            public View getView(int i,View view,ViewGroup parent){
                CheckedTextView check=(CheckedTextView)super.getView(i,view,parent);
                Row row=getItem(i);check.setText(row.caption);check.setChecked(chosen.contains(row.id));
                check.setMinHeight(a.dp(52));return check;
            }
        };
        list.setAdapter(adapter);
        body.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        dialog=new AlertDialog.Builder(a).setTitle("Auto Tagger · Select media").setView(body)
                .setPositiveButton("Preview",null).setNegativeButton("Cancel",null).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        Button preview=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        Runnable update=()->{
            adapter.notifyDataSetChanged();
            preview.setEnabled(!chosen.isEmpty());preview.setText("Preview ("+chosen.size()+"/4)");
            status.setText(rows.isEmpty()?"No supported items. Choose a local JPEG, PNG, GIF or video.":
                    visible.isEmpty()?"No matches · Clear your search":chosen.size()==4?"4 selected · Deselect to change":"Choose up to 4 · Local preview only");
        };
        list.setOnItemClickListener((p,v,i,id)->{
            String key=visible.get(i).id;
            if(!chosen.remove(key)&&chosen.size()<4)chosen.add(key);
            update.run();
        });
        query.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int st,int count,int after){}
            public void onTextChanged(CharSequence s,int st,int before,int count){}
            public void afterTextChanged(Editable text){
                String q=text.toString().trim().toLowerCase(Locale.ROOT);
                visible.clear();for(Row r:rows)if(r.search.contains(q))visible.add(r);
                update.run();
            }
        });
        visible.addAll(rows);update.run();
        preview.setOnClickListener(v->{if(!chosen.isEmpty()){close();accept.accept(new ArrayList<>(chosen));}});
    }
}
