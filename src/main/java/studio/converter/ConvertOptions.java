package studio.converter;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * How {@link ConverterStudio#convert(java.nio.file.Path, String, ConvertOptions)} and its
 * siblings convert: the conversion's settings, the price limit, a callback, and how long to wait.
 *
 * <pre>{@code
 * ConvertOptions options = ConvertOptions.builder()
 *     .option("height", "720")
 *     .option("quality", "balanced")
 *     .timeout(Duration.ofMinutes(15))
 *     .build();
 * }</pre>
 */
public final class ConvertOptions {
  /** How long a conversion is waited for unless {@link Builder#timeout(Duration)} says. */
  public static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(10);

  private static final ConvertOptions DEFAULTS = builder().build();

  private final Map<String, Object> options;
  private final Integer maxCredits;
  private final String callbackUrl;
  private final String idempotencyKey;
  private final boolean waitForResult;
  private final Duration timeout;
  private final long partSize;

  private ConvertOptions(Builder builder) {
    this.options = Settings.frozen(builder.options);
    this.maxCredits = builder.maxCredits;
    this.callbackUrl = builder.callbackUrl;
    this.idempotencyKey = builder.idempotencyKey;
    this.waitForResult = builder.waitForResult;
    this.timeout = builder.timeout;
    this.partSize = builder.partSize;
  }

  /**
   * The defaults: no settings, the API's price limit (20 credits), waiting up to {@link
   * #DEFAULT_TIMEOUT}.
   *
   * @return the default options
   */
  public static ConvertOptions defaults() {
    return DEFAULTS;
  }

  /**
   * Starts building options.
   *
   * @return a builder with the defaults
   */
  public static Builder builder() {
    return new Builder();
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

  /**
   * Whether convert waits until the conversion is done.
   *
   * @return {@code true} unless {@link Builder#waitForResult(boolean)} turned it off
   */
  public boolean waitForResult() {
    return waitForResult;
  }

  /**
   * How long convert waits.
   *
   * @return the time limit
   */
  public Duration timeout() {
    return timeout;
  }

  /**
   * The size of the parts a large file is sent in.
   *
   * @return bytes, or 0 for the API's part size (95 MB)
   */
  public long partSize() {
    return partSize;
  }

  ConversionRequest request(String to, String url, String uploadId) {
    ConversionRequest.Builder builder =
        url != null ? ConversionRequest.fromUrl(url, to) : ConversionRequest.fromUpload(uploadId, to);
    builder.options(options);
    if (maxCredits != null) {
      builder.maxCredits(maxCredits);
    }
    if (callbackUrl != null) {
      builder.callbackUrl(callbackUrl);
    }
    if (idempotencyKey != null) {
      builder.idempotencyKey(idempotencyKey);
    }
    return builder.build();
  }

  /** Builds {@link ConvertOptions}. */
  public static final class Builder {
    private final Map<String, Object> options = new LinkedHashMap<>();
    private Integer maxCredits;
    private String callbackUrl;
    private String idempotencyKey;
    private boolean waitForResult = true;
    private Duration timeout = DEFAULT_TIMEOUT;
    private long partSize;

    private Builder() {}

    /**
     * Sets one of the API's conversion settings (see {@link
     * ConversionRequest.Builder#option(String, Object)}).
     *
     * @param name the setting's name, such as {@code "quality"}
     * @param value text, a boolean or a number, such as {@code "high"} or {@code true}
     * @return this builder
     */
    public Builder option(String name, Object value) {
      options.put(name, Settings.optionValue(name, value));
      return this;
    }

    /**
     * Sets several conversion settings at once.
     *
     * @param settings names and values
     * @return this builder
     */
    public Builder options(Map<String, ?> settings) {
      options.putAll(Settings.options(settings));
      return this;
    }

    /**
     * The most it may cost to go ahead on its own (see {@link
     * ConversionRequest.Builder#maxCredits(int)}). A dearer conversion makes convert throw
     * {@link ConfirmationRequiredException}.
     *
     * @param credits 0 or more; 0 only gets the price
     * @return this builder
     */
    public Builder maxCredits(int credits) {
      this.maxCredits = Settings.maxCredits(credits);
      return this;
    }

    /**
     * An {@code https://} address Converter Studio POSTs to when the conversion waits for a
     * go-ahead and when it ends (see {@link CallbackEvent}).
     *
     * @param url the address; keep it secret, callbacks are not signed
     * @return this builder
     */
    public Builder callbackUrl(String url) {
      this.callbackUrl = url;
      return this;
    }

    /**
     * Your own key for the conversion's creation (see {@link
     * ConversionRequest.Builder#idempotencyKey(String)}), for code that may itself repeat a
     * request (a job queue retrying a task). With a local file, upload it once and repeat
     * {@link ConverterStudio#createConversion(ConversionRequest)} with the same key instead.
     *
     * @param key 1 to 255 visible ASCII characters
     * @return this builder
     */
    public Builder idempotencyKey(String key) {
      this.idempotencyKey = Settings.idempotencyKey(key);
      return this;
    }

    /**
     * Whether convert waits until the conversion is done (the default). Without waiting, it
     * returns the conversion just started; wait for it later with {@link
     * ConverterStudio#waitFor(Conversion)}.
     *
     * @param wait {@code false} to return at once
     * @return this builder
     */
    public Builder waitForResult(boolean wait) {
      this.waitForResult = wait;
      return this;
    }

    /**
     * How long convert waits for the conversion ({@link #DEFAULT_TIMEOUT} by default). After
     * that it throws {@link ConversionTimeoutException}; the conversion may still finish.
     *
     * @param timeout a positive duration
     * @return this builder
     */
    public Builder timeout(Duration timeout) {
      if (timeout == null || timeout.isNegative() || timeout.isZero()) {
        throw new IllegalArgumentException("timeout must be positive");
      }
      this.timeout = timeout;
      return this;
    }

    /**
     * Sends a large file in smaller parts than the API's (95 MB), for slow or unsteady links.
     *
     * @param bytes the part size, at least 1
     * @return this builder
     */
    public Builder partSize(long bytes) {
      if (bytes < 1) {
        throw new IllegalArgumentException("partSize must be at least 1 byte");
      }
      this.partSize = bytes;
      return this;
    }

    /**
     * Builds the options.
     *
     * @return the options
     */
    public ConvertOptions build() {
      return new ConvertOptions(this);
    }
  }
}
