package dev.diktovka27;

import static dev.diktovka27.Ui.t;

import android.app.AlertDialog;
import android.content.*;
import android.os.Bundle;
import android.speech.*;
import android.speech.tts.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static dev.diktovka27.Page.WHITE;
import static dev.diktovka27.Options.LANG;

/** Holds only the two current phrases, in memory, for the lifetime of this activity. */
final class Conversation implements Engine.Listener {
    private final Home h;
    private final SharedPreferences prefs;
    private final int[] lang=new int[2];
    private final String[] phrase={"",""};
    private final TextView[] content=new TextView[2],titles=new TextView[2];
    private final Button[] mic=new Button[2];
    private final ImageButton[] speaker=new ImageButton[2];
    private TextView status;
    private boolean visible,signed,translating,stopping,face;
    private LinearLayout firstPanel;
    private Runnable login;
    private int side=-1;
    private Engine.Take take;
    private SpeechRecognizer recognizer;
    private AtomicBoolean cancel;
    private int generation;
    private TextToSpeech tts;
    private boolean voiceReady;
    private int pendingVoice=-1;
    private final Runnable timeout=()->{if(side!=-1)end(t(R.string.timed_out));};

    Conversation(Home home,SharedPreferences prefs){
        h=home;this.prefs=prefs;
        lang[0]=Options.language(prefs.getInt("from",0));
        lang[1]=Options.language(prefs.getInt("to",1));
        if(lang[0]==lang[1])lang[1]=lang[0]==0?1:0;
    }
    void show(boolean signed,Runnable login){
        visible=true;this.signed=signed;this.login=login;
        face=prefs.getBoolean("face",false);
        LinearLayout panels=h.column();
        boolean wide=h.getResources().getConfiguration().screenWidthDp>=640;
        if(wide)panels.setOrientation(LinearLayout.HORIZONTAL);
        h.body.addView(panels,h.box(0));
        for(int i=0;i<2;i++){
            int index=i;
            LinearLayout panel=h.card(panels,Glass.ICE);
            if(wide){
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
                lp.topMargin=h.dp(14);if(i==1)lp.setMarginStart(h.dp(12));panel.setLayoutParams(lp);
            }
            if(i==0){firstPanel=panel;panel.setRotation(face?180f:0f);}
            LinearLayout head=h.row(panel,0);
            TextView title=h.label(head,"",18,h.NAVY,true,0);
            title.setLayoutParams(h.weight());title.setMinHeight(h.dp(48));
            title.setGravity(Gravity.CENTER_VERTICAL);
            title.setCompoundDrawablesRelative(null,null,h.glyph(R.drawable.down,19,h.GRAY),null);
            title.setCompoundDrawablePadding(h.dp(3));title.setFocusable(true);
            title.setSoundEffectsEnabled(false);
            title.setOnClickListener(v->choose(index));
            h.icon(head,R.drawable.type,t(R.string.enter_text),false,()->edit(index));
            speaker[i]=h.icon(head,R.drawable.say,t(R.string.listen),false,()->speak(index));
            h.line(panel);
            content[i]=h.label(panel,"",18,h.NAVY,false,10);
            content[i].setMinHeight(h.dp(32));content[i].setTextIsSelectable(true);
            content[i].setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
            titles[i]=title;
            mic[i]=h.button(panel,"",Glass.BLUE,WHITE,()->record(index));
            mic[i].setOnLongClickListener(v->{if(side==-1)return false;end("");return true;});
        }
        LinearLayout tools=h.row(h.body,7);
        h.icon(tools,R.drawable.flip,t(R.string.swap),true,()->{
            end("");int old=lang[0];lang[0]=lang[1];lang[1]=old;
            String temp=phrase[0];phrase[0]=phrase[1];phrase[1]=temp;
            save();
        });
        status=h.label(tools,"",15,h.GRAY,false,0);status.setLayoutParams(h.weight());
        status.setGravity(Gravity.CENTER);status.setPaddingRelative(h.dp(8),0,h.dp(8),0);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        h.icon(tools,R.drawable.clear,t(R.string.clear_both),true,()->{phrase[0]=phrase[1]="";end("");});
        Switch facing=new Switch(h);
        facing.setText(t(R.string.face_to_face));facing.setTextColor(h.NAVY);
        facing.setTextSize(16);facing.setMinHeight(h.dp(48));facing.setChecked(face);
        facing.setOnCheckedChangeListener((v,on)->{face=on;prefs.edit().putBoolean("face",on).apply();firstPanel.setRotation(on?180f:0f);});
        h.body.addView(facing,h.box(7));
        h.desc(h.body,t(R.string.editing_note));
        if(!signed){
            Button auth=h.button(h.body,t(R.string.sign_in),Glass.FROST,h.TEAL,login);
            auth.setLayoutParams(h.box(5));
        }
        render();
    }
    private void render(){
        if(!visible)return;
        for(int i=0;i<2;i++){
            String[] l=LANG[lang[i]];
            TextView title=titles[i];
            title.setText(Ui.language(lang[i]));title.setContentDescription(t(R.string.choose_language)+". "+Ui.language(lang[i]));
            boolean empty=phrase[i].isEmpty();
            content[i].setTextColor(empty?h.GRAY:h.NAVY);
            content[i].setText(empty?(i==0?t(R.string.your_phrase):t(R.string.their_phrase)):phrase[i]);
            speaker[i].setEnabled(!empty && side==-1);
            speaker[i].setAlpha(speaker[i].isEnabled()?1f:.42f);
            boolean active=side==i;
            boolean listening=active&&!translating&&!stopping;
            mic[i].setBackground(h.ripple(h.glass(active?Glass.RECORD:i==0?Glass.BLUE:Glass.JADE,24)));
            mic[i].setCompoundDrawablesRelative(active?null:h.glyph(R.drawable.microphone,21,WHITE),null,null,null);
            mic[i].setPaddingRelative(h.dp(20),h.dp(9),h.dp(40),h.dp(9));
            mic[i].setCompoundDrawablePadding(h.dp(3));
            mic[i].setText(active?(listening?t(R.string.stop):t(R.string.abort)):l[2]);
            mic[i].setContentDescription(active?mic[i].getText():t(R.string.speak_language)+". "+Ui.language(lang[i]));
            mic[i].setEnabled(active||side==-1);
            mic[i].setAlpha(mic[i].isEnabled()?1f:.48f);
        }
        if(side==-1)status.setText(signed?t(R.string.select_mic):t(R.string.login_translate));
    }
    private void save(){
        prefs.edit().putInt("from",lang[0]).putInt("to",lang[1]).apply();
        h.feedback.tap();render();
    }
    private void choose(int i){
        if(side!=-1)end("");
        String[] names=new String[LANG.length];
        for(int n=0;n<names.length;n++)names[n]=Ui.pair(Ui.language(n),LANG[n][2]);
        new AlertDialog.Builder(h).setTitle(t(R.string.speaker_language)).setSingleChoiceItems(names,lang[i],(d,n)->{
            d.dismiss();
            if(lang[i]==n)return;
            silence();
            if(lang[1-i]==n){
                lang[1-i]=lang[i];String temp=phrase[0];phrase[0]=phrase[1];phrase[1]=temp;
            }else phrase[i]=phrase[1-i]="";
            lang[i]=n;save();
        }).setNegativeButton(t(R.string.cancel),null).show();
    }
    private void edit(int i){
        if(side!=-1)end("");
        if(!signed){login.run();return;}
        silence();
        LinearLayout pane=h.column();pane.setPadding(h.dp(18),0,h.dp(18),0);
        EditText text=h.input(pane,t(R.string.enter_phrase),3,4000);
        text.setText(phrase[i]);text.setSelection(text.length());
        text.setImeHintLocales(android.os.LocaleList.forLanguageTags(LANG[lang[i]][0]));
        AlertDialog dlg=new AlertDialog.Builder(h).setTitle(Ui.language(lang[i])+" → "+Ui.language(lang[1-i]))
            .setView(pane).setNegativeButton(t(R.string.cancel),null).setPositiveButton(t(R.string.translate),null).create();
        dlg.setOnShowListener(dialog->dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String source=text.getText().toString().trim();
            if(source.isEmpty()){text.setError(t(R.string.enter_phrase));return;}
            dlg.dismiss();
            if(visible && side==-1){side=i;translate(source);}
        }));
        dlg.show();
    }
    private void record(int i){
        if(side!=-1){
            if(side!=i)return;
            if(translating||stopping){end("");return;}
            stopping=true;render();status.setText(t(R.string.recognizing_wait));
            if(take!=null)take.stop.set(true);
            else if(recognizer!=null)try{recognizer.stopListening();}catch(RuntimeException e){end(t(R.string.record_interrupted));}
            return;
        }
        if(!signed){login.run();return;}
        if(!h.mic()){h.requestMic();return;}
        silence();
        if(lang[i]==0){
            begin(i);
            take=new Engine.Take(h,true);Engine.start(h.getApplicationContext(),take,this);
        }else{
            try{
                if(SpeechRecognizer.isOnDeviceRecognitionAvailable(h)){system(i,true);return;}
            }catch(RuntimeException ignored){}
            confirm(i);
        }
    }
    private void begin(int i){
        side=i;generation++;render();status.setText(t(R.string.preparing));
        Engine.ui.postDelayed(timeout,65000);
    }
    @Override public void progress(Engine.Take t,boolean recording,String s){
        if(t!=take||!visible||stopping)return;
        if(!recording){stopping=true;render();}
        status.setText(s);
    }
    @Override public void result(Engine.Take t,String raw,String corrected,String error){
        if(t!=take||!visible)return;
        take=null;
        if(error!=null){end(error);return;}
        translate(raw);
    }
    private void confirm(int i){
        boolean available;
        try{available=SpeechRecognizer.isRecognitionAvailable(h);}catch(RuntimeException e){available=false;}
        if(!available){end(t(R.string.no_recognizer));return;}
        int request=generation;
        new AlertDialog.Builder(h).setTitle(t(R.string.recognition))
            .setMessage(t(R.string.cloud_permission))
            .setPositiveButton(t(R.string.allow),(d,w)->{if(visible && generation==request)system(i,false);})
            .setNeutralButton(t(R.string.enter_text),(d,w)->{if(visible && generation==request)edit(i);})
            .setNegativeButton(t(R.string.cancel),null).show();
    }
    private void system(int i,boolean local){
        begin(i);
        int request=generation;
        try{
            recognizer=local?SpeechRecognizer.createOnDeviceSpeechRecognizer(h):SpeechRecognizer.createSpeechRecognizer(h);
            recognizer.setRecognitionListener(new RecognitionListener(){
                boolean current(){return visible&&generation==request&&recognizer!=null;}
                public void onReadyForSpeech(Bundle p){if(current())status.setText(t(R.string.speak_now));}
                public void onBeginningOfSpeech(){if(current())status.setText(t(R.string.listening));}
                public void onRmsChanged(float v){}
                public void onBufferReceived(byte[] v){}
                public void onPartialResults(Bundle v){}
                public void onEvent(int type,Bundle p){}
                public void onEndOfSpeech(){
                    if(current()){stopping=true;render();status.setText(t(R.string.recognizing_wait));}
                }
                public void onError(int code){
                    if(!current())return;
                    if(code==SpeechRecognizer.ERROR_NO_MATCH||code==SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                        end(t(R.string.try_again));
                    else if(code==SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)end(t(R.string.allow_mic));
                    else if(local){end("");confirm(i);}
                    else end(t(R.string.no_result));
                }
                public void onResults(Bundle b){
                    if(!current())return;
                    ArrayList<String> r=b==null?null:b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if(r==null||r.isEmpty()||r.get(0)==null||r.get(0).trim().isEmpty()){end(t(R.string.repeat_phrase));return;}
                    translate(r.get(0).trim());
                }
            });
            Intent intent=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE,LANG[lang[i]][0])
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,local)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,false)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1);
            recognizer.startListening(intent);
        }catch(RuntimeException e){
            end(local?"":t(R.string.type_instead));
            if(local)confirm(i);
        }
    }
    private void closeRecognizer(){
        SpeechRecognizer r=recognizer;recognizer=null;
        if(r!=null){
            try{r.cancel();}catch(RuntimeException ignored){}
            try{r.destroy();}catch(RuntimeException ignored){}
        }
    }
    private void translate(String source){
        closeRecognizer();
        int request=++generation, dest=1-side;
        String instructions=Options.translation(lang[side],lang[dest]);
        phrase[side]=source;phrase[dest]="";
        translating=true;
        render();status.setText(t(R.string.translating));
        Engine.ui.removeCallbacks(timeout);Engine.ui.postDelayed(timeout,90000);
        AtomicBoolean signal=cancel=new AtomicBoolean();
        Context app=h.getApplicationContext();
        Engine.remote.execute(()->{
            try{
                String answer=Account.process(app,source,instructions,signal);
                Engine.ui.post(()->{
                    if(!visible||generation!=request||signal.get())return;
                    phrase[dest]=answer;end("");
                });
            }catch(Exception e){
                Engine.ui.post(()->{if(visible&&generation==request&&!signal.get())end(Network.message(e));});
            }
        });
    }
    private void speak(int index){
        if(side!=-1||phrase[index].isEmpty())return;
        pendingVoice=index;
        if(tts!=null){if(voiceReady)readAloud();return;}
        try{
            tts=new TextToSpeech(h.getApplicationContext(),result->Engine.ui.post(()->{
                if(tts==null)return;
                voiceReady=result==TextToSpeech.SUCCESS;
                if(!voiceReady){voiceError();return;}
                readAloud();
            }));
        }catch(RuntimeException e){voiceError();}
    }
    private void readAloud(){
        int index=pendingVoice;pendingVoice=-1;
        if(!visible||index<0||side!=-1)return;
        try{
            Locale requested=Locale.forLanguageTag(LANG[lang[index]][0]);
            Voice best=null;
            for(Voice v:tts.getVoices()){
                if(v.isNetworkConnectionRequired()||!requested.getLanguage().equals(v.getLocale().getLanguage()))continue;
                if(v.getFeatures()!=null && v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))continue;
                if(best==null||requested.equals(v.getLocale()))best=v;
                if(requested.equals(v.getLocale()))break;
            }
            if(best==null || tts.setVoice(best)!=TextToSpeech.SUCCESS){voiceError();return;}
            if(phrase[index].length()>TextToSpeech.getMaxSpeechInputLength()){
                status.setText(t(R.string.tts_too_long));return;
            }
            status.setText(t(R.string.select_mic));
            if(tts.speak(phrase[index],TextToSpeech.QUEUE_FLUSH,null,"phrase-"+generation)!=TextToSpeech.SUCCESS)voiceError();
        }catch(RuntimeException e){voiceError();}
    }
    private void voiceError(){
        pendingVoice=-1;
        if(visible)status.setText(t(R.string.check_voices));
        if(!voiceReady&&tts!=null){try{tts.shutdown();}catch(RuntimeException ignored){}tts=null;}
    }
    private void silence(){
        pendingVoice=-1;
        if(tts!=null)try{tts.stop();}catch(RuntimeException ignored){}
    }
    private void end(String message){
        generation++;
        Engine.ui.removeCallbacks(timeout);
        if(take!=null)take.cancel.set(true);
        if(cancel!=null)cancel.set(true);
        take=null;cancel=null;
        silence();closeRecognizer();
        side=-1;translating=false;stopping=false;
        if(visible){render();if(!message.isEmpty())status.setText(message);}
    }
    void pause(){visible=false;end("");}
    void release(){
        pause();phrase[0]=phrase[1]="";
        if(tts!=null){try{tts.shutdown();}catch(RuntimeException ignored){}tts=null;}
    }
}
