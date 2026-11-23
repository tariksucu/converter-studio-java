package studio.converter;

import java.net.http.HttpHeaders;
import java.util.Map;

/**
 * 422: the file cannot be converted this way ({@code unsupportedConversion}...).
 */
public final class UnprocessableException extends ApiException {
  private static final long serialVersionUID = 1L;

  UnprocessableException(
      String message, int statusCode, String code, Map<String, Object> params, HttpHeaders headers) {
    super(message, statusCode, code, params, headers);
  }
}
