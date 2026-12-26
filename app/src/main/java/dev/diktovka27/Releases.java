package dev.diktovka27;

import org.json.*;
import java.net.URL;
import java.io.*;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;

/** Anonymous release lookup. No account data, no APK download or installation here. */
final class Releases {
    static final String PROJECT="mikhail1985kryukov2-tech/Diktovka27";
    static final String LATEST="https://github.com/"+PROJECT+"/releases/latest";
    static final long INTERVAL=12*60*60*1000L, RETRY=30*60*1000L;

    static boolean due(long now,long next){
        return next<=now || next>now+INTERVAL;
    }
    static String version(String tag){
        if(tag==null || !tag.matches("v?[0-9]{1,8}(\\.[0-9]{1,8}){1,2}"))return "";
        return tag.startsWith("v")?tag.substring(1):tag;
    }
    static boolean newer(String tag,String installed){
        String candidate=version(tag), current=version(installed);
        if(candidate.isEmpty() || current.isEmpty())return false;
        String[] a=candidate.split("\\."), b=current.split("\\.");
        for(int i=0;i<3;i++){
            int av=i<a.length?Integer.parseInt(a[i]):0;
            int bv=i<b.length?Integer.parseInt(b[i]):0;
            if(av!=bv)return av>bv;
        }
        return false;
    }
    static String published(String json)throws Exception{
        JSONObject r=new JSONObject(json);
        if(r.getBoolean("draft") || r.getBoolean("prerelease"))return "";
        String tag=r.getString("tag_name");
        if(version(tag).isEmpty())throw new IOException("Unexpected release tag");
        JSONArray assets=r.getJSONArray("assets");
        for(int i=0;i<assets.length();i++){
            JSONObject a=assets.getJSONObject(i);
            if("uploaded".equals(a.optString("state")) && a.optLong("size")>0 &&
                a.optString("name").endsWith(".apk"))return tag;
        }
        return "";
    }
    static String page(String tag){
        return version(tag).isEmpty()?LATEST:"https://github.com/"+PROJECT+"/releases/tag/"+tag;
    }
    static String fetch()throws Exception{
        URL url=new URL("https://api.github.com/repos/"+PROJECT+"/releases/latest");
        HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
        c.setConnectTimeout(5000);c.setReadTimeout(7000);
        c.setInstanceFollowRedirects(false);
        c.setUseCaches(false);
        c.setRequestProperty("Accept","application/vnd.github+json");
        c.setRequestProperty("User-Agent","Diktovka27-Android");
        try{
            if(c.getResponseCode()!=200)throw new IOException("Release check failed");
            try(Reader in=new InputStreamReader(c.getInputStream(),StandardCharsets.UTF_8)){
                StringBuilder out=new StringBuilder();
                char[] buf=new char[4096];int n;
                while((n=in.read(buf))!=-1){
                    if(out.length()+n>524288)throw new IOException("Release too large");
                    out.append(buf,0,n);
                }
                return published(out.toString());
            }
        }finally{c.disconnect();}
    }
}
