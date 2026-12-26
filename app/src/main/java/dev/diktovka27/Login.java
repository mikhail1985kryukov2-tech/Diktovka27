package dev.diktovka27;

import static dev.diktovka27.Ui.t;

import java.io.*;
import java.net.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.*;
import static dev.diktovka27.Protocol.*;

/** Short-lived, IPv4 loopback-only browser receiver. No WebView or access to other apps. */
final class Login implements Closeable {
    private final String state=random(), verifier=random();
    final String nonce=random(), previous, redirect, link;
    private final ServerSocket socket;
    volatile boolean cancelled;
    Login(String host,String id,String hint) throws Exception {
        previous=id;
        socket=new ServerSocket(0,5,InetAddress.getByName("127.0.0.1"));
        redirect="http://127.0.0.1:"+socket.getLocalPort()+CALLBACK;
        link=AUTH+"/api/accounts/authorize?"+form("response_type","code","client_id",id==null?NEW:id,
            "agent_name_hint",id==null?APP:null,"ext_agent_host_id",host,"id_token_hint",id==null?null:hint,
            "scope",SCOPE,"resource",API,"redirect_uri",redirect,"code_challenge_method","S256",
            "code_challenge",challenge(verifier),"state",state,"nonce",nonce);
    }
    String exchange(Map<String,String> p) throws Exception {
        return form("grant_type","authorization_code","client_id",p.get("client_id"),"code",p.get("code"),
            "redirect_uri",redirect,"resource",API,"code_verifier",verifier);
    }
    private void reply(Socket s,boolean ok) {
        try {
            String html="<!doctype html><html lang='"+Ui.locale().getLanguage()+"' dir='auto'><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>"+
                "<title>"+t(R.string.app_name)+"</title><body style='padding:8%;color:#0e2832;background:#e0f4ef;font:18px system-ui'>"+
                "<h2>"+t(R.string.app_name)+"</h2>"+(ok?t(R.string.login_success):t(R.string.login_failed)).replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")+"</body></html>";
            byte[] data=html.getBytes(UTF_8);
            OutputStream out=s.getOutputStream();
            out.write(("HTTP/1.1 "+(ok?"200 OK":"400 Bad Request")+"\r\nContent-Type: text/html; charset=utf-8\r\n"+
                "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nContent-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'\r\nConnection: close\r\nContent-Length: "+data.length+"\r\n\r\n").getBytes(US_ASCII));
            out.write(data);out.flush();
        }catch(IOException ignored){}
    }
    Map<String,String> receive() throws Exception {
        long until=System.nanoTime()+300_000_000_000L;
        socket.setSoTimeout(1000);
        while(System.nanoTime()<until && !cancelled){
            try(Socket s=socket.accept()){
                s.setSoTimeout(2500);
                try {
                    BufferedReader r=new BufferedReader(new InputStreamReader(s.getInputStream(),US_ASCII));
                    String head=line(r,16384);
                    if(head==null)continue;
                    String[] parts=head.split(" ");
                    check(parts.length==3 && "GET".equals(parts[0]));
                    String h,host=null;
                    for(int i=0;i<64;i++){
                        h=line(r,8192);
                        if(h==null || h.isEmpty())break;
                        if(h.regionMatches(true,0,"Host:",0,5)){check(host==null);host=h.substring(5).trim();}
                    }
                    check(("127.0.0.1:"+socket.getLocalPort()).equals(host));
                    Map<String,String> result=callback(parts[1],state,previous);
                    reply(s,true);
                    return result;
                }catch(Exception e){
                    reply(s,false);
                    if(e instanceof Problem && ((Problem)e).status==-1)throw e;
                }
            }catch(SocketTimeoutException ignored){}
        }
        throw new Problem(t(R.string.login_timeout));
    }
    void cancel(){cancelled=true;close();}
    @Override public void close(){try{socket.close();}catch(IOException ignored){}}
}
