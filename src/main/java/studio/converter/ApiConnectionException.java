package studio.converter;

/**
 * The API could not be reached, or the connection broke, after the retries. The message names
 * only the host, never a link (links carry tokens).
 */
public class ApiConnectionException extends ConverterStudioException {
  private static final long serialVersionUID = 1L;

  ApiConnectionException(String message, Throwable cause) {
    super(message, cause);
  }
}
