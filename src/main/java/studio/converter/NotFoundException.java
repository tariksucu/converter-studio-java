package studio.converter;

import java.net.http.HttpHeaders;
import java.util.Map;

/**
 * 404: no such conversion or upload on this account ({@code notFound}).
 */
public final class NotFoundException extends ApiException {
  private static final long serialVersionUID = 1L;

  NotFoundException(
      String message, int statusCode, String code, Map<String, Object> params, HttpHeaders headers) {
    super(message, statusCode, code, params, headers);
  }
}
