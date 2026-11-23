package studio.converter;

/** The API did not answer in time, after the retries. */
public final class ApiTimeoutException extends ApiConnectionException {
  private static final long serialVersionUID = 1L;

  ApiTimeoutException(String message, Throwable cause) {
    super(message, cause);
  }
}
