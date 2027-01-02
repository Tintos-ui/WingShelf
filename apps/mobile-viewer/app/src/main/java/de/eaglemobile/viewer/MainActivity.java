package de.eaglemobile.viewer;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Camera;
import android.net.Uri;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import org.json.*;
import java.io.File;
import java.io.IOException;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class MainActivity extends Activity {
    static final int BG=0xff111318, PANEL=0xff20242d, TEXT=0xffe6e9f1, MUTED=0xffa4acbd, BLUE=0xff91b4ff;
    private static final int CAMERA_REQUEST=51;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService network=Executors.newSingleThreadExecutor(), decoder=Executors.newSingleThreadExecutor(), syncExecutor=Executors.newSingleThreadExecutor();
    private final AtomicBoolean decoding=new AtomicBoolean();
    private final VideoFrames videoFrames=new VideoFrames();
    NativeVideo videoPlayer;
    private final ExecutorService managementExecutor=Executors.newSingleThreadExecutor();
    private volatile int managementEpoch=0;
    private final Runnable inlineSync=()->runMetadataSync(false);
    private void publishOrientation(Configuration c){
        if(web!=null&&"viewer".equals(screen))web.evaluateJavascript("window.eagleMobileDeviceOrientation&&window.eagleMobileDeviceOrientation('"+(c.orientation==Configuration.ORIENTATION_LANDSCAPE?"landscape":"portrait")+"')",null);
    }
    private Connection.Store store;
    private volatile Connection connection;
    private VisionSheet vision;
    private LocalAiDialog localAI;
    private PeopleSheet people;
    private void closePeople(){if(people!=null){people.close();people=null;}}
    private DeviceAiStatus deviceAI;
    private android.app.Dialog scratchLab;
    private VisionPicker visionPicker;
    private LibraryDraftSheet draft;
    void draftSources(){
        OfflineStore off=offlineStore;
        Connection bound=connection;
        if(off==null||off.current==null||!previewingHome(bound)||!visionCurrent(off,off.current,Collections.emptyList()))return;
        OfflineStore.Snapshot snap=off.current;
        LocalTrashStore trash=localTrash;
        closeLocalAI();
        draft=new LibraryDraftSheet(this,off,trash,()->foreground&&previewingHome(bound)
            &&off==offlineStore&&off.current==snap&&localTrash==trash);
    }
    private void closeLocalAI(){if(draft!=null){draft.close();draft=null;}if(visionPicker!=null){visionPicker.close();visionPicker=null;}if(vision!=null){vision.close();vision=null;}if(scratchLab!=null){scratchLab.dismiss();scratchLab=null;}if(deviceAI!=null){deviceAI.close();deviceAI=null;}if(localAI!=null){localAI.close();localAI=null;}}
    private FrameLayout root, webSlot;
    private LinearLayout viewer, nativeBar;
    private boolean nativeFocus=false;
    private UpdateClient update;
    private boolean updateBusy=false;
    private final ExecutorService updateExecutor=Executors.newSingleThreadExecutor();
    private static final long UPDATE_INTERVAL=6*60*60*1000L;
    private String updateMessage="",notifiedVersion="";
    private String updatesReturn="pair",syncReturn="connection";

    private volatile WebView web;
    private TextView statusLabel,viewerName;
    private EditText pairInput, nameInput;
    private View customView;
    private WebChromeClient.CustomViewCallback customCallback;
    private Camera camera;
    private SurfaceView scanSurface;
    private volatile String screen="";private String message="";
    private volatile boolean online=false;
    private volatile LocalLibraryOrganization.Removal folderUndo;
    private volatile BulkMetadata.Undo batchUndo;
    private boolean foreground=false, checking=false, pairing=false, loaded=false, retryPage=false;
    private volatile boolean destroyed=false;
    private volatile int generation=0;
    private int scanGeneration=0;
    private volatile OfflineStore offlineStore;
    private volatile LocalTrashStore localTrash;
    private volatile EditJournal editJournal;
    private volatile boolean editingAllowed=false,metadataSupported=false,metadataBusy=false,metadataWriting=false,tagCatalogSupported=false,tagOrganizationSupported=false;
    private long lastMetadataSuccess=0;
    private SyncClient.Cancel metadataCancel;
    private volatile OfflineStore.Snapshot displayedSnapshot;
    private volatile boolean catalogLoading=false;
    private volatile boolean authInvalid=false;
    private boolean offlineView=false, offlineReady=false, catalogFailed=false, autoAttempted=false, syncAll=false, autoSync=false;
    private volatile boolean syncing=false;
    private boolean backPending=false;
    private String previousNativeState="";
    private long lastAutoLaunch=0;
    private final Set<String> selectedFolders=new LinkedHashSet<>(),selectedItems=new LinkedHashSet<>(),excludedFolders=new LinkedHashSet<>(),excludedItems=new LinkedHashSet<>();
    private JSONObject folderCatalog;
    private SyncClient.Cancel syncCancel,catalogCancel;
    private String syncMessage="";
    private TextView syncProgressText;
    private ProgressBar syncProgressBar;
    private int progressDone,progressTotal,progressSkipped;
    private long progressTransferred,progressReused;

    private final Runnable heartbeat=new Runnable(){public void run(){if(foreground&&!destroyed){check(false);checkUpdate(false);ui.postDelayed(this,12000);}}};

    private final class SyncBadge extends FrameLayout {
        final ImageButton action;
        final TextView badge;
        private android.animation.ObjectAnimator rotation;
        private boolean checked, held;
        SyncBadge() {
            super(MainActivity.this);
            action=toolbarButton(R.drawable.ic_sync,"Sync now");
            action.setOnClickListener(v->syncNow());
            action.setOnLongClickListener(v->{held=true;openSync();return true;});
            // A busy UI thread can receive UP before Android runs its delayed
            // long-click callback. A hold must never submit a transfer.
            action.setOnTouchListener((v,event)->{
                if(event.getActionMasked()==MotionEvent.ACTION_DOWN)held=false;
                if(event.getActionMasked()!=MotionEvent.ACTION_UP)return false;
                if(!held&&!SyncPolicy.held(event.getDownTime(),event.getEventTime(),ViewConfiguration.getLongPressTimeout()))return false;
                boolean inside=v.isPressed()&&event.getX()>=0&&event.getY()>=0
                        &&event.getX()<v.getWidth()&&event.getY()<v.getHeight();
                v.cancelLongPress();v.setPressed(false);
                if(!held&&inside)v.performLongClick();
                return true;
            });
            addView(action,new FrameLayout.LayoutParams(dp(48),dp(48)));
            badge=label("",10,BG);badge.setGravity(Gravity.CENTER);
            badge.setMinWidth(dp(16));badge.setPadding(dp(3),0,dp(3),0);
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,dp(16),Gravity.TOP|Gravity.END);
            lp.topMargin=dp(3);addView(badge,lp);
        }
        void render() {
            boolean busy=metadataBusy||syncing;
            int n=pendingCount();
            boolean warning=syncAttention||importAttention>0||(editJournal!=null&&editJournal.conflicts()>0);
            boolean success=!busy&&!warning&&n==0&&SystemClock.elapsedRealtime()<syncedUntil;
            if(checked!=success){checked=success;action.setImageResource(checked?R.drawable.ic_synced:R.drawable.ic_sync);}
            action.setColorFilter(warning?0xffffb45f:success?0xff83dbb3:busy?BLUE:TEXT);
            action.setContentDescription(busy?"Syncing":success?"Synced":"Sync now");
            badge.setVisibility(warning||n>0?VISIBLE:GONE);
            badge.setBackground(rounded(warning?0xffffb45f:BLUE,9));
            badge.setText(n>99?"99+":n>0?String.valueOf(n):"!");
            badge.setContentDescription(n>0?n+(n==1?" pending change":" pending changes"):"Review sync issues");
            if(busy&&rotation==null&&isAttachedToWindow()&&android.animation.ValueAnimator.areAnimatorsEnabled()){
                rotation=android.animation.ObjectAnimator.ofFloat(action,"rotation",0f,360f);
                rotation.setDuration(950);rotation.setRepeatCount(android.animation.ValueAnimator.INFINITE);
                rotation.setInterpolator(new android.view.animation.LinearInterpolator());rotation.start();
            }else if(!busy)stop();
        }
        private void stop(){if(rotation!=null){rotation.cancel();rotation=null;action.setRotation(0f);}}
        @Override protected void onDetachedFromWindow(){stop();super.onDetachedFromWindow();}
        @Override protected void onAttachedToWindow(){super.onAttachedToWindow();render();}
    }

    private SyncBadge syncBadge;
    private SyncPolicy schedule=new SyncPolicy();
    private boolean syncOnOpen,syncOnReconnect,continuousSync,syncAttention,legacyDownloads;
    private int confirmedImports,importAttention;
    private long syncedUntil;
    private int pendingCount(){return confirmedImports+(editJournal==null?0:editJournal.count());}
    private void updateCounts(ImportQueue.Counts counts){
        confirmedImports=counts.confirmed;importAttention=counts.attention;
        if(syncBadge!=null)syncBadge.render();
    }
    void refreshImportCounts(){
        Connection bound=connection;int epoch=generation;
        if(bound==null||bound.local()||destroyed)return;
        syncExecutor.execute(()->{
            try{
                ImportQueue.Counts counts=new ImportQueue(new File(getFilesDir(),"imports"),bound).counts();
                ui.post(()->{if(currentLibrary(bound,epoch)){
                    boolean changed=confirmedImports!=counts.confirmed||importAttention!=counts.attention;
                    updateCounts(counts);
                    if(changed&&"connection".equals(screen))showConnection("");
                }});
            }catch(Exception e){
                ui.post(()->{if(currentLibrary(bound,epoch)){importAttention=1;if(syncBadge!=null)syncBadge.render();}});
            }
        });
    }
    private void openSync(){
        if(standalone()){deviceLibraries.link();return;}
        if(connection==null)return;
        syncReturn="viewer".equals(screen)?"viewer":"connection";
        showSyncScreen();
    }
    private void loadSchedule(){
        SharedPreferences prefs=syncPrefs();
        syncOnOpen=prefs.getBoolean(prefsKey("syncOnOpen"),false);
        syncOnReconnect=prefs.getBoolean(prefsKey("syncOnReconnect"),false);
        // Retain explicit opt-ins. The old implicit metadata default was not consent.
        continuousSync=prefs.getBoolean(prefsKey("continuousSync"),prefs.getBoolean(prefsKey("autoMetadata"),false));
        legacyDownloads=autoSync&&!prefs.contains(prefsKey("continuousSync"));
        schedule=new SyncPolicy();
        schedule.configure(syncOnOpen,syncOnReconnect,continuousSync);
        confirmedImports=importAttention=0;syncAttention=false;syncedUntil=0;
    }
    private CheckBox syncChoice(LinearLayout card,String title,boolean value){
        CheckBox choice=new CheckBox(this);
        choice.setText(title);choice.setTextColor(TEXT);choice.setTextSize(15);
        choice.setMinHeight(dp(48));choice.setChecked(value);choice.setEnabled(!metadataBusy&&!syncing);
        add(card,choice,0);return choice;
    }
    private void showSchedule(LinearLayout p){
        LinearLayout card=homeCard();
        TextView state=title("",17);add(card,state,0);
        add(card,label("Only while WingShelf is open on your local network. Confirmed imports wait for Sync now.",13,MUTED),6);
        CheckBox open=syncChoice(card,"Sync when opening app",syncOnOpen);
        CheckBox reconnect=syncChoice(card,"Sync when reconnecting",syncOnReconnect);
        CheckBox periodic=syncChoice(card,"Continuous synchronization (Experimental)",continuousSync);
        CheckBox media=syncChoice(card,"Download selected media during automatic sync",autoSync);
        Runnable paint=()->{
            boolean automatic=syncOnOpen||syncOnReconnect||continuousSync;
            state.setText(automatic?"Automatic synchronization":legacyDownloads?"Automatic downloads only":"Manual synchronization");
            media.setEnabled(!syncing&&!metadataBusy&&(automatic||legacyDownloads));
        };
        CompoundButton.OnCheckedChangeListener save=(button,value)->{
            syncOnOpen=open.isChecked();syncOnReconnect=reconnect.isChecked();continuousSync=periodic.isChecked();
            autoSync=media.isChecked();legacyDownloads=false;
            schedule.configure(syncOnOpen,syncOnReconnect,continuousSync);
            if(!syncOnOpen&&!syncOnReconnect&&!continuousSync){autoSync=false;media.setChecked(false);}
            syncPrefs().edit().putBoolean(prefsKey("syncOnOpen"),syncOnOpen)
                .putBoolean(prefsKey("syncOnReconnect"),syncOnReconnect)
                .putBoolean(prefsKey("continuousSync"),continuousSync)
                .putBoolean(prefsKey("autoMetadata"),continuousSync)
                .putBoolean(prefsKey("auto"),autoSync).apply();
            paint.run();
        };
        open.setOnCheckedChangeListener(save);reconnect.setOnCheckedChangeListener(save);
        periodic.setOnCheckedChangeListener(save);media.setOnCheckedChangeListener(save);
        paint.run();add(p,card,14);
    }
    private void syncNow(){
        if(standalone()){deviceLibraries.link();return;}
        if(connection==null||!online||!localNetwork()||authInvalid||metadataBusy||syncing||catalogLoading){
            if(!"sync".equals(screen))openSync();
            return;
        }
        if(!"sync".equals(screen))readSelection();
        final Connection bound=connection;
        if(syncAll&&!syncPrefs().getBoolean(prefsKey("all"),false)){
            if(folderCatalog==null){openSync();return;}
            new AlertDialog.Builder(this).setTitle("Sync entire library?")
                .setMessage("Approx. "+OfflineStore.human(folderCatalog.optLong("bytes"))+" of originals plus previews.")
                .setNegativeButton("Cancel",null).setPositiveButton("Sync",(d,w)->{
                    if(connection==bound&&syncAll)runSync(true,true);
                }).show();
        }else runSync(true,true);
    }
    private void syncFeedback(){
        syncAttention=syncAttention||importAttention>0||(editJournal!=null&&editJournal.conflicts()>0);
        if(!syncAttention&&pendingCount()==0){
            syncedUntil=SystemClock.elapsedRealtime()+1800;
            ui.postDelayed(()->{if(syncBadge!=null)syncBadge.render();},1850);
        }
        if(syncBadge!=null)syncBadge.render();
    }

    private ImportScreen imports;
    private final DeviceLibraries deviceLibraries=new DeviceLibraries(this);
    DeviceLibraries deviceLibrariesForExport(){return deviceLibraries;}
    private boolean standalone(){return connection!=null&&connection.local();}
    Connection activeLibrary(){return connection;}
    OfflineStore activeStorage(){return offlineStore;}
    ExecutorService deviceExecutor(){return syncExecutor;}
    boolean onLan(){return localNetwork();}
    boolean libraryReady(){return readyForChange();}
    boolean previewingHome(Connection c){return connection==c&&"connection".equals(screen)&&!destroyed;}
    void deviceWriting(boolean value){metadataBusy=metadataWriting=value;updateViewerBar();}
    void activateCreated(Connection created,Intent share)throws Exception{
        store.save(created);
        pendingShare=share;pendingIsShare=share!=null;
        activateLibrary(created);
    }
    void registerRestored(Connection expected,Connection created)throws Exception{
        if(destroyed||Thread.currentThread().isInterrupted())throw new IOException("Restore interrupted.");
        store.registerRestored(expected,created);
    }
    void showRestored(Connection created)throws Exception{
        if(!created.samePairing(store.load()))return;
        pendingShare=null;pendingIsShare=false;
        activateLibrary(created);
    }
    // Consume the new item only while synchronously rebuilding this exact local gallery.
    private String openingGif;
    void showSavedGif(OfflineStore origin,String itemId){
        if(destroyed||!standalone()||offlineStore!=origin||!offlineView||!"viewer".equals(screen))return;
        openingGif=itemId.matches("[a-f0-9]{32}")?itemId:null;
        try{refreshDeviceGallery();}finally{openingGif=null;}
    }
    void refreshDeviceGallery(){
        if(destroyed||!standalone())return;
        if(offlineStore!=null&&offlineStore.missingOriginals()>0){activateLibrary(connection);return;}
        if(!offlineAvailable()){showConnection("");return;}
        previousNativeState="";
        showOfflineViewer();
        displayedSnapshot=offlineStore.current;
        // A new saved-GIF document reads the updated snapshot at startup. A
        // concurrent metadata reload can invalidate its detail navigation.
        if(openingGif==null)viewerCommand("window.eagleMobileMetadataChanged&&window.eagleMobileMetadataChanged()");
        pushStatus();
    }
    void pickDeviceFile(Intent request,int code){
        pickerScope=connection==null?"new":connection.deviceId;
        try{startActivityForResult(request,code);}
        catch(ActivityNotFoundException e){pickerScope=null;Toast.makeText(this,"No file picker available.",Toast.LENGTH_LONG).show();}
    }
    private volatile boolean importSupported;
    private boolean refreshImportedMedia;
    void importVerified(Connection owner){
        if(!destroyed&&owner==connection)refreshImportedMedia=true;
    }
    boolean supportsImport(Connection owner){
        return owner==connection&&importSupported&&editingAllowed;
    }
    WebCapture videoEditor;
    private WebCapture.Editor pendingEditor;
    @Override public Object onRetainNonConfigurationInstance(){
        if(!standalone()||pendingShare!=null)return null;
        return videoEditor==null?pendingEditor:videoEditor.retain(connection.deviceId);
    }
    private Intent pendingShare;
    private boolean pendingIsShare;
    private String pickerScope;
    boolean authInvalidForAi(Connection expected){return expected!=connection||authInvalid;}
    boolean importLive(Connection owner) {
        return !destroyed && owner==connection && online && !authInvalid && !owner.disconnected && localNetwork();
    }
    boolean importVisible(ImportScreen session) {
        return !destroyed && imports==session && "imports".equals(screen);
    }
    private void showImports() {
        if(standalone()){deviceLibraries.importMenu();return;}
        if(connection==null||!offlineReady||metadataBusy||syncing)return;
        if(imports==null)imports=new ImportScreen(this,connection,offlineStore,syncExecutor,"viewer".equals(screen));
        imports.show();
    }
    void leaveImports(boolean toViewer) {
        imports=null;
        if(toViewer&&viewer!=null&&(online||offlineAvailable())){
            if(offlineView||!online)showOfflineViewer();else showLiveViewer();
        }else showConnection("");
    }
    void launchPicker(Intent request,int code){
        pickerScope=connection.deviceId;
        try{startActivityForResult(request,code);}
        catch(ActivityNotFoundException e){
            pickerScope=null;
            Toast.makeText(this,"No media picker available. Try Choose files.",Toast.LENGTH_LONG).show();
        }
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);
        if(pickerScope!=null)state.putString("pickerScope",pickerScope);
    }
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode==FeedMusic.PICK){
            if(videoPlayer!=null)videoPlayer.music.result(resultCode,data);
            return;
        }
        if(ImageTools.result(this,requestCode,resultCode,data))return;
        if(VideoTools.result(this,requestCode,resultCode,data))return;
        if(MediaHealth.result(this,requestCode,resultCode,data))return;
        if(DeviceLibraries.handles(requestCode)){
            String scope=pickerScope;pickerScope=null;
            if(resultCode!=RESULT_OK||data==null){deviceLibraries.cancelBackup();return;}
            if(!(connection==null?"new":connection.deviceId).equals(scope)){
                deviceLibraries.cancelBackup();
                Toast.makeText(this,"Library changed. Select again.",Toast.LENGTH_LONG).show();return;
            }
            if(requestCode==DeviceLibraries.MEDIA)receiveImports(data,false);else deviceLibraries.result(requestCode,data);return;
        }
        if(requestCode!=ImportScreen.FILES&&requestCode!=ImportScreen.PHOTOS)return;
        String scope=pickerScope;
        pickerScope=null;
        if(resultCode!=RESULT_OK||data==null)return;
        if(connection==null||!connection.deviceId.equals(scope)){
            Toast.makeText(this,"Library changed. Select the files again.",Toast.LENGTH_LONG).show();
            return;
        }
        receiveImports(data,false);
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        pendingEditor=null;
        acceptSharedMedia(intent);
    }
    void acceptSharedMedia(Intent intent){
        if(intent==null)return;
        if(MediaSheet.showing(this)){Toast.makeText(this,"Close the media dialog before sharing again.",Toast.LENGTH_SHORT).show();return;}
        boolean capture=WebCapture.accepts(intent);
        if(!capture&&!Intent.ACTION_SEND.equals(intent.getAction())&&!Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction()))return;
        if(connection==null){
            if("pair".equals(screen)&&!librarySwitchBlocked())deviceLibraries.create(intent);
            return;
        }
        if(syncing||metadataBusy||pickerScope!=null||pendingShare!=null||pairing||"edit".equals(screen)||"conflict".equals(screen)
                ||"edit-loading".equals(screen)||"scan".equals(screen)||"pair".equals(screen)||(imports!=null&&!imports.canReceive())){
            Toast.makeText(this,"Finish the current task before sharing again.",Toast.LENGTH_LONG).show();
            return;
        }
        try{
            List<Connection> libraries=new ArrayList<>(store.list());
            if(capture||libraries.stream().anyMatch(Connection::local)){
                libraries.removeIf(entry->!entry.local());
                if(libraries.isEmpty()){deviceLibraries.create(intent);return;}
            }
            if(libraries.size()>1||!libraries.get(0).deviceId.equals(connection.deviceId)){
                String[] options=new String[libraries.size()];
                for(int i=0;i<options.length;i++){
                    Connection entry=libraries.get(i);
                    options[i]=entry.displayName()+"  ·  "+entry.deviceId.substring(0,6)
                            +(entry.local()?"  ·  On this device":entry.disconnected?"  ·  Disconnected":"");
                }
                final int scope=generation;
                new AlertDialog.Builder(this).setTitle("Collect in library")
                    .setItems(options,(dialog,index)->{
                        if(scope!=generation||destroyed||connection==null)return;
                        Connection target=libraries.get(index);
                        if(target.deviceId.equals(connection.deviceId)){receiveImports(intent,true);return;}
                        if(!readyForChange())return;
                        try{
                            Connection next=store.select(target.deviceId);
                            pendingShare=intent;pendingIsShare=true;
                            activateLibrary(next);
                        }catch(Exception e){libraryError();}
                    }).setNegativeButton("Cancel",null).show();
                return;
            }
        }catch(Exception unavailable){libraryError();return;}
        receiveImports(intent,true);
    }
    void receiveImports(Intent intent,boolean share){
        if(syncing||metadataBusy||pendingShare!=null||pairing||"edit".equals(screen)||"conflict".equals(screen)||"edit-loading".equals(screen)
                ||"scan".equals(screen)||"pair".equals(screen)||"pairing".equals(screen)
                ||(imports!=null&&!imports.canReceive())){
            Toast.makeText(this,"Finish the current task and select the media again.",Toast.LENGTH_LONG).show();
            return;
        }
        if(!offlineReady){
            pendingShare=intent; pendingIsShare=share;
            return;
        }
        if(standalone()){
            if(offlineStore!=null&&offlineStore.missingOriginals()>0){
                Toast.makeText(this,"Check Media health before importing.",Toast.LENGTH_LONG).show();
                return;
            }
            if(WebCapture.accepts(intent))deviceLibraries.capture(intent);
            else deviceLibraries.receive(intent,share);
            return;
        }
        if(imports==null)imports=new ImportScreen(this,connection,offlineStore,syncExecutor,"viewer".equals(screen));
        imports.receive(intent,share);
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        root=new FrameLayout(this);root.setBackgroundColor(BG);setContentView(root);store=new Connection.Store(this);
        try{connection=store.load();}catch(Exception e){
            LinearLayout error=page("locked");
            add(error,title("Libraries unavailable",24),12);
            add(error,label("Could not unlock saved libraries. Your pairing and offline data have been kept. Unlock the device and try again.",15,TEXT),12);
            add(error,button("Try again",true,this::recreate),18);
            return;
        }
        if(state!=null)pickerScope=state.getString("pickerScope");
        Object retained=getLastNonConfigurationInstance();
        if(retained instanceof WebCapture.Editor)pendingEditor=(WebCapture.Editor)retained;
        boolean receive=state==null&&(getIntent().getFlags()&Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)==0;
        if(!upgradeLibraries(receive)){
            if(connection==null)showPair(message);else {prepareOffline(connection);showConnection("Checking connection …");}
            if(receive)acceptSharedMedia(getIntent());
        }
    }

    private boolean upgradeLibraries(boolean receive){
        List<Connection> sources;
        try{sources=LibraryUpgrade.pending(store.list());}
        catch(Exception unavailable){libraryError();return false;}
        if(sources.isEmpty())return false;
        // Hold transport, editor and share actions until the new selection is ready.
        pairing=true;
        LinearLayout p=page("upgrading");
        add(p,title("Preparing local libraries",22),16);
        add(p,label("Checking downloaded files on this device. Your Eagle connections and pending changes are kept.",15,MUTED),12);
        add(p,new ProgressBar(this),20);
        syncExecutor.execute(()->{
            boolean failed=false;
            for(Connection peer:sources){
                if(destroyed)return;
                try{
                    Connection local=LibraryUpgrade.build(getFilesDir(),peer);
                    if(destroyed)return;
                    store.registerCopy(peer,local);
                }catch(Exception e){failed=true;}
            }
            boolean incomplete=failed;
            ui.post(()->{
                if(destroyed)return;
                pairing=false;
                try{
                    Connection selected=store.load();
                    if(selected==null)throw new IOException();
                    activateLibrary(selected);
                    if(incomplete)Toast.makeText(this,"Some libraries could not be upgraded. Their original data is safe. WingShelf will retry next launch.",Toast.LENGTH_LONG).show();
                    if(receive)acceptSharedMedia(getIntent());
                }catch(Exception e){
                    LinearLayout locked=page("locked");
                    add(locked,label("Could not reopen the saved libraries. Your data has been kept.",15,TEXT),12);
                    add(locked,button("Try again",true,this::recreate),18);
                }
            });
        });
        return true;
    }
    @Override protected void onStart(){super.onStart();schedule.opened();}
    @Override protected void onResume(){super.onResume();foreground=true;if(videoPlayer!=null&&nativeFocus)videoPlayer.music.resumed();autoAttempted=false;ui.removeCallbacks(heartbeat);if(web!=null&&"viewer".equals(screen)){web.onResume();web.evaluateJavascript("window.eagleMobilePlaybackActive&&window.eagleMobilePlaybackActive(true)",null);}if("scan".equals(screen))openCamera();check(true);checkUpdate(false);ui.postDelayed(heartbeat,12000);}
    @Override protected void onPause(){openAfterSwitch=null;closePeople();closeLocalAI();foreground=false;if(videoPlayer!=null){videoPlayer.music.stop();videoPlayer.stop();}ui.removeCallbacks(heartbeat);if(syncCancel!=null)syncCancel.cancel();if(catalogCancel!=null)catalogCancel.cancel();if(metadataCancel!=null)metadataCancel.cancel();releaseCamera();if(web!=null){web.setKeepScreenOn(false);web.evaluateJavascript("window.eagleMobilePlaybackActive&&window.eagleMobilePlaybackActive(false)",null);web.onPause();}super.onPause();}
    @Override protected void onDestroy(){
        if(videoEditor!=null){videoEditor.dialog.dismiss();videoEditor=null;}
        batchUndo=null;closeLocalAI();destroyed=true;if(imports!=null)imports.cancel();generation++;ui.removeCallbacksAndMessages(null);releaseCamera();endFullscreen();releaseWebView();if(syncCancel!=null)syncCancel.cancel();if(catalogCancel!=null)catalogCancel.cancel();if(metadataCancel!=null)metadataCancel.cancel();network.shutdownNow();updateExecutor.shutdownNow();decoder.shutdownNow();managementExecutor.shutdownNow();syncExecutor.shutdown();videoFrames.clear();super.onDestroy();}
    @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);publishOrientation(c);if(customView!=null||nativeFocus)fullscreenFlags(true);if("scan".equals(screen)&&camera!=null){releaseCamera();openCamera();}}
    int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    GradientDrawable rounded(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    TextView label(String t,int size,int color){TextView v=new TextView(this);v.setText(t);v.setTextSize(size);v.setTextColor(color);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    TextView title(String t,int size){TextView v=label(t,size,TEXT);v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return v;}
    Button button(String text,boolean primary,Runnable action){
        Button b=new Button(this);b.setText(text);b.setTextSize(15);b.setAllCaps(false);b.setTextColor(primary?BG:TEXT);b.setBackground(rounded(primary?BLUE:PANEL,12));b.setMinHeight(dp(48));b.setPadding(dp(16),dp(10),dp(16),dp(10));b.setOnClickListener(v->action.run());return b;
    }
    void add(LinearLayout dest,View view,int margin){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(margin);dest.addView(view,p);}
    LinearLayout page(String kind){
        if(!"connection".equals(kind))openAfterSwitch=null;
        if("viewer".equals(kind)||"libraries".equals(kind)||"pair".equals(kind))optionsFromPicker=false;
        managementEpoch++;closePeople();releaseCamera();if(videoPlayer!=null){videoPlayer.music.stop();videoPlayer.stop();}if(nativeFocus&&web!=null)web.evaluateJavascript("window.eagleMobileExitFocus&&window.eagleMobileExitFocus()",null);endFullscreen();if(web!=null){web.setKeepScreenOn(false);web.evaluateJavascript("window.eagleMobilePlaybackActive&&window.eagleMobilePlaybackActive(false)",null);web.onPause();}screen=kind;root.removeAllViews();
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);root.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout wrap=new LinearLayout(this);wrap.setGravity(Gravity.CENTER);wrap.setPadding(dp(24),dp(24),dp(24),dp(24));scroll.addView(wrap,new ScrollView.LayoutParams(-1,-1));
        LinearLayout content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);content.setPadding(dp(6),dp(8),dp(6),dp(8));
        int width=Math.min(getResources().getDisplayMetrics().widthPixels-dp(48),dp(480));wrap.addView(content,new LinearLayout.LayoutParams(Math.max(dp(220),width),-2));
        if(!"connection".equals(kind))add(content,label("WINGSHELF  /  "+BuildConfig.VERSION_NAME,12,BLUE),0);return content;
    }
    EditText edit(String hint,String value){EditText e=new EditText(this);e.setSingleLine(true);e.setTextColor(TEXT);e.setHintTextColor(MUTED);e.setTextSize(15);e.setBackground(rounded(PANEL,10));e.setPadding(dp(14),dp(14),dp(14),dp(14));e.setHint(hint);e.setText(value);return e;}
    private void showPair(String msg){
        LinearLayout p=page("pair");add(p,title(connection==null?"Your library. Anywhere.":"Add library",28),12);
        if(connection!=null)add(p,button("Back to libraries",false,this::showLibraries),10);
        else {
            add(p,label("Start on this device. No account or computer required.",15,MUTED),9);
            add(p,button("Create library",true,()->deviceLibraries.create(null)),16);
            add(p,button("Restore backup",false,deviceLibraries::restore),8);
            add(p,title("Connect Eagle",20),22);
        }
        add(p,label("Open WingShelf Connect on your PC, start the service and select “Pair device”. Scan the one-time QR code on the same Wi-Fi network.",15,MUTED),12);
        add(p,button("Scan QR code",true,this::startScan),24);
        add(p,label("Device name",13,MUTED),24);
        nameInput=edit("Android device",Build.MODEL==null?"Android":Build.MODEL);nameInput.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(80)});add(p,nameInput,7);
        add(p,label("Or paste pairing code",13,MUTED),20);
        pairInput=edit("eaglemobile://pair?…","");pairInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);add(p,pairInput,7);
        add(p,button("Connect",false,()->pair(pairInput.getText().toString(),deviceName())),10);
        if(!msg.isEmpty())add(p,label(msg,14,BLUE),18);
        add(p,button("Software updates",false,this::openUpdates),16);
        add(p,label("Local network · No cloud",12,MUTED),28);
    }
    private String deviceName(){String n=nameInput==null?Build.MODEL:nameInput.getText().toString().trim();return n==null||n.isEmpty()?"Android":n.substring(0,Math.min(80,n.length()));}
    private boolean offlineAvailable(){return offlineStore!=null&&offlineStore.current!=null&&offlineStore.missingOriginals()==0;}
    private String prefsKey(String field){return "sync."+connection.deviceId+"."+field;}
    private SharedPreferences syncPrefs(){return getSharedPreferences("offline-settings",MODE_PRIVATE);}
    private Set<String> saved(String key){return new LinkedHashSet<>(syncPrefs().getStringSet(prefsKey(key),Collections.emptySet()));}
    private void readSelection(){
        syncAll=syncPrefs().getBoolean(prefsKey("all"),false);
        selectedFolders.clear();selectedFolders.addAll(saved("folders"));
        selectedItems.clear();selectedItems.addAll(saved("items"));
        excludedFolders.clear();excludedFolders.addAll(saved("excludeFolders"));
        excludedItems.clear();excludedItems.addAll(saved("excludeItems"));
    }
    private void persistSelection(){
        syncPrefs().edit().putBoolean(prefsKey("all"),syncAll).putStringSet(prefsKey("folders"),new LinkedHashSet<>(selectedFolders)).putStringSet(prefsKey("items"),new LinkedHashSet<>(selectedItems)).putStringSet(prefsKey("excludeFolders"),new LinkedHashSet<>(excludedFolders)).putStringSet(prefsKey("excludeItems"),new LinkedHashSet<>(excludedItems)).putBoolean(prefsKey("auto"),autoSync).apply();
    }
    private WebResourceResponse nativeStatus(Connection bound,OfflineStore.Snapshot displayed,boolean local){
        try{
            if(connection!=bound)return OfflineResources.error(403,"Blocked");
            OfflineStore off=offlineStore;OfflineStore.Snapshot snapshot=local?displayed:off==null?null:off.current;
            OfflineStore.Snapshot current=off==null?null:off.current;if(local&&OfflineStore.sameMedia(displayed,current))snapshot=current;
            JSONObject status=new JSONObject().put("ready",off!=null).put("online",online).put("syncing",syncing).put("time",snapshot==null?0:snapshot.time).put("ids",new JSONArray(snapshot==null?Collections.emptySet():snapshot.index.keySet())).put("folders",new JSONObject(snapshot==null?Collections.emptyMap():snapshot.folderCounts));
            status.put("appBuild",BuildConfig.VERSION_CODE).put("androidApi",Build.VERSION.SDK_INT)
                    .put("offlineIndexReady",off!=null&&bound.deviceId.equals(off.deviceId)
                        &&(snapshot!=null||off.loadWarning.isEmpty())&&off.missingOriginals()==0
                        &&(!local||OfflineStore.sameMedia(displayed,current)));
            status.put("usbVision",BuildConfig.USB_REVIEW&&Build.VERSION.SDK_INT>=29&&local&&bound.local());
            status.put("taggerLab",BuildConfig.DEBUG).put("deviceAiStatus",bound.local()).put("pcAiStatus",!bound.local()).put("aiReview",true).put("localAI",!bound.local()&&!bound.disconnected&&!authInvalid);
            status.put("imageSearch",bound.local()&&local&&snapshot!=null);
            LocalTrashStore trash=localTrash;status.put("localTrash",true).put("localTrashReady",trash!=null).put("trashHidden",new JSONArray(trash==null?Collections.emptySet():trash.hidden())).put("restoredIds",new JSONArray(snapshot==null?Collections.emptySet():snapshot.restored));
            status.put("metadataInspector",true).put("libraryInsights",true).put("standalone",bound.local())
                  .put("mediaHealth",bound.local()).put("mediaDiagnostics",true).put("mediaTools",local&&snapshot!=null).put("bulkMetadata",bound.local());
            EditJournal j=editJournal;
            LocalLibraryOrganization.Removal removal=folderUndo;
            if(bound.local()&&local&&removal!=null&&removal.available(off,trash)&&snapshot==off.current)
                status.put("folderUndo",removal.name);
            BulkMetadata.Undo undo=batchUndo;
            if(bound.local()&&local&&undo!=null&&undo.matches(off)&&snapshot!=null&&undo.version.equals(snapshot.file.getName()))
                status.put("batchUndo",new JSONObject().put("version",undo.version).put("count",undo.count()));
            status.put("libraryKey",bound.deviceId).put("libraryName",bound.displayName()).put("legacyLibrary",bound.legacy).put("tagOrganization",tagOrganizationSupported).put("inlineEditing",true).put("videoFrames",true).put("editing",canEdit()).put("metadataBusy",metadataBusy).put("inlineBusy",metadataWriting||catalogLoading).put("metadataVersion",snapshot==null?"":snapshot.file.getName()).put("editRevision",j==null?0:j.revision).put("edits",j==null?new JSONObject():j.overlays());
            if(connection!=bound)return OfflineResources.error(403,"Blocked");
            return new WebResourceResponse("application/json","utf-8",200,"OK",OfflineResources.headers(),new java.io.ByteArrayInputStream(status.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        }catch(Exception e){return OfflineResources.error(500,"Status unavailable");}
    }
    private static final String INSIGHTS_PATH="/__eagle_mobile/insights";
    private JSONObject libraryInsights(Connection bound,OfflineStore.Snapshot displayed,boolean local){
        try{
            if(!local&&!importLive(bound))return null;
            JSONObject report=bound.local()?new JSONObject().put("standalone",true).put("history",new JSONArray()).put("totalImports",0)
                    :ImportQueue.history(new File(getFilesDir(),"imports"),bound);
            OfflineStore off=offlineStore;
            OfflineStore.Snapshot snapshot=off==null?null:off.current;
            // Each immutable snapshot has already verified the size of every downloaded
            // original, thumbnail and poster. Its total counts shared filenames only once.
            boolean known=snapshot!=null&&bound.deviceId.equals(off.deviceId)
                    &&(!local||OfflineStore.sameMedia(displayed,snapshot));
            report.put("localBytes",known?snapshot.bytes:JSONObject.NULL);
            return local||importLive(bound)?report:null;
        }catch(Exception unavailable){return null;}
    }
    private static final String EMBEDDED_PATH="/__eagle_mobile/embedded/";
    // A cached original must not bypass a newly protected item or revoked pairing.
    // HEAD rechecks live access without requesting any media bytes.
    private boolean liveOriginal(Connection bound,String id,OfflineStore.Ref ref)throws IOException{
        if(!importLive(bound)||!Connection.validBase(bound.base)||!Connection.secret(bound.token)
                ||!Connection.secret(bound.libraryId))return false;
        java.net.HttpURLConnection request=(java.net.HttpURLConnection)new java.net.URL(
                bound.base+"/api/media/"+id).openConnection(java.net.Proxy.NO_PROXY);
        try{
            request.setInstanceFollowRedirects(false);request.setUseCaches(false);
            request.setConnectTimeout(2500);request.setReadTimeout(3500);
            request.setRequestMethod("HEAD");
            request.setRequestProperty("Authorization","Bearer "+bound.token);
            request.setRequestProperty("Accept-Encoding","identity");
            return request.getResponseCode()==200&&ref.type.equals(request.getContentType())
                    &&ref.size==request.getContentLengthLong();
        }finally{request.disconnect();}
    }
    private JSONObject embeddedMetadata(Connection bound,OfflineStore.Snapshot displayed,boolean local,String id){
        try{
            OfflineStore off=offlineStore;
            LocalTrashStore trash=localTrash;
            if(!OfflineStore.id(id)||off==null||trash==null||!bound.deviceId.equals(off.deviceId))return null;
            OfflineStore.Snapshot current=off.current;
            OfflineStore.Ref ref=current==null?null:current.ref(id,"media");
            if(ref==null||!off.complete(ref)||trash.hidden().contains(id))return null;
            if(local){
                OfflineStore.Ref visible=displayed==null?null:displayed.ref(id,"media");
                if(visible==null||!visible.name.equals(ref.name)||visible.size!=ref.size||!visible.type.equals(ref.type))return null;
            }else if(!liveOriginal(bound,id,ref))return null;
            File source=off.target(ref);
            if(connection!=bound||!java.nio.file.Files.isRegularFile(source.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS))return null;
            JSONObject result=EmbeddedMetadata.inspect(source,"original."+ref.type.substring(ref.type.indexOf('/')+1));
            if(connection!=bound||off!=offlineStore||off.current!=current||!off.complete(ref)
                    ||(!local&&(!online||authInvalid)))return null;
            return result;
        }catch(Exception unavailable){return null;}
    }
    private void pushStatus(){
        if(web==null||!"viewer".equals(screen))return;
        OfflineStore off=offlineStore;OfflineStore.Snapshot snap=off==null?null:off.current;
        String next=online+":"+tagOrganizationSupported+":"+syncing+":"+(off!=null)+":"+(snap==null?"":snap.file.getName())+":"+editingAllowed+":"+metadataBusy+":"+metadataWriting+":"+catalogLoading+":"+(editJournal==null?0:editJournal.revision);
        if(next.equals(previousNativeState))return;previousNativeState=next;
        web.evaluateJavascript("window.eagleMobileRefreshStatus&&window.eagleMobileRefreshStatus()",null);
    }
    private void handleNativeAction(String raw){
        try{
            JSONObject request=new JSONObject(raw);
            if("inline-edit".equals(request.optString("kind"))){handleInlineEdit(request);return;}
            String action=request.optString("kind");
            if("local-import".equals(action)&&standalone()){showImports();return;}
            if("local-actions".equals(action)&&standalone()){openLocalActions();return;}
            if("people".equals(action)||"people-batch".equals(action)){
                Connection bound=connection;
                OfflineStore off=offlineStore;
                JSONArray ids=request.getJSONArray("ids");
                OfflineStore.Snapshot expected=off==null?null:off.current;
                // Only the bundled offline viewer may open device-private labels.
                if(!foreground||bound==null||!offlineView||expected==null||expected.localTrash||
                   bound.local()!=expected.localLibrary||!bound.deviceId.equals(off.deviceId)||
                   !OfflineStore.sameMedia(displayedSnapshot,expected)||off.missingOriginals()!=0||
                   !bound.deviceId.equals(request.optString("libraryKey"))||
                   !expected.file.getName().equals(request.optString("metadataVersion"))||
                   ("people".equals(action)?ids.length()>1:ids.length()<2||ids.length()>100)||
                   localTrash==null||!readyForChange())return;
                Set<String> scope=new LinkedHashSet<>();
                for(int i=0;i<ids.length();i++){
                    String id=ids.getString(i);
                    if(!OfflineStore.id(id)||!scope.add(id))return;
                }
                closePeople();
                if(videoPlayer!=null)videoPlayer.pause();
                people=new PeopleSheet(this,off,expected,localTrash.hidden(),scope,bound.displayName(),syncExecutor,
                    ()->foreground&&connection==bound&&offlineStore==off&&"viewer".equals(screen),
                    picked->{
                        if(web!=null&&offlineView&&connection==bound&&offlineStore==off&&off.current==expected)
                            web.evaluateJavascript("window.wingShelfPeople("+JSONObject.quote(bound.deviceId)+","+new JSONArray(picked)+")",
                                result->{if(!"true".equals(result))Toast.makeText(this,"Return to the main gallery and retry.",Toast.LENGTH_LONG).show();});
                    });
                return;
            }
            if(BuildConfig.DEBUG&&"tagger-lab".equals(action)){
                if(!foreground||connection==null||!readyForChange()||request.getJSONArray("ids").length()!=0)return;
                closeLocalAI();
                if(videoPlayer!=null)videoPlayer.pause();
                scratchLab=DeviceAiStatus.openLab(this);
                return;
            }
            if("usb-vision".equals(action)&&BuildConfig.USB_REVIEW&&Build.VERSION.SDK_INT>=29){
                OfflineStore off=offlineStore;
                OfflineStore.Snapshot snap=off==null?null:off.current;
                JSONArray ids=request.getJSONArray("ids");
                if(snap==null||ids.length()>4||!off.deviceId.equals(request.optString("libraryKey"))
                        ||!snap.file.getName().equals(request.optString("metadataVersion")))return;
                List<String> selected=new ArrayList<>();
                for(int i=0;i<ids.length();i++){
                    String id=ids.getString(i);
                    if(!OfflineStore.id(id)||selected.contains(id))return;
                    selected.add(id);
                }
                if(!visionCurrent(off,snap,selected)||!readyForChange())return;
                closeLocalAI();
                if(videoPlayer!=null)videoPlayer.pause();
                vision=new VisionSheet(this,off,selected);
                return;
            }
            if("device-ai".equals(action)){
                if(!foreground||!standalone()||!readyForChange()||request.getJSONArray("ids").length()!=0)return;
                if(videoPlayer!=null)videoPlayer.pause();
                closeLocalAI();
                deviceAI=new DeviceAiStatus(this);
                return;
            }
            if("local-ai".equals(action)||"ai-suggest".equals(action)||"ai-review".equals(action)){
                if(!foreground||connection==null||standalone()||!readyForChange())return;
                JSONArray ids=request.getJSONArray("ids");
                boolean vision="ai-suggest".equals(action);
                LocalAiRequest.Queue batch=null;
                if("ai-review".equals(action)){
                    if(!importLive(connection)||!connection.deviceId.equals(request.getString("libraryKey")))return;
                    batch=new LocalAiRequest.Queue(ids);
                }else if(ids.length()!=(vision?1:0)||vision&&!OfflineStore.id(ids.getString(0)))return;
                if(videoPlayer!=null)videoPlayer.pause();
                closeLocalAI();
                localAI=new LocalAiDialog(this,vision?ids.getString(0):null,batch);
                return;
            }
            if("media-diagnostics".equals(action)&&readyForChange()){
                if(videoPlayer!=null)videoPlayer.pause();
                MediaDiagnostics.show(this);return;
            }
            if("image-search".equals(action)&&standalone()&&offlineView&&offlineAvailable()&&readyForChange()){
                JSONArray ids=request.getJSONArray("ids");
                if(ids.length()==1&&OfflineStore.id(ids.getString(0)))new ImageSearch(this,ids.getString(0));
                return;
            }
            if(("media-health".equals(action)||"original-file".equals(action))&&standalone()&&offlineView&&offlineAvailable()&&readyForChange()){
                String id="original-file".equals(action)?request.getJSONArray("ids").getString(0):null;
                if(id!=null&&(!OfflineStore.id(id)||offlineStore.current.ref(id,"media")==null))return;
                if(videoPlayer!=null)videoPlayer.pause();
                new MediaHealth(this,id);return;
            }
            if("media-tools".equals(action)&&offlineView&&offlineAvailable()&&readyForChange()){
                if(videoPlayer!=null)videoPlayer.pause();
                String id=request.getJSONArray("ids").getString(0);
                OfflineStore.Ref ref=offlineStore.current.ref(id,"media");
                if(ref!=null&&("image/jpeg".equals(ref.type)||"image/png".equals(ref.type)))
                    ImageTools.show(this,offlineStore,standalone(),id,ref,syncExecutor,this::refreshDeviceGallery);
                else if(ref!=null&&ref.type.startsWith("video/"))
                    VideoTools.show(this,offlineStore,standalone(),id,syncExecutor,this::refreshDeviceGallery);
                return;
            }
            if("folder-remove".equals(action)||"folder-undo".equals(action)){folderChange(request,action);return;}
            if("undo-batch".equals(action)){confirmBatchUndo(request);return;}
            if("bulk-metadata".equals(action)&&standalone()){editLocalBatch(request,action);return;}
            if("storage-overview".equals(action)){showStorageOverview(true);return;}
            if("sync-settings".equals(action)){openSync();return;}if("libraries".equals(action)){showLibraries();return;}if("local-trash".equals(action)){handleLocalTrash(request);return;}if("trash-command".equals(action)){organizationResult(action,false,"Update WingShelf Connect to use the protected local Trash.");return;}if(Arrays.asList("searches-save","favorites-save","folder-appearance-save","tag-command","tag-preview","bulk-tags","trash-command").contains(action)){handleOrganization(request,action);return;}
        }catch(Exception ignored){}
        if(connection==null||offlineStore==null||syncing||catalogLoading||metadataBusy){Toast.makeText(this,"Please wait, another operation is in progress.",Toast.LENGTH_SHORT).show();return;}
        try{
            JSONObject request=new JSONObject(raw);String kind=request.getString("kind");
            if("edit-item".equals(kind)||kind.startsWith("edit-field:")){
                JSONArray list=request.getJSONArray("ids");String field=kind.startsWith("edit-field:")?kind.substring(11):null;
                if(list.length()==1&&(field==null||Arrays.asList(EditJournal.FIELDS).contains(field)))openEditor(list.getString(0),field);return;
            }
            if(standalone())return;
            if(!Arrays.asList("add-items","add-folder","remove-items","remove-folder").contains(kind))return;
            boolean folder=kind.endsWith("folder"),remove=kind.startsWith("remove");
            JSONArray list=request.getJSONArray("ids");if(list.length()==0||list.length()>(folder?1:5000))return;
            Set<String> ids=new LinkedHashSet<>();for(int i=0;i<list.length();i++){String id=list.getString(i);if(!OfflineStore.id(id))return;ids.add(id);}
            if(!remove&&(!online||!localNetwork())){Toast.makeText(this,"Connect to Eagle on your local network.",Toast.LENGTH_SHORT).show();return;}
            if(remove){
                new AlertDialog.Builder(this).setTitle(folder?"Remove folder downloads?":"Remove downloads?").setMessage("Only local downloads are removed. Eagle remains unchanged. Individual items stay excluded from future automatic downloads until saved again or exclusions are reset. For folders, media included through another selection are retained.").setNegativeButton("Cancel",null).setPositiveButton("Remove Download",(d,w)->applyNativeAction(kind,ids)).show();
            }else applyNativeAction(kind,ids);
        }catch(Exception ignored){}
    }
    private WebResourceResponse trashResource(Connection bound,WebResourceRequest request){
        try{
            LocalTrashStore trash=localTrash;if(connection!=bound||trash==null)return OfflineResources.error(403,"Blocked");
            String path=request.getUrl().getPath(),method=request.getMethod();
            if(!"GET".equals(method)&&!"HEAD".equals(method))return OfflineResources.error(405,"Read only");
            JSONObject data;
            if("/api/trash".equals(path)){
                String raw=request.getUrl().getQueryParameter("offset");int offset=raw==null?0:Integer.parseInt(raw);
                if(offset<0||offset>LocalTrashStore.MAX_HIDDEN)return OfflineResources.error(400,"Invalid offset");
                String q=request.getUrl().getQueryParameter("q"),type=request.getUrl().getQueryParameter("type"),sort=request.getUrl().getQueryParameter("sort");
                data=trash.page(offset,q==null?"":q,type==null?"all":type,sort==null?"deleted-desc":sort);
            }else{
                java.util.regex.Matcher m=java.util.regex.Pattern.compile("^/api/trash/(item|media|thumb|poster)/([a-zA-Z0-9_-]{1,100})$").matcher(path);
                if(!m.matches())return OfflineResources.error(404,"Not found");
                if(bound.local()&&("poster".equals(m.group(1))||"thumb".equals(m.group(1)))&&trash.storage.current!=null){
                    OfflineStore.Snapshot displayed=trash.storage.current;
                    OfflineStore.Ref original=displayed.ref(m.group(2),"media");
                    if(original!=null&&original.type.startsWith("video/"))
                        return videoFrames.serve(bound,trash.storage,displayed,m.group(2),true,()->connection==bound);
                }
                if(!"item".equals(m.group(1)))return OfflineResources.serveFile(trash.storage,trash.storage.current,m.group(1),m.group(2),request);
                data=trash.item(m.group(2));
            }
            byte[] bytes=data.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            return new WebResourceResponse("application/json","utf-8",200,"OK",OfflineResources.headers(),new java.io.ByteArrayInputStream("HEAD".equals(method)?new byte[0]:bytes));
        }catch(Exception e){return OfflineResources.error(404,"Local Trash unavailable");}
    }
    /** Only explicitly restored originals may supplement the connected gallery. */
    private WebResourceResponse restoredResource(Connection bound,WebResourceRequest request){
        try{
            OfflineStore off=offlineStore;OfflineStore.Snapshot snap=off==null?null:off.current;
            if(connection!=bound||authInvalid||snap==null)return OfflineResources.error(403,"Blocked");
            String path=request.getUrl().getPath(),method=request.getMethod();
            if(!"GET".equals(method)&&!"HEAD".equals(method))return OfflineResources.error(405,"Read only");
            if("/__eagle_mobile/restored".equals(path)){
                JSONObject doc=off.document();JSONArray rows=new JSONArray();JSONArray all=doc.getJSONArray("items");
                for(int i=0;i<all.length();i++){JSONObject row=all.getJSONObject(i);if(row.optBoolean("localRestored")){row.remove("offlineFiles");rows.put(row);}}
                if(connection!=bound||authInvalid||off.current!=snap)return OfflineResources.error(409,"Snapshot changed");
                byte[] bytes=new JSONObject().put("items",rows).put("folders",doc.getJSONArray("folders")).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                return new WebResourceResponse("application/json","utf-8",200,"OK",OfflineResources.headers(),new java.io.ByteArrayInputStream("HEAD".equals(method)?new byte[0]:bytes));
            }
            java.util.regex.Matcher m=java.util.regex.Pattern.compile("^/__eagle_mobile/restored/(media|thumb|poster)/([a-zA-Z0-9_-]{1,100})$").matcher(path);
            if(!m.matches()||!snap.restored.contains(m.group(2)))return OfflineResources.error(404,"Not restored locally");
            return OfflineResources.serveFile(off,snap,m.group(1),m.group(2),request);
        }catch(Exception e){return OfflineResources.error(404,"Restored media unavailable");}
    }
    private void handleLocalTrash(JSONObject request){
        final Connection bound=connection;final OfflineStore off=offlineStore;final LocalTrashStore trash=localTrash;final EditJournal journal=editJournal;final int gen=generation;
        if(bound==null||off==null||trash==null||syncing||metadataBusy||metadataWriting||catalogLoading){
            organizationResult("local-trash",false,"Please wait until storage and synchronization are ready.");return;
        }
        try{
            String op=request.getString("op");if(!Arrays.asList("move","restore","delete","empty","reset-deleted").contains(op))throw new IOException("Invalid Trash operation.");
            Set<String> ids=new LinkedHashSet<>();JSONArray raw=request.optJSONArray("ids");if(!"empty".equals(op)&&!"reset-deleted".equals(op)){
                if(raw==null||raw.length()<1||raw.length()>100)throw new IOException("Select 1–100 media items.");
                for(int i=0;i<raw.length();i++){String id=raw.getString(i);if(!OfflineStore.id(id)||!ids.add(id))throw new IOException("Invalid selection.");}
            }
            boolean move="move".equals(op);
            // Never silently discard a pending metadata edit or send a delayed desktop mutation.
            if(move&&journal!=null&&journal.count()>0)throw new IOException("Synchronize pending metadata edits before moving media to Trash.");
            boolean connected=online&&!authInvalid&&localNetwork();
            boolean localOnly=move&&request.optBoolean("localOnly");
            if(localOnly&&(off.current==null||!off.current.restored.containsAll(ids)))throw new IOException("Local restored selection changed. Refresh first.");
            boolean remote=move&&!localOnly&&connected&&canEdit()&&tagOrganizationSupported;
            if(move&&connected&&!remote&&!offlineView&&!localOnly)throw new IOException("Enable Eagle editing before moving connected media to Trash.");
            boolean sourceLocal=move&&!remote;
            String title="reset-deleted".equals(op)?"Allow deleted items again?":move?"Move to Trash?":"restore".equals(op)?"Restore on this device?":"empty".equals(op)?"Empty local Trash?":"Permanently delete on this device?";
            String message="reset-deleted".equals(op)?"Remove permanent local exclusions only. If those originals are active in Eagle, they may appear and download on the next sync. Items in WingShelf Trash remain excluded.":move?(remote?"The originals will be secured in WingShelf Trash first, then moved to Eagle Trash. Restoration and permanent deletion are independent.":"Only this device is affected. Eagle will not be changed later automatically."):
                "restore".equals(op)?"Restore to WingShelf on this device. Eagle Trash is unchanged.":"This permanently removes the selected local Trash data. Eagle Trash is unchanged. Deleted media stay excluded from automatic downloads.";
            new AlertDialog.Builder(this).setTitle(title).setMessage(message).setNegativeButton("Cancel",(d,w)->organizationResult("local-trash",false,"Cancelled.")).setPositiveButton(move?"Move":"restore".equals(op)?"Restore":"reset-deleted".equals(op)?"Allow":"Delete",(d,w)->{
                if(gen!=generation||bound!=connection||trash!=localTrash||metadataBusy||syncing||catalogLoading||metadataWriting||
                    (move&&journal!=null&&journal.count()>0)||(remote&&(!online||authInvalid||!localNetwork()||!canEdit()))){
                    organizationResult("local-trash",false,"Library or connection changed. Retry.");return;
                }
                metadataBusy=true;metadataWriting=true;updateViewerBar();
                syncExecutor.execute(()->{
                    boolean ok=false;String result="";OfflineStore stage=null;
                    try{
                        if(move){
                            Set<String> combined=new HashSet<>(excludedItems);combined.addAll(selectedItems);combined.addAll(trash.hidden());combined.addAll(ids);
                            if(combined.size()>LocalTrashStore.MAX_HIDDEN)throw new IOException("Sync exclusion limit reached.");
                            OfflineStore source=off;
                            if(!sourceLocal){
                                stage=new OfflineStore(new File(getFilesDir(),"trash-staging"),bound.deviceId);
                                stage.clear();
                                SyncClient.sync(new SyncClient.WebTransport(bound),stage,SyncClient.selection(false,Collections.emptySet(),ids,Collections.emptySet(),Collections.emptySet()),new SyncClient.Cancel(),(a,b,c,e,f)->{});
                                source=stage;
                            }
                            // The local commit is complete before changing the desktop or deleting active downloads.
                            trash.move(source,ids,remote);ok=true;result="Moved to WingShelf Trash.";
                            trash.reconcile(off);
                            if(remote){
                                if(gen!=generation||connection!=bound||!online||authInvalid||!localNetwork()||!canEdit())throw new IOException("Desktop move not confirmed; the local copy is safe.");
                                JSONObject command=new JSONObject().put("op","trash-move").put("ids",new JSONArray(ids));
                                JSONObject org=new SyncClient.WebTransport(bound).post("/api/mobile/sync/organization",command,OrganizationStore.MAX,new SyncClient.Cancel());
                                JSONObject operation=org.optJSONObject("operation");Set<String> confirmed=new LinkedHashSet<>();
                                if(operation!=null&&operation.has("appliedIds"))confirmed.addAll(strings(operation.getJSONArray("appliedIds")));
                                confirmed.retainAll(ids);trash.markDesktop(confirmed);
                                organizationStore(bound).saveCatalog(org);
                                result="Moved to WingShelf Trash. Eagle confirmed "+confirmed.size()+" of "+ids.size()+".";
                                if(confirmed.size()!=ids.size())result+=" Check unconfirmed items in Eagle Desktop.";
                            }
                        }else if("restore".equals(op)){trash.restore(off,ids);ok=true;result="Restored to WingShelf on this device. Eagle Trash was not changed.";}
                        else if("reset-deleted".equals(op)){trash.resetDeleted();ok=true;result="Permanent exclusions cleared. Eagle Trash was not changed.";}
                        else{trash.delete(ids,"empty".equals(op));ok=true;result="Deleted from WingShelf Trash. Eagle Trash was not changed.";}
                    }catch(Exception e){result=(ok?"Local Trash updated; ":"Trash operation failed: ")+(e.getMessage()==null?"Unknown error.":e.getMessage());}
                    finally{if(stage!=null)try{stage.clear();}catch(Exception ignored){}}
                    final boolean success=ok;final String msg=result;
                    ui.post(()->{if(gen!=generation||destroyed)return;metadataBusy=false;metadataWriting=false;previousNativeState="";updateViewerBar();
                        if(success&&"restore".equals(op)){excludedItems.removeAll(ids);Set<String> persisted=saved("excludeItems");persisted.removeAll(ids);syncPrefs().edit().putStringSet(prefsKey("excludeItems"),persisted).apply();}
                        organizationResult("local-trash",success,msg);
                        if(offlineView&&"viewer".equals(screen)&&success&&!"delete".equals(op)&&!"empty".equals(op))showOfflineViewer();
                        OfflineStore.Snapshot retained=displayedSnapshot;syncExecutor.execute(()->off.prune(retained));
                        Toast.makeText(this,msg,Toast.LENGTH_LONG).show();
                    });
                });
            }).show();
        }catch(Exception e){organizationResult("local-trash",false,e.getMessage());}
    }
    private OrganizationStore organizationStore(Connection bound)throws Exception{return new OrganizationStore(new File(getFilesDir(),"organization"),bound.deviceId);}
    private WebResourceResponse nativeOrganization(Connection bound,boolean refresh){
        try{
            if(connection!=bound)return OfflineResources.error(403,"Blocked");
            OrganizationStore store=organizationStore(bound);JSONObject org=bound.local()?LocalLibrary.organization(offlineStore):store.catalog();
            if(!authInvalid&&online&&tagOrganizationSupported&&localNetwork()&&!metadataBusy&&!syncing&&(refresh||!org.has("groups")))try{
                JSONObject fresh=new SyncClient.WebTransport(bound).get("/api/mobile/sync/organization?refresh="+(refresh?"1":"0"),OrganizationStore.MAX,new SyncClient.Cancel());
                if(connection!=bound||authInvalid)return OfflineResources.error(403,"Blocked");
                store.saveCatalog(fresh);org=fresh;
            }catch(Exception e){org.put("stale",true);}
            org.put("canManage",org.optBoolean("canManage")&&(bound.local()||online)&&canEdit()&&tagOrganizationSupported&&!org.optBoolean("stale"));
            JSONObject data=store.searchSnapshot().put("organization",org).put("favorites",store.favorites()).put("folderDecorations",store.folderDecorations());
            return new WebResourceResponse("application/json","utf-8",200,"OK",OfflineResources.headers(),new java.io.ByteArrayInputStream(data.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        }catch(Exception e){return OfflineResources.error(500,"Organization unavailable");}
    }
    private void organizationResult(String kind,boolean ok,String message){organizationResult(kind,ok,message,null);}
    private void organizationResult(String kind,boolean ok,String message,JSONObject preview){
        try{JSONObject result=new JSONObject().put("kind",kind).put("ok",ok).put(ok?"message":"error",message);if(preview!=null)result.put("preview",preview);viewerCommand("window.eagleMobileOrganizationResult&&window.eagleMobileOrganizationResult("+result.toString()+")");}catch(Exception ignored){}
    }
    private void handleOrganization(JSONObject request,String kind){
        if(connection==null||offlineStore==null){organizationResult(kind,false,"Library unavailable.");return;}
        if("favorites-save".equals(kind)){try{organizationStore(connection).saveFavorites(request.getJSONArray("favorites"));organizationResult(kind,true,"Favorites saved on this device.");}catch(Exception e){organizationResult(kind,false,e.getMessage());}return;}
        if("searches-save".equals(kind)){
            try{
                OrganizationStore store=organizationStore(connection);
                JSONArray searches=request.getJSONArray("searches");
                if(request.has("searchRevision")||request.has("libraryKey"))
                    store.saveSearches(searches,request.getString("libraryKey"),request.getString("searchRevision"));
                else store.saveSearches(searches);
                organizationResult(kind,true,"Saved on this device.");
            }catch(Exception e){organizationResult(kind,false,e.getMessage());}
            return;
        }
        if("folder-appearance-save".equals(kind)){
            try{organizationStore(connection).saveFolderAppearance(request.getString("id"),request.getJSONObject("appearance"));organizationResult(kind,true,"Folder appearance saved on this device.");}
            catch(Exception e){organizationResult(kind,false,e.getMessage());}return;
        }
        if(!canEdit()||metadataBusy||syncing||catalogLoading||metadataWriting){organizationResult(kind,false,"Editing is unavailable or another operation is running.");return;}
        final Connection bound=connection;final int gen=generation;final OfflineStore off=offlineStore;final EditJournal journal=editJournal;final boolean local=offlineView;
        if("tag-command".equals(kind)||"tag-preview".equals(kind)||"trash-command".equals(kind)){
            if(!bound.local()&&(!online||!localNetwork()||!tagOrganizationSupported||local||journal.count()>0)){organizationResult(kind,false,"Connect to the live library and synchronize pending changes first.");return;}
            JSONObject command=request.optJSONObject("command");if(command==null){organizationResult(kind,false,"Invalid tag operation.");return;}
            if("tag-preview".equals(kind)){
                metadataBusy=true;updateViewerBar();
                syncExecutor.execute(()->{
                    JSONObject preview=null;String error="";
                    try{preview=bound.local()?LocalLibrary.command(off,command,true):new SyncClient.WebTransport(bound).post("/api/mobile/sync/organization/preview",command,OrganizationStore.MAX,new SyncClient.Cancel());}
                    catch(Exception e){error=e.getMessage();}
                    final JSONObject result=preview;final String message=error;
                    ui.post(()->{if(gen!=generation||destroyed)return;metadataBusy=false;previousNativeState="";updateViewerBar();organizationResult(kind,result!=null,result!=null?"Preview ready.":message,result);});
                });return;
            }
            String op=command.optString("op");boolean trash="trash-command".equals(kind);
            if(trash&&(!"trash-move".equals(op)||command.optJSONArray("ids")==null||command.optJSONArray("ids").length()<1||command.optJSONArray("ids").length()>100)){organizationResult(kind,false,"Invalid Trash selection.");return;}
            if(!trash&&op.startsWith("trash-")){organizationResult(kind,false,"Invalid operation.");return;}
            String detail=trash?"Move "+command.optJSONArray("ids").length()+" selected media items to Eagle’s Trash? This changes the desktop library, not just this device. Restore or permanently delete them in Eagle Desktop.":op.equals("tag-remove-media")?"Remove "+command.optJSONArray("tags")+" from "+command.optInt("affected")+" active media items? Media files, other tags and tag groups stay unchanged.":op.equals("tag-split")?"Split "+command.optString("target")+" on "+command.optInt("affected")+" media items? All constituent tags will be assigned to every current matching item; unrelated tags stay unchanged.":op.equals("folder-create")?"Create the selected media folder?":op.equals("folder-save")?"Save changes to this media folder?":op.equals("tag-merge-many")?"Merge "+command.optJSONArray("sources")+" into '"+command.optString("target")+"'? This affects "+command.optInt("affected")+" media items across the entire library. WingShelf records confirmed merges for splitting. Splitting assigns every constituent to every current item, not the original assignments.":op.equals("tag-merge")?"Merge '"+command.optString("source")+"' into '"+command.optString("target")+"' across the entire library? This cannot be undone.":op.equals("tag-rename")?"Rename '"+command.optString("source")+"' to '"+command.optString("name")+"' across the entire library?":op.equals("group-delete")?"Remove this tag group? The tags on media are not deleted.":"Save changes to this Eagle tag group?";
            if(bound.local()){
                new AlertDialog.Builder(this).setTitle("Update "+bound.displayName()+"?").setMessage(detail.replace("Eagle tag group","local tag group"))
                    .setNegativeButton("Cancel",(d,w)->organizationResult(kind,false,"Cancelled."))
                    .setOnCancelListener(d->organizationResult(kind,false,"Cancelled."))
                    .setPositiveButton("Apply",(d,w)->{if(currentLibrary(bound,gen))editLocalBatch(request,kind);}).show();
                return;
            }
            AlertDialog dialog=new AlertDialog.Builder(this).setTitle(trash?"Move to Eagle Trash?":op.startsWith("folder-")?"Update Eagle folder?":"Update Eagle tag library?").setMessage(detail).setNegativeButton("Cancel",(d,w)->organizationResult(kind,false,"Cancelled.")).setPositiveButton("Apply",(d,w)->{
                if(gen!=generation||bound!=connection||!canEdit()||metadataBusy||syncing||catalogLoading||journal.count()>0||!online||!localNetwork()){organizationResult(kind,false,"Library or sync state changed. Retry.");return;}
                metadataBusy=true;metadataWriting=true;updateViewerBar();
                syncExecutor.execute(()->{
                    String message=trash?"Moved to Eagle Trash.":op.startsWith("folder-")?"Folder updated.":"Tag library updated.";boolean ok=false;
                    try{
                        SyncClient.WebTransport transport=new SyncClient.WebTransport(bound);SyncClient.Cancel cancel=new SyncClient.Cancel();
                        JSONObject org=transport.post("/api/mobile/sync/organization",command,OrganizationStore.MAX,cancel);
                        ok=true;organizationStore(bound).saveCatalog(org);
                        JSONObject operation=org.optJSONObject("operation");if(operation!=null&&!operation.optBoolean("ok",true)){ok=false;message=operation.optString("error","Operation stopped.");if(operation.has("applied"))message+=" Applied: "+operation.optJSONArray("applied")+"; remaining: "+operation.optJSONArray("remaining");if(operation.has("appliedCount"))message+=" Confirmed items: "+operation.optInt("appliedCount");}
                        if(trash&&operation!=null&&operation.has("appliedIds")){
                            Set<String> confirmed=new LinkedHashSet<>(strings(operation.getJSONArray("appliedIds")));
                            confirmed.retainAll(strings(command.getJSONArray("ids")));
                            if(!confirmed.isEmpty()&&off.current!=null){off.remove(confirmed,null,false,Collections.emptySet(),Collections.emptySet(),Collections.emptySet(),Collections.emptySet());off.prune(null);}
                        }
                        if(off.current!=null)MetadataSync.run(transport,journal,off,false,cancel,()->{});
                        if(tagCatalogSupported)off.saveTags(transport.get("/api/mobile/sync/tags?refresh=0",TagLibrary.MAX_BYTES,cancel).getJSONArray("tags"));
                    }catch(Exception e){message=(ok?"Saved in Eagle; refresh incomplete: ":trash?"Trash operation not confirmed: ":op.startsWith("folder-")?"Folder operation not confirmed: ":"Tag operation not confirmed: ")+e.getMessage();}
                    final boolean success=ok;final String result=message;
                    ui.post(()->{if(gen!=generation||destroyed)return;metadataBusy=false;metadataWriting=false;schedule.edited();previousNativeState="";updateViewerBar();organizationResult(kind,success,result);});
                });
            }).create();dialog.setOnCancelListener(d->organizationResult(kind,false,"Cancelled."));dialog.show();return;
        }
        try{
            JSONArray selected=request.getJSONArray("ids"),tagArray=request.getJSONArray("tags");String mode=request.getString("mode");
            if(selected.length()<1||selected.length()>500||tagArray.length()<1||tagArray.length()>(request.optBoolean("paste")?500:40)||(!mode.equals("add")&&!mode.equals("remove")&&!(request.optBoolean("paste")&&mode.equals("replace"))))throw new Exception("Invalid bulk selection.");
            Set<String> ids=new LinkedHashSet<>(),values=new LinkedHashSet<>();
            for(int i=0;i<selected.length();i++){String id=selected.getString(i);if(!OfflineStore.id(id))throw new Exception("Invalid item.");ids.add(id);}
            for(int i=0;i<tagArray.length();i++){String t=tagArray.getString(i);if(t.isEmpty()||t.length()>256||!t.equals(t.trim())||!t.matches("[^\\x00-\\x1f]+"))throw new Exception("Invalid tag.");values.add(t);}
            if(!local&&(!online||!localNetwork()))throw new Exception("Connect to your library first.");
            metadataWriting=true;metadataBusy=true;updateViewerBar();
            syncExecutor.execute(()->{
                int changed=0,skipped=0;String failure="";
                try{
                    Map<String,JSONObject> rows=new HashMap<>();
                    if(local){JSONObject doc=off.document();if(doc==null)throw new Exception("No offline library.");JSONArray list=doc.getJSONArray("items");for(int i=0;i<list.length();i++){JSONObject row=list.getJSONObject(i);if(ids.contains(row.getString("id")))rows.put(row.getString("id"),row);}}
                    else{
                        SyncClient.WebTransport transport=new SyncClient.WebTransport(bound);List<String> selection=new ArrayList<>(ids);
                        for(int i=0;i<selection.size();i+=60){List<String> page=selection.subList(i,Math.min(i+60,selection.size()));JSONObject data=transport.post("/api/mobile/sync/metadata",new JSONObject().put("ids",new JSONArray(page)).put("refresh",i==0),OrganizationStore.MAX,new SyncClient.Cancel());JSONArray list=data.getJSONArray("items");for(int j=0;j<list.length();j++){JSONObject row=list.getJSONObject(j);rows.put(row.getString("id"),row);}}
                    }
                    List<String> tagCatalog=off.tags();
                    Map<String,JSONObject> localChanges=new LinkedHashMap<>();
                    for(String id:ids){
                        if(gen!=generation||bound!=connection||!canEdit())throw new Exception("Library changed.");
                        JSONObject row=rows.get(id),entry=journal.entry(id);if(row==null||entry!=null&&entry.has("conflict")){skipped++;continue;}
                        if(entry!=null)row=EditJournal.overlay(row,entry.getJSONObject("patch"));
                        Set<String> original=new LinkedHashSet<>(strings(row.optJSONArray("tags"))),next=mode.equals("replace")?TagLibrary.replace(original,values,tagCatalog):TagLibrary.bulk(original,values,tagCatalog,mode.equals("add"));
                        if(original.equals(next)){skipped++;continue;}
                        InlineEdit edit=InlineEdit.parse(new JSONObject().put("kind","inline-edit").put("ids",new JSONArray(Collections.singleton(id))).put("field","tags").put("requestId","1").put("label",row.optString("name",id)).put("observed",new JSONArray(original)).put("value",new JSONArray(next)));
                        if(bound.local())localChanges.put(id,edit.desired);else journal.stage(id,edit.observed,edit.desired);
                        changed++;
                    }
                    if(!localChanges.isEmpty()){
                        changed=0;
                        changed=LocalLibrary.editMany(off,localChanges);
                    }
                }catch(Exception e){failure=e.getMessage();}
                final int count=changed,skip=skipped;final String error=failure;
                ui.post(()->{if(gen!=generation||destroyed)return;metadataBusy=false;metadataWriting=false;schedule.edited();previousNativeState="";updateViewerBar();organizationResult(kind,count>0||error.isEmpty(),count+(bound.local()?" items updated · ":" items staged · ")+skip+" unchanged or unavailable"+(error.isEmpty()?"":" · "+error));if(count>0&&bound.local())refreshDeviceGallery();else if(count>0){ui.removeCallbacks(inlineSync);ui.postDelayed(inlineSync,1500);}});
            });
        }catch(Exception e){metadataBusy=false;metadataWriting=false;organizationResult(kind,false,e.getMessage());}
    }
    void chooseVision(List<String> prior){
        OfflineStore off=offlineStore;
        if(off==null||off.current==null||!previewingHome(connection)||!visionCurrent(off,off.current,prior))return;
        OfflineStore.Snapshot snap=off.current;
        LocalTrashStore trash=localTrash;
        closeLocalAI();
        deviceLibraries.task("Reading local media list",()->VisionPicker.eligible(off,snap,trash.hidden()),rows->{
            if(!previewingHome(connection)||!visionCurrent(off,snap,prior))return;
            visionPicker=new VisionPicker(this,rows,prior,ids->{
                if(!previewingHome(connection)||!visionCurrent(off,snap,ids))return;
                closeLocalAI();vision=new VisionSheet(this,off,ids,true);
            });
        });
    }
    boolean reviewedUndo(){
        return BuildConfig.USB_REVIEW&&batchUndo!=null&&"reviewed metadata".equals(batchUndo.field)&&undoAvailable(batchUndo);
    }
    void undoReviewed(){
        if(!reviewedUndo())return;
        try{confirmBatchUndo(new JSONObject().put("libraryKey",batchUndo.library).put("version",batchUndo.version));}
        catch(JSONException ignored){}
    }
    void openVisionSetup(Connection expected){
        OfflineStore off=offlineStore;
        if(connection==expected&&off!=null&&off.current!=null&&visionCurrent(off,off.current,Collections.emptyList())){
            closeLocalAI();
            vision=new VisionSheet(this,off,Collections.emptyList());
        }
    }
    boolean visionCurrent(OfflineStore off,OfflineStore.Snapshot snap,List<String> ids){
        if(Build.VERSION.SDK_INT<29||!foreground||destroyed||!standalone()
                ||!(previewingHome(connection)||("viewer".equals(screen)&&offlineView))||offlineStore!=off||off.current!=snap||!snap.localLibrary||localTrash==null
                ||!off.deviceId.equals(connection.deviceId)||librarySwitchBlocked()||!offlineReady
                ||(!ids.isEmpty()&&!canEdit()))return false;
        try{
            Set<String> hidden=localTrash.hidden();
            for(String id:ids)if(hidden.contains(id)||snap.restored.contains(id)
                    ||snap.ref(id,"media")==null)return false;
        }catch(Exception unavailable){return false;}
        return true;
    }
    void applyVision(OfflineStore off,OfflineStore.Snapshot snap,List<String> ids,Map<String,JSONObject> edits){
        if(!BuildConfig.USB_REVIEW||!visionCurrent(off,snap,ids)||!ids.containsAll(edits.keySet()))return;
        Connection bound=connection;int epoch=generation;
        deviceWriting(true);
        syncExecutor.execute(()->{
            BulkMetadata.Undo saved=null;
            try{saved=BulkMetadata.vision(off,bound.deviceId,snap.file.getName(),edits);}
            catch(Exception ignored){}
            final BulkMetadata.Undo result=saved;
            ui.post(()->{
                if(!currentLibrary(bound,epoch))return;
                deviceWriting(false);
                if(result!=null){batchUndo=result;if(previewingHome(bound))showConnection("");else refreshDeviceGallery();}
                Toast.makeText(this,result!=null?"Saved on this device. Undo from Gallery actions.":
                        "Nothing saved. Check titles, tag limits and library changes.",Toast.LENGTH_LONG).show();
            });
        });
    }
    private boolean undoAvailable(BulkMetadata.Undo undo){
        return foreground&&(("viewer".equals(screen)&&offlineView)||(BuildConfig.USB_REVIEW&&previewingHome(connection)&&undo!=null&&"reviewed metadata".equals(undo.field)))&&standalone()&&canEdit()
                &&undo!=null&&undo==batchUndo&&undo.matches(offlineStore);
    }
    private void confirmBatchUndo(JSONObject request){
        BulkMetadata.Undo undo=batchUndo;
        if(!undoAvailable(undo)||!undo.library.equals(request.optString("libraryKey"))
                ||!undo.version.equals(request.optString("version"))){
            Toast.makeText(this,"Batch no longer available.",Toast.LENGTH_SHORT).show();
            return;
        }
        if(!readyForChange())return;
        Connection bound=connection;OfflineStore off=offlineStore;int epoch=generation;
        String field="annotation".equals(undo.field)?"description":"url".equals(undo.field)?"source URL":undo.field;
        new AlertDialog.Builder(this).setTitle("Undo last batch?")
                .setMessage("Restore previous "+field+" for "+undo.count()+(undo.count()==1?" item in ":" items in ")
                        +bound.displayName()+"? Media files stay unchanged.")
                .setNegativeButton("Cancel",null).setPositiveButton("Undo",(d,w)->{
                    if(!currentLibrary(bound,epoch)||!undoAvailable(undo)||off!=offlineStore){
                        Toast.makeText(this,"Library changed. Undo unavailable.",Toast.LENGTH_LONG).show();
                        return;
                    }
                    if(!readyForChange())return;
                    deviceWriting(true);
                    syncExecutor.execute(()->{
                        boolean restored=false;
                        try{undo.restore(off);restored=true;}catch(Exception ignored){}
                        final boolean saved=restored;
                        ui.post(()->{
                            if(!currentLibrary(bound,epoch))return;
                            boolean expired=!saved&&!undo.matches(off);
                            if(saved||expired)batchUndo=null;
                            deviceWriting(false);
                            if(saved){if(previewingHome(bound))showConnection("");else refreshDeviceGallery();}
                            Toast.makeText(this,saved?"Batch undone.":expired?
                                    "Library changed. Reopen it to see the latest edits.":"Could not undo. Check storage and try again.",Toast.LENGTH_LONG).show();
                        });
                    });
                }).show();
    }
    private void folderChange(JSONObject request,String kind){
        Connection bound=connection;
        OfflineStore off=offlineStore;
        LocalTrashStore trash=localTrash;
        int epoch=generation;
        boolean restore="folder-undo".equals(kind);
        LocalLibraryOrganization.Removal previous=folderUndo;
        if(!standalone()||!offlineView||!canEdit()||!readyForChange()||trash==null||off==null||
                off.current==null||displayedSnapshot!=off.current||!off.deviceId.equals(request.optString("libraryKey"))||
                !off.current.file.getName().equals(request.optString("version"))||
                (restore&&(previous==null||!previous.available(off,trash)))){
            organizationResult(kind,false,"Library changed or busy. Reopen Folder Manager.");
            return;
        }
        deviceWriting(true);
        syncExecutor.execute(()->{
            try{
                LocalLibraryOrganization.Removal plan=restore?previous:LocalLibraryOrganization.Removal.preview(
                        off,trash,organizationStore(bound),bound.deviceId,request.getString("version"),request.getString("id"));
                ui.post(()->{
                    if(!currentLibrary(bound,epoch))return;
                    deviceWriting(false);
                    if(!foreground||!"viewer".equals(screen)){organizationResult(kind,false,"Cancelled.");return;}
                    new AlertDialog.Builder(this).setTitle(bound.displayName())
                        .setMessage(restore?"Restore “"+plan.name+"”, its original assignments and hierarchy?":plan.detail())
                        .setNegativeButton("Cancel",(d,w)->organizationResult(kind,false,"Cancelled."))
                        .setOnCancelListener(d->organizationResult(kind,false,"Cancelled."))
                        .setPositiveButton(restore?"Restore folder":"Remove folder",(d,w)->{
                            if(!currentLibrary(bound,epoch))return;
                            if(!readyForChange()||!canEdit()||!offlineView||off!=offlineStore||trash!=localTrash||
                                    (restore&&previous!=folderUndo)){
                                organizationResult(kind,false,"Library changed. Reopen Folder Manager.");return;
                            }
                            deviceWriting(true);
                            syncExecutor.execute(()->{
                                String error=null;
                                try{
                                    if(restore)plan.undo(off,trash);
                                    else plan.apply(off,trash,organizationStore(bound));
                                }catch(Exception e){error=e.getMessage()==null?"Could not update folder.":e.getMessage();}
                                final String failure=error;
                                ui.post(()->{
                                    if(!currentLibrary(bound,epoch))return;
                                    if(failure==null){folderUndo=restore?null:plan;batchUndo=null;}
                                    deviceWriting(false);
                                    organizationResult(kind,failure==null,failure!=null?failure:restore?"Folder restored.":"Folder removed. All media kept.");
                                    if(failure==null)refreshDeviceGallery();
                                });
                            });
                        }).show();
                });
            }catch(Exception e){
                ui.post(()->{if(currentLibrary(bound,epoch)){deviceWriting(false);organizationResult(kind,false,e.getMessage());}});
            }
        });
    }
    private void editLocalBatch(JSONObject request,String kind){
        Connection bound=connection;OfflineStore off=offlineStore;int epoch=generation;
        if(!standalone()||!canEdit()||!readyForChange()){organizationResult(kind,false,"Wait until the library is ready.");return;}
        deviceWriting(true);
        syncExecutor.execute(()->{
            String error=null;BulkMetadata.Undo prepared=null;
            try{
                if("bulk-metadata".equals(kind))prepared=BulkMetadata.applyReviewed(off,request);
                else LocalLibrary.command(off,request.getJSONObject("command"),false);
            }catch(Exception e){error=e.getMessage()==null?"Could not save changes.":e.getMessage();}
            final String result=error;final BulkMetadata.Undo committed=prepared;
            ui.post(()->{if(!currentLibrary(bound,epoch))return;
                if(result==null)batchUndo=committed;
                deviceWriting(false);
                organizationResult(kind,result==null,result!=null?result:committed==null?"Saved on this device.":"Saved. Undo from Gallery actions.");
                if(result==null)refreshDeviceGallery();
            });
        });
    }
    private void handleInlineEdit(JSONObject request){
        String requestId=request.optString("requestId"),error="";
        boolean ok=false;JSONObject accepted=null;long revision=-1;
        try{
            if(connection==null||offlineStore==null||!canEdit()||syncing||catalogLoading||metadataWriting)throw new Exception("Editing unavailable. Wait for changes to be sent or enable editing.");
            InlineEdit edit=InlineEdit.parse(request);
            if(offlineView){
                OfflineStore.Snapshot displayed=displayedSnapshot,current=offlineStore.current;
                if(displayed==null||(!displayed.index.containsKey(edit.id)&&!(current!=null&&OfflineStore.sameMedia(displayed,current)&&current.index.containsKey(edit.id))))throw new Exception("This item is not in the displayed offline library.");
            }else if(!online||!localNetwork())throw new Exception("Connect to your library first.");
            // The same-origin gesture supplies only an observed field and a desired value.
            // Eagle's write endpoint independently validates scope, protected folders,
            // field values and conflict baselines before applying any library change.
            if(standalone()){
                Connection bound=connection;OfflineStore off=offlineStore;int epoch=generation;
                deviceWriting(true);
                syncExecutor.execute(()->{
                    String message="";
                    try{LocalLibrary.edit(off,edit.id,edit.desired);}
                    catch(Exception failure){message="Could not save this field.";}
                    final String result=message;
                    ui.post(()->{
                        if(!currentLibrary(bound,epoch))return;
                        deviceWriting(false);
                        try{
                            JSONObject response=new JSONObject().put("requestId",requestId).put("ok",result.isEmpty()).put("error",result)
                                .put("revision",editJournal.revision).put("entry",JSONObject.NULL);
                            viewerCommand("window.eagleMobileInlineResult&&window.eagleMobileInlineResult("+response+")");
                        }catch(Exception ignored){}
                        if(result.isEmpty())refreshDeviceGallery();
                    });
                });
                return;
            }
            editJournal.stage(edit.id,edit.observed,edit.desired);
            JSONObject entry=editJournal.entry(edit.id);
            if(entry!=null)accepted=new JSONObject().put("patch",entry.getJSONObject("patch")).put("conflict",entry.has("conflict"));
            revision=editJournal.revision;
            schedule.edited();editMessage="Saved locally.";previousNativeState="";ok=true;
        }catch(Exception e){error=e.getMessage()==null?"Could not save changes.":e.getMessage();}
        if(web!=null&&"viewer".equals(screen))try{
            JSONObject response=new JSONObject().put("requestId",requestId).put("ok",ok).put("error",error).put("revision",revision).put("entry",accepted==null?JSONObject.NULL:accepted);
            web.evaluateJavascript("window.eagleMobileInlineResult&&window.eagleMobileInlineResult("+response.toString()+")",null);
        }catch(Exception ignored){}
        if(ok){pushStatus();ui.removeCallbacks(inlineSync);ui.postDelayed(inlineSync,1500);}
    }
    private WebResourceResponse nativeTags(Connection bound){
        try{
            if(connection!=bound||!canEdit())return OfflineResources.error(403,"Blocked");
            List<String> tags=new ArrayList<>(offlineStore==null?Collections.emptyList():offlineStore.tags());
            EditJournal journal=editJournal;if(journal!=null){
                JSONObject drafts=journal.overlays();Set<String> unique=new LinkedHashSet<>(tags);
                for(Iterator<String> it=drafts.keys();it.hasNext();){JSONObject patch=drafts.getJSONObject(it.next()).getJSONObject("patch");if(patch.has("tags"))unique.addAll(strings(patch.getJSONArray("tags")));}
                tags=new ArrayList<>(unique);
            }
            byte[] data=new JSONObject().put("tags",new JSONArray(tags)).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            if(connection!=bound)return OfflineResources.error(403,"Blocked");
            if(data.length>TagLibrary.MAX_BYTES)return OfflineResources.error(413,"Tag catalog too large");
            return new WebResourceResponse("application/json","utf-8",200,"OK",OfflineResources.headers(),new java.io.ByteArrayInputStream(data));
        }catch(Exception e){return OfflineResources.error(500,"Tags unavailable");}
    }
    private void applyNativeAction(String kind,Set<String> ids){
        if(connection==null||offlineStore==null||syncing||catalogLoading||metadataBusy)return;
        readSelection();boolean folder=kind.endsWith("folder"),remove=kind.startsWith("remove");
        if(!remove&&(!online||!localNetwork()))return;
        Set<String> include=folder?selectedFolders:selectedItems,exclude=folder?excludedFolders:excludedItems;
        if(remove){include.removeAll(ids);exclude.addAll(ids);}else{exclude.removeAll(ids);include.addAll(ids);}
        if(selectedFolders.size()>500||excludedFolders.size()>500||selectedItems.size()+excludedItems.size()>5000){readSelection();Toast.makeText(this,"Selection limit reached. Use folders or reset exclusions.",Toast.LENGTH_LONG).show();return;}
        if(!remove){startSync(true);return;}
        boolean all=syncAll;Set<String> sf=new LinkedHashSet<>(selectedFolders),si=new LinkedHashSet<>(selectedItems),ef=new LinkedHashSet<>(excludedFolders),ei=new LinkedHashSet<>(excludedItems);
        OfflineStore off=offlineStore;int gen=generation;syncing=true;progressTotal=0;syncMessage="Removing local copies …";updateViewerBar();
        syncExecutor.execute(()->{
            Exception failure=null;try{off.remove(folder?Collections.emptySet():ids,folder?ids.iterator().next():null,all,sf,si,ef,ei);}catch(Exception e){failure=e;}
            Exception error=failure;ui.post(()->{
                if(gen!=generation||destroyed)return;syncing=false;
                if(error==null){persistSelection();syncMessage="Local selection updated.";if("viewer".equals(screen)&&offlineView)showOfflineViewer();OfflineStore.Snapshot retained=displayedSnapshot;syncExecutor.execute(()->off.prune(retained));}
                else{readSelection();syncMessage="Local removal failed: "+error.getMessage();}
                if("viewer".equals(screen)){updateViewerBar();Toast.makeText(this,syncMessage,Toast.LENGTH_LONG).show();}else if("sync".equals(screen))showSyncScreen();
            });
        });
    }
    private void prepareOffline(Connection c){
        folderUndo=null;
        storageWarning="";offlineStore=null;localTrash=null;editJournal=null;offlineReady=false;authInvalid=c.disconnected&&!c.local();displayedSnapshot=null;
        editingAllowed=!c.disconnected&&syncPrefs().getBoolean(prefsKey("editingAllowed"),false);metadataSupported=false;tagCatalogSupported=false;tagOrganizationSupported=false;lastMetadataSuccess=syncPrefs().getLong(prefsKey("lastMetadataSuccess"),0);folderCatalog=null;catalogFailed=false;selectedFolders.clear();syncAll=syncPrefs().getBoolean(prefsKey("all"),false);autoSync=syncPrefs().getBoolean(prefsKey("auto"),false);
        if(c.local()){editingAllowed=true;tagOrganizationSupported=true;tagCatalogSupported=true;}
        loadSchedule();readSelection();syncMessage="";int id=generation;
        syncExecutor.execute(()->{
            OfflineStore result=null;String error="";try{result=new OfflineStore(new File(getFilesDir(),"offline"),c.deviceId);error=result.loadWarning;}catch(Exception e){error="Could not open offline storage.";}
            LocalTrashStore trash=null;
            try{trash=new LocalTrashStore(new File(getFilesDir(),"trash"),c.deviceId);if(result!=null)trash.reconcile(result);}
            catch(Exception e){error+=(error.isEmpty()?"":" ")+"Local Trash unavailable; existing files retained.";trash=null;}
            EditJournal edits=null;try{edits=new EditJournal(new File(getFilesDir(),"edits"),c.deviceId);}catch(Exception e){error+=(error.isEmpty()?"":" ")+"Could not open edit queue. No pending data was overwritten.";}
            OfflineStore ready=result;LocalTrashStore readyTrash=trash;EditJournal readyEdits=edits;String warning=error;
            ui.post(()->{if(!currentLibrary(c,id))return;offlineStore=ready;localTrash=readyTrash;editJournal=readyEdits;offlineReady=true;syncMessage=warning;recordOfflineState();refreshImportCounts();
                storageWarning=warning;
                finishLibrarySelection(c);
                if(c.local()&&"connection".equals(screen))showConnection("");
                WebCapture.Editor resume=pendingEditor;pendingEditor=null;
                if(pendingShare!=null){
                    Intent received=pendingShare;
                    pendingShare=null;
                    receiveImports(received,pendingIsShare);
                }else if(resume!=null&&c.local())resume.resume(this);
                if(c.local()){if("libraries".equals(screen))showLibraries();return;}
                if(authInvalid){invalidPairing();if("connection".equals(screen))showConnection("");else if("libraries".equals(screen))showLibraries();return;}
                if(!online&&!checking&&offlineAvailable()&&"viewer".equals(screen)&&!offlineView)showOfflineViewer();
                else if("libraries".equals(screen))showLibraries();else if("sync".equals(screen))showSyncScreen();else if("connection".equals(screen))showConnection(online?"Paired device":"Checking connection …");
                pushStatus();runMetadataSync(false);maybeAutoSync();
            });
        });
    }
    LinearLayout homeCard(){
        LinearLayout c=new LinearLayout(this);c.setOrientation(LinearLayout.VERTICAL);c.setPadding(dp(16),dp(15),dp(16),dp(15));c.setBackground(rounded(PANEL,16));return c;
    }
    private void openLibrary(){if(online&&!authInvalid)showLiveViewer();else if(offlineAvailable())showOfflineViewer();else check(true);}
    void showConnection(String msg){
        if(standalone()){
            deviceLibraries.home(offlineReady,offlineAvailable(),syncMessage,this::openLibrary,this::showLibraries,this::openUpdates);
            return;
        }
        if(authInvalid)msg=connection.disconnected?"Offline only. Your data stays on this device.":"Check the active library and pairing in Eagle. Your data stays on this device.";
        LinearLayout p=page("connection");
        LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);top.setOrientation(LinearLayout.HORIZONTAL);
        top.addView(title("WingShelf",30),new LinearLayout.LayoutParams(0,-2,1));
        ImageButton gear=toolbarButton(R.drawable.ic_settings,"Connection settings");
        gear.setOnClickListener(v->{
            PopupMenu popup=new PopupMenu(this,gear);popup.getMenu().add(0,1,0,"Reconnect").setEnabled(!connection.disconnected);popup.getMenu().add(0,2,1,"Connection details");
            popup.setOnMenuItemClickListener(item->{switch(item.getItemId()){
                case 1:check(true);return true;
                case 2:new AlertDialog.Builder(this).setTitle("Connection details").setMessage((connection==null?"Not paired":connection.base)+"\n"+(online?"Connected to Eagle":"PC unavailable")).setPositiveButton("Close",null).show();return true;
                default:return false;
            }});popup.show();
        });top.addView(gear,new LinearLayout.LayoutParams(dp(54),dp(48)));add(p,top,12);
        LinearLayout library=homeCard();add(library,title(connection.displayName(),21),0);
        add(library,label(online?"● Connected to Eagle":offlineAvailable()?"● Available offline":checking?"Checking connection …":"○ Unavailable",14,online?0xff83dbb3:MUTED),4);
        if(authInvalid)add(library,label(msg,13,MUTED),8);
        if(!storageWarning.isEmpty())add(library,label(storageWarning,13,0xffffc66d),8);
        Button open=button("Open library",true,this::openLibrary);open.setEnabled(online||offlineAvailable());add(library,open,16);
        if(online&&offlineAvailable())add(library,button("Browse offline library  ›",false,this::showOfflineViewer),6);
        if(!connection.disconnected&&!online&&!offlineAvailable())add(library,button(checking?"Checking …":"Reconnect",false,()->check(true)),6);
        add(library,button("Manage libraries  ›",false,this::showLibraries),6);
        Connection companion=deviceLibraries.counterpart();
        if(companion!=null)add(library,button("Open on-device library",false,()->switchLibrary(companion)),6);
        Button collect=button("Eagle upload queue",false,this::showImports);
        collect.setEnabled(offlineReady&&!metadataBusy&&!syncing);
        add(library,collect,6);
        add(p,library,16);
        LinearLayout sync=homeCard();add(sync,title("Synchronization",20),0);
        int pending=pendingCount();
        String status=syncing?"Downloading media …":metadataBusy?"Synchronizing metadata …":pending>0?pending+" pending changes":lastMetadataSuccess>0?"No pending edits":"Not yet synchronized";
        add(sync,label(status,15,pending>0?0xffffc66d:BLUE),6);
        if(lastMetadataSuccess>0)add(sync,label("Last metadata sync: "+android.text.format.DateFormat.getDateFormat(this).format(new Date(lastMetadataSuccess))+" · "+android.text.format.DateFormat.getTimeFormat(this).format(new Date(lastMetadataSuccess)),12,MUTED),4);
        OfflineStore.Snapshot snapshot=offlineStore==null?null:offlineStore.current;
        add(sync,label((snapshot==null?0:snapshot.count)+" offline items  ·  "+OfflineStore.human(snapshot==null?0:snapshot.bytes),14,TEXT),12);
        Button syncNow=button("Sync now",false,this::syncNow);syncNow.setEnabled(online&&metadataSupported&&!syncing&&!metadataBusy&&!catalogLoading&&editJournal!=null);if(online&&metadataSupported)add(sync,syncNow,10);
        add(sync,button("Manage synchronization  ›",false,()->{syncReturn="connection";showSyncScreen();}),8);add(p,sync,12);
        LinearLayout software=homeCard();add(software,title("Software updates",19),0);
        add(software,label(update!=null?"Version "+update.version+" available":"Version "+BuildConfig.VERSION_NAME+" · "+("beta".equals(releaseChannel())?"Beta":"Stable"),14,update!=null?0xff83dbb3:MUTED),6);
        add(software,button(update!=null?"View update  ›":"Software updates  ›",false,this::openUpdates),8);add(p,software,12);
    }
    private void releaseWebView(){
        if(videoPlayer!=null){videoPlayer.detach();videoPlayer=null;}
        WebView old=web;
        if(old==null)return;
        web=null;
        if(old.getParent() instanceof ViewGroup)((ViewGroup)old.getParent()).removeView(old);
        old.stopLoading();
        old.destroy();
        if(BuildConfig.DEBUG)android.util.Log.i("WingShelfViewer","WebView destroyed");
    }
    private void disposeViewer(){
        previousNativeState="";backPending=false;
        endFullscreen();if(viewer!=null&&viewer.getParent() instanceof ViewGroup)((ViewGroup)viewer.getParent()).removeView(viewer);
        releaseWebView();viewer=null;nativeBar=null;webSlot=null;viewerName=null;statusLabel=null;syncBadge=null;displayedSnapshot=null;loaded=false;retryPage=false;
    }
    // Selection never destroys a library. A connection change only retires the
    // old UI and its capabilities, after outstanding writes have completed.
    private boolean returnToGallery,returnFromLocalActions,optionsFromPicker;
    private Connection openAfterSwitch;
    private String storageWarning="";

    private void finishLibrarySelection(Connection selected){
        if(openAfterSwitch!=selected||connection!=selected)return;
        if(!foreground||!"connection".equals(screen)||pendingShare!=null){
            openAfterSwitch=null;
            return;
        }
        LibraryOpening route=LibraryOpening.decide(offlineReady,checking,online,offlineAvailable(),
                authInvalid&&!selected.disconnected,!storageWarning.isEmpty());
        if(route==LibraryOpening.WAIT)return;
        openAfterSwitch=null;
        if(route==LibraryOpening.LIVE)showLiveViewer();
        else if(route==LibraryOpening.OFFLINE)showOfflineViewer();
    }
    private int pairAttempt;
    private boolean currentLibrary(Connection c,int epoch){
        return !destroyed&&generation==epoch&&connection==c;
    }
    private boolean librarySwitchBlocked(){
        return MediaSheet.showing(this)||syncing||metadataBusy||metadataWriting||catalogLoading||pairing||pendingShare!=null||pickerScope!=null||(imports!=null&&imports.busy());
    }
    private boolean readyForChange(){
        if(!librarySwitchBlocked()&&(connection==null||offlineReady))return true;
        Toast.makeText(this,"Wait for the current operation to finish, or pause it in Sync.",Toast.LENGTH_LONG).show();
        return false;
    }
    private void libraryError(){
        Toast.makeText(this,"Could not update saved libraries. Your local files have been kept.",Toast.LENGTH_LONG).show();
    }
    private Boolean pairingForImport;
    void connectSource(boolean readOnly){
        if(!standalone()||!readyForChange())return;
        pairingForImport=readOnly;
        showPair("");
    }
    void addLibrary(){
        pairingForImport=null;
        if(readyForChange())showPair("");
    }
    void switchLibrary(Connection target){
        if(!readyForChange())return;
        if(connection!=null&&target.deviceId.equals(connection.deviceId)){
            if(returnToGallery&&viewer!=null){leaveLibraries();return;}
            showConnection("");
            openAfterSwitch=connection;
            finishLibrarySelection(connection);
            return;
        }
        try{
            boolean fromPicker="libraries".equals(screen);
            Connection selected=store.select(target.deviceId);
            activateLibrary(selected);
            // The dedicated Eagle connection shortcut still opens status and sync controls.
            if(fromPicker||selected.local())openAfterSwitch=selected;
        }
        catch(Exception e){libraryError();}
    }
    private void activateLibrary(Connection next){
        closeLocalAI();
        batchUndo=null;
        openAfterSwitch=null;returnFromLocalActions=false;optionsFromPicker=false;
        if(imports!=null){imports.cancel();imports=null;}
        Connection previous=connection;
        generation++;
        managementEpoch++;
        connection=null;
        ui.removeCallbacks(inlineSync);
        if(catalogCancel!=null)catalogCancel.cancel();
        if(metadataCancel!=null)metadataCancel.cancel();
        if(syncCancel!=null)syncCancel.cancel();
        catalogCancel=metadataCancel=syncCancel=null;
        disposeViewer();
        statusLabel=null;
        if(previous!=null&&!previous.local()){
            CookieManager.getInstance().setCookie(previous.base,"eagle_device=; Max-Age=0; Path=/; HttpOnly; SameSite=Strict");
            CookieManager.getInstance().flush();
        }
        if(update!=null&&update.githubAsset==0){update=null;updateMessage="";}
        importSupported=false;
        refreshImportedMedia=false;
        checking=pairing=online=offlineView=offlineReady=authInvalid=autoAttempted=false;
        editingAllowed=metadataSupported=tagCatalogSupported=tagOrganizationSupported=false;
        lastAutoLaunch=0;
        editMessage=syncMessage="";
        syncReturn="connection";
        progressDone=progressTotal=progressSkipped=0;
        progressTransferred=progressReused=0;
        syncProgressText=null;
        syncProgressBar=null;
        returnToGallery=false;
        videoFrames.clear();
        offlineStore=null;localTrash=null;editJournal=null;folderCatalog=null;
        connection=next;
        prepareOffline(next);
        showConnection("Checking connection …");
        check(true);
    }
    private void leaveLibraries(){
        if(returnToGallery&&viewer!=null&&(offlineView||online))showViewer();
        else showConnection("");
    }
    void librariesFromAi(Connection expected){
        if(!foreground||connection!=expected||!"viewer".equals(screen)||!readyForChange())return;
        closeLocalAI();
        showLibraries();
    }
    void showLibraries(){
        pairingForImport=null;
        if(connection==null){showPair("");return;}
        if(!optionsFromPicker&&("viewer".equals(screen)||"connection".equals(screen)))returnToGallery="viewer".equals(screen);
        List<Connection> entries;
        try{entries=store.list();}catch(Exception e){libraryError();return;}
        LinearLayout p=page("libraries");
        add(p,title(returnToGallery?"Switch library":"Manage libraries",26),10);
        add(p,label("Select a library to open it. Use the menu beside its name to manage it.",14,MUTED),6);
        if(!returnToGallery)addLibraryActions(p);
        entries.sort(Comparator.comparing(c->!c.local()));
        boolean heading=false;
        for(Connection entry:entries){
            if(!entry.local()&&!heading){
                heading=true;
                add(p,title("Eagle connections",19),20);
                add(p,label("Live browsing, previous downloads and pending Eagle changes.",14,MUTED),4);
            }
            boolean selected=connection.deviceId.equals(entry.deviceId);
            String name=entry.displayName();
            LinearLayout card=homeCard();
            LinearLayout row=new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            Button choose=button(name,false,()->switchLibrary(entry));
            choose.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            choose.setTextSize(18);
            choose.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
            choose.setPadding(0,0,dp(6),0);
            choose.setContentDescription((selected?"Selected library: ":"Switch to ")+(entry.local()?"":"Eagle connection: ")+name);
            choose.setSelected(selected);
            row.addView(choose,new LinearLayout.LayoutParams(0,-2,1));
            ImageButton more=toolbarButton(R.drawable.ic_more,"Manage "+name);
            more.setOnClickListener(v->libraryOptions(v,entry));
            row.addView(more,new LinearLayout.LayoutParams(dp(48),dp(48)));
            add(card,row,0);
            String prefix="sync."+entry.deviceId+".";
            long media=syncPrefs().getLong(prefix+"lastMediaSuccess",0);
            long last=Math.max(media,syncPrefs().getLong(prefix+"lastMetadataSuccess",0));
            boolean live=selected&&online&&!authInvalid;
            boolean local=selected?offlineAvailable():syncPrefs().getBoolean(prefix+"hasOffline",false);
            String state=entry.local()?"On this device":live?"Live":local?"Offline":"Unavailable";
            String detail=entry.local()?"":entry.disconnected?"  ·  Disconnected":selected&&authInvalid?"  ·  Check Eagle or pairing":"";
            add(card,label((selected?"Selected  ·  ":"")+state+detail,14,live?0xff83dbb3:selected?BLUE:MUTED),0);
            for(Connection other:entries){
                if(other!=entry&&other.displayName().equalsIgnoreCase(name)){
                    add(card,label(entry.base+"  ·  "+String.format(Locale.ROOT,"%08X",entry.deviceId.hashCode()),13,MUTED),4);
                    break;
                }
            }
            if(last>0)add(card,label("Last sync  "+java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM,java.text.DateFormat.SHORT,Locale.ENGLISH).format(new Date(last)),13,MUTED),6);
            if(selected){
                GradientDrawable border=rounded(0xff1e2b42,16);
                border.setStroke(dp(1),BLUE);card.setBackground(border);
            }
            choose.setBackgroundColor(Color.TRANSPARENT);
            // Keep the generous touch target without announcing a second unnamed action.
            card.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            card.setOnClickListener(v->switchLibrary(entry));
            card.setFocusable(false);
            add(p,card,12);
        }
        if(returnToGallery){
            add(p,title("Manage libraries",19),20);
            addLibraryActions(p);
        }
        add(p,button("Back",false,this::leaveLibraries),16);
    }
    private void addLibraryActions(LinearLayout p){
        add(p,button("Create library",true,()->deviceLibraries.create(null)),14);
        add(p,button("Connect Eagle",false,this::addLibrary),8);
        add(p,button("Restore backup",false,deviceLibraries::restore),8);
    }
    private void libraryOptions(View anchor,Connection entry){
        PopupMenu menu=new PopupMenu(this,anchor);
        boolean active=connection!=null&&connection.deviceId.equals(entry.deviceId);
        menu.getMenu().add(0,4,0,(active?"":"Switch to ")+(entry.local()?"Library & backup":"Connection & device pairing"));
        menu.getMenu().add(0,1,1,"Rename on this device");
        if(!entry.local())menu.getMenu().add(0,2,1,"Connection details");
        if(!entry.disconnected)menu.getMenu().add(0,3,2,"Disconnect");
        menu.setOnMenuItemClickListener(item->{
            if(item.getItemId()==4){
                if(!"libraries".equals(screen)||!readyForChange())return true;
                if(!entry.deviceId.equals(connection.deviceId)){
                    try{activateLibrary(store.select(entry.deviceId));}
                    catch(Exception e){libraryError();return true;}
                }else openLibraryOptions();
                optionsFromPicker=true;
                return true;
            }
            if(item.getItemId()==1){
                EditText input=edit("Default library name",entry.label);
                input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(80)});
                new AlertDialog.Builder(this).setTitle("Local display name").setMessage("Leave blank to use the original name. Eagle is unchanged.")
                    .setView(input).setNegativeButton("Cancel",null).setPositiveButton("Save",(d,w)->{
                        try{
                            Connection updated=store.rename(entry.deviceId,input.getText().toString().trim());
                            if(connection.deviceId.equals(entry.deviceId)){
                                connection.label=updated.label;
                                previousNativeState="";
                                if(viewerName!=null)viewerName.setText(connection.displayName());
                            }
                            showLibraries();
                        }catch(Exception e){libraryError();}
                    }).show();
            }else if(item.getItemId()==2){
                String original=entry.libraryName.isEmpty()?"":entry.libraryName+"\n";
                new AlertDialog.Builder(this).setTitle(entry.displayName()).setMessage(original+entry.base+
                    (entry.disconnected?"\nOffline only":"")).setPositiveButton("Close",null).show();
            }else confirmDisconnect(entry);
            return true;
        });
        menu.show();
    }
    private void confirmDisconnect(Connection entry){
        new AlertDialog.Builder(this).setTitle("Disconnect "+entry.displayName()+"?")
            .setMessage("Remove live access on this device. Downloads, local Trash and pending edits stay in this offline library. Pairing again creates a separate library and does not send the old edits.")
            .setNegativeButton("Cancel",null).setPositiveButton("Disconnect",(d,w)->{
                if(!readyForChange())return;
                try{
                    Connection saved=store.disconnect(entry.deviceId);
                    if(connection.deviceId.equals(entry.deviceId))activateLibrary(saved);
                    else showLibraries();
                }catch(Exception e){libraryError();}
            }).show();
    }
    private void recordOfflineState(){
        if(connection==null||!offlineReady)return;
        OfflineStore.Snapshot snapshot=offlineStore==null?null:offlineStore.current;
        SharedPreferences.Editor prefs=syncPrefs().edit().putBoolean(prefsKey("hasOffline"),snapshot!=null);
        if(snapshot!=null&&snapshot.time>0)prefs.putLong(prefsKey("lastMediaSuccess"),snapshot.time);
        prefs.apply();
    }
    private void pair(String raw,String name){
        if(pairing||!readyForChange())return;
        final Connection.Pair code;
        try{code=Connection.Pair.parse(raw);}catch(Exception e){showPair(e.getMessage()==null?"Invalid QR code.":e.getMessage());return;}
        pairing=true;int id=++pairAttempt;LinearLayout p=page("pairing");add(p,title("Pairing device …",24),18);add(p,label(code.base,15,MUTED),12);
        network.execute(()->{
            try{
                Connection c=Connection.pair(code,name);
                ui.post(()->{if(id!=pairAttempt||destroyed)return;try{
                    if(pairingForImport!=null&&standalone()){
                        boolean readOnly=pairingForImport;
                        store.attachSource(c,connection);
                        pairingForImport=null;
                        pairing=false;
                        showConnection("");
                        new LinkScreen(deviceLibraries).continueWith(c,readOnly);
                        return;
                    }
                    store.save(c);
                    if(!upgradeLibraries(false))activateLibrary(c);
                }catch(Exception e){pairing=false;showPair("Could not save pairing. Generate a new QR code.");}});
            }catch(Exception e){ui.post(()->{if(id==pairAttempt&&!destroyed){pairing=false;showPair(e instanceof Connection.HttpError?e.getMessage():"PC is unreachable. Check Wi-Fi and the service, and generate a new QR code if needed.");}});}
        });
    }
    private void invalidPairing(){
        openAfterSwitch=null;
        boolean first=!authInvalid;authInvalid=true;online=false;schedule.offline();
        if(syncCancel!=null)syncCancel.cancel();if(metadataCancel!=null)metadataCancel.cancel();
        if(!offlineReady){if("viewer".equals(screen))updateViewerBar();return;}
        // A 401 can mean that Eagle now serves a different library. Never
        // discard a pairing, pending journal or permissions for another scope.
        syncMessage="Live access unavailable. Check your active library and pairing in Eagle.";
        if(!offlineView&&viewer!=null){
            boolean visible="viewer".equals(screen);
            disposeViewer();
            if(visible){if(offlineAvailable())showOfflineViewer();else showConnection(syncMessage);}
        }
        else if("viewer".equals(screen))updateViewerBar();
        else if(first&&"sync".equals(screen))showSyncScreen();
        if("connection".equals(screen)&&first)showConnection(syncMessage);
        if("libraries".equals(screen)&&first)showLibraries();
    }
    private void check(boolean manual){
        if(connection==null||connection.disconnected||pairing||checking||destroyed||addingLibrary())return;
        Connection c=connection;int id=generation;checking=true;
        if(manual&&"connection".equals(screen))showConnection("Checking connection …");
        network.execute(()->{
            Exception failure=null;JSONObject capabilities=null;try{capabilities=c.check();}catch(Exception e){failure=e;}
            final Exception err=failure;final JSONObject caps=capabilities;
            ui.post(()->{
                if(!currentLibrary(c,id))return;checking=false;
                if(err instanceof Connection.HttpError&&(((Connection.HttpError)err).status==401||((Connection.HttpError)err).status==409)){invalidPairing();return;}
                boolean was=online;online=err==null;
                if(online){
                    boolean firstIdentity=c.libraryId.isEmpty()&&caps.has("libraryId");
                    try{store.rememberStatus(c,caps);}
                    catch(Exception failureToPersist){invalidPairing();libraryError();return;}
                    authInvalid=false;
                    if(viewerName!=null)viewerName.setText(c.displayName());
                    importSupported=Boolean.TRUE.equals(caps.opt("importSupported"));
                    boolean priorEditing=editingAllowed;metadataSupported=caps!=null&&caps.optBoolean("metadataSync");tagCatalogSupported=caps!=null&&caps.optBoolean("tagCatalog");tagOrganizationSupported=caps!=null&&caps.optBoolean("tagOrganization");
                    editingAllowed=caps!=null&&caps.optBoolean("metadataEditing");if(priorEditing!=editingAllowed)schedule.edited();
                    syncPrefs().edit().putBoolean(prefsKey("editingAllowed"),editingAllowed).apply();
                    if(!was){autoAttempted=false;schedule.edited();}
                    schedule.online();
                    finishLibrarySelection(c);
                    if("connection".equals(screen)&&(!was||manual||firstIdentity||priorEditing!=editingAllowed))showConnection("Connected.");
                    else if("viewer".equals(screen)){updateViewerBar();if(!offlineView&&retryPage)loadViewer();}
                    else if("sync".equals(screen)&&(!was||priorEditing!=editingAllowed)&&!syncing&&!metadataBusy)showSyncScreen();
                    if("libraries".equals(screen)&&(!was||firstIdentity))showLibraries();
                    runMetadataSync(false);maybeAutoSync();
                }else {
                    schedule.offline();if(was)autoAttempted=false;
                    finishLibrarySelection(c);
                    if(was&&"libraries".equals(screen))showLibraries();
                    if("viewer".equals(screen)){
                        if(!offlineView&&offlineAvailable()){showOfflineViewer();}
                        else if(!offlineView){retryPage=true;if(customView!=null||nativeFocus)endFullscreen();updateViewerBar();}
                    }else if("connection".equals(screen)){
                        if(was||manual)showConnection("PC is unreachable. Retrying automatically.");
                    }else if("sync".equals(screen)&&was&&!syncing)showSyncScreen();
                }
            });
        });
    }
    private boolean liveOrigin(Uri u,Connection c){
        return c!=null&&"http".equals(u.getScheme())&&u.getUserInfo()==null&&c.base.equals("http://"+u.getHost()+":"+u.getPort());
    }
    private void updateViewerBar(){
        if(syncBadge!=null)syncBadge.render();
        if(statusLabel==null)return;
        String t=standalone()?"On this device":offlineView?(authInvalid?"Offline · Live unavailable":offlineStore!=null&&displayedSnapshot!=offlineStore.current&&!OfflineStore.sameMedia(displayedSnapshot,offlineStore.current)?"Offline · Update ready":online?"Offline · PC reachable":"Offline library"):(online?"● Connected":"○ Disconnected");
        if(syncing)t="↻ Sync "+(progressTotal>0?progressDone+"/"+progressTotal:"…");else if(metadataBusy)t="↻ Syncing changes";else if(pendingCount()>0)t+=" · "+pendingCount()+" pending";
        statusLabel.setText(t);statusLabel.setTextColor(syncing?BLUE:online&&!offlineView?0xff8de2b5:offlineView?BLUE:MUTED);pushStatus();
    }
    private ImageButton toolbarButton(int resource,String description){
        ImageButton btn=new ImageButton(this);btn.setImageResource(resource);btn.setColorFilter(TEXT);btn.setScaleType(ImageView.ScaleType.CENTER);btn.setContentDescription(description);
        android.util.TypedValue value=new android.util.TypedValue();getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless,value,true);if(value.resourceId!=0)btn.setBackgroundResource(value.resourceId);
        return btn;
    }
    private void viewerCommand(String js){
        if(web==null||connection==null||!"viewer".equals(screen)||web.getUrl()==null)return;
        Uri u=Uri.parse(web.getUrl());if(offlineView?OfflineResources.matches(u,OfflineResources.origin(connection.deviceId)):liveOrigin(u,connection))web.evaluateJavascript(js,null);
    }
    private void openLibraryOptions(){
        if(standalone())openLocalActions();
        else showConnection(online?"Paired device":"PC is unreachable.");
    }
    private void openLocalActions(){
        returnFromLocalActions="viewer".equals(screen);
        showConnection("");
    }
    private void showViewerMenu(View anchor){
        PopupMenu popup=new PopupMenu(this,anchor);
        popup.getMenu().add(0,1,0,"Refresh library");
        popup.getMenu().add(0,2,1,"Sync"+(editJournal!=null&&editJournal.count()>0?" · "+editJournal.count()+" pending":""));
        if(!standalone())popup.getMenu().add(0,3,2,offlineView?"Live library":"Offline library").setEnabled(offlineView?online:offlineAvailable());
        popup.getMenu().add(0,4,3,standalone()?"Library & backup":"Connection & device pairing");
        popup.getMenu().add(0,6,3,"Import").setEnabled(offlineReady&&!syncing&&!metadataBusy);
        popup.getMenu().add(0,5,4,update!=null?"Software updates · available":"Software updates");
        popup.setOnMenuItemClickListener(item->{switch(item.getItemId()){
            case 1:if(offlineView&&offlineStore!=null&&displayedSnapshot!=offlineStore.current)showOfflineViewer();else if(!offlineView&&!online)check(true);else viewerCommand("window.eagleMobileRefreshLibrary&&window.eagleMobileRefreshLibrary()");return true;
            case 2:syncReturn="viewer";showSyncScreen();return true;
            case 3:if(offlineView)showLiveViewer();else showOfflineViewer();return true;
            case 5:openUpdates();return true;
            case 6:showImports();return true;
            case 4:
                openLibraryOptions();
                return true;
            default:return false;
        }});popup.show();
    }
    private void initViewer(){
        final boolean local=offlineView;
        final Connection bound=connection;
        final OfflineStore localStore=local?offlineStore:null;
        final OfflineStore.Snapshot localSnapshot=local&&localStore!=null?localStore.current:null;
        final String origin=local&&bound!=null?OfflineResources.origin(bound.deviceId):null;
        displayedSnapshot=localSnapshot;
        viewer=new LinearLayout(this);viewer.setOrientation(LinearLayout.VERTICAL);viewer.setBackgroundColor(BG);
        LinearLayout bar=new LinearLayout(this);nativeBar=bar;bar.setGravity(Gravity.CENTER_VERTICAL);bar.setPadding(dp(10),0,dp(6),0);bar.setBackgroundColor(PANEL);
        ImageView mark=new ImageView(this);mark.setImageResource(R.drawable.app_icon);mark.setScaleType(ImageView.ScaleType.CENTER_INSIDE);mark.setPadding(dp(5),dp(5),dp(5),dp(5));mark.setContentDescription("All media");mark.setFocusable(true);mark.setOnClickListener(v->viewerCommand("window.eagleMobileHome&&window.eagleMobileHome()"));bar.addView(mark,new LinearLayout.LayoutParams(dp(44),dp(48)));
        LinearLayout identity=new LinearLayout(this);identity.setOrientation(LinearLayout.VERTICAL);identity.setGravity(Gravity.CENTER_VERTICAL);identity.setPadding(dp(9),0,dp(3),0);
        TextView name=title(bound.displayName(),15);viewerName=name;
        identity.setClickable(true);identity.setFocusable(true);identity.setContentDescription("Manage libraries");identity.setOnClickListener(v->showLibraries());name.setSingleLine(true);name.setEllipsize(android.text.TextUtils.TruncateAt.END);identity.addView(name);
        statusLabel=label("Connected",11,BLUE);statusLabel.setSingleLine(true);statusLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);identity.addView(statusLabel);
        bar.addView(identity,new LinearLayout.LayoutParams(0,dp(54),1));
        syncBadge=new SyncBadge();bar.addView(syncBadge,new LinearLayout.LayoutParams(dp(48),dp(48)));
        ImageButton settings=toolbarButton(R.drawable.ic_settings,"Settings");settings.setOnClickListener(v->viewerCommand("window.eagleMobileOpenSettings&&window.eagleMobileOpenSettings()"));bar.addView(settings,new LinearLayout.LayoutParams(dp(46),dp(48)));
        ImageButton menu=toolbarButton(R.drawable.ic_more,"App menu");menu.setOnClickListener(this::showViewerMenu);bar.addView(menu,new LinearLayout.LayoutParams(dp(46),dp(48)));
        viewer.addView(bar,new LinearLayout.LayoutParams(-1,dp(56)));
        webSlot=new FrameLayout(this);webSlot.setBackgroundColor(Color.BLACK);viewer.addView(webSlot,new LinearLayout.LayoutParams(-1,0,1));
        if(BuildConfig.DEBUG)android.util.Log.i("WingShelfViewer","Creating WebView");
        web=new WebView(this);web.setBackgroundColor(BG);webSlot.addView(web,new FrameLayout.LayoutParams(-1,-1));
        WebSettings w=web.getSettings();w.setJavaScriptEnabled(true);w.setDomStorageEnabled(true);w.setAllowFileAccess(false);w.setAllowContentAccess(false);w.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);w.setMediaPlaybackRequiresUserGesture(false);w.setSupportZoom(false);w.setBuiltInZoomControls(false);w.setDisplayZoomControls(false);w.setCacheMode(WebSettings.LOAD_NO_CACHE);
        CookieManager.getInstance().setAcceptCookie(true);CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        final WebView hosted=web;
        final NativeVideo playback=videoPlayer=new NativeVideo(webSlot,hosted,bound,localStore,localSnapshot,
                ()->hosted==web&&bound==connection&&foreground&&!destroyed&&"viewer".equals(screen)
                        &&(local||!authInvalid));
        web.setWebViewClient(new WebViewClient(){
            private volatile boolean trustedViewer;
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest request){
                if(v!=web||connection!=bound)return true;
                Uri u=request.getUrl();
                if("eaglemobile".equals(u.getScheme())&&"viewer".equals(u.getHost())&&"/feed-music".equals(u.getPath())){
                    if(trustedViewer&&nativeFocus&&request.isForMainFrame()&&request.hasGesture()
                            &&v.getUrl()!=null&&(local?OfflineResources.matches(Uri.parse(v.getUrl()),origin):liveOrigin(Uri.parse(v.getUrl()),bound)))
                        playback.music.show();
                    return true;
                }
                // UI-only capability. No JavaScript bridge exposing filesystem,
                // installation, credentials or other privileged functions.
                if("eaglemobile".equals(u.getScheme())&&"viewer".equals(u.getHost())&&("/focus/on".equals(u.getPath())||"/focus/off".equals(u.getPath()))){
                    if(request.isForMainFrame()&&v==web&&"viewer".equals(screen)&&v.getUrl()!=null&&(local?OfflineResources.matches(Uri.parse(v.getUrl()),origin):liveOrigin(Uri.parse(v.getUrl()),bound)))setNativeFocus("/focus/on".equals(u.getPath()));
                    return true;
                }
                if("eaglemobile".equals(u.getScheme())&&"viewer".equals(u.getHost())&&Arrays.asList("/wake/on","/wake/off","/haptic").contains(u.getPath())){
                    if(request.isForMainFrame()&&v==web&&"viewer".equals(screen)&&v.getUrl()!=null&&(local?OfflineResources.matches(Uri.parse(v.getUrl()),origin):liveOrigin(Uri.parse(v.getUrl()),bound))){
                        if("/haptic".equals(u.getPath())){
                            boolean accepted=foreground&&request.hasGesture()
                                    &&v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                            if("test".equals(u.getQuery()))v.evaluateJavascript(
                                    "window.eagleMobileHapticResult&&window.eagleMobileHapticResult("+accepted+")",null);
                        }
                        else v.setKeepScreenOn(foreground&&"/wake/on".equals(u.getPath()));
                    }return true;
                }
                if("eaglemobile".equals(u.getScheme())&&"viewer".equals(u.getHost())&&"/action".equals(u.getPath())){
                    if(request.isForMainFrame()&&request.hasGesture()&&v==web&&"viewer".equals(screen)&&v.getUrl()!=null&&(local?OfflineResources.matches(Uri.parse(v.getUrl()),origin):liveOrigin(Uri.parse(v.getUrl()),bound))){
                        v.evaluateJavascript("window.eagleMobileTakeAction&&window.eagleMobileTakeAction()",result->{if(v==web&&"viewer".equals(screen))handleNativeAction(result);});
                    }return true;
                }
                if(local?OfflineResources.matches(u,origin):liveOrigin(u,bound))return false;
                if(request.isForMainFrame()&&request.hasGesture()&&u.getHost()!=null&&!u.getHost().endsWith(".eagle.invalid")&&("https".equals(u.getScheme())||"http".equals(u.getScheme())))try{startActivity(new Intent(Intent.ACTION_VIEW,u));}catch(Exception ignored){}
                return true;
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
                if(connection!=bound)return OfflineResources.error(403,"Blocked");
                boolean same=local?OfflineResources.matches(r.getUrl(),origin):liveOrigin(r.getUrl(),bound);
                String path=r.getUrl().getPath();
                if(INSIGHTS_PATH.equals(path)||path!=null&&path.startsWith(EMBEDDED_PATH)){
                    if(!same||v!=web||!trustedViewer||r.isForMainFrame()||!"viewer".equals(screen))
                        return OfflineResources.error(403,"Blocked");
                    if(!"GET".equals(r.getMethod()))return OfflineResources.error(405,"Read only");
                    JSONObject result=INSIGHTS_PATH.equals(path)?libraryInsights(bound,localSnapshot,local)
                            :embeddedMetadata(bound,localSnapshot,local,path.substring(EMBEDDED_PATH.length()));
                    return OfflineResources.jsonResult(v==web&&trustedViewer&&bound==connection&&"viewer".equals(screen)?result:null);
                }
                if(same&&r.getUrl().getPath()!=null&&(r.getUrl().getPath().equals("/api/trash")||r.getUrl().getPath().startsWith("/api/trash/")))return trashResource(bound,r);
                if(same&&!local&&r.getUrl().getPath()!=null&&(r.getUrl().getPath().equals("/__eagle_mobile/restored")||r.getUrl().getPath().startsWith("/__eagle_mobile/restored/")))return restoredResource(bound,r);
                if(same&&"/__eagle_mobile/status".equals(r.getUrl().getPath())&&"GET".equals(r.getMethod()))return nativeStatus(bound,local?localSnapshot:null,local);
                if(same&&"/__eagle_mobile/organization".equals(r.getUrl().getPath())&&"GET".equals(r.getMethod()))return nativeOrganization(bound,"1".equals(r.getUrl().getQueryParameter("refresh")));
                if(same&&"/__eagle_mobile/tags".equals(r.getUrl().getPath())&&"GET".equals(r.getMethod()))return nativeTags(bound);
                if(same&&r.getUrl().getPath()!=null&&r.getUrl().getPath().startsWith("/__eagle_mobile/frame/")&&"GET".equals(r.getMethod())){
                    String id=r.getUrl().getPath().substring("/__eagle_mobile/frame/".length());
                    if(bound==null||connection!=bound||!OfflineStore.id(id))return OfflineResources.error(403,"Blocked");
                    // Local snapshots are the only source in offline mode; online
                    // requests are checked by the paired server on every cache hit.
                    return videoFrames.serve(bound,local?localStore:null,local?localSnapshot:null,id,local,()->connection==bound);
                }
                if(local&&OfflineResources.matches(r.getUrl(),origin)){
                    OfflineStore.Snapshot active=localStore==null?null:localStore.current;
                    return OfflineResources.serve(getAssets(),localStore,"/api/offline/snapshot".equals(r.getUrl().getPath())&&OfflineStore.sameMedia(localSnapshot,active)?active:localSnapshot,r);
                }
                if(!local&&liveOrigin(r.getUrl(),bound))return null;
                return new WebResourceResponse("text/plain","utf-8",403,"Blocked",Collections.emptyMap(),new java.io.ByteArrayInputStream(new byte[0]));
            }
            @Override public void onPageStarted(WebView v,String url,android.graphics.Bitmap favicon){
                playback.detach();
                Uri page=Uri.parse(url);
                trustedViewer=v==web&&bound==connection&&"/".equals(page.getPath())
                        &&(local?OfflineResources.matches(page,origin):liveOrigin(page,bound));
                if(v==web){v.setKeepScreenOn(false);if(nativeFocus)setNativeFocus(false);}
            }
            @Override public void onPageFinished(WebView v,String url){if(v==web&&trustedViewer&&bound==connection&&"/".equals(Uri.parse(url).getPath())&&(local?OfflineResources.matches(Uri.parse(url),origin):liveOrigin(Uri.parse(url),bound))){playback.attach(local?origin:bound.base);v.evaluateJavascript("window.eagleMobileNativeFocus=function(on){location.href='eaglemobile://viewer/focus/'+(on?'on':'off')};window.eagleMobileNativeWake=function(on){location.href='eaglemobile://viewer/wake/'+(on?'on':'off')};window.eagleMobileNativeHaptic=function(test){location.href='eaglemobile://viewer/haptic'+(test?'?test':'')}",null);publishOrientation(getResources().getConfiguration());previousNativeState="";pushStatus();}}
            @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError e){if(!local&&v==web&&r.isForMainFrame()){retryPage=true;online=false;updateViewerBar();if(offlineAvailable())ui.post(()->{if(v==web&&!offlineView&&!online)showOfflineViewer();});}}
            @Override public void onReceivedHttpError(WebView v,WebResourceRequest r,WebResourceResponse e){if(!local&&v==web&&e.getStatusCode()==401){ui.post(()->{if(v==web&&bound==connection)check(false);});}}
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public void onShowCustomView(View view,CustomViewCallback callback){
                if(connection!=bound||customView!=null||nativeFocus||!"viewer".equals(screen)){callback.onCustomViewHidden();return;}
                customView=view;customCallback=callback;root.addView(view,new FrameLayout.LayoutParams(-1,-1));viewer.setVisibility(View.GONE);fullscreenFlags(true);
            }
            @Override public void onHideCustomView(){if(connection==bound)endFullscreen();}
        });
    }
    private void showLiveViewer(){if(!online){showConnection("PC is unreachable.");return;}if(offlineView){disposeViewer();offlineView=false;}showViewer();}
    private void showOfflineViewer(){
        if(!offlineAvailable()){showConnection("No offline copy yet.");return;}
        if(openingGif!=null||!offlineView||displayedSnapshot!=offlineStore.current&&!OfflineStore.sameMedia(displayedSnapshot,offlineStore.current)){
            boolean replaced=displayedSnapshot!=null;disposeViewer();offlineView=true;
            if(replaced&&!syncing){OfflineStore off=offlineStore;syncExecutor.execute(()->off.prune(null));}
        }
        showViewer();
    }
    private void showViewer(){
        openAfterSwitch=null;returnFromLocalActions=false;optionsFromPicker=false;
        if(connection==null){showPair("");return;}
        releaseCamera();screen="viewer";if(viewer==null)initViewer();root.removeAllViews();root.addView(viewer,new FrameLayout.LayoutParams(-1,-1));web.onResume();web.evaluateJavascript("window.eagleMobilePlaybackActive&&window.eagleMobilePlaybackActive(true)",null);updateViewerBar();
        if(!offlineView&&refreshImportedMedia){
            refreshImportedMedia=false;
            if(loaded&&!retryPage)viewerCommand("window.eagleMobileMetadataChanged&&window.eagleMobileMetadataChanged()");
        }
        if(!loaded||retryPage)loadViewer();
    }
    private void loadViewer(){
        if(connection==null||web==null)return;Connection c=connection;int id=generation;WebView currentWeb=web;
        retryPage=false;loaded=true;
        if(offlineView){currentWeb.loadUrl(OfflineResources.origin(c.deviceId)+"/?native=1"+
                (c.local()&&openingGif!=null?"#saved-gif="+openingGif:""));return;}
        CookieManager.getInstance().setCookie(c.base,"eagle_device="+c.token+"; Path=/; HttpOnly; SameSite=Strict",ok->{
            if(id!=generation||destroyed||web!=currentWeb)return;
            if(!ok){loaded=false;showConnection("Could not establish secure app access. Reconnect.");return;}
            currentWeb.loadUrl(c.base+"/?native=1");
        });
    }
    private boolean localNetwork(){
        try{ConnectivityManager manager=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
            for(Network n:manager.getAllNetworks()){NetworkCapabilities cap=manager.getNetworkCapabilities(n);if(cap!=null&&(cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||cap.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)))return true;}
        }catch(Exception ignored){}return false;
    }
    private SharedPreferences updatePrefs(){return getSharedPreferences("software-updates",MODE_PRIVATE);}
    private String releaseChannel(){return "beta".equals(updatePrefs().getString("channel","stable"))?"beta":"stable";}
    private void openUpdates(){updatesReturn=screen;showUpdates();if(update==null)checkUpdate(true);}
    private boolean updateAdvanced=false;
    private LinearLayout versionCard(String heading,String value,boolean candidate){
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(13),dp(14),dp(13),dp(14));card.setBackground(rounded(candidate?0xff1d3554:PANEL,12));
        card.addView(label(heading,12,MUTED));TextView v=label(value,27,candidate?BLUE:TEXT);v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);add(card,v,5);return card;
    }
    private void showUpdates(){
        LinearLayout p=page("updates");
        add(p,title("Software updates",28),12);
        add(p,label(releaseChannel().equals("beta")?"Beta channel":"Stable channel",13,BLUE),5);
        LinearLayout versions=new LinearLayout(this);versions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams left=new LinearLayout.LayoutParams(0,-2,1);left.rightMargin=dp(8);
        versions.addView(versionCard("Installed version",BuildConfig.VERSION_NAME,false),left);
        versions.addView(versionCard("Available version",update!=null?update.version:updateMessage.startsWith("No newer")?"Up to date":"—",true),new LinearLayout.LayoutParams(0,-2,1));add(p,versions,18);
        add(p,label(updateMessage.isEmpty()?"Check for new versions.":updateMessage,15,TEXT),14);
        if(updateBusy){ProgressBar progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setIndeterminate(true);add(p,progress,8);}
        long last=updatePrefs().getLong("checked."+releaseChannel(),0);
        add(p,label("Last check: "+(last==0?"Never":new Date(last).toString()),12,MUTED),4);
        if(update!=null){
            Button install=button("Download & install",true,this::installUpdate);
            install.setEnabled(!updateBusy&&(update.githubAsset>0||online&&localNetwork()));add(p,install,16);
        }
        Button check=button("Check for updates",update==null,()->checkUpdate(true));check.setEnabled(!updateBusy);add(p,check,10);
        LinearLayout notes=new LinearLayout(this);notes.setOrientation(LinearLayout.VERTICAL);notes.setPadding(dp(16),dp(16),dp(16),dp(16));notes.setBackground(rounded(PANEL,12));
        add(notes,title("What's new in "+(update!=null?update.version:BuildConfig.VERSION_NAME),19),0);
        add(notes,label(update!=null?update.notes:"Open saved Eagle media in a local library, paste images and links under Add media, play videos with the new Android player and step through GIFs. Check originals in Library Insights or run Media diagnostics under Playback.\nOptional manual Eagle sync includes a folder comparison, per-item approval and field conflicts. Update Android and WingShelf Connect together. No automatic deletion propagation.\nExperimental Eagle transfers: keep the target library open on the PC until completion. A switch during a native import can leave the destination uncertain. Real Eagle acceptance is pending. Start with disposable media.",15,TEXT),10);
        if(update!=null)add(notes,label("Signature verified · "+(update.githubAsset>0?"GitHub":"Paired PC"),12,BLUE),10);add(p,notes,20);
        add(p,button("Full version history ↗",false,()->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/Tintos-ui/WingShelf/releases")));}catch(Exception ignored){}}),10);
        add(p,button((updateAdvanced?"Hide":"Show")+" advanced update settings",false,()->{updateAdvanced=!updateAdvanced;showUpdates();}),16);
        if(updateAdvanced){
            Button channel=button(releaseChannel().equals("beta")?"Release channel: Beta":"Release channel: Stable",false,()->new AlertDialog.Builder(this).setTitle("Release channel")
                .setSingleChoiceItems(new String[]{"Stable","Beta · includes previews"},releaseChannel().equals("beta")?1:0,(d,w)->{
                    String next=w==1?"beta":"stable";d.dismiss();
                    if(!next.equals(releaseChannel())){updatePrefs().edit().putString("channel",next).apply();update=null;notifiedVersion="";updateMessage="";checkUpdate(true);}
                }).setNegativeButton("Cancel",null).show());
            channel.setEnabled(!updateBusy);add(p,channel,6);
            Button local=button("Check paired PC",false,this::checkLocalUpdate);local.setEnabled(online&&!updateBusy&&localNetwork());add(p,local,8);
            add(p,label("Checks automatically every six hours while the app is open. Downloads and installations require your confirmation.",13,MUTED),8);
        }
        add(p,button("Back",false,()->onBackPressed()),16);
    }
    private void checkUpdate(boolean manual){
        if(updateBusy||destroyed||!foreground)return;
        final String channel=releaseChannel();
        long now=System.currentTimeMillis(),last=updatePrefs().getLong("checked."+channel,0);
        if(!manual&&now>=last&&now-last<UPDATE_INTERVAL)return;
        updatePrefs().edit().putLong("checked."+channel,now).apply();
        runUpdateCheck(null,channel,manual);
    }
    private void checkLocalUpdate(){
        if(connection==null||!online||!localNetwork()||updateBusy)return;
        runUpdateCheck(connection,releaseChannel(),true);
    }
    private void runUpdateCheck(final Connection c,final String channel,boolean manual){
        updateBusy=true;
        if(manual||"updates".equals(screen)){updateMessage="Looking for a signed update …";if("updates".equals(screen))showUpdates();}
        updateExecutor.execute(()->{
            UpdateClient found=null;String error="";
            try{
                found=c==null?UpdateClient.checkGitHub(this,channel):UpdateClient.check(this,c);
                if(found!=null&&"stable".equals(channel)&&"beta".equals(found.channel))found=null;
            }catch(Exception e){error=e.getMessage()==null?"Could not check for updates.":e.getMessage();}
            final UpdateClient result=found;final String fail=error;
            ui.post(()->{updateBusy=false;if(destroyed)return;
                if(c!=null&&connection!=c)return;
                update=result;updateMessage=fail.isEmpty()?(result==null?"No newer compatible update available.":"Signature verified. Update available."):fail;
                if(result!=null&&!result.version.equals(notifiedVersion)&&foreground){notifiedVersion=result.version;Toast.makeText(this,"WingShelf "+result.version+" available",Toast.LENGTH_LONG).show();}
                if("updates".equals(screen))showUpdates();else if("connection".equals(screen))showConnection("");
            });
        });
    }
    private void installUpdate(){
        if(update==null||updateBusy||update.githubAsset==0&&(connection==null||!online||!localNetwork()))return;
        if(!getPackageManager().canRequestPackageInstalls()){
            updateMessage="Allow installation from this app, then return here. Android requires separate installation confirmation.";
            showUpdates();try{startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));}catch(Exception e){updateMessage="Could not open installation permissions.";showUpdates();}return;
        }
        final UpdateClient item=update;final Connection c=connection;updateBusy=true;updateMessage="Downloading and verifying APK …";showUpdates();
        updateExecutor.execute(()->{
            File file=null;String error="";try{file=item.download(this,c);}catch(Exception e){error=e.getMessage()==null?"Update download failed.":e.getMessage();}
            final File result=file;final String fail=error;
            ui.post(()->{updateBusy=false;if(destroyed||item.githubAsset==0&&connection!=c||!"updates".equals(screen)||!foreground){if(result!=null)result.delete();return;}
                if(result==null){updateMessage=fail;showUpdates();return;}
                updateMessage="APK verified. Confirm the update in Android.";showUpdates();
                try{Uri uri=Uri.parse("content://"+getPackageName()+".update/verified.apk");Intent i=new Intent(Intent.ACTION_VIEW);i.setDataAndType(uri,"application/vnd.android.package-archive");i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);i.setClipData(ClipData.newRawUri("APK",uri));startActivity(i);}
                catch(Exception e){updateMessage="Could not open the Android installer.";showUpdates();}
            });
        });
    }
    private boolean canEdit(){return editJournal!=null&&editingAllowed&&!authInvalid;}
    private String editMessage="";
    private boolean addingLibrary(){
        return "pair".equals(screen)||"pairing".equals(screen)||"scan".equals(screen);
    }
    private void runMetadataSync(boolean manual){runSync(manual,false);}
    private void runSync(boolean manual,boolean combined){
        if(imports!=null||pendingShare!=null||pickerScope!=null)return;
        if(addingLibrary()||"libraries".equals(screen))return;
        if(!foreground||!online||!metadataSupported||connection==null||editJournal==null||metadataBusy||syncing||catalogLoading||!localNetwork()||"edit".equals(screen)||"edit-loading".equals(screen)||"conflict".equals(screen)||"changes".equals(screen))return;
        long now=SystemClock.elapsedRealtime();
        if(!manual&&!schedule.due(now))return;
        if(!combined&&editJournal.count()==0&&!offlineAvailable()&&!tagCatalogSupported){if(manual){editMessage="No pending edits or downloaded media to synchronize.";if("sync".equals(screen))showSyncScreen();}return;}
        final Connection c=connection;final EditJournal journal=editJournal;final OfflineStore off=offlineStore;final int gen=generation;final boolean write=editingAllowed;final boolean tagsSupported=tagCatalogSupported;final boolean orgSupported=tagOrganizationSupported;
        final boolean upload=combined&&manual&&supportsImport(c);
        final boolean withFiles=combined||(!manual&&autoSync);
        if(combined)readOrPersistSelection();
        final boolean hasFiles=withFiles&&hasDownloadSelection();
        schedule.started(now);syncAttention=false;syncedUntil=0;metadataBusy=true;metadataWriting=write;editMessage="Synchronizing metadata …";SyncClient.Cancel cancel=new SyncClient.Cancel();metadataCancel=cancel;
        if("sync".equals(screen))showSyncScreen();else if("connection".equals(screen))showConnection("");else updateViewerBar();
        syncExecutor.execute(()->{
            MetadataSync.Result result=null;Exception failure=null;
            ImportQueue.Counts counts=null;
            String importNotice="";
            int imported=0;
            try{
                SyncClient.WebTransport transport=new SyncClient.WebTransport(c);
                if(combined){
                    ImportQueue queue=new ImportQueue(new File(getFilesDir(),"imports"),c);
                    counts=queue.counts();
                    if(SyncPolicy.allowImports(manual,counts.confirmed>0,importLive(c),write,upload)){
                        try{
                            long[] last={0};
                            imported=ImportClient.sendConfirmed(c,queue,cancel,(sent,total)->{
                                long tick=SystemClock.elapsedRealtime();
                                if(sent<total&&tick-last[0]<180)return;
                                last[0]=tick;
                                ui.post(()->{
                                    if(!currentLibrary(c,gen)||metadataCancel!=cancel)return;
                                    editMessage="Importing · "+OfflineStore.human(sent)+" of "+OfflineStore.human(total);
                                    if("viewer".equals(screen)&&statusLabel!=null)statusLabel.setText(editMessage);
                                    if("sync".equals(screen)&&syncProgressText!=null){syncProgressText.setText(editMessage);syncProgressText.setVisibility(View.VISIBLE);}
                                });
                            });
                        }finally{counts=queue.counts();}
                    }else if(counts.confirmed>0){
                        importNotice="Imports retained. Check the connection and import permission in WingShelf Connect.";
                    }
                }
                cancel.check();
                result=MetadataSync.run(transport,journal,off,write,cancel,()->ui.post(()->{
                    if(destroyed||gen!=generation)return;
                    metadataWriting=false;previousNativeState="";pushStatus();
                }));
                if(orgSupported){try{organizationStore(c).saveCatalog(transport.get("/api/mobile/sync/organization?refresh=0",OrganizationStore.MAX,cancel));}catch(Exception ignored){}}
                if(tagsSupported&&off!=null){try{off.saveTags(transport.get("/api/mobile/sync/tags?refresh="+(off.current==null||off.current.count==0?"1":"0"),TagLibrary.MAX_BYTES,cancel).getJSONArray("tags"));}catch(Connection.HttpError e){if(e.status==401)throw e;result.warning="Tag list not refreshed: "+e.getMessage();}catch(Exception e){result.warning="Tag list not refreshed: "+e.getMessage();}}
            }catch(Exception e){failure=e;}
            final MetadataSync.Result done=result;final Exception error=failure;
            final ImportQueue.Counts queued=counts;final String notice=importNotice;final int sentImports=imported;
            ui.post(()->{
                if(destroyed||gen!=generation)return;metadataBusy=false;metadataWriting=false;metadataCancel=null;
                if(error instanceof Connection.HttpError&&((Connection.HttpError)error).status==401){invalidPairing();return;}
                if(queued!=null)updateCounts(queued);
                syncAttention=error!=null||done==null||!done.warning.isEmpty()||!notice.isEmpty()||pendingCount()>0;
                editMessage=done==null?(cancel.isCancelled()?"Sync paused. Check pending changes.":"Sync incomplete: "+(error==null?"Unknown error":error.getMessage())):"Metadata synced · "+done.sent+" sent · "+done.pulled+" updated"+(done.warning.isEmpty()?"":" · "+done.warning);
                if(!notice.isEmpty())editMessage=notice+" "+editMessage;
                if(sentImports>0)editMessage=sentImports+" imported · "+editMessage;
                if(combined&&queued!=null&&queued.attention>0)editMessage+=" · Review imports";
                if(error==null){lastMetadataSuccess=System.currentTimeMillis();syncPrefs().edit().putLong(prefsKey("lastMetadataSuccess"),lastMetadataSuccess).apply();}
                previousNativeState="";
                if(combined)refreshImportedMedia=true;
                if("viewer".equals(screen)&&!offlineView&&(combined||(done!=null&&done.sent>0))){
                    viewerCommand("window.eagleMobileMetadataChanged&&window.eagleMobileMetadataChanged()");
                    refreshImportedMedia=false;
                }
                if(off!=null){OfflineStore.Snapshot retained=displayedSnapshot;syncExecutor.execute(()->off.prune(retained));}
                if(hasFiles&&error==null&&foreground&&online&&!cancel.isCancelled()&&localNetwork()){
                    startSync(false);
                    if(syncing)return;
                }
                if(combined)syncFeedback();
                if("sync".equals(screen))showSyncScreen();
                else if("connection".equals(screen))showConnection("");
                else if("viewer".equals(screen)){
                    updateViewerBar();
                    if(combined)Toast.makeText(this,editMessage,Toast.LENGTH_LONG).show();
                }
                maybeAutoSync();
                if(continuousSync&&schedule.due(SystemClock.elapsedRealtime())&&journal.count()>0){ui.removeCallbacks(inlineSync);ui.postDelayed(inlineSync,1500);}
            });
        });
    }
    private void openEditor(String mediaId,String field){
        if(!canEdit()||!OfflineStore.id(mediaId)||metadataBusy||syncing||catalogLoading){Toast.makeText(this,"Editing unavailable. Enable editing in WingShelf Connect or wait for sync to finish.",Toast.LENGTH_LONG).show();return;}
        final Connection c=connection;final int gen=generation;final boolean local=offlineView;final OfflineStore off=offlineStore;final EditJournal journal=editJournal;
        try{
            JSONObject pending=journal.entry(mediaId);
            if(pending!=null&&pending.has("conflict")){showConflict(mediaId);return;}
        }catch(Exception e){Toast.makeText(this,"Could not read the edit queue.",Toast.LENGTH_LONG).show();return;}
        LinearLayout loading=page("edit-loading");add(loading,title("Edit media",26),12);add(loading,label("Loading media information …",15,MUTED),12);
        syncExecutor.execute(()->{
            JSONObject row=null;JSONArray folders=null;String failure="";
            try{
                if(local){
                    JSONObject doc=off==null?null:off.document();if(doc==null)throw new Exception("Offline copy unavailable.");
                    JSONArray rows=doc.getJSONArray("items");for(int i=0;i<rows.length();i++){JSONObject x=rows.getJSONObject(i);if(mediaId.equals(x.getString("id"))){row=x;break;}}
                    folders=doc.getJSONArray("folders");
                }else if(online&&localNetwork()){
                    JSONObject result=new SyncClient.WebTransport(c).post("/api/mobile/sync/edit-context",new JSONObject().put("id",mediaId),4*1024*1024,new SyncClient.Cancel());
                    row=result.getJSONObject("item");folders=result.getJSONArray("folders");
                    if(tagCatalogSupported&&off!=null&&(field==null||"tags".equals(field))){
                        try{off.saveTags(new SyncClient.WebTransport(c).get("/api/mobile/sync/tags?refresh=1",TagLibrary.MAX_BYTES,new SyncClient.Cancel()).getJSONArray("tags"));}catch(Exception ignored){}
                    }
                }
                if(row==null||!mediaId.equals(row.optString("id")))throw new Exception("Media information unavailable.");
                JSONObject pending=journal.entry(mediaId);if(pending!=null)row=EditJournal.overlay(row,pending.getJSONObject("patch"));
            }catch(Exception e){failure=e.getMessage()==null?"Could not load media.":e.getMessage();}
            final JSONObject item=row;final JSONArray choices=folders;final String error=failure;
            ui.post(()->{if(gen!=generation||destroyed||!"edit-loading".equals(screen))return;
                if(item==null||!error.isEmpty()){Toast.makeText(this,error,Toast.LENGTH_LONG).show();resumeViewer();return;}
                showEditor(mediaId,item,choices,false,null,field);
            });
        });
    }
    private EditText multiline(String hint,String value,int lines,int limit){
        EditText e=edit(hint,value);e.setSingleLine(false);e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);e.setGravity(Gravity.TOP);e.setMinLines(lines);
        // Existing longer descriptions are not truncated by opening the editor.
        e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(Math.max(limit,value.length()))});return e;
    }
    private static ArrayList<String> strings(JSONArray values){
        ArrayList<String> out=new ArrayList<>();if(values!=null)for(int i=0;i<values.length();i++)out.add(values.optString(i));return out;
    }
    private Set<String> tagPicker(LinearLayout p,JSONObject observed){
        Set<String> selected=new LinkedHashSet<>(strings(observed.optJSONArray("tags")));
        List<String> catalog=new ArrayList<>(offlineStore==null?Collections.emptyList():offlineStore.tags());
        for(String t:selected)if(!catalog.contains(t))catalog.add(t);
        if(editJournal!=null)try{JSONObject drafts=editJournal.overlays();for(Iterator<String> it=drafts.keys();it.hasNext();){JSONObject entry=drafts.optJSONObject(it.next());JSONObject patch=entry==null?null:entry.optJSONObject("patch");if(patch!=null)for(String t:strings(patch.optJSONArray("tags")))if(!catalog.contains(t))catalog.add(t);}}catch(Exception ignored){}
        add(p,label("Selected tags",14,MUTED),16);
        ChipFlow chips=new ChipFlow(this);add(p,chips,6);
        EditText search=edit("Search or create a tag…","");search.setSingleLine(true);search.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(256)});add(p,search,14);
        ChipFlow results=new ChipFlow(this);add(p,results,6);
        Runnable[] repaint=new Runnable[1];
        repaint[0]=()->{
            chips.removeAllViews();
            if(selected.isEmpty())chips.addView(label("No tags",14,MUTED));
            for(String tag:selected){Button chip=button(tag+"  ×",false,()->{selected.remove(tag);repaint[0].run();});chip.setContentDescription("Remove tag "+tag);chips.addView(chip);}
            results.removeAllViews();
            String query=search.getText().toString().trim();
            List<String> suggestions=TagLibrary.suggestions(catalog,selected,query,8);
            for(String tag:suggestions)results.addView(button("+  "+tag,false,()->{if(selected.size()<500){selected.add(tag);search.setText("");repaint[0].run();}}));
            String candidate=TagLibrary.canonical(query,catalog);
            boolean duplicate=TagLibrary.contains(selected,query);
            if(candidate==null&&!duplicate)results.addView(label("Choose an existing spelling.",13,MUTED));
            if(duplicate&&!query.isEmpty())results.addView(label("This tag is already selected.",13,MUTED));
            if(candidate!=null&&!candidate.isEmpty()&&!duplicate&&!suggestions.contains(candidate)){
                final String value=candidate;
                results.addView(button((catalog.contains(value)?"Add tag: ":"Create tag: ")+value,true,()->{if(selected.size()<500){selected.add(value);if(!catalog.contains(value))catalog.add(value);search.setText("");repaint[0].run();}}));
            }
            if(suggestions.isEmpty()&&query.isEmpty())results.addView(label("No suggestions. Type a tag to add it.",13,MUTED));
        };
        search.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){repaint[0].run();}public void afterTextChanged(android.text.Editable e){}});
        repaint[0].run();return selected;
    }
    private void showEditor(String mediaId,JSONObject observed,JSONArray availableFolders,boolean resolving,JSONObject desktop,String field){
        String heading=field==null?"Edit media":("annotation".equals(field)?"Edit description":"name".equals(field)?"Edit title":"url".equals(field)?"Edit source link":"Edit "+field);
        LinearLayout p=page("edit");add(p,title(resolving?"Resolve conflict":heading,28),12);
        add(p,label(resolving?"Compare both versions below and save your merged changes.":observed.optString("name"),14,MUTED),8);
        if(desktop!=null)add(p,label("Desktop version\nTitle: "+desktop.optString("name")+"\nDescription: "+desktop.optString("annotation")+"\nTags: "+String.join(", ",strings(desktop.optJSONArray("tags")))+"\nRating: "+desktop.optInt("rating")+"\nSource: "+desktop.optString("url")+"\nFolders: "+String.join(", ",strings(desktop.optJSONArray("folders"))),14,BLUE),12);
        EditText name=edit("Title",observed.optString("name"));if(field==null||"name".equals(field)){add(p,label("Title",14,MUTED),16);add(p,name,6);}
        EditText description=multiline("Description",observed.optString("annotation"),5,65536);if(field==null||"annotation".equals(field)){add(p,label("Description / notes",14,MUTED),16);add(p,description,6);}
        Set<String> selectedTags=field==null||"tags".equals(field)?tagPicker(p,observed):new LinkedHashSet<>(strings(observed.optJSONArray("tags")));
        RatingBar rating=new RatingBar(this);rating.setNumStars(5);rating.setStepSize(1);rating.setRating(observed.optInt("rating"));if(field==null||"rating".equals(field)){add(p,label("Rating",14,MUTED),16);p.addView(rating,new LinearLayout.LayoutParams(-2,-2));add(p,button("Clear rating",false,()->rating.setRating(0)),4);}
        EditText url=edit("https://",observed.optString("url"));url.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);if(field==null||"url".equals(field)){add(p,label("Source URL",14,MUTED),16);add(p,url,6);}
        Set<String> selected=new LinkedHashSet<>(strings(observed.optJSONArray("folders")));
        ArrayList<String> folderIds=new ArrayList<>(),labels=new ArrayList<>();
        if(availableFolders!=null)for(int i=0;i<availableFolders.length();i++){
            JSONObject f=availableFolders.optJSONObject(i);if(f==null||!OfflineStore.id(f.optString("id")))continue;
            String indent="";for(int j=0;j<Math.min(5,f.optInt("depth"));j++)indent+="  ";folderIds.add(f.optString("id"));labels.add(indent+f.optString("name"));
        }
        // Unlisted assignments are retained; offline users can choose known folders.
        if(field==null||"folders".equals(field)){
        add(p,label("Folder assignments",14,MUTED),16);TextView foldersLabel=label("",14,TEXT);
        Runnable paintFolders=()->{List<String> names=new ArrayList<>();for(String id:selected){int i=folderIds.indexOf(id);names.add(i<0?id:labels.get(i).trim());}foldersLabel.setText(names.isEmpty()?"No folder":String.join(", ",names));};paintFolders.run();add(p,foldersLabel,6);
        Button choose=button("Choose folders",false,()->{
            boolean[] checked=new boolean[folderIds.size()];Set<String> draft=new LinkedHashSet<>(selected);
            for(int i=0;i<checked.length;i++)checked[i]=draft.contains(folderIds.get(i));
            new AlertDialog.Builder(this).setTitle("Folder assignments").setMultiChoiceItems(labels.toArray(new String[0]),checked,(d,i,on)->{if(on)draft.add(folderIds.get(i));else draft.remove(folderIds.get(i));}).setNegativeButton("Cancel",null).setPositiveButton("Apply",(d,w)->{selected.clear();selected.addAll(draft);paintFolders.run();}).show();
        });choose.setEnabled(!folderIds.isEmpty());add(p,choose,6);
        }
        TextView feedback=label("",14,BLUE);add(p,feedback,12);
        add(p,button("Save changes",true,()->{
            if(editJournal==null||metadataBusy){feedback.setText("Wait for synchronization to finish.");return;}
            try{
                String rawName=name.getText().toString(),rawUrl=url.getText().toString();
                String n=rawName.equals(observed.optString("name"))?rawName:rawName.trim(),a=description.getText().toString(),u=rawUrl.equals(observed.optString("url"))?rawUrl:rawUrl.trim();
                JSONArray desiredTags=new JSONArray(selectedTags);
                JSONObject desired=EditJournal.fields(observed);
                if(field==null||"name".equals(field))desired.put("name",n);
                if(field==null||"annotation".equals(field))desired.put("annotation",a);
                if(field==null||"tags".equals(field))desired.put("tags",desiredTags);
                if(field==null||"rating".equals(field))desired.put("rating",(int)rating.getRating());
                if(field==null||"url".equals(field))desired.put("url",u);
                if(field==null||"folders".equals(field))desired.put("folders",new JSONArray(selected));
                JSONObject base=EditJournal.fields(observed);
                if(!EditJournal.equal(base.get("name"),n)&&(n.isEmpty()||n.length()>240||n.matches(".*[\\\\/:*?\"<>|\\p{Cntrl}].*")||n.endsWith(".")||n.matches("(?i)^(con|prn|aux|nul|com[1-9]|lpt[1-9])(?:\\..*)?$")))throw new Exception("Enter a valid filename without path characters.");
                if(!EditJournal.equal(base.get("annotation"),a)&&a.length()>65536)throw new Exception("Description exceeds 65,536 characters.");
                if(!EditJournal.equal(base.get("url"),u)&&!u.isEmpty()&&(!u.matches("(?i)^https?://[^\\s]+$")||u.length()>4096))throw new Exception("Enter an HTTP or HTTPS source link.");
                if(!EditJournal.equal(base.get("tags"),desiredTags)&&selectedTags.size()>500||!EditJournal.equal(base.get("folders"),desired.get("folders"))&&selected.size()>500)throw new Exception("Too many tags or folders.");
                for(String tag:selectedTags)if(!EditJournal.equal(base.get("tags"),desiredTags)&&tag.length()>256)throw new Exception("A tag exceeds 256 characters.");
                if(standalone()){
                    Connection owner=connection;OfflineStore off=offlineStore;int epoch=generation;
                    deviceWriting(true);
                    syncExecutor.execute(()->{
                        String error=null;
                        try{LocalLibrary.edit(off,mediaId,desired);}
                        catch(Exception e){error="Could not save metadata. Check the fields and try again.";}
                        final String result=error;
                        ui.post(()->{if(!currentLibrary(owner,epoch))return;deviceWriting(false);
                            if(result==null)refreshDeviceGallery();else feedback.setText(result);
                        });
                    });return;
                }
                if(resolving)editJournal.resolve(mediaId,"manual",desired);else editJournal.stage(mediaId,base,desired);
                schedule.edited();editMessage="Saved locally.";previousNativeState="";
                if(resolving)showSyncScreen();else resumeViewer();
                pushStatus();runMetadataSync(false);
            }catch(Exception e){feedback.setText(e.getMessage()==null?"Could not save changes.":e.getMessage());}
        }),12);
        add(p,button("Cancel",false,()->{if(resolving)showSyncScreen();else resumeViewer();}),8);
    }
    private void resumeViewer(){
        if(viewer!=null&&(!offlineView&&online||offlineView&&offlineAvailable()))showViewer();
        else if(offlineAvailable())showOfflineViewer();else showConnection(online?"Paired device":"PC is unreachable.");
    }
    private void showConflict(String id){
        try{
            JSONObject entry=editJournal.entry(id);if(entry==null)return;
            JSONObject c=entry.getJSONObject("conflict"),desktop=c.getJSONObject("current"),mobile=EditJournal.overlay(desktop,entry.getJSONObject("patch"));
            LinearLayout p=page("conflict");add(p,title("Resolve conflict",28),12);
            add(p,label(desktop.optString("name"),17,BLUE),8);
            JSONArray fields=c.getJSONArray("fields");
            for(int i=0;i<fields.length();i++){String k=fields.getString(i);add(p,title(k,16),16);add(p,label("Desktop\n"+desktop.optString(k),14,MUTED),6);add(p,label("Mobile\n"+mobile.optString(k),14,TEXT),6);}
            add(p,button("Keep mobile version",true,()->resolveConflict(id,"mobile")),16);
            add(p,button("Keep desktop version",false,()->resolveConflict(id,"desktop")),8);
            add(p,button("Merge manually",false,()->{
                JSONArray folders=folderCatalog==null?null:folderCatalog.optJSONArray("folders");
                if(folders==null)try{JSONObject doc=offlineStore==null?null:offlineStore.document();if(doc!=null)folders=doc.getJSONArray("folders");}catch(Exception ignored){}
                showEditor(id,mobile,folders,true,desktop,null);
            }),8);
            add(p,button("Back to sync",false,this::showSyncScreen),8);
        }catch(Exception e){Toast.makeText(this,"Conflict information unavailable.",Toast.LENGTH_LONG).show();}
    }
    private void resolveConflict(String id,String mode){
        try{editJournal.resolve(id,mode,null);schedule.edited();previousNativeState="";showSyncScreen();runMetadataSync(false);}
        catch(Exception e){Toast.makeText(this,"Could not resolve conflict.",Toast.LENGTH_LONG).show();}
    }
    private void pendingChanges(){
        if(editJournal==null)return;
        LinearLayout p=page("changes");add(p,title("Pending changes",27),12);
        add(p,label(editJournal.count()+" queued · "+editJournal.conflicts()+" conflicts",15,MUTED),8);
        for(String id:editJournal.ids())try{
            JSONObject e=editJournal.entry(id),patch=e.getJSONObject("patch");String name=patch.optString("name",e.optString("label",id));
            add(p,title(name,16),16);add(p,label(e.has("conflict")?"Conflict · review both versions":e.has("error")?e.optString("error"):"Waiting to sync · "+patch.length()+" changed fields",13,e.has("conflict")?0xffffc66d:MUTED),4);
            if(e.has("conflict"))add(p,button("Resolve conflict",true,()->showConflict(id)),6);
            add(p,button("Discard local change",false,()->new AlertDialog.Builder(this).setTitle("Discard local change?").setMessage("This removes the queued edit only. Changes already saved in Eagle are not reversed.").setNegativeButton("Cancel",null).setPositiveButton("Discard",(d,w)->{try{editJournal.acknowledge(id);previousNativeState="";pendingChanges();}catch(Exception ignored){}}).show()),6);
        }catch(Exception ignored){}
        add(p,button("Back to sync",false,this::showSyncScreen),16);
    }

    private LinearLayout helpHeading(String heading,int size,String description,String example){
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(title(heading,size),new LinearLayout.LayoutParams(0,-2,1));
        Button info=button("ⓘ",false,()->showInfo(heading,description,example));
        info.setContentDescription("About "+heading);info.setTextColor(BLUE);info.setTextSize(20);info.setPadding(0,0,0,0);
        row.addView(info,new LinearLayout.LayoutParams(dp(48),dp(48)));
        return row;
    }
    private void showInfo(String heading,String description,String example){
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(heading)
            .setMessage(description+"\n\nExample\n"+example).setPositiveButton("Got it",null).create();
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        Window window=dialog.getWindow();
        if(window!=null){
            window.setGravity(Gravity.BOTTOM);
            window.setLayout(Math.min(getResources().getDisplayMetrics().widthPixels,dp(520)),WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }
    private boolean managementActive(Connection bound,int epoch,String target){
        return !destroyed&&connection==bound&&managementEpoch==epoch&&target.equals(screen);
    }
    private void showExclusions(String tab,int offset){
        if(connection==null){showPair("");return;}
        final Connection bound=connection;final LocalTrashStore trash=localTrash;
        final LinearLayout p=page("exclusions");final int epoch=managementEpoch;
        add(p,title("Download exclusions",26),12);
        add(p,label("Allow individual items or folders again. They download only if included by your sync selection. Eagle is unchanged.",14,MUTED),8);
        LinearLayout tabs=new LinearLayout(this);tabs.setOrientation(LinearLayout.HORIZONTAL);
        for(String kind:Arrays.asList("media","folders","deleted")){
            Button b=button("media".equals(kind)?"Media":"folders".equals(kind)?"Folders":"Deleted",kind.equals(tab),()->showExclusions(kind,0));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(2),0,dp(2),0);tabs.addView(b,lp);
        }
        add(p,tabs,12);TextView status=label("Reading local rules…",14,MUTED);add(p,status,10);
        LinearLayout list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);add(p,list,8);
        add(p,button("Back to sync",false,this::showSyncScreen),12);
        Set<String> persisted="folders".equals(tab)?saved("excludeFolders"):saved("excludeItems");
        managementExecutor.execute(()->{
            try{
                Set<String> ids=new LinkedHashSet<>(persisted);
                if("deleted".equals(tab)){if(trash==null)throw new IOException("Local Trash unavailable.");ids=trash.deletedIds();}
                else if("media".equals(tab)&&trash!=null)ids.removeAll(trash.hidden());
                ArrayList<String> all=new ArrayList<>(ids);Collections.sort(all);int size=all.size(),from=Math.max(0,Math.min(offset,Math.max(0,((size-1)/12)*12)));
                List<String> visible=new ArrayList<>(all.subList(from,Math.min(size,from+12)));
                ui.post(()->{if(!managementActive(bound,epoch,"exclusions"))return;
                    status.setText(size+" "+("folders".equals(tab)?"folders":"deleted".equals(tab)?"permanent local exclusions":"media exclusions")+(size>0?" · "+(from+1)+"–"+(from+visible.size()):""));
                    if(visible.isEmpty()){add(list,label("No exclusions in this category.",15,MUTED),6);return;}
                    if(!online||authInvalid)add(list,label("Connect to Eagle to resolve names and previews. Local rules can still be changed.",13,MUTED),6);
                    Map<String,TextView> titles=new LinkedHashMap<>();Map<String,ImageView> previews=new LinkedHashMap<>();
                    for(String id:visible){
                        LinearLayout row=homeCard();LinearLayout head=new LinearLayout(this);head.setOrientation(LinearLayout.HORIZONTAL);head.setGravity(Gravity.CENTER_VERTICAL);
                        if(!"folders".equals(tab)){ImageView thumb=new ImageView(this);thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);thumb.setBackground(rounded(BG,8));thumb.setContentDescription("Preview unavailable");LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(54),dp(54));lp.rightMargin=dp(12);head.addView(thumb,lp);previews.put(id,thumb);}
                        TextView name=label(id,15,TEXT);name.setMaxLines(3);head.addView(name,new LinearLayout.LayoutParams(0,-2,1));titles.put(id,name);add(row,head,0);
                        Button allow=button("Allow again",false,()->allowExclusion(bound,tab,id,from));allow.setEnabled(!syncing&&!metadataBusy&&!catalogLoading);add(row,allow,6);add(list,row,8);
                    }
                    LinearLayout pagination=new LinearLayout(this);pagination.setOrientation(LinearLayout.HORIZONTAL);
                    Button prev=button("Previous",false,()->showExclusions(tab,from-12)),next=button("Next",false,()->showExclusions(tab,from+12));prev.setEnabled(from>0);next.setEnabled(from+12<size);pagination.addView(prev,new LinearLayout.LayoutParams(0,-2,1));pagination.addView(next,new LinearLayout.LayoutParams(0,-2,1));add(list,pagination,8);
                    if(online&&!authInvalid&&localNetwork())managementExecutor.execute(()->loadExclusionDetails(bound,epoch,tab,visible,titles,previews));
                });
            }catch(Exception e){ui.post(()->{if(managementActive(bound,epoch,"exclusions"))status.setText("Could not read exclusions. Existing rules were retained.");});}
        });
    }
    private void loadExclusionDetails(Connection bound,int epoch,String tab,List<String> ids,Map<String,TextView> names,Map<String,ImageView> previews){
        if(!managementActive(bound,epoch,"exclusions")||!online||authInvalid)return;
        try{
            SyncClient.WebTransport transport=new SyncClient.WebTransport(bound);
            boolean folder="folders".equals(tab);JSONObject result=folder?
                transport.get("/api/mobile/sync/catalog",4*1024*1024,new SyncClient.Cancel()):
                transport.post("/api/mobile/sync/metadata",new JSONObject().put("ids",new JSONArray(ids)).put("refresh",true),2*1024*1024,new SyncClient.Cancel());
            JSONArray rows=result.getJSONArray(folder?"folders":"items");
            for(int i=0;i<rows.length();i++){
                JSONObject row=rows.getJSONObject(i);String id=row.optString("id");if(!names.containsKey(id))continue;
                String name=row.optString("name",id);
                ui.post(()->{if(managementActive(bound,epoch,"exclusions")&&online&&!authInvalid)names.get(id).setText(name);});
                if(!folder&&managementActive(bound,epoch,"exclusions")&&online&&!authInvalid){
                    android.graphics.Bitmap thumb=exclusionThumbnail(bound,id);
                    if(thumb!=null)ui.post(()->{if(managementActive(bound,epoch,"exclusions")&&online&&!authInvalid){ImageView image=previews.get(id);image.setImageBitmap(thumb);image.setContentDescription("Preview of "+name);}else thumb.recycle();});
                }
            }
        }catch(Exception ignored){/* Retain the local ID and allow rules to be reviewed without a network. */}
    }
    private android.graphics.Bitmap exclusionThumbnail(Connection bound,String id){
        if(!Connection.validBase(bound.base)||!OfflineStore.id(id))return null;
        java.net.HttpURLConnection c=null;
        try{
            c=(java.net.HttpURLConnection)new java.net.URL(bound.base+"/api/thumb/"+id).openConnection(java.net.Proxy.NO_PROXY);
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(2500);c.setReadTimeout(2500);c.setUseCaches(false);
            c.setRequestProperty("Authorization","Bearer "+bound.token);c.setRequestProperty("Accept-Encoding","identity");
            if(c.getResponseCode()!=200||c.getContentType()==null||!c.getContentType().startsWith("image/")||c.getContentLengthLong()>1024*1024)return null;
            byte[] data;try(java.io.InputStream in=c.getInputStream();java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
                byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>1024*1024)return null;out.write(b,0,n);}data=out.toByteArray();
            }
            android.graphics.BitmapFactory.Options opt=new android.graphics.BitmapFactory.Options();opt.inJustDecodeBounds=true;android.graphics.BitmapFactory.decodeByteArray(data,0,data.length,opt);
            if(opt.outWidth<=0||opt.outHeight<=0)return null;opt.inSampleSize=1;while(Math.max(opt.outWidth,opt.outHeight)/opt.inSampleSize>192)opt.inSampleSize*=2;opt.inJustDecodeBounds=false;
            return android.graphics.BitmapFactory.decodeByteArray(data,0,data.length,opt);
        }catch(Exception e){return null;}finally{if(c!=null)c.disconnect();}
    }
    private void allowExclusion(Connection bound,String tab,String id,int offset){
        if(connection!=bound||!OfflineStore.id(id)||syncing||metadataBusy||catalogLoading)return;
        new AlertDialog.Builder(this).setTitle("Allow downloads again?").setMessage("This removes only the selected local exclusion. The next sync may download the item if it is active in Eagle and included by your selection. Eagle Trash and local Trash are unchanged.")
            .setNegativeButton("Cancel",null).setPositiveButton("Allow",(d,w)->{
                if(connection!=bound||syncing||metadataBusy||catalogLoading)return;
                String field="folders".equals(tab)?"excludeFolders":"excludeItems";
                if("deleted".equals(tab)){
                    LocalTrashStore trash=localTrash;if(trash==null)return;metadataBusy=true;
                    syncExecutor.execute(()->{boolean ok=false;try{if(!trash.deletedIds().contains(id))throw new IOException("Exclusion changed.");trash.reinclude(Collections.singleton(id));ok=true;}catch(Exception ignored){}final boolean success=ok;
                        ui.post(()->{if(connection!=bound||destroyed)return;metadataBusy=false;if(success)removeExclusionRule(field,id);Toast.makeText(this,success?"Exclusion removed.":"Could not change exclusion. Refresh first.",Toast.LENGTH_SHORT).show();if("exclusions".equals(screen))showExclusions(tab,offset);});});
                }else{removeExclusionRule(field,id);showExclusions(tab,offset);}
            }).show();
    }
    private void removeExclusionRule(String field,String id){
        Set<String> next=saved(field);next.remove(id);syncPrefs().edit().putStringSet(prefsKey(field),next).apply();
        ("excludeFolders".equals(field)?excludedFolders:excludedItems).remove(id);autoAttempted=false;
    }
    private boolean storageFromInsights;
    private void returnFromStorage(){
        if(storageFromInsights)resumeViewer();else if(standalone())showConnection("");else showSyncScreen();
    }
    private void showStorageOverview(boolean fromInsights){
        if(connection==null){showPair("");return;}
        storageFromInsights=fromInsights;
        final Connection bound=connection;LinearLayout p=page("storage");final int epoch=managementEpoch;
        add(p,title("Storage overview",26),14);
        add(p,label("App-wide · All libraries",15,BLUE),5);
        TextView total=title("Calculating…",25);add(p,total,18);
        TextView status=label("File sizes on this device, excluding installation files and filesystem overhead. Shared originals count once.",13,MUTED);add(p,status,6);
        LinearLayout breakdown=homeCard();add(p,breakdown,12);
        add(p,button("Clear temporary previews",false,()->new AlertDialog.Builder(this).setTitle("Clear preview cache?").setMessage("Clear WebView's temporary HTTP cache and in-memory video previews. Downloaded originals, Trash, pairing, settings, pending edits and verified updates remain unchanged.").setNegativeButton("Cancel",null).setPositiveButton("Clear",(d,w)->{
            if(connection!=bound||!managementActive(bound,epoch,"storage"))return;
            try{
                videoFrames.clear();if(web!=null)web.clearCache(true);else {WebView temp=new WebView(this);try{temp.clearCache(true);}finally{temp.destroy();}}
                Toast.makeText(this,"Temporary previews cleared.",Toast.LENGTH_SHORT).show();showStorageOverview(fromInsights);
            }catch(RuntimeException e){Toast.makeText(this,"Could not clear the WebView cache.",Toast.LENGTH_LONG).show();}
        }).show()),12);
        add(p,button("Refresh",false,()->showStorageOverview(fromInsights)),8);
        add(p,button(fromInsights?"Back to insights":"Back to sync",false,this::returnFromStorage),8);
        managementExecutor.execute(()->{
            File files=getFilesDir(),offline=new File(files,"offline"),trash=new File(files,"trash"),cache=getCacheDir(),updates=new File(cache,"updates"),data=getDataDir();
            StorageUsage u=new StorageUsage((f,a)->{try{android.system.StructStat stat=android.system.Os.lstat(f.getAbsolutePath());return stat.st_dev+":"+stat.st_ino;}catch(Exception e){return a.fileKey()==null?null:a.fileKey().toString();}});
            u.count("Offline media",offline,Collections.emptySet());u.count("Local Trash",trash,Collections.emptySet());
            u.count("Temporary app cache",cache,StorageUsage.skip(updates));u.count("Verified update storage",updates,Collections.emptySet());
            u.count("Other app data",files,StorageUsage.skip(offline,trash));u.count("Other app data",data,StorageUsage.skip(files,cache));
            long free=files.getUsableSpace();
            ui.post(()->{if(!managementActive(bound,epoch,"storage"))return;
                total.setText(OfflineStore.human(u.total())+" · app files");
                status.setText("Device free: "+OfflineStore.human(free)+(u.incomplete?" · Some files could not be measured.":"")+"\nFile sizes, not installed APK or filesystem overhead. Shared originals count once.");
                breakdown.removeAllViews();for(Map.Entry<String,Long> row:u.sizes.entrySet()){
                    LinearLayout line=new LinearLayout(this);line.setGravity(Gravity.CENTER_VERTICAL);line.addView(label(row.getKey(),15,TEXT),new LinearLayout.LayoutParams(0,-2,1));line.addView(label(OfflineStore.human(row.getValue()),14,BLUE));add(breakdown,line,10);
                    ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);bar.setMax(1000);bar.setProgress(u.total()==0?0:(int)Math.min(1000,row.getValue()*1000.0/u.total()));add(breakdown,bar,3);
                }
            });
        });
    }
    private void showSyncScreen(){
        if(standalone()){deviceLibraries.link();return;}
        if(connection==null){showPair("");return;}
        LinearLayout p=page("sync");add(p,title("Sync",28),12);
        add(p,label(connection.displayName(),16,BLUE),5);
        add(p,label(confirmedImports+(confirmedImports==1?" confirmed import · ":" confirmed imports · ")+(editJournal==null?0:editJournal.count())+(editJournal!=null&&editJournal.count()==1?" pending edit":" pending edits")+(importAttention>0?" · "+importAttention+" imports to review":""),14,MUTED),10);
        Button run=button(metadataBusy||syncing?"Syncing …":"Sync now",true,this::syncNow);
        run.setEnabled(online&&!authInvalid&&metadataSupported&&!syncing&&!metadataBusy&&!catalogLoading&&editJournal!=null);
        if(!run.isEnabled())run.setAlpha(.5f);
        add(p,run,10);
        if(!online)add(p,label("Offline · Reconnect to the paired desktop to sync.",14,MUTED),8);
        if(!editMessage.isEmpty())add(p,label(editMessage,13,syncAttention?0xffffb45f:BLUE),8);
        showSchedule(p);
        add(p,title("On this device",18),18);
        OfflineStore offline=offlineStore;OfflineStore.Snapshot snapshot=offline==null?null:offline.current;
        String summary=snapshot==null?"No offline library yet.":snapshot.count+" items · "+OfflineStore.human(snapshot.bytes)+(snapshot.time>0?"\nLast synced: "+java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.DEFAULT, java.text.DateFormat.DEFAULT, java.util.Locale.ENGLISH).format(new Date(snapshot.time)):"")+(snapshot.skipped>0?" · "+snapshot.skipped+" unavailable":"");
        add(p,label(summary,16,TEXT),12);
        if(offline!=null)add(p,label("Used: "+OfflineStore.human(offline.storedBytes())+" · Free: "+OfflineStore.human(offline.freeBytes()),13,MUTED),8);
        if(snapshot!=null)add(p,button("Open offline library",true,this::showOfflineViewer),16);
        add(p,button("Storage overview",false,()->showStorageOverview(false)),8);
        if(online)add(p,button("Open live library",snapshot==null,this::showLiveViewer),10);
        add(p,helpHeading("Library changes",20,
            "Metadata sync sends pending edits to Eagle and refreshes library information. It does not download original media. Review conflicts when changes on both devices disagree.",
            "Change a photo's rating on your phone. The next metadata sync sends the new rating to Eagle."),24);
        if(editJournal==null)add(p,label("Edit queue unavailable.",14,MUTED),8);
        else {
            add(p,label(editJournal.count()+" pending · "+editJournal.conflicts()+" conflicts",17,TEXT),8);
            add(p,label(editingAllowed?"Editing enabled in Eagle":"Read-only · Enable editing in WingShelf Connect to send changes.",13,MUTED),5);
            Button meta=button(metadataBusy?"Syncing changes …":"Sync metadata now",true,()->runMetadataSync(true));meta.setEnabled(online&&metadataSupported&&!metadataBusy&&!syncing&&!catalogLoading);add(p,meta,8);
            if(metadataBusy&&metadataCancel!=null)add(p,button("Pause metadata sync",false,()->{if(metadataCancel!=null)metadataCancel.cancel();}),6);
            if(editJournal.count()>0){Button pending=button("Review pending changes",false,this::pendingChanges);pending.setEnabled(!metadataBusy);add(p,pending,8);}
            if(lastMetadataSuccess>0)add(p,label("Last metadata sync: "+new Date(lastMetadataSuccess),12,MUTED),6);
        }
        add(p,helpHeading("Offline media downloads",18,
            "Save the entire library, selected folders or individual media to this device for offline access. Automatic downloads run on the local network while the app is open.",
            "Select the Travel folder and sync before a trip. You can browse the downloaded media without connecting to your PC."),24);
        if(!online)add(p,label(connection.disconnected?"Offline only. This library has been disconnected.":authInvalid?"Open this library in Eagle and check its pairing. Your local data is retained.":"Eagle must be reachable on the local network to download media.",14,MUTED),8);
        if(catalogLoading)add(p,label("Reading folders …",14,MUTED),8);
        else if(folderCatalog!=null){
            int total=folderCatalog.optInt("total");long size=folderCatalog.optLong("bytes");
            CheckBox all=new CheckBox(this);all.setText("Entire library ("+total+" items)");all.setTextColor(TEXT);all.setChecked(syncAll);all.setEnabled(!syncing&&!metadataBusy);all.setOnCheckedChangeListener((b,v)->{syncAll=v;showSyncScreen();});add(p,all,7);
            if(syncAll)add(p,label("Original files approx. "+OfflineStore.human(size)+" (plus previews).",13,MUTED),4);
            else {Button choose=button(selectedFolders.isEmpty()?"Select folders":selectedFolders.size()+" folders selected · change",false,this::chooseFolders);choose.setEnabled(!syncing&&!metadataBusy);add(p,choose,8);add(p,label("Selected folders and subfolders will be synced. The next successful sync replaces the offline selection.",13,MUTED),8);}
            if(online&&!syncing&&!metadataBusy)add(p,button("Refresh folder list",false,this::fetchFolders),10);
        }else if(online&&!syncing){add(p,button("Load folder list",false,this::fetchFolders),10);}
        if(!selectedItems.isEmpty()||!excludedItems.isEmpty()||!excludedFolders.isEmpty()){
            add(p,label(selectedItems.size()+" individual items selected · "+excludedItems.size()+" media items and "+excludedFolders.size()+" folders excluded",13,MUTED),12);
            if(!syncing&&!metadataBusy)add(p,button("Reset individual selections and exclusions",false,()->new AlertDialog.Builder(this).setTitle("Reset exclusions?").setMessage("The next sync will use only the library and folder selections.").setNegativeButton("Cancel",null).setPositiveButton("Reset",(d,w)->{selectedItems.clear();excludedItems.clear();excludedFolders.clear();showSyncScreen();}).show()),8);
        }
        Button manageExclusions=button("Manage download exclusions",false,()->showExclusions("media",0));manageExclusions.setEnabled(!syncing&&!metadataBusy&&!catalogLoading&&localTrash!=null);add(p,manageExclusions,10);
        syncProgressText=label("",14,BLUE);add(p,syncProgressText,12);
        syncProgressBar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);add(p,syncProgressBar,8);paintSyncProgress();
        if(syncing&&syncCancel!=null)add(p,button("Cancel (keep existing copy)",false,()->{if(syncCancel!=null){syncCancel.cancel();syncMessage="Cancellation requested …";paintSyncProgress();}}),10);
        if(!syncing&&!metadataBusy&&offline!=null&&offline.storedBytes()>0)add(p,button("Delete offline data",false,()->new AlertDialog.Builder(this).setTitle("Delete offline data?").setMessage("Only downloaded media and partial downloads on this device will be removed. Eagle and the pairing remain unchanged. Automatic sync will be disabled.").setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,w)->clearOffline()).show()),22);
        add(p,button("Back",false,this::onBackPressed),12);
        if(online&&folderCatalog==null&&!catalogLoading&&!catalogFailed&&!syncing&&!metadataBusy)fetchFolders();
    }
    private void paintSyncProgress(){
        if(!"sync".equals(screen)||syncProgressText==null||syncProgressBar==null)return;
        String text=syncMessage;
        if(syncing&&syncCancel!=null){text=(progressTotal>0?progressDone+" / "+progressTotal+" items":"Preparing download plan …")+"\nTransferred: "+OfflineStore.human(progressTransferred)+" · Reused: "+OfflineStore.human(progressReused)+(progressSkipped>0?" · "+progressSkipped+" skipped":"")+(syncCancel.isCancelled()?"\nCancellation requested …":"");}
        syncProgressText.setText(text);syncProgressText.setVisibility(text.isEmpty()?View.GONE:View.VISIBLE);
        syncProgressBar.setVisibility(syncing?View.VISIBLE:View.GONE);syncProgressBar.setIndeterminate(progressTotal<=0);if(progressTotal>0){syncProgressBar.setMax(progressTotal);syncProgressBar.setProgress(progressDone);}
    }
    private void fetchFolders(){
        if(!online||connection==null||catalogLoading||syncing||metadataBusy)return;
        catalogLoading=true;catalogFailed=false;Connection c=connection;int id=generation;SyncClient.Cancel cancel=new SyncClient.Cancel();catalogCancel=cancel;
        if("sync".equals(screen))showSyncScreen();
        // Don't recursively fetch on errors; display a retry button.
        syncExecutor.execute(()->{JSONObject data=null;String err="";try{data=new SyncClient.WebTransport(c).get("/api/mobile/sync/catalog",4*1024*1024,cancel);}catch(Exception e){err="Could not load folder list: "+e.getMessage();}
            final JSONObject result=data;final String error=err;
            ui.post(()->{if(id!=generation||destroyed)return;catalogLoading=false;catalogCancel=null;catalogFailed=result==null;folderCatalog=result;syncMessage=error;
                if(result!=null){Set<String> valid=new HashSet<>();JSONArray f=result.optJSONArray("folders");if(f!=null)for(int i=0;i<f.length();i++){JSONObject row=f.optJSONObject(i);if(row!=null)valid.add(row.optString("id"));}selectedFolders.retainAll(valid);}
                if("sync".equals(screen))showSyncScreen();
            });
        });
    }
    private void chooseFolders(){
        if(folderCatalog==null||syncing)return;JSONArray arr=folderCatalog.optJSONArray("folders");if(arr==null)return;
        ArrayList<String> ids=new ArrayList<>(),labels=new ArrayList<>();
        for(int i=0;i<arr.length();i++){JSONObject f=arr.optJSONObject(i);if(f==null)continue;String id=f.optString("id");if(!OfflineStore.id(id))continue;
            String indent="";for(int j=0;j<Math.min(5,f.optInt("depth"));j++)indent+="  ";ids.add(id);labels.add(indent+f.optString("name")+" ("+f.optInt("count")+")");}
        boolean[] checked=new boolean[ids.size()];Set<String> pending=new LinkedHashSet<>(selectedFolders);
        for(int i=0;i<ids.size();i++)checked[i]=pending.contains(ids.get(i));
        new AlertDialog.Builder(this).setTitle("Save folder offline").setMultiChoiceItems(labels.toArray(new String[0]),checked,(d,which,on)->{if(on)pending.add(ids.get(which));else pending.remove(ids.get(which));}).setNegativeButton("Cancel",null).setPositiveButton("Apply",(d,w)->{
            if(pending.size()>500){syncMessage="Select no more than 500 folders.";paintSyncProgress();return;}selectedFolders.clear();selectedFolders.addAll(pending);excludedFolders.removeAll(pending);showSyncScreen();
        }).show();
    }
    private void readOrPersistSelection(){
        if("sync".equals(screen)&&folderCatalog!=null)persistSelection();
        else readSelection();
    }
    private boolean hasDownloadSelection(){
        return syncAll||!selectedFolders.isEmpty()||!selectedItems.isEmpty()||!excludedItems.isEmpty()||!excludedFolders.isEmpty();
    }
    private void maybeAutoSync(){
        if(!legacyDownloads||imports!=null)return;
        if(addingLibrary()||"libraries".equals(screen))return;
        if(!foreground||!online||connection==null||offlineStore==null||syncing||catalogLoading||metadataBusy||autoAttempted||!autoSync||!localNetwork())return;
        if(System.currentTimeMillis()-lastAutoLaunch<120000)return;
        boolean all=syncPrefs().getBoolean(prefsKey("all"),false);Set<String> ids=syncPrefs().getStringSet(prefsKey("folders"),Collections.emptySet());
        if(!all&&ids.isEmpty()&&saved("items").isEmpty()&&saved("excludeItems").isEmpty()&&saved("excludeFolders").isEmpty())return;
        autoAttempted=true;lastAutoLaunch=System.currentTimeMillis();startSync(false);
    }
    private void startSync(boolean manual){
        if(syncing||catalogLoading||metadataBusy||connection==null||offlineStore==null||!online)return;
        if(!localNetwork()){syncMessage="Sync is only available over Wi-Fi or Ethernet.";paintSyncProgress();return;}
        Connection c=connection;OfflineStore off=offlineStore;int id=generation;
        boolean all=manual?syncAll:syncPrefs().getBoolean(prefsKey("all"),false);
        Set<String> ids=new LinkedHashSet<>(manual?selectedFolders:syncPrefs().getStringSet(prefsKey("folders"),Collections.emptySet()));
        Set<String> media=new LinkedHashSet<>(manual?selectedItems:saved("items")),ef=new LinkedHashSet<>(manual?excludedFolders:saved("excludeFolders")),ei=new LinkedHashSet<>(manual?excludedItems:saved("excludeItems"));
        if(!all&&ids.isEmpty()&&media.isEmpty()&&ef.isEmpty()&&ei.isEmpty())return;
        if(manual){persistSelection();syncAttention=false;}autoAttempted=true;
        syncing=true;progressDone=progressTotal=progressSkipped=0;progressTransferred=progressReused=0;syncMessage="";
        SyncClient.Cancel cancel=new SyncClient.Cancel();syncCancel=cancel;
        if("sync".equals(screen))showSyncScreen();else if("connection".equals(screen))showConnection("");else if("viewer".equals(screen))updateViewerBar();
        syncExecutor.execute(()->{
            SyncClient.Result result=null;Exception failure=null;long[] last={0};
            try{LocalTrashStore trash=localTrash;if(trash==null)throw new IOException("Local Trash storage is unavailable; sync paused.");ei.addAll(trash.hidden());result=SyncClient.sync(new SyncClient.WebTransport(c),off,SyncClient.selection(all,ids,media,ef,ei),cancel,(done,total,transferred,reused,skipped)->{
                long now=SystemClock.elapsedRealtime();if(now-last[0]<180&&done<total)return;last[0]=now;
                ui.post(()->{if(id!=generation||destroyed)return;progressDone=done;progressTotal=total;progressTransferred=transferred;progressReused=reused;progressSkipped=skipped;paintSyncProgress();if("viewer".equals(screen))updateViewerBar();});
            });}catch(Exception e){failure=e;}
            final SyncClient.Result finalResult=result;final Exception error=failure;
            ui.post(()->{
                if(id!=generation||destroyed)return;syncing=false;syncCancel=null;
                if(error instanceof Connection.HttpError&&((Connection.HttpError)error).status==401){invalidPairing();if("sync".equals(screen))showSyncScreen();return;}
                syncAttention|=finalResult==null||finalResult.snapshot.skipped>0;
                if(finalResult!=null){
                    recordOfflineState();
                    syncMessage="Sync complete: "+finalResult.snapshot.count+" items · "+OfflineStore.human(finalResult.transferred)+" transferred · "+OfflineStore.human(finalResult.reused)+" reused."+(finalResult.snapshot.skipped>0?" "+finalResult.snapshot.skipped+" unavailable.":"");
                    OfflineStore.Snapshot retained=displayedSnapshot;syncExecutor.execute(()->off.prune(retained));
                }else syncMessage=(cancel.isCancelled()?"Sync cancelled.":("Sync incomplete: "+(error==null?"Unknown error":error.getMessage())))+" The existing offline copy is retained. Completed files will be reused on the next attempt.";
                syncFeedback();
                if("sync".equals(screen))showSyncScreen();else if("connection".equals(screen))showConnection("");else if("viewer".equals(screen)){
                    if(offlineView&&finalResult!=null)showOfflineViewer();else updateViewerBar();
                    Toast.makeText(this,syncAttention&&!editMessage.isEmpty()?editMessage+" · "+syncMessage:syncMessage,Toast.LENGTH_LONG).show();
                }
            });
        });
    }
    private void clearOffline(){
        if(standalone())return;
        if(syncing||metadataBusy||offlineStore==null||connection==null)return;OfflineStore off=offlineStore;int id=generation;
        if(offlineView){disposeViewer();offlineView=false;}autoSync=false;syncPrefs().edit().putBoolean(prefsKey("auto"),false).apply();syncing=true;progressTotal=0;syncMessage="Deleting offline data …";showSyncScreen();
        syncExecutor.execute(()->{String result;try{off.clear();LocalTrashStore trash=localTrash;if(trash!=null&&trash.hasData())trash.reconcile(off);result="Offline data deleted. Local Trash was retained.";}catch(Exception e){result=e.getMessage();}final String msg=result;
            ui.post(()->{if(id!=generation||destroyed)return;syncing=false;recordOfflineState();syncMessage=msg;if("sync".equals(screen))showSyncScreen();else if("viewer".equals(screen))updateViewerBar();});
        });
    }
    @SuppressWarnings("deprecation") private void fullscreenFlags(boolean enable){
        View decor=getWindow().getDecorView();
        decor.setSystemUiVisibility(enable?(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_LAYOUT_STABLE):0);
        if(enable)getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON|WindowManager.LayoutParams.FLAG_FULLSCREEN);else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON|WindowManager.LayoutParams.FLAG_FULLSCREEN);
    }
    private void setNativeFocus(boolean enabled){
        if(enabled&&(!"viewer".equals(screen)||customView!=null||nativeBar==null))return;
        if(nativeFocus==enabled)return;
        nativeFocus=enabled;
        if(!enabled&&videoPlayer!=null)videoPlayer.music.stop();
        // Keep the SAME WebView and its render surface attached. Only its
        // toolbar and system insets change; the playing media is not reloaded.
        if(nativeBar!=null)nativeBar.setVisibility(enabled?View.GONE:View.VISIBLE);
        fullscreenFlags(enabled);
    }
    private void endFullscreen(){if(nativeFocus)setNativeFocus(false);if(customView==null)return;View old=customView;WebChromeClient.CustomViewCallback cb=customCallback;customView=null;customCallback=null;root.removeView(old);if(viewer!=null)viewer.setVisibility(View.VISIBLE);fullscreenFlags(false);if(cb!=null)cb.onCustomViewHidden();}
    @Override public void onBackPressed(){
        if(standalone()&&metadataWriting)return;
        if("imports".equals(screen)&&imports!=null){imports.back();return;}
        if(customView!=null){endFullscreen();return;}
        if("edit".equals(screen)){new AlertDialog.Builder(this).setTitle("Discard unsaved form?").setNegativeButton("Continue editing",null).setPositiveButton("Discard",(d,w)->resumeViewer()).show();return;}
        if("edit-loading".equals(screen)){resumeViewer();return;}
        if("storage".equals(screen)){returnFromStorage();return;}
        if("conflict".equals(screen)||"changes".equals(screen)||"exclusions".equals(screen)){showSyncScreen();return;}
        if("scan".equals(screen)){showPair("");return;}
        if("libraries".equals(screen)){leaveLibraries();return;}
        if("connection".equals(screen)&&optionsFromPicker){
            showLibraries();
            return;
        }
        if("connection".equals(screen)&&openAfterSwitch!=null){
            openAfterSwitch=null;showLibraries();return;
        }
        if("pair".equals(screen)&&connection!=null){showLibraries();return;}
        if("pairing".equals(screen)){pairAttempt++;pairing=false;showPair("Pairing cancelled. Generate a new code.");return;}
        if("viewer".equals(screen)&&web!=null){
            if(backPending)return;backPending=true;WebView current=web;
            current.evaluateJavascript("typeof window.eagleMobileBack==='function' ? window.eagleMobileBack() : false",result->{
                backPending=false;if(current==web&&"viewer".equals(screen)&&!"true".equals(result)){if(nativeFocus)setNativeFocus(false);else showConnection(online?"Paired device":"PC is unreachable.");}
            });return;
        }
        if("updates".equals(screen)&&("pair".equals(updatesReturn)||connection==null)){showPair("");return;}
        if("updates".equals(screen)&&"connection".equals(updatesReturn)){showConnection(online?"Paired device":"PC is unreachable.");return;}
        if("sync".equals(screen)&&"connection".equals(syncReturn)){showConnection("");return;}
        if("updates".equals(screen)||"sync".equals(screen)){if(viewer!=null){if(offlineView||!online)showOfflineViewer();else showLiveViewer();}else showConnection(online?"Paired device":"PC is unreachable.");return;}
        if("connection".equals(screen)){
            if(returnFromLocalActions&&standalone()&&viewer!=null&&offlineAvailable()){
                returnFromLocalActions=false;showOfflineViewer();return;
            }
            super.onBackPressed();return;
        }
        super.onBackPressed();
    }

    private void startScan(){
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA_REQUEST);return;}showScanner();
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){
        super.onRequestPermissionsResult(code,permissions,results);
        if(code==CAMERA_REQUEST){if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED)showScanner();else showPair("Camera access denied. You can paste the pairing code manually.");}
    }
    private String scanningName;
    private void showScanner(){
        scanningName=deviceName();releaseCamera();screen="scan";root.removeAllViews();
        LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);layout.setBackgroundColor(BG);root.addView(layout,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout header=new LinearLayout(this);header.setPadding(dp(16),dp(12),dp(10),dp(12));header.setGravity(Gravity.CENTER_VERTICAL);
        TextView heading=title("Scan pairing QR code",19);header.addView(heading,new LinearLayout.LayoutParams(0,-2,1));header.addView(button("Cancel",false,()->showPair("")));layout.addView(header);
        FrameLayout frame=new FrameLayout(this);layout.addView(frame,new LinearLayout.LayoutParams(-1,0,1));scanSurface=new SurfaceView(this);frame.addView(scanSurface,new FrameLayout.LayoutParams(-1,-1));
        View border=new View(this);GradientDrawable stroke=rounded(Color.TRANSPARENT,16);stroke.setStroke(dp(3),BLUE);border.setBackground(stroke);FrameLayout.LayoutParams box=new FrameLayout.LayoutParams(dp(220),dp(220),Gravity.CENTER);frame.addView(border,box);
        TextView hint=label("Point the camera at the “Pair device” QR code in WingShelf Connect.",14,TEXT);hint.setPadding(dp(20),dp(16),dp(20),dp(20));layout.addView(hint);
        scanSurface.getHolder().addCallback(new SurfaceHolder.Callback(){
            public void surfaceCreated(SurfaceHolder holder){openCamera();}
            public void surfaceChanged(SurfaceHolder holder,int f,int width,int height){}
            public void surfaceDestroyed(SurfaceHolder holder){releaseCamera();}
        });
    }
    @SuppressWarnings("deprecation") private void openCamera(){
        if(!foreground||!"scan".equals(screen)||camera!=null||scanSurface==null||!scanSurface.getHolder().getSurface().isValid())return;
        try{
            int camId=0;Camera.CameraInfo info=new Camera.CameraInfo();for(int i=0;i<Camera.getNumberOfCameras();i++){Camera.getCameraInfo(i,info);if(info.facing==Camera.CameraInfo.CAMERA_FACING_BACK){camId=i;break;}}
            Camera.getCameraInfo(camId,info);camera=Camera.open(camId);
            Camera.Parameters params=camera.getParameters();
            if(params.getSupportedFocusModes().contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))params.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            Camera.Size choice=null;for(Camera.Size size:params.getSupportedPreviewSizes())if(size.width<=1280&&size.height<=960&&(choice==null||size.width*size.height>choice.width*choice.height))choice=size;
            if(choice!=null)params.setPreviewSize(choice.width,choice.height);camera.setParameters(params);
            int rot=getWindowManager().getDefaultDisplay().getRotation(),degrees=rot==Surface.ROTATION_90?90:rot==Surface.ROTATION_180?180:rot==Surface.ROTATION_270?270:0;
            camera.setDisplayOrientation(info.facing==Camera.CameraInfo.CAMERA_FACING_FRONT?(360-(info.orientation+degrees)%360)%360:(info.orientation-degrees+360)%360);
            camera.setPreviewDisplay(scanSurface.getHolder());Camera.Size size=camera.getParameters().getPreviewSize();final int w=size.width,h=size.height,id=++scanGeneration;
            camera.setPreviewCallback((data,source)->{
                if(data==null||!decoding.compareAndSet(false,true))return;
                byte[] copy=Arrays.copyOf(data,w*h);
                decoder.execute(()->{try{
                    MultiFormatReader reader=new MultiFormatReader();Map<DecodeHintType,Object> hints=new EnumMap<>(DecodeHintType.class);hints.put(DecodeHintType.POSSIBLE_FORMATS,Collections.singletonList(BarcodeFormat.QR_CODE));hints.put(DecodeHintType.TRY_HARDER,Boolean.TRUE);
                    Result result=reader.decode(new BinaryBitmap(new HybridBinarizer(new PlanarYUVLuminanceSource(copy,w,h,0,0,w,h,false))),hints);
                    String raw=result.getText();try{Connection.Pair.parse(raw);}catch(Exception ignored){return;}
                    ui.post(()->{if(id==scanGeneration&&"scan".equals(screen)&&foreground){releaseCamera();pair(raw,scanningName);}});
                }catch(ReaderException|RuntimeException ignored){}finally{decoding.set(false);}});
            });camera.startPreview();
        }catch(Exception e){releaseCamera();showPair("Could not start camera. Paste the pairing code manually.");}
    }
    @SuppressWarnings("deprecation") private void releaseCamera(){scanGeneration++;if(camera!=null){try{camera.setPreviewCallback(null);camera.stopPreview();camera.release();}catch(Exception ignored){}camera=null;}}
}
