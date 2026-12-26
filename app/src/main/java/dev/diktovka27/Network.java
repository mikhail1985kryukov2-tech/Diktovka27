package dev.diktovka27;

import java.io.*;
import java.net.*;
import javax.net.ssl.HttpsURLConnection;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.*;
import static java.nio.charset.StandardCharsets.*;
import static dev.diktovka27.Protocol.*;

final class Network {
    static String message(Throwable t) {
        if(t instanceof Problem)return t.getMessage();
        if(t instanceof SocketTimeoutException)return "Истекло время ожидания. Проверьте подключение к интернету.";
        if(t instanceof IOException)return "Нет связи с OpenAI. Проверьте подключение к интернету.";
        return "Не удалось проверить ответ. Проверьте дату и время и войдите повторно.";
    }
    static String request(String url,String token,String post,boolean stream,AtomicBoolean cancel) throws Exception {
        if(cancel!=null && cancel.get())throw new InterruptedIOException();
        HttpsURLConnection c=(HttpsURLConnection)new URL(url).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(12000);
        c.setReadTimeout(stream?42000:16000);
        c.setUseCaches(false);
        c.setRequestProperty("Accept",stream?"text/event-stream":"application/json");
        c.setRequestProperty("Accept-Encoding","identity");
        c.setRequestProperty("User-Agent","Diktovka27/1.1 Android");
        if(token!=null)c.setRequestProperty("Authorization","Bearer "+token);
        try{
            if(post!=null){
                c.setRequestMethod("POST");c.setDoOutput(true);
                c.setRequestProperty("Content-Type",stream?"application/json":"application/x-www-form-urlencoded");
                byte[] bytes=post.getBytes(UTF_8);
                c.setFixedLengthStreamingMode(bytes.length);
                if(cancel!=null && cancel.get())throw new InterruptedIOException();
                try(OutputStream out=c.getOutputStream()){out.write(bytes);}
            }
            int rc=c.getResponseCode();
            if(rc!=200)throw httpError(rc);
            try(BufferedReader in=new BufferedReader(new InputStreamReader(c.getInputStream(),UTF_8))){
                if(stream)return Protocol.stream(in);
                StringBuilder json=new StringBuilder(); char[] buf=new char[4096];int n;
                while((n=in.read(buf))!=-1) {
                    if(json.length()+n>4194304)throw new Problem("Слишком большой ответ OpenAI.");
                    json.append(buf,0,n);
                }
                return json.toString();
            }
        }finally{c.disconnect();}
    }
    static JSONObject token(String form) throws Exception {
        return new JSONObject(request(AUTH+"/api/accounts/oauth/token",null,form,false,null));
    }
    static JSONArray keys() throws Exception {
        return new JSONObject(request(AUTH+"/.well-known/jwks.json",null,null,false,null)).getJSONArray("keys");
    }
    static boolean revoke(String id,String refresh) {
        if(refresh.isEmpty())return false;
        for(int i=0;i<2;i++)try {
            if(i==1)Thread.sleep(1500);
            request(AUTH+"/api/accounts/oauth/revoke",null,form("token",refresh,"token_type_hint","refresh_token","client_id",id),false,null);
            return true;
        }catch(Exception e){if(e instanceof Problem && ((Problem)e).status<500)break;}
        return false;
    }
}
