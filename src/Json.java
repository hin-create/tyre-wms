import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 极简 JSON 工具：负责把 Map/List 等对象序列化成 JSON 字符串，
 * 以及把前端发来的扁平 JSON 对象解析成 Map。
 *
 * 之所以自己写而不引第三方库，是因为本项目只用 JDK + H2 驱动就能运行，
 * 不需要 Maven，也不依赖 Jackson 之类的组件。
 */
public class Json {

    /* ---------------- 序列化 ---------------- */

    public static String write(Object o) {
        StringBuilder sb = new StringBuilder();
        write(o, sb);
        return sb.toString();
    }

    private static void write(Object o, StringBuilder sb) {
        if (o == null) {
            sb.append("null");
            return;
        }
        if (o instanceof String) {
            sb.append('"').append(escape((String) o)).append('"');
            return;
        }
        if (o instanceof Number || o instanceof Boolean) {
            sb.append(o.toString());
            return;
        }
        if (o instanceof Map) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) o).entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                sb.append('"').append(escape(String.valueOf(e.getKey()))).append("\":");
                write(e.getValue(), sb);
            }
            sb.append('}');
            return;
        }
        if (o instanceof Collection) {
            sb.append('[');
            boolean first = true;
            for (Object v : (Collection<?>) o) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                write(v, sb);
            }
            sb.append(']');
            return;
        }
        sb.append('"').append(escape(String.valueOf(o))).append('"');
    }

    public static String escape(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':  sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n");  break;
                case '\r': sb.append("\\r");  break;
                case '\t': sb.append("\\t");  break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }

    /* ---------------- 反序列化（仅支持扁平对象） ---------------- */

    /** 把 {"a":"x","b":1} 这样的扁平对象解析成 Map，值统一为 String。 */
    public static Map<String, String> parse(String s) {
        Map<String, String> m = new LinkedHashMap<>();
        if (s == null) {
            return m;
        }
        s = s.trim();
        if (!s.startsWith("{")) {
            return m;
        }
        int i = s.indexOf('{') + 1;
        int n = s.length();
        while (i < n) {
            while (i < n && (Character.isWhitespace(s.charAt(i)) || s.charAt(i) == ',')) {
                i++;
            }
            if (i >= n || s.charAt(i) == '}') {
                break;
            }
            if (s.charAt(i) != '"') {
                break;
            }
            int keyEnd = s.indexOf('"', i + 1);
            if (keyEnd < 0) {
                break;
            }
            String key = unescape(s.substring(i + 1, keyEnd));
            i = keyEnd + 1;
            while (i < n && (Character.isWhitespace(s.charAt(i)) || s.charAt(i) == ':')) {
                i++;
            }
            if (i >= n) {
                break;
            }
            String val;
            if (s.charAt(i) == '"') {
                int j = i + 1;
                StringBuilder sb = new StringBuilder();
                while (j < n) {
                    char c = s.charAt(j);
                    if (c == '\\' && j + 1 < n) {
                        char nx = s.charAt(j + 1);
                        switch (nx) {
                            case 'n': sb.append('\n'); break;
                            case 't': sb.append('\t'); break;
                            case 'r': sb.append('\r'); break;
                            case '"': sb.append('"');  break;
                            case '\\': sb.append('\\'); break;
                            default: sb.append(nx);
                        }
                        j += 2;
                    } else if (c == '"') {
                        j++;
                        break;
                    } else {
                        sb.append(c);
                        j++;
                    }
                }
                val = sb.toString();
                i = j;
            } else {
                int j = i;
                while (j < n && s.charAt(j) != ',' && s.charAt(j) != '}') {
                    j++;
                }
                val = s.substring(i, j).trim();
                i = j;
            }
            m.put(key, val);
        }
        return m;
    }

    private static String unescape(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char nx = s.charAt(++i);
                switch (nx) {
                    case 'n': sb.append('\n'); break;
                    case 't': sb.append('\t'); break;
                    case 'r': sb.append('\r'); break;
                    default: sb.append(nx);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /* ---------------- 构造响应的辅助方法 ---------------- */

    public static Map<String, Object> obj(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    public static List<Object> arr(Object... items) {
        List<Object> l = new ArrayList<>();
        for (Object o : items) {
            l.add(o);
        }
        return l;
    }
}
