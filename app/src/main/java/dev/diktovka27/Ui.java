package dev.diktovka27;

import android.app.LocaleManager;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.XmlResourceParser;
import android.os.LocaleList;
import java.util.ArrayList;
import java.util.Locale;

/** Localized labels are presentation only. Protocol prompts and option IDs never depend on the display locale. */
final class Ui {
    static volatile Context app;
    // On a cold start Android may still supply the system locale after the app
    // locale is set. Resolve the persisted choice before creating any views.
    static Context localized(Context base){
        LocaleList chosen=base.getSystemService(LocaleManager.class).getApplicationLocales();
        Configuration override=new Configuration();
        override.setLocales(chosen.isEmpty()?LocaleList.forLanguageTags("ru"):chosen);
        return base.createConfigurationContext(override);
    }
    static String t(int id){
        // The JVM protocol tests run without an Android Application.
        return app==null?Integer.toString(id):app.getString(id);
    }
    static Locale locale(){
        return app==null?Locale.forLanguageTag("ru"):app.getResources().getConfiguration().getLocales().get(0);
    }
    static String[] styles(){
        return new String[]{t(R.string.original_style),t(R.string.friendly),t(R.string.business),
            t(R.string.technical),t(R.string.brief),t(R.string.gen_z)};
    }
    static String[] words(){
        return new String[]{t(R.string.original_style),t(R.string.no_swearing),t(R.string.swearing)};
    }
    static String language(int index){
        String[] language=Options.LANG[index];
        return "ru".equals(locale().getLanguage())?language[1]:
            Locale.forLanguageTag(language[0]).getDisplayLanguage(locale());
    }
    static String nativeName(Locale l){
        String s=l.getDisplayLanguage(l);
        if(s.isEmpty())return l.toLanguageTag();
        return s.substring(0,1).toUpperCase(l)+s.substring(1);
    }
    static String pair(String name,String second){
        return name.equalsIgnoreCase(second)?name:name+"  ·  "+second;
    }
    // Read the same list as Android Settings, preserving the preferred order.
    static LocaleList supported(Context context){
        ArrayList<Locale> all=new ArrayList<>();
        try(XmlResourceParser p=context.getResources().getXml(R.xml.locale_config)){
            while(p.next()!=XmlResourceParser.END_DOCUMENT){
                if(p.getEventType()==XmlResourceParser.START_TAG&&"locale".equals(p.getName())){
                    all.add(Locale.forLanguageTag(p.getAttributeValue("http://schemas.android.com/apk/res/android","name")));
                }
            }
        }catch(Exception e){throw new IllegalStateException(e);}
        return new LocaleList(all.toArray(new Locale[0]));
    }
}
