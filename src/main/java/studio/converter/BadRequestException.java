package studio.converter;

import java.net.http.HttpHeaders;
import java.util.Map;

/**
 * 400: the request was not right ({@code invalidRequest}, {@code invalidUrl}, {@code
 * invalidCallbackUrl}, {@code invalidIdempotencyKey}...).
 */
public final class BadRequestException extends ApiException {
  private static final long serialVersionUID = 1L;

  BadRequestException(
      String message, int statusCode, String code, Map<String, Object> params, HttpHeaders headers) {
    super(message, statusCode, code, params, headers);
  }
}
