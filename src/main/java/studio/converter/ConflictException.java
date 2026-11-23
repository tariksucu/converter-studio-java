package studio.converter;

import java.net.http.HttpHeaders;
import java.util.Map;

/**
 * 409: the request conflicts with what is there: {@code idempotencyKeyReused} (the same {@code
 * Idempotency-Key} with a different request), or an upload that has not received its file
 * yet.
 */
public final class ConflictException extends ApiException {
  private static final long serialVersionUID = 1L;

  ConflictException(
      String message, int statusCode, String code, Map<String, Object> params, HttpHeaders headers) {
    super(message, statusCode, code, params, headers);
  }
}
