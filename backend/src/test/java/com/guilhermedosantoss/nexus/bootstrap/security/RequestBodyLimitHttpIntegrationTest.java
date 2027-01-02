package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.bootstrap.web.ApiResponseHeaders;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Flow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Value;

/**
 * O limite do corpo da requisição (SEC-02): 64 KB, declare o cliente o tamanho ou não, e o limite
 * de aninhamento de JSON do analisador abaixo dele.
 */
@IntegrationTest
class RequestBodyLimitHttpIntegrationTest {

  private static final int LIMIT = 64 * 1024;
  private static final String ORGANIZATIONS = "/app/api/v1/organizations";
  private static final String NOTIFICATIONS = "/webhooks/payments/pagbank";
  private static final String MULTIPART = "multipart/form-data";

  private final int port;
  private final HttpProbe http;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  RequestBodyLimitHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
    this.http = new HttpProbe(port);
  }

  /**
   * Um tamanho declarado acima do limite é recusado antes de as cadeias de segurança rodarem: até
   * um anônimo recebe 413, e não 401, e nada do corpo é processado.
   */
  @Test
  void aDeclaredLengthAboveTheLimitIsRefusedBeforeAuthentication() {
    HttpResponse<String> response =
        http.exchange(
            "POST",
            ORGANIZATIONS,
            Map.of("Content-Type", "application/json"),
            "x".repeat(LIMIT + 1));

    assertThat(response.statusCode()).isEqualTo(413);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.type()).isEqualTo("/problems/content-too-large");
    assertThat(problem.code()).isEqualTo("request.body_too_large");
    // Nenhuma cadeia rodou para escrever os cabeçalhos dela, e a resposta os tem mesmo assim.
    ApiResponseHeaders.outsideTheSecurityChains()
        .forEach((name, value) ->
            assertThat(response.headers().allValues(name)).as(name).containsExactly(value));
  }

  /** Um corpo exatamente no limite é lido: falha na validação pelo que diz, e não pelo tamanho. */
  @Test
  void aBodyAtTheLimitIsAccepted() {
    BrowserSession owner = signedIn();
    String padding = "a".repeat(LIMIT - "{\"name\":\"\",\"slug\":\"x\"}".length());
    String body = "{\"name\":\"" + padding + "\",\"slug\":\"x\"}";
    assertThat(body.getBytes(StandardCharsets.UTF_8)).hasSize(LIMIT);

    HttpResponse<String> response = post(owner, body);

    assertThat(response.statusCode()).isEqualTo(400);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("request.validation_failed");
  }

  /**
   * Um corpo enviado sem tamanho declarado (em partes) que passa do limite é recusado com a mesma
   * resposta, enquanto o conversor o lê.
   */
  @Test
  void aChunkedBodyAboveTheLimitIsRefusedWhileBeingRead() throws Exception {
    BrowserSession owner = signedIn();
    String body = "{\"name\":\"" + "a".repeat(LIMIT) + "\",\"slug\":\"x\"}";

    HttpResponse<String> response = postChunked(owner, body);

    assertThat(response.statusCode()).isEqualTo(413);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("request.body_too_large");
  }

  /** Um corpo em partes dentro do limite passa normalmente. */
  @Test
  void aChunkedBodyWithinTheLimitIsProcessed() throws Exception {
    BrowserSession owner = signedIn();
    String slug = "chunked-" + UUID.randomUUID().toString().substring(0, 8);

    HttpResponse<String> response =
        postChunked(owner, "{\"name\":\"Chunked\",\"slug\":\"" + slug + "\"}");

    assertThat(response.statusCode()).isEqualTo(201);
  }

  /**
   * Nada aqui recebe arquivos, então um corpo multipart é um corpo como qualquer outro. Deixado ao
   * framework, seria gravado em disco antes de alguém olhar para ele, por um caminho que este
   * limite não vê: até 10 MB por requisição, enviados por qualquer um.
   */
  @Test
  void aMultipartBodyIsNotTakenApartAndHasTheSameLimit() throws Exception {
    String part = "--x\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\n";
    String body = part + "a".repeat(LIMIT) + "\r\n--x--\r\n";

    HttpResponse<String> response =
        sendChunked(
            "POST", NOTIFICATIONS, Map.of("Content-Type", MULTIPART + "; boundary=x"), body);

    assertThat(response.statusCode()).isEqualTo(413);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("request.body_too_large");
  }

  /** Sem um delimitador ele nem podia ser dividido, e isso era um 500 para qualquer um. */
  @ParameterizedTest
  @CsvSource({"GET, /, 200", "POST, " + NOTIFICATIONS + ", 401"})
  void aMultipartBodyThatCannotBeTakenApartIsNotAFailureOfOurs(
      String method, String path, int expected) throws Exception {
    HttpResponse<String> response =
        sendChunked(method, path, Map.of("Content-Type", MULTIPART), "anything");

    assertThat(response.statusCode()).isEqualTo(expected);
  }

  /**
   * Aninhamento profundo dentro do limite: o limite do analisador de JSON o recusa como corpo
   * malformado, em vez de percorrê-lo por recursão.
   */
  @Test
  void deeplyNestedJsonIsRefusedAsMalformed() {
    BrowserSession owner = signedIn();
    String body = "[".repeat(2_000) + "]".repeat(2_000);

    HttpResponse<String> response = post(owner, body);

    assertThat(response.statusCode()).isEqualTo(400);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("request.malformed_body");
  }

  private BrowserSession signedIn() {
    BrowserSession session = new BrowserSession(port);
    session.signIn(identityProvider, "body-limit-" + UUID.randomUUID());
    assertThat(session.get(BrowserSession.SESSION_PATH).statusCode()).isEqualTo(200);
    return session;
  }

  private static HttpResponse<String> post(BrowserSession owner, String body) {
    return owner.send("POST", ORGANIZATIONS, csrf(owner), body);
  }

  // O token de CSRF e a chave de idempotência que a criação de organização exige.
  private static Map<String, String> csrf(BrowserSession owner) {
    return Map.of(
        BrowserSession.CSRF_HEADER,
        owner.cookie(BrowserSession.CSRF_COOKIE).orElseThrow(),
        "Idempotency-Key",
        UUID.randomUUID().toString());
  }

  private HttpResponse<String> postChunked(BrowserSession owner, String body)
      throws IOException, InterruptedException {
    Map<String, String> headers = new HashMap<>(csrf(owner));
    headers.put("Content-Type", "application/json");
    headers.put(
        "Cookie",
        BrowserSession.SESSION_COOKIE
            + "="
            + owner.cookie(BrowserSession.SESSION_COOKIE).orElseThrow()
            + "; "
            + BrowserSession.CSRF_COOKIE
            + "="
            + owner.cookie(BrowserSession.CSRF_COOKIE).orElseThrow());
    return sendChunked("POST", ORGANIZATIONS, headers, body);
  }

  // O cliente do Java envia um corpo de tamanho desconhecido (-1) em partes.
  private HttpResponse<String> sendChunked(
      String method, String path, Map<String, String> headers, String body)
      throws IOException, InterruptedException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    HttpRequest.BodyPublisher unknownLength =
        HttpRequest.BodyPublishers.fromPublisher((Flow.Subscriber<? super ByteBuffer> subscriber) ->
            HttpRequest.BodyPublishers.ofByteArray(bytes).subscribe(subscriber));
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
            .timeout(Duration.ofSeconds(10))
            .method(method, unknownLength);
    headers.forEach(request::header);
    try (HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
  }
}
