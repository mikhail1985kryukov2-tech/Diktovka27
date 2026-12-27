package dev.diktovka27;

public final class FactGuardTest {
    private static int n;
    private static void test(boolean expected,String original,String edit) {
        if(FactGuard.changed(original,edit)!=expected)throw new AssertionError("case "+(n+1)+" "+FactGuard.facts(original)+" / "+FactGuard.facts(edit));
        n++;
    }
    public static void main(String[] args) {
        String s="У щита ЩР-2 автомат C63 не заменяли. Следующая проверка — 12 января. Сопротивление 0,28 Ом.";
        test(false,s,"ЩР-2: автомат C63 не заменяли. Проверка 12 января. Сопротивление: 0.28 Ом.");
        test(true,s,s.replace("C63","C40"));
        test(true,s,s.replace("0,28","0,82"));
        test(true,s,s.replace("не заменяли","заменяли"));
        test(true,s,s.replace("12 января","13 января"));
        test(true,s,s.replace("12 января","12 февраля"));
        test(true,s,s.replace("Ом","кОм"));
        test(false,"Документы подготовил, завтра отправлю","Документы готовы. Отправлю завтра.");
        test(true,"Подключить 230 В","Подключить 400 В");
        test(true,"5 А","5 В");
        test(true,"Не включать","Включить");
        test(true,"Нет питания","Питание есть");
        test(true,"СИП 4×16","СИП 4×25");
        test(false,"СИП 4×16","СИП 4 × 16");
        test(true,"","100");
        test(true,"Текст"," ");
        test(true,"-21,6 °C","21,6 °C");
        test(true,"check 12V","check 12A");
        System.out.println("FactGuard: "+n+" cases");
    }
}
