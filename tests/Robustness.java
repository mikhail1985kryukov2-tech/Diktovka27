package dev.diktovka27;

import java.io.*;
import java.util.*;
import java.net.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.*;
import static dev.diktovka27.Checks.*;
import static dev.diktovka27.Protocol.*;

/** Exercise boundary cases without a real login or billable model call. */
public final class Robustness {
    public static void main(String[] args) throws Exception {
        String finish=event("response.completed","id","example");
        String partial=event("response.output_text.delta","delta","черновик");
        for(String suffix:new String[]{"", "data: [DONE]\n\n","data: {bad json\n\n",": waiting\n\n",
            "data: {\"type\":\"response.completed\",\"response\":{\"status\":\"incomplete\"}}\n\n",
            event("response.failed","code","fail"),event("response.incomplete","reason","limit"),
            event("error","code","rate_limit"),event("response.refusal.done","refusal","declined")}){
            no(()->stream(new StringReader(partial+suffix)));
        }
        no(()->stream(new StringReader(partial){
            @Override public int read() throws IOException{
                int c=super.read();if(c<0)throw new SocketTimeoutException();return c;
            }
        }));
        for(String bad:new String[]{"","   ","a\0b","x".repeat(5001)})
            no(()->stream(new StringReader(event("response.output_text.delta","delta",bad)+finish)));
        no(()->stream(new StringReader(":".repeat(262145)+"\n\n"+partial+finish)));
        no(()->stream(new StringReader((":".repeat(262144)+"\n").repeat(8)+partial+finish)));
        for(String s:new String[]{"ЩС2, 0,01 Ом, 15:00","Русский • العربية • 中文 • 🛠️","Строка 1\nСтрока 2","x".repeat(5000)}){
            String packet=event("response.output_text.delta","delta",s)+finish;
            yes(stream(new StringReader(packet.replace("\n","\r\n"))).equals(s));
            yes(stream(new StringReader(event("response.output_text.done","text",s)+finish)).equals(s));
            yes(stream(new StringReader(packet.trim())).equals(s));
        }
        for(int code:new int[]{400,401,403,404,429,500,502,503,504}){
            Problem p=httpError(code);
            yes(p.status==code && Network.message(p).equals(p.getMessage()));
        }
        yes(!Network.message(new SocketTimeoutException()).equals(Network.message(new UnknownHostException())));
        try{
            Network.request("https://example.invalid",null,null,false,new AtomicBoolean(true));
            throw new AssertionError("Cancellation ignored");
        }catch(InterruptedIOException expected){yes(true);}
        for(int mask=0;mask<16;mask++){
            boolean same=(mask&1)!=0,unlocked=(mask&2)!=0,shown=(mask&4)!=0,selected=(mask&8)!=0;
            yes(Target.matches(5,same?5:6,unlocked,shown,selected)==(same&&unlocked&&shown&&!selected));
        }
        int[] values={Integer.MIN_VALUE,-1,0,1,2,3,4,5,6,17,18,Integer.MAX_VALUE};
        for(int v:values){
            yes(Options.style(v)==(v>=0&&v<6?v:0));
            yes(Options.words(v)==(v>=0&&v<3?v:0));
            yes(Options.language(v)==(v>=0&&v<18?v:0));
        }
        for(int i=0;i<6;i++)for(int j=0;j<6;j++){
            String a=Options.editing(i,0),b=Options.editing(j,0);
            yes(a.equals(b)==(i==j));
            yes(Options.editing(i,0).equals(a));
            JSONObject body=new JSONObject(payload("model","ЩС2 — 0,01 Ом",b));
            yes(body.getString("instructions").contains(Options.EDIT[j]));
        }
        String[] versions={"0.0","0.1","1.0","1.1","1.1.1","1.2","1.2.9","1.2.10","1.10","2.0","10.0"};
        for(int i=0;i<versions.length;i++)for(int j=0;j<versions.length;j++)
            yes(Releases.newer("v"+versions[i],versions[j])==(i>j));
        for(String tag:new String[]{"","1","1.3.0-rc","v1.3.beta","v1.2.3.4","v1.2/","-1.3","vNaN","v3.0\n"})
            yes(!Releases.newer(tag,"1.2"));
        System.out.println("OK • "+count+" boundary, interruption, cancellation and switching checks");
    }
}
