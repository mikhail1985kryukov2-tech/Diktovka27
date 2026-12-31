package dev.diktovka27;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.view.inspector.WindowInspector;
import android.widget.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.json.JSONObject;

/** Installed separately, only on the emulator against the preview APK. No network or user account. */
public final class ReplyDevice extends Instrumentation {
    private int checks;
    private SmartReply page;
    private final AtomicInteger calls=new AtomicInteger();
    private volatile String request;
    private static final String MOCK="{\"business\":\"On site?\",\"friendly\":\"Hi there!\",\"brief\":\"When?\",\"humor\":\"Ready?\",\"personal\":\"Call first.\"}";
    private boolean overlay,listener;
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        overlay=b!=null && "overlay".equals(b.getString("mode"));
        listener=b!=null && "listener".equals(b.getString("mode"));
        start();
    }
    @Override public void onStart(){
        Bundle out=new Bundle();
        try{
            if(overlay)verifyOverlay();else if(listener)verifyListener();else {verify();verifyMax();}
            out.putString("result",(overlay?"OVERLAY_OK ":listener?"MAX_LISTENER_OK ":"REPLIES_OK ")+checks+" checks");
            finish(Activity.RESULT_OK,out);
        }catch(Throwable failure){
            out.putString("failure",android.util.Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED,out);
        }
    }
    private void ok(boolean v){if(!v)throw new AssertionError("case "+(checks+1));checks++;}
    private void main(Runnable run){
        AtomicReference<Throwable> failed=new AtomicReference<>();
        runOnMainSync(()->{try{run.run();}catch(Throwable e){failed.set(e);}});
        if(failed.get()!=null)throw new AssertionError(failed.get());
    }
    private View find(View v,String name){
        if(v.getVisibility()!=View.VISIBLE)return null;
        if(name.contentEquals(String.valueOf(v.getContentDescription())) ||
            (v instanceof TextView && name.contentEquals(((TextView)v).getText())))return v;
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++){
                View found=find(group.getChildAt(i),name);if(found!=null)return found;
            }
        }
        return null;
    }
    private View lookup(String name){
        for(View root:WindowInspector.getGlobalWindowViews()){
            View v=find(root,name);
            if(v!=null)return v;
        }
        return null;
    }
    private void expect(String name){
        long end=SystemClock.elapsedRealtime()+15000;
        while(SystemClock.elapsedRealtime()<end){
            AtomicBoolean visible=new AtomicBoolean();
            main(()->visible.set(lookup(name)!=null));
            if(visible.get()){checks++;return;}
            SystemClock.sleep(120);
        }
        throw new AssertionError("Missing "+name+" after "+checks);
    }
    private void click(String name){
        expect(name);
        main(()->{View v=lookup(name);ok(v!=null && v.isEnabled() && v.performClick());});
        waitForIdleSync();
    }
    private void chooseRadio(int stringId){
        String name=text(stringId);
        expect(name);
        main(()->{
            View option=lookup(name);
            ok(option instanceof RadioButton && option.isEnabled() && option.isClickable());
            // A radio can change selection without a separate OnClickListener.
            option.performClick();
            RadioGroup group=(RadioGroup)option.getParent();
            ok(((RadioButton)option).isChecked() && group.getCheckedRadioButtonId()==option.getId());
        });
        waitForIdleSync();
    }
    private String text(int id){return Ui.t(id);}
    private Intent intent(String action){
        return new Intent(action).setClassName(getTargetContext().getPackageName(),SmartReply.class.getName())
            .setType("text/plain").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
    }
    private void launch(Intent i){
        page=(SmartReply)startActivitySync(i);
        waitForIdleSync();
        expect(text(R.string.smart_reply));
    }
    private void await(String stage,java.util.function.BooleanSupplier ready){
        long end=SystemClock.elapsedRealtime()+20000;
        while(SystemClock.elapsedRealtime()<end){
            if(ready.getAsBoolean()){
                Bundle status=new Bundle();
                status.putString("step",stage);
                sendStatus(1,status);
                checks++;
                return;
            }
            SystemClock.sleep(150);
        }
        throw new AssertionError("Timed out: "+stage+" at check "+checks);
    }
    private boolean chatHas(UiAutomation ui,String draft){
        android.view.accessibility.AccessibilityNodeInfo root=ui.getRootInActiveWindow();
        if(root==null || !"dev.diktovka27.preview.tests".contentEquals(String.valueOf(root.getPackageName())))return false;
        // The fixture changes its heading on any editor action, including SEND.
        return !root.findAccessibilityNodeInfosByText("Test chat").isEmpty() &&
            root.findAccessibilityNodeInfosByText(draft).stream().anyMatch(n->n.isEditable() && draft.equals(String.valueOf(n.getText())));
    }
    private int[] overlayPosition(String label){
        AtomicReference<int[]> center=new AtomicReference<>();
        main(()->{
            for(View root:WindowInspector.getGlobalWindowViews()){
                if(!(root.getLayoutParams() instanceof WindowManager.LayoutParams))continue;
                WindowManager.LayoutParams lp=(WindowManager.LayoutParams)root.getLayoutParams();
                if(lp.type!=WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY || lp.alpha<=0)continue;
                View button=find(root,label);
                if(button==null || !button.isShown() || button.getWidth()<2)continue;
                int[] pos=new int[2];button.getLocationOnScreen(pos);
                pos[0]+=button.getWidth()/2;pos[1]+=button.getHeight()/2;
                center.set(pos);
            }
        });
        return center.get();
    }
    private void tapOverlay(UiAutomation ui,String label)throws Exception{
        await("Visible overlay "+label,()->overlayPosition(label)!=null);
        ui.waitForIdle(300,3000);
        int[] center=overlayPosition(label);
        ok(center!=null);
        long now=SystemClock.uptimeMillis();
        for(int action:new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}){
            MotionEvent event=MotionEvent.obtain(now,SystemClock.uptimeMillis(),action,center[0],center[1],0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            try{ok(ui.injectInputEvent(event,true));}finally{event.recycle();}
        }
    }
    private void verifyOverlay()throws Exception{
        UiAutomation ui=getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        android.util.Log.i("ReplyQA","Awaiting preview service");
        await("Preview service attached",()->Dictation.connected);
        await("Editable test chat has focus",()->chatHas(ui,"Test draft"));
        ActivityMonitor opening=addMonitor(SmartReply.class.getName(),null,false);
        tapOverlay(ui,text(R.string.smart_reply));
        page=(SmartReply)waitForMonitorWithTimeout(opening,12000);
        ok(page!=null);
        await("Smart reply opened over the test chat",()->{
            AtomicBoolean focused=new AtomicBoolean();
            main(()->focused.set(page.hasWindowFocus()));return focused.get();
        });
        main(()->{
            page.generator=(ctx,dataJson,ins,cancel)->{request=dataJson;return MOCK;};
            page.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("fixture","What time?"));
        });
        click(text(R.string.reply_paste));expect("What time?");
        click(text(R.string.reply_generate));expect("On site?");
        ok("What time?".equals(new JSONObject(request).getString("messages")));
        click(text(R.string.reply_insert));
        String insert=text(R.string.reply_insert)+". "+text(R.string.hold_cancel);
        await("Draft waiting for confirmation",()->chatHas(ui,"Test draft") && overlayPosition(insert)!=null);
        tapOverlay(ui,insert);
        await("One insertion, no send",()->chatHas(ui,"Test draft On site?") && overlayPosition(text(R.string.smart_reply))!=null);
        ok(overlayPosition(insert)==null);
    }
    private void verifyListener()throws Exception{
        Context ctx=getTargetContext();
        ok("dev.diktovka27.preview".equals(ctx.getPackageName()));
        ok(MaxListener.allowed(ctx) && !new MaxRules(ctx).enabled());
        Intent open=new Intent(ctx,MaxSecretary.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
        MaxSecretary panel=(MaxSecretary)startActivitySync(open);
        waitForIdleSync();
        MaxDevice fixture=new MaxDevice(ctx);
        try{
            click(text(R.string.mx_start));expect(text(R.string.mx_consent));
            ok(!fixture.rules.enabled());
            main(()->{
                for(View root:WindowInspector.getGlobalWindowViews()){
                    View yes=root.findViewById(android.R.id.button1);
                    if(yes!=null && yes.isShown()){ok(yes.performClick());return;}
                }
                throw new AssertionError("Missing opt-in button");
            });
            waitForIdleSync();expect(text(R.string.mx_on));
            main(()->ok(MaxListener.instance()!=null && MaxListener.instance().enabled()));
            fixture.postLocal();
            await("System delivered local notification",()->{
                AtomicBoolean ready=new AtomicBoolean();
                main(()->ready.set(fixture.findLocal(MaxListener.instance())));
                return ready.get();
            });
            main(()->ok(MaxListener.instance().inbox.items().isEmpty()));
            fixture.replyLocal();
            click(text(R.string.mx_stop));expect(text(R.string.mx_off));
            ok(!fixture.rules.enabled());
            checks+=fixture.checks;
        }finally{
            main(()->{MaxListener.toggle(ctx,false);panel.finish();});
            fixture.removeLocal();fixture.close();
        }
    }
    private void verifyMax()throws Exception{
        Context ctx=getTargetContext();
        MaxDevice fixture=new MaxDevice(ctx);
        try{
            fixture.verify();
            Intent open=new Intent(ctx,MaxSecretary.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
            MaxSecretary panel=(MaxSecretary)startActivitySync(open);
            waitForIdleSync();
            expect(text(R.string.mx_title));expect(text(R.string.mx_off));
            main(()->panel.drawLists(fixture.inbox));
            expect("Привет");
            main(()->{
                View action=lookup(text(R.string.mx_configure));ok(action!=null);
                ok(((View)action.getParent()).performClick());
            });
            chooseRadio(R.string.mx_confirm);
            chooseRadio(R.string.friendly);
            click(text(R.string.mx_save));
            waitForIdleSync();
            main(()->{fixture.refreshTicket();panel.drawLists(fixture.inbox);});
            click(text(R.string.mx_once));
            main(()->panel.drawLists(fixture.inbox));
            expect("Черновик ИИ");
            ok(fixture.attempts==0 && fixture.result.get()==null);
            click(text(R.string.mx_edit));
            expect(text(R.string.mx_send));
            main(()->{
                EditText edit=null;
                for(View root:WindowInspector.getGlobalWindowViews()){
                    View match=find(root,"Черновик ИИ");
                    if(match instanceof EditText)edit=(EditText)match;
                }
                ok(edit!=null);edit.setText("Исправлено вручную");
            });
            click(text(R.string.mx_send));fixture.verifyResult();
            int total=fixture.checks;
            fixture.close();
            MaxDevice cancelled=new MaxDevice(ctx);
            try{
                main(()->{
                    cancelled.startAutomatic();
                    panel.body.removeAllViews();panel.drawLists(cancelled.inbox);
                });
                expect(text(R.string.mx_hold));click(text(R.string.mx_undo));
                main(cancelled::verifyCancel);total+=cancelled.checks;
            }finally{cancelled.close();}
            MaxDevice automatic=new MaxDevice(ctx);
            try{
                automatic.startAutomatic();automatic.verifyAutomatic();total+=automatic.checks;
            }finally{automatic.close();}
            Bundle status=new Bundle();status.putString("step","MAX_DEVICE_OK "+total+" checks");
            sendStatus(1,status);
            main(panel::finish);waitForIdleSync();
        }finally{fixture.close();}
    }
    private void verify()throws Exception{
        Intent shared=intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT,"one");
        ok("one".equals(SmartReply.incoming(shared)));
        ArrayList<CharSequence> many=new ArrayList<>(Arrays.asList("a","b","三"));
        Intent multi=intent(Intent.ACTION_SEND_MULTIPLE).putCharSequenceArrayListExtra(Intent.EXTRA_TEXT,many);
        ok("a\nb\n三".equals(SmartReply.incoming(multi)));
        ClipData data=ClipData.newPlainText("test","first");
        data.addItem(new ClipData.Item("last"));
        Intent clips=intent(Intent.ACTION_SEND);clips.setClipData(data);
        ok("first\nlast".equals(SmartReply.incoming(clips)));
        Intent link=intent(Intent.ACTION_SEND);
        link.setClipData(ClipData.newRawUri("test",android.net.Uri.parse("content://example/no")));
        ok("".equals(SmartReply.incoming(link)));
        ok("".equals(SmartReply.incoming(intent(Intent.ACTION_VIEW).putExtra(Intent.EXTRA_TEXT,"ignore"))));
        launch(intent(Intent.ACTION_PROCESS_TEXT).putExtra(Intent.EXTRA_PROCESS_TEXT,"Lunch tomorrow?")
            .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY,true));
        expect("Lunch tomorrow?");
        ok(calls.get()==0);
        // No account is installed on this isolated AOSP image. The real client must fail locally.
        click(text(R.string.reply_generate));expect(text(R.string.connect_account));
        main(()->page.generator=(ctx,dataJson,ins,cancel)->{
            request=dataJson;
            int n=calls.incrementAndGet();
            if(n==1)return "incomplete";
            if(n==3)return MOCK.replace("On site?","Where?");
            if(n==4){while(!cancel.get())SystemClock.sleep(25);return MOCK;}
            return MOCK;
        });
        click(text(R.string.reply_generate));expect(text(R.string.reply_bad_response));
        click(text(R.string.reply_generate));expect("On site?");
        ok(calls.get()==2 && "Lunch tomorrow?".equals(new JSONObject(request).getString("messages")));
        for(String s:new String[]{"Hi there!","When?","Ready?","Call first."})expect(s);
        click(text(R.string.reply_edit)+" · "+text(R.string.business));
        expect(text(R.string.done));
        main(()->{
            View target=null;
            for(View v:WindowInspector.getGlobalWindowViews()){
                View e=find(v,"On site?");if(e instanceof EditText)target=e;
            }
            ok(target!=null);((EditText)target).setText("New draft");
        });
        click(text(R.string.done));expect("New draft");
        click(text(R.string.reply_more));expect("Where?");
        ok("New draft".equals(new JSONObject(request).getJSONArray("previous").getString(0)));
        click(text(R.string.reply_more));click(text(R.string.cancel));expect("Where?");
        ok(calls.get()==4);
        click(text(R.string.reply_copy)+" · "+text(R.string.brief));expect(text(R.string.reply_copied));
        click(text(R.string.back));expect("Lunch tomorrow?");
        click(text(R.string.reply_clear));click(text(R.string.reply_generate));expect(text(R.string.reply_required));
        ok(calls.get()==4);
        main(()->page.finish());waitForIdleSync();
        launch(multi);expect("a\nb\n三");
        main(()->page.finish());waitForIdleSync();
        launch(shared);expect("one");
        main(()->page.finish());
    }
}
