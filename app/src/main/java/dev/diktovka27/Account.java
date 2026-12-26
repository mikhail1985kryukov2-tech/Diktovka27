package dev.diktovka27;

import android.content.Context;
import org.json.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static dev.diktovka27.Protocol.*;

/** All vault transactions, including refresh token rotation, are serialized. */
final class Account {
    static synchronized Vault view(Context c) throws Exception {return new Vault(c);}
    static synchronized Login begin(Context c,String id) throws Exception {
        Vault v=new Vault(c);
        JSONObject p=id==null?null:v.users.getJSONObject(id);
        return new Login(v.root.getString("host"),id,p==null?null:p.optString("id_token",null));
    }
    private static long now(){return System.currentTimeMillis()/1000;}
    private static void store(JSONObject p,JSONObject token) throws Exception {
        check("Bearer".equalsIgnoreCase(token.optString("token_type","Bearer")));
        check(!token.getString("access_token").isEmpty() && token.getLong("expires_in")>0);
        p.put("access_token",token.getString("access_token"))
            .put("saved",now()).put("expires",now()+token.getLong("expires_in"))
            .put("scope",token.optString("scope",p.optString("scope")));
        if(!token.optString("refresh_token").isEmpty())p.put("refresh_token",token.getString("refresh_token"));
    }
    static synchronized void finish(Context c,Login login,Map<String,String> params) throws Exception {
        if(login.cancelled)return;
        Vault v=new Vault(c);
        String id=params.get("client_id");
        JSONObject old=v.users.optJSONObject(id);
        if(login.previous==null) {
            check(old==null);
            // Keep the issued registration even when the code is already invalid.
            v.users.put(id,new JSONObject().put("pending",true));
            v.save();
        }
        JSONObject t;
        try{t=Network.token(login.exchange(params));}
        catch(Problem e){if(e.status==400)throw new Problem("Код входа истёк. Выберите аккаунт и войдите повторно.");throw e;}
        String jwt=t.getString("id_token");
        JSONObject claims=validate(jwt,Network.keys(),id,login.nonce,now());
        String sub=claims.getString("sub");
        if(old!=null && old.has("sub")) check(sub.equals(old.getString("sub")));
        if(login.cancelled){Network.revoke(id,t.optString("refresh_token"));return;}
        JSONObject user=new JSONObject().put("sub",sub).put("email",claims.optString("email","Аккаунт ChatGPT"))
            .put("id_token",jwt);
        store(user,t);
        v.users.put(id,user);
        if(Vault.signed(user))v.root.put("active",id);
        v.save();
        if(!Vault.signed(user))throw new Problem("Вход выполнен без доступа к плану. Подтвердите разрешение на использование ChatGPT.");
        catalog(c);
    }
    static synchronized void choose(Context c,String id) throws Exception {
        Vault v=new Vault(c);
        check(v.users.has(id));
        v.root.put("active",id);v.save();
        if(Vault.signed(v.selected()))catalog(c);
    }
    static synchronized boolean logout(Context c,String id) throws Exception {
        Vault v=new Vault(c);
        JSONObject old=v.users.getJSONObject(id);
        boolean revoked=Network.revoke(id,old.optString("refresh_token"));
        JSONObject profile=new JSONObject().put("sub",old.optString("sub",null)).put("email",old.optString("email",null));
        v.users.put(id,profile);
        v.save();
        return revoked;
    }
    private static String access(Vault v,boolean force) throws Exception {
        JSONObject p=v.selected();
        if(!Vault.signed(p))throw httpError(401);
        if(force || p.optLong("expires")<now()+90) {
            String refresh=p.optString("refresh_token");
            if(refresh.isEmpty())throw httpError(401);
            JSONObject t;
            try{
                t=Network.token(form("grant_type","refresh_token","client_id",v.current(),
                    "refresh_token",refresh,"resource",API));
            }catch(Problem e){
                if(e.status==400 || e.status==401)throw httpError(401);
                throw e;
            }
            store(p,t);
            v.save();
            if(!Vault.signed(p))throw httpError(403);
        }
        return p.getString("access_token");
    }
    private static String ask(Vault v,String post,AtomicBoolean cancel) throws Exception {
        String url=API+(post==null?"/models":"/responses");
        String bearer=access(v,false);
        try{return Network.request(url,bearer,post,post!=null,cancel);}
        catch(Problem e){
            if(e.status!=401 || (cancel!=null && cancel.get()))throw e;
            return Network.request(url,access(v,true),post,post!=null,cancel);
        }
    }
    static synchronized void catalog(Context c) throws Exception {
        Vault v=new Vault(c);
        JSONArray items=models(new JSONObject(ask(v,null,null)));
        JSONObject p=v.selected();
        String slug=p.optString("model");boolean found=false;
        for(int i=0;i<items.length();i++)found|=slug.equals(items.getJSONObject(i).getString("slug"));
        if(!found)slug=items.getJSONObject(0).getString("slug");
        p.put("models",items).put("model",slug);v.save();
    }
    static synchronized void model(Context c,String id,String slug) throws Exception {
        Vault v=new Vault(c);check(id.equals(v.current()));
        JSONArray choices=v.selected().getJSONArray("models");
        for(int i=0;i<choices.length();i++){
            if(!slug.equals(choices.getJSONObject(i).getString("slug")))continue;
            v.selected().put("model",slug);v.save();return;
        }
        throw new Problem("Обновите список моделей.");
    }
    static String correct(Context c,String raw,AtomicBoolean cancel) throws Exception {
        return process(c,raw,PROMPT,cancel);
    }
    static synchronized String process(Context c,String raw,String instructions,AtomicBoolean cancel) throws Exception {
        if(cancel.get())return "";
        Vault v=new Vault(c);
        if(!Vault.signed(v.selected()))throw new Problem("Подключите ChatGPT в настройках приложения.");
        if(v.selected().optString("model").isEmpty()){
            catalog(c);v=new Vault(c);
        }
        if(cancel.get())return "";
        return ask(v,payload(v.selected().getString("model"),raw,instructions),cancel);
    }
}
