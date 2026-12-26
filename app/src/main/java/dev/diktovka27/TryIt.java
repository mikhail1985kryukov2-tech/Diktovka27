package dev.diktovka27;

import static dev.diktovka27.Ui.t;

import android.os.Bundle;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;

public final class TryIt extends Page {
    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        header(t(R.string.test_dictation),this::finish,null);
        EditText text=input(body,t(R.string.tap_mic),6,10000);
        text.requestFocus();
        text.postDelayed(()->getSystemService(InputMethodManager.class).showSoftInput(text,InputMethodManager.SHOW_IMPLICIT),350);
    }
}
