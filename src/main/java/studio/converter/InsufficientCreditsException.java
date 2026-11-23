package studio.converter;

import java.net.http.HttpHeaders;
import java.util.Map;

/**
 * 402: not enough credits for this conversion ({@code notEnoughCredits}; {@link #params()}:
 * {@code needed}, {@code balance}).
 */
public final class InsufficientCreditsException extends ApiException {
  private static final long serialVersionUID = 1L;

  InsufficientCreditsException(
      String message, int statusCode, String code, Map<String, Object> params, HttpHeaders headers) {
    super(message, statusCode, code, params, headers);
  }
}
