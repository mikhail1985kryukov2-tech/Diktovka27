package dev.diktovka27;

import android.app.NotificationManager;
import android.content.Context;
import android.media.*;

final class Feedback {
    private final Context app;
    private SoundPool player;
    private int sample;
    private volatile boolean loaded;
    Feedback(Context c){
        app=c.getApplicationContext();
        try{
            AudioAttributes attr=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
            player=new SoundPool.Builder().setMaxStreams(1).setAudioAttributes(attr).build();
            player.setOnLoadCompleteListener((p,id,status)->loaded=status==0);
            sample=player.load(app,R.raw.glass_tap,1);
        }catch(RuntimeException ignored){}
    }
    void tap(){
        try{
            if(!loaded || player==null || !app.getSharedPreferences("prefs",0).getBoolean("sound",true))return;
            AudioManager audio=app.getSystemService(AudioManager.class);
            if(audio==null || audio.getRingerMode()!=AudioManager.RINGER_MODE_NORMAL ||
               audio.getStreamVolume(AudioManager.STREAM_SYSTEM)<=0 ||
               app.getSystemService(NotificationManager.class).getCurrentInterruptionFilter()!=NotificationManager.INTERRUPTION_FILTER_ALL)return;
            player.play(sample,.62f,.62f,1,0,1f);
        }catch(RuntimeException ignored){}
    }
    void close(){loaded=false;if(player!=null){player.release();player=null;}}
}
