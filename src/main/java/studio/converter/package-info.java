/**
 * The official Java client for the <a href="https://converter.studio">Converter Studio</a> API.
 *
 * <p>Converter Studio converts iPhone photos (HEIC), camera RAW photos, videos, audio, documents,
 * spreadsheets, presentations, e-books, subtitles, fonts, data files and archives (67 formats) on
 * its own servers, so there is nothing else to install: no ImageMagick, no FFmpeg, no
 * LibreOffice. This library needs only the JDK (Java 11 or later, {@code java.net.http}).
 *
 * <h2>Getting started</h2>
 *
 * <p>Create an API key on your <a href="https://converter.studio/account#api-keys">account
 * page</a> and put it in the {@code CONVERTER_STUDIO_API_KEY} environment variable (or pass it to
 * {@link studio.converter.ConverterStudio.Builder#apiKey(String)}). Then:
 *
 * <pre>{@code
 * ConverterStudio client = ConverterStudio.create();
 * Conversion conversion = client.convert(Path.of("IMG_1234.HEIC"), "jpg");
 * client.download(conversion, Path.of("photos")); // photos/IMG_1234.jpg
 * }</pre>
 *
 * <p>{@link studio.converter.ConverterStudio} is the client; {@link
 * studio.converter.ConvertOptions} and {@link studio.converter.ConversionRequest} say how to
 * convert; {@link studio.converter.Conversion}, {@link studio.converter.Upload}, {@link
 * studio.converter.Format} and {@link studio.converter.Account} are what the API returns; {@link
 * studio.converter.CallbackEvent} reads the callbacks it sends. Every exception derives from
 * {@link studio.converter.ConverterStudioException}.
 *
 * <h2>Credits and privacy</h2>
 *
 * <p>Every conversion uses the account's credits, the same as on the website (see <a
 * href="https://converter.studio/pricing">pricing</a>). Files are sent to converter.studio to be
 * converted; uploads are deleted once converted and results 6 hours later (see the <a
 * href="https://converter.studio/privacy">privacy policy</a>). The full API is described at <a
 * href="https://converter.studio/developers">converter.studio/developers</a>.
 */
package studio.converter;
