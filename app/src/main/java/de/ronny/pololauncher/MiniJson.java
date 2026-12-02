package de.ronny.pololauncher;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal JSON reader without Android classes (testable on a plain JVM).
 * Values: Map (object), List (array), String, Double, Boolean, null. Used for the road-closure GeoJSON.
 */
final class MiniJson {
    private final String s;
    private int i;

    private MiniJson(String text) { this.s = text; }

    static Object parse(String text) {
        MiniJson p = new MiniJson(text);
        p.skip();
        Object value = p.value(0);
        p.skip();
        if (p.i != p.s.length()) throw new IllegalArgumentException("Text nach dem JSON-Wert bei " + p.i);
        return value;
    }

    private Object value(int depth) {
        if (depth > 64) throw new IllegalArgumentException("JSON zu tief verschachtelt");
        if (i >= s.length()) throw new IllegalArgumentException("JSON endet unerwartet");
        char c = s.charAt(i);
        if (c == '{') return object(depth);
        if (c == '[') return array(depth);
        if (c == '"') return string();
        if (c == 't') { expect("true"); return Boolean.TRUE; }
        if (c == 'f') { expect("false"); return Boolean.FALSE; }
        if (c == 'n') { expect("null"); return null; }
        return number();
    }

    private Map<String, Object> object(int depth) {
        Map<String, Object> map = new LinkedHashMap<>();
        i++;
        skip();
        if (peek() == '}') { i++; return map; }
        while (true) {
            skip();
            if (peek() != '"') throw new IllegalArgumentException("Schlüssel erwartet bei " + i);
            String key = string();
            skip();
            if (peek() != ':') throw new IllegalArgumentException("':' erwartet bei " + i);
            i++;
            skip();
            map.put(key, value(depth + 1));
            skip();
            char c = peek();
            i++;
            if (c == '}') return map;
            if (c != ',') throw new IllegalArgumentException("',' oder '}' erwartet bei " + (i - 1));
        }
    }

    private List<Object> array(int depth) {
        List<Object> list = new ArrayList<>();
        i++;
        skip();
        if (peek() == ']') { i++; return list; }
        while (true) {
            skip();
            list.add(value(depth + 1));
            skip();
            char c = peek();
            i++;
            if (c == ']') return list;
            if (c != ',') throw new IllegalArgumentException("',' oder ']' erwartet bei " + (i - 1));
        }
    }

    private String string() {
        i++;
        StringBuilder out = null;
        int start = i;
        while (true) {
            if (i >= s.length()) throw new IllegalArgumentException("Text nicht abgeschlossen");
            char c = s.charAt(i);
            if (c == '"') {
                String result = out == null ? s.substring(start, i) : out.append(s, start, i).toString();
                i++;
                return result;
            }
            if (c == '\\') {
                if (out == null) out = new StringBuilder();
                out.append(s, start, i);
                i++;
                if (i >= s.length()) throw new IllegalArgumentException("Escape unvollständig");
                char e = s.charAt(i);
                switch (e) {
                    case '"': case '\\': case '/': out.append(e); break;
                    case 'b': out.append('\b'); break;
                    case 'f': out.append('\f'); break;
                    case 'n': out.append('\n'); break;
                    case 'r': out.append('\r'); break;
                    case 't': out.append('\t'); break;
                    case 'u':
                        if (i + 4 >= s.length()) throw new IllegalArgumentException("\\u unvollständig");
                        out.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                        i += 4;
                        break;
                    default: throw new IllegalArgumentException("Unbekannter Escape \\" + e);
                }
                i++;
                start = i;
            } else {
                i++;
            }
        }
    }

    private Double number() {
        int start = i;
        while (i < s.length()) {
            char c = s.charAt(i);
            if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') i++;
            else break;
        }
        if (start == i) throw new IllegalArgumentException("Wert erwartet bei " + i);
        return Double.valueOf(s.substring(start, i));
    }

    private void expect(String word) {
        if (!s.startsWith(word, i)) throw new IllegalArgumentException("'" + word + "' erwartet bei " + i);
        i += word.length();
    }

    private char peek() {
        if (i >= s.length()) throw new IllegalArgumentException("JSON endet unerwartet");
        return s.charAt(i);
    }

    private void skip() {
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t' || c == '﻿') i++;
            else break;
        }
    }
}
