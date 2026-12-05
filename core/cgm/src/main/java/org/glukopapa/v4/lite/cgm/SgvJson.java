package org.glukopapa.v4.lite.cgm;
import java.math.BigDecimal;
import java.util.*;

/** Bounded strict JSON reader for the local SGV protocol. No floating-point coercion. */
final class SgvJson {
    private final String s;private int pos,nodes;
    private SgvJson(String s){this.s=Objects.requireNonNull(s);}
    static List<Map<String,?>> rows(String s){
        if(s.length()>262144)throw new IllegalArgumentException("JSON limit");
        var p=new SgvJson(s);Object v=p.value(0);p.ws();
        if(p.pos!=s.length()||!(v instanceof List<?> a)||a.size()>1000)throw p.bad();
        var out=new ArrayList<Map<String,?>>();
        for(Object x:a){
            if(!(x instanceof Map<?,?> m))throw p.bad();
            var row=new LinkedHashMap<String,Object>();
            for(var e:m.entrySet())row.put((String)e.getKey(),e.getValue());
            out.add(Collections.unmodifiableMap(row));
        }
        return List.copyOf(out);
    }
    private IllegalArgumentException bad(){return new IllegalArgumentException("Invalid or oversized SGV JSON");}
    private void ws(){while(pos<s.length()&&" \r\n\t".indexOf(s.charAt(pos))>=0)pos++;}
    private boolean take(char c){ws();if(pos<s.length()&&s.charAt(pos)==c){pos++;return true;}return false;}
    private void need(char c){if(!take(c))throw bad();}
    private Object value(int depth){
        ws();if(depth>12||++nodes>40000||pos>=s.length())throw bad();
        char c=s.charAt(pos);
        if(c=='"')return string();
        if(c=='{'){
            pos++;var m=new LinkedHashMap<String,Object>();if(take('}'))return m;
            do{ws();String k=string();if(m.containsKey(k)||m.size()>=128)throw bad();need(':');m.put(k,value(depth+1));}while(take(','));
            need('}');return m;
        }
        if(c=='['){
            pos++;var a=new ArrayList<Object>();if(take(']'))return a;
            do{if(a.size()>=1000)throw bad();a.add(value(depth+1));}while(take(','));
            need(']');return a;
        }
        if(s.startsWith("null",pos)){pos+=4;return null;}
        if(s.startsWith("true",pos)){pos+=4;return true;}
        if(s.startsWith("false",pos)){pos+=5;return false;}
        int start=pos;
        if(c=='-')pos++;
        if(pos>=s.length())throw bad();
        if(s.charAt(pos)=='0')pos++;
        else{if(s.charAt(pos)<'1'||s.charAt(pos)>'9')throw bad();digits();}
        if(pos<s.length()&&s.charAt(pos)=='.'){pos++;digits();}
        if(pos<s.length()&&(s.charAt(pos)=='e'||s.charAt(pos)=='E')){
            pos++;if(pos<s.length()&&(s.charAt(pos)=='+'||s.charAt(pos)=='-'))pos++;digits();
        }
        if(pos-start>96)throw bad();
        try{
            BigDecimal n=new BigDecimal(s.substring(start,pos));
            if(n.precision()>64||n.scale()<-64||n.scale()>64)throw bad();
            return n;
        }catch(NumberFormatException e){throw bad();}
    }
    private void digits(){int start=pos;while(pos<s.length()&&s.charAt(pos)>='0'&&s.charAt(pos)<='9')pos++;if(start==pos)throw bad();}
    private String string(){
        if(pos>=s.length()||s.charAt(pos++)!='"')throw bad();
        var b=new StringBuilder();
        while(pos<s.length()){
            char c=s.charAt(pos++);
            if(c=='"'){
                String result=b.toString();
                for(int i=0;i<result.length();i++){
                    char x=result.charAt(i);
                    if(Character.isHighSurrogate(x)){if(++i>=result.length()||!Character.isLowSurrogate(result.charAt(i)))throw bad();}
                    else if(Character.isLowSurrogate(x))throw bad();
                }
                return result;
            }
            if(c<32)throw bad();
            if(c=='\\'){
                if(pos>=s.length())throw bad();
                char x=s.charAt(pos++);
                c=switch(x){
                    case '"','\\','/'->x;case 'b'->'\b';case 'f'->'\f';case 'n'->'\n';case 'r'->'\r';case 't'->'\t';
                    case 'u'->{if(pos+4>s.length())throw bad();int n=0;for(int j=0;j<4;j++){int d=Character.digit(s.charAt(pos++),16);if(d<0)throw bad();n=n*16+d;}yield (char)n;}
                    default->throw bad();
                };
            }
            b.append(c);if(b.length()>4096)throw bad();
        }
        throw bad();
    }
}
