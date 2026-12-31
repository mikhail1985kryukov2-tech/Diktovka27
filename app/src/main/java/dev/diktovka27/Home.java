package dev.diktovka27;

import static dev.diktovka27.Ui.t;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.window.*;
import android.widget.*;
import com.govorun.lite.model.GigaAmModel;
import java.util.*;
import java.util.concurrent.*;
import java.lang.ref.WeakReference;
import org.json.*;
import static dev.diktovka27.Protocol.*;

public final class Home extends Page {
    private static WeakReference<Home> active=new WeakReference<>(null);
    private static volatile Login pending;
    private static volatile String busy="",notice="";
    private static volatile boolean preparing;
    private static boolean checking,manualCheck;
    private String installed;
    private String updateTag(){
        String tag=prefs.getString("releaseTag","");
        return Releases.newer(tag,installed)?tag:"";
    }
    private void checkUpdates(boolean manual){
        if(manual)manualCheck=true;
        if(checking)return;
        long now=System.currentTimeMillis();
        if(!manual&&!Releases.due(now,prefs.getLong("nextReleaseCheck",0)))return;
        checking=true;
        SharedPreferences store=prefs;
        Engine.remote.execute(()->{
            String tag=null;
            try{tag=Releases.fetch();}catch(Exception ignored){}
            SharedPreferences.Editor editor=store.edit();
            if(tag!=null)editor.putString("releaseTag",tag);
            editor.putLong("nextReleaseCheck",System.currentTimeMillis()+(tag==null?Releases.RETRY:Releases.INTERVAL)).apply();
            boolean failed=tag==null;
            Engine.ui.post(()->{
                checking=false;
                boolean requested=manualCheck;manualCheck=false;
                Home h=active.get();
                if(h==null||!h.foreground)return;
                String available=h.updateTag();
                if(busy.isEmpty()&&(h.settings||h.tab==0))h.draw();
                if(requested){
                    if(failed)h.message(t(R.string.updates),t(R.string.update_failed));
                    else if(available.isEmpty())h.message(t(R.string.updates),t(R.string.up_to_date)+" "+h.installed+".");
                    else h.releaseDialog(available);
                }
            });
        });
    }
    private void releaseDialog(String tag){
        new AlertDialog.Builder(this).setTitle(t(R.string.new_version)+" "+Releases.version(tag))
            .setMessage(t(R.string.release_intro))
            .setPositiveButton(t(R.string.open_github),(d,w)->open(new Intent(Intent.ACTION_VIEW,Uri.parse(Releases.page(tag)))))
            .setNegativeButton(t(R.string.later),null)
            .setNeutralButton(t(R.string.hide_version),(d,w)->{prefs.edit().putString("laterTag",tag).apply();draw();}).show();
    }
    private void updateBanner(){
        String tag=updateTag();
        if(tag.isEmpty()||tag.equals(prefs.getString("laterTag","")))return;
        LinearLayout banner=card(Glass.FROST);
        action(banner,t(R.string.new_version),Releases.version(tag),()->releaseDialog(tag));
    }
    private static volatile int refresh;
    private SharedPreferences prefs;
    private Vault vault;
    private boolean foreground,settings,backEnabled;
    private int tab;
    private Conversation conversation;
    private final OnBackInvokedCallback back=()->{
        if(settings)navigate(false,tab);else if(tab==1)navigate(false,0);
    };
    static void serviceChanged(){
        Home h=active.get();
        if(h!=null&&h.foreground&&(h.settings||h.tab==0)&&busy.isEmpty())h.load();
    }
    private static void update(){
        Home h=active.get();
        if(h!=null&&h.foreground)h.load();
    }
    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        prefs=getSharedPreferences("prefs",MODE_PRIVATE);
        try{installed=getPackageManager().getPackageInfo(getPackageName(),0).versionName;}
        catch(PackageManager.NameNotFoundException impossible){throw new IllegalStateException(impossible);}
        if(b!=null){tab=b.getInt("tab",0);settings=b.getBoolean("settings");}
        conversation=new Conversation(this,prefs);
        header(t(R.string.app_name),null,null);
        prepare();
    }
    private void prepare(){
        if(!preparing&&!GigaAmModel.INSTANCE.isInstalled(this)&&(GigaAmModel.INSTANCE.isBundled(this)||GigaAmModel.INSTANCE.hasCandidate(this))){
            preparing=true;
            Engine.prepare(getApplicationContext(),()->{preparing=false;update();});
        }
    }
    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);b.putInt("tab",tab);b.putBoolean("settings",settings);
    }
    @Override protected void onResume(){
        super.onResume();foreground=true;active=new WeakReference<>(this);draw();load();checkUpdates(false);
    }
    @Override protected void onPause(){
        foreground=false;conversation.pause();super.onPause();
    }
    @Override protected void onDestroy(){conversation.release();super.onDestroy();}
    private void navigate(boolean more,int next){
        conversation.pause();notice="";
        int sign=more||next>tab?1:-1;settings=more;tab=next;
        draw();scroll.scrollTo(0,0);
        if(android.animation.ValueAnimator.areAnimatorsEnabled()){
            body.animate().cancel();body.setAlpha(.65f);body.setTranslationX(sign*dp(12));
            body.animate().translationX(0).alpha(1).setDuration(185).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        }
    }
    private void load(){
        if(!foreground)return;
        if(!busy.isEmpty()){draw();return;}
        int request=++refresh;
        Engine.remote.execute(()->{
            try{
                Vault next=Account.view(getApplicationContext());
                runOnUiThread(()->{
                    if(foreground && request==refresh){vault=next;draw();welcome();}
                });
            }catch(Exception e){
                runOnUiThread(()->{if(foreground && request==refresh){vault=null;notice=t(R.string.storage_locked);draw();}});
            }
        });
    }
    private void welcome(){
        if(vault==null||!Vault.signed(vault.selected())||prefs.getBoolean("welcomed",false))return;
        prefs.edit().putBoolean("welcomed",true).apply();
        new AlertDialog.Builder(this).setTitle(t(R.string.account_connected))
            .setMessage(t(R.string.usage_note))
            .setPositiveButton(t(R.string.done),null).setNeutralButton(t(R.string.limits),(d,w)->usage()).show();
    }
    private ServiceStatus.State serviceState(){
        ComponentName own=new ComponentName(this,Dictation.class);
        String enabled=null;
        try{
            enabled=Settings.Secure.getString(getContentResolver(),Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            // Null is the normal value before any service has been configured.
            if(enabled==null)enabled="";
        }catch(RuntimeException ignored){}
        return ServiceStatus.state(enabled,own.flattenToString(),own.flattenToShortString(),Dictation.connected);
    }
    private String serviceStatusText(ServiceStatus.State state){
        switch(state){
            case READY: return t(R.string.service_active);
            case DISABLED: return t(R.string.service_disabled);
            case WAITING: return t(R.string.service_waiting);
            default: return t(R.string.service_unknown);
        }
    }
    boolean mic(){return checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;}
    private void draw(){
        int y=scroll.getScrollY();body.removeAllViews();footer.removeAllViews();footer.setVisibility(View.GONE);
        boolean offline=prefs.getBoolean("offline",true);
        JSONObject user=vault==null?null:vault.selected();
        boolean signed=Vault.signed(user);
        boolean init=GigaAmModel.INSTANCE.isInstalled(this);
        boolean wantsBack=settings||tab==1;
        if(backEnabled!=wantsBack){
            if(wantsBack)getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT,back);
            else getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
            backEnabled=wantsBack;
        }
        if(settings)header(t(R.string.settings),()->navigate(false,tab),null);
        else header(t(R.string.app_name),null,()->navigate(true,tab));
        if(!busy.isEmpty()){
            LinearLayout panel=card(Glass.ICE);h(panel,busy);
            if(pending!=null){
                desc(panel,t(R.string.complete_login));
                button(panel,t(R.string.cancel_login),Glass.FROST,NAVY,()->{Login l=pending;if(l!=null)l.cancel();});
            }
            return;
        }
        if(!settings){
            footer.setVisibility(View.VISIBLE);
            choices(footer,new String[]{t(R.string.dictation),t(R.string.conversation)},tab,true,i->navigate(false,i));
        }
        if(!notice.isEmpty()){
            LinearLayout n=card(Glass.FROST);
            label(n,notice,16,NAVY,false,0).setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        }
        if(settings){preferences(user,signed);}
        else if(tab==1){
            conversation.show(signed,()->signIn(saved()));
        }else{
            LinearLayout statusCard=card(Glass.ICE);
            LinearLayout ready=row(statusCard,0);
            TextView status=label(ready,init?t(R.string.ready):t(R.string.setup_progress),17,NAVY,true,0);
            status.setLayoutParams(weight());
            status.setCompoundDrawablesRelative(glyph(R.drawable.wave,22,TEAL),null,null,null);
            status.setCompoundDrawablePadding(dp(7));
            label(ready,offline?t(R.string.local_mode):"ChatGPT",13,TEAL,true,0)
                .setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
            TextView hero=label(statusCard,t(R.string.voice_input),26,NAVY,true,15);
            hero.setAccessibilityHeading(true);
            hero.setGravity(Gravity.CENTER);
            desc(statusCard,t(R.string.voice_demo_note)).setGravity(Gravity.CENTER);
            ImageButton micButton=new ImageButton(this);
            micButton.setImageDrawable(glyph(R.drawable.microphone,42,WHITE));
            micButton.setContentDescription(t(R.string.start_voice));
            micButton.setBackground(ripple(glass(Glass.JADE,60)));
            micButton.setSoundEffectsEnabled(false);
            LinearLayout.LayoutParams micLayout=new LinearLayout.LayoutParams(dp(108),dp(108));
            micLayout.gravity=Gravity.CENTER;micLayout.topMargin=dp(18);micLayout.bottomMargin=dp(4);
            statusCard.addView(micButton,micLayout);
            micButton.setOnClickListener(v->{if(!mic()){requestMic();return;} if(init)demo();});
            micButton.setEnabled(init);micButton.setAlpha(init?1f:.46f);
            TextView caption=label(statusCard,t(R.string.try_dictation),15,TEAL,true,8);
            caption.setGravity(Gravity.CENTER);
            caption.setMinHeight(dp(48));caption.setOnClickListener(v->micButton.performClick());
            caption.setEnabled(init);
            line(statusCard);
            Button smart=button(statusCard,t(R.string.smart_reply),Glass.NIGHT,WHITE,
                ()->startActivity(new Intent(this,SmartReply.class)));
            smart.setCompoundDrawablesRelative(glyph(R.drawable.smart_reply,24,WHITE),null,null,null);
            smart.setCompoundDrawablePadding(dp(6));
            maxEntry(statusCard);
            if(!init){
                LinearLayout a=card(Glass.FROST);
                if(preparing){
                    h(a,t(R.string.model_verify));
                    ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
                    bar.setIndeterminate(true);a.addView(bar,box(12));
                }else if(!GigaAmModel.INSTANCE.isBundled(this)){
                    h(a,t(R.string.full_required));
                    desc(a,GigaAmModel.INSTANCE.hasCandidate(this)?t(R.string.model_integrity):t(R.string.missing_model));
                    button(a,t(R.string.open_releases),Glass.BLUE,WHITE,
                        ()->open(new Intent(Intent.ACTION_VIEW,Uri.parse(Releases.LATEST))));
                }else{
                    h(a,t(R.string.model_failed));desc(a,t(R.string.model_space));
                    button(a,t(R.string.retry),Glass.BLUE,WHITE,()->{prepare();draw();});
                }
            }else if(!mic()){
                LinearLayout a=card(Glass.FROST);h(a,t(R.string.mic_access));desc(a,t(R.string.mic_note));
                button(a,t(R.string.grant_access),Glass.BLUE,WHITE,this::requestMic);
            }
            LinearLayout form=card(Glass.ICE);
            h(form,t(R.string.editing));
            choices(form,new String[]{t(R.string.no_edit),t(R.string.with_chatgpt)},offline?0:1,false,i->{
                if(i==0){mode(true);return;}
                new AlertDialog.Builder(this).setTitle(t(R.string.edit_chatgpt))
                    .setMessage(t(R.string.cloud_confirm))
                    .setPositiveButton(signed?t(R.string.allow):t(R.string.login),(d,w)->{
                        if(signed)mode(false);else signIn(saved(),true);
                    }).setNegativeButton(t(R.string.cancel),null).show();
            });
            desc(form,t(R.string.voice_mode_note));
            action(form,t(R.string.style),Ui.styles()[Options.style(prefs.getInt("style",0))],
                ()->choose(t(R.string.message_style),"style",Ui.styles()));
            ServiceStatus.State service=serviceState();
            LinearLayout a=card(Glass.FROST);h(a,t(R.string.service));
            desc(a,serviceStatusText(service));
            if(service!=ServiceStatus.State.READY){
                if(service==ServiceStatus.State.DISABLED)desc(a,t(R.string.reply_service));
                button(a,service==ServiceStatus.State.DISABLED?t(R.string.enable_service):t(R.string.settings),
                    Glass.BLUE,WHITE,this::accessibility);
                button(a,t(R.string.android_setup),Glass.FROST,TEAL,this::help);
            }
            updateBanner();
        }
        scroll.post(()->{if(foreground)scroll.scrollTo(0,notice.isEmpty()?y:0);});
    }
    private void mode(boolean local){prefs.edit().putBoolean("offline",local).apply();notice="";draw();}
    private void choose(String caption,String key,String[] labels){
        int index=Options.valid(prefs.getInt(key,0),labels.length);
        Dialog d=new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView sheet=new ScrollView(this);
        LinearLayout list=column();list.setPadding(dp(20),dp(12),dp(20),dp(22));
        list.setBackground(glass(Glass.FROST,29));sheet.addView(list);
        LinearLayout top=row(list,0);
        label(top,caption,20,NAVY,true,0).setLayoutParams(weight());
        icon(top,R.drawable.clear,t(R.string.close),false,d::dismiss);
        for(int i=0;i<labels.length;i++){
            int next=i;
            Button b=button(list,labels[i],i==index?Glass.BLUE:Glass.ICE,i==index?WHITE:NAVY,()->{
                d.dismiss();prefs.edit().putInt(key,next).apply();feedback.tap();draw();
            });
            b.setSelected(i==index);
            b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            b.setPaddingRelative(dp(17),dp(10),dp(17),dp(10));
            if(i==index)b.setCompoundDrawablesRelative(null,null,glyph(R.drawable.check,20,WHITE),null);
            b.setLayoutParams(box(5));
        }
        d.setContentView(sheet);
        Window w=d.getWindow();
        w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
        w.setDimAmount(.23f);w.setGravity(Gravity.BOTTOM);
        w.setLayout(Math.min(dp(520),getResources().getDisplayMetrics().widthPixels-dp(20)),WindowManager.LayoutParams.WRAP_CONTENT);
        WindowManager.LayoutParams a=w.getAttributes();a.y=dp(12);w.setAttributes(a);
        d.setCanceledOnTouchOutside(true);d.show();
    }
    private void chooseLanguage(){
        LocaleManager manager=getSystemService(LocaleManager.class);
        Locale current=Ui.locale();
        LocaleList supported=Ui.supported(this);
        String[] labels=new String[supported.size()];
        int activeLanguage=-1;
        for(int i=0;i<supported.size();i++){
            Locale l=supported.get(i);
            labels[i]=Ui.pair(Ui.nativeName(l),l.getDisplayLanguage(current));
            if(current.getLanguage().equals(l.getLanguage()))activeLanguage=i;
        }
        LinearLayout pane=column();pane.setPadding(dp(16),dp(8),dp(16),0);
        EditText query=input(pane,t(R.string.search_language),1,100);
        query.setSingleLine(true);query.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        ListView list=new ListView(this);
        pane.addView(list,new LinearLayout.LayoutParams(-1,dp(300)));
        ArrayList<Integer> indices=new ArrayList<>();
        ArrayList<String> items=new ArrayList<>();
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,items);
        list.setAdapter(adapter);
        Runnable filter=()->{
            String q=query.getText().toString().trim().toLowerCase(Locale.ROOT);
            indices.clear();items.clear();
            for(int i=0;i<labels.length;i++)if(labels[i].toLowerCase(Locale.ROOT).contains(q)){
                indices.add(i);items.add(labels[i]);
            }
            if(items.isEmpty())items.add(t(R.string.no_languages));
            adapter.notifyDataSetChanged();
        };
        query.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence a,int st,int c,int af){}
            public void onTextChanged(CharSequence a,int st,int before,int count){filter.run();}
            public void afterTextChanged(android.text.Editable a){}
        });
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(t(R.string.app_language)).setView(pane)
            .setNegativeButton(t(R.string.cancel),null).create();
        list.setOnItemClickListener((parent,v,which,id)->{
            if(which>=indices.size())return;
            Locale selected=supported.get(indices.get(which));dialog.dismiss();
            if(!current.getLanguage().equals(selected.getLanguage())){
                notice="";manager.setApplicationLocales(new LocaleList(selected));
                Ui.app=Ui.localized(getApplicationContext());recreate();
            }
        });
        filter.run();dialog.show();
    }
    private void maxEntry(LinearLayout panel){
        boolean enabled=new MaxRules(this).enabled();
        int status=enabled && MaxListener.instance()!=null?R.string.mx_on:enabled?R.string.mx_paused:R.string.mx_off;
        action(panel,t(R.string.mx_title),t(status),()->startActivity(new Intent(this,MaxSecretary.class)));
    }
    private void preferences(JSONObject user,boolean signed){
        LinearLayout voice=card(Glass.ICE);h(voice,t(R.string.dictation));
        action(voice,t(R.string.vocabulary),Ui.words()[Options.words(prefs.getInt("words",0))],
            ()->choose(t(R.string.vocabulary),"words",Ui.words()));
        line(voice);
        int pause=prefs.getInt("pause",1500);
        label(voice,t(R.string.stop_recording),16,NAVY,true,12);
        choices(voice,new String[]{t(R.string.pause_short),t(R.string.pause_long),t(R.string.manual)},pause==0?2:pause==3000?1:0,false,i->{
            prefs.edit().putInt("pause",new int[]{1500,3000,0}[i]).apply();draw();
        });
        LinearLayout replies=card(Glass.ICE);h(replies,t(R.string.smart_reply));
        desc(replies,t(R.string.reply_intro));
        Switch reply=new Switch(this);
        reply.setText(t(R.string.reply_button));reply.setTextColor(NAVY);reply.setTextSize(16);
        reply.setMinHeight(dp(52));reply.setSwitchPadding(dp(12));
        reply.setChecked(prefs.getBoolean("replyButton",true));
        reply.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean("replyButton",on).apply());
        replies.addView(reply,box(6));
        if(!signed)desc(replies,t(R.string.reply_notice));
        line(replies);maxEntry(replies);
        LinearLayout app=card(Glass.ICE);h(app,t(R.string.appearance));
        action(app,t(R.string.app_language),Ui.nativeName(Ui.locale()),this::chooseLanguage);
        line(app);
        boolean audio=prefs.getBoolean("sound",true);
        Switch sound=new Switch(this);
        sound.setText(t(R.string.switch_sound));sound.setTextColor(NAVY);sound.setTextSize(16);sound.setMinHeight(dp(48));
        sound.setSwitchPadding(dp(10));sound.setChecked(audio);sound.setSoundEffectsEnabled(false);
        sound.setOnCheckedChangeListener((v,on)->{prefs.edit().putBoolean("sound",on).apply();if(on)feedback.tap();});
        app.addView(sound,box(0));
        LinearLayout account=card(Glass.ICE);h(account,"ChatGPT");
        if(signed){
            action(account,t(R.string.accounts),"",this::accounts);line(account);
            String model=selectedName(user);
            action(account,t(R.string.model),model.isEmpty()?t(R.string.choose):model,
                ()->task(t(R.string.loading_models),()->{Account.catalog(getApplicationContext());return "";},true));
            line(account);action(account,t(R.string.usage),"",this::usage);line(account);
            action(account,t(R.string.test_style),"",this::testConnection);line(account);
            action(account,t(R.string.verify_style),"",this::compareStyles);
        }else{
            action(account,t(R.string.sign_in),"",()->signIn(saved()));
            if(vault!=null&&vault.users.length()>0){line(account);action(account,t(R.string.accounts),"",this::accounts);}
        }
        LinearLayout privateData=card(Glass.ICE);h(privateData,t(R.string.privacy));
        desc(privateData,t(R.string.voice_mode_note));desc(privateData,t(R.string.reply_privacy));desc(privateData,t(R.string.mx_privacy));
        action(privateData,t(R.string.about),"",this::about);
        LinearLayout details=card(Glass.ICE);h(details,t(R.string.service));
        action(details,t(R.string.voice_input),serviceStatusText(serviceState()),this::accessibility);line(details);
        action(details,t(R.string.model),GigaAmModel.INSTANCE.isInstalled(this)?t(R.string.model_ready):t(R.string.preparing_model),()->{
            if(!GigaAmModel.INSTANCE.isInstalled(this)){prepare();draw();}
            else message(t(R.string.model),t(R.string.model_ready)+" · GigaAM v4");
        });line(details);
        action(details,t(R.string.how_to),"",this::instructions);line(details);
        action(details,t(R.string.android_setup),"",this::help);line(details);
        String tag=updateTag();
        action(details,t(R.string.updates),tag.isEmpty()?t(R.string.check_now):Releases.version(tag),()->{
            if(!tag.isEmpty())releaseDialog(tag);
            else{Toast.makeText(this,t(R.string.checking_updates),Toast.LENGTH_SHORT).show();checkUpdates(true);}
        });line(details);
        action(details,t(R.string.about),installed,this::about);
    }
    private void testConnection(){
        int style=Options.style(prefs.getInt("style",0)), words=Options.words(prefs.getInt("words",0));
        String title=Ui.styles()[style]+" · "+Ui.words()[words];
        new AlertDialog.Builder(this).setTitle(t(R.string.test_style))
            .setMessage(t(R.string.style_words)+" — "+title+"\n\n«"+Options.SAMPLE+"»\n\n"+t(R.string.test_cost))
            .setPositiveButton(t(R.string.check_now),(d,w)->task(t(R.string.working_sample),()->{
                String result=Account.process(getApplicationContext(),Options.SAMPLE,Options.editing(style,words),
                    new java.util.concurrent.atomic.AtomicBoolean());
                return title+"\n\n"+result+(FactGuard.changed(Options.SAMPLE,result)?"\n\n"+t(R.string.fact_warning):"");
            },false)).setNegativeButton(t(R.string.cancel),null).show();
    }
    private void compareStyles(){
        String[] names=Ui.styles();
        int a=Options.style(prefs.getInt("style",0));
        new AlertDialog.Builder(this).setTitle(t(R.string.verify_style)+" · "+names[a])
            .setItems(names,(d,b)->{
                if(a==b)return;
                new AlertDialog.Builder(this).setTitle(names[a]+" / "+names[b])
                    .setMessage("«"+Options.SAMPLE+"»\n\n"+t(R.string.style_comparison_note))
                    .setPositiveButton(t(R.string.check_now),(dialog,w)->task(t(R.string.working_sample),()->{
                        int words=Options.words(prefs.getInt("words",0));
                        String one=Account.process(getApplicationContext(),Options.SAMPLE,Options.editing(a,words),
                            new java.util.concurrent.atomic.AtomicBoolean());
                        String two=Account.process(getApplicationContext(),Options.SAMPLE,Options.editing(b,words),
                            new java.util.concurrent.atomic.AtomicBoolean());
                        String warning=FactGuard.changed(Options.SAMPLE,one)||FactGuard.changed(Options.SAMPLE,two)?
                            "\n\n"+t(R.string.fact_warning):"";
                        return names[a]+"\n"+one+"\n\n"+names[b]+"\n"+two+warning;
                    },false)).setNegativeButton(t(R.string.cancel),null).show();
            }).setNegativeButton(t(R.string.cancel),null).show();
    }
    private String saved(){
        if(vault==null)return null;
        if(!vault.current().isEmpty())return vault.current();
        return vault.users.length()==1?vault.users.keys().next():null;
    }
    private static String selectedName(JSONObject p){
        JSONArray a=p.optJSONArray("models");
        for(int i=0;a!=null && i<a.length();i++){
            JSONObject m=a.optJSONObject(i);
            if(m.optString("slug").equals(p.optString("model")))return m.optString("name");
        }
        return "";
    }
    private void demo(){startActivity(new Intent(this,TryIt.class));}
    void requestMic(){
        if(!mic() && prefs.getBoolean("asked",false) && !shouldShowRequestPermissionRationale(android.Manifest.permission.RECORD_AUDIO)){
            info();return;
        }
        prefs.edit().putBoolean("asked",true).apply();
        requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},27);
    }
    private void info(){open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));}
    private void open(Intent intent){
        try{startActivity(intent);}catch(Exception e){Toast.makeText(this,t(R.string.manual_settings),Toast.LENGTH_LONG).show();}
    }
    private void usage(){open(new Intent(Intent.ACTION_VIEW,Uri.parse("https://chatgpt.com/settings/usage")));}
    private void accessibility(){open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));}
    private void instructions(){
        message(t(R.string.how_to),t(R.string.instructions)+"\n\n"+t(R.string.smart_reply)+"\n"+t(R.string.reply_intro));
    }
    private void help(){
        new AlertDialog.Builder(this).setTitle(t(R.string.android_setup))
            .setMessage(t(R.string.setup_text))
            .setPositiveButton(t(R.string.close),null).setNeutralButton(t(R.string.app_info),(d,w)->info()).show();
    }
    private void about(){
        message(t(R.string.name_version)+" · "+installed,t(R.string.about_text)+"\n\n"+t(R.string.smart_reply)+"\n"+t(R.string.reply_privacy));
    }
    private void task(String msg,Callable<String> action,boolean picker){
        if(!busy.isEmpty())return;
        ++refresh;busy=msg;notice="";draw();
        Engine.remote.execute(()->{
            String result;
            try{result=action.call();}
            catch(Exception e){result=Network.message(e);}
            String done=result;
            Engine.ui.post(()->{
                busy="";notice=done;update();
                if(picker && done.isEmpty() && foreground)modelsDialog();
            });
        });
    }
    private void modelsDialog(){
        Engine.remote.execute(()->{
            try{
                Vault v=Account.view(getApplicationContext());
                JSONArray a=v.selected().getJSONArray("models");
                String[] names=new String[a.length()],slugs=new String[a.length()];
                for(int i=0;i<names.length;i++){names[i]=a.getJSONObject(i).getString("name");slugs[i]=a.getJSONObject(i).getString("slug");}
                runOnUiThread(()->{if(foreground)new AlertDialog.Builder(this).setTitle(t(R.string.choose_model))
                    .setItems(names,(d,i)->task(t(R.string.saving),()->{Account.model(getApplicationContext(),v.current(),slugs[i]);return "";},false)).show();});
            }catch(Exception ignored){}
        });
    }
    private void accounts(){
        if(vault==null)return;
        ArrayList<String> ids=new ArrayList<>(),labels=new ArrayList<>();
        for(Iterator<String> it=vault.users.keys();it.hasNext();){
            String id=it.next();JSONObject p=vault.users.optJSONObject(id);
            ids.add(id);labels.add((id.equals(vault.current())?"✓  ":"")+p.optString("email",t(R.string.unfinished_login))+"   · "+id.substring(Math.max(0,id.length()-4)));
        }
        labels.add(t(R.string.new_account));
        new AlertDialog.Builder(this).setTitle(t(R.string.chatgpt_accounts)).setItems(labels.toArray(new String[0]),(d,i)->{
            if(i==ids.size()){signIn(null);return;}
            String id=ids.get(i);
            JSONObject p=vault.users.optJSONObject(id);
            if(!p.has("access_token")){signIn(id);return;}
            new AlertDialog.Builder(this).setTitle(p.optString("email")).setItems(new String[]{t(R.string.select_account),t(R.string.login_again),t(R.string.sign_out)},(dialog,j)->{
                if(j==1){signIn(id);return;}
                boolean currentUser=id.equals(vault.current());
                if((j==2 && currentUser) || (j==0 && !currentUser))MaxListener.pauseForAccountChange(this);
                if(j==2)task(t(R.string.signing_out),()->Account.logout(getApplicationContext(),id)?t(R.string.signed_out):t(R.string.signed_out_local),false);
                else task(t(R.string.connecting),()->{if(!Vault.signed(p))throw httpError(403);Account.choose(getApplicationContext(),id);return "";},false);
            }).show();
        }).show();
    }
    private void signIn(String id){signIn(id,false);}
    private void signIn(String id,boolean switchMode){
        if(vault!=null && Vault.signed(vault.selected()))MaxListener.pauseForAccountChange(this);
        task(t(R.string.signing_in),()->{
            try(Login l=Account.begin(getApplicationContext(),id)){
                pending=l;
                Engine.ui.post(()->{
                    Home h=active.get();
                    if(h==null || !h.foreground || pending!=l){l.cancel();return;}
                    h.draw();
                    try{
                        Intent view=new Intent(Intent.ACTION_VIEW,Uri.parse(l.link)).addCategory(Intent.CATEGORY_BROWSABLE);
                        Intent general=new Intent(Intent.ACTION_VIEW,Uri.parse("https://example.org/")).addCategory(Intent.CATEGORY_BROWSABLE);
                        ResolveInfo browser=h.getPackageManager().resolveActivity(general,PackageManager.MATCH_DEFAULT_ONLY);
                        if(browser!=null && browser.activityInfo!=null && !"android".equals(browser.activityInfo.packageName))
                            view.setPackage(browser.activityInfo.packageName);
                        Bundle b=new Bundle();b.putBinder("android.support.customtabs.extra.SESSION",null);
                        view.putExtras(b);h.startActivity(view);
                    }catch(Exception ex){l.cancel();}
                });
                try{
                    Map<String,String> params=l.receive();l.close();pending=null;busy=t(R.string.checking_access);Engine.ui.post(Home::update);
                    Account.finish(getApplicationContext(),l,params);
                    if(switchMode&&!l.cancelled)prefs.edit().putBoolean("offline",false).apply();
                    return "";
                }catch(Exception e){if(l.cancelled)return t(R.string.login_cancelled);throw e;}
                finally{pending=null;}
            }
        },false);
    }
}
