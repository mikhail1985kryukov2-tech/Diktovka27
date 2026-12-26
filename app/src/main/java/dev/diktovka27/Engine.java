package dev.diktovka27;

import android.content.Context;
import android.media.*;
import com.govorun.lite.model.GigaAmModel;
import com.govorun.lite.transcriber.GigaAmRecognizer;
import java.io.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import android.os.*;
import static dev.diktovka27.Protocol.Problem;

/** One finite recording. The projection and RNN-T decoding stay on the device. */
final class Engine {
    static final ExecutorService audio=Executors.newSingleThreadExecutor();
    static final ExecutorService remote=Executors.newCachedThreadPool();
    static final Handler ui=new Handler(Looper.getMainLooper());
    static class Take {
        final AtomicBoolean cancel=new AtomicBoolean(), stop=new AtomicBoolean();
        final boolean local;
        final int pause;
        final String instructions;
        Take(Context c){
            this(c,false);
        }
        Take(Context c,boolean recognitionOnly){
            android.content.SharedPreferences prefs=c.getSharedPreferences("prefs",0);
            local=recognitionOnly || prefs.getBoolean("offline",false);
            pause=prefs.getInt("pause",1500);
            instructions=Options.editing(prefs.getInt("style",0),prefs.getInt("words",0));
        }
    }
    interface Listener {
        void progress(Take t,String message);
        void result(Take t,String raw,String corrected,String error);
    }
    private static GigaAmRecognizer recognizer;
    private static byte[] vad;
    private static final Runnable unload=()->audio.execute(()->{
        if(recognizer!=null){try{recognizer.close();}catch(Exception ignored){} recognizer=null;}
    });
    private static byte[] vad(Context c) throws Exception {
        if(vad==null)try(InputStream in=c.getAssets().open("silero_vad.onnx")){
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            byte[] buf=new byte[32768]; int n;
            while((n=in.read(buf))!=-1)out.write(buf,0,n);
            vad=out.toByteArray();
        }
        return vad;
    }
    static void prepare(Context c,Runnable callback) {
        audio.execute(()->{
            try{GigaAmModel.INSTANCE.ensureInstalled(c);vad(c);}catch(Exception ignored){}
            ui.post(callback);
        });
    }
    private static void progress(Listener l,Take t,String msg){ui.post(()->{if(!t.cancel.get())l.progress(t,msg);});}
    private static void end(Listener l,Take t,String raw,String output,String error){
        ui.post(()->{if(!t.cancel.get())l.result(t,raw,output,error);});
    }
    private static void record(Context c,Take t,Listener l,Speech s) throws Exception {
        int min=AudioRecord.getMinBufferSize(Speech.RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
        if(min<=0)throw new Problem("Не найден микрофон с частотой 16 кГц.");
        AudioRecord mic=new AudioRecord(MediaRecorder.AudioSource.MIC,Speech.RATE,AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,Math.max(min,Speech.BYTES*16));
        try{
            if(t.cancel.get())return;
            mic.startRecording();
            if(mic.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new Problem("Микрофон занят или отключён.");
            progress(l,t,"■  Запись");
            byte[] data=new byte[Speech.BYTES];
            long until=SystemClock.elapsedRealtime()+31500;int frame=0;
            while(!t.cancel.get() && !t.stop.get() && SystemClock.elapsedRealtime()<until){
                for(int pos=0;pos<data.length;){
                    int n=mic.read(data,pos,data.length-pos);
                    if(n<=0)throw new Problem("Запись прервалась. Проверьте микрофон.");
                    pos+=n;
                }
                if(s.accept(data))break;
                if(++frame%12==0)progress(l,t,(s.heard()?"■  ":"●  ")+(s.millis()/1000)+" с");
            }
        }finally{
            try{mic.stop();}catch(Exception ignored){}mic.release();
        }
    }
    static void start(Context c,Take t,Listener l) {
        audio.execute(()->{
            if(t.cancel.get())return;
            ui.removeCallbacks(unload);
            boolean recording=true;
            String words;
            try(Speech s=new Speech(vad(c),t.pause)){
                record(c,t,l,s);
                if(t.cancel.get())return;
                recording=false;
                if(!s.heard())throw new Problem("Речь не обнаружена. Проверьте доступ к микрофону и повторите попытку.");
                progress(l,t,"Распознавание");
                GigaAmModel.INSTANCE.ensureInstalled(c);
                if(t.cancel.get())return;
                if(recognizer==null)recognizer=GigaAmRecognizer.Companion.open(GigaAmModel.INSTANCE.modelDir(c),4);
                if(t.cancel.get())return;
                words=s.decode(recognizer);
                if(words.isEmpty())throw new Problem("Не удалось разобрать фразу. Повторите фразу.");
            }catch(Exception | LinkageError | OutOfMemoryError ex){
                String why=ex instanceof Problem?ex.getMessage():recording?
                    "Не удалось записать речь. Проверьте разрешение микрофона и ограничения vivo.":
                    "Не удалось распознать речь. Проверьте свободное место и перезапустите приложение.";
                end(l,t,"","",why);return;
            }finally{ui.postDelayed(unload,120000);}
            if(t.cancel.get())return;
            if(t.local){end(l,t,words,words,null);return;}
            progress(l,t,"Правка");
            remote.execute(()->{
                try{if(!t.cancel.get())end(l,t,words,Account.process(c,words,t.instructions,t.cancel),null);}
                catch(Exception ex){end(l,t,words,"",Network.message(ex));}
            });
        });
    }
}
