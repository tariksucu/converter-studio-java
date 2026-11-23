package studio.converter;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpHeaders;
import java.net.http.HttpTimeoutException;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;

/** What the client's methods share: errors, retries, back-off, file names and file sources. */
final class ApiSupport {
  static final String CLIENT_HEADER = "X-Converter-Studio-Client";
  static final String CLIENT_NAME = "java";
  /** One request's body at most (the CDN in front of the API stops at 100 MB). */
  static final long DEFAULT_PART_BYTES = 95L * 1024 * 1024;
  /** The API holds a status request up to this many seconds until the conversion settles. */
  static final int LONG_POLL_SECONDS = 25;
  /** A stream that cannot be read twice is kept in memory up to this size, then on disk. */
  static final int SPOOL_BYTES = 8 * 1024 * 1024;
  /** Uploads get extra time by their size: a part may take as long as this speed needs. */
  static final long SLOWEST_UPLOAD_BYTES_PER_SECOND = 128 * 1024;

  private static final Map<Integer, String> REASONS = new HashMap<>();
  private static final Map<String, String> FALLBACK_MESSAGES = new HashMap<>();
  private static final Pattern TOKEN = Pattern.compile("(token=)[^&\\s]+");
  private static final Pattern UNSAFE_NAME = Pattern.compile("[\\x00-\\x1f\\x7f/\\\\]");

  static {
    REASONS.put(400, "Bad Request");
    REASONS.put(401, "Unauthorized");
    REASONS.put(402, "Payment Required");
    REASONS.put(403, "Forbidden");
    REASONS.put(404, "Not Found");
    REASONS.put(408, "Request Timeout");
    REASONS.put(409, "Conflict");
    REASONS.put(410, "Gone");
    REASONS.put(413, "Content Too Large");
    REASONS.put(422, "Unprocessable Content");
    REASONS.put(429, "Too Many Requests");
    REASONS.put(500, "Internal Server Error");
    REASONS.put(502, "Bad Gateway");
    REASONS.put(503, "Service Unavailable");
    REASONS.put(504, "Gateway Timeout");
    // The site's English messages for the codes the download route sends without one.
    FALLBACK_MESSAGES.put(
        "fileExpired", "This file has already been deleted. Please convert it again.");
    FALLBACK_MESSAGES.put("notFound", "We couldn't find that conversion.");
    FALLBACK_MESSAGES.put(
        "tooManyRequests", "You're going a bit fast. Please wait a moment and try again.");
    FALLBACK_MESSAGES.put(
        "serverBusy", "Our servers are busy right now. Please try again in a few minutes.");
    FALLBACK_MESSAGES.put("invalidRequest", "Something about that request wasn't right.");
    FALLBACK_MESSAGES.put(
        "invalidApiKey",
        "This API key does not work. Create one on your account page at converter.studio.");
  }

  private ApiSupport() {}

  static String userAgent() {
    return "converter-studio-java/"
        + Version.VERSION
        + " Java/"
        + System.getProperty("java.version", "unknown");
  }

  static String clientHeaderValue() {
    return CLIENT_NAME + "/" + Version.VERSION;
  }

  static String newIdempotencyKey() {
    return "cvs-java-" + UUID.randomUUID().toString().replace("-", "");
  }

  static boolean isRetryableStatus(int status) {
    return status == 408 || status == 429 || status == 500 || status == 502 || status == 503
        || status == 504;
  }

  static boolean isSuccess(int status) {
    return status >= 200 && status < 300;
  }

  /** The API's error, or a plain one for answers that did not come from the API. */
  static ApiException errorFromResponse(int status, HttpHeaders headers, byte[] body) {
    String code = null;
    String message = null;
    Map<String, Object> params = Collections.emptyMap();
    Map<String, Object> data =
        body.length == 0
            ? Collections.emptyMap()
            : Json.parseObject(new String(body, StandardCharsets.UTF_8));
    Object error = data.get("error");
    if (error instanceof Map) {
      Map<String, Object> details = Json.asObject(error);
      code = Values.string(details, "code");
      message = Values.string(details, "message");
      params = Values.params(details.get("params"));
    } else if (error instanceof String) {
      code = (String) error;
      params = Values.params(data.get("params"));
    }
    if (message == null) {
      message = code != null ? FALLBACK_MESSAGES.get(code) : null;
    }
    if (message == null) {
      String reason = REASONS.get(status);
      message =
          "The Converter Studio API answered " + status + (reason != null ? " " + reason : "") + ".";
    }
    switch (status) {
      case 400:
        return new BadRequestException(message, status, code, params, headers);
      case 401:
        return new AuthenticationException(message, status, code, params, headers);
      case 402:
        return new InsufficientCreditsException(message, status, code, params, headers);
      case 403:
        return new PermissionDeniedException(message, status, code, params, headers);
      case 404:
        return new NotFoundException(message, status, code, params, headers);
      case 409:
        return new ConflictException(message, status, code, params, headers);
      case 410:
        return new GoneException(message, status, code, params, headers);
      case 413:
        return new FileTooLargeException(message, status, code, params, headers);
      case 422:
        return new UnprocessableException(message, status, code, params, headers);
      case 429:
        return new RateLimitException(message, status, code, params, headers, retryAfter(headers));
      default:
        if (status >= 500) {
          return new ServerException(message, status, code, params, headers);
        }
        return new ApiException(message, status, code, params, headers);
    }
  }

  /** {@code Retry-After} (seconds or an HTTP date), when the answer has one. */
  static Duration retryAfter(HttpHeaders headers) {
    String value = headers.firstValue("retry-after").orElse("").trim();
    if (value.isEmpty()) {
      return null;
    }
    try {
      double seconds = Double.parseDouble(value);
      if (Double.isNaN(seconds) || Double.isInfinite(seconds)) {
        return null;
      }
      return Duration.ofMillis((long) (Math.max(0, seconds) * 1000));
    } catch (NumberFormatException e) {
      // An HTTP date.
    }
    try {
      ZonedDateTime when = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME);
      Duration left = Duration.between(ZonedDateTime.now(when.getZone()), when);
      return left.isNegative() ? Duration.ZERO : left;
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  /**
   * The pause before retry {@code attempt} (0-based): the server's {@code Retry-After} (at most a
   * minute), or an exponential back-off with jitter (0.5 s, 1 s, 2 s... up to 8 s, each 50 to 100
   * percent of that).
   */
  static Duration retryDelay(int attempt, Duration retryAfter) {
    if (retryAfter != null) {
      return retryAfter.compareTo(Duration.ofMinutes(1)) > 0 ? Duration.ofMinutes(1) : retryAfter;
    }
    double base = Math.min(0.5 * Math.pow(2, attempt), 8.0);
    double seconds = base * (0.5 + ThreadLocalRandom.current().nextDouble() / 2);
    return Duration.ofMillis((long) (seconds * 1000));
  }

  /** The next pause between status answers that came back early: 1 s, doubling to 10 s. */
  static Duration pollBackoff(Duration previous) {
    if (previous.isZero() || previous.isNegative()) {
      return Duration.ofSeconds(1);
    }
    Duration doubled = previous.multipliedBy(2);
    return doubled.compareTo(Duration.ofSeconds(10)) > 0 ? Duration.ofSeconds(10) : doubled;
  }

  /** How long the API may hold the next status request: up to 25 s, within what is left. */
  static int pollSeconds(Duration remaining) {
    long seconds = remaining.getSeconds();
    return (int) Math.max(1, Math.min(LONG_POLL_SECONDS, seconds));
  }

  /** A transport error in words, naming only the host (links carry tokens). */
  static ApiConnectionException connectionError(IOException error, URI uri) {
    String host = uri.getHost() != null ? uri.getHost() : "the API";
    if (error instanceof HttpTimeoutException) {
      return new ApiTimeoutException("The request to " + host + " timed out.", error);
    }
    return new ApiConnectionException("Could not reach " + host + ": " + reason(error), error);
  }

  static String reason(Throwable error) {
    Throwable current = error;
    while (current != null) {
      String message = current.getMessage();
      if (message != null && !message.trim().isEmpty()) {
        return TOKEN.matcher(message).replaceAll("$1...");
      }
      current = current.getCause();
    }
    return error.getClass().getSimpleName();
  }

  static boolean isRetryable(IOException error) {
    return !(error instanceof javax.net.ssl.SSLHandshakeException);
  }

  static String query(Map<String, String> params) {
    if (params == null || params.isEmpty()) {
      return "";
    }
    StringBuilder out = new StringBuilder("?");
    for (Map.Entry<String, String> entry : params.entrySet()) {
      if (out.length() > 1) {
        out.append('&');
      }
      out.append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8))
          .append('=')
          .append(URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8));
    }
    return out.toString();
  }

  static String conversionPath(String conversionId) {
    if (conversionId == null || conversionId.isEmpty()) {
      throw new IllegalArgumentException("A conversion id is needed");
    }
    return "/v1/conversions/" + URLEncoder.encode(conversionId, StandardCharsets.UTF_8);
  }

  /** A name to save a result under: its last part only, without control characters. */
  static String safeFileName(String name, String fallback) {
    String candidate = name == null ? "" : name.replace('\\', '/');
    int slash = candidate.lastIndexOf('/');
    if (slash >= 0) {
      candidate = candidate.substring(slash + 1);
    }
    candidate = UNSAFE_NAME.matcher(candidate).replaceAll("_").trim();
    int start = 0;
    int end = candidate.length();
    while (start < end && candidate.charAt(start) == '.') {
      start++;
    }
    while (end > start && candidate.charAt(end - 1) == '.') {
      end--;
    }
    candidate = candidate.substring(start, end).trim();
    return candidate.isEmpty() ? fallback : candidate;
  }

  /** {@code path}, or with {@code -1}, {@code -2}... before its extension when it is taken. */
  static Path freePath(Path path, boolean overwrite) {
    if (overwrite || !Files.exists(path)) {
      return path;
    }
    String name = path.getFileName().toString();
    String suffix;
    if (name.toLowerCase(Locale.ROOT).endsWith(".tar.gz") && name.length() > 7) {
      suffix = name.substring(name.length() - 7);
    } else {
      int dot = name.lastIndexOf('.');
      suffix = dot > 0 ? name.substring(dot) : "";
    }
    String stem = name.substring(0, name.length() - suffix.length());
    for (int n = 1; n < 10_000; n++) {
      Path candidate = path.resolveSibling(stem + "-" + n + suffix);
      if (!Files.exists(candidate)) {
        return candidate;
      }
    }
    throw new UncheckedIOException(new IOException("No free name for " + path));
  }

  static Path temporaryPath(Path target) {
    String random = UUID.randomUUID().toString().substring(0, 8);
    return target.resolveSibling("." + target.getFileName() + "." + random + ".part");
  }

  /** {@code [offset, length]} of each part; one empty part for an empty file. */
  static List<long[]> partRanges(long size, long partBytes) {
    List<long[]> ranges = new ArrayList<>();
    if (size <= partBytes) {
      ranges.add(new long[] {0, size});
      return ranges;
    }
    for (long offset = 0; offset < size; offset += partBytes) {
      ranges.add(new long[] {offset, Math.min(partBytes, size - offset)});
    }
    return ranges;
  }

  /** Time for one part: the client's timeout, plus what the slowest accepted speed needs. */
  static Duration partTimeout(Duration timeout, long length) {
    return timeout.plusSeconds(length / SLOWEST_UPLOAD_BYTES_PER_SECOND);
  }

  /** A file to upload, readable from any offset so a part can be sent again. */
  abstract static class FileSource implements Closeable {
    final String name;
    final long size;

    FileSource(String name, long size) {
      this.name = name;
      this.size = size;
    }

    /** A new stream of the file from {@code offset}; the caller closes it. */
    abstract InputStream open(long offset) throws IOException;

    @Override
    public void close() throws IOException {}
  }

  static FileSource fileSource(Path path) {
    if (!Files.isRegularFile(path)) {
      throw new UncheckedIOException(new NoSuchFileException(path.toString(), null, "no such file"));
    }
    long size;
    try {
      size = Files.size(path);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return new FileSource(path.getFileName().toString(), size) {
      @Override
      InputStream open(long offset) throws IOException {
        FileChannel channel = FileChannel.open(path, StandardOpenOption.READ);
        channel.position(offset);
        return Channels.newInputStream(channel);
      }
    };
  }

  static FileSource fileSource(byte[] data, String fileName) {
    String name = requireName(fileName);
    byte[] copy = data.clone();
    return new FileSource(name, copy.length) {
      @Override
      InputStream open(long offset) {
        return new ByteArrayInputStream(copy, (int) offset, copy.length - (int) offset);
      }
    };
  }

  /** A stream is read once: kept in memory up to {@link #SPOOL_BYTES}, then in a temporary file. */
  static FileSource fileSource(InputStream in, String fileName) {
    String name = requireName(fileName);
    try {
      ByteArrayOutputStream memory = new ByteArrayOutputStream();
      byte[] buffer = new byte[64 * 1024];
      int read;
      while (memory.size() <= SPOOL_BYTES && (read = in.read(buffer)) != -1) {
        memory.write(buffer, 0, read);
      }
      if (memory.size() <= SPOOL_BYTES) {
        return fileSource(memory.toByteArray(), name);
      }
      Path spool = Files.createTempFile("converter-studio-", ".upload");
      try {
        try (java.io.OutputStream out = Files.newOutputStream(spool)) {
          memory.writeTo(out);
          in.transferTo(out);
        }
        long size = Files.size(spool);
        return new FileSource(name, size) {
          @Override
          InputStream open(long offset) throws IOException {
            FileChannel channel = FileChannel.open(spool, StandardOpenOption.READ);
            channel.position(offset);
            return Channels.newInputStream(channel);
          }

          @Override
          public void close() throws IOException {
            Files.deleteIfExists(spool);
          }
        };
      } catch (IOException | RuntimeException e) {
        Files.deleteIfExists(spool);
        throw e;
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static String requireName(String fileName) {
    if (fileName == null || fileName.trim().isEmpty()) {
      throw new IllegalArgumentException(
          "A file name is needed with bytes or a stream (for example \"photo.heic\"): Converter"
              + " Studio reads the format from the name and the bytes");
    }
    return fileName;
  }

  /** {@code length} bytes of a stream at most; closing it closes the stream. */
  static final class LimitedInputStream extends FilterInputStream {
    private long left;

    LimitedInputStream(InputStream in, long length) {
      super(in);
      this.left = length;
    }

    @Override
    public int read() throws IOException {
      if (left <= 0) {
        return -1;
      }
      int b = super.read();
      if (b >= 0) {
        left--;
      }
      return b;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
      if (left <= 0) {
        return -1;
      }
      int n = super.read(buffer, offset, (int) Math.min(length, left));
      if (n > 0) {
        left -= n;
      }
      return n;
    }

    @Override
    public long skip(long n) throws IOException {
      long skipped = super.skip(Math.min(n, left));
      left -= skipped;
      return skipped;
    }

    @Override
    public int available() throws IOException {
      return (int) Math.min(super.available(), left);
    }

    @Override
    public boolean markSupported() {
      return false;
    }
  }

  /** Thrown when a download's connection breaks while its body is read. */
  static final class BrokenDownloadException extends IOException {
    private static final long serialVersionUID = 1L;

    BrokenDownloadException(String message, IOException cause) {
      super(message, cause);
    }
  }

  /** A download's body: a read that fails says which host it came from, without the link. */
  static final class DownloadStream extends FilterInputStream {
    private final String host;

    DownloadStream(InputStream in, String host) {
      super(in);
      this.host = host;
    }

    private BrokenDownloadException broken(IOException e) {
      return new BrokenDownloadException(
          "The download from " + host + " broke off: " + reason(e), e);
    }

    @Override
    public int read() throws IOException {
      try {
        return super.read();
      } catch (IOException e) {
        throw broken(e);
      }
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
      try {
        return super.read(buffer, offset, length);
      } catch (IOException e) {
        throw broken(e);
      }
    }
  }
}
