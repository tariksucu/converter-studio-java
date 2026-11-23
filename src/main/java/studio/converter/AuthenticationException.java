package studio.converter;

import java.net.http.HttpHeaders;
import java.util.Map;

/**
 * 401: the API key does not work (wrong or deleted); the code is {@code invalidApiKey}.
 */
public final class AuthenticationException extends ApiException {
  private static final long serialVersionUID = 1L;

  AuthenticationException(
      String message, int statusCode, String code, Map<String, Object> params, HttpHeaders headers) {
    super(message, statusCode, code, params, headers);
  }
}
