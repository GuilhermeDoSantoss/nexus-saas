package com.guilhermedosantoss.nexus.testsupport;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/**
 * Sends real HTTP requests to the application started by the test context.
 *
 * <p>Controllers and security rules are verified through the network stack (status, headers, body),
 * never by invoking Java methods directly, so servlet filters and the embedded server participate
 * in every assertion.
 */
public final class HttpProbe {

  private static final Duration TIMEOUT = Duration.ofSeconds(10);

  private final HttpClient client =
      HttpClient.newBuilder()
          .connectTimeout(TIMEOUT)
          // Never follow redirects: a redirect to a login page must reach the assertion as a 3xx
          // instead of being hidden behind the status of the page it leads to.
          .followRedirects(HttpClient.Redirect.NEVER)
          .build();
  private final String baseUri;
  private final int port;

  public HttpProbe(int port) {
    this.baseUri = "http://127.0.0.1:" + port;
    this.port = port;
  }

  public HttpResponse<String> get(String path) {
    return send(request(path).GET().build());
  }

  public HttpResponse<String> getWithBearerToken(String path, String token) {
    return send(request(path).header("Authorization", "Bearer " + token).GET().build());
  }

  public HttpResponse<String> post(String path, String jsonBody) {
    return send(
        request(path)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
            .build());
  }

  /**
   * Sends a request with arbitrary method, headers and body, for the cases the shortcuts above do
   * not cover (content negotiation, correlation header, unsupported methods and media types).
   *
   * @param body request body, or {@code null} for none
   */
  public HttpResponse<String> exchange(
      String method, String path, Map<String, String> headers, String body) {
    HttpRequest.Builder builder = request(path);
    headers.forEach(builder::header);
    HttpRequest.BodyPublisher publisher =
        body == null
            ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofString(body);
    return send(builder.method(method, publisher).build());
  }

  /**
   * Writes the given bytes to a socket and returns everything the server answers, status line and
   * headers included. For requests an HTTP client refuses to build, such as an invalid
   * percent-encoding in the target. The request must ask for {@code Connection: close}, otherwise
   * the read only ends at the socket timeout.
   */
  public String sendRaw(String rawRequest) {
    try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), port)) {
      socket.setSoTimeout((int) TIMEOUT.toMillis());
      OutputStream out = socket.getOutputStream();
      out.write(rawRequest.getBytes(StandardCharsets.ISO_8859_1));
      out.flush();
      return new String(socket.getInputStream().readAllBytes(), StandardCharsets.ISO_8859_1);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private HttpRequest.Builder request(String path) {
    return HttpRequest.newBuilder(URI.create(baseUri + path)).timeout(TIMEOUT);
  }

  private HttpResponse<String> send(HttpRequest request) {
    try {
      return client.send(request, HttpResponse.BodyHandlers.ofString());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while calling the application", e);
    }
  }
}
