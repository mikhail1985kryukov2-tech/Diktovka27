package dev.diktovka27;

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
        if(b!=null){tab=b.getInt("tab",0);settings=b.getBoolean("settings");}
        conversation=new Conversation(this,prefs);
        header("Диктовка 27",null,null);
        prepare();
    }
    private void prepare(){
        if(!preparing&&!GigaAmModel.INSTANCE.isInstalled(this)){
            preparing=true;
            Engine.prepare(getApplicationContext(),()->{preparing=false;update();});
        }
    }
    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);b.putInt("tab",tab);b.putBoolean("settings",settings);
    }
    @Override protected void onResume(){
        super.onResume();foreground=true;active=new WeakReference<>(this);load();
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
                runOnUiThread(()->{if(foreground && request==refresh){vault=null;notice="Хранилище Android недоступно. Разблокируйте телефон и повторите попытку.";draw();}});
            }
        });
    }
    private void welcome(){
        if(vault==null||!Vault.signed(vault.selected())||prefs.getBoolean("welcomed",false))return;
        prefs.edit().putBoolean("welcomed",true).apply();
        new AlertDialog.Builder(this).setTitle("Аккаунт подключён")
            .setMessage("Правка и перевод текста расходуют лимит вашего плана ChatGPT или доступные кредиты.")
            .setPositiveButton("Готово",null).setNeutralButton("Лимиты",(d,w)->usage()).show();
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
        if(settings)header("Настройки",()->navigate(false,tab),null);
        else header("Диктовка 27",null,()->navigate(true,tab));
        if(!busy.isEmpty()){
            LinearLayout panel=card(Glass.ICE);h(panel,busy);
            if(pending!=null){
                desc(panel,"Завершите вход в браузере в течение пяти минут.");
                button(panel,"Отменить вход",Glass.FROST,NAVY,()->{Login l=pending;if(l!=null)l.cancel();});
            }
            return;
        }
        if(!settings)choices(body,new String[]{"Диктовка","Разговор"},tab,true,i->navigate(false,i));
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
                h(a,preparing?"Подготовка распознавания…":"Не удалось установить модель");
                if(!preparing){
                    desc(a,"Для установки требуется 250 МБ свободного места.");
                    button(a,"Повторить",Glass.BLUE,WHITE,()->{prepare();draw();});
                }
            }else if(!mic()){
                LinearLayout a=card(Glass.ICE);h(a,"Доступ к микрофону");
                desc(a,"Запись начинается при нажатии на микрофон.");
                button(a,"Разрешить доступ",Glass.BLUE,WHITE,this::requestMic);
            }else if(!Dictation.connected){
                LinearLayout a=card(Glass.ICE);h(a,"Голосовой ввод");
                desc(a,"Включите «Диктовку 27» в специальных возможностях Android. Микрофон появится над клавиатурой.");
                button(a,"Включить службу",Glass.BLUE,WHITE,this::accessibility);
                button(a,"Настройка на vivo",Glass.FROST,TEAL,this::help);
            }else if(!signed&&!offline){
                LinearLayout a=card(Glass.ICE);
                h(a,"Обработка текста");
                desc(a,"Для правки в ChatGPT передаётся текст. Аудио остаётся на телефоне.");
                button(a,"Войти в ChatGPT",Glass.BLUE,WHITE,()->signIn(saved()));
                button(a,"Диктовать без сети",Glass.FROST,TEAL,()->mode(true));
            }else{
                LinearLayout main=card(Glass.ICE);
                LinearLayout ready=row(main,0);
                TextView status=label(ready,"Готово к работе",19,NAVY,true,0);
                status.setCompoundDrawables(glyph(R.drawable.wave,24,0xff00755e),null,null,null);
                status.setCompoundDrawablePadding(dp(9));
                button(main,"Проверить диктовку",Glass.BLUE,WHITE,this::demo);
                LinearLayout form=card(Glass.ICE);
                h(form,"Обработка текста");
                choices(form,new String[]{"Без правки","С ChatGPT"},offline?0:1,false,i->{
                    if(i==1&&!signed){
                        new AlertDialog.Builder(this).setTitle("Правка в ChatGPT")
                            .setMessage("Для правки в ChatGPT передаётся распознанный текст. Аудио остаётся на телефоне.")
                            .setPositiveButton("Войти",(d,w)->signIn(saved(),true)).setNegativeButton("Отмена",null).show();
                    }else mode(i==0);
                });
                {
                    action(form,offline?"Стиль в ChatGPT":"Стиль",Options.STYLES[Options.style(prefs.getInt("style",0))],
                        ()->choose("Стиль сообщения","style",Options.STYLES));
                    line(form);
                    action(form,"Лексика",Options.WORDS[Options.words(prefs.getInt("words",0))],
                        ()->choose("Лексика","words",Options.WORDS));
                    line(form);
                }
                int pause=prefs.getInt("pause",1500);
                label(form,"Остановка записи",17,NAVY,true,14);
                choices(form,new String[]{"Пауза 1,5 с","Пауза 3 с","Вручную"},pause==0?2:pause==3000?1:0,false,i->{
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
        icon(top,R.drawable.clear,"Закрыть",false,d::dismiss);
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
    private void preferences(JSONObject user,boolean signed){
        LinearLayout app=card(Glass.ICE);
        boolean audio=prefs.getBoolean("sound",true);
        Switch sound=new Switch(this);
        sound.setText("Звук переключения");sound.setTextColor(NAVY);sound.setTextSize(16);sound.setMinHeight(dp(48));
        sound.setSwitchPadding(dp(10));sound.setChecked(audio);sound.setSoundEffectsEnabled(false);
        sound.setOnCheckedChangeListener((v,on)->{prefs.edit().putBoolean("sound",on).apply();if(on)feedback.tap();});
        app.addView(sound,box(0));
        LinearLayout account=card(Glass.ICE);h(account,"ChatGPT");
        if(signed){
            action(account,"Аккаунты","",this::accounts);line(account);
            String model=selectedName(user);
            action(account,"Модель",model.isEmpty()?"Выбрать":model,
                ()->task("Загрузка моделей…",()->{Account.catalog(getApplicationContext());return "";},true));
            line(account);action(account,"Расход и лимиты","",this::usage);line(account);
            action(account,"Проверить подключение","",this::testConnection);
        }else{
            action(account,"Войти в ChatGPT","",()->signIn(saved()));
            if(vault!=null&&vault.users.length()>0){line(account);action(account,"Аккаунты","",this::accounts);}
        }
        LinearLayout details=card(Glass.ICE);
        action(details,"Как пользоваться","",this::instructions);line(details);
        action(details,"Настройка на vivo","",this::help);line(details);
        action(details,"О приложении","1.1",this::about);
    }
    private void testConnection(){
        new AlertDialog.Builder(this).setTitle("Проверка подключения")
            .setMessage("В ChatGPT будет отправлена тестовая фраза «привет я буду через десять минут». Запрос расходует лимит плана.")
            .setPositiveButton("Проверить",(d,w)->task("Проверка подключения…",()->{
                Account.correct(getApplicationContext(),"привет я буду через десять минут",new java.util.concurrent.atomic.AtomicBoolean());
                return "Подключение к ChatGPT установлено.";
            },false)).setNegativeButton("Отмена",null).show();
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
        try{startActivity(intent);}catch(Exception e){Toast.makeText(this,"Откройте настройки вручную.",Toast.LENGTH_LONG).show();}
    }
    private void usage(){open(new Intent(Intent.ACTION_VIEW,Uri.parse("https://chatgpt.com/settings/usage")));}
    private void accessibility(){open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));}
    private void instructions(){
        message("Как пользоваться","Диктовка\nНажмите на микрофон над клавиатурой. Повторное нажатие завершает запись, удержание отменяет её. Одна запись длится до 30 секунд.\n\nУдерживайте микрофон до начала записи, чтобы перенести его на другой край экрана.\n\nПравка\nЕсли связь прервалась, в течение 15 секунд можно вставить исходный текст. Перед отправкой проверьте имена и числа.\n\nРазговор\nВыберите два языка. Нажмите на микрофон рядом с языком говорящего. Для перевода нужен доступ к ChatGPT.");
    }
    private void help(){
        new AlertDialog.Builder(this).setTitle("Настройка на vivo")
            .setMessage("Включите «Диктовку 27» в специальных возможностях Android. Текущую клавиатуру можно оставить.\n\nЕсли Android ограничил доступ, откройте сведения о приложении. Пункт «Разрешить ограниченные настройки» может находиться в меню справа вверху. Предоставляйте доступ только доверенным приложениям.\n\nЕсли микрофон пропадает после блокировки экрана, проверьте автозапуск, работу в фоне и энергосбережение в OriginOS.")
            .setPositiveButton("Закрыть",null).setNeutralButton("Сведения о приложении",(d,w)->info()).show();
    }
    private void about(){
        message("Диктовка 27 · 1.1","Голосовой ввод и перевод речи.\n\nДиктовка\nРусская речь распознаётся на устройстве. Для расстановки пробелов приложение проверяет соседние с курсором символы. Переписка не передаётся.\n\nРазговор\nДругие языки распознаёт служба Android. Для сетевого распознавания требуется отдельное подтверждение. Озвучивание зависит от установленных голосов.\n\nОбработка данных\nДля правки и перевода в OpenAI передаётся текст текущей фразы. Приложение не сохраняет аудио и историю на диске. Данные входа защищены Android Keystore.\n\nМодуль распознавания основан на «Говоруне 2» 2.3.2, © 2025–2026 Dmitrii Kiselev, MIT. GigaAM v4 и Silero VAD. Лицензии включены в приложение.");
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
                runOnUiThread(()->{if(foreground)new AlertDialog.Builder(this).setTitle("Выбор модели")
                    .setItems(names,(d,i)->task("Сохранение…",()->{Account.model(getApplicationContext(),v.current(),slugs[i]);return "";},false)).show();});
            }catch(Exception ignored){}
        });
    }
    private void accounts(){
        if(vault==null)return;
        ArrayList<String> ids=new ArrayList<>(),labels=new ArrayList<>();
        for(Iterator<String> it=vault.users.keys();it.hasNext();){
            String id=it.next();JSONObject p=vault.users.optJSONObject(id);
            ids.add(id);labels.add((id.equals(vault.current())?"✓  ":"")+p.optString("email","Незавершённый вход")+"   · "+id.substring(Math.max(0,id.length()-4)));
        }
        labels.add("Добавить другой аккаунт");
        new AlertDialog.Builder(this).setTitle("Аккаунты ChatGPT").setItems(labels.toArray(new String[0]),(d,i)->{
            if(i==ids.size()){signIn(null);return;}
            String id=ids.get(i);
            JSONObject p=vault.users.optJSONObject(id);
            if(!p.has("access_token")){signIn(id);return;}
            new AlertDialog.Builder(this).setTitle(p.optString("email")).setItems(new String[]{"Выбрать аккаунт","Войти повторно","Выйти"},(dialog,j)->{
                if(j==1){signIn(id);return;}
                if(j==2)task("Выход из аккаунта…",()->Account.logout(getApplicationContext(),id)?"Выход выполнен.":"Вы вышли на этом устройстве. Проверьте доступ в настройках ChatGPT.",false);
                else task("Подключение…",()->{if(!Vault.signed(p))throw httpError(403);Account.choose(getApplicationContext(),id);return "";},false);
            }).show();
        }).show();
    }
    private void signIn(String id){signIn(id,false);}
    private void signIn(String id,boolean switchMode){
        task("Вход в ChatGPT…",()->{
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
                    Map<String,String> params=l.receive();l.close();pending=null;busy="Проверка доступа…";Engine.ui.post(Home::update);
                    Account.finish(getApplicationContext(),l,params);
                    if(switchMode&&!l.cancelled)prefs.edit().putBoolean("offline",false).apply();
                    return "";
                }catch(Exception e){if(l.cancelled)return "Вход отменён. Для входа нужен системный браузер.";throw e;}
                finally{pending=null;}
            }
        },false);
    }
}
