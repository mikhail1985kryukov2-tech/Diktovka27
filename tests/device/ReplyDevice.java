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
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    @Override public void onStart(){
        Bundle out=new Bundle();
        try{
            verify();
            out.putString("result","REPLIES_OK "+checks+" checks");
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
