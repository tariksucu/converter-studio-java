package studio.converter;

import java.net.http.HttpHeaders;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;

/**
 * The API answered with an error. The subclasses name the HTTP status: {@link
 * BadRequestException} (400), {@link AuthenticationException} (401), {@link
 * InsufficientCreditsException} (402), {@link PermissionDeniedException} (403), {@link
 * NotFoundException} (404), {@link ConflictException} (409), {@link GoneException} (410), {@link
 * FileTooLargeException} (413), {@link UnprocessableException} (422), {@link RateLimitException}
 * (429) and {@link ServerException} (5xx); other statuses give this class itself.
 *
 * <p>{@link #code()} is the API's stable error code ({@code invalidApiKey}, {@code
 * notEnoughCredits}, {@code unsupportedConversion}...), {@link #getMessage()} its English
 * sentence for people and {@link #params()} the values in it.
 */
public class ApiException extends ConverterStudioException {
  private static final long serialVersionUID = 1L;

  /** The HTTP status code. */
  private final int statusCode;

  /** The API's error code, or {@code null}. */
  private final String code;

  private final transient Map<String, Object> params;
  private final transient HttpHeaders headers;

  ApiException(
      String message, int statusCode, String code, Map<String, Object> params, HttpHeaders headers) {
    super(message);
    this.statusCode = statusCode;
    this.code = code;
    this.params = params != null ? params : Collections.emptyMap();
    this.headers = headers;
  }

  /**
   * The HTTP status of the answer.
   *
   * @return a status such as 401 or 422
   */
  public int statusCode() {
    return statusCode;
  }

  /**
   * The API's stable error code.
   *
   * @return a code such as {@code "notEnoughCredits"}, or {@code null} when the answer did not
   *     come from the API itself (a proxy's error page)
   */
  public String code() {
    return code;
  }

  /**
   * The values in the message, such as {@code needed} and {@code balance} for {@code
   * notEnoughCredits}.
   *
   * @return an unmodifiable map of {@link String}, {@link Long} or {@link Double} values; empty
   *     when there are none
   */
  public Map<String, Object> params() {
    return params != null ? params : Collections.emptyMap();
  }

  /**
   * The answer's headers.
   *
   * @return the headers, or empty after the exception was serialized
   */
  public Optional<HttpHeaders> headers() {
    return Optional.ofNullable(headers);
  }

  @Override
  public String toString() {
    return getClass().getSimpleName()
        + "[statusCode="
        + statusCode
        + ", code="
        + code
        + ", message="
        + getMessage()
        + "]";
  }
}
