package studio.converter;

import java.net.http.HttpHeaders;
import java.util.Map;

/**
 * 410: the result has been deleted ({@code fileExpired}); results are kept for 6 hours.
 */
public final class GoneException extends ApiException {
  private static final long serialVersionUID = 1L;

  GoneException(
      String message, int statusCode, String code, Map<String, Object> params, HttpHeaders headers) {
    super(message, statusCode, code, params, headers);
  }
}
