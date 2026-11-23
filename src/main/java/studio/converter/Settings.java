package studio.converter;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Checks shared by {@link ConversionRequest} and {@link ConvertOptions}. */
final class Settings {
  private Settings() {}

  /** A format id as the API takes it: lower case, without a leading dot. */
  static String format(String to) {
    if (to == null || to.trim().isEmpty()) {
      throw new IllegalArgumentException("The target format is needed (for example \"jpg\")");
    }
    String id = to.trim().toLowerCase(Locale.ROOT);
    return id.startsWith(".") ? id.substring(1) : id;
  }

  static String idempotencyKey(String key) {
    if (key == null || key.isEmpty() || key.length() > 255) {
      throw new IllegalArgumentException("An Idempotency-Key is 1 to 255 visible ASCII characters");
    }
    for (int i = 0; i < key.length(); i++) {
      char c = key.charAt(i);
      if (c < 0x21 || c > 0x7e) {
        throw new IllegalArgumentException(
            "An Idempotency-Key is 1 to 255 visible ASCII characters");
      }
    }
    return key;
  }

  static int maxCredits(int credits) {
    if (credits < 0) {
      throw new IllegalArgumentException("maxCredits must be 0 or more");
    }
    return credits;
  }

  /** One conversion setting: text, a boolean or a number, as the API's JSON takes them. */
  static Object optionValue(String name, Object value) {
    if (name == null || name.isEmpty()) {
      throw new IllegalArgumentException("A setting needs a name");
    }
    if (value instanceof String || value instanceof Boolean || value instanceof Number) {
      if (value instanceof Double || value instanceof Float) {
        double d = ((Number) value).doubleValue();
        if (Double.isNaN(d) || Double.isInfinite(d)) {
          throw new IllegalArgumentException(name + " must be a finite number");
        }
      }
      return value;
    }
    throw new IllegalArgumentException(
        name + " takes text, a boolean or a number, not " + describe(value));
  }

  static Map<String, Object> options(Map<String, ?> options) {
    Map<String, Object> copy = new LinkedHashMap<>();
    for (Map.Entry<String, ?> entry : options.entrySet()) {
      copy.put(entry.getKey(), optionValue(entry.getKey(), entry.getValue()));
    }
    return copy;
  }

  static Map<String, Object> frozen(Map<String, Object> options) {
    return Collections.unmodifiableMap(new LinkedHashMap<>(options));
  }

  private static String describe(Object value) {
    return value == null ? "null" : "a " + value.getClass().getSimpleName();
  }
}
