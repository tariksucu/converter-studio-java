package studio.converter;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/** The library's version, from the {@code version.properties} the build writes. */
final class Version {
  static final String VERSION = load();

  private Version() {}

  private static String load() {
    try (InputStream in = Version.class.getResourceAsStream("version.properties")) {
      if (in != null) {
        Properties properties = new Properties();
        properties.load(in);
        String value = properties.getProperty("version", "").trim();
        if (!value.isEmpty() && !value.startsWith("$")) {
          return value;
        }
      }
    } catch (IOException ignored) {
      // Fall through to the manifest.
    }
    String fromManifest = Version.class.getPackage().getImplementationVersion();
    return fromManifest != null ? fromManifest : "0.0.0";
  }
}
