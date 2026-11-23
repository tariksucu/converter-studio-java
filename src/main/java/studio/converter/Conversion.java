package studio.converter;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * A conversion, as {@code GET /v1/conversions/{id}} returns it. Its id is also its upload's id.
 *
 * <p>Instances are immutable: each status request gives a new one. Fields the API has not filled
 * yet (the price before it is known, the result before it is ready) are {@code null}. {@link
 * #raw()} keeps the JSON it was made from, so fields the API adds later are reachable before this
 * library names them.
 */
public final class Conversion {
  private final String id;
  private final ConversionStatus status;
  private final String statusText;
  private final String fromFormat;
  private final String toFormat;
  private final String inputName;
  private final Long inputSize;
  private final Integer credits;
  private final Integer maxCredits;
  private final Double progress;
  private final String outputName;
  private final Long outputSize;
  private final String downloadUrl;
  private final Instant expiresAt;
  private final ErrorInfo error;
  private final String next;
  private final boolean replayed;
  private final Map<String, Object> raw;

  private Conversion(Map<String, Object> body, boolean replayed) {
    String id = Values.string(body, "id");
    String status = Values.string(body, "status");
    String next = Values.string(body, "next");
    this.id = id != null ? id : "";
    this.status = ConversionStatus.fromApiName(status);
    this.statusText = status != null && !status.isEmpty() ? status : "failed";
    this.fromFormat = Values.string(body, "from");
    this.toFormat = Values.string(body, "to");
    this.inputName = Values.string(body, "inputName");
    this.inputSize = Values.whole(body, "inputSize");
    this.credits = Values.integer(body, "credits");
    this.maxCredits = Values.integer(body, "maxCredits");
    this.progress = Values.decimal(body, "progress");
    this.outputName = Values.string(body, "outputName");
    this.outputSize = Values.whole(body, "outputSize");
    this.downloadUrl = Values.string(body, "downloadUrl");
    this.expiresAt = Values.time(body, "expiresAt");
    this.error = ErrorInfo.fromApi(body.get("error"));
    this.next = next != null ? next : "";
    this.replayed = replayed;
    this.raw = body;
  }

  static Conversion fromApi(Map<String, Object> body, boolean replayed) {
    return new Conversion(body, replayed);
  }

  /**
   * The conversion's id (also its upload's id).
   *
   * @return the id
   */
  public String id() {
    return id;
  }

  /**
   * Where it stands.
   *
   * @return the status; {@link ConversionStatus#UNKNOWN} for one this version does not know
   */
  public ConversionStatus status() {
    return status;
  }

  /**
   * The status exactly as the API wrote it.
   *
   * @return the API's text, such as {@code "processing"}
   */
  public String statusText() {
    return statusText;
  }

  /**
   * The format Converter Studio found in the file.
   *
   * @return a format id such as {@code "heic"}, or {@code null} before the file is read
   */
  public String fromFormat() {
    return fromFormat;
  }

  /**
   * The target format.
   *
   * @return a format id such as {@code "jpg"}, or {@code null}
   */
  public String toFormat() {
    return toFormat;
  }

  /**
   * The source file's name.
   *
   * @return the name, or {@code null} before it is known (a link still being downloaded)
   */
  public String inputName() {
    return inputName;
  }

  /**
   * The source file's size.
   *
   * @return bytes, or {@code null} before it is known
   */
  public Long inputSize() {
    return inputSize;
  }

  /**
   * The price.
   *
   * @return credits, or {@code null} before it is known
   */
  public Integer credits() {
    return credits;
  }

  /**
   * The most it may cost to go ahead on its own.
   *
   * @return credits, or {@code null} when it always waits for a go-ahead
   */
  public Integer maxCredits() {
    return maxCredits;
  }

  /**
   * How far the conversion is.
   *
   * @return from 0 to 1 while it converts, or {@code null}
   */
  public Double progress() {
    return progress;
  }

  /**
   * The result's file name.
   *
   * @return the name, such as {@code "IMG_1234.jpg"}, or {@code null} before it is known
   */
  public String outputName() {
    return outputName;
  }

  /**
   * The result's size.
   *
   * @return bytes, or {@code null} until the result is ready
   */
  public Long outputSize() {
    return outputSize;
  }

  /**
   * The result's download link. Anyone with this link can download the result until {@link
   * #expiresAt()}: treat it like a password. {@link #toString()} leaves it out.
   *
   * @return the link, or {@code null} until the result is ready
   */
  public String downloadUrl() {
    return downloadUrl;
  }

  /**
   * When the result is deleted (6 hours after it is made).
   *
   * @return the time, or {@code null}
   */
  public Instant expiresAt() {
    return expiresAt;
  }

  /**
   * Why it failed.
   *
   * @return the API's code and message, or {@code null} when it has not failed
   */
  public ErrorInfo error() {
    return error;
  }

  /**
   * What to do next, in a sentence (written for people and AI agents).
   *
   * @return the API's hint; empty when it gave none
   */
  public String next() {
    return next;
  }

  /**
   * Whether the API answered a repeated request (the same {@code Idempotency-Key}) with this
   * conversion instead of starting a new one.
   *
   * @return {@code true} for a replayed answer
   */
  public boolean replayed() {
    return replayed;
  }

  /**
   * The JSON object this conversion was read from.
   *
   * @return an unmodifiable map of the API's fields
   */
  public Map<String, Object> raw() {
    return raw;
  }

  /**
   * Whether the result is ready to download.
   *
   * @return {@code true} when the status is {@link ConversionStatus#DONE}
   */
  public boolean isDone() {
    return status == ConversionStatus.DONE;
  }

  /**
   * Whether it will not change any more: done, failed, expired or canceled.
   *
   * @return {@code true} when the status {@linkplain ConversionStatus#isFinished() is finished}
   */
  public boolean isFinished() {
    return status.isFinished();
  }

  /**
   * Whether it costs more than its {@code maxCredits} and waits for {@link
   * ConverterStudio#confirm(Conversion)}.
   *
   * @return {@code true} when the status is {@link ConversionStatus#QUOTED}
   */
  public boolean needsConfirmation() {
    return status == ConversionStatus.QUOTED;
  }

  @Override
  public boolean equals(Object other) {
    if (!(other instanceof Conversion)) {
      return false;
    }
    Conversion that = (Conversion) other;
    return replayed == that.replayed && raw.equals(that.raw);
  }

  @Override
  public int hashCode() {
    return Objects.hash(raw, replayed);
  }

  /** The conversion without its download link (it works like a password). */
  @Override
  public String toString() {
    return "Conversion[id="
        + id
        + ", status="
        + statusText
        + ", from="
        + fromFormat
        + ", to="
        + toFormat
        + ", credits="
        + credits
        + ", outputName="
        + outputName
        + (error != null ? ", error=" + error.code() : "")
        + (replayed ? ", replayed" : "")
        + "]";
  }
}
