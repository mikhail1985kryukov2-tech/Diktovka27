package dev.diktovka27;

import static dev.diktovka27.Ui.t;

import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import android.text.TextWatcher;
import android.text.Editable;

/** A private local draft and a real microphone test without the accessibility service. */
public final class TryIt extends Page implements Engine.Listener {
    private EditText draft;
    private Button mic,insert,cancelButton;
    private TextView status;
    private Engine.Take take;
    private String before="",fallback="";
    private int start,end;
    private boolean recording,active,writing;
    private final Runnable timeout=()->{if(take!=null){stop(t(R.string.timeout));}};
    private final Runnable expire=()->{fallback="";if(insert!=null)insert.setVisibility(View.GONE);};

    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        header(t(R.string.test_dictation),this::finish,null);
        LinearLayout panel=card(Glass.ICE);
        h(panel,t(R.string.voice_input));
        desc(panel,t(R.string.voice_mode_note));
        draft=input(panel,t(R.string.enter_text),5,10000);
        draft.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int st,int c,int a){}
            public void onTextChanged(CharSequence s,int st,int before,int count){
                if(!writing&&(take!=null||!fallback.isEmpty()))stop(t(R.string.draft_changed));
            }
            public void afterTextChanged(Editable s){}
        });
        status=label(panel,"",15,TEAL,true,12);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        mic=button(panel,t(R.string.start_voice),Glass.JADE,WHITE,this::press);
        mic.setCompoundDrawablesRelative(glyph(R.drawable.microphone,21,WHITE),null,null,null);
        mic.setCompoundDrawablePadding(dp(6));
        cancelButton=button(panel,t(R.string.cancel),Glass.FROST,NAVY,()->stop(t(R.string.dictation_cancelled)));
        cancelButton.setVisibility(View.GONE);
        insert=button(panel,t(R.string.insert_original),Glass.FROST,TEAL,()->{
            String value=fallback;fallback="";Engine.ui.removeCallbacks(expire);
            insert.setVisibility(View.GONE);commit(value);
        });
        insert.setVisibility(View.GONE);
        desc(panel,t(R.string.voice_demo_note));
        draft.setSaveEnabled(false);
    }
    @Override protected void onResume(){super.onResume();active=true;}
    @Override protected void onPause(){active=false;stop("");super.onPause();}
    private void press(){
        if(take!=null){
            if(recording){recording=false;take.stop.set(true);status.setText(t(R.string.finishing));mic.setText(t(R.string.finishing));}
            return;
        }
        if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},27);return;
        }
        fallback="";insert.setVisibility(View.GONE);Engine.ui.removeCallbacks(expire);
        before=draft.getText().toString();
        start=draft.getSelectionStart();end=draft.getSelectionEnd();
        if(start<0||end<0){start=end=before.length();draft.setSelection(start);}
        if(start!=end){status.setText(t(R.string.deselect));return;}
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(draft.getWindowToken(),0);
        take=new Engine.Take(this);recording=true;
        status.setText(take.local?t(R.string.local_recording):t(R.string.cloud_recording));
        mic.setText(t(R.string.stop));mic.setBackground(ripple(glass(Glass.RECORD,24)));
        cancelButton.setVisibility(View.VISIBLE);
        Engine.ui.postDelayed(timeout,100000);
        Engine.start(getApplicationContext(),take,this);
    }
    private void stop(String message){
        if(take!=null)take.cancel.set(true);
        take=null;recording=false;fallback="";
        Engine.ui.removeCallbacks(timeout);Engine.ui.removeCallbacks(expire);
        if(mic!=null){mic.setText(t(R.string.start_voice));mic.setBackground(ripple(glass(Glass.JADE,24)));cancelButton.setVisibility(View.GONE);insert.setVisibility(View.GONE);status.setText(message);}
    }
    private boolean unchanged(){
        return draft.getText().toString().equals(before) && draft.getSelectionStart()==start && draft.getSelectionEnd()==end;
    }
    private void commit(String value){
        if(!active||value.isEmpty()||!unchanged()){stop(t(R.string.draft_changed));return;}
        if(before.length()+value.length()>10000){stop(t(R.string.insert_failed));return;}
        writing=true;
        try{
            String prepared=Target.spacing(value,start==0?null:before.charAt(start-1),start==before.length()?null:before.charAt(start));
            if(before.length()+prepared.length()>10000){status.setText(t(R.string.insert_failed));return;}
            draft.getText().insert(start,prepared);
            draft.setSelection(start+prepared.length());status.setText(t(R.string.done));
        }finally{writing=false;}
    }
    @Override public void progress(Engine.Take t,boolean isRecording,String message){
        if(t!=take||!active||isRecording&&t.stop.get())return;
        recording=isRecording;status.setText(message);
        mic.setText(isRecording?t(R.string.stop):t(R.string.finishing));
    }
    @Override public void result(Engine.Take t,String raw,String corrected,String error){
        if(t!=take||!active)return;
        stop("");
        if(!unchanged()){status.setText(t(R.string.draft_changed));return;}
        if(error!=null){
            status.setText(error);
            if(!raw.isEmpty()){
                fallback=raw;insert.setVisibility(View.VISIBLE);Engine.ui.postDelayed(expire,15000);
            }
        }else commit(corrected);
    }
}
