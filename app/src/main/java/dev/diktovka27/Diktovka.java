package dev.diktovka27;

import android.app.Application;
import android.app.LocaleManager;
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.LocaleList;

public final class Diktovka extends Application {
    @Override public void onCreate(){
        super.onCreate();
        removeLegacySecretary(this);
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
    // Upgrading from 1.5 retires its local contact rules and draft notifications.
    // The listener component and every sending path are removed from the application.
    static void removeLegacySecretary(Context context){
        context.deleteSharedPreferences("max_secretary");
        NotificationManager notices=context.getSystemService(NotificationManager.class);
        if(notices!=null){
            notices.cancel(2707);
            notices.deleteNotificationChannel("max_review");
        }
    }
    @Override public void onConfigurationChanged(Configuration config){
        super.onConfigurationChanged(config);
        Ui.app=Ui.localized(this);
    }
}
