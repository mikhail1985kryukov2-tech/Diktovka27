package dev.diktovka27;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Single owner (main looper). Every asynchronous completion is bound to the exact ticket. */
final class MaxInbox {
    static final long TTL=600_000, GENERATE=65_000, GRACE=10_000, COOLDOWN=120_000;
    static final int CAPACITY=32, MAX_BUSY=4;
    enum Mode { OFF, APPROVE, AUTO }
    enum Stage { NEW, THINKING, REVIEW, COUNTDOWN, ERROR }
    static final class Rule {
        final String id,name;
        final Mode mode;
        final MaxAi.Tone tone;
        Rule(String id,String name,Mode mode,MaxAi.Tone tone){
            this.id=id;this.name=name;this.mode=mode;this.tone=tone;
        }
        boolean matches(Message m){return !id.isEmpty() && id.equals(m.id) && name.equals(m.name);}
        boolean same(Rule other){
            return other!=null && id.equals(other.id) && name.equals(other.name) && mode==other.mode && tone==other.tone;
        }
    }

    /** Never key a permanent permission by a display name or by a reusable notification slot. */
    static String digest(String... fields){
        try{
            MessageDigest md=MessageDigest.getInstance("SHA-256");
            for(String s:fields){
                md.update(Integer.toString(s.length()).getBytes(StandardCharsets.UTF_8));
                md.update((byte)':');md.update(s.getBytes(StandardCharsets.UTF_8));
            }
            return Base64.getUrlEncoder().withoutPadding().encodeToString(md.digest());
        }catch(java.security.NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
    static final class Message {
        final String key,id,name,text,fingerprint;
        final long timestamp;
        final boolean canAuto;
        Message(String key,String id,String name,String text,long timestamp,boolean canAuto){
            this.key=key;this.id=id;this.name=name;this.text=text;this.timestamp=timestamp;
            this.canAuto=canAuto && !id.isEmpty();
            fingerprint=digest(id.isEmpty()?key:id,name,text,Long.toString(timestamp));
        }
        boolean same(Message other){
            return other!=null && key.equals(other.key) && fingerprint.equals(other.fingerprint)
                && canAuto==other.canAuto;
        }
    }
    static final class Ticket {
        final Message message;
        final AtomicBoolean cancelled=new AtomicBoolean();
        final long created;
        final Rule rule;
        Stage stage=Stage.NEW;
        boolean manual;
        String reply="",error="";
        long due;
        Ticket(Message message,Rule rule,long created){this.message=message;this.rule=rule;this.created=created;}
    }

    interface Port {
        boolean enabled();
        long now(); // elapsed time, not the user-adjustable clock
        Rule rule(Message message);
        boolean cooling(String id);
        void later(long delay,Runnable task);
        void generate(Ticket ticket);
        boolean deliver(Message target,String text);
        void changed();
    }

    private final Port port;
    private final Map<String,Ticket> pending=new LinkedHashMap<>();
    private final Set<String> seen=new LinkedHashSet<>();
    MaxInbox(Port port){this.port=port;}
    List<Ticket> items(){return new ArrayList<>(pending.values());}
    private boolean owns(Ticket t){return pending.get(t.message.key)==t && !t.cancelled.get();}
    private boolean current(Ticket t){
        if(!owns(t))return false;
        long age=port.now()-t.created;
        if(!port.enabled() || age<0 || age>=TTL || !t.rule.same(port.rule(t.message))){
            dismiss(t);return false;
        }
        return true;
    }
    void remove(String key){
        Ticket old=pending.remove(key);
        if(old!=null){old.cancelled.set(true);port.changed();}
    }
    void dismiss(Ticket ticket){if(owns(ticket))remove(ticket.message.key);}
    void clear(){
        for(Ticket t:pending.values())t.cancelled.set(true);
        pending.clear();seen.clear();port.changed();
    }
    private void invalidate(String id){
        for(Ticket t:items())if(id.equals(t.message.id))dismiss(t);
    }

    void ruleChanged(String id){
        // Changing permissions cancels all older work, including a scheduled automatic send.
        for(Ticket t:items())if(id.equals(t.message.id)){
            t.cancelled.set(true);
            pending.put(t.message.key,new Ticket(t.message,port.rule(t.message),t.created));
        }
        port.changed();
    }

    void receive(Message m,boolean isNew){
        if(!port.enabled())return;
        Ticket old=pending.get(m.key);
        if(old!=null && m.same(old.message))return;
        if(old!=null && !m.id.isEmpty() && m.id.equals(old.message.id) &&
                m.timestamp<old.message.timestamp)return;
        remove(m.key);
        if(!MaxAi.eligible(m.text) || !MaxAi.clean(m.name,100))return;
        if(!seen.add(m.fingerprint))return;
        if(seen.size()>256)seen.remove(seen.iterator().next());
        if(!m.id.isEmpty()){
            for(Ticket other:pending.values())
                if(m.id.equals(other.message.id) && m.timestamp<other.message.timestamp)return;
            invalidate(m.id);
        }
        if(pending.size()>=CAPACITY){
            for(Ticket t:items())if(t.stage==Stage.NEW || t.stage==Stage.ERROR){dismiss(t);break;}
            if(pending.size()>=CAPACITY)return;
        }
        Rule r=port.rule(m);
        Ticket t=new Ticket(m,r,port.now());
        pending.put(m.key,t);
        // Keep only an opaque fingerprint in the delayed expiry callback.
        String key=m.key,fingerprint=m.fingerprint;
        port.later(TTL,()->{
            Ticket active=pending.get(key);
            if(active!=null && active.message.fingerprint.equals(fingerprint))dismiss(active);
        });
        if(isNew && r.matches(m) && r.mode!=Mode.OFF)begin(t);
        else port.changed();
    }

    /** One-off generation for a displayed notification always requires a second, explicit Send. */
    void requestReview(Ticket t){
        if(!current(t) || (t.stage!=Stage.NEW && t.stage!=Stage.ERROR))return;
        t.cancelled.set(true);
        Ticket fresh=new Ticket(t.message,port.rule(t.message),t.created);
        fresh.manual=true;
        pending.put(t.message.key,fresh);
        begin(fresh);
    }
    private void begin(Ticket t){
        int busy=0;
        for(Ticket other:pending.values())if(other.stage==Stage.THINKING)busy++;
        if(busy>=MAX_BUSY){t.stage=Stage.ERROR;port.changed();return;}
        t.stage=Stage.THINKING;
        t.due=port.now()+GENERATE;
        port.changed();
        port.later(GENERATE,()->{
            if(owns(t) && t.stage==Stage.THINKING)failed(t,"");
        });
        port.generate(t);
    }
    void failed(Ticket t,String error){
        if(!current(t) || t.stage!=Stage.THINKING)return;
        t.cancelled.set(true);
        Ticket retry=new Ticket(t.message,t.rule,t.created);
        retry.stage=Stage.ERROR;retry.error=error;
        pending.put(t.message.key,retry);port.changed();
    }
    boolean generating(Ticket t){
        return current(t) && t.stage==Stage.THINKING && port.now()<t.due;
    }
    void generated(Ticket t,MaxAi result){
        if(!current(t) || t.stage!=Stage.THINKING)return;
        if(port.now()>=t.due){failed(t,"");return;}
        t.reply=result.text;
        if(t.rule.mode==Mode.AUTO && t.rule.matches(t.message) && t.message.canAuto &&
                !result.review && !port.cooling(t.message.id) && !t.manual){
            t.stage=Stage.COUNTDOWN;
            t.due=port.now()+GRACE;
            port.later(GRACE,()->send(t,t.reply,true));
        }else t.stage=Stage.REVIEW;
        port.changed();
    }
    void hold(Ticket t){
        if(current(t) && t.stage==Stage.COUNTDOWN){t.stage=Stage.REVIEW;port.changed();}
    }
    boolean approve(Ticket t,String reply){return reply!=null && send(t,reply.trim(),false);}
    private boolean send(Ticket t,String reply,boolean automatic){
        if(!current(t) || !MaxAi.clean(reply,MaxAi.OUTPUT))return false;
        if(automatic){
            if(t.stage!=Stage.COUNTDOWN || port.now()<t.due)return false;
            if(port.now()-t.due>5000 || port.cooling(t.message.id)){hold(t);return false;}
        }else if(t.stage!=Stage.REVIEW)return false;
        // Consume before crossing the OS boundary. A failed or ambiguous send is never retried.
        dismiss(t);
        return port.deliver(t.message,reply);
    }
}
