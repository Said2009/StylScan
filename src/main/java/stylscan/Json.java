package stylscan;

import java.util.*;

final class Json {
    static Object parse(String s) {
        return new Reader(s).value();
    }
    @SuppressWarnings("unchecked")
    static Map<String,Object> object(Object x) {
        return x instanceof Map ? (Map<String,Object>) x : Collections.emptyMap();
    }
    @SuppressWarnings("unchecked")
    static List<Object> array(Object x) {
        return x instanceof List ? (List<Object>) x : Collections.emptyList();
    }
    static String str(Object x) { return x == null ? "" : String.valueOf(x); }
    static String write(Object x) {
        if (x == null) return "null";
        if (x instanceof Boolean || x instanceof Number) return x.toString();
        if (x instanceof Map<?,?> m) {
            StringJoiner j = new StringJoiner(",", "{", "}");
            m.forEach((k,v) -> j.add(write(k.toString()) + ":" + write(v)));
            return j.toString();
        }
        if (x instanceof Iterable<?> a) {
            StringJoiner j = new StringJoiner(",", "[", "]");
            a.forEach(v -> j.add(write(v)));
            return j.toString();
        }
        StringBuilder b = new StringBuilder("\"");
        for (char c : x.toString().toCharArray()) {
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> { if (c < 32) b.append(String.format("\\u%04x", (int)c)); else b.append(c); }
            }
        }
        return b.append('"').toString();
    }
    private static final class Reader {
        final String s;
        int i;
        Reader(String s) { this.s=s; }
        void ws() { while (i<s.length() && Character.isWhitespace(s.charAt(i))) i++; }
        char take() { if (i>=s.length()) throw new IllegalArgumentException("Invalid JSON"); return s.charAt(i++); }
        Object value() {
            ws();
            char c=take();
            if (c=='"') return string();
            if (c=='{') {
                Map<String,Object> m=new LinkedHashMap<>();
                ws(); if (i<s.length() && s.charAt(i)=='}') {i++; return m;}
                while (true) {
                    ws(); if (take()!='"') throw new IllegalArgumentException();
                    String k=string(); ws(); if(take()!=':') throw new IllegalArgumentException();
                    m.put(k,value()); ws(); char end=take();
                    if(end=='}') return m; if(end!=',') throw new IllegalArgumentException();
                }
            }
            if (c=='[') {
                List<Object> a=new ArrayList<>(); ws();
                if(i<s.length() && s.charAt(i)==']') {i++; return a;}
                while(true) {a.add(value()); ws(); char end=take(); if(end==']') return a; if(end!=',') throw new IllegalArgumentException();}
            }
            int start=--i;
            while(i<s.length() && ",]} \r\n\t".indexOf(s.charAt(i))<0) i++;
            String t=s.substring(start,i);
            if(t.equals("null")) return null;
            if(t.equals("true")) return true;
            if(t.equals("false")) return false;
            return Double.valueOf(t);
        }
        String string() {
            StringBuilder b=new StringBuilder();
            while(true) {
                char c=take(); if(c=='"') return b.toString();
                if(c!='\\') {b.append(c); continue;}
                char e=take();
                switch(e) {
                    case '"','\\','/' -> b.append(e);
                    case 'n' -> b.append('\n');
                    case 'r' -> b.append('\r');
                    case 't' -> b.append('\t');
                    case 'b' -> b.append('\b');
                    case 'f' -> b.append('\f');
                    case 'u' -> { if(i+4>s.length()) throw new IllegalArgumentException(); b.append((char)Integer.parseInt(s.substring(i,i+4),16)); i+=4; }
                    default -> throw new IllegalArgumentException();
                }
            }
        }
    }
}
