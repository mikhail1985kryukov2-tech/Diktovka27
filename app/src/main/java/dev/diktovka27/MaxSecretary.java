package dev.diktovka27;

import android.app.*;
import android.content.*;
import android.os.Bundle;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.lang.ref.WeakReference;
import java.util.*;
import static dev.diktovka27.MaxInbox.*;
import static dev.diktovka27.Ui.t;

/** Private screen. A notification can open this screen but cannot approve a draft. */
public final class MaxSecretary extends Page {
    private static WeakReference<MaxSecretary> current=new WeakReference<>(null);
    private MaxRules rules;
    private AlertDialog editor;
    private Ticket editing;
    private final Runnable redraw=this::draw;

    static void refresh(){
        MaxSecretary page=current.get();
        if(page!=null){
            page.root.removeCallbacks(page.redraw);
            page.root.post(page.redraw);
        }
    }
    static void failedSend(Context c){Toast.makeText(c,t(R.string.mx_stale),Toast.LENGTH_LONG).show();}
    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        setRecentsScreenshotEnabled(false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        root.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        rules=new MaxRules(this);
    }
    @Override protected void onResume(){
        super.onResume();current=new WeakReference<>(this);draw();
    }
    @Override protected void onPause(){
        if(current.get()==this)current.clear();
        root.removeCallbacks(redraw);super.onPause();
    }
    @Override protected void onDestroy(){
        if(editor!=null)editor.dismiss();
        super.onDestroy();
    }
    private void access(){
        try{startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));}
        catch(ActivityNotFoundException missing){message(t(R.string.mx_access),t(R.string.mx_access_hint));}
    }
    private void alerts(){
        if(shouldShowRequestPermissionRationale(android.Manifest.permission.POST_NOTIFICATIONS)
                || !getSharedPreferences("prefs",MODE_PRIVATE).getBoolean("mxAsked",false)){
            getSharedPreferences("prefs",MODE_PRIVATE).edit().putBoolean("mxAsked",true).apply();
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},27);
        }else startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));
    }
    private void enable(){
        modal().setTitle(t(R.string.mx_consent)).setMessage(t(R.string.mx_privacy))
            .setPositiveButton(t(R.string.mx_start),(d,w)->{
                if(!MaxListener.allowed(this)){access();return;}
                MaxListener.toggle(this,true);draw();
            }).setNegativeButton(t(R.string.cancel),null).show();
    }
    private static String labelFor(Rule rule){
        return rule.name+(rule.id.isEmpty()?"":"  ·  "+rule.id.substring(0,Math.min(6,rule.id.length())));
    }
    private static String mode(Mode mode){
        return t(mode==Mode.AUTO?R.string.mx_auto:mode==Mode.APPROVE?R.string.mx_confirm:R.string.mx_none);
    }
    private static String tone(MaxAi.Tone tone){
        return t(tone==MaxAi.Tone.BUSINESS?R.string.business:tone==MaxAi.Tone.FRIENDLY?R.string.friendly:R.string.brief);
    }

    private void draw(){
        int y=scroll.getScrollY();
        body.removeAllViews();
        header(t(R.string.mx_title),this::finish,null);
        MaxListener listener=MaxListener.instance();
        boolean allowed=MaxListener.allowed(this),on=rules.enabled();
        LinearLayout setup=card(Glass.ICE);
        h(setup,t(!on?R.string.mx_off:!allowed || listener==null?R.string.mx_paused:R.string.mx_on));
        if(!on)desc(setup,t(R.string.mx_intro));
        if(!allowed){
            desc(setup,t(R.string.mx_access_hint));
            button(setup,t(R.string.mx_access),Glass.BLUE,WHITE,this::access);
        }else if(!on)button(setup,t(R.string.mx_start),Glass.BLUE,WHITE,this::enable);
        else if(listener==null)desc(setup,t(R.string.service_waiting));
        if(on){
            button(setup,t(R.string.mx_stop),Glass.FROST,TEAL,()->{MaxListener.toggle(this,false);draw();});
            if(!getSystemService(NotificationManager.class).areNotificationsEnabled())
                button(setup,t(R.string.mx_alerts),Glass.NIGHT,WHITE,this::alerts);
        }
        drawLists(on && allowed && listener!=null?listener.inbox:null);
        LinearLayout privacy=card(Glass.FROST);
        h(privacy,t(R.string.privacy));
        desc(privacy,t(R.string.mx_privacy));
        if(allowed)action(privacy,t(R.string.mx_access),"Android",this::access);
        scroll.post(()->scroll.scrollTo(0,y));
    }

    void drawLists(MaxInbox inbox){
        List<Ticket> items=inbox==null?Collections.emptyList():inbox.items();
        if(editing!=null && !items.contains(editing) && editor!=null)editor.dismiss();
        boolean heading=false;
        if(!items.isEmpty())Collections.reverse(items);
        for(Ticket item:items)if(item.stage!=Stage.NEW){
            if(!heading)label(body,t(R.string.mx_drafts),19,NAVY,true,18).setAccessibilityHeading(true);
            heading=true;ticket(inbox,item);
        }
        LinearLayout saved=card(Glass.ICE);
        h(saved,t(R.string.mx_rules));
        List<Rule> contacts=rules.saved();
        if(contacts.isEmpty())desc(saved,t(R.string.mx_no_rules));
        for(Rule r:contacts){
            boolean verified=true;
            for(Ticket item:items)if(r.matches(item.message))verified=item.message.canAuto;
            final boolean canAuto=verified;
            line(saved);
            action(saved,labelFor(r),mode(r.mode),()->configure(r,canAuto));
        }
        LinearLayout recent=card(Glass.FROST);
        h(recent,t(R.string.mx_recent));desc(recent,t(R.string.mx_help));
        desc(recent,t(R.string.mx_tip));
        for(Ticket item:items)if(item.stage==Stage.NEW)ticket(inbox,item);
    }

    private void ticket(MaxInbox inbox,Ticket item){
        LinearLayout panel=card(item.stage==Stage.COUNTDOWN?Glass.AMBER:Glass.ICE);
        h(panel,labelFor(item.rule));
        TextView quote=desc(panel,item.message.text);
        quote.setMaxLines(3);quote.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if(item.stage==Stage.THINKING)desc(panel,t(R.string.mx_wait));
        if(item.stage==Stage.ERROR)desc(panel,item.error.isEmpty()?t(R.string.mx_failed):item.error);
        if(item.stage==Stage.COUNTDOWN || item.stage==Stage.REVIEW){
            boolean automatic=item.stage==Stage.COUNTDOWN;
            TextView status=label(panel,t(R.string.mx_review),15,TEAL,true,12);
            if(automatic)countdown(status,item);
            label(panel,item.reply,17,NAVY,false,8);
            button(panel,t(automatic?R.string.mx_hold:R.string.mx_edit),Glass.BLUE,WHITE,()->{
                inbox.hold(item);
                if(!item.cancelled.get() && item.stage==Stage.REVIEW)review(inbox,item);
            });
        }
        if(item.stage!=Stage.NEW)
            button(panel,t(R.string.mx_undo),Glass.FROST,TEAL,()->inbox.dismiss(item));
        if(item.message.id.isEmpty())desc(panel,t(R.string.mx_unstable));
        else{
            if(!item.message.canAuto)desc(panel,t(R.string.mx_uncertain));
            action(panel,t(R.string.mx_configure),mode(item.rule.mode),()->configure(item.rule,item.message.canAuto));
        }
        if(item.stage==Stage.NEW || item.stage==Stage.ERROR)
            button(panel,t(R.string.mx_once),Glass.NIGHT,WHITE,()->inbox.requestReview(item));
    }

    private void countdown(TextView label,Ticket ticket){
        if(ticket.stage!=Stage.COUNTDOWN || ticket.cancelled.get())return;
        long ms=ticket.due-android.os.SystemClock.elapsedRealtime();
        label.setText(getString(R.string.mx_due,Math.max(0,(ms+999)/1000)));
        if(ms>0)label.postDelayed(()->{
            if(label.isAttachedToWindow())countdown(label,ticket);
        },Math.min(ms,1000));
    }
    private RadioGroup group(LinearLayout panel,String[] options,int chosen){
        RadioGroup group=new RadioGroup(this);
        for(int i=0;i<options.length;i++){
            RadioButton radio=new RadioButton(this);
            radio.setId(View.generateViewId());radio.setText(options[i]);radio.setTextColor(NAVY);
            radio.setMinHeight(dp(48));radio.setTextSize(16);radio.setFilterTouchesWhenObscured(true);
            group.addView(radio);if(i==chosen)group.check(radio.getId());
        }
        panel.addView(group,box(6));return group;
    }
    private int selected(RadioGroup group){
        return group.indexOfChild(group.findViewById(group.getCheckedRadioButtonId()));
    }
    private ScrollView dialogBody(LinearLayout panel){
        ScrollView viewport=new ScrollView(this);
        panel.setPadding(dp(22),dp(6),dp(22),dp(15));
        viewport.addView(panel);return viewport;
    }
    private AlertDialog.Builder modal(){
        return new AlertDialog.Builder(this,dark?android.R.style.Theme_DeviceDefault_Dialog_Alert:
            android.R.style.Theme_DeviceDefault_Light_Dialog_Alert);
    }
    private void secure(AlertDialog dialog){
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();dialog.getButton(AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
    }
    private void configure(Rule rule,boolean canAuto){
        MaxListener listener=MaxListener.instance();
        if(listener!=null)for(Ticket ticket:listener.inbox.items())
            if(rule.matches(ticket.message))listener.inbox.hold(ticket);
        LinearLayout panel=column();
        RadioGroup modes=group(panel,new String[]{mode(Mode.OFF),mode(Mode.APPROVE),mode(Mode.AUTO)},rule.mode.ordinal());
        modes.getChildAt(2).setEnabled(canAuto);
        desc(panel,t(canAuto?R.string.mx_auto_hint:R.string.mx_uncertain));
        label(panel,t(R.string.mx_tone),17,NAVY,true,14);
        RadioGroup tones=group(panel,new String[]{tone(MaxAi.Tone.BRIEF),tone(MaxAi.Tone.BUSINESS),tone(MaxAi.Tone.FRIENDLY)},rule.tone.ordinal());
        secure(modal().setTitle(labelFor(rule)).setView(dialogBody(panel))
            .setNegativeButton(t(R.string.cancel),null).setPositiveButton(t(R.string.mx_save),(d,w)->{
                Mode next=Mode.values()[selected(modes)];
                if(next==Mode.AUTO && !canAuto)return;
                Rule value=new Rule(rule.id,rule.name,next,MaxAi.Tone.values()[selected(tones)]);
                if(!rule.same(value)){MaxListener.save(this,value);draw();}
            }).create());
    }
    private void review(MaxInbox inbox,Ticket item){
        LinearLayout panel=column();
        desc(panel,item.message.text);
        EditText text=input(panel,t(R.string.mx_draft),3,MaxAi.OUTPUT);
        text.setPrivateImeOptions(SmartReply.OWN_FIELD);
        text.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO);
        text.setText(item.reply);text.setSelection(text.length());
        editing=item;
        AlertDialog dialog=modal().setTitle(labelFor(item.rule))
            .setView(dialogBody(panel)).setNegativeButton(t(R.string.cancel),null)
            .setPositiveButton(t(R.string.mx_send),null).create();
        editor=dialog;
        dialog.setOnDismissListener(d->{editor=null;editing=null;});
        secure(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String reply=text.getText().toString().trim();
            if(!MaxAi.clean(reply,MaxAi.OUTPUT)){text.setError(t(R.string.mx_invalid));return;}
            v.setEnabled(false);
            if(inbox.approve(item,reply))Toast.makeText(this,t(R.string.mx_sent),Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        });
    }
}
