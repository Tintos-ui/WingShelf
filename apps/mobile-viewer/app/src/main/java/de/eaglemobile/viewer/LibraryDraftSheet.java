package de.eaglemobile.viewer;

import android.app.AlertDialog;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;

/** No provider, HTTP bridge, background indexer or persistence. */
final class LibraryDraftSheet {
    final MainActivity owner;
    final AlertDialog dialog;
    final ScrollView scroll;
    final LinearLayout panel;
    final BooleanSupplier current;
    LibraryDraft session;
    List<LibraryDraft.Source> rows=Collections.emptyList();
    Future<?> work;
    int generation;
    String query="",question="";
    boolean home;
    LibraryDraft.Filter filter=LibraryDraft.Filter.ALL;
    private String cacheStatus="No caption index.";

    LibraryDraftSheet(MainActivity a,OfflineStore store,LocalTrashStore trash,BooleanSupplier scope){
        owner=a;current=scope;
        scroll=new ScrollView(a);
        panel=new LinearLayout(a);panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(a.dp(18),0,a.dp(18),a.dp(12));scroll.addView(panel);
        dialog=new AlertDialog.Builder(a).setTitle("Library chat · Local draft").setView(scroll)
            .setNegativeButton("Discard",null).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.setOnDismissListener(x->clear());
        dialog.setOnKeyListener((x,key,event)->{
            if(key!=KeyEvent.KEYCODE_BACK||home||session==null||work!=null)return false;
            if(event.getAction()==KeyEvent.ACTION_UP)list();
            return true;
        });
        // Install a real editor before AlertController inspects the body for IME support.
        EditText search=field("Search titles or tags","",100);search.setEnabled(false);
        label("Reading local metadata…");
        dialog.show();
        execute(()->{
            LibraryDraft model=new LibraryDraft(store,trash);
            String state;
            try{
                DeviceVectorStore.checkExisting(a,model);
                state=model.stored.isEmpty()?"No caption index.":model.stored.size()+" current items with cached vectors across model versions.";
            }catch(Exception unavailable){
                model.current();
                state="Local caption cache unavailable.";
            }
            String status=state;
            List<LibraryDraft.Source> first=model.search("",8);
            return ()->{session=model;cacheStatus=status;rows=first;list();};
        });
    }
    private void clear(){
        generation++;if(work!=null)work.cancel(true);
        work=null;rows=Collections.emptyList();session=null;query="";question="";panel.removeAllViews();
    }
    void close(){clear();dialog.dismiss();}
    private boolean live(){return dialog.isShowing()&&current.getAsBoolean();}
    private interface Job {Runnable doIt()throws Exception;}
    private void execute(Job task){
        int ticket=++generation;
        work=owner.deviceExecutor().submit(()->{
            try{
                Runnable done=task.doIt();
                owner.runOnUiThread(()->{
                    if(ticket!=generation)return;
                    work=null;if(!live()){close();return;}done.run();
                });
            }catch(Exception bad){
                owner.runOnUiThread(()->{
                    if(ticket!=generation)return;
                    clear();
                    if(!live()){close();return;}
                    label("Library changed or unavailable. Close and reopen to refresh.");
                });
            }
        });
    }
    private void page(boolean first){
        generation++;home=first;
        owner.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(panel.getWindowToken(),0);
        panel.removeAllViews();scroll.scrollTo(0,0);
    }
    private void label(String value){
        TextView t=new TextView(owner);t.setTextSize(16);t.setText(value);
        t.setPadding(0,owner.dp(8),0,owner.dp(8));panel.addView(t);
    }
    private void button(String name,Runnable action){
        int ticket=generation;
        Button b=new Button(owner);b.setText(name);b.setAllCaps(false);b.setMinHeight(owner.dp(48));
        b.setOnClickListener(v->{if(!live()){close();return;}if(ticket==generation&&work==null)action.run();});panel.addView(b);
    }
    private EditText field(String hint,String value,int limit){
        EditText f=new EditText(owner);f.setHint(hint);f.setContentDescription(hint);f.setSaveEnabled(false);f.setSingleLine(true);
        f.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        f.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING|EditorInfo.IME_ACTION_SEARCH);
        f.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        f.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});
        f.setText(value);f.setSelection(value.length());f.setMinHeight(owner.dp(48));panel.addView(f);return f;
    }
    private void list(){
        page(true);
        label("Metadata only · "+session.available+" local items. "+session.described+" with descriptions. Semantic queries and chat are disconnected.");
        if(!session.quotes().isEmpty())button("Review sources ("+session.quotes().size()+"/4)",this::review);
        EditText input=field("Title, tag, description or ID",query,100);
        Runnable search=()->{
            if(work!=null||!live())return;
            query=input.getText().toString().trim();
            LibraryDraft draft=session;String term=query;LibraryDraft.Filter mode=filter;
            page(true);label("Searching on this phone…");
            execute(()->{
                List<LibraryDraft.Source> hits=draft.search(term,8,mode);
                return ()->{rows=hits;list();};
            });
        };
        input.setOnEditorActionListener((v,id,e)->{if(id!=EditorInfo.IME_ACTION_SEARCH)return false;search.run();return true;});
        button("Search metadata",search);
        if(filter!=LibraryDraft.Filter.DESCRIBED&&session.described>0)
            button("With description ("+session.described+")",()->{filter=LibraryDraft.Filter.DESCRIBED;search.run();});
        if(filter!=LibraryDraft.Filter.MISSING&&session.available>session.described)
            button("Missing description ("+(session.available-session.described)+")",()->{filter=LibraryDraft.Filter.MISSING;search.run();});
        if(filter!=LibraryDraft.Filter.STORED&&!session.stored.isEmpty())
            button("Cached descriptions ("+session.stored.size()+")",()->{filter=LibraryDraft.Filter.STORED;search.run();});
        switch(filter){
            case DESCRIBED:label("Filter · With description");break;
            case MISSING:label("Filter · Missing description");break;
            case STORED:label("Filter · Cached descriptions, any model version");break;
            default:break;
        }
        if(!query.isEmpty()||filter!=LibraryDraft.Filter.ALL)
            button("Reset search",()->{filter=LibraryDraft.Filter.ALL;input.setText("");search.run();});
        if(rows.isEmpty())label("No matching metadata. Try a title or tag.");
        else label("Showing "+rows.size()+" of "+session.matches+" · Search uses the displayed excerpts and IDs.");
        for(LibraryDraft.Source item:rows){
            boolean chosen=session.contains(item);
            label(item.type+" · "+item.name+"\n"+String.join(" · ",item.tags)+"\n"+item.description);
            if(chosen)button("Selected · Review sources",this::review);
            else if(session.quotes().size()<4)button("Choose fields · "+item.name,()->select(item));
        }
        button("Model roles and availability",this::roles);
    }
    private void roles(){
        page(false);label("No verified provider for this library. Model selection is unavailable.");
        for(ModelRoute.Role role:ModelRoute.Role.values()){
            switch(role){
                case VISION:label("Vision · Preview selected frames locally. Analysis requires a verified vision model.");break;
                case TEXT_EMBEDDING:label("Text embedding · "+cacheStatus+" No verified embedding model. Search uses literal text.");break;
                case CHAT:label("Chat · Review a question and its sources on this phone. Sending is disabled.");break;
                case WRITING:label("Writing · No model assigned. No fallback to another role.");break;
            }
        }
        button("Back to sources",this::list);
    }
    private CheckBox choice(String name,String value){
        CheckBox b=new CheckBox(owner);b.setSaveEnabled(false);b.setText(name+" · "+value);
        b.setMinHeight(owner.dp(48));b.setEnabled(!value.isEmpty());panel.addView(b);return b;
    }
    private void select(LibraryDraft.Source item){
        page(false);label("Choose only the metadata you want to quote. Files and source URLs are never added automatically.");
        CheckBox name=choice("Title",item.name),desc=choice("Description",item.description),tags=choice("Tags",String.join(", ",item.tags));
        button("Add selected fields",()->{
            try{session.include(item,name.isChecked(),desc.isChecked(),tags.isChecked());list();}
            catch(Exception e){Toast.makeText(owner,"Choose at least one field.",Toast.LENGTH_SHORT).show();}
        });
        button("Back to sources",this::list);
    }
    private void review(){
        page(false);
        EditText ask=field("Question for this draft",question,800);
        ask.setSingleLine(false);ask.setMinLines(2);ask.setMaxLines(5);
        ask.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING|EditorInfo.IME_ACTION_DONE);
        ask.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){question=s.toString();}
            public void afterTextChanged(Editable e){}
        });
        button("Preview local draft",()->{
            if(question.trim().isEmpty()){ask.setError("Enter a question.");return;}
            LibraryDraft draft=session;String text=question;
            page(false);label("Checking sources…");
            execute(()->{
                try{
                    String preview=draft.preview(text);
                    return ()->{page(false);label("Draft only · Nothing sent. Closing discards this question and its references.");
                        label(preview);button("Edit draft",this::review);};
                }catch(IllegalArgumentException e){return ()->{review();label("Shorten your question or remove a source.");};}
            });
        });
        int count=0;
        for(LibraryDraft.Quote q:session.quotes()){
            int index=count++;
            label("S"+count+"\n"+q.text);
            button("Remove S"+count,()->{session.remove(index);if(session.quotes().isEmpty())list();else review();});
        }
        button("Back to sources",this::list);
    }
}
