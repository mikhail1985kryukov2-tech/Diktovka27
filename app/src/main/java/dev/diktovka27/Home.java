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
            .setNegativeButton(t(R.string.later),null).show();
    }
    private void updateBanner(){
        String tag=updateTag();
        if(tag.isEmpty()||tag.equals(prefs.getString("laterTag","")))return;
        LinearLayout banner=card(Glass.FROST);
        LinearLayout top=row(banner,0);
        TextView title=label(top,t(R.string.new_version)+" "+Releases.version(tag),18,NAVY,true,0);
        title.setLayoutParams(weight());title.setAccessibilityHeading(true);
        icon(top,R.drawable.clear,t(R.string.hide_version),false,()->{
            prefs.edit().putString("laterTag",tag).apply();draw();
        });
        button(banner,t(R.string.update_now),Glass.BLUE,WHITE,
            ()->open(new Intent(Intent.ACTION_VIEW,Uri.parse(Releases.page(tag)))));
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
        if(h!=null&&h.foreground&&!h.settings&&h.tab==0&&busy.isEmpty())h.load();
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
        if(!preparing&&!GigaAmModel.INSTANCE.isInstalled(this)&&GigaAmModel.INSTANCE.isBundled(this)){
            preparing=true;
            Engine.prepare(getApplicationContext(),()->{preparing=false;update();});
        }
    }
    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);b.putInt("tab",tab);b.putBoolean("settings",settings);
    }
    @Override protected void onResume(){
        super.onResume();foreground=true;active=new WeakReference<>(this);load();checkUpdates(false);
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
    boolean mic(){return checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;}
    private void draw(){
        int y=scroll.getScrollY();body.removeAllViews();
        boolean offline=prefs.getBoolean("offline",false);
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
        if(!settings)choices(body,new String[]{t(R.string.dictation),t(R.string.conversation)},tab,true,i->navigate(false,i));
        if(!settings&&tab==0)updateBanner();
        if(!notice.isEmpty()){
            LinearLayout n=card(Glass.FROST);
            label(n,notice,16,NAVY,false,0).setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        }
        if(settings){preferences(user,signed);}
        else if(tab==1){
            conversation.show(signed,()->signIn(saved()));
        }else{
            if(!init){
                LinearLayout a=card(Glass.ICE);
                if(!GigaAmModel.INSTANCE.isBundled(this)){
                    h(a,t(R.string.full_required));
                    desc(a,t(R.string.missing_model));
                    button(a,t(R.string.open_releases),Glass.BLUE,WHITE,
                        ()->open(new Intent(Intent.ACTION_VIEW,Uri.parse(Releases.LATEST))));
                }else if(preparing){
                    h(a,t(R.string.preparing_model));
                }else{
                    h(a,t(R.string.model_failed));
                    desc(a,t(R.string.model_space));
                    button(a,t(R.string.retry),Glass.BLUE,WHITE,()->{prepare();draw();});
                }
            }else if(!mic()){
                LinearLayout a=card(Glass.ICE);h(a,t(R.string.mic_access));
                desc(a,t(R.string.mic_note));
                button(a,t(R.string.grant_access),Glass.BLUE,WHITE,this::requestMic);
            }else if(!Dictation.connected){
                LinearLayout a=card(Glass.ICE);h(a,t(R.string.voice_input));
                desc(a,t(R.string.enable_note));
                button(a,t(R.string.enable_service),Glass.BLUE,WHITE,this::accessibility);
                button(a,t(R.string.android_setup),Glass.FROST,TEAL,this::help);
            }else if(!signed&&!offline){
                LinearLayout a=card(Glass.ICE);
                h(a,t(R.string.editing));
                desc(a,t(R.string.editing_note));
                button(a,t(R.string.sign_in),Glass.BLUE,WHITE,()->signIn(saved()));
                button(a,t(R.string.dictate_offline),Glass.FROST,TEAL,()->mode(true));
            }else{
                LinearLayout main=card(Glass.ICE);
                LinearLayout ready=row(main,0);
                TextView status=label(ready,t(R.string.ready),19,NAVY,true,0);
                status.setCompoundDrawablesRelative(glyph(R.drawable.wave,24,0xff00755e),null,null,null);
                status.setCompoundDrawablePadding(dp(9));
                button(main,t(R.string.try_dictation),Glass.BLUE,WHITE,this::demo);
                LinearLayout form=card(Glass.ICE);
                h(form,t(R.string.editing));
                choices(form,new String[]{t(R.string.no_edit),t(R.string.with_chatgpt)},offline?0:1,false,i->{
                    if(i==1&&!signed){
                        new AlertDialog.Builder(this).setTitle(t(R.string.edit_chatgpt))
                            .setMessage(t(R.string.edit_permission))
                            .setPositiveButton(t(R.string.login),(d,w)->signIn(saved(),true)).setNegativeButton(t(R.string.cancel),null).show();
                    }else mode(i==0);
                });
                action(form,offline?t(R.string.chatgpt_style):t(R.string.style),Ui.styles()[Options.style(prefs.getInt("style",0))],
                    ()->choose(t(R.string.message_style),"style",Ui.styles()));
                line(form);
                action(form,t(R.string.vocabulary),Ui.words()[Options.words(prefs.getInt("words",0))],
                    ()->choose(t(R.string.vocabulary),"words",Ui.words()));
                line(form);
                int pause=prefs.getInt("pause",1500);
                label(form,t(R.string.stop_recording),17,NAVY,true,14);
                choices(form,new String[]{t(R.string.pause_short),t(R.string.pause_long),t(R.string.manual)},pause==0?2:pause==3000?1:0,false,i->{
                    prefs.edit().putInt("pause",new int[]{1500,3000,0}[i]).apply();draw();
                });
            }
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
        new AlertDialog.Builder(this).setTitle(t(R.string.app_language))
            .setSingleChoiceItems(labels,activeLanguage,(dialog,which)->{
                dialog.dismiss();
                Locale selected=supported.get(which);
                if(!current.getLanguage().equals(selected.getLanguage())){
                    notice="";
                    manager.setApplicationLocales(new LocaleList(selected));
                    Ui.app=Ui.localized(getApplicationContext());
                    // Also refresh when the new language matches the phone locale.
                    recreate();
                }
            }).setNegativeButton(t(R.string.cancel),null).show();
    }
    private void preferences(JSONObject user,boolean signed){
        LinearLayout app=card(Glass.ICE);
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
            action(account,t(R.string.test_style),"",this::testConnection);
        }else{
            action(account,t(R.string.sign_in),"",()->signIn(saved()));
            if(vault!=null&&vault.users.length()>0){line(account);action(account,t(R.string.accounts),"",this::accounts);}
        }
        LinearLayout details=card(Glass.ICE);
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
                return title+"\n\n"+result;
            },false)).setNegativeButton(t(R.string.cancel),null).show();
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
        if(prefs.getBoolean("asked",false) && !shouldShowRequestPermissionRationale(android.Manifest.permission.RECORD_AUDIO)){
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
        message(t(R.string.how_to),t(R.string.instructions));
    }
    private void help(){
        new AlertDialog.Builder(this).setTitle(t(R.string.android_setup))
            .setMessage(t(R.string.setup_text))
            .setPositiveButton(t(R.string.close),null).setNeutralButton(t(R.string.app_info),(d,w)->info()).show();
    }
    private void about(){
        message(t(R.string.name_version)+" · "+installed,t(R.string.about_text));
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
                if(j==2)task(t(R.string.signing_out),()->Account.logout(getApplicationContext(),id)?t(R.string.signed_out):t(R.string.signed_out_local),false);
                else task(t(R.string.connecting),()->{if(!Vault.signed(p))throw httpError(403);Account.choose(getApplicationContext(),id);return "";},false);
            }).show();
        }).show();
    }
    private void signIn(String id){signIn(id,false);}
    private void signIn(String id,boolean switchMode){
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
