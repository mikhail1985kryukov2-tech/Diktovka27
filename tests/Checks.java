package dev.diktovka27;

import org.json.*;
import java.util.*;
import java.io.*;
import java.net.*;
import java.security.*;
import java.security.interfaces.*;
import java.util.concurrent.*;
import static java.nio.charset.StandardCharsets.*;
import static dev.diktovka27.Protocol.*;

public final class Checks {
    static int count;
    static void yes(boolean condition){if(!condition)throw new AssertionError("case "+(count+1));count++;}
    interface Task {void run()throws Exception;}
    static void no(Task t)throws Exception {try{t.run();throw new AssertionError("accepted invalid case "+(count+1));}catch(Exception good){count++;}}
    static String event(String type,String key,String text)throws Exception{
        return "event: "+type+"\r\ndata: "+new JSONObject().put("type",type).put(key,text)+"\r\n\r\n";
    }
    static String signed(KeyPair pair,JSONObject p)throws Exception{
        String raw=b64("{\"alg\":\"RS256\",\"kid\":\"demo\"}".getBytes(UTF_8))+"."+b64(p.toString().getBytes(UTF_8));
        Signature sig=Signature.getInstance("SHA256withRSA");
        sig.initSign(pair.getPrivate());sig.update(raw.getBytes(US_ASCII));
        return raw+"."+b64(sig.sign());
    }
    public static void main(String[] args)throws Exception{
        yes(challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk").equals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"));
        String path="/auth/callback?state=xyz&code=ok";
        yes(callback(path+"&client_id=client","xyz",null).get("client_id").equals("client"));
        yes(callback(path,"xyz","saved").get("client_id").equals("saved"));
        no(()->callback(path,"xyz",null));no(()->callback(path+"&state=xyz","xyz","id1"));
        no(()->callback(path+"&client_id=bad","xyz","saved"));
        no(()->callback(path,"abc","saved"));no(()->callback(path+"&error=access_denied","xyz","saved"));
        no(()->callback("//evil.com"+path,"xyz","saved"));no(()->callback(path+"&client_id="+NEW,"xyz",null));
        try(Login login=new Login("urn:uuid:"+UUID.randomUUID(),null,null)){
            yes(login.link.startsWith(AUTH+"/api/accounts/authorize?") && login.link.contains("agent_name_hint="));
            yes(login.redirect.startsWith("http://127.0.0.1:"));
            Map<String,String> params=new HashMap<>();
            for(String s:new URI(login.link).getRawQuery().split("&")){
                String[] kv=s.split("=");params.put(kv[0],URLDecoder.decode(kv[1],"UTF-8"));
            }
            CompletableFuture<Map<String,String>> receiver=CompletableFuture.supplyAsync(()->{try{return login.receive();}catch(Exception e){throw new CompletionException(e);}});
            HttpURLConnection invalid=(HttpURLConnection)new URL(login.redirect+"?state=different&code=test&client_id=abc").openConnection();
            yes(invalid.getResponseCode()==400);
            HttpURLConnection valid=(HttpURLConnection)new URL(login.redirect+"?state="+params.get("state")+"&code=test&client_id=abc").openConnection();
            yes(valid.getResponseCode()==200);
            String form=login.exchange(receiver.get(2,TimeUnit.SECONDS));
            yes(form.contains("client_id=abc") && form.contains("code_verifier=") && !form.contains("client_secret"));
        }
        try(Login login=new Login("urn:uuid:"+UUID.randomUUID(),"old",null)){
            yes(!login.link.contains("agent_name_hint=")&&login.link.contains("client_id=old"));
        }
        KeyPairGenerator gen=KeyPairGenerator.getInstance("RSA");gen.initialize(2048);KeyPair pair=gen.generateKeyPair();
        RSAPublicKey pub=(RSAPublicKey)pair.getPublic();
        JSONArray keys=new JSONArray().put(new JSONObject().put("kty","RSA").put("kid","demo")
            .put("n",b64(pub.getModulus().toByteArray())).put("e",b64(pub.getPublicExponent().toByteArray())));
        JSONObject p=new JSONObject().put("iss",AUTH).put("aud","test").put("exp",101L).put("nonce","abcd").put("sub","mine");
        String token=signed(pair,p);
        yes("mine".equals(validate(token,keys,"test","abcd",100L).get("sub")));
        no(()->validate(token,keys,"bad","abcd",100L));no(()->validate(token,keys,"test","xyz",100L));
        no(()->validate(token,keys,"test","abcd",101L));no(()->validate(token+"xx",keys,"test","abcd",100L));
        no(()->validate(signed(pair,p.put("iss","https://example.com")),keys,"test","abcd",100L));
        yes(permitted(SCOPE));yes(!permitted("openid email"));yes(!permitted("resource.invoke chatgpt.tokens.use.direct.unknown"));
        JSONArray m=models(new JSONObject("{\"models\":[{\"slug\":\"hide\"},{\"visibility\":\"list\",\"slug\":\"fast\",\"display_name\":\"Fast\"}]}"));
        yes(m.length()==1 && m.getJSONObject(0).getString("name").equals("Fast"));
        String sample=Options.SAMPLE;
        JSONObject body=new JSONObject(payload("fast",sample,Options.editing(0,0)));
        yes(!body.getBoolean("store") && body.getBoolean("stream") && body.getJSONArray("input").getJSONObject(0).getString("content").equals(sample));
        yes(body.length()==5);
        String part=event("response.output_text.delta","delta","Миша, ")+event("response.output_text.delta","delta","привет!");
        String finish=event("response.completed","id","a");
        yes("Миша, привет!".equals(stream(new StringReader(":ping\n\n"+part+finish))));
        no(()->stream(new StringReader(part+"data: [DONE]\n\n")));
        no(()->stream(new StringReader(part+event("response.failed","code","fail")+finish)));
        no(()->stream(new StringReader(part+event("response.incomplete","code","x"))));
        no(()->stream(new StringReader(event("response.refusal.delta","delta","No.")+finish)));
        no(()->stream(new StringReader(finish)));
        yes("Тест.".equals(stream(new StringReader("data: {\"type\":\"response.completed\",\"response\":{\"output\":[{\"type\":\"message\",\"content\":[{\"type\":\"output_text\",\"text\":\"Тест.\"}]}]}}\n\n"))));
        yes(Target.accepts(1,"","Поиск",""));yes(Target.accepts(0x20001,"text","Сообщение",""));
        yes(Target.accepts(0x11,"url","",""));yes(!Target.accepts(0x81,"","",""));
        yes(!Target.accepts(0xe1,"","",""));yes(!Target.accepts(0x91,"","",""));
        yes(!Target.accepts(2,"","",""));yes(!Target.accepts(1,"otp","",""));
        yes(!Target.accepts(1,"","Код из СМС",""));yes(!Target.accepts(1,"","验证码",""));
        yes(Target.matches(19,19,true,true,false));yes(!Target.matches(19,20,true,true,false));
        yes(!Target.matches(19,19,true,false,false));yes(!Target.matches(19,19,false,true,false));yes(!Target.matches(19,19,true,true,true));
        yes(Target.spacing("Точно.",'а',null).equals(" Точно."));
        yes(Target.spacing("Да",' ',null).equals("Да"));
        yes(Target.spacing("Да",null,'а').equals("Да "));
        yes(Target.spacing("Да",'«','»').equals("Да"));
        yes(Target.spacing("!",'а',null).equals("!"));
        yes(Options.STYLES.length==6 && Options.WORDS.length==3 && Options.LANG.length==18);
        yes(Options.editing(0,0).contains("минимальную вычитку"));
        yes(Options.editing(-1,37).equals(Options.editing(0,0)));
        Set<String> instructions=new HashSet<>(), tags=new HashSet<>();
        for(int i=0;i<Options.STYLES.length;i++)for(int j=0;j<Options.WORDS.length;j++){
            String edit=Options.editing(i,j);
            yes(instructions.add(edit));
            yes(edit.contains(Options.EDIT[i]) && edit.contains(Options.LEX[j]));
            yes(edit.contains("«"+Options.STYLES[i]+"»"));
            yes(edit.contains("отрицания") && edit.contains("единицы") && edit.contains("числа"));
            yes(edit.contains("Измени лексику")==(i!=0));
            JSONObject request=new JSONObject(payload("fast",sample,edit));
            yes(request.getString("instructions").equals(edit) && !edit.contains(sample));
            yes(request.getJSONArray("input").length()==1 && !request.getBoolean("store"));
            yes(request.getJSONArray("input").getJSONObject(0).getString("content").equals(sample));
        }
        no(()->Options.translation(-1,0));no(()->Options.translation(1,Options.LANG.length));
        for(int a=0;a<Options.LANG.length;a++){
            int same=a;
            no(()->Options.translation(same,same));
            String source=Options.LANG[a][0];
            yes(tags.add(source) && Locale.forLanguageTag(source).toLanguageTag().equals(source));
            for(int b=0;b<Options.LANG.length;b++){
                if(a==b)continue;
                String tr=Options.translation(a,b);
                yes(instructions.add(tr) && !tr.contains(Options.LEX[2]));
                yes(tr.indexOf(source)>=0 && tr.indexOf(source)<tr.indexOf(Options.LANG[b][0]));
                JSONObject request=new JSONObject(payload("fast",sample,tr));
                yes(request.getString("instructions").equals(tr) && request.getJSONArray("input").getJSONObject(0).getString("content").equals(sample));
            }
        }
        yes(instructions.size()==324);
        yes(Releases.newer("v1.5","1.4"));
        yes(!Releases.newer("v1.5","1.5"));
        yes(Releases.newer("v1.10","1.9"));
        yes(Releases.newer("2.0","1.99.9"));
        yes(Releases.newer("v1.2.1","1.2"));
        yes(!Releases.newer("v1.2","1.2.0"));
        yes(!Releases.newer("v1.2.0","1.2"));
        yes(!Releases.newer("v1.1","1.2"));
        yes(!Releases.newer("v1.3-beta","1.2"));
        yes(!Releases.newer("v111111111111111111.3","1.2"));
        yes(!Releases.newer(null,"1.2"));
        yes(Releases.due(500L,200L) && !Releases.due(500L,1000L));
        yes(Releases.due(20L,Releases.INTERVAL+1000L));
        yes(Releases.page("v1.3").endsWith("/releases/tag/v1.3"));
        yes(Releases.page("../x").equals(Releases.LATEST));
        JSONObject asset=new JSONObject().put("name","Diktovka27-1.3-arm64-v8a.apk").put("state","uploaded")
            .put("size",123).put("browser_download_url","https://example.org/");
        JSONObject release=new JSONObject().put("draft",false).put("prerelease",false).put("tag_name","v1.3")
            .put("assets",new JSONArray().put(asset));
        yes(Releases.published(release.toString()).equals("v1.3"));
        yes(Releases.published(release.put("draft",true).toString()).isEmpty());
        yes(Releases.published(release.put("draft",false).put("prerelease",true).toString()).isEmpty());
        release.put("prerelease",false);
        asset.put("state","starter");
        yes(Releases.published(release.toString()).isEmpty());
        asset.put("state","uploaded").put("size",0);
        yes(Releases.published(release.toString()).isEmpty());
        asset.put("size",123).put("name","SHA256SUMS.txt");
        yes(Releases.published(release.toString()).isEmpty());
        no(()->Releases.published(release.put("tag_name","v1.3/../../").toString()));
        no(()->Releases.published("invalid"));
        no(()->Releases.published("{}"));
        System.out.println("OK • "+count+" protocol, style, translation, release and editor assertions");
    }
}
