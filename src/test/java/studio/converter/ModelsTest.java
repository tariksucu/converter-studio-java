package studio.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.http.HttpHeaders;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ModelsTest {
  @TempDir Path tmp;

  private static final String VIEW =
      "{\"id\":\"job_123\",\"status\":\"done\",\"from\":\"heic\",\"to\":\"jpg\","
          + "\"inputName\":\"IMG_1.HEIC\",\"inputSize\":123456,\"credits\":1,\"maxCredits\":20,"
          + "\"progress\":1,\"outputName\":\"IMG_1.jpg\",\"outputSize\":2048,"
          + "\"downloadUrl\":\"https://converter.studio/api/jobs/job_123/download?token=SECRET\","
          + "\"expiresAt\":\"2026-11-23T07:00:00.000Z\",\"error\":null,\"next\":\"Download it.\","
          + "\"later\":\"field\"}";

  private static HttpHeaders headers(String... pairs) {
    Map<String, List<String>> map = new LinkedHashMap<>();
    for (int i = 0; i + 1 < pairs.length; i += 2) {
      map.put(pairs[i], Collections.singletonList(pairs[i + 1]));
    }
    return HttpHeaders.of(map, (a, b) -> true);
  }

  @Test
  void aConversionReadsEveryField() {
    Conversion c = Conversion.fromApi(Json.asObject(Json.parse(VIEW)), false);
    assertEquals("job_123", c.id());
    assertEquals(ConversionStatus.DONE, c.status());
    assertEquals("done", c.statusText());
    assertEquals("heic", c.fromFormat());
    assertEquals("jpg", c.toFormat());
    assertEquals("IMG_1.HEIC", c.inputName());
    assertEquals(123456L, c.inputSize());
    assertEquals(1, c.credits());
    assertEquals(20, c.maxCredits());
    assertEquals(1.0, c.progress());
    assertEquals("IMG_1.jpg", c.outputName());
    assertEquals(2048L, c.outputSize());
    assertTrue(c.downloadUrl().endsWith("token=SECRET"));
    assertEquals("2026-11-23T07:00:00Z", c.expiresAt().toString());
    assertNull(c.error());
    assertEquals("Download it.", c.next());
    assertEquals("field", c.raw().get("later"));
    assertTrue(c.isDone());
    assertTrue(c.isFinished());
    assertFalse(c.needsConfirmation());
    assertFalse(c.replayed());
    assertEquals(c, Conversion.fromApi(Json.asObject(Json.parse(VIEW)), false));
  }

  @Test
  void aConversionToleratesMissingAndWrongFields() {
    Map<String, Object> odd = new LinkedHashMap<>();
    odd.put("credits", "one");
    odd.put("inputSize", 1.5);
    odd.put("expiresAt", "yesterday");
    odd.put("error", "text");
    Conversion c = Conversion.fromApi(odd, false);
    assertEquals("", c.id());
    assertEquals(ConversionStatus.FAILED, c.status());
    assertNull(c.credits());
    assertNull(c.inputSize());
    assertNull(c.expiresAt());
    assertNull(c.error());
    assertEquals("", c.next());
    Conversion future = Conversion.fromApi(Collections.singletonMap("status", "teleporting"), false);
    assertEquals(ConversionStatus.UNKNOWN, future.status());
    assertEquals("teleporting", future.statusText());
    assertFalse(future.status().isSettled());
  }

  @Test
  void secretLinksStayOutOfToString() {
    Conversion c = Conversion.fromApi(Json.asObject(Json.parse(VIEW)), true);
    assertFalse(c.toString().contains("SECRET"));
    assertTrue(c.toString().contains("replayed"));
    Map<String, Object> slot = new LinkedHashMap<>();
    slot.put("id", "up1");
    slot.put("uploadUrl", "https://converter.studio/api/v1/uploads/up1?token=SECRET");
    slot.put("curl", "curl -T x 'https://...token=SECRET'");
    slot.put("partBytes", 99614720L);
    Upload upload = Upload.fromApi(slot);
    assertFalse(upload.toString().contains("SECRET"));
    assertFalse(upload.raw().containsKey("uploadUrl"));
    assertFalse(upload.raw().containsKey("curl"));
    assertEquals("PUT", upload.method());
    assertEquals(99614720L, upload.partBytes());
  }

  @Test
  void statuses() {
    for (ConversionStatus status : ConversionStatus.values()) {
      if (status != ConversionStatus.UNKNOWN) {
        assertEquals(status, ConversionStatus.fromApiName(status.apiName()));
      }
    }
    assertEquals(ConversionStatus.WAITING_FOR_UPLOAD, ConversionStatus.fromApiName(
        "waiting_for_upload"));
    assertTrue(ConversionStatus.QUOTED.isSettled());
    assertFalse(ConversionStatus.QUOTED.isFinished());
    assertTrue(ConversionStatus.EXPIRED.isFinished());
    assertFalse(ConversionStatus.MEASURING.isSettled());
    assertEquals(ConversionStatus.FAILED, ConversionStatus.fromApiName(null));
  }

  @Test
  void anErrorInfo() {
    Conversion failed =
        Conversion.fromApi(
            Json.asObject(
                Json.parse(
                    "{\"id\":\"j\",\"status\":\"failed\",\"error\":{\"code\":\"noText\","
                        + "\"message\":\"No text found.\",\"params\":{\"pages\":3,\"bad\":true}}}")),
            false);
    assertEquals("noText", failed.error().code());
    assertEquals("No text found.", failed.error().message());
    assertEquals(Collections.singletonMap("pages", 3L), failed.error().params());
    ConversionFailedException error = new ConversionFailedException(failed);
    assertEquals("noText", error.code());
    assertEquals("No text found.", error.getMessage());
    assertEquals(3L, error.params().get("pages"));
  }

  @Test
  void aFormatAndAnAccount() {
    Format f =
        Format.fromApi(
            Json.asObject(Json.parse("{\"id\":\"mov\",\"to\":[\"mp4\",3,\"gif\"]}")));
    assertEquals("mov", f.name());
    assertEquals(Arrays.asList("mp4", "gif"), f.targets());
    assertEquals(Collections.emptyList(), f.extensions());
    Account free = Account.fromApi(Json.asObject(Json.parse("{\"plan\":\"free\",\"wallet\":null}")));
    assertEquals("free", free.plan());
    assertEquals(0, free.credits());
    assertNull(free.allowance());
    assertNull(free.wallet());
    assertFalse(free.allApps());
  }

  @Test
  void aCallback() {
    String body =
        "{\"event\":\"conversion.done\",\"id\":\"evt_1\",\"createdAt\":\"2026-11-23T01:02:03Z\","
            + "\"conversion\":"
            + VIEW
            + "}";
    CallbackEvent event = CallbackEvent.parse(body);
    assertEquals(CallbackEvent.DONE, event.event());
    assertEquals("evt_1", event.id());
    assertEquals("2026-11-23T01:02:03Z", event.createdAt().toString());
    assertEquals("job_123", event.conversion().id());
    assertTrue(event.conversion().isDone());
    assertFalse(event.toString().contains("SECRET"));
    assertThrows(IllegalArgumentException.class, () -> CallbackEvent.parse("not json"));
    assertThrows(IllegalArgumentException.class, () -> CallbackEvent.parse("{\"event\":1}"));
  }

  @Test
  void errorsByStatus() {
    Object[][] cases = {
      {400, BadRequestException.class},
      {401, AuthenticationException.class},
      {402, InsufficientCreditsException.class},
      {403, PermissionDeniedException.class},
      {404, NotFoundException.class},
      {409, ConflictException.class},
      {410, GoneException.class},
      {413, FileTooLargeException.class},
      {422, UnprocessableException.class},
      {429, RateLimitException.class},
      {500, ServerException.class},
      {503, ServerException.class},
      {418, ApiException.class},
    };
    for (Object[] c : cases) {
      int status = (Integer) c[0];
      byte[] body =
          ("{\"error\":{\"code\":\"x\",\"message\":\"Said " + status + ".\"}}")
              .getBytes(StandardCharsets.UTF_8);
      ApiException error = ApiSupport.errorFromResponse(status, headers(), body);
      assertEquals(c[1], error.getClass(), "status " + status);
      assertEquals(status, error.statusCode());
      assertEquals("x", error.code());
      assertEquals("Said " + status + ".", error.getMessage());
    }
  }

  @Test
  void errorsWithParamsAndSiteStyleErrors() {
    byte[] body =
        ("{\"error\":{\"code\":\"notEnoughCredits\",\"message\":\"You need 3 credits.\","
                + "\"params\":{\"needed\":3,\"balance\":1}}}")
            .getBytes(StandardCharsets.UTF_8);
    ApiException credits = ApiSupport.errorFromResponse(402, headers(), body);
    assertInstanceOf(InsufficientCreditsException.class, credits);
    assertEquals(3L, credits.params().get("needed"));
    assertEquals(1L, credits.params().get("balance"));
    ApiException site =
        ApiSupport.errorFromResponse(
            404, headers(), "{\"error\":\"notFound\"}".getBytes(StandardCharsets.UTF_8));
    assertEquals("notFound", site.code());
    assertEquals("We couldn't find that conversion.", site.getMessage());
    ApiException empty = ApiSupport.errorFromResponse(502, headers(), new byte[0]);
    assertNull(empty.code());
    assertEquals("The Converter Studio API answered 502 Bad Gateway.", empty.getMessage());
    assertTrue(empty.toString().contains("statusCode=502"));
  }

  @Test
  void retryAfter() {
    assertEquals(Duration.ofSeconds(3), ApiSupport.retryAfter(headers("Retry-After", "3")));
    assertEquals(Duration.ofMillis(1500), ApiSupport.retryAfter(headers("retry-after", "1.5")));
    assertEquals(Duration.ZERO, ApiSupport.retryAfter(headers("Retry-After", "-4")));
    assertNull(ApiSupport.retryAfter(headers("Retry-After", "soon")));
    assertNull(ApiSupport.retryAfter(headers()));
    String inTenSeconds =
        DateTimeFormatter.RFC_1123_DATE_TIME.format(
            ZonedDateTime.now(java.time.ZoneOffset.UTC).plusSeconds(10));
    Duration date = ApiSupport.retryAfter(headers("Retry-After", inTenSeconds));
    assertTrue(date.getSeconds() >= 8 && date.getSeconds() <= 10, date.toString());
    assertEquals(
        Duration.ZERO,
        ApiSupport.retryAfter(headers("Retry-After", "Wed, 21 Oct 2015 07:28:00 GMT")));
  }

  @Test
  void retryDelayAndPollBackoff() {
    for (int attempt = 0; attempt < 8; attempt++) {
      Duration delay = ApiSupport.retryDelay(attempt, null);
      double base = Math.min(0.5 * Math.pow(2, attempt), 8.0);
      assertTrue(delay.toMillis() >= base * 500 - 1 && delay.toMillis() <= base * 1000, "" + delay);
    }
    assertEquals(Duration.ofSeconds(4), ApiSupport.retryDelay(0, Duration.ofSeconds(4)));
    assertEquals(Duration.ofMinutes(1), ApiSupport.retryDelay(0, Duration.ofHours(1)));
    Duration pause = Duration.ZERO;
    long[] expected = {1, 2, 4, 8, 10, 10};
    for (long seconds : expected) {
      pause = ApiSupport.pollBackoff(pause);
      assertEquals(Duration.ofSeconds(seconds), pause);
    }
    assertEquals(25, ApiSupport.pollSeconds(Duration.ofMinutes(5)));
    assertEquals(7, ApiSupport.pollSeconds(Duration.ofMillis(7900)));
    assertEquals(1, ApiSupport.pollSeconds(Duration.ofMillis(10)));
  }

  @Test
  void safeFileNames() {
    assertEquals("photo.jpg", ApiSupport.safeFileName("photo.jpg", "x"));
    assertEquals("evil.txt", ApiSupport.safeFileName("../../evil.txt", "x"));
    assertEquals("evil.txt", ApiSupport.safeFileName("..\\..\\evil.txt", "x"));
    assertEquals("a_b.png", ApiSupport.safeFileName("a\u0000b.png", "x"));
    assertEquals("x", ApiSupport.safeFileName("..", "x"));
    assertEquals("x", ApiSupport.safeFileName("", "x"));
    assertEquals("x", ApiSupport.safeFileName(null, "x"));
    assertEquals("hidden", ApiSupport.safeFileName(".hidden", "x"));
    assertEquals("résumé.pdf", ApiSupport.safeFileName("résumé.pdf", "x"));
  }

  @Test
  void freePaths() throws IOException {
    Path photo = tmp.resolve("photo.jpg");
    assertEquals(photo, ApiSupport.freePath(photo, false));
    Files.createFile(photo);
    assertEquals(tmp.resolve("photo-1.jpg"), ApiSupport.freePath(photo, false));
    assertEquals(photo, ApiSupport.freePath(photo, true));
    Files.createFile(tmp.resolve("photo-1.jpg"));
    assertEquals(tmp.resolve("photo-2.jpg"), ApiSupport.freePath(photo, false));
    Path archive = tmp.resolve("site.tar.gz");
    Files.createFile(archive);
    assertEquals(tmp.resolve("site-1.tar.gz"), ApiSupport.freePath(archive, false));
    Path bare = tmp.resolve("README");
    Files.createFile(bare);
    assertEquals(tmp.resolve("README-1"), ApiSupport.freePath(bare, false));
  }

  @Test
  void partRanges() {
    assertEquals("[0, 0]", Arrays.toString(ApiSupport.partRanges(0, 10).get(0)));
    assertEquals(1, ApiSupport.partRanges(10, 10).size());
    List<long[]> parts = ApiSupport.partRanges(25, 10);
    assertEquals(3, parts.size());
    assertEquals("[20, 5]", Arrays.toString(parts.get(2)));
    assertEquals(
        Duration.ofSeconds(60 + 760),
        ApiSupport.partTimeout(Duration.ofSeconds(60), 95L * 1024 * 1024));
  }

  @Test
  void idempotencyKeysAreNewAndValid() {
    String a = ApiSupport.newIdempotencyKey();
    String b = ApiSupport.newIdempotencyKey();
    assertTrue(a.matches("cvs-java-[0-9a-f]{32}"), a);
    assertFalse(a.equals(b));
    assertEquals(a, Settings.idempotencyKey(a));
    assertEquals("~!x", Settings.idempotencyKey("~!x"));
    assertThrows(IllegalArgumentException.class, () -> Settings.idempotencyKey("é"));
    assertThrows(IllegalArgumentException.class, () -> Settings.idempotencyKey("x".repeat(256)));
    assertEquals("x".repeat(255), Settings.idempotencyKey("x".repeat(255)));
  }

  @Test
  void conversionRequestBodies() {
    ConversionRequest upload =
        ConversionRequest.fromUpload("up12345678", ".PDF")
            .option("ocr", true)
            .options(Collections.singletonMap("ocrLanguage", "tur"))
            .maxCredits(0)
            .build();
    Map<String, Object> body = upload.body();
    assertEquals("pdf", body.get("to"));
    assertEquals("up12345678", body.get("uploadId"));
    assertEquals(0, body.get("maxCredits"));
    assertEquals(
        "{\"to\":\"pdf\",\"uploadId\":\"up12345678\",\"options\":{\"ocr\":true,"
            + "\"ocrLanguage\":\"tur\"},\"maxCredits\":0}",
        Json.write(body));
    assertThrows(UnsupportedOperationException.class, () -> upload.options().put("x", 1));
    ConversionRequest link = ConversionRequest.fromUrl("https://x.test/a.png", "jpg").build();
    assertEquals("{\"to\":\"jpg\",\"url\":\"https://x.test/a.png\"}", Json.write(link.body()));
    assertEquals(link, ConversionRequest.fromUrl("https://x.test/a.png", "jpg").build());
  }

  @Test
  void fileSources() throws IOException {
    Path file = tmp.resolve("a.bin");
    Files.write(file, "0123456789".getBytes(StandardCharsets.UTF_8));
    ApiSupport.FileSource source = ApiSupport.fileSource(file);
    assertEquals("a.bin", source.name);
    assertEquals(10, source.size);
    try (java.io.InputStream in = new ApiSupport.LimitedInputStream(source.open(3), 4)) {
      assertEquals("3456", new String(in.readAllBytes(), StandardCharsets.UTF_8));
    }
    ApiSupport.FileSource bytes =
        ApiSupport.fileSource("abcdef".getBytes(StandardCharsets.UTF_8), "b.txt");
    try (java.io.InputStream in = bytes.open(4)) {
      assertEquals("ef", new String(in.readAllBytes(), StandardCharsets.UTF_8));
    }
    assertThrows(IllegalArgumentException.class, () -> ApiSupport.fileSource(new byte[1], null));
  }
}
