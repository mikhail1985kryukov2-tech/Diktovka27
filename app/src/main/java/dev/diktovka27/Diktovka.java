package dev.diktovka27;

import android.app.Application;
import android.app.LocaleManager;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.LocaleList;

public final class Diktovka extends Application {
    @Override public void onCreate(){
        super.onCreate();
        // Only initialize once. Keep explicit choices made in Android's per-app language settings.
        SharedPreferences prefs=getSharedPreferences("prefs",MODE_PRIVATE);
        if(!prefs.getBoolean("languageInitialized",false)){
            LocaleManager manager=getSystemService(LocaleManager.class);
            if(manager.getApplicationLocales().isEmpty()){
                manager.setApplicationLocales(LocaleList.forLanguageTags("ru"));
            }
            prefs.edit().putBoolean("languageInitialized",true).apply();
        }
        Ui.app=Ui.localized(this);
    }
    @Override public void onConfigurationChanged(Configuration config){
        super.onConfigurationChanged(config);
        Ui.app=Ui.localized(this);
    }
}
