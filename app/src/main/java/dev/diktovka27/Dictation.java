package dev.diktovka27;

import static dev.diktovka27.Ui.t;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.InputMethod;
import android.app.KeyguardManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.SurroundingText;
import android.widget.*;
import static android.view.WindowManager.LayoutParams.*;

/** Non-focusable microphone. No window tree, no clipboard, no keystroke/event subscriptions. */
public final class Dictation extends AccessibilityService implements Engine.Listener {
    static volatile boolean connected;
    private WindowManager wm;
    private WindowManager.LayoutParams params;
    private TextView button;
    private boolean attached,receiverRegistered,eligible,visible,left,selected;
    private long revision,captured;
    private InputMethod.AccessibilityInputConnection target;
    private Engine.Take current;
    private String fallback;
    private String stage="";
    private boolean recording;
    private final Runnable redraw=this::place;
    private final Runnable expire=()->{if(fallback!=null)reset();};
    private final Runnable timeout=()->{if(current!=null){reset();toast(t(R.string.timeout));}};
    private static final int FLAGS=FLAG_NOT_FOCUSABLE|FLAG_NOT_TOUCH_MODAL|FLAG_ALT_FOCUSABLE_IM|FLAG_LAYOUT_IN_SCREEN;
    private int dp(int d){return Math.round(d*getResources().getDisplayMetrics().density);}
    private SharedPreferences prefs(){return getSharedPreferences("prefs",MODE_PRIVATE);}
    private void toast(String message){Toast.makeText(getApplicationContext(),message,Toast.LENGTH_LONG).show();}
    private boolean unlocked(){
        return getSystemService(PowerManager.class).isInteractive() && !getSystemService(KeyguardManager.class).isKeyguardLocked();
    }
    private final BroadcastReceiver screen=new BroadcastReceiver(){
        public void onReceive(Context c,Intent i){changed();place();}
    };
    @Override public InputMethod onCreateInputMethod(){
        return new InputMethod(this){
            @Override public void onStartInput(EditorInfo e,boolean restart){
                super.onStartInput(e,restart);
                eligible=Target.usable(e);selected=e!=null && e.initialSelStart!=e.initialSelEnd;
                changed();schedule();
            }
            @Override public void onFinishInput(){
                super.onFinishInput();eligible=false;changed();schedule();
            }
            @Override public void onUpdateSelection(int os,int oe,int ns,int ne,int start,int end){
                super.onUpdateSelection(os,oe,ns,ne,start,end);
                selected=ns!=ne;
                if(os!=ns || oe!=ne)changed();
            }
        };
    }
    private void changed(){
        revision++;
        if(current!=null){reset();toast(t(R.string.editor_changed));}
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent ignored){}
    @Override public void onInterrupt(){reset();}
    @Override protected void onServiceConnected(){
        super.onServiceConnected();
        if(attached && connected)return;
        releaseOverlay();
        try{
            wm=getSystemService(WindowManager.class);
            left=prefs().getBoolean("left",false);
            params=new WindowManager.LayoutParams(1,1,TYPE_ACCESSIBILITY_OVERLAY,FLAGS|FLAG_NOT_TOUCHABLE,PixelFormat.TRANSLUCENT);
            params.setTitle(t(R.string.app_name));
            params.setFitInsetsTypes(0);
            params.gravity=Gravity.LEFT|Gravity.BOTTOM;
            params.softInputMode=SOFT_INPUT_ADJUST_NOTHING;params.alpha=0f;
            button=new TextView(this);
            button.setGravity(Gravity.CENTER);button.setIncludeFontPadding(false);button.setSingleLine(true);
            button.setTextColor(Color.WHITE);button.setTextSize(14);button.setTypeface(Typeface.DEFAULT_BOLD);
            button.setOnClickListener(v->press());
            button.setOnLongClickListener(v->{
                if(current!=null){reset();toast(t(R.string.dictation_cancelled));}
                else{left=!left;prefs().edit().putBoolean("left",left).apply();place();}
                return true;
            });
            button.setOnApplyWindowInsetsListener((v,insets)->{schedule();return insets;});
            wm.addView(button,params);attached=true;
            IntentFilter f=new IntentFilter(Intent.ACTION_SCREEN_OFF);f.addAction(Intent.ACTION_USER_PRESENT);
            registerReceiver(screen,f,RECEIVER_NOT_EXPORTED);receiverRegistered=true;
            connected=true;paint("");schedule();Home.serviceChanged();
        }catch(RuntimeException ex){
            releaseOverlay();Home.serviceChanged();toast(t(R.string.overlay_failed));
        }
    }
    private void schedule(){if(attached){button.removeCallbacks(redraw);button.post(redraw);}}
    private void paint(String msg) {
        stage=msg;
        if(!attached)return;
        boolean idle=current==null;
        int color=idle?Glass.JADE:fallback!=null?Glass.AMBER:recording?Glass.RECORD:Glass.NIGHT;
        button.setBackground(new Glass(color,getResources().getDisplayMetrics().density,28));
        button.setShadowLayer(dp(2),0,dp(1),0x65051935);
        button.setText(msg);
        button.setCompoundDrawablesWithIntrinsicBounds(idle?R.drawable.microphone:0,0,0,0);
        button.setPadding(idle?dp(12):dp(4),0,idle?dp(12):dp(4),0);
        button.setContentDescription(idle?t(R.string.start_dictation):msg+". "+t(R.string.hold_cancel));
        schedule();
    }
    private void place(){
        if(!attached)return;
        try {
            WindowMetrics metrics=wm.getCurrentWindowMetrics();Rect area=metrics.getBounds();
            WindowInsets insets=metrics.getWindowInsets();
            int h=insets.getInsets(WindowInsets.Type.ime()).bottom;
            Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            boolean show=eligible && h>bars.bottom+dp(32) && area.height()-h-bars.top>dp(56) && unlocked();
            if(visible && !show)changed();
            visible=show;
            int width=show?(current==null?dp(52):Math.min(area.width()-dp(20),Math.max(dp(94),(int)button.getPaint().measureText(stage)+dp(32)))):1;
            int height=show?dp(52):1;
            int x=show?(left?bars.left+dp(9):area.width()-width-bars.right-dp(9)):0;
            int y=show?h+Math.min(dp(74),area.height()-bars.top-h-height-dp(4)):0;
            if(params.x==x && params.y==y && params.height==height && params.width==width)return;
            params.x=x;params.y=y;params.height=height;params.width=width;
            params.alpha=show?1f:0f;params.flags=show?FLAGS:FLAGS|FLAG_NOT_TOUCHABLE;
            wm.updateViewLayout(button,params);
        }catch(RuntimeException ex){visible=false;if(current!=null)reset();}
    }
    private void press(){
        place();
        if(!visible || !eligible || !unlocked())return;
        if(current!=null){
            if(fallback!=null){write(fallback);return;}
            if(recording){
                recording=false;current.stop.set(true);paint(t(R.string.finishing));
            }else{reset();toast(t(R.string.dictation_cancelled));}
            return;
        }
        if(selected){toast(t(R.string.deselect));return;}
        if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            toast(t(R.string.mic_permission));return;
        }
        InputMethod im=getInputMethod();
        if(im==null || !Target.usable(im.getCurrentInputEditorInfo()) || (target=im.getCurrentInputConnection())==null){
            toast(t(R.string.select_again));return;
        }
        current=new Engine.Take(this);captured=revision;recording=true;
        paint(t(R.string.starting));button.postDelayed(timeout,100000);
        Engine.start(getApplicationContext(),current,this);
    }
    private void reset(){
        if(current!=null)current.cancel.set(true);
        recording=false;current=null;fallback=null;target=null;
        if(button!=null){button.removeCallbacks(expire);button.removeCallbacks(timeout);paint("");}
    }
    @Override public void progress(Engine.Take t,boolean active,String msg){
        if(t!=current || (active&&t.stop.get()))return;
        recording=active;paint(msg);
    }
    @Override public void result(Engine.Take t,String raw,String corrected,String error){
        if(t!=current)return;
        if(error!=null){
            toast(error);
            if(!raw.isEmpty()){
                fallback=raw;paint(t(R.string.insert_original));button.postDelayed(expire,15000);
            }else reset();
        }else write(corrected);
    }
    private void write(String text){
        place();
        InputMethod im=getInputMethod();
        try{
            if(current!=null && target!=null && !text.isEmpty() && eligible && im!=null &&
                    Target.matches(captured,revision,unlocked(),visible,selected) &&
                    Target.usable(im.getCurrentInputEditorInfo()) && im.getCurrentInputConnection()!=null){
                // Address only the original connection. Never issue an editor action such as SEND.
                String toCommit=text;
                if(!Target.literal(im.getCurrentInputEditorInfo())){
                    try{
                        SurroundingText near=target.getSurroundingText(1,1,0);
                        if(near!=null){
                            int n=near.getSelectionStart();
                            if(n!=near.getSelectionEnd())return;
                            CharSequence chars=near.getText();
                            if(n>=0 && n<=chars.length())toCommit=Target.spacing(text,n==0?null:chars.charAt(n-1),
                                n==chars.length()?null:chars.charAt(n));
                        }
                    }catch(RuntimeException ignored){}
                }
                if(unlocked())target.commitText(toCommit,1,null);
            }
        }catch(RuntimeException ex){toast(t(R.string.insert_failed));}
        finally{reset();}
    }
    private void releaseOverlay(){
        connected=false;visible=false;
        attached=false;reset();
        if(button!=null){button.removeCallbacks(redraw);}
        if(receiverRegistered){
            receiverRegistered=false;
            try{unregisterReceiver(screen);}catch(RuntimeException ignored){}
        }
        if(wm!=null && button!=null){
            try{wm.removeViewImmediate(button);}catch(RuntimeException ignored){}
        }
        button=null;params=null;wm=null;
    }
    @Override public void onDestroy(){
        releaseOverlay();Home.serviceChanged();
        super.onDestroy();
    }
}
