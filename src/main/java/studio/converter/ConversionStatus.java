package studio.converter;

/**
 * Where a conversion stands.
 *
 * <p>A conversion goes from {@link #FETCHING} (a link's file is being downloaded) or {@link
 * #WAITING_FOR_UPLOAD}, through {@link #MEASURING} (audio and video are priced by their length),
 * {@link #QUEUED} and {@link #PROCESSING}, to one of the finished statuses: {@link #DONE}, {@link
 * #FAILED}, {@link #EXPIRED} or {@link #CANCELED}. {@link #QUOTED} means it costs more than its
 * {@code maxCredits} and waits for {@link ConverterStudio#confirm(Conversion)}.
 */
public enum ConversionStatus {
  /** The file is being downloaded from its link. */
  FETCHING("fetching"),
  /** The upload slot has not received its file yet. */
  WAITING_FOR_UPLOAD("waiting_for_upload"),
  /** Converter Studio is measuring the file (audio and video) to price it. */
  MEASURING("measuring"),
  /** It costs more than its {@code maxCredits} and waits for a go-ahead; nothing is charged yet. */
  QUOTED("quoted"),
  /** It waits for a free worker. */
  QUEUED("queued"),
  /** It is being converted. */
  PROCESSING("processing"),
  /** The result is ready to download. */
  DONE("done"),
  /** It failed; failures are not charged. */
  FAILED("failed"),
  /** The result was deleted after its time ran out (results are kept for 6 hours). */
  EXPIRED("expired"),
  /** It was canceled; nothing was charged. */
  CANCELED("canceled"),
  /** A status this version of the library does not know yet; see {@link Conversion#statusText()}. */
  UNKNOWN("unknown");

  private final String apiName;

  ConversionStatus(String apiName) {
    this.apiName = apiName;
  }

  /**
   * The status as the API writes it.
   *
   * @return the API's name for this status, such as {@code "waiting_for_upload"}
   */
  public String apiName() {
    return apiName;
  }

  /**
   * Whether a conversion in this status never changes again.
   *
   * @return {@code true} for {@link #DONE}, {@link #FAILED}, {@link #EXPIRED} and {@link
   *     #CANCELED}
   */
  public boolean isFinished() {
    return this == DONE || this == FAILED || this == EXPIRED || this == CANCELED;
  }

  /**
   * Whether nobody needs to wait any longer: finished, or waiting for a go-ahead.
   *
   * @return {@code true} when {@link #isFinished()} or {@link #QUOTED}
   */
  public boolean isSettled() {
    return isFinished() || this == QUOTED;
  }

  /**
   * The status for the API's name of it.
   *
   * @param apiName the API's text, such as {@code "processing"}
   * @return the matching status, {@link #FAILED} when the text is missing, or {@link #UNKNOWN}
   */
  public static ConversionStatus fromApiName(String apiName) {
    if (apiName == null || apiName.isEmpty()) {
      return FAILED;
    }
    for (ConversionStatus status : values()) {
      if (status != UNKNOWN && status.apiName.equals(apiName)) {
        return status;
      }
    }
    return UNKNOWN;
  }
}
