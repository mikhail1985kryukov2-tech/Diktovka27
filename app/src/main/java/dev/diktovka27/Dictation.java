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

/** Non-focusable voice and reply controls. No window tree, no clipboard, no keystroke/event subscriptions. */
public final class Dictation extends AccessibilityService implements Engine.Listener {
    static volatile boolean connected;
    private WindowManager wm;
    private WindowManager.LayoutParams params;
    private FrameLayout strip;
    private TextView button,reply;
    private static java.lang.ref.WeakReference<Dictation> service=new java.lang.ref.WeakReference<>(null);
    private final Replies.Pending pending=new Replies.Pending();
    private final Runnable expireReply=()->{pending.clear();schedule();};
    private String editor;
    private boolean showingDraft;
    private String replyLabel;
    private long replyRevision;
    static boolean stage(String text,String owner){
        Dictation d=service.get();
        if(d==null || !connected || !d.attached || !d.unlocked())return false;
        d.pending.offer(text,owner,SystemClock.elapsedRealtime());
        d.strip.removeCallbacks(d.expireReply);
        d.strip.postDelayed(d.expireReply,Replies.Pending.TTL);
        d.schedule();
        return true;
    }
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
        public void onReceive(Context c,Intent i){pending.clear();changed();place();}
    };
    @Override public InputMethod onCreateInputMethod(){
        return new InputMethod(this){
            @Override public void onStartInput(EditorInfo e,boolean restart){
                super.onStartInput(e,restart);
                editor=e==null?null:e.packageName;
                eligible=Target.usable(e) && !SmartReply.OWN_FIELD.equals(e.privateImeOptions);
                selected=e!=null && e.initialSelStart!=e.initialSelEnd;
                changed();schedule();
            }
            @Override public void onFinishInput(){
                super.onFinishInput();eligible=false;editor=null;changed();schedule();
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
    @Override public void onInterrupt(){pending.clear();reset();}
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
            strip=new FrameLayout(this);
            strip.addView(button,new FrameLayout.LayoutParams(-1,-1));
            reply=new TextView(this);
            reply.setGravity(Gravity.CENTER);reply.setIncludeFontPadding(false);reply.setSingleLine(true);
            reply.setTextColor(Color.WHITE);reply.setTextSize(15);reply.setTypeface(Typeface.DEFAULT_BOLD);
            reply.setBackground(new Glass(Glass.NIGHT,getResources().getDisplayMetrics().density,28));
            reply.setOnTouchListener((v,e)->{
                if(e.getActionMasked()==MotionEvent.ACTION_DOWN)replyRevision=revision;
                return false;
            });
            reply.setOnClickListener(v->replyClick());
            reply.setOnLongClickListener(v->{
                if(showingDraft){pending.clear();schedule();toast(t(R.string.reply_discarded));}
                else replyClick();
                return true;
            });
            strip.addView(reply,new FrameLayout.LayoutParams(dp(52),-1));
            strip.setOnApplyWindowInsetsListener((v,insets)->{schedule();return insets;});
            wm.addView(strip,params);attached=true;service=new java.lang.ref.WeakReference<>(this);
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
    private void size(View v,int w,int gravity){
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)v.getLayoutParams();
        if(lp.width!=w || lp.gravity!=gravity){
            lp.width=w;lp.gravity=gravity;v.setLayoutParams(lp);
        }
    }
    private int layoutStrip(int available,int micWidth){
        boolean ready=pending.available(editor,SystemClock.elapsedRealtime());
        boolean show=current==null && available>=dp(114) && (ready||prefs().getBoolean("replyButton",true));
        reply.setVisibility(show?View.VISIBLE:View.GONE);
        int width=dp(52);
        if(show){
            showingDraft=ready;
            String name=t(ready?R.string.reply_insert:R.string.smart_reply);
            if(!name.equals(replyLabel)){
                replyLabel=name;
                reply.setContentDescription(ready?name+". "+t(R.string.hold_cancel):name);
                reply.setText(ready?name:"");
                reply.setCompoundDrawablesWithIntrinsicBounds(ready?0:R.drawable.smart_reply,0,0,0);
                reply.setPadding(ready?0:dp(12),0,ready?0:dp(12),0);
            }
            if(ready)width=Math.min(available-micWidth-dp(8),Math.max(dp(80),(int)reply.getPaint().measureText(name)+dp(26)));
            size(reply,width,left?Gravity.RIGHT:Gravity.LEFT);
        }
        size(button,micWidth,left?Gravity.LEFT:Gravity.RIGHT);
        return micWidth+(show?width+dp(8):0);
    }
    private void replyClick(){
        boolean inserting=showingDraft;
        place();
        InputMethod im=getInputMethod();
        if(!visible || !eligible || current!=null || !unlocked() || im==null ||
            !Target.usable(im.getCurrentInputEditorInfo()) || !editor.equals(im.getCurrentInputEditorInfo().packageName))return;
        if(!inserting){
            if(showingDraft)return;
            try{
                startActivity(new Intent(this,SmartReply.class).setAction(SmartReply.OPEN)
                    .putExtra(SmartReply.ORIGIN,editor).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        |Intent.FLAG_ACTIVITY_MULTIPLE_TASK|Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS));
            }catch(RuntimeException ex){toast(t(R.string.reply_open_app));}
            return;
        }
        if(!showingDraft || replyRevision!=revision || selected){
            toast(t(selected?R.string.deselect:R.string.select_again));return;
        }
        InputMethod.AccessibilityInputConnection connection=im.getCurrentInputConnection();
        if(connection==null){toast(t(R.string.select_again));return;}
        String value=pending.take(editor,SystemClock.elapsedRealtime());
        if(value==null){schedule();return;}
        try{commit(im,connection,value);}
        catch(RuntimeException ex){toast(t(R.string.insert_failed));}
        finally{schedule();}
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
            if(show)width=layoutStrip(area.width()-bars.left-bars.right-dp(18),width);
            int height=show?dp(52):1;
            int x=show?(left?bars.left+dp(9):area.width()-width-bars.right-dp(9)):0;
            int y=show?h+Math.min(dp(74),area.height()-bars.top-h-height-dp(4)):0;
            if(params.x==x && params.y==y && params.height==height && params.width==width)return;
            params.x=x;params.y=y;params.height=height;params.width=width;
            params.alpha=show?1f:0f;params.flags=show?FLAGS:FLAGS|FLAG_NOT_TOUCHABLE;
            wm.updateViewLayout(strip,params);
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
                commit(im,target,text);
            }
        }catch(RuntimeException ex){toast(t(R.string.insert_failed));}
        finally{reset();}
    }
    private void commit(InputMethod im,InputMethod.AccessibilityInputConnection connection,String text){
        // Address only the original connection. Never issue an editor action such as SEND.
        String toCommit=text;
        if(!Target.literal(im.getCurrentInputEditorInfo())){
            try{
                SurroundingText near=connection.getSurroundingText(1,1,0);
                if(near!=null){
                    int n=near.getSelectionStart();
                    if(n!=near.getSelectionEnd()){toast(t(R.string.deselect));return;}
                    CharSequence chars=near.getText();
                    if(n>=0 && n<=chars.length())toCommit=Target.spacing(text,n==0?null:chars.charAt(n-1),
                        n==chars.length()?null:chars.charAt(n));
                }
            }catch(RuntimeException ignored){}
        }
        if(unlocked())connection.commitText(toCommit,1,null);
    }
    private void releaseOverlay(){
        pending.clear();
        if(service.get()==this)service.clear();
        if(strip!=null)strip.removeCallbacks(expireReply);
        connected=false;visible=false;
        attached=false;reset();
        if(button!=null){button.removeCallbacks(redraw);}
        if(receiverRegistered){
            receiverRegistered=false;
            try{unregisterReceiver(screen);}catch(RuntimeException ignored){}
        }
        if(wm!=null && strip!=null){
            try{wm.removeViewImmediate(strip);}catch(RuntimeException ignored){}
        }
        strip=null;reply=null;replyLabel=null;button=null;params=null;wm=null;
    }
    @Override public void onDestroy(){
        releaseOverlay();Home.serviceChanged();
        super.onDestroy();
    }
}
