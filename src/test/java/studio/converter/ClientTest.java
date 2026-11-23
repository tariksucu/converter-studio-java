package studio.converter;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.ServerSocket;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ClientTest {
  private StubApi api;
  private FakeClock clock;
  private ConverterStudio client;
  @TempDir Path tmp;

  @BeforeEach
  void start() throws IOException {
    api = new StubApi();
    clock = new FakeClock();
    client = clock.install(api.client()).build();
  }

  @AfterEach
  void stop() {
    client.close();
    api.close();
  }

  private Path file(String name, byte[] data) throws IOException {
    Path path = tmp.resolve(name);
    Files.write(path, data);
    return path;
  }

  private static byte[] bytes(int size) {
    byte[] data = new byte[size];
    new Random(size).nextBytes(data);
    return data;
  }

  @Test
  void everyRequestNamesTheClientAndOnlyApiRequestsCarryTheKey() throws IOException {
    Conversion done = client.convert(file("IMG_1.HEIC", bytes(100)), "jpg");
    client.downloadBytes(done);
    assertFalse(api.requests.isEmpty());
    for (StubApi.Recorded request : api.requests) {
      assertEquals("java/" + ConverterStudio.VERSION, request.header("x-converter-studio-client"));
      assertTrue(request.header("user-agent").startsWith("converter-studio-java/"));
      boolean transfer =
          request.path.startsWith("/api/v1/uploads/") || request.path.startsWith("/api/jobs/");
      assertEquals(
          transfer ? null : "Bearer " + StubApi.KEY,
          request.header("authorization"),
          request.method + " " + request.path);
    }
    assertEquals("1.0.0", ConverterStudio.VERSION);
  }

  @Test
  void formatsNeedNoKey() {
    ConverterStudio anonymous = api.client().apiKey(null).build();
    List<Format> formats = anonymous.formats();
    assertEquals(2, formats.size());
    assertEquals(Arrays.asList("jpg", "png"), formats.get(0).targets());
    assertEquals(Arrays.asList("heic", "heif"), formats.get(0).extensions());
    assertEquals("image", formats.get(0).category());
    List<Format> heic = anonymous.formats(".HEIC");
    assertEquals(1, heic.size());
    assertEquals("heic", api.of("GET", "/api/v1/formats").get(1).query.get("from"));
    assertNull(api.requests.get(0).header("authorization"));
  }

  @Test
  void withoutAKeyNothingIsSent() throws IOException {
    ConverterStudio anonymous = api.client().apiKey(null).build();
    Path photo = file("a.heic", bytes(10));
    MissingApiKeyException missing =
        assertThrows(MissingApiKeyException.class, () -> anonymous.convert(photo, "jpg"));
    assertTrue(missing.getMessage().contains(ConverterStudio.API_KEY_ENV));
    InputStream untouched =
        new InputStream() {
          @Override
          public int read() {
            throw new AssertionError("the stream was read without a key");
          }
        };
    assertThrows(
        MissingApiKeyException.class, () -> anonymous.convert(untouched, "song.flac", "mp3"));
    assertThrows(MissingApiKeyException.class, () -> anonymous.upload(untouched, "song.flac"));
    assertThrows(MissingApiKeyException.class, anonymous::account);
    assertThrows(
        MissingApiKeyException.class, () -> anonymous.convertUrl("https://x.test/a.png", "jpg"));
    assertTrue(api.requests.isEmpty());
  }

  @Test
  void theKeyAndAddressComeFromTheEnvironment() {
    Map<String, String> env = new LinkedHashMap<>();
    env.put(ConverterStudio.API_KEY_ENV, "  " + StubApi.KEY + "\n");
    env.put(ConverterStudio.BASE_URL_ENV, api.base + "/");
    ConverterStudio fromEnv = ConverterStudio.builder().environment(env::get).build();
    assertEquals(api.base, fromEnv.baseUrl());
    assertEquals("pro", fromEnv.account().plan());
    ConverterStudio defaults = ConverterStudio.builder().environment(name -> null).build();
    assertEquals(ConverterStudio.DEFAULT_BASE_URL, defaults.baseUrl());
    assertFalse(defaults.toString().contains("cvs_"));
  }

  @Test
  void aWrongKeyThrowsTheApiMessage() {
    ConverterStudio wrong = api.client().apiKey("cvs_live_wrong").build();
    AuthenticationException error = assertThrows(AuthenticationException.class, wrong::account);
    assertEquals(401, error.statusCode());
    assertEquals("invalidApiKey", error.code());
    assertEquals("This API key does not work.", error.getMessage());
    assertTrue(error.headers().isPresent());
    assertEquals(1, api.requests.size(), "a 401 is not retried");
  }

  @Test
  void account() {
    Account account = client.account();
    assertEquals("pro", account.plan());
    assertEquals("dev@example.com", account.email());
    assertTrue(account.allApps());
    assertEquals(1099, account.credits());
    assertEquals(1100, account.allowance().limit());
    assertEquals(1, account.allowance().used());
    assertEquals("month", account.allowance().per());
    assertEquals(0, account.packs());
    assertEquals(1073741824L, account.maxFileBytes());
    assertEquals(7200L, account.maxMediaSeconds());
    assertEquals(1500000L, account.wallet().balanceMicros());
    assertTrue(account.wallet().pays());
    assertEquals("2026-12-22T01:16:48.716Z", account.renewsAt().toString());
  }

  @Test
  void convertAFile() throws IOException {
    byte[] data = bytes(5000);
    Path photo = file("IMG_1234.HEIC", data);
    ConvertOptions options =
        ConvertOptions.builder()
            .option("quality", "high")
            .option("keepMetadata", true)
            .option("maxKb", 300)
            .maxCredits(5)
            .callbackUrl("https://example.com/hook?token=t")
            .build();
    Conversion done = client.convert(photo, "JPG", options);
    assertTrue(done.isDone());
    assertEquals("IMG_1234.jpg", done.outputName());
    assertEquals(1, done.credits());
    assertEquals("heic", done.fromFormat());

    Map<String, Object> upload = api.of("POST", "/api/v1/uploads").get(0).json();
    assertEquals("IMG_1234.HEIC", upload.get("fileName"));
    assertEquals(5000L, upload.get("size"));
    StubApi.Recorded put = api.ofPrefix("PUT", "/api/v1/uploads/").get(0);
    assertNull(put.header("upload-offset"));
    assertEquals("application/octet-stream", put.header("content-type"));
    assertArrayEquals(data, api.received.get(done.id()));

    Map<String, Object> created = api.of("POST", "/api/v1/conversions").get(0).json();
    assertEquals("jpg", created.get("to"));
    assertEquals(done.id(), created.get("uploadId"));
    Map<String, Object> settings = Json.asObject(created.get("options"));
    assertEquals("high", settings.get("quality"));
    assertEquals(Boolean.TRUE, settings.get("keepMetadata"));
    assertEquals(300L, settings.get("maxKb"));
    assertEquals(5L, created.get("maxCredits"));
    assertEquals("https://example.com/hook?token=t", created.get("callbackUrl"));
    assertFalse(created.containsKey("url"));

    List<StubApi.Recorded> polls = api.ofPrefix("GET", "/api/v1/conversions/");
    assertFalse(polls.isEmpty());
    assertEquals("25", polls.get(0).query.get("wait"));
  }

  @Test
  void convertBytesAndStreams() {
    Conversion fromBytes = client.convert(bytes(300), "logo.png", "webp");
    assertEquals("logo.webp", fromBytes.outputName());
    byte[] data = bytes(400);
    Conversion fromStream = client.convert(new ByteArrayInputStream(data), "report.docx", "pdf");
    assertEquals("report.pdf", fromStream.outputName());
    assertArrayEquals(data, api.received.get(fromStream.id()));
    assertThrows(
        IllegalArgumentException.class,
        () -> client.convert(new ByteArrayInputStream(data), " ", "pdf"));
  }

  @Test
  void aLargeStreamIsSpooledToDisk() {
    byte[] data = bytes(ApiSupport.SPOOL_BYTES + 1000);
    Upload upload = client.upload(new ByteArrayInputStream(data), "big.wav");
    Conversion done =
        client.waitFor(client.createConversion(ConversionRequest.fromUpload(upload.id(), "mp3")
            .build()));
    assertArrayEquals(data, api.received.get(done.id()));
  }

  @Test
  void convertALink() {
    Conversion done = client.convertUrl("https://example.com/files/photo.heic", "jpg");
    assertTrue(done.isDone());
    assertTrue(api.of("POST", "/api/v1/uploads").isEmpty());
    Map<String, Object> created = api.of("POST", "/api/v1/conversions").get(0).json();
    assertEquals("https://example.com/files/photo.heic", created.get("url"));
    assertFalse(created.containsKey("uploadId"));
    assertFalse(created.containsKey("maxCredits"));
  }

  @Test
  void withoutWaiting() {
    ConvertOptions noWait = ConvertOptions.builder().waitForResult(false).build();
    Conversion started = client.convertUrl("https://example.com/a.mov", "mp4", noWait);
    assertEquals(ConversionStatus.FETCHING, started.status());
    assertTrue(api.ofPrefix("GET", "/api/v1/conversions/").isEmpty());
    assertTrue(client.waitFor(started.id()).isDone());
  }

  @Test
  void largeFilesGoInParts() throws IOException {
    byte[] data = bytes(25_000);
    Path wav = file("song.wav", data);
    Conversion done = client.convert(wav, "mp3", ConvertOptions.builder().partSize(10_000).build());
    List<StubApi.Recorded> parts = api.ofPrefix("PUT", "/api/v1/uploads/");
    assertEquals(3, parts.size());
    assertEquals("0", parts.get(0).header("upload-offset"));
    assertEquals("10000", parts.get(1).header("upload-offset"));
    assertEquals("20000", parts.get(2).header("upload-offset"));
    assertEquals(5000, parts.get(2).body.length);
    assertArrayEquals(data, api.received.get(done.id()));
  }

  @Test
  void aPartIsSentAgainAfterAFailure() throws IOException {
    byte[] data = bytes(20_000);
    Upload upload = uploadWithFailures(data, StubApi.Answer.error(503, "serverBusy", "Busy."));
    assertEquals(3, api.ofPrefix("PUT", "/api/v1/uploads/").size());
    assertEquals(1, clock.sleeps.size(), "one pause before the part was sent again");
    Conversion done =
        client.waitFor(client.createConversion(ConversionRequest.fromUpload(upload.id(), "mp3")
            .build()));
    assertArrayEquals(data, api.received.get(done.id()));
  }

  @Test
  void aBrokenPartIsSentAgain() throws IOException {
    byte[] data = bytes(20_000);
    Upload upload = uploadWithFailures(data, StubApi.Answer.broken());
    Conversion done =
        client.waitFor(client.createConversion(ConversionRequest.fromUpload(upload.id(), "mp3")
            .build()));
    assertArrayEquals(data, api.received.get(done.id()));
  }

  private Upload uploadWithFailures(byte[] data, StubApi.Answer failure) throws IOException {
    Path wav = file("song.wav", data);
    // The slot's id is known once it is opened: queue the failure for its first part.
    String nextId = String.format("up%08d", 1);
    api.push("/api/v1/uploads/" + nextId, failure);
    return client.upload(wav, 10_000);
  }

  @Test
  void aLastPartWhoseAnswerWasLostCountsAsSent() throws IOException {
    Path photo = file("a.png", bytes(100));
    String id = String.format("up%08d", 1);
    // The part arrives, the answer is lost; the retry finds the slot gone (404).
    api.push(
        "/api/v1/uploads/" + id,
        StubApi.Answer.lostAfterWork(),
        StubApi.Answer.error(404, "notFound", "We couldn't find that conversion."));
    Upload upload = client.upload(photo);
    assertEquals(id, upload.id());
    assertEquals(2, api.ofPrefix("PUT", "/api/v1/uploads/").size());
  }

  @Test
  void networkErrorsAreRetried() {
    api.push("/api/v1/account", StubApi.Answer.broken(), StubApi.Answer.broken());
    assertEquals("pro", client.account().plan());
    assertEquals(3, api.of("GET", "/api/v1/account").size());
    assertEquals(2, clock.sleeps.size());
  }

  @Test
  void aRetriedConversionKeepsItsIdempotencyKey() {
    api.push(
        "/api/v1/conversions",
        StubApi.Answer.lostAfterWork(),
        StubApi.Answer.error(503, "serverBusy", "Busy."));
    Conversion created =
        client.createConversion(ConversionRequest.fromUrl("https://example.com/a.png", "jpg")
            .build());
    List<StubApi.Recorded> posts = api.of("POST", "/api/v1/conversions");
    assertEquals(3, posts.size());
    String key = posts.get(0).header("idempotency-key");
    assertTrue(key.startsWith("cvs-java-"));
    for (StubApi.Recorded post : posts) {
      assertEquals(key, post.header("idempotency-key"));
    }
    // The first attempt made the conversion; the last one is answered with it.
    assertTrue(created.replayed());
    assertEquals(1, api.jobs.size());
  }

  @Test
  void eachCallGetsItsOwnIdempotencyKey() {
    client.createConversion(ConversionRequest.fromUrl("https://example.com/a.png", "jpg").build());
    client.createConversion(ConversionRequest.fromUrl("https://example.com/a.png", "jpg").build());
    List<StubApi.Recorded> posts = api.of("POST", "/api/v1/conversions");
    assertNotEquals(posts.get(0).header("idempotency-key"), posts.get(1).header("idempotency-key"));
  }

  @Test
  void retriesRunOutAndRetryAfterIsKept() {
    api.push(
        "/api/v1/account",
        StubApi.Answer.error(429, "tooManyRequests", "Slow down.", "Retry-After", "7"),
        StubApi.Answer.error(503, "serverBusy", "Busy."),
        StubApi.Answer.error(502, "serverBusy", "Still busy."));
    ServerException error = assertThrows(ServerException.class, client::account);
    assertEquals(502, error.statusCode());
    assertEquals("Still busy.", error.getMessage());
    assertEquals(3, api.of("GET", "/api/v1/account").size());
    assertEquals(Duration.ofSeconds(7), clock.sleeps.get(0));
  }

  @Test
  void aRateLimitAfterTheRetriesSaysHowLongToWait() {
    ConverterStudio once = clock.install(api.client().maxRetries(0)).build();
    api.push(
        "/api/v1/account",
        StubApi.Answer.error(429, "tooManyRequests", "Slow down.", "Retry-After", "12"));
    RateLimitException error = assertThrows(RateLimitException.class, once::account);
    assertEquals(Duration.ofSeconds(12), error.retryAfter().orElse(null));
  }

  @Test
  void connectionErrorsNameOnlyTheHost() throws IOException {
    int port;
    try (ServerSocket socket = new ServerSocket(0)) {
      port = socket.getLocalPort();
    }
    ConverterStudio closed =
        clock.install(
                ConverterStudio.builder()
                    .apiKey(StubApi.KEY)
                    .baseUrl("http://127.0.0.1:" + port + "/api")
                    .environment(name -> null))
            .build();
    ApiConnectionException error = assertThrows(ApiConnectionException.class, closed::account);
    assertTrue(error.getMessage().startsWith("Could not reach 127.0.0.1"), error.getMessage());
    assertEquals(2, clock.sleeps.size());

    Map<String, Object> view = new LinkedHashMap<>();
    view.put("id", "job1");
    view.put("status", "done");
    view.put("downloadUrl", "http://127.0.0.1:" + port + "/api/jobs/job1/download?token=SECRET");
    Conversion done = Conversion.fromApi(view, false);
    ApiConnectionException download =
        assertThrows(ApiConnectionException.class, () -> closed.downloadBytes(done));
    assertFalse(download.getMessage().contains("SECRET"));
  }

  @Test
  void badRequestsAreNotRetried() {
    api.push("/api/v1/conversions", StubApi.Answer.error(400, "invalidUrl", "That link is not."));
    BadRequestException error =
        assertThrows(
            BadRequestException.class,
            () -> client.convertUrl("ftp://example.com/a.png", "jpg"));
    assertEquals("invalidUrl", error.code());
    assertEquals(1, api.of("POST", "/api/v1/conversions").size());
    assertTrue(clock.sleeps.isEmpty());
  }

  @Test
  void idempotentReplayAndConflict() {
    ConversionRequest request =
        ConversionRequest.fromUrl("https://example.com/a.png", "jpg").idempotencyKey("order-42")
            .build();
    Conversion first = client.createConversion(request);
    Conversion again = client.createConversion(request);
    assertFalse(first.replayed());
    assertTrue(again.replayed());
    assertEquals(first.id(), again.id());
    assertEquals("order-42", api.of("POST", "/api/v1/conversions").get(1).header("idempotency-key"));
    ConflictException conflict =
        assertThrows(
            ConflictException.class,
            () ->
                client.createConversion(
                    ConversionRequest.fromUrl("https://example.com/a.png", "png")
                        .idempotencyKey("order-42")
                        .build()));
    assertEquals("idempotencyKeyReused", conflict.code());
  }

  @Test
  void aFailedConversion() throws IOException {
    api.statuses = Arrays.asList("processing", "failed");
    Map<String, Object> error = new LinkedHashMap<>();
    error.put("code", "conversionFailed");
    error.put("message", "The file could not be converted; the credits were given back.");
    error.put("params", Collections.singletonMap("from", "jpg"));
    api.error = error;
    Path photo = file("broken.jpg", bytes(50));
    ConversionFailedException failed =
        assertThrows(ConversionFailedException.class, () -> client.convert(photo, "png"));
    assertEquals("conversionFailed", failed.code());
    assertTrue(failed.getMessage().contains("credits were given back"));
    assertEquals("jpg", failed.params().get("from"));
    assertEquals(ConversionStatus.FAILED, failed.conversion().status());
    assertThrows(
        ConversionFailedException.class, () -> client.download(failed.conversion(), tmp));
  }

  @Test
  void expiredAndCanceled() {
    api.statuses = Collections.singletonList("expired");
    ConversionFailedException expired =
        assertThrows(
            ConversionFailedException.class,
            () -> client.convertUrl("https://example.com/a.png", "jpg"));
    assertEquals("fileExpired", expired.code());
    api.statuses = Collections.singletonList("canceled");
    ConversionFailedException canceled =
        assertThrows(
            ConversionFailedException.class,
            () -> client.convertUrl("https://example.com/a.png", "jpg"));
    assertEquals("canceled", canceled.code());
  }

  @Test
  void aPriceOverTheLimitWaitsForAGoAhead() {
    api.credits = 7;
    ConfirmationRequiredException quoted =
        assertThrows(
            ConfirmationRequiredException.class,
            () ->
                client.convertUrl(
                    "https://example.com/lecture.mkv",
                    "mp4",
                    ConvertOptions.builder().maxCredits(5).build()));
    assertEquals(7, quoted.credits());
    assertEquals(5, quoted.maxCredits());
    assertTrue(quoted.getMessage().contains("costs 7 credits"));
    assertTrue(quoted.conversion().needsConfirmation());
    Conversion done = client.waitFor(client.confirm(quoted.conversion()));
    assertTrue(done.isDone());
    assertEquals(1, api.ofPrefix("POST", "/api/v1/conversions/").size());
  }

  @Test
  void waitingTimesOut() {
    api.statuses = Collections.singletonList("processing");
    Conversion started =
        client.createConversion(ConversionRequest.fromUrl("https://example.com/a.mov", "mp4")
            .build());
    ConversionTimeoutException timeout =
        assertThrows(
            ConversionTimeoutException.class,
            () -> client.waitFor(started, Duration.ofSeconds(30)));
    assertEquals(started.id(), timeout.conversion().id());
    assertTrue(timeout.getMessage().contains(started.id()));
    // Early answers: pauses of 1, 2, 4, 8, 10... seconds, never past the deadline.
    assertEquals(Duration.ofSeconds(1), clock.sleeps.get(0));
    assertEquals(Duration.ofSeconds(2), clock.sleeps.get(1));
    Duration slept = clock.sleeps.stream().reduce(Duration.ZERO, Duration::plus);
    assertEquals(Duration.ofSeconds(30), slept);
  }

  @Test
  void longPollsThatTakeTheirTimeNeedNoPause() {
    api.statuses = Arrays.asList("processing", "processing", "processing", "done");
    api.onLongPoll = () -> clock.advance(Duration.ofSeconds(25));
    Conversion started =
        client.createConversion(ConversionRequest.fromUrl("https://example.com/a.mov", "mp4")
            .build());
    assertTrue(client.waitFor(started).isDone());
    assertTrue(clock.sleeps.isEmpty());
  }

  @Test
  void getConversionWithAndWithoutWaiting() {
    Conversion started =
        client.createConversion(ConversionRequest.fromUrl("https://example.com/a.png", "jpg")
            .build());
    client.getConversion(started.id());
    client.getConversion(started.id(), 90);
    List<StubApi.Recorded> gets = api.ofPrefix("GET", "/api/v1/conversions/");
    assertNull(gets.get(0).query.get("wait"));
    assertEquals("60", gets.get(1).query.get("wait"));
    assertThrows(NotFoundException.class, () -> client.getConversion("missing_id"));
  }

  @Test
  void downloadIntoAFolder() throws IOException {
    api.output = "JPEGDATA".getBytes(StandardCharsets.UTF_8);
    Conversion done = client.convertUrl("https://example.com/photo.heic", "jpg");
    Path first = client.download(done, tmp);
    assertEquals(tmp.resolve("photo.jpg"), first);
    assertEquals("JPEGDATA", Files.readString(first));
    Path second = client.download(done, tmp);
    assertEquals(tmp.resolve("photo-1.jpg"), second);
    Path replaced = client.download(done, tmp, true);
    assertEquals(first, replaced);
    try (Stream<Path> files = Files.list(tmp)) {
      assertEquals(2, files.count(), "no temporary file is left");
    }
  }

  @Test
  void downloadToAPath() throws IOException {
    Conversion done = client.convertUrl("https://example.com/photo.heic", "jpg");
    Path target = tmp.resolve("deep/folder/result.jpg");
    assertEquals(target, client.download(done, target));
    assertEquals("RESULT", Files.readString(target));
    UncheckedIOException exists =
        assertThrows(UncheckedIOException.class, () -> client.download(done, target));
    assertInstanceOf(FileAlreadyExistsException.class, exists.getCause());
    api.output = "NEW".getBytes(StandardCharsets.UTF_8);
    client.download(done, target, true);
    assertEquals("NEW", Files.readString(target));
  }

  @Test
  void aResultNameCannotLeaveTheFolder() throws IOException {
    api.outputName = "../../etc/evil.txt";
    Conversion done = client.convertUrl("https://example.com/a.txt", "txt");
    Path saved = client.download(done, tmp);
    assertEquals(tmp.resolve("evil.txt"), saved);
  }

  @Test
  void aDownloadThatFailsLeavesNothing() throws IOException {
    Conversion done = client.convertUrl("https://example.com/photo.heic", "jpg");
    String path = "/api/jobs/" + done.id() + "/download";
    api.push(path, StubApi.Answer.json(410, Collections.singletonMap("error", "fileExpired")));
    GoneException gone = assertThrows(GoneException.class, () -> client.download(done, tmp));
    assertEquals("fileExpired", gone.code());
    assertEquals("This file has already been deleted. Please convert it again.", gone.getMessage());
    try (Stream<Path> files = Files.list(tmp)) {
      assertEquals(0, files.count());
    }
  }

  @Test
  void aBrokenDownloadIsStartedAgain() throws IOException {
    Conversion done = client.convertUrl("https://example.com/photo.heic", "jpg");
    String path = "/api/jobs/" + done.id() + "/download";
    api.push(path, StubApi.Answer.broken());
    Path saved = client.download(done, tmp);
    assertEquals("RESULT", Files.readString(saved));
    assertEquals(2, api.of("GET", path).size());
    try (Stream<Path> files = Files.list(tmp)) {
      assertEquals(1, files.count());
    }
    api.push(path, StubApi.Answer.broken());
    assertArrayEquals("RESULT".getBytes(StandardCharsets.UTF_8), client.downloadBytes(done));
  }

  @Test
  void aBrokenStreamThrowsAnIOException() throws IOException {
    Conversion done = client.convertUrl("https://example.com/photo.heic", "jpg");
    api.push("/api/jobs/" + done.id() + "/download", StubApi.Answer.broken());
    try (InputStream in = client.openDownload(done)) {
      IOException error = assertThrows(IOException.class, in::readAllBytes);
      assertTrue(error.getMessage().startsWith("The download from 127.0.0.1 broke off"));
    }
  }

  @Test
  void resultsAsAStreamAndInMemory() throws IOException {
    Conversion done = client.convertUrl("https://example.com/photo.heic", "jpg");
    try (InputStream in = client.openDownload(done)) {
      assertEquals("RESULT", new String(in.readAllBytes(), StandardCharsets.UTF_8));
    }
    assertEquals("RESULT", new String(client.downloadBytes(done), StandardCharsets.UTF_8));
  }

  @Test
  void downloadRedirectsAreFollowedWithoutTheKey() throws IOException {
    Conversion done = client.convertUrl("https://example.com/photo.heic", "jpg");
    String path = "/api/jobs/" + done.id() + "/download";
    api.push(
        path,
        StubApi.Answer.json(
            302, Collections.emptyMap(), "Location", done.downloadUrl() + "&hop=1"));
    assertEquals("RESULT", new String(client.downloadBytes(done), StandardCharsets.UTF_8));
    List<StubApi.Recorded> gets = api.of("GET", path);
    assertEquals(2, gets.size());
    assertEquals("1", gets.get(1).query.get("hop"));
    assertNull(gets.get(1).header("authorization"));
  }

  @Test
  void apiRedirectsAreNotFollowed() {
    api.push(
        "/api/v1/account",
        StubApi.Answer.json(302, Collections.emptyMap(), "Location", "http://other.test/steal"));
    ApiException error = assertThrows(ApiException.class, client::account);
    assertEquals(302, error.statusCode());
    assertEquals(1, api.requests.size());
  }

  @Test
  void onlyDoneConversionsDownload() {
    api.statuses = Collections.singletonList("processing");
    Conversion started =
        client.createConversion(ConversionRequest.fromUrl("https://example.com/a.png", "jpg")
            .build());
    ConverterStudioException notYet =
        assertThrows(ConverterStudioException.class, () -> client.downloadBytes(started));
    assertTrue(notYet.getMessage().contains("not done yet"));
    assertTrue(api.ofPrefix("GET", "/api/jobs/").isEmpty());
  }

  @Test
  void anHtmlErrorPageStillGivesAPlainMessage() {
    api.push("/api/v1/account", StubApi.Answer.text(403, "<html>Forbidden by a proxy</html>"));
    PermissionDeniedException error =
        assertThrows(PermissionDeniedException.class, client::account);
    assertNull(error.code());
    assertEquals("The Converter Studio API answered 403 Forbidden.", error.getMessage());
  }

  @Test
  void aCustomHttpClientIsUsed() {
    List<URI> seen = Collections.synchronizedList(new ArrayList<>());
    ProxySelector recording =
        new ProxySelector() {
          @Override
          public List<Proxy> select(URI uri) {
            seen.add(uri);
            return Collections.singletonList(Proxy.NO_PROXY);
          }

          @Override
          public void connectFailed(URI uri, SocketAddress address, IOException error) {}
        };
    HttpClient http = HttpClient.newBuilder().proxy(recording).build();
    try (ConverterStudio custom = api.client().httpClient(http).build()) {
      custom.account();
    }
    assertFalse(seen.isEmpty());
    // Closing the client leaves a given HTTP client usable.
    try (ConverterStudio again = api.client().httpClient(http).build()) {
      assertEquals("pro", again.account().plan());
    }
  }

  @Test
  void asyncVariants() throws Exception {
    Path photo = file("IMG_9.HEIC", bytes(64));
    Conversion done = client.convertAsync(photo, "jpg", null).get();
    assertTrue(done.isDone());
    Path saved = client.downloadAsync(done, tmp).get();
    assertEquals("RESULT", Files.readString(saved));
    Conversion link =
        client.convertUrlAsync(
                "https://example.com/a.png",
                "webp",
                ConvertOptions.builder().waitForResult(false).build())
            .get();
    assertTrue(client.waitForAsync(link, Duration.ofMinutes(1)).get().isDone());

    ConverterStudio wrong = api.client().apiKey("cvs_live_wrong").build();
    CompletionException error =
        assertThrows(
            CompletionException.class,
            () -> wrong.convertUrlAsync("https://example.com/a.png", "jpg", null).join());
    assertInstanceOf(AuthenticationException.class, error.getCause());
    wrong.close();
  }

  @Test
  void aGivenExecutorRunsTheAsyncWork() throws Exception {
    ExecutorService executor = Executors.newSingleThreadExecutor(work -> new Thread(work, "mine"));
    try (ConverterStudio withExecutor = clock.install(api.client().executor(executor)).build()) {
      Conversion done = withExecutor.convertUrlAsync("https://example.com/a.png", "jpg", null).get();
      assertTrue(done.isDone());
    }
    assertFalse(executor.isShutdown(), "the client does not shut down a given executor");
    executor.shutdown();
  }

  @Test
  void settingsAreChecked() {
    assertThrows(IllegalArgumentException.class, () -> api.client().maxRetries(-1).build());
    for (String bad :
        new String[] {
          "ftp://converter.studio/api",
          "converter.studio",
          "https://converter.studio/api?x=1",
          "https://user:pw@converter.studio/api",
          "https://converter.studio/api#top"
        }) {
      assertThrows(
          IllegalArgumentException.class, () -> api.client().baseUrl(bad).build(), bad);
    }
    assertThrows(IllegalArgumentException.class, () -> api.client().timeout(Duration.ZERO));
    assertThrows(
        IllegalArgumentException.class,
        () -> ConversionRequest.fromUrl("https://x.test/a", "jpg").idempotencyKey("has space"));
    assertThrows(
        IllegalArgumentException.class,
        () -> ConversionRequest.fromUrl("https://x.test/a", "jpg").idempotencyKey(""));
    assertThrows(
        IllegalArgumentException.class,
        () -> ConversionRequest.fromUrl("https://x.test/a", "jpg").maxCredits(-1));
    assertThrows(IllegalArgumentException.class, () -> ConversionRequest.fromUrl("", "jpg"));
    assertThrows(IllegalArgumentException.class, () -> ConversionRequest.fromUpload("id", " "));
    assertThrows(
        IllegalArgumentException.class,
        () -> ConvertOptions.builder().option("height", new Object()));
    assertThrows(
        IllegalArgumentException.class,
        () -> ConvertOptions.builder().option("trimStart", Double.NaN));
    assertThrows(IllegalArgumentException.class, () -> ConvertOptions.builder().partSize(0));
    assertThrows(
        UncheckedIOException.class, () -> client.convert(tmp.resolve("missing.png"), "jpg"));
    assertTrue(api.requests.isEmpty());
  }

  @Test
  void closeStopsTheClientsOwnThreads() {
    ConverterStudio own = clock.install(api.client()).build();
    assertNotNull(own.convertUrlAsync("https://example.com/a.png", "jpg", null).join());
    own.close();
    assertThrows(
        IllegalStateException.class,
        () -> own.convertUrlAsync("https://example.com/a.png", "jpg", null));
  }

  @Test
  void serverAddressIsLoopback() {
    InetSocketAddress address = api.server.getAddress();
    assertTrue(address.getAddress().isLoopbackAddress());
  }
}
