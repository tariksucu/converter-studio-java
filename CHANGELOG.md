# Changelog

All notable changes to this library are listed here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the library uses
[semantic versioning](https://semver.org/).

## 1.0.0 - 2026-11-23

The first release.

- `ConverterStudio`, built with `ConverterStudio.builder()` or `ConverterStudio.create()`: convert
  a `Path`, bytes, an `InputStream` or a link with any of the API's settings; wait with long
  polling and a back-off; download to a folder or a file, as a stream or in memory; list formats;
  read the account's plan and credits.
- Uploads in parts for files over 95 MB, retries for network errors, 408, 429 and 5xx answers,
  an `Idempotency-Key` on every conversion, callback URLs and `CallbackEvent` to read them, price
  limits and `confirm`, and typed exceptions with the API's code and message.
- `CompletableFuture` variants: `convertAsync`, `convertUrlAsync`, `waitForAsync`,
  `downloadAsync`.
- Java 11 or later, no dependencies beyond the JDK.
