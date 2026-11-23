package studio.converter;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/** A small stand-in for the Converter Studio API on a loopback port, for the unit tests. */
final class StubApi implements AutoCloseable {
  static final String KEY = "cvs_live_test_key_0123456789";

  /** One request as the stub received it. */
  static final class Recorded {
    final String method;
    final String path;
    final Map<String, String> query;
    final Map<String, String> headers;
    final byte[] body;

    Recorded(String method, String path, Map<String, String> query, Map<String, String> headers,
        byte[] body) {
      this.method = method;
      this.path = path;
      this.query = query;
      this.headers = headers;
      this.body = body;
    }

    String header(String name) {
      return headers.get(name.toLowerCase(Locale.ROOT));
    }

    Map<String, Object> json() {
      return Json.asObject(Json.parse(new String(body, StandardCharsets.UTF_8)));
    }
  }

  /** An answer given before the stub's own logic, for one path. */
  static final class Answer {
    final int status;
    final byte[] body;
    final Map<String, String> headers;
    /** Sends the headers, then breaks off the body. */
    final boolean broken;

    private Answer(int status, byte[] body, Map<String, String> headers, boolean broken) {
      this.status = status;
      this.body = body;
      this.headers = headers;
      this.broken = broken;
    }

    static Answer json(int status, Object body, String... headers) {
      Map<String, String> map = new LinkedHashMap<>();
      map.put("Content-Type", "application/json");
      for (int i = 0; i + 1 < headers.length; i += 2) {
        map.put(headers[i], headers[i + 1]);
      }
      return new Answer(status, Json.write(body).getBytes(StandardCharsets.UTF_8), map, false);
    }

    static Answer error(int status, String code, String message, String... headers) {
      Map<String, Object> error = new LinkedHashMap<>();
      error.put("code", code);
      error.put("message", message);
      return json(status, Collections.singletonMap("error", error), headers);
    }

    static Answer text(int status, String body) {
      return new Answer(status, body.getBytes(StandardCharsets.UTF_8),
          Collections.singletonMap("Content-Type", "text/html"), false);
    }

    /** The connection breaks before the answer is complete (a network error). */
    static Answer broken() {
      return new Answer(200, new byte[0], Collections.emptyMap(), true);
    }

    /** Runs the stub's own logic, then breaks the connection: the work is done, the answer lost. */
    static Answer lostAfterWork() {
      return new Answer(-1, new byte[0], Collections.emptyMap(), true);
    }
  }

  final class Job {
    final String id;
    final String to;
    final String name;
    final long size;
    final Deque<String> statuses;
    final int credits;
    final Integer maxCredits;

    Job(String id, String to, String name, long size, Deque<String> statuses, int credits,
        Integer maxCredits) {
      this.id = id;
      this.to = to;
      this.name = name;
      this.size = size;
      this.statuses = statuses;
      this.credits = credits;
      this.maxCredits = maxCredits;
    }

    Map<String, Object> view() {
      String status = statuses.peekFirst();
      boolean done = "done".equals(status);
      int dot = name.lastIndexOf('.');
      String stem = dot > 0 ? name.substring(0, dot) : name;
      Map<String, Object> view = new LinkedHashMap<>();
      view.put("id", id);
      view.put("status", status);
      view.put("from", dot > 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : null);
      view.put("to", to);
      view.put("inputName", name);
      view.put("inputSize", size);
      view.put("credits", credits);
      view.put("maxCredits", maxCredits);
      view.put("progress", done ? 1 : null);
      view.put("outputName", outputName != null ? outputName : stem + "." + to);
      view.put("outputSize", done ? (long) output.length : null);
      view.put("downloadUrl", done ? base + "/jobs/" + id + "/download?token=tok_" + id : null);
      view.put("expiresAt", "2026-11-23T07:00:00.000Z");
      view.put("error", "failed".equals(status) ? error : null);
      view.put("next", done ? "Done." : "Check again.");
      return view;
    }
  }

  final HttpServer server;
  final String base;
  final List<Recorded> requests = Collections.synchronizedList(new ArrayList<>());
  final Map<String, Deque<Answer>> queue = new ConcurrentHashMap<>();
  final Map<String, Job> jobs = new ConcurrentHashMap<>();
  final Map<String, Map<String, Object>> uploads = new ConcurrentHashMap<>();
  final Map<String, String[]> idempotency = new ConcurrentHashMap<>();
  /** What each conversion's upload received, by its id. */
  final Map<String, byte[]> received = new ConcurrentHashMap<>();

  volatile List<String> statuses = Arrays.asList("processing", "done");
  volatile byte[] output = "RESULT".getBytes(StandardCharsets.UTF_8);
  volatile String outputName;
  volatile int credits = 1;
  volatile Map<String, Object> error;
  /** Called for each status request that asks the API to wait (to move a fake clock). */
  volatile Runnable onLongPoll = () -> {};
  private int counter;

  StubApi() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext("/", this::handle);
    server.setExecutor(Executors.newCachedThreadPool());
    server.start();
    base = "http://127.0.0.1:" + server.getAddress().getPort() + "/api";
  }

  ConverterStudio.Builder client() {
    return ConverterStudio.builder().apiKey(KEY).baseUrl(base).environment(name -> null);
  }

  void push(String path, Answer... answers) {
    queue.computeIfAbsent(path, p -> new ArrayDeque<>()).addAll(Arrays.asList(answers));
  }

  List<Recorded> of(String method, String path) {
    List<Recorded> found = new ArrayList<>();
    synchronized (requests) {
      for (Recorded r : requests) {
        if (r.method.equals(method) && r.path.equals(path)) {
          found.add(r);
        }
      }
    }
    return found;
  }

  List<Recorded> ofPrefix(String method, String prefix) {
    List<Recorded> found = new ArrayList<>();
    synchronized (requests) {
      for (Recorded r : requests) {
        if (r.method.equals(method) && r.path.startsWith(prefix)) {
          found.add(r);
        }
      }
    }
    return found;
  }

  @Override
  public void close() {
    server.stop(0);
  }

  private synchronized String nextId(String prefix) {
    counter++;
    return String.format("%s%08d", prefix, counter);
  }

  private void handle(HttpExchange exchange) throws IOException {
    try {
      byte[] body = exchange.getRequestBody().readAllBytes();
      URI uri = exchange.getRequestURI();
      Map<String, String> headers = new HashMap<>();
      exchange.getRequestHeaders().forEach((k, v) -> headers.put(k.toLowerCase(Locale.ROOT),
          String.join(",", v)));
      Recorded recorded = new Recorded(exchange.getRequestMethod(), uri.getRawPath(),
          parseQuery(uri.getRawQuery()), headers, body);
      requests.add(recorded);
      Deque<Answer> queued = queue.get(recorded.path);
      Answer answer = null;
      if (queued != null) {
        synchronized (queued) {
          answer = queued.pollFirst();
        }
      }
      if (answer != null && answer.status == -1) {
        route(recorded);
        breakOff(exchange);
        return;
      }
      if (answer == null) {
        answer = route(recorded);
      }
      if (answer.broken) {
        breakOff(exchange);
        return;
      }
      answer.headers.forEach((k, v) -> exchange.getResponseHeaders().add(k, v));
      exchange.sendResponseHeaders(answer.status, answer.body.length == 0 ? -1 : answer.body.length);
      try (OutputStream out = exchange.getResponseBody()) {
        out.write(answer.body);
      }
    } catch (RuntimeException e) {
      byte[] message = ("stub failed: " + e).getBytes(StandardCharsets.UTF_8);
      exchange.sendResponseHeaders(599, message.length);
      try (OutputStream out = exchange.getResponseBody()) {
        out.write(message);
      }
    } finally {
      exchange.close();
    }
  }

  /** Promises a body, sends a little of it, and closes the connection. */
  private static void breakOff(HttpExchange exchange) throws IOException {
    exchange.getResponseHeaders().add("Content-Type", "application/octet-stream");
    exchange.sendResponseHeaders(200, 1000);
    OutputStream out = exchange.getResponseBody();
    out.write(new byte[10]);
    out.flush();
    exchange.close();
  }

  private static Map<String, String> parseQuery(String raw) {
    Map<String, String> query = new LinkedHashMap<>();
    if (raw == null || raw.isEmpty()) {
      return query;
    }
    for (String pair : raw.split("&")) {
      int eq = pair.indexOf('=');
      String key = URLDecoder.decode(eq < 0 ? pair : pair.substring(0, eq), StandardCharsets.UTF_8);
      String value = eq < 0 ? "" : URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
      query.put(key, value);
    }
    return query;
  }

  private Answer route(Recorded request) {
    String path = request.path.startsWith("/api") ? request.path.substring(4) : request.path;
    String method = request.method;
    if (method.equals("GET") && path.equals("/v1/formats")) {
      List<Object> formats = new ArrayList<>();
      formats.add(format("heic", "HEIC", "image", Arrays.asList("heic", "heif"),
          Arrays.asList("jpg", "png")));
      formats.add(format("mov", "QuickTime", "video", Collections.singletonList("mov"),
          Collections.singletonList("mp4")));
      String wanted = request.query.get("from");
      List<Object> kept = new ArrayList<>();
      for (Object f : formats) {
        if (wanted == null || wanted.equals(((Map<?, ?>) f).get("id"))) {
          kept.add(f);
        }
      }
      return Answer.json(200, Collections.singletonMap("formats", kept));
    }
    if (!path.startsWith("/v1/uploads/") && !path.startsWith("/jobs/")
        && !("Bearer " + KEY).equals(request.header("authorization"))) {
      return Answer.error(401, "invalidApiKey", "This API key does not work.");
    }
    if (method.equals("GET") && path.equals("/v1/account")) {
      Map<String, Object> account = new LinkedHashMap<>();
      account.put("email", "dev@example.com");
      account.put("plan", "pro");
      account.put("allApps", true);
      account.put("credits", 1099);
      Map<String, Object> allowance = new LinkedHashMap<>();
      allowance.put("used", 1);
      allowance.put("limit", 1100);
      allowance.put("per", "month");
      account.put("allowance", allowance);
      account.put("packs", 0);
      account.put("renewsAt", "2026-12-22T01:16:48.716Z");
      account.put("maxFileBytes", 1073741824L);
      account.put("maxMediaSeconds", 7200);
      Map<String, Object> wallet = new LinkedHashMap<>();
      wallet.put("balanceMicros", 1500000);
      wallet.put("pays", true);
      account.put("wallet", wallet);
      return Answer.json(200, account);
    }
    if (method.equals("POST") && path.equals("/v1/uploads")) {
      Map<String, Object> data = request.json();
      String id = nextId("up");
      Map<String, Object> slot = new ConcurrentHashMap<>();
      slot.put("name", data.get("fileName"));
      slot.put("data", new byte[0]);
      uploads.put(id, slot);
      Map<String, Object> view = new LinkedHashMap<>();
      view.put("id", id);
      view.put("uploadUrl", base + "/v1/uploads/" + id + "?token=tok_" + id);
      view.put("method", "PUT");
      view.put("maxBytes", 1073741824L);
      view.put("partBytes", 95L * 1024 * 1024);
      view.put("expiresAt", "2026-11-23T02:00:00.000Z");
      view.put("curl", "curl ...");
      return Answer.json(201, view);
    }
    if (method.equals("PUT") && path.startsWith("/v1/uploads/")) {
      String id = path.substring("/v1/uploads/".length());
      Map<String, Object> slot = uploads.get(id);
      if (slot == null || !("tok_" + id).equals(request.query.get("token"))) {
        return Answer.error(404, "notFound", "We couldn't find that conversion.");
      }
      String offset = request.header("upload-offset");
      synchronized (slot) {
        byte[] data = (byte[]) slot.get("data");
        if (offset == null) {
          slot.put("data", request.body);
        } else {
          int at = Integer.parseInt(offset);
          byte[] joined = Arrays.copyOf(data, at + request.body.length);
          System.arraycopy(request.body, 0, joined, at, request.body.length);
          slot.put("data", joined);
        }
      }
      Map<String, Object> view = new LinkedHashMap<>();
      view.put("id", id);
      view.put("status", "ready");
      return Answer.json(200, view);
    }
    if (method.equals("POST") && path.equals("/v1/conversions")) {
      return create(request);
    }
    if (path.startsWith("/v1/conversions/")) {
      String[] parts = path.split("/");
      Job job = jobs.get(parts[3]);
      if (job == null) {
        return Answer.error(404, "notFound", "We couldn't find that conversion.");
      }
      if (method.equals("POST") && parts[parts.length - 1].equals("confirm")) {
        synchronized (job.statuses) {
          job.statuses.clear();
          job.statuses.add("queued");
          job.statuses.add("done");
        }
        return Answer.json(200, job.view());
      }
      if (request.query.containsKey("wait")) {
        onLongPoll.run();
      }
      synchronized (job.statuses) {
        Map<String, Object> view = job.view();
        if (job.statuses.size() > 1) {
          job.statuses.pollFirst();
        }
        return Answer.json(200, view);
      }
    }
    if (method.equals("GET") && path.startsWith("/jobs/")) {
      Job job = jobs.get(path.split("/")[2]);
      if (job == null || !("tok_" + job.id).equals(request.query.get("token"))) {
        return Answer.json(404, Collections.singletonMap("error", "notFound"));
      }
      Map<String, String> headers = Collections.singletonMap("Content-Type", "image/jpeg");
      return new Answer(200, output, headers, false);
    }
    return Answer.json(404, Collections.singletonMap("error", "notFound"));
  }

  private Answer create(Recorded request) {
    Map<String, Object> data = request.json();
    String key = request.header("idempotency-key");
    String fingerprint = Json.write(new java.util.TreeMap<>(data));
    if (key != null && idempotency.containsKey(key)) {
      String[] seen = idempotency.get(key);
      if (!seen[1].equals(fingerprint)) {
        return Answer.error(409, "idempotencyKeyReused", "This Idempotency-Key was already used.");
      }
      return Answer.json(200, jobs.get(seen[0]).view(), "Idempotent-Replayed", "true");
    }
    String id;
    String name;
    long size;
    if (data.containsKey("uploadId")) {
      Map<String, Object> upload = uploads.remove((String) data.get("uploadId"));
      if (upload == null) {
        return Answer.error(404, "notFound", "We couldn't find that conversion.");
      }
      id = (String) data.get("uploadId");
      name = (String) upload.get("name");
      byte[] bytes = (byte[]) upload.get("data");
      received.put(id, bytes);
      size = bytes.length;
    } else {
      id = nextId("ln");
      String url = (String) data.get("url");
      name = url.substring(url.lastIndexOf('/') + 1);
      size = 0;
    }
    Deque<String> states = new ArrayDeque<>(statuses);
    Object max = data.containsKey("maxCredits") ? data.get("maxCredits") : 20L;
    Integer maxCredits = max == null ? null : ((Number) max).intValue();
    if (maxCredits == null || credits > maxCredits) {
      states = new ArrayDeque<>(Collections.singletonList("quoted"));
    }
    Job job = new Job(id, (String) data.get("to"), name, size, states, credits, maxCredits);
    jobs.put(id, job);
    if (key != null) {
      idempotency.put(key, new String[] {id, fingerprint});
    }
    Map<String, Object> view = new LinkedHashMap<>(job.view());
    view.put("status", data.containsKey("url") ? "fetching" : "queued");
    view.put("downloadUrl", null);
    return Answer.json(201, view);
  }

  private static Map<String, Object> format(String id, String name, String category,
      List<String> extensions, List<String> to) {
    Map<String, Object> f = new LinkedHashMap<>();
    f.put("id", id);
    f.put("name", name);
    f.put("category", category);
    f.put("extensions", extensions);
    f.put("to", to);
    return f;
  }

}
