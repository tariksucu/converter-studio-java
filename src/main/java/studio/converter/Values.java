package studio.converter;

import java.math.BigInteger;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Typed, forgiving reads of the API's JSON: a missing or wrong field gives {@code null}. */
final class Values {
  private Values() {}

  static String string(Map<String, Object> body, String key) {
    Object value = body.get(key);
    return value instanceof String ? (String) value : null;
  }

  static Long whole(Map<String, Object> body, String key) {
    Object value = body.get(key);
    if (value instanceof Long) {
      return (Long) value;
    }
    if (value instanceof Double) {
      double d = (Double) value;
      if (d == Math.rint(d) && Math.abs(d) <= Long.MAX_VALUE) {
        return (long) d;
      }
    }
    return null;
  }

  static Integer integer(Map<String, Object> body, String key) {
    Long value = whole(body, key);
    if (value == null || value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
      return null;
    }
    return value.intValue();
  }

  static Double decimal(Map<String, Object> body, String key) {
    Object value = body.get(key);
    if (value instanceof Long || value instanceof Double) {
      return ((Number) value).doubleValue();
    }
    return null;
  }

  static boolean isTrue(Map<String, Object> body, String key) {
    return Boolean.TRUE.equals(body.get(key));
  }

  static Instant time(Map<String, Object> body, String key) {
    String value = string(body, key);
    if (value == null) {
      return null;
    }
    try {
      return OffsetDateTime.parse(value).toInstant();
    } catch (DateTimeParseException e) {
      try {
        return Instant.parse(value);
      } catch (DateTimeParseException ignored) {
        return null;
      }
    }
  }

  static List<String> strings(Map<String, Object> body, String key) {
    List<String> out = new ArrayList<>();
    for (Object item : Json.asList(body.get(key))) {
      if (item instanceof String) {
        out.add((String) item);
      }
    }
    return Collections.unmodifiableList(out);
  }

  /** An error's {@code params}: only text and numbers (the API sends nothing else there). */
  static Map<String, Object> params(Object value) {
    Map<String, Object> out = new LinkedHashMap<>();
    for (Map.Entry<String, Object> entry : Json.asObject(value).entrySet()) {
      Object item = entry.getValue();
      if (item instanceof String
          || item instanceof Long
          || item instanceof Double
          || item instanceof BigInteger) {
        out.put(entry.getKey(), item);
      }
    }
    return Collections.unmodifiableMap(out);
  }
}
