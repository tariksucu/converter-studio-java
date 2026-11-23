package studio.converter;

import java.net.http.HttpHeaders;
import java.util.Map;

/**
 * 403: the account's plan does not include this.
 */
public final class PermissionDeniedException extends ApiException {
  private static final long serialVersionUID = 1L;

  PermissionDeniedException(
      String message, int statusCode, String code, Map<String, Object> params, HttpHeaders headers) {
    super(message, statusCode, code, params, headers);
  }
}
