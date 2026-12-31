package dev.diktovka27;

import android.app.*;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;
import java.util.List;

import static android.app.Notification.*;

/** Narrow adapter around MAX's own direct-reply action. Never opens a conversation or an editor. */
final class MaxNotification {
    static final String PACKAGE="ru.oneme.app";
    final MaxInbox.Message message;
    private final PendingIntent target;
    private final RemoteInput input;

    private MaxNotification(MaxInbox.Message message,PendingIntent target,RemoteInput input){
        this.message=message;this.target=target;this.input=input;
    }
    static boolean source(StatusBarNotification sbn){
        return sbn!=null && PACKAGE.equals(sbn.getPackageName()) && PACKAGE.equals(sbn.getOpPkg())
            && android.os.Process.myUserHandle().equals(sbn.getUser());
    }
    static MaxNotification read(StatusBarNotification sbn){
        if(!source(sbn))return null;
        try{return decode(sbn);}catch(RuntimeException malformed){return null;}
    }
    private static String value(CharSequence s){return s==null?"":s.toString().trim();}
    private static String personId(Person p){
        if(p==null)return "";
        String id=value(p.getKey());
        if(id.isEmpty())id=value(p.getUri());
        return id.equalsIgnoreCase(value(p.getName()))?"":id;
    }
    /** Caller verifies package and user. Also used with a local notification in instrumentation. */
    static MaxNotification decode(StatusBarNotification sbn){
        Notification n=sbn.getNotification();
        if(n==null || n.actions==null || sbn.isOngoing() ||
                (n.flags&(FLAG_GROUP_SUMMARY|FLAG_FOREGROUND_SERVICE))!=0 ||
                (n.category!=null && !CATEGORY_MESSAGE.equals(n.category)))return null;
        Bundle b=n.extras;
        if(b==null || b.getBoolean(EXTRA_IS_GROUP_CONVERSATION,false) ||
                b.getCharSequence(EXTRA_CONVERSATION_TITLE)!=null ||
                b.getCharSequence(EXTRA_REMOTE_INPUT_DRAFT)!=null)return null;
        Notification.Action reply=null;
        RemoteInput input=null;
        for(Notification.Action action:n.actions){
            if(action==null || action.actionIntent==null || action.isAuthenticationRequired())continue;
            int semantic=action.getSemanticAction();
            if(semantic!=Action.SEMANTIC_ACTION_REPLY && !(semantic==Action.SEMANTIC_ACTION_NONE &&
                    ("Ответить".equalsIgnoreCase(value(action.title)) || "Reply".equalsIgnoreCase(value(action.title)))))continue;
            RemoteInput[] inputs=action.getRemoteInputs();
            if(inputs==null || inputs.length!=1 || !inputs[0].getAllowFreeFormInput())continue;
            PendingIntent dest=action.actionIntent;
            if(dest.isActivity() || dest.isImmutable() || dest.getCreatorUid()!=sbn.getUid()
                    || !sbn.getPackageName().equals(dest.getCreatorPackage()))return null;
            if(reply!=null)return null;
            reply=action;input=inputs[0];
        }
        if(reply==null)return null;

        String name=value(b.getCharSequence(EXTRA_TITLE));
        String text=value(b.getCharSequence(EXTRA_TEXT));
        String shortcut=value(n.getShortcutId()),senderId="",ownerId="";
        long timestamp=n.when>0?n.when:sbn.getPostTime();
        boolean incoming=false;
        if(b.containsKey(EXTRA_MESSAGES)){
            List<MessagingStyle.Message> messages=MessagingStyle.Message.getMessagesFromBundleArray(
                b.getParcelableArray(EXTRA_MESSAGES));
            if(messages.isEmpty())return null;
            MessagingStyle.Message last=messages.get(messages.size()-1);
            Person sender=last.getSenderPerson();
            if(sender==null || sender.isBot() || last.getDataUri()!=null)return null;
            name=value(sender.getName());
            senderId=personId(sender);
            Person self=b.getParcelable(EXTRA_MESSAGING_PERSON,Person.class);
            ownerId=personId(self);
            if(!senderId.isEmpty() && senderId.equals(ownerId))return null;
            for(MessagingStyle.Message part:messages){
                Person author=part.getSenderPerson();
                if(author!=null && (!value(author.getName()).equals(name) ||
                    !personId(author).equals(senderId)))return null;
            }
            text=value(last.getText());
            timestamp=last.getTimestamp();
            incoming=true;
        }else if(b.containsKey(EXTRA_REMOTE_INPUT_HISTORY))return null;
        if(!MaxAi.clean(name,100) || name.contains("\n") || name.contains("\r") ||
           !MaxAi.eligible(text) || timestamp<=0)return null;
        if(shortcut.equalsIgnoreCase(name))shortcut="";
        String id=shortcut.isEmpty() && senderId.isEmpty()?"":MaxInbox.digest(
            Integer.toString(sbn.getUid()),ownerId,shortcut,senderId,name);
        MaxInbox.Message message=new MaxInbox.Message(sbn.getKey(),id,name,text,timestamp,incoming);
        return new MaxNotification(message,reply.actionIntent,input);
    }
    boolean deliver(Context context,MaxInbox.Message expected,String text){
        if(!message.same(expected) || !MaxAi.clean(text,MaxAi.OUTPUT))return false;
        Bundle answers=new Bundle();answers.putCharSequence(input.getResultKey(),text);
        Intent fill=new Intent();
        RemoteInput.addResultsToIntent(new RemoteInput[]{input},fill,answers);
        try{target.send(context,0,fill);return true;}
        catch(PendingIntent.CanceledException | RuntimeException expired){return false;}
    }
}
