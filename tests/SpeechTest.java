package dev.diktovka27;

import com.govorun.lite.transcriber.GigaAmRecognizer;
import java.io.*;
import java.nio.file.*;

public final class SpeechTest {
    public static void main(String[] args) throws Exception {
        byte[] model=Files.readAllBytes(Paths.get("deps/assets/silero_vad.onnx"));
        try(Speech empty=new Speech(model,1500)){
            for(int i=0;i<249;i++)check(!empty.accept(new byte[1024]));
            check(empty.accept(new byte[1024]) && !empty.heard() && empty.decode(null).isEmpty());
            System.out.println("OK • suppressed silence at "+empty.millis()+" ms");
        }
        try(Speech invalid=new Speech(model,0)){
            try{invalid.accept(new byte[8]);throw new AssertionError("accepted short PCM");}
            catch(IllegalStateException expected){check(invalid.millis()==0);}
        }
        if(args.length==0)return;
        byte[] source=Files.readAllBytes(Paths.get(args[0]));
        int previous=0;
        for(int pause:new int[]{1500,3000,0}){
            try(Speech run=new Speech(model,pause)){
                int at=0;
                for(;at<Speech.MAX_FRAMES;at++){
                    byte[] buf=new byte[Speech.BYTES];
                    int start=at*buf.length;
                    if(start+buf.length<=source.length)System.arraycopy(source,start,buf,0,buf.length);
                    if(run.accept(buf))break;
                }
                check(run.heard() && run.millis()>previous && at<Speech.MAX_FRAMES);
                if(pause==0)check(run.millis()==Speech.MAX_FRAMES*32);
                previous=run.millis();
                System.out.println("OK • pause "+pause+" ms • stopped at "+previous+" ms");
            }
        }
        try(GigaAmRecognizer g=GigaAmRecognizer.Companion.open(new File("deps/assets/models/gigaam-v4"),3);
            Speech speech=new Speech(model,1500);
            DataInputStream pcm=new DataInputStream(new FileInputStream(args[0]))) {
            boolean stop=false;
            byte[] buf=new byte[Speech.BYTES];
            while(pcm.available()>=buf.length){
                pcm.readFully(buf);
                if(speech.accept(buf)){stop=true; break;}
            }
            String text=speech.decode(g);
            check(stop && speech.heard() && !text.isEmpty());
            System.out.println("OK • endpoint "+speech.millis()+" ms • "+text);
        }
    }
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
}
