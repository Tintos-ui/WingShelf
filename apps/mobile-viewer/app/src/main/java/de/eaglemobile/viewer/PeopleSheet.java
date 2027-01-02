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
    private String pair,itemName;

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
            if(!scope.isEmpty()){
                org.json.JSONArray rows=store.document().getJSONArray("items");
                for(int i=0;i<rows.length();i++){
                    org.json.JSONObject row=rows.getJSONObject(i);
                    String id=row.getString("id");
                    if(scope.contains(id)){
                        if(pair!=null)itemName=row.optString("name",id);
                        else batch.put(keys.get(id),row.optString("name",id));
                    }
                }
                if(batch.size()+(itemName==null?0:1)!=scope.size())throw new java.io.IOException();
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
                store.withDeviceLabels(snapshot,work);
            }catch(IllegalArgumentException bad){error=db==null?"Invalid label data. No changes made.":bad.getMessage();}
            catch(Exception failed){error="Labels unavailable or changed. Close and reopen this library. No changes saved.";}
            String message=error;
            owner.runOnUiThread(()->{
                if(!live()){close();return;}
                busy=false;dialog.setCancelable(true);dialog.getButton(-2).setEnabled(true);
                if(message==null){query="";offset=0;home();}
                else {status.setText(message);scroll.post(()->scroll.scrollTo(0,0));}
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
        String title=first==null?"Choose the first label":"First: "+first.name+" · Choose a different label";
        picker(title,term,start,g->first==null||!first.id.equals(g.id),g->{
            if(first==null)choose(g,"",0);else compare(first,g);
        },null);
    }
    private void picker(String title,String term,int start,Predicate<People.Group> include,
                        Consumer<People.Group> select,Runnable create){
        reset();
        text(title);
        button(panel,"Cancel",this::home);
        if(create!=null)button(panel,"Split into a new label…",create);
        EditText search=field("Find a name or alias",term,64);
        LinearLayout list=column();panel.addView(list);
        IntConsumer populate=page->{
            list.removeAllViews();
            String value=search.getText().toString();
            List<People.Group> found=db.find(value);
            found.removeIf(include.negate());
            if(found.isEmpty()){
                TextView empty=new TextView(owner);empty.setText("No other matching names.");list.addView(empty);
            }
            for(int i=page;i<Math.min(found.size(),page+12);i++){
                People.Group g=found.get(i);
                button(list,"Choose "+g.name,()->select.accept(g));
            }
            if(page>0)button(list,"Previous labels",()->picker(title,value,page-12,include,select,create));
            if(page+12<found.size())button(list,"More labels",()->picker(title,value,page+12,include,select,create));
        };
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable value){populate.accept(0);}
        });
        populate.accept(start);
    }
    private void mergeLabels(){
        picker("Merge labels · Choose the name to keep",query,0,g->true,keep->
            picker("Keep "+keep.name+" · Choose the label to merge into it","",0,
                g->!keep.id.equals(g.id),from->reviewMerge(keep,from),null),null);
    }
    private void reviewMerge(People.Group keep,People.Group from){
        reset();
        status=text(libraryName+" · Merge "+from.name+" into "+keep.name+"?");
        button(panel,"Cancel",this::home);
        final People.Merge plan;
        try{plan=db.previewMerge(keep.id,from.id);}
        catch(IllegalArgumentException e){text(e.getMessage());return;}
        int visible=0;
        for(String k:keys.values())if(plan.result.links.contains(k))visible++;
        text("Keep "+keep.name+" · Aliases: "+plan.result.names());
        int total=plan.result.links.size();
        text(total+" distinct links ("+(keep.links.size()+from.links.size()-total)+" overlaps). Includes "+
                (total-visible)+" links outside the current catalog, such as Trash or older revisions.");
        text("Saved combinations: "+plan.redirected+" redirected, "+plan.removed+
                " removed (duplicates or both sides now identical).");
        text("All links move to the kept name. The other label becomes an alias. Files and tags stay unchanged. Undo before closing.");
        for(People.Rule r:db.rules())if(r.a.equals(from.id)||r.b.equals(from.id))
            text("Affected combination · "+r.label(db));
        button(panel,"Confirm merge",()->run(()->{
            db.merge(plan);
            notice="Merged into "+keep.name;
        }));
    }
    private Map<String,String> selection(){
        return pair==null?batch:Collections.singletonMap(pair,itemName);
    }
    private void moveLinks(){
        Map<String,String> selected=selection();
        picker("Choose a label to remove from selected items","",0,
            g->!Collections.disjoint(g.links,selected.keySet()),from->{
                Map<String,String> affected=new LinkedHashMap<>(selected);
                affected.keySet().retainAll(from.links);
                picker("Move "+affected.size()+" of "+selected.size()+" from "+from.name+" to…","",0,
                    g->!g.id.equals(from.id),to->reviewMove(from,to,affected),
                    ()->reviewMove(from,null,affected));
            },null);
    }
    private void reviewMove(People.Group from,People.Group to,Map<String,String> affected){
        reset();
        status=text(libraryName+" · Move "+affected.size()+" of "+selection().size()+" from "+from.name+
                (to==null?" to a new label":" to "+to.name)+"?");
        EditText name=to==null?field("New label name","",64):null;
        EditText aliases=to==null?field("New aliases, separated by commas","",526):null;
        text("Only the items below lose "+from.name+". Other labels, saved rules, tags and files stay intact. Empty labels are kept. Undo before closing.");
        button(panel,"Cancel",this::home);
        for(Map.Entry<String,String> item:affected.entrySet()){
            boolean linked=to!=null&&to.links.contains(item.getKey());
            text(item.getValue()+(linked?" · already linked to "+to.name:""));
        }
        button(panel,to==null?"Create label and move":"Confirm move",()->{
            String n=name==null?null:name.getText().toString(),a=aliases==null?null:aliases.getText().toString();
            run(()->{
                db.move(from.id,to==null?null:to.id,n,a,affected.keySet());
                chosen.clear();
                notice="Moved "+affected.size()+" from "+from.name;
            });
        });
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
        reset();status=text("Live combinations · Gallery filters apply. Rules stay on this device unless included in a local backup.");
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
        if(!snapshot.localLibrary)text("Offline copies only. Labels stay on this device, outside Eagle and backups. Removing downloads can leave labels here.");
        if(!notice.isEmpty()){text(notice);notice="";}
        if(bulk){
            status.setText(libraryName+" · "+batch.size()+" selected");
            text(db.find("").isEmpty()?"Create a label on one item first.":"Choose up to 8 labels. Existing links stay in place.");
        }else if(pair==null){
            text("Open an item and choose People & Characters to link names. Separate from tags."+(snapshot.localLibrary?" Choose Include labels during backup to keep names.":""));
            if(db.find("").size()>1)button(panel,"Combine labels",()->choose(null,query,0));
            if(!db.rules().isEmpty())button(panel,"Saved combinations ("+db.rules().size()+")",this::savedRules);
            button(panel,"Unassigned ("+(keys.size()-count)+")",()->gallery(assigned,true));
            if(db.find("").size()>1)button(panel,"Merge labels…",this::mergeLabels);
        }else{
            text(itemName+(assigned.contains(pair)?"":" · Unassigned"));
            button(panel,"New label",()->edit(null));
        }
        if(db.canUndo())button(panel,"Undo last change",()->run(()->{
            db.undo();
            if(bulk){notice="Assignment undone";chosen.clear();}
        }));
        if((bulk||pair!=null)&&!Collections.disjoint(assigned,selection().keySet()))
            button(panel,"Move or split links…",this::moveLinks);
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
