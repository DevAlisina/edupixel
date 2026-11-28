import java.util.*;

public final class MiniJson {
    private final String s;
    private int pos = 0;

    private MiniJson(String s) { this.s = s; }

    public static Map<String, Object> parseObject(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("بدنه JSON خالی است");
        }
        MiniJson p = new MiniJson(json);
        p.skipWs();
        Object val = p.readValue();
        p.skipWs();
        if (p.pos < p.s.length()) {
            throw new IllegalArgumentException("کاراکتر اضافی در JSON");
        }
        if (!(val instanceof Map)) {
            throw new IllegalArgumentException("ورودی باید یک آبجکت JSON باشد");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) val;
        return map;
    }

    private Object readValue() {
        skipWs();
        if (pos >= s.length()) throw new IllegalArgumentException("پایان غیرمنتظره JSON");
        char c = s.charAt(pos);
        if (c == '{') return readObject();
        if (c == '[') return readArray();
        if (c == '"') return readString();
        if (c == 't' && s.startsWith("true", pos)) { pos += 4; return Boolean.TRUE; }
        if (c == 'f' && s.startsWith("false", pos)) { pos += 5; return Boolean.FALSE; }
        if (c == 'n' && s.startsWith("null", pos)) { pos += 4; return null; }
        if (c == '-' || (c >= '0' && c <= '9')) return readNumber();
        throw new IllegalArgumentException("کاراکتر نامعتبر در JSON: " + c);
    }

    private Map<String, Object> readObject() {
        pos++; // '{'
        Map<String, Object> map = new LinkedHashMap<>();
        skipWs();
        if (peek('}')) { pos++; return map; }
        while (true) {
            skipWs();
            if (!peek('"')) throw new IllegalArgumentException("کلید آبجکت باید رشته باشد");
            String key = readString();
            skipWs();
            expect(':');
            Object val = readValue();
            map.put(key, val);
            skipWs();
            if (peek('}')) { pos++; break; }
            expect(',');
        }
        return map;
    }

    private List<Object> readArray() {
        pos++; // '['
        List<Object> list = new ArrayList<>();
        skipWs();
        if (peek(']')) { pos++; return list; }
        while (true) {
            list.add(readValue());
            skipWs();
            if (peek(']')) { pos++; break; }
            expect(',');
        }
        return list;
    }

    private String readString() {
        pos++; // '"'
        StringBuilder sb = new StringBuilder();
        while (pos < s.length()) {
            char c = s.charAt(pos++);
            if (c == '"') return sb.toString();
            if (c == '\\') {
                if (pos >= s.length()) throw new IllegalArgumentException("Escape ناقص");
                char esc = s.charAt(pos++);
                switch (esc) {
                    case '"': sb.append('"'); break;
                    case '\\': sb.append('\\'); break;
                    case '/': sb.append('/'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'u':
                        if (pos + 4 > s.length()) throw new IllegalArgumentException("یونیکد ناقص");
                        sb.append((char) Integer.parseInt(s.substring(pos, pos + 4), 16));
                        pos += 4;
                        break;
                    default: throw new IllegalArgumentException("Escape نامعتبر: \\" + esc);
                }
            } else {
                sb.append(c);
            }
        }
        throw new IllegalArgumentException("رشته بسته نشده است");
    }

    private Number readNumber() {
        int start = pos;
        if (s.charAt(pos) == '-') pos++;
        boolean isFloat = false;
        while (pos < s.length()) {
            char c = s.charAt(pos);
            if (c >= '0' && c <= '9') {
                pos++;
            } else if (c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') {
                if (c == '-' && pos == start) break;
                if (c == '+' || c == '-') {
                    char prev = s.charAt(pos - 1);
                    if (prev != 'e' && prev != 'E') break;
                }
                isFloat = true;
                pos++;
            } else {
                break;
            }
        }
        String numStr = s.substring(start, pos);
        try {
            return isFloat ? Double.parseDouble(numStr) : Long.parseLong(numStr);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("عدد نامعتبر: " + numStr);
        }
    }

    private void skipWs() {
        while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) pos++;
    }

    private boolean peek(char c) {
        return pos < s.length() && s.charAt(pos) == c;
    }

    private void expect(char c) {
        if (pos >= s.length() || s.charAt(pos) != c) {
            throw new IllegalArgumentException("انتظار '" + c + "' می‌رفت");
        }
        pos++;
    }

    // تبدیل آبجکت جاوا به رشته JSON
    public static String stringify(Object obj) {
        StringBuilder sb = new StringBuilder();
        writeJson(sb, obj);
        return sb.toString();
    }

    private static void writeJson(StringBuilder sb, Object obj) {
        if (obj == null) {
            sb.append("null");
        } else if (obj instanceof Boolean || obj instanceof Number) {
            sb.append(obj);
        } else if (obj instanceof Map<?, ?> map) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                writeString(sb, String.valueOf(e.getKey()));
                sb.append(':');
                writeJson(sb, e.getValue());
            }
            sb.append('}');
        } else if (obj instanceof Collection<?> col) {
            sb.append('[');
            boolean first = true;
            for (Object item : col) {
                if (!first) sb.append(',');
                first = false;
                writeJson(sb, item);
            }
            sb.append(']');
        } else {
            writeString(sb, String.valueOf(obj));
        }
    }

    private static void writeString(StringBuilder sb, String str) {
        sb.append('"');
        for (int i = 0; i < str.length(); i++) {
            char c = str.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        sb.append('"');
    }
}
