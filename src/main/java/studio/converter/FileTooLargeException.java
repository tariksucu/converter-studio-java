package studio.converter;

import java.net.http.HttpHeaders;
import java.util.Map;

/**
 * 413: the file is larger than the plan allows ({@code fileTooLarge}; {@link #params()}:
 * {@code maxSize}).
 */
public final class FileTooLargeException extends ApiException {
  private static final long serialVersionUID = 1L;

  FileTooLargeException(
      String message, int statusCode, String code, Map<String, Object> params, HttpHeaders headers) {
    super(message, statusCode, code, params, headers);
  }
}
