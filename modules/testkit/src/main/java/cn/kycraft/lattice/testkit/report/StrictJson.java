package cn.kycraft.lattice.testkit.report;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Small strict JSON parser/emitter used to preserve duplicate keys and reject lenient input. */
final class StrictJson {
  private static final int MAX_DEPTH = 256;
  private static final int MAX_NUMBER_LENGTH = 1024;
  private final String input;
  private int cursor;
  private int depth;

  private StrictJson(String input) { this.input = input; }

  static Object parse(String input) {
    StrictJson parser = new StrictJson(input);
    Object value = parser.value();
    parser.whitespace();
    if (parser.cursor != input.length()) throw invalid("trailing content at character " + parser.cursor);
    return value;
  }

  static String write(Object value) {
    StringBuilder output = new StringBuilder();
    writeValue(value, output);
    return output.toString();
  }

  private Object value() {
    whitespace();
    if (cursor >= input.length()) throw invalid("unexpected end of JSON");
    char c = input.charAt(cursor);
    if (c == '{') return object();
    if (c == '[') return array();
    if (c == '"') return string();
    if (c == 't') { literal("true"); return Boolean.TRUE; }
    if (c == 'f') { literal("false"); return Boolean.FALSE; }
    if (c == 'n') { literal("null"); return null; }
    if (c == '-' || digit(c)) return number();
    throw invalid("unexpected character at " + cursor);
  }

  private Map<String, Object> object() {
    enter(); cursor++; whitespace();
    Map<String, Object> result = new LinkedHashMap<>();
    if (take('}')) { leave(); return result; }
    while (true) {
      whitespace();
      if (cursor >= input.length() || input.charAt(cursor) != '"') throw invalid("object key must be a string at " + cursor);
      String key = string(); whitespace(); expect(':');
      Object value = value();
      if (result.containsKey(key)) throw invalid("duplicate object key: " + key);
      result.put(key, value); whitespace();
      if (take('}')) { leave(); return result; }
      expect(',');
    }
  }

  private List<Object> array() {
    enter(); cursor++; whitespace();
    List<Object> result = new ArrayList<>();
    if (take(']')) { leave(); return result; }
    while (true) {
      result.add(value()); whitespace();
      if (take(']')) { leave(); return result; }
      expect(',');
    }
  }

  private String string() {
    expect('"');
    StringBuilder result = new StringBuilder();
    while (cursor < input.length()) {
      char c = input.charAt(cursor++);
      if (c == '"') { checkSurrogates(result); return result.toString(); }
      if (c < 0x20) throw invalid("unescaped control character in string");
      if (c != '\\') { result.append(c); continue; }
      if (cursor >= input.length()) throw invalid("incomplete string escape");
      char escape = input.charAt(cursor++);
      switch (escape) {
        case '"' -> result.append('"');
        case '\\' -> result.append('\\');
        case '/' -> result.append('/');
        case 'b' -> result.append('\b');
        case 'f' -> result.append('\f');
        case 'n' -> result.append('\n');
        case 'r' -> result.append('\r');
        case 't' -> result.append('\t');
        case 'u' -> result.append(unicodeEscape());
        default -> throw invalid("invalid string escape");
      }
    }
    throw invalid("unterminated string");
  }

  private char unicodeEscape() {
    if (cursor + 4 > input.length()) throw invalid("incomplete unicode escape");
    int value = 0;
    for (int i = 0; i < 4; i++) {
      char c = input.charAt(cursor++);
      int digit = c >= '0' && c <= '9' ? c - '0'
          : c >= 'a' && c <= 'f' ? c - 'a' + 10
          : c >= 'A' && c <= 'F' ? c - 'A' + 10 : -1;
      if (digit < 0) throw invalid("invalid unicode escape");
      value = (value << 4) | digit;
    }
    return (char) value;
  }

  private BigDecimal number() {
    int start = cursor;
    take('-');
    if (take('0')) {
      if (cursor < input.length() && digit(input.charAt(cursor))) throw invalid("leading zero in number");
    } else {
      if (cursor >= input.length() || input.charAt(cursor) < '1' || input.charAt(cursor) > '9') throw invalid("invalid number");
      while (cursor < input.length() && digit(input.charAt(cursor))) cursor++;
    }
    if (take('.')) {
      int fraction = cursor;
      while (cursor < input.length() && digit(input.charAt(cursor))) cursor++;
      if (cursor == fraction) throw invalid("fraction requires digits");
    }
    if (take('e') || take('E')) {
      if (!take('+')) take('-');
      int exponent = cursor;
      while (cursor < input.length() && digit(input.charAt(cursor))) cursor++;
      if (cursor == exponent) throw invalid("exponent requires digits");
    }
    String token = input.substring(start, cursor);
    if (token.length() > MAX_NUMBER_LENGTH) throw invalid("number token is too long");
    try {
      return new BigDecimal(token);
    } catch (NumberFormatException ex) { throw invalid("malformed number"); }
  }

  private void literal(String value) {
    if (!input.startsWith(value, cursor)) throw invalid("invalid literal at " + cursor);
    cursor += value.length();
  }

  private void whitespace() {
    while (cursor < input.length()) {
      char c = input.charAt(cursor);
      if (c == ' ' || c == '\t' || c == '\r' || c == '\n') cursor++;
      else break;
    }
  }

  private boolean take(char c) {
    if (cursor < input.length() && input.charAt(cursor) == c) { cursor++; return true; }
    return false;
  }

  private void expect(char c) { if (!take(c)) throw invalid("expected '" + c + "' at " + cursor); }
  private void enter() { if (++depth > MAX_DEPTH) throw invalid("JSON nesting exceeds " + MAX_DEPTH); }
  private void leave() { depth--; }
  private static boolean digit(char c) { return c >= '0' && c <= '9'; }
  private static IllegalArgumentException invalid(String message) { return new IllegalArgumentException(message); }

  private static void writeValue(Object value, StringBuilder out) {
    if (value == null) { out.append("null"); return; }
    if (value instanceof String s) { quote(s, out); return; }
    if (value instanceof Boolean b) { out.append(b); return; }
    if (value instanceof BigDecimal n) { out.append(n); return; }
    if (value instanceof BigInteger n) { out.append(n); return; }
    if (value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long) { out.append(value); return; }
    if (value instanceof Float n) { if (!Float.isFinite(n)) throw invalid("JSON number must be finite"); out.append(n); return; }
    if (value instanceof Double n) { finite(n); out.append(n); return; }
    if (value instanceof Map<?, ?> map) {
      out.append('{'); boolean first = true;
      for (Map.Entry<?, ?> e : map.entrySet()) {
        if (!(e.getKey() instanceof String key)) throw invalid("JSON object keys must be strings");
        if (!first) out.append(','); first = false; quote(key, out); out.append(':'); writeValue(e.getValue(), out);
      }
      out.append('}'); return;
    }
    if (value instanceof List<?> list) {
      out.append('[');
      for (int i = 0; i < list.size(); i++) { if (i != 0) out.append(','); writeValue(list.get(i), out); }
      out.append(']'); return;
    }
    throw invalid("unsupported JSON value type: " + value.getClass().getName());
  }

  private static void finite(double value) { if (!Double.isFinite(value)) throw invalid("JSON number must be finite"); }
  private static void quote(String value, StringBuilder out) {
    checkSurrogates(value); out.append('"');
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      switch (c) {
        case '"' -> out.append("\\\"");
        case '\\' -> out.append("\\\\");
        case '\b' -> out.append("\\b");
        case '\f' -> out.append("\\f");
        case '\n' -> out.append("\\n");
        case '\r' -> out.append("\\r");
        case '\t' -> out.append("\\t");
        default -> { if (c < 0x20) out.append(String.format("\\u%04x", (int) c)); else out.append(c); }
      }
    }
    out.append('"');
  }

  private static void checkSurrogates(CharSequence value) {
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      if (Character.isHighSurrogate(c)) {
        if (i + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(++i))) throw invalid("unpaired high surrogate");
      } else if (Character.isLowSurrogate(c)) throw invalid("unpaired low surrogate");
    }
  }
}
