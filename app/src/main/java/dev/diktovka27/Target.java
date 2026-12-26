package dev.diktovka27;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import com.govorun.lite.service.InputFieldFilter;
import java.util.Locale;

final class Target {
    static boolean accepts(int type,String field,String hint,String options){
        if((type & InputType.TYPE_MASK_CLASS)!=InputType.TYPE_CLASS_TEXT)return false;
        int v=type & InputType.TYPE_MASK_VARIATION;
        if(v==InputType.TYPE_TEXT_VARIATION_PASSWORD || v==InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            v==InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)return false;
        String m=(" "+field+" "+hint+" "+options).toLowerCase(Locale.ROOT);
        for(String blocked:new String[]{"password","passcode","one-time-code","onetimecode","one_time_code","otp","smscode","sms_code",
            "verification code","security code","two-factor","парол","код из","пин-код","код подтвержд","код доступа","одноразов",
            "секретный код","код безопас","смс-код","код смс","验证码","密码","cvv","cvc2","pin code"})
            if(m.contains(blocked))return false;
        return !m.matches("(?s).*\\b(pin|cvc|2fa|mfa)\\b.*");
    }
    static boolean literal(EditorInfo e) {
        int v=e.inputType & InputType.TYPE_MASK_VARIATION;
        return v==InputType.TYPE_TEXT_VARIATION_URI || v==InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
               v==InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS;
    }
    static boolean usable(EditorInfo e) {
        return e!=null && e.packageName!=null && !e.packageName.isEmpty() && !InputFieldFilter.INSTANCE.isPasswordField(e)
            && accepts(e.inputType,e.fieldName,e.hintText==null?"":e.hintText.toString(),e.privateImeOptions);
    }
    // Join dictations without joining adjacent words. Never put context into a network request.
    static String spacing(String text,Character left,Character right) {
        if(text.isEmpty())return text;
        boolean before=left!=null && !Character.isWhitespace(left) && "([{«„—/\\@#".indexOf(left)<0 &&
            ",.!?…:;)]}»%".indexOf(text.charAt(0))<0;
        boolean after=right!=null && Character.isLetterOrDigit(right);
        return (before?" ":"")+text+(after?" ":"");
    }
    static boolean matches(long start,long current,boolean unlocked,boolean shown,boolean selected){
        return start==current && unlocked && shown && !selected;
    }
}
