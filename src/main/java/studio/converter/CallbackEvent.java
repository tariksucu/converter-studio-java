package studio.converter;

import java.time.Instant;
import java.util.Map;

/**
 * A callback that Converter Studio POSTed to a conversion's {@code callbackUrl}.
 *
 * <p>The body is {@code {"event", "id", "createdAt", "conversion"}}; read it in your web server
 * with {@link #parse(String)}. Callbacks are not signed: keep the address secret, and look the
 * conversion up with your own key ({@link ConverterStudio#getConversion(String)}) before acting on
 * one. The same delivery can arrive more than once; {@link #id()} (also sent as the {@code
 * Webhook-Id} header) is the same on every attempt, so a receiver can drop repeats.
 */
public final class CallbackEvent {
  /** Sent once when the conversion costs more than its {@code maxCredits} and waits. */
  public static final String QUOTED = "conversion.quoted";
  /** Sent when the result is ready. */
  public static final String DONE = "conversion.done";
  /** Sent when the conversion failed, also when a link's file could not be downloaded. */
  public static final String FAILED = "conversion.failed";
  /** Sent when the conversion was canceled. */
  public static final String CANCELED = "conversion.canceled";

  private final String event;
  private final String id;
  private final Instant createdAt;
  private final Conversion conversion;

  private CallbackEvent(Map<String, Object> body) {
    String event = Values.string(body, "event");
    String id = Values.string(body, "id");
    this.event = event != null ? event : "";
    this.id = id != null ? id : "";
    this.createdAt = Values.time(body, "createdAt");
    this.conversion = Conversion.fromApi(Json.asObject(body.get("conversion")), false);
  }

  /**
   * Reads a callback's body.
   *
   * @param body the request body Converter Studio POSTed, as text (UTF-8)
   * @return the event
   * @throws IllegalArgumentException when the body is not a callback
   */
  public static CallbackEvent parse(String body) {
    Map<String, Object> data;
    try {
      data = Json.asObject(Json.parse(body));
    } catch (Json.ParseException e) {
      throw new IllegalArgumentException("Not a Converter Studio callback: " + e.getMessage(), e);
    }
    if (!(data.get("event") instanceof String) || !(data.get("conversion") instanceof Map)) {
      throw new IllegalArgumentException("Not a Converter Studio callback");
    }
    return new CallbackEvent(data);
  }

  /**
   * What happened.
   *
   * @return {@link #QUOTED}, {@link #DONE}, {@link #FAILED} or {@link #CANCELED}
   */
  public String event() {
    return event;
  }

  /**
   * The delivery's id, the same on every attempt (the {@code Webhook-Id} header).
   *
   * @return an id such as {@code "evt_..."}
   */
  public String id() {
    return id;
  }

  /**
   * When the event happened.
   *
   * @return the time, or {@code null}
   */
  public Instant createdAt() {
    return createdAt;
  }

  /**
   * The conversion as it was when the event happened (what {@code GET /v1/conversions/{id}}
   * returned at that moment).
   *
   * @return the conversion
   */
  public Conversion conversion() {
    return conversion;
  }

  @Override
  public String toString() {
    return "CallbackEvent[event=" + event + ", id=" + id + ", conversion=" + conversion.id() + "]";
  }
}
