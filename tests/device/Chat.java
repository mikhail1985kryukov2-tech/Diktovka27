package dev.diktovka27.preview.tests;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.*;
import java.util.ArrayList;
import java.util.Arrays;

/** Disposable chat fixture. No network, accounts, or actual send action. */
public final class Chat extends Activity {
    private static final String ORIGINAL="Test draft";
    private EditText editor;
    private TextView status;
    private int sends;
    private boolean started;
    private String mode;
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        mode=getIntent().getStringExtra("mode");
        LinearLayout layout=new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(50,150,50,0);
        status=new TextView(this);
        status.setText("Test chat");
        layout.addView(status);
        editor=new EditText(this);
        editor.setInputType(InputType.TYPE_CLASS_TEXT);
        editor.setSingleLine(true);
        editor.setImeOptions(EditorInfo.IME_ACTION_SEND);
        editor.setText(ORIGINAL);
        editor.setSelection(ORIGINAL.length());
        editor.setOnEditorActionListener((v,action,key)->{
            status.setText("Send actions "+(++sends));
            return true;
        });
        layout.addView(editor);
        setContentView(layout);
        if("editor".equals(mode)){
            getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE |
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            editor.requestFocus();
        }
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(!focused)return;
        if("editor".equals(mode)){
            editor.requestFocus();
            editor.post(()->getWindow().getInsetsController().show(WindowInsets.Type.ime()));
            return;
        }
        if(started)return;
        started=true;
        String target=getIntent().getStringExtra("target");
        Intent request=new Intent().setType("text/plain")
            .setPackage(target==null?"dev.diktovka27.preview":target);
        if("multi".equals(mode)){
            request.setAction(Intent.ACTION_SEND_MULTIPLE).putCharSequenceArrayListExtra(Intent.EXTRA_TEXT,
                new ArrayList<CharSequence>(Arrays.asList("Заявка на объект №27","Когда можно приехать?")));
        }else if("share".equals(mode)){
            request.setAction(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT,"Согласуем дату завтра?");
        }else{
            request.setAction(Intent.ACTION_PROCESS_TEXT).putExtra(Intent.EXTRA_PROCESS_TEXT,"Встречаемся в 10:30?")
                .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY,"readonly".equals(mode));
        }
        startActivityForResult(request,27);
    }
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
        super.onActivityResult(requestCode,resultCode,data);
        boolean untouched=requestCode==27 && resultCode==RESULT_CANCELED && data==null &&
            ORIGINAL.contentEquals(editor.getText()) && sends==0;
        status.setText(untouched?"Returned unchanged "+mode:"Unexpected result");
    }
}
