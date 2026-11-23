package studio.converter;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * A client for the <a href="https://converter.studio/developers">Converter Studio API</a>.
 *
 * <pre>{@code
 * ConverterStudio client = ConverterStudio.create(); // reads CONVERTER_STUDIO_API_KEY
 * Conversion conversion = client.convert(Path.of("IMG_1234.HEIC"), "jpg");
 * Path saved = client.download(conversion, Path.of("photos")); // photos/IMG_1234.jpg
 * }</pre>
 *
 * <p>{@code convert} uploads the file (in parts when it is large), starts the conversion and waits
 * until it is done. Each step is also a method of its own: {@link #upload(Path)}, {@link
 * #createConversion(ConversionRequest)}, {@link #getConversion(String, int)}, {@link
 * #waitFor(Conversion)}, {@link #confirm(Conversion)}.
 *
 * <p>Requests that fail on the network or with 408, 429 or 5xx are sent again (twice by default,
 * with a back-off and the API's {@code Retry-After}). A conversion is created with an {@code
 * Idempotency-Key}, so a retry is answered with the first conversion and never charged twice.
 * Errors are thrown as {@link ConverterStudioException}s that carry the API's code and message.
 *
 * <p>A client is thread-safe; make one and share it. The API key is only sent to the API's
 * address, never to upload or download links (they carry their own tokens). The methods ending in
 * {@code Async} run the same work on the client's {@linkplain Builder#executor(Executor) executor}
 * and return a {@link CompletableFuture}.
 */
public final class ConverterStudio implements AutoCloseable {
  /** The API's address unless the builder or {@value #BASE_URL_ENV} says otherwise. */
  public static final String DEFAULT_BASE_URL = "https://converter.studio/api";

  /** The environment variable the API key is read from when the builder is given none. */
  public static final String API_KEY_ENV = "CONVERTER_STUDIO_API_KEY";

  /** The environment variable another API address is read from (a local test server). */
  public static final String BASE_URL_ENV = "CONVERTER_STUDIO_BASE_URL";

  /** How long one request may take to be answered unless the builder says otherwise. */
  public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(60);

  /** How often a failed request is sent again unless the builder says otherwise. */
  public static final int DEFAULT_MAX_RETRIES = 2;

  /** This library's version, as sent in the {@code X-Converter-Studio-Client} header. */
  public static final String VERSION = Version.VERSION;

  private final String apiKey;
  private final String baseUrl;
  private final Duration timeout;
  private final int maxRetries;
  private final HttpClient http;
  private final boolean ownsHttp;
  private final Executor givenExecutor;
  private final Sleeper sleeper;
  private final LongSupplier clock;
  private final Object executorLock = new Object();
  private ExecutorService ownedExecutor;
  private volatile boolean closed;

  private ConverterStudio(Builder builder) {
    if (builder.maxRetries < 0) {
      throw new IllegalArgumentException("maxRetries must be 0 or more");
    }
    String key = builder.apiKey != null ? builder.apiKey : builder.environment.apply(API_KEY_ENV);
    key = key == null ? "" : key.trim();
    this.apiKey = key.isEmpty() ? null : key;
    this.baseUrl =
        checkBaseUrl(
            builder.baseUrl != null ? builder.baseUrl : builder.environment.apply(BASE_URL_ENV));
    this.timeout = builder.timeout;
    this.maxRetries = builder.maxRetries;
    this.ownsHttp = builder.httpClient == null;
    this.http =
        builder.httpClient != null
            ? builder.httpClient
            : HttpClient.newBuilder()
                .connectTimeout(builder.timeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    this.givenExecutor = builder.executor;
    this.sleeper = builder.sleeper;
    this.clock = builder.clock;
  }

  /**
   * A client with the defaults: the API key from {@value #API_KEY_ENV}, the address from {@value
   * #BASE_URL_ENV} or {@value #DEFAULT_BASE_URL}.
   *
   * @return a new client
   */
  public static ConverterStudio create() {
    return builder().build();
  }

  /**
   * Starts configuring a client.
   *
   * @return a builder with the defaults
   */
  public static Builder builder() {
    return new Builder();
  }

  /**
   * The API's address this client talks to.
   *
   * @return the address, without a trailing slash
   */
  public String baseUrl() {
    return baseUrl;
  }

  @Override
  public String toString() {
    return "ConverterStudio[baseUrl=" + baseUrl + "]";
  }

  // The API

  /**
   * The formats the API reads and what each converts to right now. No API key is needed.
   *
   * @return every format, by category
   * @throws ApiException when the API answers with an error
   * @throws ApiConnectionException when the API cannot be reached
   */
  public List<Format> formats() {
    return formats(null);
  }

  /**
   * One format the API reads, and what it converts to right now. No API key is needed.
   *
   * @param from a format id or extension, such as {@code "heic"}; {@code null} for all
   * @return the format (one item), or every format for {@code null}
   * @throws BadRequestException when the API does not know the format
   * @throws ApiConnectionException when the API cannot be reached
   */
  public List<Format> formats(String from) {
    Map<String, String> query = new LinkedHashMap<>();
    if (from != null) {
      query.put("from", Settings.format(from));
    }
    Map<String, Object> body =
        json(send("GET", "/v1/formats", query, null, Collections.emptyMap(), apiKey != null, null));
    List<Format> formats = new ArrayList<>();
    for (Object item : Json.asList(body.get("formats"))) {
      formats.add(Format.fromApi(Json.asObject(item)));
    }
    return Collections.unmodifiableList(formats);
  }

  /**
   * The API key's account: plan, credits left, limits.
   *
   * @return the account
   * @throws MissingApiKeyException when the client has no API key
   * @throws AuthenticationException when the key does not work
   */
  public Account account() {
    return Account.fromApi(json(api("GET", "/v1/account", null, null, null)));
  }

  /**
   * Opens an upload slot ({@code POST /v1/uploads}). {@link #upload(Path)} does this and sends
   * the file.
   *
   * @param fileName the file's name, such as {@code "scan.pdf"}
   * @param size the file's size in bytes (needed to send it in parts), or 0 when unknown
   * @return the slot
   * @throws FileTooLargeException when the file is larger than the plan allows
   */
  public Upload createUpload(String fileName, long size) {
    if (fileName == null || fileName.trim().isEmpty()) {
      throw new IllegalArgumentException("A file name is needed");
    }
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("fileName", fileName);
    if (size > 0) {
      body.put("size", size);
    }
    return Upload.fromApi(json(api("POST", "/v1/uploads", null, body, null)));
  }

  /**
   * Sends a local file and returns its upload; convert it with {@link
   * #createConversion(ConversionRequest)} ({@code ConversionRequest.fromUpload(upload.id(),
   * ...)}). Files larger than one request carries (95 MB) go in parts.
   *
   * @param file the file
   * @return the upload
   * @throws UncheckedIOException when the file cannot be read
   */
  public Upload upload(Path file) {
    return upload(file, 0);
  }

  /**
   * Sends a local file in parts of at most {@code partSize} bytes.
   *
   * @param file the file
   * @param partSize the largest part in bytes, or 0 for the API's (95 MB)
   * @return the upload
   * @throws UncheckedIOException when the file cannot be read
   */
  public Upload upload(Path file, long partSize) {
    requireKey();
    return upload(ApiSupport.fileSource(Objects.requireNonNull(file, "file")), partSize);
  }

  /**
   * Sends a file's bytes.
   *
   * @param data the file's bytes
   * @param fileName its name, such as {@code "photo.heic"}
   * @return the upload
   */
  public Upload upload(byte[] data, String fileName) {
    requireKey();
    return upload(ApiSupport.fileSource(Objects.requireNonNull(data, "data"), fileName), 0);
  }

  /**
   * Sends a stream's bytes. The stream is read to its end (up to 8 MB in memory, the rest in a
   * temporary file that is deleted afterwards) but not closed.
   *
   * @param in the stream
   * @param fileName the file's name, such as {@code "song.flac"}
   * @return the upload
   * @throws UncheckedIOException when the stream cannot be read
   */
  public Upload upload(InputStream in, String fileName) {
    requireKey();
    return upload(ApiSupport.fileSource(Objects.requireNonNull(in, "in"), fileName), 0);
  }

  /**
   * Starts a conversion ({@code POST /v1/conversions}) and returns it at once, usually still on
   * its way; wait for it with {@link #waitFor(Conversion)}.
   *
   * @param request what to convert and how
   * @return the new conversion, or the first one for a repeated {@code Idempotency-Key} ({@link
   *     Conversion#replayed()})
   * @throws InsufficientCreditsException when the account has too few credits
   * @throws UnprocessableException when the file cannot be converted that way
   * @throws ConflictException when the idempotency key was used for a different request
   * @throws NotFoundException when the upload does not exist (any more)
   */
  public Conversion createConversion(ConversionRequest request) {
    Objects.requireNonNull(request, "request");
    String key =
        request.idempotencyKey() != null
            ? request.idempotencyKey()
            : ApiSupport.newIdempotencyKey();
    HttpResponse<byte[]> response =
        api(
            "POST",
            "/v1/conversions",
            null,
            request.body(),
            Collections.singletonMap("Idempotency-Key", key));
    boolean replayed =
        response.headers().firstValue("idempotent-replayed").orElse("").equalsIgnoreCase("true");
    return Conversion.fromApi(json(response), replayed);
  }

  /**
   * A conversion's state now.
   *
   * @param conversionId the conversion's id
   * @return the conversion
   * @throws NotFoundException when the account has no such conversion
   */
  public Conversion getConversion(String conversionId) {
    return getConversion(conversionId, 0);
  }

  /**
   * A conversion's state, with the API holding the answer until the conversion is done, failed or
   * waits for a go-ahead, or {@code waitSeconds} have passed.
   *
   * @param conversionId the conversion's id
   * @param waitSeconds 1 to 60 seconds of long polling, or 0 for the state now
   * @return the conversion
   * @throws NotFoundException when the account has no such conversion
   */
  public Conversion getConversion(String conversionId, int waitSeconds) {
    String path = ApiSupport.conversionPath(conversionId);
    if (waitSeconds <= 0) {
      return Conversion.fromApi(json(api("GET", path, null, null, null)), false);
    }
    int seconds = Math.min(waitSeconds, 60);
    Duration longPoll = Duration.ofSeconds(seconds + 30L);
    HttpResponse<byte[]> response =
        send(
            "GET",
            path,
            Collections.singletonMap("wait", Integer.toString(seconds)),
            null,
            Collections.emptyMap(),
            true,
            longPoll.compareTo(timeout) > 0 ? longPoll : timeout);
    return Conversion.fromApi(json(response), false);
  }

  /**
   * Goes ahead with a conversion that costs more than its {@code maxCredits} ({@link
   * ConversionStatus#QUOTED}).
   *
   * @param conversion the quoted conversion
   * @return the conversion, now queued
   * @throws InsufficientCreditsException when the account has too few credits
   */
  public Conversion confirm(Conversion conversion) {
    return confirm(Objects.requireNonNull(conversion, "conversion").id());
  }

  /**
   * Goes ahead with a quoted conversion, by its id.
   *
   * @param conversionId the conversion's id
   * @return the conversion, now queued
   * @throws InsufficientCreditsException when the account has too few credits
   */
  public Conversion confirm(String conversionId) {
    String path = ApiSupport.conversionPath(conversionId) + "/confirm";
    return Conversion.fromApi(json(api("POST", path, null, null, null)), false);
  }

  // Waiting

  /**
   * Waits until the conversion is done, for up to {@link ConvertOptions#DEFAULT_TIMEOUT}.
   *
   * @param conversion the conversion, as {@link #createConversion(ConversionRequest)} returned it
   * @return the done conversion
   * @throws ConversionFailedException when it fails, expires or is canceled
   * @throws ConfirmationRequiredException when it costs more than its {@code maxCredits}
   * @throws ConversionTimeoutException when it is not done in time (it may still finish)
   */
  public Conversion waitFor(Conversion conversion) {
    return waitFor(conversion, ConvertOptions.DEFAULT_TIMEOUT);
  }

  /**
   * Waits until the conversion is done.
   *
   * <p>The API holds each status request until something changes (up to 25 seconds); answers that
   * come back early are followed by a growing pause (1 second, doubling up to 10).
   *
   * @param conversion the conversion
   * @param timeout how long to wait
   * @return the done conversion
   * @throws ConversionFailedException when it fails, expires or is canceled
   * @throws ConfirmationRequiredException when it costs more than its {@code maxCredits}
   * @throws ConversionTimeoutException when it is not done in time (it may still finish)
   */
  public Conversion waitFor(Conversion conversion, Duration timeout) {
    Objects.requireNonNull(conversion, "conversion");
    if (timeout == null || timeout.isNegative()) {
      throw new IllegalArgumentException("timeout must not be negative");
    }
    long deadline = clock.getAsLong() + timeout.toNanos();
    Conversion current = conversion;
    Duration pause = Duration.ZERO;
    while (!isSettled(current)) {
      long remaining = deadline - clock.getAsLong();
      if (remaining <= 0) {
        throw timeoutError(current, timeout);
      }
      int seconds = ApiSupport.pollSeconds(Duration.ofNanos(remaining));
      long started = clock.getAsLong();
      current = getConversion(current.id(), seconds);
      if (current.status().isSettled()) {
        continue;
      }
      if (clock.getAsLong() - started < Duration.ofSeconds(seconds).toNanos() / 2) {
        pause = ApiSupport.pollBackoff(pause);
        long left = Math.max(0, deadline - clock.getAsLong());
        sleep(pause.toNanos() < left ? pause : Duration.ofNanos(left));
      } else {
        pause = Duration.ZERO;
      }
    }
    return current;
  }

  /**
   * Waits until the conversion with this id is done, for up to {@link
   * ConvertOptions#DEFAULT_TIMEOUT}.
   *
   * @param conversionId the conversion's id
   * @return the done conversion
   * @throws ConversionFailedException when it fails, expires or is canceled
   * @throws ConfirmationRequiredException when it costs more than its {@code maxCredits}
   * @throws ConversionTimeoutException when it is not done in time (it may still finish)
   */
  public Conversion waitFor(String conversionId) {
    return waitFor(getConversion(conversionId), ConvertOptions.DEFAULT_TIMEOUT);
  }

  /**
   * Waits until the conversion with this id is done.
   *
   * @param conversionId the conversion's id
   * @param timeout how long to wait
   * @return the done conversion
   * @throws ConversionFailedException when it fails, expires or is canceled
   * @throws ConfirmationRequiredException when it costs more than its {@code maxCredits}
   * @throws ConversionTimeoutException when it is not done in time (it may still finish)
   */
  public Conversion waitFor(String conversionId, Duration timeout) {
    return waitFor(getConversion(conversionId), timeout);
  }

  // Converting

  /**
   * Converts a local file and waits until it is done.
   *
   * @param file the file, such as {@code Path.of("IMG_1234.HEIC")}
   * @param to the target format, such as {@code "jpg"}
   * @return the done conversion; save it with {@link #download(Conversion, Path)}
   * @throws ConversionFailedException when the conversion fails (it is not charged)
   * @throws UnprocessableException when the file cannot be converted to {@code to}
   * @throws UncheckedIOException when the file cannot be read
   */
  public Conversion convert(Path file, String to) {
    return convert(file, to, ConvertOptions.defaults());
  }

  /**
   * Converts a local file with settings, a price limit or a callback.
   *
   * @param file the file
   * @param to the target format
   * @param options the settings and how to wait
   * @return the conversion: done, or just started when {@link ConvertOptions#waitForResult()} is
   *     off
   * @throws ConversionFailedException when the conversion fails (it is not charged)
   * @throws ConfirmationRequiredException when it costs more than {@link
   *     ConvertOptions#maxCredits()}
   * @throws ConversionTimeoutException when it is not done within {@link ConvertOptions#timeout()}
   * @throws UncheckedIOException when the file cannot be read
   */
  public Conversion convert(Path file, String to, ConvertOptions options) {
    Objects.requireNonNull(file, "file");
    String target = Settings.format(to);
    ConvertOptions opts = options != null ? options : ConvertOptions.defaults();
    requireKey();
    return convertSource(ApiSupport.fileSource(file), target, opts);
  }

  /**
   * Converts a file's bytes and waits until it is done.
   *
   * @param data the file's bytes
   * @param fileName its name, such as {@code "report.docx"} (the format is read from the name and
   *     the bytes)
   * @param to the target format
   * @return the done conversion
   * @throws ConversionFailedException when the conversion fails (it is not charged)
   */
  public Conversion convert(byte[] data, String fileName, String to) {
    return convert(data, fileName, to, ConvertOptions.defaults());
  }

  /**
   * Converts a file's bytes with settings, a price limit or a callback.
   *
   * @param data the file's bytes
   * @param fileName its name
   * @param to the target format
   * @param options the settings and how to wait
   * @return the conversion
   * @throws ConversionFailedException when the conversion fails (it is not charged)
   */
  public Conversion convert(byte[] data, String fileName, String to, ConvertOptions options) {
    String target = Settings.format(to);
    ConvertOptions opts = options != null ? options : ConvertOptions.defaults();
    requireKey();
    return convertSource(
        ApiSupport.fileSource(Objects.requireNonNull(data, "data"), fileName), target, opts);
  }

  /**
   * Converts what a stream holds and waits until it is done. The stream is read to its end but
   * not closed.
   *
   * @param in the stream
   * @param fileName the file's name, such as {@code "song.flac"}
   * @param to the target format
   * @return the done conversion
   * @throws ConversionFailedException when the conversion fails (it is not charged)
   * @throws UncheckedIOException when the stream cannot be read
   */
  public Conversion convert(InputStream in, String fileName, String to) {
    return convert(in, fileName, to, ConvertOptions.defaults());
  }

  /**
   * Converts what a stream holds, with settings, a price limit or a callback.
   *
   * @param in the stream
   * @param fileName the file's name
   * @param to the target format
   * @param options the settings and how to wait
   * @return the conversion
   * @throws ConversionFailedException when the conversion fails (it is not charged)
   * @throws UncheckedIOException when the stream cannot be read
   */
  public Conversion convert(InputStream in, String fileName, String to, ConvertOptions options) {
    String target = Settings.format(to);
    ConvertOptions opts = options != null ? options : ConvertOptions.defaults();
    requireKey();
    return convertSource(
        ApiSupport.fileSource(Objects.requireNonNull(in, "in"), fileName), target, opts);
  }

  /**
   * Converts a link's file and waits until it is done. Converter Studio downloads the file itself
   * (a direct link, or a Google Drive, Dropbox or OneDrive share link), so it never passes
   * through this machine.
   *
   * @param url an {@code http://} or {@code https://} link
   * @param to the target format
   * @return the done conversion
   * @throws ConversionFailedException when the file cannot be downloaded or converted
   * @throws BadRequestException when the link is not one Converter Studio can fetch
   */
  public Conversion convertUrl(String url, String to) {
    return convertUrl(url, to, ConvertOptions.defaults());
  }

  /**
   * Converts a link's file with settings, a price limit or a callback.
   *
   * @param url an {@code http://} or {@code https://} link
   * @param to the target format
   * @param options the settings and how to wait
   * @return the conversion
   * @throws ConversionFailedException when the file cannot be downloaded or converted
   * @throws BadRequestException when the link is not one Converter Studio can fetch
   */
  public Conversion convertUrl(String url, String to, ConvertOptions options) {
    ConvertOptions opts = options != null ? options : ConvertOptions.defaults();
    Conversion created = createConversion(opts.request(Settings.format(to), url, null));
    return opts.waitForResult() ? waitFor(created, opts.timeout()) : created;
  }

  private Conversion convertSource(ApiSupport.FileSource source, String to, ConvertOptions opts) {
    Upload upload = upload(source, opts.partSize());
    Conversion created = createConversion(opts.request(to, null, upload.id()));
    return opts.waitForResult() ? waitFor(created, opts.timeout()) : created;
  }

  // Results

  /**
   * Opens the result for reading, as it arrives (nothing is kept in memory). Close the stream
   * when done. A connection that breaks while reading throws an {@link IOException}.
   *
   * @param conversion a done conversion
   * @return the result's bytes
   * @throws ConversionFailedException when the conversion failed, expired or was canceled
   * @throws ConverterStudioException when it is not done yet
   * @throws GoneException when the result has been deleted
   */
  public InputStream openDownload(Conversion conversion) {
    Conversion done = ready(conversion);
    URI uri = uri(done.downloadUrl());
    for (int hop = 0; ; hop++) {
      HttpRequest request = transferRequest(uri).GET().build();
      HttpResponse<InputStream> response;
      try {
        response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
      } catch (IOException e) {
        throw ApiSupport.connectionError(e, uri);
      } catch (InterruptedException e) {
        throw interrupted(e);
      }
      int status = response.statusCode();
      if (ApiSupport.isSuccess(status)) {
        return new ApiSupport.DownloadStream(response.body(), uri.getHost());
      }
      byte[] body = readSome(response.body());
      String location = response.headers().firstValue("location").orElse(null);
      if (status >= 300 && status < 400 && location != null && hop < 5) {
        uri = uri.resolve(location);
        continue;
      }
      throw ApiSupport.errorFromResponse(status, response.headers(), body);
    }
  }

  /**
   * The result, in memory.
   *
   * @param conversion a done conversion
   * @return the result's bytes
   * @throws ConversionFailedException when the conversion failed, expired or was canceled
   * @throws GoneException when the result has been deleted
   */
  public byte[] downloadBytes(Conversion conversion) {
    Conversion done = ready(conversion);
    for (int attempt = 0; ; attempt++) {
      try (InputStream in = openDownload(done)) {
        return in.readAllBytes();
      } catch (ApiSupport.BrokenDownloadException e) {
        if (attempt >= maxRetries) {
          throw new ApiConnectionException(e.getMessage(), e);
        }
      } catch (ApiConnectionException e) {
        if (attempt >= maxRetries) {
          throw e;
        }
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      sleep(ApiSupport.retryDelay(attempt, null));
    }
  }

  /**
   * Saves the result. In a folder that exists, it keeps its own name and never replaces a file:
   * it gets {@code -1}, {@code -2}... before its extension. Any other path is the file to write
   * (its folders are made), which must not exist yet. The file appears only once it is complete.
   *
   * @param conversion a done conversion
   * @param destination a folder that exists, or the file to write
   * @return where the result was saved
   * @throws UncheckedIOException when the file cannot be written, or exists ({@link
   *     FileAlreadyExistsException})
   * @throws ConversionFailedException when the conversion failed, expired or was canceled
   */
  public Path download(Conversion conversion, Path destination) {
    return download(conversion, destination, false);
  }

  /**
   * Saves the result, replacing a file of the same name when {@code overwrite} is {@code true}.
   *
   * @param conversion a done conversion
   * @param destination a folder that exists, or the file to write
   * @param overwrite whether an existing file may be replaced
   * @return where the result was saved
   * @throws UncheckedIOException when the file cannot be written, or exists and {@code overwrite}
   *     is off
   * @throws ConversionFailedException when the conversion failed, expired or was canceled
   */
  public Path download(Conversion conversion, Path destination, boolean overwrite) {
    Objects.requireNonNull(destination, "destination");
    Conversion done = ready(conversion);
    String fallback = done.id() + "." + (done.toFormat() != null ? done.toFormat() : "bin");
    String name = ApiSupport.safeFileName(done.outputName(), fallback);
    boolean exact = !Files.isDirectory(destination);
    Path target = exact ? destination : ApiSupport.freePath(destination.resolve(name), overwrite);
    if (exact && Files.exists(target) && !overwrite) {
      throw new UncheckedIOException(
          new FileAlreadyExistsException(target.toString(), null, "pass overwrite=true"));
    }
    Path parent = target.toAbsolutePath().getParent();
    try {
      Files.createDirectories(parent);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    for (int attempt = 0; ; attempt++) {
      Path temporary = ApiSupport.temporaryPath(target.toAbsolutePath());
      try {
        try (InputStream in = openDownload(done)) {
          Files.copy(in, temporary);
        }
        move(temporary, target, overwrite);
        return target;
      } catch (ApiSupport.BrokenDownloadException | ApiConnectionException e) {
        deleteQuietly(temporary);
        if (attempt >= maxRetries) {
          throw e instanceof ApiConnectionException
              ? (ApiConnectionException) e
              : new ApiConnectionException(e.getMessage(), e);
        }
      } catch (IOException e) {
        deleteQuietly(temporary);
        throw new UncheckedIOException(e);
      } catch (RuntimeException | Error e) {
        deleteQuietly(temporary);
        throw e;
      }
      sleep(ApiSupport.retryDelay(attempt, null));
    }
  }

  // CompletableFuture variants

  /**
   * {@link #convert(Path, String, ConvertOptions)} on the client's executor.
   *
   * @param file the file
   * @param to the target format
   * @param options the settings and how to wait, or {@code null} for the defaults
   * @return the conversion, or an exception of {@code convert}'s
   */
  public CompletableFuture<Conversion> convertAsync(Path file, String to, ConvertOptions options) {
    return async(() -> convert(file, to, options));
  }

  /**
   * {@link #convertUrl(String, String, ConvertOptions)} on the client's executor.
   *
   * @param url an {@code http://} or {@code https://} link
   * @param to the target format
   * @param options the settings and how to wait, or {@code null} for the defaults
   * @return the conversion, or an exception of {@code convertUrl}'s
   */
  public CompletableFuture<Conversion> convertUrlAsync(
      String url, String to, ConvertOptions options) {
    return async(() -> convertUrl(url, to, options));
  }

  /**
   * {@link #waitFor(Conversion, Duration)} on the client's executor.
   *
   * @param conversion the conversion
   * @param timeout how long to wait
   * @return the done conversion, or an exception of {@code waitFor}'s
   */
  public CompletableFuture<Conversion> waitForAsync(Conversion conversion, Duration timeout) {
    return async(() -> waitFor(conversion, timeout));
  }

  /**
   * {@link #download(Conversion, Path)} on the client's executor.
   *
   * @param conversion a done conversion
   * @param destination a folder that exists, or the file to write
   * @return where the result was saved, or an exception of {@code download}'s
   */
  public CompletableFuture<Path> downloadAsync(Conversion conversion, Path destination) {
    return async(() -> download(conversion, destination));
  }

  /**
   * Releases what the client made itself: its executor for the {@code Async} methods and, on Java
   * 21 and later, its HTTP client (an orderly shutdown that does not wait for open downloads). An
   * {@link HttpClient} or {@link Executor} given to the builder is left as it is.
   */
  @Override
  public void close() {
    closed = true;
    synchronized (executorLock) {
      if (ownedExecutor != null) {
        ownedExecutor.shutdown();
      }
    }
    if (ownsHttp) {
      try {
        // HttpClient.shutdown() came in Java 21; earlier HTTP clients are released when unused.
        HttpClient.class.getMethod("shutdown").invoke(http);
      } catch (ReflectiveOperationException | RuntimeException ignored) {
        // Nothing to release on this Java.
      }
    }
  }

  // Internals

  private static String checkBaseUrl(String value) {
    String url = value == null || value.trim().isEmpty() ? DEFAULT_BASE_URL : value.trim();
    while (url.endsWith("/")) {
      url = url.substring(0, url.length() - 1);
    }
    URI uri;
    try {
      uri = new URI(url);
    } catch (URISyntaxException e) {
      throw new IllegalArgumentException("baseUrl is not a valid address: " + url, e);
    }
    String scheme = uri.getScheme();
    if (scheme == null
        || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
        || uri.getHost() == null) {
      throw new IllegalArgumentException(
          "baseUrl must be an http:// or https:// address, not " + url);
    }
    if (uri.getRawQuery() != null || uri.getRawFragment() != null || uri.getRawUserInfo() != null) {
      throw new IllegalArgumentException(
          "baseUrl must not hold a query, a fragment, a user name or a password");
    }
    return url;
  }

  private void requireKey() {
    if (apiKey == null) {
      throw new MissingApiKeyException(
          "No API key: pass one to ConverterStudio.builder().apiKey(...) or set "
              + API_KEY_ENV
              + ". Create a key on your account page at"
              + " https://converter.studio/account#api-keys.");
    }
  }

  private HttpResponse<byte[]> api(
      String method,
      String path,
      Map<String, String> query,
      Object body,
      Map<String, String> headers) {
    return send(
        method,
        path,
        query,
        body,
        headers != null ? headers : Collections.emptyMap(),
        true,
        null);
  }

  private HttpResponse<byte[]> send(
      String method,
      String path,
      Map<String, String> query,
      Object body,
      Map<String, String> headers,
      boolean auth,
      Duration requestTimeout) {
    if (auth) {
      requireKey();
    }
    URI uri = uri(baseUrl + path + ApiSupport.query(query));
    String json = body != null ? Json.write(body) : null;
    for (int attempt = 0; ; attempt++) {
      boolean last = attempt >= maxRetries;
      HttpRequest.Builder request =
          HttpRequest.newBuilder(uri)
              .timeout(requestTimeout != null ? requestTimeout : timeout)
              .header(ApiSupport.CLIENT_HEADER, ApiSupport.clientHeaderValue())
              .header("User-Agent", ApiSupport.userAgent())
              .header("Accept", "application/json");
      if (auth) {
        request.header("Authorization", "Bearer " + apiKey);
      }
      for (Map.Entry<String, String> header : headers.entrySet()) {
        request.header(header.getKey(), header.getValue());
      }
      if (json != null) {
        request
            .header("Content-Type", "application/json")
            .method(method, HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
      } else {
        request.method(method, HttpRequest.BodyPublishers.noBody());
      }
      HttpResponse<byte[]> response;
      try {
        response = http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
      } catch (IOException e) {
        if (last || !ApiSupport.isRetryable(e)) {
          throw ApiSupport.connectionError(e, uri);
        }
        sleep(ApiSupport.retryDelay(attempt, null));
        continue;
      } catch (InterruptedException e) {
        throw interrupted(e);
      }
      int status = response.statusCode();
      if (ApiSupport.isSuccess(status)) {
        return response;
      }
      if (last || !ApiSupport.isRetryableStatus(status)) {
        throw ApiSupport.errorFromResponse(status, response.headers(), response.body());
      }
      sleep(ApiSupport.retryDelay(attempt, ApiSupport.retryAfter(response.headers())));
    }
  }

  private Upload upload(ApiSupport.FileSource source, long partSize) {
    try (ApiSupport.FileSource file = source) {
      Upload slot = createUpload(file.name, file.size);
      long limit =
          slot.partBytes() != null && slot.partBytes() > 0
              ? slot.partBytes()
              : ApiSupport.DEFAULT_PART_BYTES;
      long partBytes = partSize > 0 ? Math.min(partSize, limit) : limit;
      List<long[]> ranges = ApiSupport.partRanges(file.size, partBytes);
      for (long[] range : ranges) {
        sendPart(slot, file, range[0], range[1], ranges.size() > 1);
      }
      return slot;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private void sendPart(
      Upload slot, ApiSupport.FileSource source, long offset, long length, boolean inParts) {
    URI uri = uri(slot.uploadUrl());
    for (int attempt = 0; ; attempt++) {
      boolean last = attempt >= maxRetries;
      List<InputStream> opened = Collections.synchronizedList(new ArrayList<>());
      HttpRequest.BodyPublisher stream =
          HttpRequest.BodyPublishers.ofInputStream(
              () -> {
                try {
                  InputStream in = new ApiSupport.LimitedInputStream(source.open(offset), length);
                  opened.add(in);
                  return in;
                } catch (IOException e) {
                  throw new UncheckedIOException(e);
                }
              });
      HttpRequest.Builder request =
          transferRequest(uri)
              .timeout(ApiSupport.partTimeout(timeout, length))
              .header("Content-Type", "application/octet-stream")
              .PUT(HttpRequest.BodyPublishers.fromPublisher(stream, length));
      if (inParts) {
        request.header("Upload-Offset", Long.toString(offset));
      }
      HttpResponse<byte[]> response;
      try {
        response = http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
      } catch (UncheckedIOException e) {
        throw e;
      } catch (IOException e) {
        if (e.getCause() instanceof UncheckedIOException) {
          throw (UncheckedIOException) e.getCause();
        }
        if (last || !ApiSupport.isRetryable(e)) {
          throw ApiSupport.connectionError(e, uri);
        }
        sleep(ApiSupport.retryDelay(attempt, null));
        continue;
      } catch (InterruptedException e) {
        throw interrupted(e);
      } finally {
        closeAll(opened);
      }
      int status = response.statusCode();
      if (ApiSupport.isSuccess(status)) {
        return;
      }
      ApiException error =
          ApiSupport.errorFromResponse(status, response.headers(), response.body());
      // The slot is gone once its last part is in: an earlier attempt got there.
      if (attempt > 0 && error instanceof NotFoundException) {
        return;
      }
      if (last || !ApiSupport.isRetryableStatus(status)) {
        throw error;
      }
      sleep(ApiSupport.retryDelay(attempt, ApiSupport.retryAfter(response.headers())));
    }
  }

  /** A request to an upload or download link: the client's headers, never the API key. */
  private HttpRequest.Builder transferRequest(URI uri) {
    return HttpRequest.newBuilder(uri)
        .timeout(timeout)
        .header(ApiSupport.CLIENT_HEADER, ApiSupport.clientHeaderValue())
        .header("User-Agent", ApiSupport.userAgent());
  }

  private Conversion ready(Conversion conversion) {
    Objects.requireNonNull(conversion, "conversion");
    if (conversion.isDone() && conversion.downloadUrl() != null) {
      return conversion;
    }
    if (conversion.isFinished()) {
      throw new ConversionFailedException(conversion);
    }
    if (conversion.needsConfirmation()) {
      throw new ConfirmationRequiredException(conversion);
    }
    throw new ConverterStudioException(
        "The conversion is not done yet (it is "
            + conversion.statusText()
            + "); wait for it first with waitFor(...).");
  }

  private static boolean isSettled(Conversion conversion) {
    if (conversion.isDone()) {
      return true;
    }
    if (conversion.isFinished()) {
      throw new ConversionFailedException(conversion);
    }
    if (conversion.needsConfirmation()) {
      throw new ConfirmationRequiredException(conversion);
    }
    return false;
  }

  private static ConversionTimeoutException timeoutError(Conversion conversion, Duration timeout) {
    return new ConversionTimeoutException(
        "The conversion did not finish within "
            + timeout.getSeconds()
            + " seconds (it is "
            + conversion.statusText()
            + "). It may still finish: look it up later by its id, "
            + conversion.id()
            + ".",
        conversion);
  }

  private static void move(Path from, Path to, boolean overwrite) throws IOException {
    if (!overwrite) {
      Files.move(from, to);
      return;
    }
    try {
      Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } catch (AtomicMoveNotSupportedException e) {
      Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
    }
  }

  private static void deleteQuietly(Path path) {
    try {
      Files.deleteIfExists(path);
    } catch (IOException ignored) {
      // A temporary file left behind is harmless.
    }
  }

  private static void closeAll(List<InputStream> streams) {
    synchronized (streams) {
      for (InputStream in : streams) {
        try {
          in.close();
        } catch (IOException ignored) {
          // Already closed by the HTTP client.
        }
      }
    }
  }

  private static byte[] readSome(InputStream in) {
    try (InputStream body = in) {
      return new ApiSupport.LimitedInputStream(body, 64 * 1024).readAllBytes();
    } catch (IOException e) {
      return new byte[0];
    }
  }

  private static URI uri(String value) {
    try {
      return new URI(value);
    } catch (URISyntaxException | NullPointerException e) {
      throw new ConverterStudioException("The API gave a link that is not valid.", e);
    }
  }

  private static Map<String, Object> json(HttpResponse<byte[]> response) {
    return Json.parseObject(new String(response.body(), StandardCharsets.UTF_8));
  }

  private void sleep(Duration duration) {
    if (duration.isZero() || duration.isNegative()) {
      return;
    }
    try {
      sleeper.sleep(duration);
    } catch (InterruptedException e) {
      throw interrupted(e);
    }
  }

  private static ConverterStudioException interrupted(InterruptedException e) {
    Thread.currentThread().interrupt();
    return new ConverterStudioException("Interrupted while talking to Converter Studio.", e);
  }

  private <T> CompletableFuture<T> async(Supplier<T> work) {
    return CompletableFuture.supplyAsync(work, executor());
  }

  private Executor executor() {
    if (givenExecutor != null) {
      return givenExecutor;
    }
    synchronized (executorLock) {
      if (closed) {
        throw new IllegalStateException("The client is closed");
      }
      if (ownedExecutor == null) {
        AtomicInteger count = new AtomicInteger();
        ThreadFactory threads =
            work -> {
              Thread thread = new Thread(work, "converter-studio-" + count.incrementAndGet());
              thread.setDaemon(true);
              return thread;
            };
        ownedExecutor = Executors.newCachedThreadPool(threads);
      }
      return ownedExecutor;
    }
  }

  /** Waits; replaced in tests. */
  interface Sleeper {
    void sleep(Duration duration) throws InterruptedException;
  }

  /** Configures a {@link ConverterStudio}. */
  public static final class Builder {
    private String apiKey;
    private String baseUrl;
    private Duration timeout = DEFAULT_TIMEOUT;
    private int maxRetries = DEFAULT_MAX_RETRIES;
    private HttpClient httpClient;
    private Executor executor;
    private Function<String, String> environment = System::getenv;
    private Sleeper sleeper = duration -> Thread.sleep(duration.toMillis());
    private LongSupplier clock = System::nanoTime;

    private Builder() {}

    /**
     * The account's API key ({@code cvs_live_...}). Without one, the key is read from {@value
     * ConverterStudio#API_KEY_ENV}; listing formats needs none.
     *
     * @param apiKey the key; keep it secret
     * @return this builder
     */
    public Builder apiKey(String apiKey) {
      this.apiKey = apiKey;
      return this;
    }

    /**
     * The API's address: {@value ConverterStudio#BASE_URL_ENV} or {@value
     * ConverterStudio#DEFAULT_BASE_URL} when not given.
     *
     * @param baseUrl an {@code http://} or {@code https://} address
     * @return this builder
     */
    public Builder baseUrl(String baseUrl) {
      this.baseUrl = baseUrl;
      return this;
    }

    /**
     * How long one request may take to connect and to be answered ({@link
     * ConverterStudio#DEFAULT_TIMEOUT} by default). Uploads get extra time by their size, and
     * long-polled status requests by how long the API holds them.
     *
     * @param timeout a positive duration
     * @return this builder
     */
    public Builder timeout(Duration timeout) {
      if (timeout == null || timeout.isNegative() || timeout.isZero()) {
        throw new IllegalArgumentException("timeout must be positive");
      }
      this.timeout = timeout;
      return this;
    }

    /**
     * How often a request is sent again after a network error or a 408, 429 or 5xx answer
     * ({@link ConverterStudio#DEFAULT_MAX_RETRIES} by default).
     *
     * @param maxRetries 0 or more
     * @return this builder
     */
    public Builder maxRetries(int maxRetries) {
      this.maxRetries = maxRetries;
      return this;
    }

    /**
     * Your own HTTP client (a proxy, certificates, an executor). It is not closed by {@link
     * ConverterStudio#close()}. Give it {@code followRedirects(Redirect.NEVER)} (the default):
     * the client follows download redirects itself, without the API key.
     *
     * @param httpClient the client
     * @return this builder
     */
    public Builder httpClient(HttpClient httpClient) {
      this.httpClient = Objects.requireNonNull(httpClient, "httpClient");
      return this;
    }

    /**
     * Where the {@code Async} methods run (a virtual-thread executor on Java 21, say). By
     * default the client starts its own threads when first needed, and stops them on {@link
     * ConverterStudio#close()}.
     *
     * @param executor the executor; not shut down by the client
     * @return this builder
     */
    public Builder executor(Executor executor) {
      this.executor = Objects.requireNonNull(executor, "executor");
      return this;
    }

    Builder environment(Function<String, String> environment) {
      this.environment = environment;
      return this;
    }

    Builder sleeper(Sleeper sleeper) {
      this.sleeper = sleeper;
      return this;
    }

    Builder clock(LongSupplier clock) {
      this.clock = clock;
      return this;
    }

    /**
     * Makes the client.
     *
     * @return the client
     * @throws IllegalArgumentException when the base URL or another setting is not valid
     */
    public ConverterStudio build() {
      return new ConverterStudio(this);
    }
  }
}
