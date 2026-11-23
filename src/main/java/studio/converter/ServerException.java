package studio.converter;

import java.net.http.HttpHeaders;
import java.util.Map;

/**
 * 5xx: the service is busy or failed ({@code serverBusy}). The client retries these on its
 * own first; trying again later may work.
 */
public final class ServerException extends ApiException {
  private static final long serialVersionUID = 1L;

  ServerException(
      String message, int statusCode, String code, Map<String, Object> params, HttpHeaders headers) {
    super(message, statusCode, code, params, headers);
  }
}
