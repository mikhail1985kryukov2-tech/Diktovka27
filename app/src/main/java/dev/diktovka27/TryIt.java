package dev.diktovka27;

import android.os.Bundle;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;

public final class TryIt extends Page {
    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        header("Проверка диктовки",this::finish,null);
        EditText text=input(body,"Нажмите на микрофон над клавиатурой",6,10000);
        text.requestFocus();
        text.postDelayed(()->getSystemService(InputMethodManager.class).showSoftInput(text,InputMethodManager.SHOW_IMPLICIT),350);
    }
}
