package studio.converter;

/**
 * The base class of every exception this library throws. Its {@link #getMessage() message} is
 * always a sentence meant for people: for API errors, the API's own message.
 *
 * <p>All of them are unchecked. Problems with local files (a source that cannot be read, a result
 * that cannot be written) are thrown as {@link java.io.UncheckedIOException} instead.
 */
public class ConverterStudioException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  ConverterStudioException(String message) {
    super(message);
  }

  ConverterStudioException(String message, Throwable cause) {
    super(message, cause);
  }
}
