package dev.diktovka27;

import android.app.AlertDialog;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import android.window.OnBackInvokedDispatcher;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static dev.diktovka27.Ui.t;

/** Read-only text handoff. No result or editor command goes back to the sender. */
public final class SmartReply extends Page implements Engine.Listener {
    static final String OWN_FIELD="dev.diktovka27.reply", OPEN=OWN_FIELD+".OPEN", ORIGIN=OWN_FIELD+".origin";
    interface Generator {
        String run(Context context,String data,String instructions,AtomicBoolean cancel) throws Exception;
    }
    Generator generator=Account::process;
    private SharedPreferences prefs;
    private static final class State {
        String messages="",hint="",sample="",owner;
        String[] drafts;
        int language,words,irony;
        boolean expanded;
    }
    private State state;
    private EditText messages,hint,sample;
    private TextView status;
    private Button generate,mic,cancel;
    private Engine.Take take;
    private AtomicBoolean request;
    private boolean foreground;
    private final Runnable timeout=()->stop(t(R.string.timeout));

    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        setRecentsScreenshotEnabled(false);
        prefs=getSharedPreferences("prefs",MODE_PRIVATE);
        state=(State)getLastNonConfigurationInstance();
        String error="";
        if(state==null){
            state=new State();
            state.language=Options.valid(prefs.getInt("replyLanguage",0),Options.LANG.length+1);
            state.words=Options.valid(prefs.getInt("replyWords",0),3);
            state.irony=Options.valid(prefs.getInt("replyIrony",0),3);
            try{
                Intent i=getIntent();
                if(OPEN.equals(i.getAction()))state.owner=i.getStringExtra(ORIGIN);
                else if(Intent.ACTION_PROCESS_TEXT.equals(i.getAction()))state.owner=getCallingPackage();
                state.messages=incoming(i);
            }catch(RuntimeException malformed){error=t(R.string.reply_limit);}
        }
        setIntent(new Intent());
        setResult(RESULT_CANCELED);
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT,this::back);
        if(state.drafts==null)compose(error);else results();
    }
    // Only keep the text in memory across a rotation, never in the saved-state bundle.
    @Override public Object onRetainNonConfigurationInstance(){capture();return state;}
    @Override protected void onResume(){super.onResume();foreground=true;}
    @Override protected void onPause(){
        foreground=false;
        if(take!=null || request!=null)stop(t(R.string.interrupted));
        super.onPause();
    }
    private void back(){
        if(request!=null || take!=null){stop("");return;}
        if(state.drafts!=null){state.drafts=null;compose("");}
        else finish();
    }
    static String incoming(Intent i){
        String action=i.getAction();
        if(Intent.ACTION_PROCESS_TEXT.equals(action))
            return Replies.join(Collections.singletonList(i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)));
        if(!Intent.ACTION_SEND.equals(action) && !Intent.ACTION_SEND_MULTIPLE.equals(action))return "";
        ArrayList<CharSequence> values=null;
        if(Intent.ACTION_SEND_MULTIPLE.equals(action))values=i.getCharSequenceArrayListExtra(Intent.EXTRA_TEXT);
        if(values!=null && !values.isEmpty())return Replies.join(values);
        CharSequence value=i.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if(value!=null && value.length()!=0)return Replies.join(Collections.singletonList(value));
        return clip(i.getClipData());
    }
    private static String clip(ClipData data){
        if(data==null)return "";
        if(data.getItemCount()>Replies.MAX_ITEMS)throw new IllegalArgumentException();
        List<CharSequence> items=new ArrayList<>();
        // Never resolve an incoming URI or launch an embedded intent.
        for(int k=0;k<data.getItemCount();k++)items.add(data.getItemAt(k).getText());
        return Replies.join(items);
    }
    private void paste(){
        try{
            String text=clip(getSystemService(ClipboardManager.class).getPrimaryClip());
            if(text.isEmpty()){status.setText(t(R.string.reply_empty_clip));return;}
            String joined=Replies.join(Arrays.asList(messages.getText(),text));
            messages.setText(joined);messages.setSelection(joined.length());
            status.setText("");
        }catch(RuntimeException ex){status.setText(t(R.string.reply_limit));}
    }
    private EditText field(LinearLayout panel,int name,int lines,int limit,String text){
        EditText e=input(panel,t(name),lines,limit);
        e.setPrivateImeOptions(OWN_FIELD);
        e.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO);
        e.setText(text);e.setSelection(text.length());
        return e;
    }
    private void capture(){
        if(messages==null)return;
        state.messages=messages.getText().toString();
        state.hint=hint.getText().toString();
        state.sample=sample.getText().toString();
    }
    private void hideKeyboard(){
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(root.getWindowToken(),0);
    }
    private void startPage(int title){
        body.removeAllViews();footer.removeAllViews();footer.setVisibility(View.VISIBLE);
        messages=hint=sample=null;mic=null;
        header(t(title),this::back,null);
        scroll.scrollTo(0,0);
    }
    private void footer(int title,String error){
        status=label(footer,error,14,TEAL,true,5);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        generate=button(footer,t(title),Glass.BLUE,WHITE,this::generate);
        generate.setFilterTouchesWhenObscured(true);
        cancel=button(footer,t(R.string.cancel),Glass.FROST,TEAL,()->stop(""));
        cancel.setVisibility(View.GONE);
    }
    private void compose(String error){
        startPage(R.string.smart_reply);
        LinearLayout source=card(Glass.ICE);
        LinearLayout top=row(source,0);
        label(top,t(R.string.reply_source),18,NAVY,true,0).setLayoutParams(weight());
        icon(top,R.drawable.clear,t(R.string.reply_clear),false,()->{messages.setText("");status.setText("");});
        messages=field(source,R.string.reply_source_hint,2,Replies.CONTEXT,state.messages);
        button(source,t(R.string.reply_paste),Glass.FROST,TEAL,this::paste);
        LinearLayout intention=card(Glass.ICE);
        h(intention,t(R.string.reply_hint));
        hint=field(intention,R.string.reply_hint_example,2,Replies.HINT,state.hint);
        mic=button(intention,t(R.string.reply_voice),Glass.FROST,TEAL,this::voice);
        mic.setCompoundDrawablesRelative(glyph(R.drawable.microphone,21,TEAL),null,null,null);
        mic.setCompoundDrawablePadding(dp(6));

        LinearLayout options=card(Glass.ICE);
        String[] languages=new String[Options.LANG.length+1];
        languages[0]=t(R.string.reply_auto);
        for(int i=1;i<languages.length;i++)languages[i]=Ui.language(i-1);
        setting(options,R.string.reply_language,languages,state.language,"replyLanguage",v->state.language=v);
        line(options);
        String[] vocabulary={t(R.string.no_swearing),t(R.string.reply_mild),t(R.string.swearing)};
        String[] irony={t(R.string.reply_off),t(R.string.reply_light),t(R.string.reply_sharp)};
        LinearLayout more=column();
        action(options,t(R.string.reply_personalize),state.expanded?t(R.string.reply_hide):t(R.string.reply_show),()->{
            capture();state.expanded=!state.expanded;int pos=scroll.getScrollY();
            compose("");scroll.post(()->scroll.scrollTo(0,pos));
        });
        options.addView(more,box(0));
        line(more);
        setting(more,R.string.vocabulary,vocabulary,state.words,"replyWords",v->state.words=v);
        line(more);
        setting(more,R.string.reply_sarcasm,irony,state.irony,"replyIrony",v->state.irony=v);
        line(more);
        label(more,t(R.string.reply_personal),17,NAVY,true,12);
        desc(more,t(R.string.reply_example_info)+" "+Ui.styles()[Options.style(prefs.getInt("style",0))]+".");
        sample=field(more,R.string.reply_example,2,Replies.SAMPLE,state.sample);
        more.setVisibility(state.expanded?View.VISIBLE:View.GONE);
        if(!state.expanded && !state.sample.trim().isEmpty())label(options,t(R.string.reply_example_on),14,TEAL,true,4);
        label(body,t(R.string.reply_privacy),14,GRAY,false,14);
        footer(R.string.reply_generate,error);
    }
    private void setting(LinearLayout box,int title,String[] names,int selected,String key,java.util.function.IntConsumer assign){
        action(box,t(title),names[selected],()->new AlertDialog.Builder(this).setTitle(t(title))
            .setSingleChoiceItems(names,selected,(d,i)->{
                d.dismiss();capture();assign.accept(i);prefs.edit().putInt(key,i).apply();
                int pos=scroll.getScrollY();compose("");scroll.post(()->scroll.scrollTo(0,pos));
            }).setNegativeButton(t(R.string.cancel),null).show());
    }
    private void enabled(View v,boolean yes){
        v.setEnabled(yes);
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++)enabled(group.getChildAt(i),yes);
        }
    }
    private void busy(String text){
        hideKeyboard();
        enabled(body,false);
        generate.setVisibility(View.GONE);cancel.setVisibility(View.VISIBLE);
        status.setText(text);
        Engine.ui.postDelayed(timeout,100000);
    }
    private void stop(String message){
        if(take!=null)take.cancel.set(true);
        if(request!=null)request.set(true);
        take=null;request=null;
        Engine.ui.removeCallbacks(timeout);
        enabled(body,true);
        status.setText(message);generate.setVisibility(View.VISIBLE);cancel.setVisibility(View.GONE);
        if(mic!=null)mic.setText(t(R.string.reply_voice));
    }
    private void voice(){
        if(take!=null){
            take.stop.set(true);mic.setEnabled(false);status.setText(t(R.string.finishing));return;
        }
        if(!foreground || request!=null)return;
        if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},27);return;
        }
        busy(t(R.string.local_recording));
        take=new Engine.Take(this,true);
        mic.setEnabled(true);mic.setText(t(R.string.stop));
        Engine.start(getApplicationContext(),take,this);
    }
    @Override public void progress(Engine.Take t,boolean active,String text){
        if(t!=take || !foreground || (active && t.stop.get()))return;
        status.setText(text);
        if(!active)mic.setEnabled(false);
    }
    @Override public void result(Engine.Take t,String raw,String corrected,String error){
        if(t!=take || !foreground)return;
        stop(error==null?"":error);
        if(error!=null)return;
        String old=hint.getText().toString().trim();
        String text=old.isEmpty()?raw:old+" "+raw;
        if(text.length()>Replies.HINT){status.setText(t(R.string.reply_hint_long));return;}
        hint.setText(text);hint.setSelection(text.length());
    }

    private void generate(){
        if(!foreground || take!=null || request!=null)return;
        capture();
        if(!Replies.valid(state.messages,Replies.CONTEXT)){
            status.setText(t(R.string.reply_required));return;
        }
        final String data;
        try{data=Replies.content(state.messages.trim(),state.hint.trim(),state.sample.trim(),state.drafts);}
        catch(Exception e){status.setText(t(R.string.reply_limit));return;}
        String instructions=Replies.instructions(state.language,state.words,state.irony,prefs.getInt("style",0),state.drafts!=null);
        busy(t(R.string.reply_wait));
        AtomicBoolean id=new AtomicBoolean();
        request=id;
        Context app=getApplicationContext();
        Engine.remote.execute(()->{
            try{
                String response=generator.run(app,data,instructions,id);
                if(id.get())return;
                String[] choices=Replies.parse(response);
                Engine.ui.post(()->{
                    if(id!=request || !foreground)return;
                    stop("");state.drafts=choices;results();
                });
            }catch(Exception e){
                Engine.ui.post(()->{if(id==request && foreground)stop(Network.message(e));});
            }
        });
    }
    private void results(){
        startPage(R.string.reply_variants);
        label(body,t(R.string.reply_check),15,GRAY,false,10);
        int[] names={R.string.business,R.string.friendly,R.string.brief,R.string.reply_humor,R.string.reply_personal};
        for(int i=0;i<names.length;i++){
            int index=i;
            LinearLayout panel=card(Glass.ICE);
            LinearLayout top=row(panel,0);
            String name=t(names[i]);
            label(top,name,18,TEAL,true,0).setLayoutParams(weight());
            TextView value=label(panel,state.drafts[i],18,NAVY,false,4);
            value.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
            icon(top,R.drawable.edit_text,t(R.string.reply_edit)+" · "+name,false,()->edit(index,value));
            icon(top,R.drawable.copy_text,t(R.string.reply_copy)+" · "+name,false,()->copy(state.drafts[index]));
            boolean useService=Dictation.connected;
            Button b=button(panel,t(useService?R.string.reply_insert:R.string.reply_copy_close),
                Glass.FROST,TEAL,()->insert(state.drafts[index],useService));
            b.setFilterTouchesWhenObscured(true);
        }
        label(body,t(R.string.reply_more_note),14,GRAY,false,12);
        footer(R.string.reply_more,"");
    }
    private void edit(int index,TextView value){
        LinearLayout box=column();box.setPadding(dp(18),0,dp(18),0);
        EditText draft=field(box,R.string.enter_text,3,Replies.RESULT,state.drafts[index]);
        AlertDialog d=new AlertDialog.Builder(this).setTitle(t(R.string.reply_edit)).setView(box)
            .setPositiveButton(t(R.string.done),null).setNegativeButton(t(R.string.cancel),null).create();
        d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String text=draft.getText().toString().trim();
            if(!Replies.valid(text,Replies.RESULT)){draft.setError(t(R.string.invalid_text));return;}
            state.drafts[index]=text;value.setText(text);d.dismiss();
        });
        draft.requestFocus();
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    }
    private boolean copy(String text){
        try{
            ClipData data=ClipData.newPlainText(t(R.string.smart_reply),text);
            PersistableBundle extras=new PersistableBundle();
            extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE,true);
            data.getDescription().setExtras(extras);
            getSystemService(ClipboardManager.class).setPrimaryClip(data);
            status.setText(t(R.string.reply_copied));
            return true;
        }catch(RuntimeException e){status.setText(t(R.string.insert_failed));return false;}
    }
    private void insert(String text,boolean useService){
        if(!foreground || request!=null)return;
        if(!useService){if(copy(text))finish();return;}
        if(!Dictation.stage(text,state.owner)){status.setText(t(R.string.insert_failed));return;}
        Toast.makeText(this,t(R.string.reply_tap),Toast.LENGTH_LONG).show();
        finish();
    }
}
