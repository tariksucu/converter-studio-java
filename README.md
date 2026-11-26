# Converter Studio for Java

The official Java client for the [Converter Studio](https://converter.studio) API. Convert iPhone
photos (HEIC), camera RAW photos, videos, audio, documents, spreadsheets, presentations, e-books,
subtitles, fonts, data files and archives (67 formats) from your Java code. The conversion runs on
Converter Studio's servers, so there is nothing else to install: no ImageMagick, no FFmpeg, no
LibreOffice.

```java
import java.nio.file.Path;
import studio.converter.Conversion;
import studio.converter.ConverterStudio;

ConverterStudio client = ConverterStudio.create(); // the API key comes from CONVERTER_STUDIO_API_KEY
Conversion conversion = client.convert(Path.of("IMG_1234.HEIC"), "jpg");
client.download(conversion, Path.of("photos")); // photos/IMG_1234.jpg
```

- Java 11 or later, and **no dependencies**: it uses the JDK's `java.net.http` (a small JSON reader
  and writer is built in), so it never clashes with the libraries your project already has.
- Local files, bytes, streams or links (direct links and Google Drive, Dropbox or OneDrive share
  links), with any of the API's conversion settings.
- Large files are uploaded in parts on their own; results are streamed to disk.
- Waiting with the API's long polling and a back-off, retries with an `Idempotency-Key` so a retry
  never starts or charges a second conversion, callbacks, and exceptions that carry the API's code
  and message.
- Thread-safe; synchronous methods plus `CompletableFuture` variants.

## Installation

The library is not on Maven Central yet. Build it from source and install it in your local Maven
repository (`~/.m2`); you need Java 11 or later, and the Maven Wrapper brings Maven itself:

```console
$ git clone https://github.com/tariksucu/converter-studio-java.git
$ cd converter-studio-java
$ ./mvnw install
```

`./mvnw install -DskipTests` skips the tests. Then add the dependency to your project.

Maven:

```xml
<dependency>
  <groupId>studio.converter</groupId>
  <artifactId>converter-studio</artifactId>
  <version>1.0.0</version>
</dependency>
```

Gradle (Kotlin DSL):

```kotlin
repositories {
    mavenLocal()
    mavenCentral()
}

dependencies {
    implementation("studio.converter:converter-studio:1.0.0")
}
```

Gradle (Groovy DSL):

```groovy
repositories {
    mavenLocal()
    mavenCentral()
}

dependencies {
    implementation 'studio.converter:converter-studio:1.0.0'
}
```

The library has no dependencies, so you can also put the built
`target/converter-studio-1.0.0.jar` on your classpath yourself.

### JitPack (once the `v1.0.0` tag exists)

[JitPack](https://jitpack.io) builds a library from a Git tag of its GitHub repository. The
repository has no release tag yet, so this does not work today. Once `v1.0.0` is tagged, add
JitPack's repository and the dependency:

```xml
<repositories>
  <repository>
    <id>jitpack.io</id>
    <url>https://jitpack.io</url>
  </repository>
</repositories>

<dependency>
  <groupId>com.github.tariksucu</groupId>
  <artifactId>converter-studio-java</artifactId>
  <version>v1.0.0</version>
</dependency>
```

```kotlin
repositories {
    mavenCentral()
    maven("https://jitpack.io")
}

dependencies {
    implementation("com.github.tariksucu:converter-studio-java:v1.0.0")
}
```

Then create an API key on your [account page](https://converter.studio/account#api-keys) (keys
start with `cvs_live_`; keep them secret) and put it in the environment:

```console
$ export CONVERTER_STUDIO_API_KEY=cvs_live_...
```

Every conversion uses your account's credits, the same as on the website: free accounts get
credits every day, Pro and Premium their monthly credits. Most files cost 1 credit; audio and video
are priced by their length (video also by its frame size and the format made) once Converter
Studio has looked at them. See [pricing](https://converter.studio/pricing).

The jar names its module `studio.converter` (an automatic module), so a modular application can
`requires studio.converter;`. With a custom `jlink` runtime, include `java.net.http`. Android has
no `java.net.http`, so this library does not run there.

## Usage

### Convert a file

```java
ConverterStudio client = ConverterStudio.builder().apiKey("cvs_live_...").build();

Conversion conversion =
    client.convert(
        Path.of("talk.mov"),
        "mp4",
        ConvertOptions.builder().option("height", "720").option("quality", "balanced").build());
System.out.println(conversion.status() + " " + conversion.credits() + " " + conversion.outputName());
Path saved = client.download(conversion, Path.of("out")); // out/talk.mp4
```

`convert()` uploads the file, starts the conversion and waits until it is done (10 minutes at
most by default: `ConvertOptions.builder().timeout(...)`). The source can be:

- a `Path`: `client.convert(Path.of("scan.pdf"), "docx")`;
- bytes, with a name: `client.convert(data, "report.docx", "pdf")`;
- an `InputStream`, with a name: `client.convert(in, "song.flac", "mp3")` (read to its end, not
  closed);
- a link: `client.convertUrl("https://example.com/photo.heic", "jpg")`. Converter Studio fetches
  the file itself, so it never passes through your machine.

`download(conversion, destination)` saves the result into a folder that exists, under its own
name, and never replaces a file there: the result gets `-1`, `-2`... before its extension. Any
other path is the file to write (its folders are made); it must not exist unless you pass
`overwrite` (`download(conversion, path, true)`). The file appears only once it is complete. You
can also stream the result (`try (InputStream in = client.openDownload(conversion)) {...}`) or get
it in memory (`client.downloadBytes(conversion)`). Results are kept for 6 hours, and anyone with
`conversion.downloadUrl()` can download the result until `conversion.expiresAt()`.

### Settings

`option(name, value)` sets one of the API's conversion settings, the same as on the website. A few
of them:

| Setting                                                          | For                                               |
| ---------------------------------------------------------------- | ------------------------------------------------- |
| `quality`: `"high"`, `"balanced"`, `"small"`                     | video, JPG, WebP, AVIF                            |
| `height`: `"1080"`, `"720"`, `"480"`, `"360"`                    | video (never upscaled)                            |
| `maxSize`: MB                                                    | MP4 that must fit a size                          |
| `maxKb`: KB                                                      | JPG, WebP, AVIF that must fit a size              |
| `longSide`, `resizeWidth`, `resizeHeight`, `fit`                 | resizing images                                   |
| `keepMetadata`, `keepLocation`: `true`                           | keep a photo's camera details and GPS (off)       |
| `bitrate`: `"64"`... `"320"`, `channels`, `trimStart`, `trimEnd` | audio                                             |
| `pageRange`: `"1-3, 5"`, `pdfA`: `true`                          | documents to PDF                                  |
| `ocr`: `true`, `ocrLanguage`                                     | scanned PDFs to Word or text                      |
| `compression`: `"light"`, `"balanced"`, `"strong"`               | PDF to a smaller PDF                              |
| `password`                                                       | a locked ZIP, 7Z or RAR (used once, never stored) |

Values are text, booleans or numbers, as in the table. The full list, and which settings apply to
which conversion, is on the [API page](https://converter.studio/developers). Settings that do not
apply to a conversion are ignored; a name the API does not know is refused
(`BadRequestException`).

### Formats and account

```java
for (Format format : client.formats()) { // no key needed
  System.out.println(format.id() + " -> " + String.join(", ", format.targets()));
}
Format heic = client.formats("heic").get(0); // what HEIC converts to
Account account = client.account();
System.out.println(account.plan() + " " + account.credits() + " " + account.renewsAt());
```

### Price limits

A conversion goes ahead on its own when it costs at most `maxCredits` (20 by default). A dearer one
waits for your go-ahead and costs nothing until then:

```java
try {
  conversion =
      client.convert(Path.of("lecture.mkv"), "mp4", ConvertOptions.builder().maxCredits(5).build());
} catch (ConfirmationRequiredException quoted) {
  System.out.println("It costs " + quoted.credits() + " credits");
  conversion = client.waitFor(client.confirm(quoted.conversion()));
}
```

`maxCredits(0)` only gets the price.

### Step by step

`convert()` is built from these, which you can call yourself:

```java
Upload upload = client.upload(Path.of("scan.pdf")); // large files go in parts
Conversion created =
    client.createConversion(
        ConversionRequest.fromUpload(upload.id(), "docx").option("ocr", true).build());
Conversion fromLink =
    client.createConversion(ConversionRequest.fromUrl("https://example.com/photo.heic", "jpg").build());
Conversion now = client.getConversion(created.id()); // status now
Conversion later = client.getConversion(created.id(), 30); // the API holds the answer up to 30 s
Conversion done = client.waitFor(created, Duration.ofMinutes(15));
```

`waitFor()` returns a finished conversion or throws (see [Errors](#errors)). It lets the API hold
each status request until something changes, and pauses between answers that come back early (1
second, doubling up to 10).

### Callbacks and retries

```java
Conversion created =
    client.createConversion(
        ConversionRequest.fromUrl("https://example.com/raw/clip.mov", "mp4")
            .callbackUrl("https://example.com/hooks/converter-studio?token=SECRET")
            .idempotencyKey("clip-42")
            .build());
```

- `callbackUrl`: an `https://` address on the public internet that Converter Studio POSTs to when
  the conversion waits for a go-ahead (`conversion.quoted`) and when it ends (`conversion.done`,
  `conversion.failed` or `conversion.canceled`). The body is
  `{"event", "id", "createdAt", "conversion"}`, with `Webhook-Id` and `Webhook-Timestamp` headers;
  read it with `CallbackEvent.parse(body)`. Callbacks are not signed: keep the address secret, and
  check the conversion with `client.getConversion(event.conversion().id())` before acting on one.
- `idempotencyKey`: sending the same request again with the same key (within 24 hours) returns the
  first conversion (`conversion.replayed()` is `true`) instead of starting and charging a second
  one; the same key with a different request throws `ConflictException`. The client makes up a key
  for each `createConversion()` call and reuses it for its own retries, so pass your own when your
  code itself may repeat a request (a job queue retrying a task). With a local file, upload it
  once and repeat `createConversion(ConversionRequest.fromUpload(...))` with the same key.

### CompletableFuture

```java
List<CompletableFuture<Path>> results = new ArrayList<>();
for (String name : List.of("a.png", "b.png", "c.png")) {
  results.add(
      client
          .convertAsync(Path.of(name), "webp", null)
          .thenCompose(conversion -> client.downloadAsync(conversion, Path.of("web"))));
}
CompletableFuture.allOf(results.toArray(new CompletableFuture<?>[0])).join();
```

`convertAsync`, `convertUrlAsync`, `waitForAsync` and `downloadAsync` run the same work as their
synchronous twins on the client's executor: its own threads by default, or yours
(`ConverterStudio.builder().executor(Executors.newVirtualThreadPerTaskExecutor())` on Java 21).
Their exceptions arrive wrapped in a `CompletionException`.

### Errors

Every exception is unchecked and derives from `ConverterStudioException`; `getMessage()` is a
sentence meant for people (for API errors, the API's own message). A local file that cannot be
read or written throws `java.io.UncheckedIOException`.

| Exception                                                                                                     | When                                                                                                               |
| ------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------ |
| `ApiException`                                                                                                | the API answered with an error: `statusCode()`, `code()` (`notEnoughCredits`...), `getMessage()`, `params()`       |
| `AuthenticationException` (401)                                                                               | the API key does not work                                                                                          |
| `InsufficientCreditsException` (402)                                                                          | not enough credits (`params()`: `needed`, `balance`)                                                               |
| `FileTooLargeException` (413), `UnprocessableException` (422)                                                 | the file is over the plan's limit; the file cannot be converted that way (`unsupportedConversion`)                 |
| `BadRequestException`, `NotFoundException`, `ConflictException`, `GoneException`, `PermissionDeniedException` | 400, 404, 409, 410, 403                                                                                            |
| `RateLimitException` (429), `ServerException` (5xx)                                                           | retried on their own first (`maxRetries`, 2 by default); `retryAfter()`                                            |
| `ConversionFailedException`                                                                                   | the conversion failed, expired or was canceled: `code()`, `getMessage()`, `conversion()`; failures are not charged |
| `ConfirmationRequiredException`                                                                               | the price is over `maxCredits`: `credits()`, `conversion()`                                                        |
| `ConversionTimeoutException`                                                                                  | not done in time; it may still finish (`conversion().id()`)                                                        |
| `MissingApiKeyException`, `ApiConnectionException`, `ApiTimeoutException`                                     | no key; the API could not be reached                                                                               |

```java
try {
  client.convert(Path.of("broken.heic"), "jpg");
} catch (ConversionFailedException failed) {
  System.out.println(failed.code() + ": " + failed.getMessage());
} catch (ApiException error) {
  System.out.println(error.statusCode() + " " + error.code() + ": " + error.getMessage());
}
```

### Configuration

```java
ConverterStudio client =
    ConverterStudio.builder()
        .apiKey("cvs_live_...") // default: CONVERTER_STUDIO_API_KEY
        .baseUrl("https://converter.studio/api") // default: CONVERTER_STUDIO_BASE_URL or this
        .timeout(Duration.ofSeconds(60)) // for each request; uploads get more by their size
        .maxRetries(2) // network errors, 408, 429, 5xx
        .httpClient(HttpClient.newBuilder().proxy(ProxySelector.of(proxyAddress)).build())
        .build();
```

The API key is only sent to `baseUrl`; upload and download links carry their own tokens. A client
is thread-safe: make one and share it. `close()` stops the threads it started for the `Async`
methods (an `HttpClient` or executor you gave it is left alone).

## Limits

- The largest file depends on the plan (`client.account().maxFileBytes()`). One request carries up
  to 95 MB; the client sends larger files in parts on its own.
- Audio and video length also depends on the plan (`maxMediaSeconds()`).
- Results are kept for 6 hours, then deleted. A status request can wait up to 60 seconds.
- One file in, one file out: no merging or splitting of PDFs.

## Privacy

Your files are sent to Converter Studio (converter.studio) to be converted. Uploaded files are
deleted as soon as they are converted, and results 6 hours later. Each request also says which
client sent it (`X-Converter-Studio-Client: java/<version>`), for usage statistics only. See the
[privacy policy](https://converter.studio/privacy) and the [terms](https://converter.studio/terms).

## Building

```console
$ ./mvnw verify
```

Java 11 or later; the Maven Wrapper downloads Maven 3.10.2 and checks its SHA-256. The tests run
against a stand-in API on a loopback port: no network and no API key.

## Links

- Converter Studio: <https://converter.studio>
- API documentation: <https://converter.studio/developers>
- Pricing: <https://converter.studio/pricing>
- Javadoc: `target/converter-studio-1.0.0-javadoc.jar`, made by `./mvnw install`
- Source code and issues: <https://github.com/tariksucu/converter-studio-java>
- Changelog: <https://github.com/tariksucu/converter-studio-java/blob/main/CHANGELOG.md>
- Support: <support@converter.studio>

MIT licensed. © Converter Studio.
