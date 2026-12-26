package dev.diktovka27;

import static dev.diktovka27.Ui.t;

import android.app.*;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.function.IntConsumer;
import static android.view.ViewGroup.LayoutParams.*;

abstract class Page extends Activity {
    static final int PAPER=0x65ffffff, WHITE=0xffffffff, NAVY=0xff11264c, TEAL=0xff064ab7,
            MINT=0xffdbfff4, PALE=0x90f4fbff, GRAY=0xff344d73;
    LinearLayout body;
    ScrollView scroll;
    Feedback feedback;
    @Override protected void attachBaseContext(Context base){
        super.attachBaseContext(Ui.localized(base));
    }
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        feedback=new Feedback(this);
        getWindow().setDecorFitsSystemWindows(false);
        scroll=new ScrollView(this);
        scroll.setBackground(glass(Glass.SKY,0));
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setOnApplyWindowInsetsListener((v,insets)->{
            Insets a=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
            int extra=Math.max(0,(getResources().getDisplayMetrics().widthPixels-dp(568))/2);
            v.setPadding(a.left+extra,a.top,a.right+extra,a.bottom);
            return insets;
        });
        body=column();
        body.setPadding(dp(16),dp(10),dp(16),dp(28));
        scroll.addView(body,new ScrollView.LayoutParams(MATCH_PARENT,WRAP_CONTENT));
        setContentView(scroll);
    }
    @Override protected void onDestroy(){feedback.close();super.onDestroy();}
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    Glass glass(int kind,int corner){return new Glass(kind,getResources().getDisplayMetrics().density,corner);}
    Drawable ripple(Drawable d){return new RippleDrawable(ColorStateList.valueOf(0x301b76ff),d,null);}
    Drawable glyph(int id,int size,int color){
        Drawable icon=getDrawable(id).mutate();
        icon.setBounds(0,0,dp(size),dp(size));
        if(color!=0)icon.setTint(color);
        return icon;
    }
    LinearLayout column(){
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);return l;
    }
    LinearLayout row(LinearLayout parent,int top){
        LinearLayout l=new LinearLayout(this);l.setGravity(Gravity.CENTER_VERTICAL);
        l.setBaselineAligned(false);parent.addView(l,box(top));return l;
    }
    LinearLayout.LayoutParams weight(){return new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);}
    LinearLayout.LayoutParams box(int top){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);
        lp.topMargin=dp(top);return lp;
    }
    LinearLayout card(int kind){
        LinearLayout card=column();card.setBackground(glass(kind,26));
        card.setElevation(dp(3));card.setOutlineSpotShadowColor(0x512968b6);
        card.setPadding(dp(16),dp(16),dp(16),dp(16));
        body.addView(card,box(14));return card;
    }
    TextView label(LinearLayout parent,CharSequence value,int size,int fg,boolean bold,int top){
        TextView t=new TextView(this);
        t.setText(value);t.setTextColor(fg);t.setTextSize(TypedValue.COMPLEX_UNIT_SP,size);
        t.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif", Typeface.NORMAL));
        t.setIncludeFontPadding(false);t.setLineSpacing(dp(2),1);
        parent.addView(t,box(top));return t;
    }
    ImageButton icon(LinearLayout p,int id,String name,boolean bg,Runnable run){
        ImageButton b=new ImageButton(this);
        b.setImageDrawable(glyph(id,23,NAVY));b.setContentDescription(name);
        b.setBackground(ripple(bg?glass(Glass.ICE,26):new ColorDrawable(Color.TRANSPARENT)));
        b.setSoundEffectsEnabled(false);b.setOnClickListener(v->run.run());
        p.addView(b,new LinearLayout.LayoutParams(dp(48),dp(48)));return b;
    }
    void header(String value,Runnable back,Runnable settings){
        LinearLayout top=row(body,2);
        if(back!=null)icon(top,R.drawable.back,t(R.string.back),true,back);
        TextView t=label(top,value,back==null?25:22,NAVY,true,0);
        t.setLayoutParams(weight());t.setGravity(Gravity.CENTER_VERTICAL);
        t.setAccessibilityHeading(true);t.setLetterSpacing(-.026f);
        if(back==null){
            t.setCompoundDrawablesRelative(glyph(R.drawable.mark,37,0),null,null,null);
            t.setCompoundDrawablePadding(dp(9));
        }else t.setPaddingRelative(dp(12),0,0,0);
        if(settings!=null)icon(top,R.drawable.controls,t(R.string.settings),true,settings);
    }
    void h(LinearLayout p,String text){label(p,text,18,NAVY,true,0).setAccessibilityHeading(true);}
    void desc(LinearLayout p,String text){label(p,text,16,GRAY,false,8);}
    void line(LinearLayout p){
        View v=new View(this);v.setBackgroundColor(0x2255779d);p.addView(v,new LinearLayout.LayoutParams(-1,Math.max(1,dp(1))));
    }
    Button button(LinearLayout p,String text,int kind,int color,Runnable act){
        Button b=new Button(this);
        b.setSoundEffectsEnabled(false);b.setAllCaps(false);b.setText(text);b.setTextSize(16);b.setTextColor(color);
        b.setMinHeight(dp(50));b.setMinimumHeight(dp(50));b.setMinWidth(0);b.setMinimumWidth(0);
        b.setPadding(dp(10),dp(11),dp(10),dp(11));b.setGravity(Gravity.CENTER);
        b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        b.setElevation(0f);b.setStateListAnimator(null);
        b.setBackground(ripple(glass(kind,24)));b.setOnClickListener(v->act.run());
        p.addView(b,box(11));return b;
    }
    void action(LinearLayout p,String name,String value,Runnable run){
        LinearLayout l=row(p,0);l.setMinimumHeight(dp(54));
        l.setPaddingRelative(dp(1),dp(8),0,dp(8));
        l.setBackground(ripple(new ColorDrawable(Color.TRANSPARENT)));
        l.setSoundEffectsEnabled(false);l.setFocusable(true);l.setOnClickListener(v->run.run());
        TextView t=label(l,name,16,NAVY,true,0);t.setLayoutParams(weight());
        TextView val=label(l,value,15,TEAL,false,0);
        val.setLayoutParams(new LinearLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT));
        val.setMaxWidth(Math.min(dp(180),getResources().getDisplayMetrics().widthPixels*4/10));
        val.setMaxLines(2);val.setEllipsize(android.text.TextUtils.TruncateAt.END);
        val.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        val.setCompoundDrawablesRelative(null,null,glyph(R.drawable.next,17,GRAY),null);
        val.setCompoundDrawablePadding(dp(5));
    }
    void choices(LinearLayout parent,String[] values,int chosen,boolean tabs,IntConsumer change){
        LinearLayout host=row(parent,tabs?17:10);
        host.setBackground(glass(Glass.ICE,tabs?30:24));host.setPadding(dp(4),dp(4),dp(4),dp(4));
        for(int i=0;i<values.length;i++){
            int index=i;
            boolean selected=chosen==i;
            RadioButton v=new RadioButton(this);v.setButtonDrawable((Drawable)null);
            v.setText(values[i]);v.setTextSize(tabs?16:15);v.setTextColor(selected?WHITE:NAVY);
            v.setGravity(Gravity.CENTER);v.setPadding(dp(3),dp(8),dp(3),dp(8));
            v.setMinimumHeight(dp(48));v.setMinHeight(dp(48));
            v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));v.setChecked(selected);
            if(tabs&&getResources().getConfiguration().fontScale<=1.12f&&getResources().getConfiguration().screenWidthDp>=344
                &&v.getPaint().measureText(values[i])<dp(getResources().getConfiguration().screenWidthDp/2-70)){
                v.setCompoundDrawablesRelative(glyph(i==0?R.drawable.wave:R.drawable.chat,20,selected?WHITE:NAVY),null,null,null);
                v.setCompoundDrawablePadding(dp(3));v.setPaddingRelative(dp(13),dp(8),dp(9),dp(8));
            }
            v.setBackground(selected?ripple(glass(Glass.BLUE,24)):ripple(new ColorDrawable(Color.TRANSPARENT)));
            v.setSoundEffectsEnabled(false);
            v.setOnClickListener(x->{v.setChecked(selected);if(!selected){feedback.tap();change.accept(index);}});
            host.addView(v,weight());
        }
    }
    void message(String title,String content){
        new AlertDialog.Builder(this).setTitle(title).setMessage(content).setPositiveButton(t(R.string.close),null).show();
    }
    EditText input(LinearLayout parent,String hint,int lines,int limit){
        EditText e=new EditText(this);
        e.setTextSize(17);e.setTextColor(NAVY);e.setHintTextColor(GRAY);e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setMinLines(lines);e.setMaxLines(9);e.setPadding(dp(14),dp(13),dp(14),dp(13));
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        e.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        e.setGravity(Gravity.TOP|Gravity.START);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});e.setBackground(glass(Glass.FROST,19));
        e.setVerticalScrollBarEnabled(true);e.setSaveEnabled(false);
        e.setOnTouchListener((v,ev)->{
            if(v.canScrollVertically(-1)||v.canScrollVertically(1)){
                if(ev.getActionMasked()==MotionEvent.ACTION_DOWN)v.getParent().requestDisallowInterceptTouchEvent(true);
                if(ev.getActionMasked()==MotionEvent.ACTION_CANCEL||ev.getActionMasked()==MotionEvent.ACTION_UP)
                    v.getParent().requestDisallowInterceptTouchEvent(false);
            }return false;
        });
        parent.addView(e,box(12));return e;
    }
}
