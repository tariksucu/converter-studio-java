package studio.converter;

/**
 * No API key was given to the builder, and {@code CONVERTER_STUDIO_API_KEY} is not set. Nothing
 * was sent. Create a key on your account page at https://converter.studio/account#api-keys.
 */
public final class MissingApiKeyException extends ConverterStudioException {
  private static final long serialVersionUID = 1L;

  MissingApiKeyException(String message) {
    super(message);
  }
}
