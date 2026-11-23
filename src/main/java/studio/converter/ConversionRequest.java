package studio.converter;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * What {@link ConverterStudio#createConversion(ConversionRequest)} starts: a link's file or an
 * upload, the target format, and the conversion's settings.
 *
 * <pre>{@code
 * ConversionRequest request = ConversionRequest.fromUpload(upload.id(), "docx")
 *     .option("ocr", true)
 *     .maxCredits(5)
 *     .build();
 * }</pre>
 */
public final class ConversionRequest {
  private final String to;
  private final String url;
  private final String uploadId;
  private final Map<String, Object> options;
  private final Integer maxCredits;
  private final String callbackUrl;
  private final String idempotencyKey;

  private ConversionRequest(Builder builder) {
    this.to = builder.to;
    this.url = builder.url;
    this.uploadId = builder.uploadId;
    this.options = Settings.frozen(builder.options);
    this.maxCredits = builder.maxCredits;
    this.callbackUrl = builder.callbackUrl;
    this.idempotencyKey = builder.idempotencyKey;
  }

  /**
   * Starts a request that converts an upload (see {@link ConverterStudio#upload(java.nio.file.Path)}).
   *
   * @param uploadId the upload's id
   * @param to the target format, such as {@code "pdf"}
   * @return a builder for the rest of the request
   */
  public static Builder fromUpload(String uploadId, String to) {
    if (uploadId == null || uploadId.isEmpty()) {
      throw new IllegalArgumentException("An upload id is needed");
    }
    return new Builder(Settings.format(to), null, uploadId);
  }

  /**
   * Starts a request that converts a link's file. Converter Studio downloads it itself: a direct
   * link, or a Google Drive, Dropbox or OneDrive share link.
   *
   * @param url an {@code http://} or {@code https://} link to the file
   * @param to the target format, such as {@code "jpg"}
   * @return a builder for the rest of the request
   */
  public static Builder fromUrl(String url, String to) {
    if (url == null || url.isEmpty()) {
      throw new IllegalArgumentException("A link is needed");
    }
    return new Builder(Settings.format(to), url, null);
  }

  /**
   * The target format.
   *
   * @return a format id such as {@code "jpg"}
   */
  public String to() {
    return to;
  }

  /**
   * The link to convert.
   *
   * @return the link, or {@code null} for an upload
   */
  public String url() {
    return url;
  }

  /**
   * The upload to convert.
   *
   * @return the upload's id, or {@code null} for a link
   */
  public String uploadId() {
    return uploadId;
  }

  /**
   * The conversion's settings.
   *
   * @return an unmodifiable map; empty for the defaults
   */
  public Map<String, Object> options() {
    return options;
  }

  /**
   * The most it may cost to go ahead on its own.
   *
   * @return credits, or {@code null} for the API's default (20)
   */
  public Integer maxCredits() {
    return maxCredits;
  }

  /**
   * The address told about the conversion.
   *
   * @return the callback address, or {@code null}
   */
  public String callbackUrl() {
    return callbackUrl;
  }

  /**
   * The key that makes a repeated request return the first conversion.
   *
   * @return the key, or {@code null} for one the client makes up
   */
  public String idempotencyKey() {
    return idempotencyKey;
  }

  /** The JSON body of {@code POST /v1/conversions}. */
  Map<String, Object> body() {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("to", to);
    if (url != null) {
      body.put("url", url);
    }
    if (uploadId != null) {
      body.put("uploadId", uploadId);
    }
    if (!options.isEmpty()) {
      body.put("options", options);
    }
    if (maxCredits != null) {
      body.put("maxCredits", maxCredits);
    }
    if (callbackUrl != null) {
      body.put("callbackUrl", callbackUrl);
    }
    return body;
  }

  @Override
  public boolean equals(Object other) {
    if (!(other instanceof ConversionRequest)) {
      return false;
    }
    ConversionRequest that = (ConversionRequest) other;
    return body().equals(that.body()) && Objects.equals(idempotencyKey, that.idempotencyKey);
  }

  @Override
  public int hashCode() {
    return Objects.hash(body(), idempotencyKey);
  }

  @Override
  public String toString() {
    return "ConversionRequest[to=" + to + ", " + (url != null ? "url" : "uploadId=" + uploadId) + "]";
  }

  /** Builds a {@link ConversionRequest}. */
  public static final class Builder {
    private final String to;
    private final String url;
    private final String uploadId;
    private final Map<String, Object> options = new LinkedHashMap<>();
    private Integer maxCredits;
    private String callbackUrl;
    private String idempotencyKey;

    private Builder(String to, String url, String uploadId) {
      this.to = to;
      this.url = url;
      this.uploadId = uploadId;
    }

    /**
     * Sets one of the API's conversion settings, the same as on the website: {@code quality},
     * {@code height}, {@code maxKb}, {@code keepMetadata}, {@code pageRange}, {@code ocr}... (see
     * https://converter.studio/developers). Settings that do not apply to a conversion are
     * ignored; a name the API does not know is refused ({@link BadRequestException}).
     *
     * @param name the setting's name, such as {@code "height"}
     * @param value text, a boolean or a number, such as {@code "720"} or {@code true}
     * @return this builder
     */
    public Builder option(String name, Object value) {
      options.put(name, Settings.optionValue(name, value));
      return this;
    }

    /**
     * Sets several conversion settings at once (see {@link #option(String, Object)}).
     *
     * @param settings names and values
     * @return this builder
     */
    public Builder options(Map<String, ?> settings) {
      options.putAll(Settings.options(settings));
      return this;
    }

    /**
     * The most it may cost to go ahead on its own (the API's default is 20). A dearer conversion
     * waits for {@link ConverterStudio#confirm(Conversion)} and costs nothing until then; 0 only
     * gets the price.
     *
     * @param credits 0 or more
     * @return this builder
     */
    public Builder maxCredits(int credits) {
      this.maxCredits = Settings.maxCredits(credits);
      return this;
    }

    /**
     * An {@code https://} address on the public internet that Converter Studio POSTs to when the
     * conversion waits for a go-ahead and when it ends (see {@link CallbackEvent}).
     *
     * @param url the address; keep it secret, callbacks are not signed
     * @return this builder
     */
    public Builder callbackUrl(String url) {
      this.callbackUrl = url;
      return this;
    }

    /**
     * A key that makes a repeat of this request (within 24 hours) return the first conversion
     * instead of starting and charging a second one. The same key with a different request is
     * refused ({@link ConflictException}). Without one, the client makes up a key for each call
     * and keeps it for that call's own retries.
     *
     * @param key 1 to 255 visible ASCII characters
     * @return this builder
     */
    public Builder idempotencyKey(String key) {
      this.idempotencyKey = Settings.idempotencyKey(key);
      return this;
    }

    /**
     * Builds the request.
     *
     * @return the request
     */
    public ConversionRequest build() {
      return new ConversionRequest(this);
    }
  }
}
