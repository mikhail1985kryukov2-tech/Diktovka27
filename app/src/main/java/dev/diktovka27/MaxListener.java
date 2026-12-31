package dev.diktovka27;

import android.app.*;
import android.content.*;
import android.os.*;
import android.service.notification.*;
import java.util.concurrent.*;
import static dev.diktovka27.MaxInbox.*;
import static dev.diktovka27.Ui.t;

/** Connected only after the Android notification-access grant. State transitions run on main. */
public final class MaxListener extends NotificationListenerService implements MaxInbox.Port {
    static final String CHANNEL="max_review";
    private static final int NOTICE=2707;
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private static MaxListener active;
    private final Handler timer=new Handler(Looper.getMainLooper());
    final MaxInbox inbox=new MaxInbox(this);
    private MaxRules rules;
    private int shown;

    static MaxListener instance(){return active;}
    static boolean allowed(Context c){
        return c.getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(
            new ComponentName(c,MaxListener.class));
    }
    @Override public void onListenerConnected(){
        super.onListenerConnected();
        if(active!=null && active!=this)active.stop();
        active=this;
        rules=new MaxRules(this);
        getSystemService(NotificationManager.class).cancel(NOTICE);
        snapshot();
    }
    static void toggle(Context c,boolean on){
        new MaxRules(c).enable(on);
        if(active!=null)active.snapshot();
        else if(on && allowed(c))requestRebind(new ComponentName(c,MaxListener.class));
    }
    static void pauseForAccountChange(Context c){
        if(new MaxRules(c).enabled())toggle(c,false);
    }
    static void save(Context c,Rule rule){
        new MaxRules(c).save(rule);
        if(active!=null)active.inbox.ruleChanged(rule.id);
    }
    private void snapshot(){
        timer.removeCallbacksAndMessages(null);inbox.clear();
        if(!enabled())return;
        try{
            StatusBarNotification[] all=getActiveNotifications();
            if(all!=null)for(StatusBarNotification sbn:all)accept(sbn,false);
        }catch(RuntimeException ignored){inbox.clear();}
    }
    private void stop(){
        if(active!=this)return;
        active=null;timer.removeCallbacksAndMessages(null);inbox.clear();
    }
    @Override public void onListenerDisconnected(){stop();super.onListenerDisconnected();}
    @Override public void onDestroy(){stop();super.onDestroy();}
    @Override public void onNotificationPosted(StatusBarNotification sbn){
        if(MaxNotification.source(sbn) && enabled())accept(sbn,true);
    }
    @Override public void onNotificationRemoved(StatusBarNotification sbn){
        if(MaxNotification.source(sbn))inbox.remove(sbn.getKey());
    }
    private void accept(StatusBarNotification sbn,boolean posted){
        if(!MaxNotification.source(sbn))return;
        MaxNotification data=MaxNotification.read(sbn);
        if(data==null || rules.handled(data.message)){inbox.remove(sbn.getKey());return;}
        long age=System.currentTimeMillis()-data.message.timestamp;
        if(age>TTL || age< -30_000){inbox.remove(sbn.getKey());return;}
        inbox.receive(data.message,posted && age<=90_000);
    }
    @Override public boolean enabled(){return active==this && rules.enabled() && allowed(this);}
    @Override public long now(){return SystemClock.elapsedRealtime();}
    @Override public Rule rule(MaxInbox.Message message){return rules.find(message);}
    @Override public boolean cooling(String id){return rules.cooling(id);}
    @Override public void later(long delay,Runnable task){timer.postDelayed(task,delay);}
    @Override public void generate(Ticket ticket){
        // Let rapid message edits coalesce before sending any text to the model.
        timer.postDelayed(()->{
            if(inbox.generating(ticket))worker.execute(()->request(ticket));
        },800);
    }
    private void request(Ticket ticket){
        if(ticket.cancelled.get())return;
        try{
            String input=ticket.message.text;
            String response=Account.process(getApplicationContext(),MaxAi.content(input),
                MaxAi.instructions(ticket.rule.tone),ticket.cancelled);
            if(ticket.cancelled.get())return;
            MaxAi draft=MaxAi.parse(input,response);
            timer.post(()->inbox.generated(ticket,draft));
        }catch(Exception e){
            if(!ticket.cancelled.get())timer.post(()->inbox.failed(ticket,
                e instanceof IllegalArgumentException?t(R.string.mx_bad):Network.message(e)));
        }
    }
    @Override public boolean deliver(MaxInbox.Message expected,String reply){
        boolean sent=false;
        try{
            if(enabled()){
                StatusBarNotification[] live=getActiveNotifications(new String[]{expected.key});
                MaxNotification data=live!=null && live.length==1?MaxNotification.read(live[0]):null;
                if(data!=null && !rules.handled(expected) &&
                        System.currentTimeMillis()-expected.timestamp<TTL){
                    sent=data.deliver(this,expected,reply);
                    if(sent)rules.delivered(expected);
                }
            }
        }catch(RuntimeException invalid){/* A revoked listener or a removed action is terminal. */}
        if(!sent)MaxSecretary.failedSend(this);
        return sent;
    }

    @Override public void changed(){
        int waiting=0;
        for(Ticket ticket:inbox.items())
            if(ticket.stage==Stage.REVIEW || ticket.stage==Stage.COUNTDOWN || ticket.stage==Stage.ERROR)waiting++;
        MaxSecretary.refresh();
        if(waiting==shown)return;
        shown=waiting;
        NotificationManager manager=getSystemService(NotificationManager.class);
        if(waiting==0){manager.cancel(NOTICE);return;}
        if(!manager.areNotificationsEnabled())return;
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,t(R.string.mx_title),NotificationManager.IMPORTANCE_DEFAULT));
        Intent open=new Intent(this,MaxSecretary.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap=PendingIntent.getActivity(this,0,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        // No names, quotes, reply text or one-tap Send on the lock screen.
        Notification notice=new Notification.Builder(this,CHANNEL)
            .setSmallIcon(R.drawable.smart_reply).setContentTitle(t(R.string.mx_title))
            .setContentText(t(R.string.mx_check)).setContentIntent(tap)
            .setVisibility(Notification.VISIBILITY_SECRET).setOnlyAlertOnce(true)
            .setAutoCancel(true).setNumber(waiting).setTimeoutAfter(TTL).build();
        try{manager.notify(NOTICE,notice);}catch(SecurityException ignored){/* in-app review remains available */}
    }
}
