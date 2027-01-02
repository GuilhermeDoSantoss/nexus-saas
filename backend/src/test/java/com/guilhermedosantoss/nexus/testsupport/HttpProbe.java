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
 * Envia requisições HTTP reais à aplicação iniciada pelo contexto de teste.
 *
 * <p>Controllers e regras de segurança são conferidos pela pilha de rede (status, cabeçalhos,
 * corpo), nunca chamando métodos Java diretamente, então os filtros do servlet e o servidor
 * embutido participam de toda asserção.
 */
public final class HttpProbe {

  private static final Duration TIMEOUT = Duration.ofSeconds(10);

  private final HttpClient client =
      HttpClient.newBuilder()
          .connectTimeout(TIMEOUT)
          // Nunca segue redirecionamentos: um redirecionamento para uma página de login tem de
          // chegar à asserção como 3xx, em vez de ficar escondido atrás do status da página a que
          // leva.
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
   * Envia uma requisição com método, cabeçalhos e corpo quaisquer, para os casos que os atalhos
   * acima não cobrem (negociação de conteúdo, cabeçalho de correlação, métodos e tipos de mídia não
   * aceitos).
   *
   * @param body corpo da requisição, ou {@code null} para nenhum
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
   * Escreve os bytes informados num socket e devolve tudo o que o servidor responde, com a linha de
   * status e os cabeçalhos. Serve para requisições que um cliente HTTP se recusa a montar, como um
   * percent-encoding inválido no alvo. A requisição tem de pedir {@code Connection: close}; sem
   * isso, a leitura só termina no tempo limite do socket.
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
