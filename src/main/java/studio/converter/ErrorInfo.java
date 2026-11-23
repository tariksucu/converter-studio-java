package studio.converter;

import java.util.Map;
import java.util.Objects;

/**
 * Why a conversion failed, as the API says it: a stable {@link #code() code} and an English
 * {@link #message() message} meant to be shown to people.
 */
public final class ErrorInfo {
  private final String code;
  private final String message;
  private final Map<String, Object> params;

  private ErrorInfo(String code, String message, Map<String, Object> params) {
    this.code = code;
    this.message = message;
    this.params = params;
  }

  static ErrorInfo fromApi(Object data) {
    Map<String, Object> body = Json.asObject(data);
    String code = Values.string(body, "code");
    if (code == null) {
      return null;
    }
    String message = Values.string(body, "message");
    return new ErrorInfo(code, message != null ? message : code, Values.params(body.get("params")));
  }

  /**
   * The API's stable error code.
   *
   * @return a code such as {@code "conversionFailed"}, {@code "noText"} or {@code "wrongPassword"}
   */
  public String code() {
    return code;
  }

  /**
   * The API's sentence for people.
   *
   * @return an English sentence that says what went wrong
   */
  public String message() {
    return message;
  }

  /**
   * The values in the message.
   *
   * @return an unmodifiable map of {@link String}, {@link Long} or {@link Double} values; empty
   *     when there are none
   */
  public Map<String, Object> params() {
    return params;
  }

  @Override
  public boolean equals(Object other) {
    if (!(other instanceof ErrorInfo)) {
      return false;
    }
    ErrorInfo that = (ErrorInfo) other;
    return code.equals(that.code) && message.equals(that.message) && params.equals(that.params);
  }

  @Override
  public int hashCode() {
    return Objects.hash(code, message, params);
  }

  @Override
  public String toString() {
    return "ErrorInfo[code=" + code + ", message=" + message + "]";
  }
}
