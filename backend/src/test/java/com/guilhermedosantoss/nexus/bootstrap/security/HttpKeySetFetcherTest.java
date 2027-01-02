package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.nimbusds.jose.RemoteKeySourceException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

/**
 * O relato de falhas de {@link HttpKeySetFetcher} contra um endpoint HTTP local.
 *
 * <p>A garantia em teste é um limite de segurança: seja o que for que o provedor devolva numa falha
 * (página de erro, corpo grande demais, documento malformado), não pode aparecer na exceção, porque
 * ela é escrita no log de erros. Cada cenário planta um marcador na resposta do provedor e confere
 * a mensagem da exceção e toda a cadeia de causas dela.
 */
class HttpKeySetFetcherTest {

  private static final String MARKER = "provider-controlled-text-1d9e";

  private static final IdentityProviderKeySettings SETTINGS =
      new IdentityProviderKeySettings(
          Duration.ofSeconds(1),
          Duration.ofSeconds(1),
          DataSize.ofKilobytes(4),
          Duration.ofMinutes(5),
          Duration.ofSeconds(30),
          Duration.ofHours(1));

  private HttpServer server;

  @AfterEach
  void stopServer() {
    if (server != null) {
      server.stop(0);
    }
  }

  @Test
  void aPublishedKeySetIsParsed() throws Exception {
    String document = new JWKSet(new RSAKeyGenerator(2048).generate().toPublicJWK()).toString();

    JWKSet keys = fetcherFor(serve(200, document)).fetch();

    assertThat(keys.getKeys()).hasSize(1);
  }

  @Test
  void anErrorAnswerIsReportedByStatusOnly() {
    assertReportedWithoutProviderText(
        fetcherFor(serve(500, "{\"error\":\"" + MARKER + "\"}")), "answered HTTP 500");
  }

  /**
   * Um realm ou caminho errado: o erro de configuração mais provável, e por isso tem nome próprio.
   */
  @Test
  void aMissingKeySetIsReportedAsAWrongLocation() {
    assertReportedWithoutProviderText(
        fetcherFor(serve(404, "{\"error\":\"" + MARKER + "\"}")), "no key set at the configured");
  }

  @Test
  void aDocumentThatIsNotAKeySetIsReportedWithoutQuotingIt() {
    assertReportedWithoutProviderText(
        fetcherFor(serve(200, "{\"keys\": \"" + MARKER + "\"")), "not a key set");
  }

  @Test
  void aBodyAboveTheSizeLimitIsNotRead() {
    assertReportedWithoutProviderText(
        fetcherFor(serve(200, MARKER.repeat(1_000))), "exceeds the configured size limit");
  }

  @Test
  void anUnreachableProviderIsReportedAsAConnectionFailure() throws IOException {
    int closedPort;
    try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      closedPort = socket.getLocalPort();
    }
    HttpKeySetFetcher fetcher =
        new HttpKeySetFetcher(URI.create("http://127.0.0.1:" + closedPort + "/certs"), SETTINGS);

    assertThatExceptionOfType(RemoteKeySourceException.class)
        .isThrownBy(fetcher::fetch)
        .withMessageContaining("could not connect")
        .withNoCause();
  }

  private static void assertReportedWithoutProviderText(
      HttpKeySetFetcher fetcher, String expectedReason) {
    assertThatExceptionOfType(RemoteKeySourceException.class)
        .isThrownBy(fetcher::fetch)
        .withMessageContaining(expectedReason)
        .withMessageNotContaining(MARKER)
        // Uma causa levaria a mensagem da camada HTTP ou JSON, que cita o provedor.
        .withNoCause();
  }

  private URI serve(int status, String body) {
    try {
      server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    server.createContext(
        "/certs",
        exchange -> {
          exchange.sendResponseHeaders(status, bytes.length);
          try (var out = exchange.getResponseBody()) {
            out.write(bytes);
          }
        });
    server.start();
    return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/certs");
  }

  private static HttpKeySetFetcher fetcherFor(URI location) {
    return new HttpKeySetFetcher(location, SETTINGS);
  }
}
