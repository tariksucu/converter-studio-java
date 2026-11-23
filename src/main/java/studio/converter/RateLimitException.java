package studio.converter;

import java.net.http.HttpHeaders;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

/**
 * 429: too many requests ({@code tooManyRequests}). The client retries these on its own first,
 * waiting as long as the API's {@code Retry-After} says (at most a minute).
 */
public final class RateLimitException extends ApiException {
  private static final long serialVersionUID = 1L;

  private final transient Duration retryAfter;

  RateLimitException(
      String message,
      int statusCode,
      String code,
      Map<String, Object> params,
      HttpHeaders headers,
      Duration retryAfter) {
    super(message, statusCode, code, params, headers);
    this.retryAfter = retryAfter;
  }

  /**
   * How long the API asked to wait before trying again.
   *
   * @return the wait, or empty when the API did not say
   */
  public Optional<Duration> retryAfter() {
    return Optional.ofNullable(retryAfter);
  }
}
