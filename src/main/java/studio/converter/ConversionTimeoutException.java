package studio.converter;

/**
 * The conversion did not finish within the time given. It may still finish: wait for it again
 * with {@link ConverterStudio#waitFor(String)}, or look it up later with {@link
 * ConverterStudio#getConversion(String)} (by {@code conversion().id()}).
 */
public final class ConversionTimeoutException extends ConversionException {
  private static final long serialVersionUID = 1L;

  ConversionTimeoutException(String message, Conversion conversion) {
    super(message, conversion);
  }
}
