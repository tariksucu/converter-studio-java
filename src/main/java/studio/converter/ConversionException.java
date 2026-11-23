package studio.converter;

/**
 * A conversion ended without a result, waits for a go-ahead, or did not end in time. {@link
 * #conversion()} is its last known state.
 */
public class ConversionException extends ConverterStudioException {
  private static final long serialVersionUID = 1L;

  private final transient Conversion conversion;

  ConversionException(String message, Conversion conversion) {
    super(message);
    this.conversion = conversion;
  }

  /**
   * The conversion's last known state.
   *
   * @return the conversion, or {@code null} after the exception was serialized
   */
  public Conversion conversion() {
    return conversion;
  }
}
