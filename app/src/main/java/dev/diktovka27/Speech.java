package dev.diktovka27;

import ai.onnxruntime.*;
import com.govorun.lite.transcriber.*;
import java.util.*;
import java.io.*;
import java.nio.*;

/** Streaming endpoint detector for one user-initiated phrase. No PCM on disk. */
final class Speech implements AutoCloseable {
    static final int RATE=16000, N=512, BYTES=N*2, MAX_FRAMES=30*RATE/N;
    private final OrtEnvironment env=OrtEnvironment.getEnvironment();
    private final OrtSession detector;
    private final float[] samples=new float[N*MAX_FRAMES];
    private final float[] state=new float[256], block=new float[N+64];
    private final int stopAt;
    private int frames, voiced, first=-1, last=-1;
    private boolean signal;
    Speech(byte[] vad,int pause) throws OrtException {
        stopAt=pause>0?(pause+31)/32:Integer.MAX_VALUE;
        try(OrtSession.SessionOptions opts=new OrtSession.SessionOptions()) {
            opts.setIntraOpNumThreads(1);
            opts.setInterOpNumThreads(1);
            opts.addConfigEntry("session.intra_op.allow_spinning","0");
            detector=env.createSession(vad,opts);
        }
    }

    boolean accept(byte[] pcm) throws OrtException {
        if(pcm.length!=BYTES || frames>=MAX_FRAMES) throw new IllegalStateException();
        if(PcmRecordingLevelKt.pcmRecordingLevel(pcm)>0.01f) signal=true;
        int pos=frames*N;
        for(int i=0;i<N;i++) {
            int v=(pcm[i*2+1]<<8) | (pcm[i*2]&255);
            samples[pos+i]=block[64+i]=v/32768f;
        }
        try(OnnxTensor in=OnnxTensor.createTensor(env,FloatBuffer.wrap(block),new long[]{1,N+64});
            OnnxTensor mem=OnnxTensor.createTensor(env,FloatBuffer.wrap(state),new long[]{2,1,128});
            OnnxTensor rate=OnnxTensor.createTensor(env,LongBuffer.wrap(new long[]{RATE}),new long[0])) {
            Map<String,OnnxTensor> args=new HashMap<>();
            args.put("input",in); args.put("state",mem); args.put("sr",rate);
            try(OrtSession.Result r=detector.run(args)) {
                ((OnnxTensor)r.get("stateN").get()).getFloatBuffer().get(state);
                float p=((OnnxTensor)r.get("output").get()).getFloatBuffer().get(0);
                if(p>(voiced>=3?0.34f:0.50f)) {
                    if(first<0) first=frames;
                    last=frames;
                    voiced++;
                }
            }
        }
        System.arraycopy(block,N,block,0,64);
        frames++;
        return frames>=MAX_FRAMES || (voiced>=3 ? frames-last>stopAt : frames>=250);
    }
    boolean heard() {return voiced>=3;}
    int millis() {return frames*32;}
    String decode(GigaAmRecognizer recognizer) throws Exception {
        if(!signal || !heard()) return "";
        int start=first*32<6000?0:Math.max(0,first-15);
        int end=Math.min(frames,last+12);
        float[] phrase=Arrays.copyOfRange(samples,N*start,N*end);
        try { return recognizer.decode(phrase,false).getText().trim(); }
        finally {Arrays.fill(phrase,0);}
    }
    public void close() throws OrtException {
        Arrays.fill(samples,0); Arrays.fill(state,0); Arrays.fill(block,0);
        detector.close();
    }
}
