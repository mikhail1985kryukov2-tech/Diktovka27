package dev.diktovka27;

public final class ServiceStatusTest {
    private static final String OWN="dev.diktovka27.preview/dev.diktovka27.Dictation";
    private static final String OTHER="dev.diktovka27/dev.diktovka27.Dictation";
    private static int n;
    private static void expect(String raw, boolean connected, ServiceStatus.State expected) {
        if(ServiceStatus.state(raw,OWN,OWN,connected)!=expected) throw new AssertionError("Service status case "+n);
        n++;
    }
    public static void main(String[] args) {
        expect("",false,ServiceStatus.State.DISABLED);
        expect(OTHER,false,ServiceStatus.State.DISABLED);
        expect(OWN+"x",false,ServiceStatus.State.DISABLED);
        expect(OTHER+":"+OWN,false,ServiceStatus.State.WAITING);
        expect(OWN,true,ServiceStatus.State.READY);
        expect("",true,ServiceStatus.State.DISABLED);
        expect(null,false,ServiceStatus.State.UNKNOWN);
        expect(null,true,ServiceStatus.State.READY);
        if(ServiceStatus.state("dev.example/.Dictation","dev.example/dev.example.Dictation","dev.example/.Dictation",false)!=ServiceStatus.State.WAITING)throw new AssertionError("Short component");
        n++;
        System.out.println(n+" service-state checks passed");
    }
}
