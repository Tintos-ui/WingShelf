package de.eaglemobile.viewer;

import android.app.AlertDialog;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.function.*;

/** One dialog, one immutable local catalog, no remote provider or metadata bridge. */
final class PeopleSheet {
    private final MainActivity owner;
    private final OfflineStore store;
    private final OfflineStore.Snapshot snapshot;
    private final Executor io;
    private final BooleanSupplier active;
    private final Consumer<List<String>> show;
    private final AlertDialog dialog;
    private final LinearLayout panel;
    private final ScrollView scroll;
    private final String libraryName;
    private final Map<String,String> batch=new LinkedHashMap<>();
    private final Set<String> chosen=new LinkedHashSet<>();
    private String notice="";
    private final Map<String,String> keys=new LinkedHashMap<>();
    private People db;
    private String query="";
    private int offset;
    private boolean busy;
    private TextView status;
    private String pair;

    PeopleSheet(MainActivity owner,OfflineStore store,OfflineStore.Snapshot expected,Set<String> hidden,Set<String> scope,String libraryName,Executor io,
                BooleanSupplier active,Consumer<List<String>> show){
        this.owner=owner;this.store=store;this.snapshot=expected;this.libraryName=libraryName;
        this.io=io;this.active=active;this.show=show;
        panel=column();scroll=new ScrollView(owner);scroll.addView(panel);
        int pad=Math.round(18*owner.getResources().getDisplayMetrics().density);
        panel.setPadding(pad,pad/2,pad,pad);
        dialog=new AlertDialog.Builder(owner).setTitle("People & Characters").setView(scroll)
            .setNegativeButton("Done",null).show();
        // The initial loading panel has no text editor, so Android otherwise blocks the IME.
        dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        status=text("Opening local labels…");
        run(()->{
            for(String id:snapshot.index.keySet()){
                OfflineStore.Ref ref=snapshot.ref(id,"media");
                if(ref!=null&&!hidden.contains(id))keys.put(id,id+":"+ref.revision);
            }
            if(!keys.keySet().containsAll(scope))throw new java.io.IOException();
            if(scope.size()==1)pair=keys.get(scope.iterator().next());
            if(scope.size()>1){
                org.json.JSONArray rows=store.document().getJSONArray("items");
                for(int i=0;i<rows.length();i++){
                    org.json.JSONObject row=rows.getJSONObject(i);
                    String id=row.getString("id");
                    if(scope.contains(id))batch.put(keys.get(id),row.optString("name",id));
                }
                if(batch.size()!=scope.size())throw new java.io.IOException();
            }
            db=new People(new File(store.root,"people/labels.json"),store.deviceId);
        });
    }
    void close(){dialog.dismiss();}
    private boolean live(){return dialog.isShowing()&&active.getAsBoolean()&&store.current==snapshot;}
    private LinearLayout column(){LinearLayout l=new LinearLayout(owner);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private TextView text(String label){
        TextView v=new TextView(owner);v.setText(label);v.setTextSize(16);
        v.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);panel.addView(v);return v;
    }
    private Button button(LinearLayout at,String label,Runnable action){
        Button b=new Button(owner);b.setAllCaps(false);b.setText(label);
        b.setOnClickListener(v->{if(!live()){close();return;}if(!busy)action.run();});
        at.addView(b);return b;
    }
    private EditText field(String hint,String value,int max){
        EditText t=new EditText(owner);t.setHint(hint);t.setContentDescription(hint);t.setSingleLine();
        t.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        t.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        t.setText(value);panel.addView(t);return t;
    }
    private void run(OfflineStore.LabelAction work){
        busy=true;
        dialog.setCancelable(false);dialog.getButton(-2).setEnabled(false);
        io.execute(()->{
            String error=null;
            try{
                store.withLocalLabels(snapshot,work);
            }catch(IllegalArgumentException bad){error=db==null?"Invalid label data. No changes made.":bad.getMessage();}
            catch(Exception failed){error="Labels unavailable or changed. Close and reopen this library. No changes saved.";}
            String message=error;
            owner.runOnUiThread(()->{
                if(!live()){close();return;}
                busy=false;dialog.setCancelable(true);dialog.getButton(-2).setEnabled(true);
                if(message==null){query="";offset=0;home();}
                else status.setText(message);
            });
        });
    }
    private void reset(){panel.removeAllViews();scroll.scrollTo(0,0);}
    private void edit(People.Group g){
        reset();
        text(g==null?"Link this item to a new label":"Edit this label across this library");
        EditText name=field("Name",g==null?"":g.name,64);
        EditText aliases=field("Aliases, separated by commas",g==null?"":g.names(),526);
        status=text("");
        button(panel,g==null?"Create and link":"Save label",()->{
            String n=name.getText().toString(),a=aliases.getText().toString();
            run(()->{if(g==null)db.create(n,a,pair);else db.rename(g.id,n,a);});
        });
        button(panel,"Cancel",this::home);
        if(g!=null)button(panel,"Remove label…",()->confirm(g));
    }
    private void confirm(People.Group group){
        reset();
        status=text(group==null?"Remove all names, aliases and links from this library?":"Remove "+group.name+" and all its links?");
        text("This also removes saved combinations using these labels. Media and tags stay unchanged.");
        button(panel,"Cancel",this::home);
        button(panel,"Confirm removal",()->run(()->{if(group==null)db.clear();else db.remove(group.id);}));
    }
    private void gallery(Collection<String> links,boolean inverse){
        List<String> ids=new ArrayList<>();
        for(Map.Entry<String,String> row:keys.entrySet())if(links.contains(row.getValue())!=inverse)ids.add(row.getKey());
        if(ids.isEmpty()){status.setText("No matching items in this library.");return;}
        if(ids.size()>1000){
            reset();status=text("Open a range of "+ids.size()+" matching items");
            for(int i=0;i<ids.size();i+=1000){
                int start=i,end=Math.min(i+1000,ids.size());
                button(panel,(start+1)+" – "+end,()->{close();show.accept(ids.subList(start,end));});
            }
            button(panel,"Cancel",this::home);return;
        }
        close();show.accept(ids);
    }
    private void choose(People.Group first,String term,int start){
        reset();
        text(first==null?"Choose the first label":"First: "+first.name+" · Choose a different label");
        button(panel,"Cancel",this::home);
        EditText search=field("Find a name or alias",term,64);
        LinearLayout list=column();panel.addView(list);
        java.util.function.IntConsumer populate=page->{
            list.removeAllViews();
            String value=search.getText().toString();
            List<People.Group> found=db.find(value);
            if(first!=null)found.removeIf(g->g.id.equals(first.id));
            if(found.isEmpty()){
                TextView empty=new TextView(owner);empty.setText("No other matching names.");list.addView(empty);
            }
            for(int i=page;i<Math.min(found.size(),page+12);i++){
                People.Group g=found.get(i);
                button(list,"Choose "+g.name,()->{if(first==null)choose(g,"",0);else compare(first,g);});
            }
            if(page>0)button(list,"Previous labels",()->choose(first,value,page-12));
            if(page+12<found.size())button(list,"More labels",()->choose(first,value,page+12));
        };
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable value){populate.accept(0);}
        });
        populate.accept(start);
    }
    private void compare(People.Group first,People.Group second){
        reset();
        text("First: "+first.name+"\nSecond: "+second.name);
        status=text("Current library only · original files and labels stay unchanged.");
        String[] names={"Both","Either or both","First without second"};
        for(People.Match mode:People.Match.values()){
            Set<String> result=db.combine(first.id,second.id,mode);
            int count=0;
            for(String ref:keys.values())if(result.contains(ref))count++;
            button(panel,names[mode.ordinal()]+" ("+count+")",()->gallery(result,false));
        }
        button(panel,"Save combination…",()->{
            reset();status=text("Save a live rule for "+first.name+" and "+second.name+" on this device. Gallery filters apply when opened.");
            for(People.Match mode:People.Match.values())
                button(panel,"Save "+names[mode.ordinal()],()->run(()->db.bookmark(first.id,second.id,mode)));
            button(panel,"Cancel",()->compare(first,second));
        });
        button(panel,"Change second label",()->choose(first,"",0));
        button(panel,"Cancel",this::home);
    }
    private void savedRules(){
        reset();status=text("Live combinations · Current gallery filters apply. Rules stay on this device and are outside backups.");
        for(People.Rule rule:db.rules()){
            button(panel,rule.label(db),()->{
                reset();status=text(rule.label(db));
                button(panel,"Show matches",()->gallery(db.combine(rule.a,rule.b,rule.match),false));
                button(panel,"Remove saved combination",()->run(()->db.forget(rule)));
                button(panel,"Cancel",this::savedRules);
            });
        }
        button(panel,"Cancel",this::home);
    }
    private void reviewBatch(){
        reset();
        List<People.Group> labels=db.find("");
        labels.removeIf(g->!chosen.contains(g.id));
        int added=0,changed=0;
        StringBuilder details=new StringBuilder();
        for(Map.Entry<String,String> item:batch.entrySet()){
            List<String> missing=new ArrayList<>();
            for(People.Group g:labels)if(!g.links.contains(item.getKey()))missing.add(g.name);
            if(!missing.isEmpty())changed++;
            added+=missing.size();
            details.append(item.getValue()).append(" · ").append(missing.isEmpty()?"Already linked":"+ "+String.join(", ",missing)).append("\n");
        }
        status=text(libraryName+" · "+batch.size()+" selected");
        text(added+(added==1?" new link":" new links")+" · "+changed+(changed==1?" item changes":" items change"));
        List<String> names=new ArrayList<>();
        for(People.Group g:labels)names.add(g.name);
        text("Labels: "+String.join(", ",names));
        text("Keeps existing labels, tags and files. Only on this device.");
        if(added>0)button(panel,"Add links",()->run(()->{
            int count=db.assign(chosen,batch.keySet());
            notice="Added "+count+(count==1?" link":" links");
            chosen.clear();
        }));
        button(panel,"Back to labels",this::home);
        text(details.toString());
    }
    private void home(){
        reset();
        Set<String> assigned=db.assigned();
        int count=0;
        for(String k:keys.values())if(assigned.contains(k))count++;
        status=text(count+" of "+keys.size()+" items linked · This library on this device only");
        boolean bulk=!batch.isEmpty();
        if(bulk){
            status.setText(libraryName+" · "+batch.size()+" selected");
            if(!notice.isEmpty())text(notice);
            text(db.find("").isEmpty()?"Create a label on one item first.":"Choose up to 8 labels. Existing links stay in place.");
        }else if(pair==null){
            text("Open an item and choose People & Characters to link names. Separate from tags. Choose Include labels during backup to keep names.");
            if(db.find("").size()>1)button(panel,"Combine labels",()->choose(null,query,0));
            if(!db.rules().isEmpty())button(panel,"Saved combinations ("+db.rules().size()+")",this::savedRules);
            button(panel,"Unassigned ("+(keys.size()-count)+")",()->gallery(assigned,true));
        }else button(panel,"New label",()->edit(null));
        if(db.canUndo())button(panel,"Undo last change",()->run(()->{
            db.undo();
            if(bulk){notice="Assignment undone";chosen.clear();}
        }));
        Button review=bulk?button(panel,"Review links",this::reviewBatch):null;
        if(bulk)review.setEnabled(!chosen.isEmpty());
        EditText search=field("Find a name or alias",query,64);
        LinearLayout list=column();panel.addView(list);
        Runnable refresh=()->{
            list.removeAllViews();
            List<People.Group> groups=db.find(query);
            if(pair!=null)groups.sort(Comparator.comparing(g->!g.links.contains(pair)));
            if(groups.isEmpty()){
                TextView empty=new TextView(owner);empty.setText(query.isEmpty()?"No labels yet.":"No matching names.");list.addView(empty);
            }
            for(int i=offset;i<Math.min(groups.size(),offset+12);i++){
                People.Group g=groups.get(i);
                String label=g.name+(g.aliases.isEmpty()?"":" · "+g.names());
                if(bulk){
                    CheckBox box=new CheckBox(owner);
                    box.setText(label);
                    box.setMinHeight(Math.round(48*owner.getResources().getDisplayMetrics().density));
                    box.setChecked(chosen.contains(g.id));
                    box.setOnClickListener(v->{
                        if(!live()||busy){box.setChecked(chosen.contains(g.id));return;}
                        if(!box.isChecked())chosen.remove(g.id);
                        else if(chosen.size()<8)chosen.add(g.id);
                        else {box.setChecked(false);Toast.makeText(owner,"Choose up to 8 labels.",Toast.LENGTH_SHORT).show();}
                        review.setEnabled(!chosen.isEmpty());
                    });
                    list.addView(box);
                    continue;
                }
                if(pair==null)button(list,"View "+label,()->gallery(g.links,false));
                else button(list,(g.links.contains(pair)?"Unlink ":"Link ")+label,()->run(()->db.toggle(g.id,pair)));
                button(list,"Edit "+g.name,()->edit(g));
            }
            if(offset>0)button(list,"Previous labels",()->{offset-=12;home();});
            if(offset+12<groups.size())button(list,"More labels",()->{offset+=12;home();});
        };
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable value){if(!busy){query=value.toString();offset=0;refresh.run();}}
        });
        refresh.run();
        if(!bulk&&pair==null&&!db.find("").isEmpty())button(panel,"Clear labels…",()->confirm(null));
    }
}
