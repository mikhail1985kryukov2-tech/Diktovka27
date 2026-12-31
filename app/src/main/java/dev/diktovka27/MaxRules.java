package dev.diktovka27;

import android.content.*;
import java.util.*;
import static dev.diktovka27.MaxInbox.*;

/** Private per-device choices. Never persist notification bodies, generated replies or PendingIntents. */
final class MaxRules {
    private static final String PREFIX="rule.";
    private final SharedPreferences prefs;
    MaxRules(Context context){prefs=context.getSharedPreferences("max_secretary",Context.MODE_PRIVATE);}
    boolean enabled(){return prefs.getBoolean("enabled",false);}
    void enable(boolean on){prefs.edit().putBoolean("enabled",on).apply();}

    Rule find(Message m){
        Rule saved=read(m.id);
        return saved!=null && saved.matches(m)?saved:new Rule(m.id,m.name,Mode.OFF,MaxAi.Tone.BRIEF);
    }
    private Rule read(String id){
        if(id.isEmpty())return null;
        String packed=prefs.getString(PREFIX+id,null);
        if(packed==null)return null;
        String[] parts=packed.split("\n",3);
        if(parts.length!=3 || !MaxAi.clean(parts[2],100))return null;
        try{return new Rule(id,parts[2],Mode.valueOf(parts[0]),MaxAi.Tone.valueOf(parts[1]));}
        catch(IllegalArgumentException malformed){return null;}
    }
    List<Rule> saved(){
        List<Rule> list=new ArrayList<>();
        for(String key:prefs.getAll().keySet()){
            if(!key.startsWith(PREFIX))continue;
            Rule rule=read(key.substring(PREFIX.length()));
            if(rule!=null && rule.mode!=Mode.OFF)list.add(rule);
        }
        list.sort(Comparator.comparing(r->r.name,String.CASE_INSENSITIVE_ORDER));
        return list;
    }
    void save(Rule r){
        if(r.id.isEmpty())throw new IllegalArgumentException();
        SharedPreferences.Editor edit=prefs.edit();
        if(r.mode==Mode.OFF)edit.remove(PREFIX+r.id).remove("last."+r.id).remove("seen."+r.id);
        else edit.putString(PREFIX+r.id,r.mode.name()+"\n"+r.tone.name()+"\n"+r.name);
        edit.apply();
    }
    boolean cooling(String id){
        long last=prefs.getLong("last."+id,0);
        return last!=0 && System.currentTimeMillis()-last<COOLDOWN;
    }
    boolean handled(Message m){return m.fingerprint.equals(prefs.getString("seen."+m.id,""));}
    void delivered(Message m){
        if(find(m).mode!=Mode.OFF)prefs.edit().putLong("last."+m.id,System.currentTimeMillis())
            .putString("seen."+m.id,m.fingerprint).apply();
    }
}
