package dev.diktovka27;

import android.app.*;
import android.content.*;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static dev.diktovka27.MaxInbox.*;

/** This fixture receives its own RemoteInput broadcasts. No MAX account or network is involved. */
final class MaxDevice implements MaxInbox.Port {
    private static final String NAME="Тестовый контакт", KEY="fixture.reply";
    private static final String ACTION="dev.diktovka27.preview.SIMULATED_REPLY";
    final Context ctx;
    final MaxRules rules;
    final MaxInbox inbox=new MaxInbox(this);
    final AtomicReference<String> result=new AtomicReference<>();
    final CountDownLatch sent=new CountDownLatch(1);
    private final BroadcastReceiver receiver=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            Bundle values=RemoteInput.getResultsFromIntent(i);
            if(values!=null)result.set(values.getString(KEY));
            sent.countDown();
        }
    };
    private final PendingIntent dest;
    private long time=android.os.SystemClock.elapsedRealtime();
    private Runnable countdown;
    private boolean closed;
    MaxNotification sample;
    int requests,attempts,checks;
    MaxDevice(Context ctx){
        this.ctx=ctx;this.rules=new MaxRules(ctx);
        ctx.registerReceiver(receiver,new IntentFilter(ACTION),Context.RECEIVER_NOT_EXPORTED);
        dest=PendingIntent.getBroadcast(ctx,21,new Intent(ACTION).setPackage(ctx.getPackageName()),
            PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_CANCEL_CURRENT);
    }
    void close(){
        if(closed)return;
        closed=true;
        if(sample!=null)rules.save(new Rule(sample.message.id,NAME,Mode.OFF,MaxAi.Tone.BRIEF));
        ctx.unregisterReceiver(receiver);dest.cancel();
    }
    private void ok(boolean v){if(!v)throw new AssertionError("Android MAX "+(checks+1));checks++;}
    public boolean enabled(){return true;}
    public long now(){return time;}
    public Rule rule(Message m){return rules.find(m);}
    public boolean cooling(String id){return false;}
    public void later(long delay,Runnable task){if(delay==GRACE)countdown=task;}
    public void generate(Ticket t){
        requests++;
        try{inbox.generated(t,MaxAi.parse(t.message.text,"{\"reply\":\"Черновик ИИ\",\"review\":false}"));}
        catch(Exception e){throw new AssertionError(e);}
    }
    public boolean deliver(Message expected,String text){
        attempts++;return sample.deliver(ctx,expected,text);
    }
    public void changed(){}

    private StatusBarNotification notification(int test){
        Person me=new Person.Builder().setName("Я").setKey(test==14?"other-account":"self").build();
        Person contact=new Person.Builder().setName(NAME).setKey(test==4?"self":test==5?null:"other")
            .setBot(test==6).build();
        Notification.MessagingStyle chat=new Notification.MessagingStyle(me)
            .setGroupConversation(test==1)
            .addMessage(new Notification.MessagingStyle.Message("Ранее",1,contact))
            .addMessage(new Notification.MessagingStyle.Message(test==7?"Код 5555":"Привет",2,test==3?null:contact));
        Notification.Builder b=new Notification.Builder(ctx,"max-fixture")
            .setSmallIcon(android.R.drawable.ic_dialog_email).setCategory(Notification.CATEGORY_MESSAGE)
            .setStyle(chat);
        if(test==2)b.setGroup("group").setGroupSummary(true);
        Notification.Action reply=new Notification.Action.Builder((android.graphics.drawable.Icon)null,"Ответить",dest)
            .setSemanticAction(test==8?Notification.Action.SEMANTIC_ACTION_DELETE:Notification.Action.SEMANTIC_ACTION_REPLY)
            .addRemoteInput(new RemoteInput.Builder(KEY).setAllowFreeFormInput(test!=9)
                .setChoices(new CharSequence[]{"test"}).build()).build();
        if(test!=10)b.addAction(reply);
        if(test==11)b.addAction(reply);
        if(test==12)b.setOngoing(true);
        String pkg=ctx.getPackageName();
        return new StatusBarNotification(pkg,pkg,11,"test",android.os.Process.myUid()+(test==13?1:0),
            android.os.Process.myPid(),0,b.build(),android.os.Process.myUserHandle(),2);
    }
    void postLocal(){
        NotificationManager nm=ctx.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("max-fixture","Local test",NotificationManager.IMPORTANCE_LOW));
        nm.notify("test",11,notification(0).getNotification());
    }
    boolean findLocal(MaxListener listener){
        if(listener==null)return false;
        StatusBarNotification[] all=listener.getActiveNotifications();
        if(all==null)return false;
        for(StatusBarNotification item:all){
            if(!ctx.getPackageName().equals(item.getPackageName()) || item.getId()!=11 || !"test".equals(item.getTag()))continue;
            ok(MaxNotification.read(item)==null);
            sample=MaxNotification.decode(item);
            ok(sample!=null && sample.message.canAuto && NAME.equals(sample.message.name));
            return true;
        }
        return false;
    }
    void replyLocal()throws Exception{
        ok(sample.deliver(ctx,sample.message,"Локальная проверка"));
        ok(sent.await(6,TimeUnit.SECONDS) && "Локальная проверка".equals(result.get()));
    }
    void removeLocal(){
        NotificationManager nm=ctx.getSystemService(NotificationManager.class);
        nm.cancel("test",11);nm.deleteNotificationChannel("max-fixture");
    }
    void verify(){
        ok(ctx.getPackageName().endsWith(".preview"));
        StatusBarNotification local=notification(0);
        ok(!MaxNotification.source(local) && MaxNotification.read(local)==null);
        sample=MaxNotification.decode(local);
        ok(sample!=null);
        Message m=sample.message;
        ok("Привет".equals(m.text) && NAME.equals(m.name) && m.canAuto);
        ok(!m.id.isEmpty() && m.same(MaxNotification.decode(notification(0)).message));
        for(int i=1;i<=13;i++){
            MaxNotification n=MaxNotification.decode(notification(i));
            if(i==5)ok(n!=null && !n.message.canAuto && n.message.id.isEmpty());
            else ok(n==null);
        }
        ok(!sample.deliver(ctx,new Message(m.key,m.id,NAME,"Другое",3,true),"unexpected"));
        Message distinct=MaxNotification.decode(notification(14)).message;
        ok(!m.id.equals(distinct.id) && !sample.deliver(ctx,distinct,"wrong account"));
        ok(!rules.enabled() && rules.find(m).mode==Mode.OFF);
        rules.enable(true);ok(rules.enabled());
        MaxListener.pauseForAccountChange(ctx);ok(!rules.enabled());
        inbox.receive(m,true);
        ok(requests==0 && attempts==0 && result.get()==null);
    }
    void refreshTicket(){
        ok(rules.find(sample.message).mode==Mode.APPROVE);
        ok(rules.find(sample.message).tone==MaxAi.Tone.FRIENDLY);
        inbox.ruleChanged(sample.message.id);
    }
    void startAutomatic(){
        sample=MaxNotification.decode(notification(0));
        rules.save(new Rule(sample.message.id,NAME,Mode.AUTO,MaxAi.Tone.BRIEF));
        time=android.os.SystemClock.elapsedRealtime();
        inbox.receive(sample.message,true);
        ok(inbox.items().size()==1 && inbox.items().get(0).stage==Stage.COUNTDOWN);
        ok(attempts==0 && countdown!=null && result.get()==null);
    }
    void verifyCancel(){
        time+=GRACE;countdown.run();
        ok(attempts==0 && inbox.items().isEmpty() && result.get()==null);
    }
    void verifyAutomatic() throws Exception {
        time+=GRACE;countdown.run();countdown.run();
        ok(sent.await(6,TimeUnit.SECONDS));
        ok(attempts==1 && "Черновик ИИ".equals(result.get()) && inbox.items().isEmpty());
    }
    void verifyResult()throws Exception{
        ok(sent.await(6,TimeUnit.SECONDS));
        ok("Исправлено вручную".equals(result.get()));
        ok(attempts==1 && requests==1 && inbox.items().isEmpty());
        rules.delivered(sample.message);
        ok(rules.handled(sample.message) && rules.cooling(sample.message.id));
        ok(rules.find(MaxNotification.decode(notification(14)).message).mode==Mode.OFF);
        rules.save(new Rule(sample.message.id,NAME,Mode.OFF,MaxAi.Tone.BRIEF));
        ok(!rules.handled(sample.message) && !rules.cooling(sample.message.id) && rules.saved().isEmpty());
        dest.cancel();
        ok(!sample.deliver(ctx,sample.message,"stale"));
    }
}
