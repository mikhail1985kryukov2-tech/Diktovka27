package dev.diktovka27;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Conservative local check. It flags suspicious edits; it cannot prove semantic equivalence. */
final class FactGuard {
    private static final Pattern FACT=Pattern.compile(
        "(?iu)(?<![\\p{L}\\p{N}])(?:[\\p{L}]{1,12}[-‑–]?[0-9]+(?:[-‑–./][\\p{L}\\p{N}]+)*|"+
        "[+−-]?[0-9]+(?:[.,:/-][0-9]+)*(?:[ \\u00a0]*(?:[км]?[ав]|[кмг]?ом|[км]?вт|[км]?гц|мм²|мм2|см²|м²|м2|мм|см|км|м|кг|г|°[сc]|%|[kmg]?(?:v|a|w|ohm|hz)|s|ms|mm|cm|km|kg))?(?![\\p{L}\\p{N}]))");
    private static final Pattern DATE=Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])[0-9]{1,2}\\s+(?:январ[ья]|феврал[ья]|марта?|апрел[ья]|ма[йя]|июн[ья]|июл[ья]|августа?|сентябр[ья]|октябр[ья]|ноябр[ья]|декабр[ья]|january|february|march|april|may|june|july|august|september|october|november|december)(?![\\p{L}])");
    private static final Pattern NEG=Pattern.compile("(?iu)(?<![\\p{L}])(?:не|нет|ни|никогда|нельзя|без|not|no|never|without|cannot|can't|don't|doesn't|didn't|isn't|wasn't|won't)(?![\\p{L}])");
    static boolean changed(String original,String edited){
        if(original==null||edited==null||edited.trim().isEmpty())return true;
        return !facts(original).equals(facts(edited)) || !dates(original).equals(dates(edited)) || countNeg(original)!=countNeg(edited);
    }
    static List<String> facts(String text){
        List<String> found=new ArrayList<>();
        Matcher m=FACT.matcher(Normalizer.normalize(text,Normalizer.Form.NFKC));
        while(m.find()){
            String value=m.group().toLowerCase(Locale.ROOT).replace('−','-').replace('‑','-').replace('–','-');
            found.add(value.replaceAll("[\\s\\u00a0]+","").replace(',','.'));
        }
        return found;
    }
    private static List<String> dates(String text){
        List<String> result=new ArrayList<>();
        Matcher m=DATE.matcher(text);
        while(m.find())result.add(m.group().toLowerCase(Locale.ROOT).replaceAll("\\s+",""));
        return result;
    }
    static int countNeg(String text){int n=0;Matcher m=NEG.matcher(text);while(m.find())n++;return n;}
}
