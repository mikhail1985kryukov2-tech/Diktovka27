package dev.diktovka27;

import static dev.diktovka27.Ui.t;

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
        final String instructions,styleName;
        Take(Context c){
            this(c,false);
        }
        Take(Context c,boolean recognitionOnly){
            android.content.SharedPreferences prefs=c.getSharedPreferences("prefs",0);
            local=recognitionOnly || prefs.getBoolean("offline",true);
            pause=prefs.getInt("pause",1500);
            int style=Options.style(prefs.getInt("style",0));
            styleName=Ui.styles()[style];
            instructions=Options.editing(style,prefs.getInt("words",0));
        }
    }
    interface Listener {
        void progress(Take t,boolean recording,String message);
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
    private static void progress(Listener l,Take t,boolean recording,String msg){ui.post(()->{if(!t.cancel.get())l.progress(t,recording,msg);});}
    private static void end(Listener l,Take t,String raw,String output,String error){
        ui.post(()->{if(!t.cancel.get())l.result(t,raw,output,error);});
    }
    private static void record(Context c,Take t,Listener l,Speech s) throws Exception {
        int min=AudioRecord.getMinBufferSize(Speech.RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
        if(min<=0)throw new Problem(t(R.string.no_mic));
        AudioRecord mic=new AudioRecord(MediaRecorder.AudioSource.MIC,Speech.RATE,AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,Math.max(min,Speech.BYTES*16));
        try{
            if(t.cancel.get())return;
            mic.startRecording();
            if(mic.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new Problem(t(R.string.mic_busy));
            progress(l,t,true,"■  "+t(R.string.recording_status));
            byte[] data=new byte[Speech.BYTES];
            long until=SystemClock.elapsedRealtime()+31500;int frame=0;
            while(!t.cancel.get() && !t.stop.get() && SystemClock.elapsedRealtime()<until){
                for(int pos=0;pos<data.length;){
                    int n=mic.read(data,pos,data.length-pos);
                    if(n<=0)throw new Problem(t(R.string.recording_error));
                    pos+=n;
                }
                if(s.accept(data))break;
                if(++frame%12==0)progress(l,t,true,(s.heard()?"■  ":"●  ")+(s.millis()/1000)+" "+t(R.string.seconds));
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
                if(!s.heard())throw new Problem(t(R.string.no_speech));
                progress(l,t,false,t(R.string.recognizing));
                GigaAmModel.INSTANCE.ensureInstalled(c);
                if(t.cancel.get())return;
                if(recognizer==null)recognizer=GigaAmRecognizer.Companion.open(GigaAmModel.INSTANCE.modelDir(c),4);
                if(t.cancel.get())return;
                words=s.decode(recognizer);
                if(words.isEmpty())throw new Problem(t(R.string.unclear));
            }catch(Exception | LinkageError | OutOfMemoryError ex){
                String why=ex instanceof Problem?ex.getMessage():recording?
                    t(R.string.record_failed):
                    t(R.string.recognize_failed);
                end(l,t,"","",why);return;
            }finally{ui.postDelayed(unload,120000);}
            if(t.cancel.get())return;
            if(t.local){end(l,t,words,words,null);return;}
            progress(l,t,false,t(R.string.editing_status)+" · "+t.styleName);
            remote.execute(()->{
                try{
                    if(t.cancel.get())return;
                    String edited=Account.process(c,words,t.instructions,t.cancel);
                    if(FactGuard.changed(words,edited))end(l,t,words,"",t(R.string.fact_warning));
                    else end(l,t,words,edited,null);
                }
                catch(Exception ex){end(l,t,words,"",Network.message(ex));}
            });
        });
    }
}
