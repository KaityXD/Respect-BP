package kat.respect.b2.auth;

/**
 * Minimal flat-JSON reader used by the standalone auth terminal (which runs
 * without Gson on its classpath). Only needs string/number values from flat
 * objects — exactly the shapes this auth protocol produces.
 */
final class JsonMini {

    static String strVal(String json, String key) {
        int idx = json.indexOf("\"" + key + "\"");
        if (idx < 0) return null;
        int colon = json.indexOf(':', idx + key.length() + 2);
        if (colon < 0) return null;
        int start = colon + 1;
        while (start < json.length() && Character.isWhitespace(json.charAt(start))) start++;
        if (start >= json.length()) return null;
        char c = json.charAt(start);
        if (c == '"') {
            StringBuilder sb = new StringBuilder();
            for (int i = start + 1; i < json.length(); i++) {
                char ch = json.charAt(i);
                if (ch == '\\' && i + 1 < json.length()) {
                    char n = json.charAt(++i);
                    switch (n) {
                        case 'n' -> sb.append('\n');
                        case 't' -> sb.append('\t');
                        case 'r' -> sb.append('\r');
                        case '"' -> sb.append('"');
                        case '\\' -> sb.append('\\');
                        case 'u' -> {
                            if (i + 4 < json.length()) {
                                sb.append((char) Integer.parseInt(json.substring(i + 1, i + 5), 16));
                                i += 4;
                            }
                        }
                        default -> sb.append(n);
                    }
                } else if (ch == '"') {
                    return sb.toString();
                } else {
                    sb.append(ch);
                }
            }
            return sb.toString();
        }
        // bare value (number/bool/null)
        int end = start;
        while (end < json.length() && ",}] \t\n".indexOf(json.charAt(end)) < 0) end++;
        return json.substring(start, end);
    }

    static long longVal(String json, String key) {
        String v = strVal(json, key);
        if (v == null) return 0;
        try {
            return Long.parseLong(v.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private JsonMini() {
    }
}
