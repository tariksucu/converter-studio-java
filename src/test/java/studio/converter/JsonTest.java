package studio.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JsonTest {
  @Test
  void readsEveryKindOfValue() {
    Object value =
        Json.parse(
            " {\"s\":\"text\",\"n\":42,\"neg\":-7,\"f\":1.5,\"e\":2E3,\"t\":true,\"no\":false,"
                + "\"z\":null,\"a\":[1,\"two\",[],{}],\"o\":{\"k\":\"v\"}}\n");
    Map<String, Object> map = Json.asObject(value);
    assertEquals("text", map.get("s"));
    assertEquals(42L, map.get("n"));
    assertEquals(-7L, map.get("neg"));
    assertEquals(1.5, map.get("f"));
    assertEquals(2000.0, map.get("e"));
    assertEquals(Boolean.TRUE, map.get("t"));
    assertEquals(Boolean.FALSE, map.get("no"));
    assertTrue(map.containsKey("z"));
    assertNull(map.get("z"));
    assertEquals(Arrays.asList(1L, "two", Collections.emptyList(), Collections.emptyMap()),
        map.get("a"));
    assertEquals(Collections.singletonMap("k", "v"), map.get("o"));
    assertEquals(Arrays.asList("s", "n", "neg", "f", "e", "t", "no", "z", "a", "o"),
        Arrays.asList(map.keySet().toArray()));
  }

  @Test
  void stringEscapes() {
    assertEquals("a\"b\\c/d\b\f\n\r\t", Json.parse("\"a\\\"b\\\\c\\/d\\b\\f\\n\\r\\t\""));
    assertEquals("é€", Json.parse("\"\\u00e9\\u20AC\""));
    assertEquals("😀", Json.parse("\"\\ud83d\\ude00\""));
    assertEquals("😀 ünïcode", Json.parse("\"😀 ünïcode\""));
  }

  @Test
  void numbers() {
    assertEquals(0L, Json.parse("0"));
    assertEquals(-0.0, Json.parse("-0.0"));
    assertEquals(Long.MAX_VALUE, Json.parse("9223372036854775807"));
    assertEquals(Long.MIN_VALUE, Json.parse("-9223372036854775808"));
    assertEquals(new BigInteger("9223372036854775808"), Json.parse("9223372036854775808"));
    assertEquals(0.0, Json.parse("1e-400"));
    assertEquals(1.25e-5, Json.parse("1.25e-5"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        " ",
        "{",
        "}",
        "[1,]",
        "{\"a\":1,}",
        "{\"a\" 1}",
        "{a:1}",
        "[1 2]",
        "01",
        "1.",
        ".5",
        "-",
        "1e",
        "+1",
        "1e400",
        "tru",
        "nul",
        "NaN",
        "\"unterminated",
        "\"bad \\x escape\"",
        "\"short \\u12\"",
        "\"bad \\u12zz\"",
        "\"tab\there\"",
        "{} {}",
        "[1] x",
        "'single'"
      })
  void refusesWhatIsNotJson(String text) {
    assertThrows(Json.ParseException.class, () -> Json.parse(text));
  }

  @Test
  void deepNestingIsRefused() {
    String deep = "[".repeat(Json.MAX_DEPTH + 1) + "]".repeat(Json.MAX_DEPTH + 1);
    assertThrows(Json.ParseException.class, () -> Json.parse(deep));
    String fine = "[".repeat(Json.MAX_DEPTH - 1) + "]".repeat(Json.MAX_DEPTH - 1);
    assertInstanceOf(List.class, Json.parse(fine));
  }

  @Test
  void parsedValuesCannotBeChanged() {
    Map<String, Object> map = Json.asObject(Json.parse("{\"a\":[1]}"));
    assertThrows(UnsupportedOperationException.class, () -> map.put("b", 2));
    assertThrows(UnsupportedOperationException.class, () -> Json.asList(map.get("a")).add(3));
  }

  @Test
  void parseObjectIsForgiving() {
    assertEquals(Collections.emptyMap(), Json.parseObject("<html>"));
    assertEquals(Collections.emptyMap(), Json.parseObject("[1]"));
    assertEquals(Collections.emptyMap(), Json.asObject("text"));
    assertEquals(Collections.emptyList(), Json.asList(null));
  }

  @Test
  void writes() {
    Map<String, Object> map = new LinkedHashMap<>();
    map.put("to", "jpg");
    map.put("n", 3);
    map.put("l", 5_000_000_000L);
    map.put("d", 2.5);
    map.put("whole", 720.0);
    map.put("big", new BigDecimal("1.10"));
    map.put("b", true);
    map.put("z", null);
    map.put("list", Arrays.asList("a", 1));
    map.put("quote", "say \"hi\"\\\n\t\u0001\u2028");
    assertEquals(
        "{\"to\":\"jpg\",\"n\":3,\"l\":5000000000,\"d\":2.5,\"whole\":720,\"big\":1.10,"
            + "\"b\":true,\"z\":null,\"list\":[\"a\",1],"
            + "\"quote\":\"say \\\"hi\\\"\\\\\\n\\t\\u0001\\u2028\"}",
        Json.write(map));
    assertEquals(map.get("quote"), Json.asObject(Json.parse(Json.write(map))).get("quote"));
  }

  @Test
  void writeRefusesWhatJsonCannotHold() {
    assertThrows(IllegalArgumentException.class, () -> Json.write(Double.NaN));
    assertThrows(IllegalArgumentException.class, () -> Json.write(Double.POSITIVE_INFINITY));
    assertThrows(IllegalArgumentException.class, () -> Json.write(new Object()));
    assertThrows(
        IllegalArgumentException.class, () -> Json.write(Collections.singletonMap(1, "a")));
  }

  @Test
  void roundTrip() {
    String text =
        "{\"id\":\"abc\",\"nested\":{\"list\":[1,2.5,\"x\",true,null,{\"k\":[]}]},\"e\":\"\\u0000\"}";
    assertEquals(text, Json.write(Json.parse(text)));
  }
}
