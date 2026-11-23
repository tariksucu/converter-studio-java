package studio.converter;

import java.util.Collections;
import java.util.Map;

/**
 * The conversion failed, expired or was canceled. Failures are not charged.
 *
 * <p>{@link #code()} and {@link #getMessage()} are the API's ({@code conversionFailed}, {@code
 * noText}, {@code wrongPassword}, {@code remoteNotFound}...); an expired result gives {@code
 * fileExpired} and a canceled conversion {@code canceled}.
 */
public final class ConversionFailedException extends ConversionException {
  private static final long serialVersionUID = 1L;

  /** The API's error code. */
  private final String code;

  private final transient Map<String, Object> params;

  ConversionFailedException(Conversion conversion) {
    this(conversion, describe(conversion));
  }

  private ConversionFailedException(Conversion conversion, String[] described) {
    super(described[1], conversion);
    this.code = described[0];
    ErrorInfo error = conversion.error();
    this.params = error != null ? error.params() : Collections.emptyMap();
  }

  private static String[] describe(Conversion conversion) {
    ErrorInfo error = conversion.error();
    if (error != null) {
      return new String[] {error.code(), error.message()};
    }
    if (conversion.status() == ConversionStatus.EXPIRED) {
      return new String[] {"fileExpired", "The result was deleted after its time ran out."};
    }
    if (conversion.status() == ConversionStatus.CANCELED) {
      return new String[] {"canceled", "The conversion was canceled; nothing was charged."};
    }
    String next = conversion.next();
    return new String[] {"conversionFailed", next.isEmpty() ? "The conversion failed." : next};
  }

  /**
   * The API's error code.
   *
   * @return a code such as {@code "conversionFailed"} or {@code "fileExpired"}
   */
  public String code() {
    return code;
  }

  /**
   * The values in the message.
   *
   * @return an unmodifiable map; empty when there are none
   */
  public Map<String, Object> params() {
    return params != null ? params : Collections.emptyMap();
  }
}
