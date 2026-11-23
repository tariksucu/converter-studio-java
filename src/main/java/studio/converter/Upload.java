package studio.converter;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * An upload slot ({@code POST /v1/uploads}). Its file is sent to {@link #uploadUrl()}; then
 * {@link ConverterStudio#createConversion(ConversionRequest)} converts it by its {@link #id()}.
 * {@link ConverterStudio#upload(java.nio.file.Path)} does both steps of sending.
 */
public final class Upload {
  private final String id;
  private final String uploadUrl;
  private final String method;
  private final Long maxBytes;
  private final Long partBytes;
  private final Instant expiresAt;
  private final Map<String, Object> raw;

  private Upload(Map<String, Object> body) {
    String id = Values.string(body, "id");
    String url = Values.string(body, "uploadUrl");
    String method = Values.string(body, "method");
    this.id = id != null ? id : "";
    this.uploadUrl = url != null ? url : "";
    this.method = method != null ? method : "PUT";
    this.maxBytes = Values.whole(body, "maxBytes");
    this.partBytes = Values.whole(body, "partBytes");
    this.expiresAt = Values.time(body, "expiresAt");
    Map<String, Object> kept = new LinkedHashMap<>(body);
    // Both carry the slot's token.
    kept.remove("uploadUrl");
    kept.remove("curl");
    this.raw = Collections.unmodifiableMap(kept);
  }

  static Upload fromApi(Map<String, Object> body) {
    return new Upload(body);
  }

  /**
   * The upload's id, which its conversion keeps.
   *
   * @return the id
   */
  public String id() {
    return id;
  }

  /**
   * Where the file is sent. The link carries the slot's own token, so the API key is not needed
   * (and never sent) there. {@link #toString()} leaves it out.
   *
   * @return the link
   */
  public String uploadUrl() {
    return uploadUrl;
  }

  /**
   * The HTTP method that sends the file.
   *
   * @return {@code "PUT"}
   */
  public String method() {
    return method;
  }

  /**
   * The largest file the account's plan takes.
   *
   * @return bytes, or {@code null}
   */
  public Long maxBytes() {
    return maxBytes;
  }

  /**
   * The most one request carries; larger files go in parts.
   *
   * @return bytes, or {@code null}
   */
  public Long partBytes() {
    return partBytes;
  }

  /**
   * When an unused slot is deleted.
   *
   * @return the time, or {@code null}
   */
  public Instant expiresAt() {
    return expiresAt;
  }

  /**
   * The JSON object this upload was read from, without the fields that carry its token.
   *
   * @return an unmodifiable map of the API's fields
   */
  public Map<String, Object> raw() {
    return raw;
  }

  /** The upload without its link (it carries a token). */
  @Override
  public String toString() {
    return "Upload[id=" + id + ", partBytes=" + partBytes + "]";
  }
}
