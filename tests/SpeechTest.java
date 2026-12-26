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
        if(args.length==0)return;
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
