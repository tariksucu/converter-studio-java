package studio.converter;

/**
 * The conversion costs more than its {@code maxCredits}: it waits for {@link
 * ConverterStudio#confirm(Conversion)}, and nothing has been charged.
 */
public final class ConfirmationRequiredException extends ConversionException {
  private static final long serialVersionUID = 1L;

  /** The price in credits, or {@code null}. */
  private final Integer credits;

  /** The limit it went over, or {@code null}. */
  private final Integer maxCredits;

  ConfirmationRequiredException(Conversion conversion) {
    super(
        "This conversion costs "
            + conversion.credits()
            + " credits, more than the "
            + (conversion.maxCredits() != null ? conversion.maxCredits() : 0)
            + " allowed to go ahead on their own. Confirm it to start, or leave it: nothing has"
            + " been charged.",
        conversion);
    this.credits = conversion.credits();
    this.maxCredits = conversion.maxCredits();
  }

  /**
   * The price.
   *
   * @return credits, or {@code null} when the API did not say
   */
  public Integer credits() {
    return credits;
  }

  /**
   * The most it could have cost to go ahead on its own.
   *
   * @return credits, or {@code null}
   */
  public Integer maxCredits() {
    return maxCredits;
  }
}
